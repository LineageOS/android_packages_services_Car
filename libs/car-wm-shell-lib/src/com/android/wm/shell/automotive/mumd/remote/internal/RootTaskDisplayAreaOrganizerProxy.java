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
import android.content.Context;
import android.view.SurfaceControl;
import android.window.DisplayAreaInfo;

import androidx.annotation.NonNull;

import com.android.wm.shell.RootTaskDisplayAreaOrganizer;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.shared.annotations.ShellMainThread;
import com.android.wm.shell.sysui.ShellInit;

import javax.inject.Inject;

/**
 * Proxy class that inherits RootTaskDisplayAreaOrganizer.
 *
 * This is used only on passenger side, and overrides necessary methods to route it to the host.
 */
@FlaggedApi(FLAG_ENABLE_MUMD_CAR_WM_SHELL)
public class RootTaskDisplayAreaOrganizerProxy extends RootTaskDisplayAreaOrganizer {
    private static final String TAG = RootTaskDisplayAreaOrganizerProxy.class.getSimpleName();

    private CarWmShellProxy mProxy;

    @Inject
    public RootTaskDisplayAreaOrganizerProxy(@ShellMainThread ShellExecutor mainExecutor,
            @NonNull Context context, @NonNull ShellInit shellInit, CarWmShellProxy proxy) {
        super(mainExecutor, context, shellInit);
        mProxy = proxy;
    }

    @Override
    public SurfaceControl getDisplayAreaLeash(int displayId) {
        return mProxy.getDisplayAreaLeash(displayId);
    }

    @Override
    public DisplayAreaInfo getDisplayAreaInfo(int displayId) {
        return mProxy.getDisplayAreaInfo(displayId);
    }
}
