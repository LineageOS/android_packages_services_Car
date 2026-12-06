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
package com.android.wm.shell.automotive.mumd.host;

import static com.android.wm.shell.automotive.mumd.common.AutoWmShellUtils.isDriverMUMDScalableUIEnabled;

import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.UserHandle;
import android.util.Log;

/**
 * Host service to connect with proxy.
 *
 * Service is just used for connection. Actual implementation is in CarWmShellHost.
 */
public class CarWmShellHostService extends Service {
    private static final String TAG = CarWmShellHostService.class.getSimpleName();
    private static final boolean DEBUG = Build.isDebuggable();

    public CarWmShellHostService() {}

    @Override
    public IBinder onBind(Intent intent) {
        if (DEBUG) {
            Log.d(TAG, "onBind: getCallingUserId=" + UserHandle.getCallingUserId());
        }
        return CarWmShellHostInjector.getHost();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        if (DEBUG) {
            Log.d(TAG, "onCreate");
        }

        if (!isDriverMUMDScalableUIEnabled()) {
            Log.i(TAG, "Host can not be executed on none driver SysUI.");
            stopSelf();
        }
    }
}
