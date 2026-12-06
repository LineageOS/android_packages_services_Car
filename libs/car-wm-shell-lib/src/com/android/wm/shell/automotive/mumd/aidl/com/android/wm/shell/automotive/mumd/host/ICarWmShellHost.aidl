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

import android.app.ActivityManager.RunningTaskInfo;
import android.view.SurfaceControl;
import android.view.SurfaceControlViewHost;
import android.window.DisplayAreaInfo;
import android.window.TaskAppearedInfo;
import android.window.TaskCreationParams;
import android.window.WindowContainerTransaction;

import com.android.wm.shell.automotive.mumd.remote.internal.IStartTransitionResult;

/**
* Remote interface for CarWmShellHost.
* See {@link com.android.wm.shell.automotive.mumd.host.CarWmShellHost}
*/
interface ICarWmShellHost {
    /* For proxy book-keeping on host side */
    void updateDisplayIdsForUser(int userId, in int[] displayIds);
    void addProxy(int userId, IBinder proxy);
    void onAutoDecorAdded(in SurfaceControlViewHost.SurfacePackage surfacePackage);
    void onAutoDecorRemoved(in SurfaceControlViewHost.SurfacePackage surfacePackage);

    /* For Transitions */
    void startTransition(int type, in WindowContainerTransaction wct,
            in IStartTransitionResult callback);
    void addHandler(IBinder handler);

    /* For ShellTaskOrganizer */
    TaskAppearedInfo createTask(in TaskCreationParams params, IBinder listener);
    List<RunningTaskInfo> getRunningTasks();
    List<RunningTaskInfo> getRunningTasksForDisplay(int displayId);

    /* For RootTaskDisplayAreaOrganizer */
    SurfaceControl getDisplayAreaLeash(int displayId);
    DisplayAreaInfo getDisplayAreaInfo(int displayId);
}
