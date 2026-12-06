/*
 * Copyright (C) 2018 The Android Open Source Project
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

package com.android.car.garagemode;

import static com.android.car.internal.ExcludeFromCodeCoverageGeneratedReport.DUMP_INFO;

import android.content.Context;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.proto.ProtoOutputStream;

import com.android.car.CarServiceBase;
import com.android.car.CarServiceUtils;
import com.android.car.internal.ExcludeFromCodeCoverageGeneratedReport;
import com.android.car.internal.util.IndentingPrintWriter;
import android.car.builtin.util.Slogf;

import com.android.car.CarLog;
import com.android.internal.annotations.VisibleForTesting;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Main service container for car Garage Mode.
 * Garage Mode enables idle time in cars.
 */
public class GarageModeService implements CarServiceBase {

    private static final String TAG = CarLog.tagFor(GarageModeService.class);
    private static final String HANDLER_THREAD_NAME = "GarageModeService";
    private static final long HANDLER_TASK_WAIT_TIMEOUT_MS = 5000;

    private final GarageModeController mController;
    private final HandlerThread mHandlerThread = CarServiceUtils.acquireHandlerThread(
            HANDLER_THREAD_NAME);

    public GarageModeService(Context context) {
        this(context, /* controller= */ null);
    }

    @VisibleForTesting
    protected GarageModeService(Context context, GarageModeController controller) {
        mController = (controller != null ? controller
                : new GarageModeController(context, mHandlerThread.getLooper()));
    }

    @VisibleForTesting
    HandlerThread handlerThread() {
        return mHandlerThread;
    }

    @Override
    public void destroy() {
        try {
            CarServiceUtils.releaseHandlerThread(HANDLER_THREAD_NAME);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Initializes GarageMode
     */
    @Override
    public void init() {
        mController.init();
    }

    /**
     * Cleans up GarageMode processes
     */
    @Override
    public void release() {
        mController.release();
    }

    /**
     * Dumps useful information about GarageMode
     * @param writer Where to dump the information
     */
    @Override
    @ExcludeFromCodeCoverageGeneratedReport(reason = DUMP_INFO)
    public void dump(IndentingPrintWriter writer) {
        boolean isActive = mController.isGarageModeActive();
        writer.println("GarageModeInProgress " + isActive);
        mController.dump(writer);
    }

    @Override
    @ExcludeFromCodeCoverageGeneratedReport(reason = DUMP_INFO)
    public void dumpProto(ProtoOutputStream proto) {}

    /**
     * @return whether GarageMode is in progress. Used by {@link com.android.car.ICarImpl}.
     */
    public boolean isGarageModeActive() {
        return mController.isGarageModeActive();
    }

    /**
     * Forces GarageMode to start. Used by {@link com.android.car.ICarImpl}.
     */
    public void forceStartGarageMode() {
        mController.initiateGarageMode(null);
    }

    /**
     * Forces GarageMode to start and waits for the initiation task to be processed on the handler
     * thread. This ensures {@link #isGarageModeActive()} returns the updated state.
     *
     * @throws IllegalStateException if called from the handler thread.
     */
    public void forceStartGarageModeSync() {
        runAndWaitForHandlerTask(
                () -> mController.initiateGarageMode(null),
                "forceStartGarageModeSync",
                "start");
    }

    /**
     * Stops and resets the GarageMode.
     */
    public void stopAndResetGarageMode() {
        mController.resetGarageMode(null);
    }

    /**
     * Stops and resets the GarageMode and waits for the reset task to be processed on the handler
     * thread. This ensures {@link #isGarageModeActive()} returns the updated state.
     *
     * @throws IllegalStateException if called from the handler thread.
     */
    public void stopAndResetGarageModeSync() {
        runAndWaitForHandlerTask(
                () -> mController.resetGarageMode(null),
                "stopAndResetGarageModeSync",
                "reset");
    }

    private void runAndWaitForHandlerTask(
        Runnable submitTask, String callee, String operationName) {
        if (Looper.myLooper() == mController.getHandler().getLooper()) {
            throw new IllegalStateException(
                    "Cannot call " + callee + " from the handler thread");
        }

        submitTask.run();

        CountDownLatch latch = new CountDownLatch(1);
        mController.getHandler().post(latch::countDown);
        try {
            if (!latch.await(HANDLER_TASK_WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                Slogf.w(TAG,
                        "Timed out waiting for GarageMode %s task to complete after %d ms",
                        operationName,
                        HANDLER_TASK_WAIT_TIMEOUT_MS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); // Restore interruption status.
        }
    }
}
