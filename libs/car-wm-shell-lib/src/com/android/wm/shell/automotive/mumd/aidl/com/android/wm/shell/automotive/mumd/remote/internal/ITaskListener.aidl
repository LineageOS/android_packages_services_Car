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
package com.android.wm.shell.automotive.mumd.remote.internal;

import android.app.ActivityManager.RunningTaskInfo;
import android.view.SurfaceControl;

/**
* Remote interface for TaskListener.
*
* A remote object created on the proxy side and passed to the host through
* {@link ShellTaskOrganizerProxy#createTask(TaskCreationParams, TaskListener)}
*
* On the host side, this object is wrapped in a RemoteTaskListenerWrapper, which is then registered
* with wm-shell. All task-related callbacks are executed via this remote object.
*/
interface ITaskListener {
    oneway void onTaskAppeared(in RunningTaskInfo taskInfo, in SurfaceControl leash);
    oneway void onTaskInfoChanged(in RunningTaskInfo taskInfo);
    oneway void onTaskVanished(in RunningTaskInfo taskInfo);
    oneway void onBackOnTaskRoot(in RunningTaskInfo taskInfo, boolean isFromMoveActivityTaskToBack,
            boolean isOptInOnBackInvoked, boolean hasOpaqueSibling);

    //TODO: Check it whether really needed or not.
    //void attachChildSurfaceToTask(int taskId, SurfaceControl.Builder b);

    oneway void reparentChildSurfaceToTask(int taskId, in SurfaceControl sc,
                    in SurfaceControl.Transaction t);
}
