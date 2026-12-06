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

import static com.android.wm.shell.automotive.Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL;

import android.annotation.FlaggedApi;
import android.app.ActivityManager.RunningTaskInfo;
import android.os.RemoteException;
import android.util.Log;
import android.view.SurfaceControl;

import com.android.wm.shell.ShellTaskOrganizer.TaskListener;
import com.android.wm.shell.automotive.mumd.remote.internal.ITaskListener;

/**
 * A TaskListener that wraps an ITaskListener.
 *
 * When a Root task is created by the ShellTaskOrganizer, this task listener is registered
 * alongside it. Instantiated on the host side, it internally holds an ITaskListener connected to
 * a Proxy. All task-related callbacks invoke this ITaskListener.
 */
@FlaggedApi(FLAG_ENABLE_MUMD_CAR_WM_SHELL)
public class RemoteTaskListenerWrapper implements TaskListener {
    private static final String TAG = RemoteTaskListenerWrapper.class.getSimpleName();

    private ITaskListener mRemoteTaskListener;

    public RemoteTaskListenerWrapper(ITaskListener remoteTaskListener) {
        mRemoteTaskListener = remoteTaskListener;
    }

    @Override
    public void onTaskAppeared(RunningTaskInfo taskInfo, SurfaceControl leash) {
        try {
            mRemoteTaskListener.onTaskAppeared(taskInfo, leash);
        } catch (RemoteException re) {
            Log.e(TAG, "Failed to onTaskAppeared", re);
        }
    }

    @Override
    public void onTaskInfoChanged(RunningTaskInfo taskInfo) {
        try {
            mRemoteTaskListener.onTaskInfoChanged(taskInfo);
        } catch (RemoteException re) {
            Log.e(TAG, "Failed to onTaskInfoChanged", re);
        }
    }

    @Override
    public void onTaskVanished(RunningTaskInfo taskInfo) {
        try {
            mRemoteTaskListener.onTaskVanished(taskInfo);
        } catch (RemoteException re) {
            Log.e(TAG, "Failed to onTaskVanished", re);
        }
    }

    @Override
    public void onBackOnTaskRoot(RunningTaskInfo taskInfo,
            boolean isFromMoveActivityTaskToBack, boolean isOptInOnBackInvoked,
            boolean hasOpaqueSibling) {
        try {
            mRemoteTaskListener.onBackOnTaskRoot(taskInfo, isFromMoveActivityTaskToBack,
                    isOptInOnBackInvoked, hasOpaqueSibling);
        } catch (RemoteException re) {
            Log.e(TAG, "Failed to onBackOnTaskRoot", re);
        }
    }

    @Override
    public void reparentChildSurfaceToTask(int taskId, SurfaceControl sc,
            SurfaceControl.Transaction t) {
        try {
            mRemoteTaskListener.reparentChildSurfaceToTask(taskId, sc, t);
        } catch (RemoteException re) {
            Log.e(TAG, "Failed to reparentChildSurfaceToTask", re);
        }
    }
}
