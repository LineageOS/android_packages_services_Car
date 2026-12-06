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

import static com.android.wm.shell.automotive.Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL;

import android.annotation.FlaggedApi;
import android.app.ActivityManager.RunningTaskInfo;
import android.window.TaskAppearedInfo;
import android.window.TaskCreationParams;

import com.android.wm.shell.ShellTaskOrganizer;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.compatui.api.CompatUIHandler;
import com.android.wm.shell.recents.RecentTasksController;
import com.android.wm.shell.shared.annotations.ShellMainThread;
import com.android.wm.shell.sysui.ShellCommandHandler;
import com.android.wm.shell.sysui.ShellInit;
import com.android.wm.shell.unfold.UnfoldAnimationController;

import java.util.ArrayList;
import java.util.Optional;

import javax.inject.Inject;

/**
 * Proxy class that inherits ShellTaskOrganizer.
 *
 * This is used only on passenger side, and overrides necessary methods to route it to the host.
 */
@FlaggedApi(FLAG_ENABLE_MUMD_CAR_WM_SHELL)
public class ShellTaskOrganizerProxy extends ShellTaskOrganizer {
    private static final String TAG = ShellTaskOrganizerProxy.class.getSimpleName();

    private CarWmShellProxy mProxy;

    @Inject
    public ShellTaskOrganizerProxy(ShellInit shellInit,
            ShellCommandHandler shellCommandHandler,
            RootTaskDisplayAreaOrganizerProxy rootTaskDisplayAreaOrganizer,
            Optional<CompatUIHandler> compatUI,
            Optional<UnfoldAnimationController> unfoldAnimationController,
            Optional<RecentTasksController> recentTasks,
            @ShellMainThread ShellExecutor mainExecutor,
            CarWmShellProxy proxy) {
        super(shellInit, shellCommandHandler, rootTaskDisplayAreaOrganizer,
                null /* taskOrganizerController */, compatUI.orElse(null),
                unfoldAnimationController, recentTasks, mainExecutor);
        mProxy = proxy;
    }

    @Override
    public TaskAppearedInfo createTask(TaskCreationParams params, TaskListener listener) {
        return mProxy.createTask(params, listener);
    }

    @Override
    public ArrayList<RunningTaskInfo> getRunningTasks() {
        return (ArrayList) mProxy.getRunningTasks();
    }

    @Override
    public ArrayList<RunningTaskInfo> getRunningTasks(int displayId) {
        return (ArrayList) mProxy.getRunningTasks(displayId);
    }
}
