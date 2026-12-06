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

package android.car.builtin.app;

import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.annotation.UserIdInt;
import android.content.ComponentName;
import android.content.Context;
import android.os.RemoteException;
import android.service.notification.NotificationListenerService;

/**
 * Helper for Notification APIs.
 */
@SystemApi(client = SystemApi.Client.MODULE_LIBRARIES)
public final class NotificationHelper {

    private NotificationHelper() {
        throw new UnsupportedOperationException("contains only static members");
    }

    /**
     * Registers the listener as a system service.
     */
    public static void registerAsSystemService(@NonNull Context context,
            @NonNull NotificationListenerService listener, @NonNull ComponentName componentName,
            @UserIdInt int currentUser) throws RemoteException {
        listener.registerAsSystemService(context, componentName, currentUser);
    }

    /**
     * Unregisters the listener as a system service.
     */
    public static void unregisterAsSystemService(@NonNull NotificationListenerService listener)
            throws RemoteException {
        listener.unregisterAsSystemService();
    }
}
