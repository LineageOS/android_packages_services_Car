/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.google.android.car.kitchensink.camera2;

import android.annotation.IntDef;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraSharedCaptureSession;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Message;
import android.util.Log;
import android.util.Size;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import androidx.annotation.NonNull;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;

final class SharedModeCameraPreviewManager {
    static final int PREVIEW_FLOW_TYPE_SURFACE_VIEW = 0;
    static final int PREVIEW_FLOW_TYPE_IMAGE_READER = 1;

    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"PREVIEW_FLOW_TYPE_"},
            value = {PREVIEW_FLOW_TYPE_SURFACE_VIEW, PREVIEW_FLOW_TYPE_IMAGE_READER})
    @interface SharedModePreviewFlowType {}

    private static final String TAG = SharedModeCameraPreviewManager.class.getSimpleName();
    private static final int MSG_SHARED_SURFACE_READY = 1;
    private static final int MSG_SHARED_CAMERA_OPENED = 2;
    private static final int MSG_SHARED_SESSION_REQUESTED = 3;
    private static final Size DEFAULT_SHARED_SESSION_VIDEO_SIZE =
            new Size(/* width= */ 1920, /* height= */ 1080);

    private final SessionStateListener mSessionStateListener;
    private final CameraDeviceStateListener mCameraDeviceStateListener;
    private final SurfacePreviewListener mSurfacePreviewListener;
    private final SessionCaptureListener mSessionCaptureListener;
    private final String mCameraId;
    private final SurfaceView mSurfaceView;
    private final CameraManager mCameraManager;
    private final Handler mSessionHandler;
    private final Handler mConfigHandler;
    private boolean mIsSurfaceCreated;
    private volatile boolean mIsPrimaryClientConnected;
    private volatile boolean mIsCameraConnected;
    private volatile boolean mIsPreviewSessionRequested;
    private volatile boolean mIsPreviewSessionInitiated;
    private volatile CameraDevice mCameraDevice;
    private volatile CaptureRequest mCaptureRequest;
    private volatile CameraCaptureSession mCaptureSession;

    /**
     * The surface type used for streaming.
     *
     * <p>Note: Marked as volatile here as it's part of the frame number propagation flow to keep
     * track of surface type transitions. As a result, it's used in both the UI and background
     * session threads.
     */
    @SharedModePreviewFlowType private volatile int mPreviewFlow = PREVIEW_FLOW_TYPE_SURFACE_VIEW;

    private volatile CameraCaptureSession.CaptureCallback mExternalCaptureCallback;

    private final Object mRenderLock = new Object();

    // For the ImageReader preview flow.
    private ImageReader mImageReader;
    private HandlerThread mImageReaderFrameRenderThread;
    private Handler mImageReaderFrameRenderHandler;
    private Rect mBitmapDimensionsRect;
    private final Rect mDestinationDimensionsRect = new Rect();
    private Bitmap mCurrentBitmapToRender;

    /**
     * SharedModeCameraPreviewManager Class designed to create and manage a shared camera preview
     * for a single camera device.
     *
     * @param cameraId Specifies for which camera this instance is managing the preview
     * @param surfaceView The SurfaceView on which the preview will be shown
     * @param cameraManager The system camera manager
     */
    SharedModeCameraPreviewManager(
            String cameraId,
            SurfaceView surfaceView,
            CameraManager cameraManager,
            HandlerThread sessionHandlerThread) {
        mCameraId = cameraId;
        mSurfaceView = surfaceView;
        mCameraManager = cameraManager;

        // Set a size in accordance with the default shared session config. */
        mSurfaceView
                .getHolder()
                .setFixedSize(
                        DEFAULT_SHARED_SESSION_VIDEO_SIZE.getWidth(),
                        DEFAULT_SHARED_SESSION_VIDEO_SIZE.getHeight());

        mSurfacePreviewListener = new SurfacePreviewListener();
        mSurfaceView.getHolder().addCallback(mSurfacePreviewListener);

        mCameraDeviceStateListener = new CameraDeviceStateListener();
        mSessionStateListener = new SessionStateListener();
        mSessionCaptureListener = new SessionCaptureListener();

        mSessionHandler = new Handler(sessionHandlerThread.getLooper());
        mConfigHandler = new Handler(Looper.getMainLooper(), new CameraSurfaceInitListener());
    }

    void setPreviewFlow(@SharedModePreviewFlowType int previewFlow) {
        mPreviewFlow = previewFlow;
    }

    void setExternalCaptureCallback(CameraCaptureSession.CaptureCallback callback) {
        mExternalCaptureCallback = callback;
    }

    private Surface getTargetSurface() {
        if (mPreviewFlow == PREVIEW_FLOW_TYPE_IMAGE_READER) {
            Log.i(TAG, "Using ImageReader target surface for camera " + mCameraId);
            // For the ImageReader flow.
            synchronized (mRenderLock) {
                if (mImageReader == null) {
                    if (mImageReaderFrameRenderThread == null) {
                        mImageReaderFrameRenderThread =
                                new HandlerThread(TAG + "_render_thread_" + mCameraId);
                        mImageReaderFrameRenderThread.start();
                        mImageReaderFrameRenderHandler =
                                new Handler(mImageReaderFrameRenderThread.getLooper());
                    }
                    mImageReader =
                            ImageReader.newInstance(
                                    DEFAULT_SHARED_SESSION_VIDEO_SIZE.getWidth(),
                                    DEFAULT_SHARED_SESSION_VIDEO_SIZE.getHeight(),
                                    PixelFormat.RGBA_8888,
                                    /* maxImages= */ 4);
                    mImageReader.setOnImageAvailableListener(
                            this::handleImageAvailable, mImageReaderFrameRenderHandler);
                }
                return mImageReader.getSurface();
            }
        }

        // For the SurfaceView flow.
        Log.i(TAG, "Using SurfaceView target surface for camera " + mCameraId);
        return mSurfaceView.getHolder().getSurface();
    }

    boolean openSharedCamera() {
        try {
            Log.d(TAG, "Opening camera " + mCameraId);
            Executor sessionExecutor = new SessionExecutor(mSessionHandler);
            mCameraManager.openSharedCamera(mCameraId, sessionExecutor, mCameraDeviceStateListener);
        } catch (CameraAccessException | IllegalStateException e) {
            Log.e(TAG, "Failed to open camera " + mCameraId + ". Got:", e);
            return false;
        }

        return true;
    }

    void closeCamera() {
        // Since the current active camera device variable is marked as a volatile one, invoke its
        // `close` method on a local reference to ensure it stays stable throughout here.
        CameraDevice camera = mCameraDevice;
        if (camera != null) {
            try {
                camera.close();
            } catch (Exception e) {
                Log.e(TAG, "Failed to close camera device " + mCameraId, e);
            }

            // `mCameraDevice` is used for clearing the reference itself.
            mCameraDevice = null;
            mIsCameraConnected = false;
            Log.d(TAG, "Closed camera " + mCameraId);
        }
    }

    void releaseResources() {
        // Ensure that the session has stopped and then close the connection to the camera.
        stopSession();
        closeCamera();

        if (mSurfaceView != null) {
            mSurfaceView.getHolder().removeCallback(mSurfacePreviewListener);
        }

        mExternalCaptureCallback = null;
    }

    /*
     * Whether the camera is currently open.
     *
     * Note that this does not check whether a surface has been attached as well.
     */
    boolean isCameraCurrentlyOpen() {
        return (mCameraDevice != null) && mIsCameraConnected;
    }

    void startSharedPreviewSession() {
        mIsPreviewSessionRequested = true;
        mConfigHandler.sendEmptyMessage(MSG_SHARED_SESSION_REQUESTED);
    }

    void stopSession() {
        Log.d(TAG, "Attempting to stop current preview session of camera " + mCameraId);
        try {
            if (mCaptureSession != null) {
                if (mIsPrimaryClientConnected) {
                    // `stopRepeating()` is meant to be called by the primary client.
                    try {
                        mCaptureSession.stopRepeating();
                    } catch (Exception e) {
                        Log.e(TAG, "Failed to stop the stream from the primary client", e);
                    }
                } else {
                    // For secondary clients, use `stopStreaming()` instead.
                    CameraSharedCaptureSession sharedCaptureSession =
                            (CameraSharedCaptureSession) mCaptureSession;
                    try {
                        sharedCaptureSession.stopStreaming();
                    } catch (Exception e) {
                        Log.w(TAG, "Failed to stop the stream from a secondary client", e);
                    }
                }

                try {
                    mCaptureSession.close();
                } catch (Exception e) {
                    Log.e(TAG, "Failed to close the capture session", e);
                }

                mCaptureSession = null;
            }

            // For the Image Reader surface type, clean up the corresponding rendering thread for it
            // as well.
            HandlerThread imageReaderFrameRenderThreadToCleanUp = null;
            synchronized (mRenderLock) {
                if (mImageReader != null) {
                    try {
                        mImageReader.setOnImageAvailableListener(
                                /* listener= */ null, /* handler= */ null);
                        mImageReader.close();
                    } catch (Exception e) {
                        Log.e(TAG, "Failed to close the ImageReader", e);
                    }
                    mImageReader = null;
                }

                mBitmapDimensionsRect = null;
                mCurrentBitmapToRender = null;

                if (mImageReaderFrameRenderThread != null) {
                    mImageReaderFrameRenderThread.quitSafely();
                    imageReaderFrameRenderThreadToCleanUp = mImageReaderFrameRenderThread;
                    mImageReaderFrameRenderThread = null;
                    mImageReaderFrameRenderHandler = null;
                }
            }

            if (imageReaderFrameRenderThreadToCleanUp != null) {
                try {
                    imageReaderFrameRenderThreadToCleanUp.join();
                } catch (InterruptedException e) {
                    Log.e(
                            TAG,
                            "Interrupted while waiting for the Image Reader frame rendering thread"
                                    + " to terminate",
                            e);
                    Thread.currentThread().interrupt();
                }
            }
            Log.d(TAG, "Stopped capture session " + mCameraId);
        } catch (Exception e) {
            Log.e(TAG, "Exception caught while stopping camera session " + mCameraId, e);
        }
        mIsPreviewSessionRequested = false;
        mIsPreviewSessionInitiated = false;
    }

    long getFrameCountOfLastSession() {
        return mSessionCaptureListener.getFrameCount();
    }

    final class SurfacePreviewListener implements SurfaceHolder.Callback {

        @Override
        public void surfaceCreated(@NonNull SurfaceHolder holder) {
            Log.d(TAG, "Surface created");
            mIsSurfaceCreated = true;
            mConfigHandler.sendEmptyMessage(MSG_SHARED_SURFACE_READY);
        }

        @Override
        public void surfaceChanged(
                @NonNull SurfaceHolder holder, int format, int width, int height) {
            Log.d(TAG, "Surface Changed to: " + width + "x" + height);
        }

        @Override
        public void surfaceDestroyed(@NonNull SurfaceHolder holder) {
            Log.d(TAG, "Surface destroyed");
            mIsSurfaceCreated = false;
        }
    }

    static final class SessionExecutor implements Executor {
        private final Handler mExecutorHandler;

        SessionExecutor(Handler handler) {
            mExecutorHandler = handler;
        }

        @Override
        public void execute(Runnable runCmd) {
            mExecutorHandler.post(runCmd);
        }
    }

    final class CameraDeviceStateListener extends CameraDevice.StateCallback {

        @Override
        public void onOpened(@NonNull CameraDevice camera) {
            Log.w(TAG, "onOpened called, which is unexpected since this is a shared mode session.");
        }

        @Override
        public void onOpenedInSharedMode(@NonNull CameraDevice camera, boolean isPrimaryClient) {
            Log.d(
                    TAG,
                    "Camera Opened in Shared mode. For Camera Id: "
                            + mCameraId
                            + ". Is Primary Client? "
                            + isPrimaryClient);
            mCameraDevice = camera;
            mIsPrimaryClientConnected = isPrimaryClient;
            mIsCameraConnected = true;
            mConfigHandler.sendEmptyMessage(MSG_SHARED_CAMERA_OPENED);
        }

        @Override
        public void onClientSharedAccessPriorityChanged(
                CameraDevice camera, boolean isPrimaryClient) {
            if (mIsPrimaryClientConnected == isPrimaryClient) {
                return;
            }

            Log.i(
                    TAG,
                    "Client shared access priority changed for camera "
                            + mCameraId
                            + ". New primary client status: "
                            + isPrimaryClient);
            mIsPrimaryClientConnected = isPrimaryClient;
        }

        @Override
        public void onDisconnected(@NonNull CameraDevice camera) {
            mIsCameraConnected = false;

            // Explicitly stop the session if there is one and close the connection to the camera.
            stopSession();
            closeCamera();
        }

        @Override
        public void onClosed(@NonNull CameraDevice camera) {
            mIsCameraConnected = false;

            // Since the connection to the camera is already closed, update the reference
            // accordingly.
            mCameraDevice = null;
        }

        @Override
        public void onError(@NonNull CameraDevice camera, int error) {
            mIsCameraConnected = false;

            // Explicitly stop the session if there is one and close the connection to the camera.
            stopSession();
            closeCamera();
        }
    }

    final class CameraSurfaceInitListener implements Handler.Callback {
        @Override
        public boolean handleMessage(@NonNull Message msg) {
            switch (msg.what) {
                case MSG_SHARED_CAMERA_OPENED:
                case MSG_SHARED_SURFACE_READY:
                case MSG_SHARED_SESSION_REQUESTED:
                    if (isCameraCurrentlyOpen() && mIsSurfaceCreated) {
                        // Camera and surfaces ready to start new capture session
                        if (mIsPreviewSessionRequested && !mIsPreviewSessionInitiated) {
                            // Preview session requested but not created
                            Log.d(TAG, "All conditions satisfied, starting preview session.");
                            createSharedPreviewSession();
                        }
                    }
            }
            return true;
        }
    }

    private void createSharedPreviewSession() {
        mIsPreviewSessionInitiated = true;

        try {
            List<OutputConfiguration> outputs = new ArrayList<>();
            Surface targetSurface = getTargetSurface();
            outputs.add(new OutputConfiguration(targetSurface));
            // Since the camera can be shared across processes, set up the config that way.
            SessionConfiguration sessionConfig =
                    new SessionConfiguration(
                            SessionConfiguration.SESSION_SHARED,
                            outputs,
                            new SessionExecutor(mSessionHandler),
                            mSessionStateListener);

            // Only primary clients can create and modify the capture parameters.
            if (mIsPrimaryClientConnected) {
                CaptureRequest.Builder captureRequestBuilder =
                        mCameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                captureRequestBuilder.addTarget(targetSurface);
                mCaptureRequest = captureRequestBuilder.build();
                sessionConfig.setSessionParameters(mCaptureRequest);
            }

            mCameraDevice.createCaptureSession(sessionConfig);
            Log.d(TAG, "Created preview capture session for camera " + mCameraId);
        } catch (CameraAccessException | IllegalStateException e) {
            Log.e(TAG, "Failed to create preview capture session with camera " + mCameraId, e);
            mIsPreviewSessionInitiated = false;
        }
    }

    private void handleImageAvailable(ImageReader reader) {
        Bitmap bitmapToRender = null;
        Rect srcDimensionsRect = null;

        synchronized (mRenderLock) {
            if (mImageReader == null) {
                return;
            }
            Image image = null;
            try {
                image = reader.acquireLatestImage();
                if (image == null) {
                    return;
                }

                Image.Plane[] planes = image.getPlanes();
                ByteBuffer buffer = planes[0].getBuffer();
                int pixelStride = planes[0].getPixelStride();
                int rowStride = planes[0].getRowStride();
                int width = image.getWidth();
                int height = image.getHeight();
                int rowPadding = rowStride - (width * pixelStride);
                int bitmapAllocatedPixelWidth = width + (rowPadding / pixelStride);

                if (mCurrentBitmapToRender == null
                        || mCurrentBitmapToRender.getWidth() != bitmapAllocatedPixelWidth
                        || mCurrentBitmapToRender.getHeight() != height) {
                    Log.i(
                            TAG,
                            "Processing ImageReader stream frames for camera "
                                    + mCameraId
                                    + " (frame dimensions: "
                                    + width
                                    + "x"
                                    + height
                                    + ")");

                    mCurrentBitmapToRender =
                            Bitmap.createBitmap(
                                    bitmapAllocatedPixelWidth, height, Bitmap.Config.ARGB_8888);
                    mBitmapDimensionsRect =
                            new Rect(
                                    /* left= */ 0,
                                    /* top= */ 0,
                                    /* right= */ width,
                                    /* bottom= */ height);
                }

                buffer.rewind();
                mCurrentBitmapToRender.copyPixelsFromBuffer(buffer);

                // Create local references of the bitmap and its associated dimensions rect in order
                // to pass for surface rendering (which is outside the current lock).
                bitmapToRender = mCurrentBitmapToRender;
                srcDimensionsRect = mBitmapDimensionsRect;
            } catch (IllegalStateException e) {
                Log.w(TAG, "Failed to acquire or process image - the reader may be closed", e);
                return;
            } catch (Exception e) {
                Log.e(TAG, "Error processing ImageReader frame", e);
                return;
            } finally {
                if (image != null) {
                    image.close();
                }
            }
        }

        if (bitmapToRender != null && srcDimensionsRect != null) {
            renderToSurface(bitmapToRender, srcDimensionsRect);
        }
    }

    private void renderToSurface(Bitmap bitmap, Rect srcDimensionsRect) {
        Canvas canvas = mSurfaceView.getHolder().lockCanvas();
        if (canvas == null) {
            Log.w(TAG, "A canvas is not available to render the frame onto");
            return;
        }

        try {
            mDestinationDimensionsRect.set(
                    /* left= */ 0,
                    /* top= */ 0,
                    /* right= */ canvas.getWidth(),
                    /* bottom= */ canvas.getHeight());
            canvas.drawBitmap(
                    bitmap, srcDimensionsRect, mDestinationDimensionsRect, /* paint= */ null);
        } catch (Exception e) {
            Log.e(TAG, "Error drawing to the canvas", e);
        } finally {
            try {
                mSurfaceView.getHolder().unlockCanvasAndPost(canvas);
            } catch (IllegalArgumentException | IllegalStateException e) {
                Log.w(TAG, "Failed to post to the canvas", e);
            }
        }
    }

    final class SessionStateListener extends CameraCaptureSession.StateCallback {
        @Override
        public void onConfigured(@NonNull CameraCaptureSession session) {
            mCaptureSession = session;
            try {
                mSessionCaptureListener.resetFrameCount();

                if (mIsPrimaryClientConnected) {
                    // For the primary camera, start the stream.
                    mCaptureSession.setRepeatingRequest(
                            mCaptureRequest, mSessionCaptureListener, mSessionHandler);
                } else {
                    // Since this is not a primary camera, and a stream has already started, join
                    // it via the shared capture session.
                    CameraSharedCaptureSession sharedCaptureSession =
                            (CameraSharedCaptureSession) session;
                    Surface targetSurface = getTargetSurface();
                    List<Surface> surfaces = List.of(targetSurface);
                    Executor executor = new SessionExecutor(mSessionHandler);
                    sharedCaptureSession.startStreaming(
                            surfaces, executor, mSessionCaptureListener);
                }

                if (mIsPreviewSessionRequested) {
                    Log.i(
                            TAG,
                            "Successfully started preview session with camera "
                                    + mCameraId
                                    + " using preview flow: "
                                    + mPreviewFlow);
                }
            } catch (CameraAccessException | IllegalStateException | IllegalArgumentException e) {
                Log.e(TAG, "Failed to start camera preview with camera " + mCameraId, e);
            }

            mIsPreviewSessionInitiated = false;
        }

        @Override
        public void onConfigureFailed(@NonNull CameraCaptureSession session) {
            Log.e(TAG, "Failed to configure session with camera " + mCameraId);
            mIsPreviewSessionInitiated = false;
        }
    }

    final class SessionCaptureListener extends CameraCaptureSession.CaptureCallback {
        private final AtomicLong mFrameCount = new AtomicLong(0);

        @Override
        public void onCaptureStarted(
                @NonNull CameraCaptureSession session,
                @NonNull CaptureRequest request,
                long timestamp,
                long frameNumber) {
            // The frame numbers are only meant to be propagated for the ImageReader flow.
            if (mPreviewFlow != PREVIEW_FLOW_TYPE_IMAGE_READER) {
                return;
            }

            if (mExternalCaptureCallback != null) {
                mConfigHandler.post(
                        () -> {
                            if (mExternalCaptureCallback != null) {
                                mExternalCaptureCallback.onCaptureStarted(
                                        session, request, timestamp, frameNumber);
                            }
                        });
            }
        }

        @Override
        public void onCaptureCompleted(
                @NonNull CameraCaptureSession session,
                @NonNull CaptureRequest request,
                @NonNull TotalCaptureResult result) {
            mFrameCount.incrementAndGet();
        }

        public void resetFrameCount() {
            mFrameCount.set(0);
        }

        public long getFrameCount() {
            return mFrameCount.get();
        }
    }
}
