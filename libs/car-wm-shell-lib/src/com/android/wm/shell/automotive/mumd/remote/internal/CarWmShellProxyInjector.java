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

/**
 * Injector for wm-shell objects on the passenger side that use the proxy.
 *
 * Although wm-shell is also available on the passenger side, it does not actually operate since it
 * does not go through the initialization process. However, for some wm-shell classes used in the
 * scalable UI, actual functionality needs to be provided via proxy-host routing. To achieve this,
 * we adopted an inheritance structure—for example, by creating a TransitionsProxy class that
 * extends Transitions and internally contains a CarWmShellProxy object. Through this inheritance
 * structure, only the required methods can be overridden to use the Proxy. This injector is
 * implemented to inject the necessary wm-shell-proxy objects into each car-wm-shell class
 * as needed.
 */
@FlaggedApi(FLAG_ENABLE_MUMD_CAR_WM_SHELL)
public class CarWmShellProxyInjector {
    private ShellTaskOrganizerProxy mShellTaskOrganizer;
    private RootTaskDisplayAreaOrganizerProxy mRootTaskDisplayAreaOrganizer;
    private TransitionsProxy mTransitions;

    /**
     * Empty Injector for Driver
     */
    public CarWmShellProxyInjector() {}

    public CarWmShellProxyInjector(ShellTaskOrganizerProxy shellTaskOrganizer,
            RootTaskDisplayAreaOrganizerProxy rootTaskDisplayAreaOrganizer,
            TransitionsProxy transitions) {
        mShellTaskOrganizer = shellTaskOrganizer;
        mRootTaskDisplayAreaOrganizer = rootTaskDisplayAreaOrganizer;
        mTransitions = transitions;
    }

    public ShellTaskOrganizerProxy getShellTaskOrganizerProxy() {
        return mShellTaskOrganizer;
    }

    public RootTaskDisplayAreaOrganizerProxy getRootTaskDisplayAreaOrganizerProxy() {
        return mRootTaskDisplayAreaOrganizer;
    }

    public TransitionsProxy getTransitions() {
        return mTransitions;
    }
}
