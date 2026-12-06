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
import android.os.IBinder;
import android.window.TransitionInfo;

import com.android.wm.shell.automotive.AutoTaskRepository;
import com.android.wm.shell.automotive.AutoTaskStackControllerImpl;
import com.android.wm.shell.automotive.AutoWmShellCommandHandler;
import com.android.wm.shell.automotive.mumd.host.AutoTransitionHandlerMediator;
import com.android.wm.shell.automotive.mumd.remote.internal.RootTaskDisplayAreaOrganizerProxy;
import com.android.wm.shell.automotive.mumd.remote.internal.ShellTaskOrganizerProxy;
import com.android.wm.shell.automotive.mumd.remote.internal.TransitionsProxy;
import com.android.wm.shell.common.ShellExecutor;

/**
 * Passenger-side AutoTaskStackControllerImpl
 */
@FlaggedApi(FLAG_ENABLE_MUMD_CAR_WM_SHELL)
public class RemoteAutoTaskStackControllerImpl extends AutoTaskStackControllerImpl {
    private static final String TAG = RemoteAutoTaskStackControllerImpl.class.getSimpleName();

    public RemoteAutoTaskStackControllerImpl(ShellTaskOrganizerProxy taskOrganizer,
            ShellExecutor shellMainThread, TransitionsProxy transitions,
            RootTaskDisplayAreaOrganizerProxy rootTdaOrganizer, Context context,
            AutoTaskRepository autoTaskRepository, AutoTransitionHandlerMediator handlerMediator,
            AutoWmShellCommandHandler unused) {
        super(taskOrganizer, shellMainThread, transitions, rootTdaOrganizer, context,
                autoTaskRepository, handlerMediator, unused);
    }

    /**
     * Checks if the animation can be started for the given transition.
     */
    public boolean canStartAnimation(IBinder transition, TransitionInfo info) {
        return getAutoTransitionHandlerDelegate().canStartAnimation(transition, info);
    }
}
