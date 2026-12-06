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

import com.android.wm.shell.automotive.AutoLayoutManager;
import com.android.wm.shell.automotive.AutoTaskRepository;
import com.android.wm.shell.automotive.mumd.remote.internal.RootTaskDisplayAreaOrganizerProxy;
import com.android.wm.shell.automotive.mumd.remote.internal.ShellTaskOrganizerProxy;

/**
 * Passenger-side AutoLayoutManager
 */
@FlaggedApi(FLAG_ENABLE_MUMD_CAR_WM_SHELL)
public class RemoteAutoLayoutManager extends AutoLayoutManager {
    private static final String TAG = RemoteAutoLayoutManager.class.getSimpleName();

    public RemoteAutoLayoutManager(ShellTaskOrganizerProxy shellTaskOrganizer,
            AutoTaskRepository autoTaskRepository,
            RootTaskDisplayAreaOrganizerProxy rootTaskDisplayAreaOrganizer) {
        super(shellTaskOrganizer, autoTaskRepository, rootTaskDisplayAreaOrganizer);
    }
}
