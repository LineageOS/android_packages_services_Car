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
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.os.Handler;
import android.os.IBinder;
import android.window.WindowContainerTransaction;

import com.android.wm.shell.RootTaskDisplayAreaOrganizer;
import com.android.wm.shell.ShellTaskOrganizer;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.common.DisplayInsetsController;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.dagger.WMSingleton;
import com.android.wm.shell.desktopmode.DesktopTasksController;
import com.android.wm.shell.shared.TransactionPool;
import com.android.wm.shell.shared.annotations.ShellAnimationThread;
import com.android.wm.shell.shared.annotations.ShellMainThread;
import com.android.wm.shell.sysui.ShellCommandHandler;
import com.android.wm.shell.sysui.ShellController;
import com.android.wm.shell.sysui.ShellInit;
import com.android.wm.shell.transition.FocusTransitionObserver;
import com.android.wm.shell.transition.HomeTransitionObserver;
import com.android.wm.shell.transition.TransitionLeashManager;
import com.android.wm.shell.transition.Transitions;

import dagger.Lazy;

import java.util.Optional;

import javax.inject.Inject;

/**
 * Proxy class that inherits Transitions.
 *
 * This is used only on passenger side, and overrides necessary methods to route it to the host.
 */
@FlaggedApi(FLAG_ENABLE_MUMD_CAR_WM_SHELL)
@WMSingleton
public class TransitionsProxy extends Transitions {
    private static final String TAG = TransitionsProxy.class.getSimpleName();

    private CarWmShellProxy mProxy;

    @Inject
    public TransitionsProxy(
            @NonNull Context context,
            @NonNull ShellInit shellInit,
            @Nullable ShellCommandHandler shellCommandHandler,
            @NonNull ShellController shellController,
            @NonNull ShellTaskOrganizer organizer,
            @NonNull TransactionPool pool,
            @NonNull DisplayController displayController,
            @NonNull DisplayInsetsController displayInsetsController,
            @ShellMainThread ShellExecutor mainExecutor,
            @ShellMainThread Handler mainHandler,
            @ShellAnimationThread ShellExecutor animExecutor,
            @ShellAnimationThread Handler animHandler,
            @NonNull TransitionLeashManager transitionLeashManager,
            @NonNull RootTaskDisplayAreaOrganizer rootTDAOrganizer,
            @NonNull HomeTransitionObserver homeTransitionObserver,
            @NonNull FocusTransitionObserver focusTransitionObserver,
            @NonNull Lazy<Optional<DesktopTasksController>> desktopTasksController,
            CarWmShellProxy proxy) {
        super(context, shellInit, shellCommandHandler, shellController, organizer, pool,
                displayController, displayInsetsController, mainExecutor, mainHandler, animExecutor,
                animHandler, transitionLeashManager, rootTDAOrganizer, homeTransitionObserver,
                focusTransitionObserver, desktopTasksController);
        mProxy = proxy;
    }

    @Override
    @NonNull
    public IBinder startTransition(int type, @NonNull WindowContainerTransaction wct,
            TransitionHandler handler) {
        return mProxy.startTransition(type, wct);
    }

    @Override
    public void addHandler(TransitionHandler handler) {
        mProxy.addHandler(handler);
    }
}
