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

package com.google.android.car.samplerearviewservice;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.WindowManager;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

public class SampleRearViewActivity extends Activity {
    public static final String ACTION_STOP_REARVIEW = "STOP_REARVIEW";
    private static final String TAG = "SampleRearViewActivity";
    private CameraManager mCameraManager;
    private TextureView mTextureView;
    private HandlerThread mHandlerThread;
    private Handler mHandler;
    private CameraDevice mCameraDevice;
    private String mCameraId;
    private CaptureRequest.Builder mCaptureRequestBuilder;
    private CameraCaptureSession mCaptureSession;
    private CameraSessionListener mCameraSessionListener;
    private CameraStateListener mCameraStateListener;
    private BroadcastReceiver mBroadcastReceiver;
    private View mRootView;
    private Surface mPreviewSurface;

    /** Flag to prevent multiple concurrent camera open requests. */
    private boolean mOpeningCamera = false;

    /** Flag to track if the preview surface is currently created and valid. */
    private final AtomicBoolean mSurfaceAvailable = new AtomicBoolean(false);

    private final CameraManager.AvailabilityCallback mAvailabilityCallback =
            new CameraManager.AvailabilityCallback() {
                @Override
                public void onCameraAvailable(String cameraId) {
                    Log.d(TAG, "Camera available: " + cameraId);
                    if (mCameraId == null) {
                        discoverRearCameraId();
                    }
                    if (cameraId.equals(mCameraId)) {
                        checkConditionsAndOpen();
                    }
                }

                @Override
                public void onCameraUnavailable(String cameraId) {
                    Log.d(TAG, "Camera unavailable: " + cameraId);
                }
            };

    /**
     * Attempts to find the automotive rear-view camera ID if not already found.
     */
    private void discoverRearCameraId() {
        try {
            String[] cameraIdList = mCameraManager.getCameraIdList();
            if (cameraIdList == null || cameraIdList.length == 0) {
                Log.w(TAG, "No cameras detected. Waiting for a camera to become available.");
                return;
            }

            for (String cameraId : cameraIdList) {
                CameraCharacteristics characteristics =
                        mCameraManager.getCameraCharacteristics(cameraId);
                if (isRearCamera(characteristics) && isRearFacingCamera(characteristics)) {
                    mCameraId = cameraId;
                    break;
                }
            }

            if (mCameraId == null) {
                Log.e(TAG, "Cameras are present, but no EXTERIOR_REAR camera found. Aborting.");
                finish();
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to get camera ID list", e);
        }
    }

    private boolean isRearCamera(CameraCharacteristics characteristics) {
        Integer cameraLocation =
                characteristics.get(CameraCharacteristics.AUTOMOTIVE_LOCATION);
        return cameraLocation != null
                && cameraLocation == CameraCharacteristics.AUTOMOTIVE_LOCATION_EXTERIOR_REAR;
    }

    private boolean isRearFacingCamera(CameraCharacteristics characteristics) {
        int[] cameraLensFacing =
                characteristics.get(CameraCharacteristics.AUTOMOTIVE_LENS_FACING);
        if (cameraLensFacing != null) {
            for (int facing : cameraLensFacing) {
                if (facing == CameraCharacteristics.AUTOMOTIVE_LENS_FACING_EXTERIOR_REAR) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Checks if all conditions are met to open the camera and initiates the process.
     *
     * <p>Conditions include:
     * 1. Camera ID discovered.
     * 2. Camera reported as available by CameraManager.
     * 3. Surface ready for preview.
     */
    private void checkConditionsAndOpen() {
        // Ensure this method, and thus the camera operations it triggers, are always run on
        // the dedicated camera thread.
        if (mHandler == null) {
            return;
        }
        if (Thread.currentThread() != mHandler.getLooper().getThread()) {
            mHandler.post(this::checkConditionsAndOpen);
            return;
        }

        if ((mCameraId == null)
                || !mSurfaceAvailable.get()
                || (mTextureView == null)
                || (mCameraDevice != null)
                || mOpeningCamera) {
            Log.d(TAG, "Conditions not met: mCameraId=" + mCameraId
                    + ", mSurfaceAvailable=" + mSurfaceAvailable.get()
                    + ", mTextureView=" + mTextureView
                    + ", mCameraDevice=" + mCameraDevice
                    + ", mOpeningCamera=" + mOpeningCamera);
            return;
        }
        openCamera();
    }

    /**
     * Initiates the creation of a {@link CameraCaptureSession}.
     *
     * <p>On failure, it triggers a full camera reset and schedules a retry, as a session
     * configuration failure often implies the underlying camera device or service is unstable.
     */
    private void startCaptureSession() {
        if (mCameraDevice == null) {
            Log.e(TAG, "Ignoring startCaptureSession: camera device is null.");
            return;
        }

        SurfaceTexture surfaceTexture =
                mTextureView == null ? null : mTextureView.getSurfaceTexture();
        if (!mSurfaceAvailable.get() || surfaceTexture == null) {
            Log.w(TAG, "Postponing capture session: texture is not ready.");
            return;
        }

        try {
            Log.d(TAG, "Creating capture session");
            mCaptureRequestBuilder =
                    mCameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);

            if (mPreviewSurface != null) {
                mPreviewSurface.release();
            }
            mPreviewSurface = new Surface(surfaceTexture);

            mCaptureRequestBuilder.addTarget(mPreviewSurface);
            List<OutputConfiguration> outputs = new ArrayList<>();
            outputs.add(new OutputConfiguration(mPreviewSurface));
            SessionConfiguration sessionConfig =
                    new SessionConfiguration(
                            SessionConfiguration.SESSION_REGULAR,
                            outputs,
                            new HandlerExecutor(mHandler),
                            mCameraSessionListener);
            CaptureRequest request = mCaptureRequestBuilder.build();
            sessionConfig.setSessionParameters(request);
            mCameraDevice.createCaptureSession(sessionConfig);
        } catch (Exception e) {
            Log.e(TAG, "Failed to start capture session.", e);
            closeCamera();
            resetSurface();
        }
    }

    /**
     * A {@link TextureView.SurfaceTextureListener} that handles the lifecycle events of the {@link
     * TextureView}.
     *
     * <p>This listener is responsible for opening the camera when the texture is created and
     * handling its destruction.
     */
    private final TextureView.SurfaceTextureListener mSurfaceTextureListener =
            new TextureView.SurfaceTextureListener() {
                @Override
                public void onSurfaceTextureAvailable(
                        SurfaceTexture surface, int width, int height) {
                    Log.d(TAG, "Surface texture available");
                    mSurfaceAvailable.set(true);
                    if (mCameraId == null) {
                        discoverRearCameraId();
                    }
                    checkConditionsAndOpen();
                }

                @Override
                public void onSurfaceTextureSizeChanged(
                        SurfaceTexture surface, int width, int height) {
                    Log.i(TAG, "Surface texture size changed to: " + width + "x" + height);
                }

                @Override
                public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
                    Log.d(TAG, "Surface texture destroyed");
                    mSurfaceAvailable.set(false);
                    closeCamera();
                    return true;
                }

                @Override
                public void onSurfaceTextureUpdated(SurfaceTexture surface) {}
            };

    private DisplayManager mDisplayManager;
    private final AtomicBoolean mPreviewRunning = new AtomicBoolean(false);
    private final DisplayManager.DisplayListener mDisplayListener =
            new DisplayManager.DisplayListener() {
                @Override
                public void onDisplayAdded(int displayId) {}

                @Override
                public void onDisplayRemoved(int displayId) {}

                @Override
                public void onDisplayChanged(int displayId) {
                    if (displayId == getDisplayId()) {
                        int state = getDisplay().getState();
                        if (state == Display.STATE_ON) {
                            startPreview();
                        } else {
                            stopPreview();
                        }
                    }
                }
            };

    /**
     * Starts the camera preview.
     *
     * <p>If starting the preview fails, it initiates a full camera and texture reset to recover.
     */
    private void startPreview() {
        if (mCaptureSession == null || mCaptureRequestBuilder == null) {
            Log.e(
                    TAG,
                    "Unable to start the preview without a CaptureSession or"
                            + " CaptureRequestBuilder");
            return;
        }
        if (mPreviewRunning.getAndSet(true)) {
            Log.d(TAG, "Trying to start already running preview.");
            return;
        }
        try {
            mCaptureSession.setRepeatingRequest(mCaptureRequestBuilder.build(), null, mHandler);
            Log.d(TAG, "Preview started");
        } catch (Exception e) {
            Log.w(TAG, "Failed to start camera preview.", e);
            closeCamera();
            resetSurface();
        }
    }

    private void stopPreview() {
        if (!mPreviewRunning.get()) {
            return;
        }
        Log.d(TAG, "Stopping preview");
        if (mCaptureSession != null) {
            try {
                mCaptureSession.stopRepeating();
                Log.d(TAG, "Preview stopped");
            } catch (Exception e) {
                Log.e(TAG, "Failed to stop camera preview.", e);
            }
        }
        mPreviewRunning.set(false);
    }

    /**
     * Closes the current camera device and session, and resets all state flags.
     *
     * <p>This method ensures a clean slate by cancelling any pending retries and nullifying
     * the camera handles.
     */
    private void closeCamera() {
        // Make sure that closeCamera() is always called on the same thread
        if (mHandler != null && Thread.currentThread() != mHandler.getLooper().getThread()) {
            mHandler.post(this::closeCamera);
            return;
        }
        Log.d(TAG, "Closing camera");
        mOpeningCamera = false;
        stopPreview();
        if (mCaptureSession != null) {
            mCaptureSession.close();
            mCaptureSession = null;
        }
        if (mCameraDevice != null) {
            mCameraDevice.close();
            mCameraDevice = null;
        }
        if (mPreviewSurface != null) {
            mPreviewSurface.release();
            mPreviewSurface = null;
        }
    }

    /**
     * Resets the {@link TextureView} by removing and re-adding it to its parent.
     *
     * <p>This is a workaround to force the creation of a fresh {@link android.view.Surface}. When
     * the camera service crashes or a camera device is disconnected, stale streams may remain
     * attached to the existing surface, causing subsequent capture session configurations to fail
     * with a "Surface already has a stream created for it" error. By resetting the TextureView, we
     * ensure a clean state for the next camera open attempt.
     */
    private void resetSurface() {
        Log.d(TAG, "Resetting texture");
        runOnUiThread(
                () -> {
                    if (mTextureView == null || mRootView == null) {
                        return;
                    }
                    android.view.ViewGroup parent =
                            (android.view.ViewGroup) mTextureView.getParent();
                    if (parent != null) {
                        int index = parent.indexOfChild(mTextureView);
                        android.view.ViewGroup.LayoutParams params = mTextureView.getLayoutParams();
                        parent.removeView(mTextureView);
                        parent.addView(mTextureView, index, params);
                    }
                });
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // This flag is required to display the camera feed on top of the lockscreen.
        setShowWhenLocked(true);

        // Inflate the layout that contains the TextureView for the camera preview.
        LayoutInflater inflater = getSystemService(LayoutInflater.class);
        mRootView = inflater.inflate(R.layout.rear_view_activity, null);

        int width = getResources().getDimensionPixelOffset(R.dimen.camera_preview_width);
        int height = getResources().getDimensionPixelOffset(R.dimen.camera_preview_height);

        // In order for this activity to be displayed on a pointer layer, on top of all other
        // applications and UI elements, and to prevent the window from being frozen on user change,
        // we are adding it directly to the WindowManager.
        // The LayoutParams below define the behavior of this overlay.
        WindowManager.LayoutParams params =
                new WindowManager.LayoutParams(
                        width, height,
                        // TYPE_POINTER is a high-level window type that ensures this view
                        // is displayed on top of most other UI elements, including the navigation
                        // bar. This requires INTERNAL_SYSTEM_WINDOW permission.
                        // Note: This is a non-standard use of TYPE_POINTER.
                        // It is specifically chosen because WindowManager
                        // exempts TYPE_POINTER layers from the transition
                        // freeze (screenshot scrim) during user switching,
                        // allowing the camera feed to remain active.
                        // TODO(b/514441629): Revert this workaround once
                        // System UI support is ready.
                        WindowManager.LayoutParams.TYPE_POINTER,
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                        PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.CENTER;

        WindowManager wm = getSystemService(WindowManager.class);
        wm.addView(mRootView, params);

        mTextureView = mRootView.findViewById(R.id.rear_view_camera_preview);
        int rotationAngle =
                getResources().getInteger(R.integer.config_rearviewCameraInPlaneRotationAngle);
        if (rotationAngle != 0) {
            mTextureView.setRotation(rotationAngle);
        }
        mHandlerThread = new HandlerThread("CameraPreviewThread");
        mHandlerThread.start();
        mHandler = new Handler(mHandlerThread.getLooper());
        mCameraStateListener = new CameraStateListener();
        mCameraSessionListener = new CameraSessionListener();
        mCameraManager = getSystemService(CameraManager.class);
        mCameraManager.registerAvailabilityCallback(mAvailabilityCallback, mHandler);
        mTextureView.setSurfaceTextureListener(mSurfaceTextureListener);
        mDisplayManager = getSystemService(DisplayManager.class);
        mDisplayManager.registerDisplayListener(mDisplayListener, mHandler);

        mBroadcastReceiver =
                new BroadcastReceiver() {
                    /**
                     * ActivityManagerService encodes the reason for a request to close system
                     * dialogs with this key.
                     */
                    private static final String EXTRA_DIALOG_CLOSE_REASON = "reason";

                    /**
                     * This string literal is from
                     * com.android.systemui.car.systembar.CarSystemBarButton class.
                     */
                    private static final String DIALOG_CLOSE_REASON_CAR_SYSTEMBAR_BUTTON =
                            "carsystembarbutton";

                    /**
                     * This string literal is from com.android.server.policy.PhoneWindowManager
                     * class.
                     */
                    private static final String DIALOG_CLOSE_REASON_HOME_KEY = "homekey";

                    @Override
                    public void onReceive(Context context, Intent intent) {
                        String action = intent.getAction();
                        if (ACTION_STOP_REARVIEW.equals(action)) {
                            finish();
                        } else if (Intent.ACTION_CLOSE_SYSTEM_DIALOGS.equals(action)) {
                            Bundle extras = intent.getExtras();
                            if (extras != null) {
                                String reason = extras.getString(EXTRA_DIALOG_CLOSE_REASON);
                                if (!DIALOG_CLOSE_REASON_CAR_SYSTEMBAR_BUTTON.equals(reason)
                                        && !DIALOG_CLOSE_REASON_HOME_KEY.equals(reason)) {
                                    Log.i(
                                            TAG,
                                            "Ignore a request to close the system dialog with a"
                                                    + " reason = "
                                                    + reason);
                                    return;
                                }
                                Log.d(TAG, "Requested to close the dialog, reason = " + reason);
                            }
                            finish();
                        } else {
                            Log.e(TAG, "Unexpected intent " + intent);
                        }
                    }
                };
        IntentFilter filter = new IntentFilter();
        filter.addAction(ACTION_STOP_REARVIEW);
        filter.addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS);
        // Because this service runs as the system user (user 0), it needs to be able
        // to receive broadcasts from all users to know when to close (e.g. when a
        // system dialog appears).
        registerReceiverForAllUsers(
                mBroadcastReceiver, filter, null, null, Context.RECEIVER_EXPORTED);
    }

    /**
     * Opens the rear-view camera.
     *
     * <p>This method selects the automotive rear-view camera and initiates the connection.
     *
     * <p>On failure, it schedules a full camera reset and retry.
     */
    private void openCamera() {
        try {
            Log.i(TAG, "Opening camera with ID: " + mCameraId);
            mOpeningCamera = true;
            mCameraManager.openCamera(mCameraId, mCameraStateListener, mHandler);
        } catch (Exception e) {
            Log.e(TAG, "Failed to open camera.", e);
            closeCamera();
        }
    }

    public static class HandlerExecutor implements Executor {
        private final Handler mHandler;

        public HandlerExecutor(Handler handler) {
            mHandler = handler;
        }

        @Override
        public void execute(Runnable runCmd) {
            mHandler.post(runCmd);
        }
    }

    /**
     * A CameraDevice.StateCallback that handles the state changes of the camera device.
     *
     * <p>This listener is responsible for creating the camera capture session when the camera is
     * opened and handling disconnection and error scenarios by attempting to reconnect.
     */
    class CameraStateListener extends CameraDevice.StateCallback {

        @Override
        public void onOpened(CameraDevice camera) {
            Log.d(TAG, "Camera opened");
            mCameraDevice = camera;
            mOpeningCamera = false;
            if (!mSurfaceAvailable.get()) {
                Log.w(TAG, "Camera opened but surface no longer ready. Closing.");
                closeCamera();
                return;
            }
            startCaptureSession();
        }

        @Override
        public void onDisconnected(CameraDevice camera) {
            Log.w(TAG, "Camera disconnected, waiting for reconnection.");
            closeCamera();
        }

        @Override
        public void onError(CameraDevice camera, int error) {
            Log.w(TAG, "Camera error " + error + ", resetting surface for recovery.");
            closeCamera();
            resetSurface();
        }

        @Override
        public void onClosed(CameraDevice camera) {
            Log.d(TAG, "Camera closed");
        }
    }

    /**
     * A {@link CameraCaptureSession.StateCallback} that handles the state changes of the camera
     * capture session.
     *
     * <p>This listener starts the preview once configured, or triggers a texture reset if
     * configuration fails to clear stale streams.
     */
    class CameraSessionListener extends CameraCaptureSession.StateCallback {

        @Override
        public void onConfigured(CameraCaptureSession session) {
            mCaptureSession = session;
            startPreview();
        }

        @Override
        public void onConfigureFailed(CameraCaptureSession session) {
            Log.e(TAG, "Camera capture session configuration failed. "
                    + "Closing camera and resetting texture.");
            closeCamera();
            resetSurface();
        }

        @Override
        public void onClosed(CameraCaptureSession session) {
            Log.i(TAG, "Camera capture session closed");
        }
    }

    /**
     * Cleans up all the resources used by the activity.
     *
     * <p>This method is called when the activity is being destroyed and is responsible for
     * releasing the camera, capture session, handler thread, and broadcast receiver to prevent
     * memory leaks.
     */
    @Override
    protected void onDestroy() {
        try {
            // Unregister listeners first to avoid callbacks during/after destruction
            if (mCameraManager != null) {
                mCameraManager.unregisterAvailabilityCallback(mAvailabilityCallback);
            }

            if (mDisplayManager != null) {
                mDisplayManager.unregisterDisplayListener(mDisplayListener);
            }

            if (mBroadcastReceiver != null) {
                unregisterReceiver(mBroadcastReceiver);
            }

            closeCamera();

            // Safely quit the handler thread.
            if (mHandlerThread != null) {
                mHandlerThread.quitSafely();
                mHandlerThread.join();
            }
            mHandler = null;
            mCameraSessionListener = null;
            // Remove the view from the window manager.
            if (mRootView != null) {
                WindowManager wm = getSystemService(WindowManager.class);
                wm.removeView(mRootView);
            }

            super.onDestroy();
        } catch (Exception e) {
            // This can happen if the thread is interrupted while joining.
            Log.e(TAG, "Error during onDestroy cleanup", e);
        }
    }
}
