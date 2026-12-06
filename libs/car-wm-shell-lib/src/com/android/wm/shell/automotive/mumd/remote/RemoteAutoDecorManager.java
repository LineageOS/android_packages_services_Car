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
package com.android.wm.shell.automotive.mumd.remote;

import static com.android.wm.shell.automotive.Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL;

import android.annotation.FlaggedApi;
import android.content.Context;
import android.view.SurfaceControlViewHost;
import android.view.SurfaceControlViewHost.SurfacePackage;

import androidx.annotation.NonNull;

import com.android.wm.shell.automotive.AutoDecor;
import com.android.wm.shell.automotive.AutoDecorManager;
import com.android.wm.shell.automotive.AutoTaskRepository;
import com.android.wm.shell.automotive.mumd.remote.internal.CarWmShellProxy;
import com.android.wm.shell.automotive.mumd.remote.internal.RootTaskDisplayAreaOrganizerProxy;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.shared.annotations.ShellMainThread;

/**
 * Passenger-side AutoDecorManager
 */
@FlaggedApi(FLAG_ENABLE_MUMD_CAR_WM_SHELL)
public class RemoteAutoDecorManager extends AutoDecorManager {
    private static final String TAG = RemoteAutoDecorManager.class.getSimpleName();

    private CarWmShellProxy mProxy;

    public RemoteAutoDecorManager(Context context, DisplayController displayController,
            RootTaskDisplayAreaOrganizerProxy rootTdaOrganizer,
            AutoTaskRepository autoTaskRepository, CarWmShellProxy proxy) {
        super(context, displayController, rootTdaOrganizer, autoTaskRepository);
        mProxy = proxy;
    }

    /**
     * Adds an AutoDecor to the Default Task display Area of the given display.
     *
     * This implementation first delegates the attachment to the superclass.
     * If the {@link AutoDecor} contains a valid {@link SurfaceControlViewHost},
     * its {@link SurfacePackage} is extracted and registered with
     * the proxy service for cross-process management.
     *
     * @param autoDecor The AutoDecor to add.
     * @param displayId display where decor needs to be added.
     */
    @Override
    @ShellMainThread
    public void attachAutoDecorToDisplay(@NonNull AutoDecor autoDecor, int displayId) {
        super.attachAutoDecorToDisplay(autoDecor, displayId);
        SurfaceControlViewHost viewHost = autoDecor.getViewHost();
        if (viewHost != null) {
            SurfaceControlViewHost.SurfacePackage surfacePackage = viewHost.getSurfacePackage();
            if (surfacePackage != null) {
                mProxy.onAutoDecorAdded(surfacePackage);
            }
        }
    }

    /**
     * Deletes an AutoDecor from the manager.
     *
     * Before delegating to the superclass, this method extracts the
     * {@link SurfacePackage} from the {@link AutoDecor} and unregisters
     * it from the proxy service. This ensures that any cross-process surface references are
     * properly cleaned up before the decor is destroyed.
     *
     * @param autoDecor The AutoDecor to remove.
     */
    @Override
    @ShellMainThread
    public void removeAutoDecor(@NonNull AutoDecor autoDecor) {
        SurfaceControlViewHost viewHost = autoDecor.getViewHost();
        if (viewHost != null) {
            SurfaceControlViewHost.SurfacePackage surfacePackage = viewHost.getSurfacePackage();
            if (surfacePackage != null) {
                mProxy.onAutoDecorRemoved(surfacePackage);
            }
        }
        super.removeAutoDecor(autoDecor);
    }
}
