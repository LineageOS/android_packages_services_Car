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

import com.android.wm.shell.automotive.AutoCaptionController;
import com.android.wm.shell.automotive.AutoDecorManager;
import com.android.wm.shell.automotive.AutoLayoutManager;
import com.android.wm.shell.automotive.AutoTaskRepository;
import com.android.wm.shell.automotive.AutoTaskStackController;
import com.android.wm.shell.automotive.AutoTaskStackTransaction;
import com.android.wm.shell.dagger.WMSingleton;

import dagger.Lazy;

import javax.inject.Inject;

/**
 * AutoWmShellCommandHandler for passenger
 */
@FlaggedApi(FLAG_ENABLE_MUMD_CAR_WM_SHELL)
@WMSingleton
public class RemoteAutoWmShellCommandHandler {
    private static final String TAG = RemoteAutoWmShellCommandHandler.class.getSimpleName();
    private static final boolean DEBUG = true;

    private final Lazy<AutoTaskStackController> mAutoTaskStackController;
    private AutoTaskStackTransaction mTmpAutoTaskStackTransaction;

    @Inject
    public RemoteAutoWmShellCommandHandler(Lazy<AutoTaskStackController> autoTaskStackController,
            AutoTaskRepository taskRepository, AutoDecorManager autoDecorManager,
            AutoLayoutManager autoLayoutManager, AutoCaptionController autoCaptionController) {
        mAutoTaskStackController = autoTaskStackController;
    }
}
