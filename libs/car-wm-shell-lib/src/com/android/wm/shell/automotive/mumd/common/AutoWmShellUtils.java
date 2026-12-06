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
package com.android.wm.shell.automotive.mumd.common;

import static com.android.wm.shell.Flags.enableAutoTaskStackController;
import static com.android.wm.shell.automotive.Flags.enableMumdCarWmShell;

import android.app.ActivityManager;
import android.car.SyncResultCallback;
import android.content.Context;
import android.os.Handler;
import android.os.Parcel;
import android.os.Process;
import android.os.UserHandle;
import android.os.UserManager;
import android.util.Log;
import android.view.SurfaceControl;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * A utility class for car-wm-shell
 */
public class AutoWmShellUtils {
    private static final String TAG = AutoWmShellUtils.class.getSimpleName();

    // Timeout value for waiting to receive the sync result (10s)
    private static final int GET_RESULT_TIMEOUT = 10_000;

    public static boolean isMUMDScalableUIEnabled() {
        return enableAutoTaskStackController()
                && enableMumdCarWmShell()
                && UserManager.isVisibleBackgroundFullUsersEnabled();
    }

    /**
     * Returns whether the driver MUMD scalable UI is enabled.
     */
    public static boolean isDriverMUMDScalableUIEnabled() {
        UserHandle userHandle = Process.myUserHandle();
        return isMUMDScalableUIEnabled()
                && !UserManager.isVisibleBackgroundFullUsersOnDefaultDisplayEnabled()
                && userHandle.isSystem();
    }

    /**
     * Returns whether the secondary MUMD scalable UI is enabled.
     */
    public static boolean isSecondaryMUMDScalableUIEnabled() {
        UserHandle userHandle = Process.myUserHandle();
        return isMUMDScalableUIEnabled() && !userHandle.isSystem()
                && userHandle.getIdentifier() != ActivityManager.getCurrentUser();
    }

    /**
     * Returns the main display ID assigned to the specified user.
     */
    public static int getMainDisplayIdAssignedToUser(Context context, int userId) {
        Context userContext = context.createContextAsUser(UserHandle.of(userId), 0);
        return UserManager.get(userContext).getMainDisplayIdAssignedToUser();
    }

    /**
     * A utility method for receiving a synchronized result.
     *
     * It is executed at the very beginning of the handler to make it appear as if the behavior is
     * linked to the previous call. It utilizes {@link SyncResultCallback} to manage waiting and
     * returning result. Since this method may return null due to a timeout, appropriate handling
     * should be implemented at the call site.
     *
     * @param handler The Handler that executes the callback.
     * @param callback The callback that is executed on handler.
     * @param name The call site where it is called from.
     */
    public static <T> T getSyncResult(Handler handler, Supplier<T> callback, String name) {
        SyncResultCallback<T> resultCallback = new SyncResultCallback<>();
        if (handler.getLooper().isCurrentThread()) {
            resultCallback.onResult(callback.get());
        } else {
            handler.post(() -> resultCallback.onResult(callback.get()));
        }
        try {
            return (T) resultCallback.get(GET_RESULT_TIMEOUT, TimeUnit.MILLISECONDS);
        } catch (TimeoutException | InterruptedException ie) {
            Log.e(TAG, "Failed to get result for callback: " + name, ie);
            return null;
        }
    }

    /**
     * A method that does not return a value from getSyncResult.
     * See {@link AutoWmShellUtils#getSyncResult(Handler, Supplier, String)}
     *
     */
    public static void getSyncResult(Handler handler, Runnable callback, String name) {
        SyncResultCallback<Void> resultCallback = new SyncResultCallback<>();
        if (handler.getLooper().isCurrentThread()) {
            callback.run();
            resultCallback.onResult(null);
        } else {
            handler.post(() -> {
                callback.run();
                resultCallback.onResult(null);
            });
        }
        try {
            resultCallback.get(GET_RESULT_TIMEOUT, TimeUnit.MILLISECONDS);
        } catch (TimeoutException | InterruptedException ie) {
            Log.e(TAG, "Failed to get result for callback: " + name, ie);
        }
    }

    public static SurfaceControl.Transaction copyTransaction(SurfaceControl.Transaction orig) {
        if (orig == null) {
            return null;
        }

        Parcel parcel = Parcel.obtain();
        try {
            orig.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            return SurfaceControl.Transaction.CREATOR.createFromParcel(parcel);
        } finally {
            parcel.recycle();
        }
    }
}
