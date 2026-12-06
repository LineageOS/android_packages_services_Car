/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.wm.shell.automotive;

import static com.android.wm.shell.automotive.mumd.common.AutoWmShellUtils.isDriverMUMDScalableUIEnabled;
import static com.android.wm.shell.automotive.mumd.common.AutoWmShellUtils.isSecondaryMUMDScalableUIEnabled;

import android.content.Context;

import androidx.annotation.NonNull;

import com.android.wm.shell.RootTaskDisplayAreaOrganizer;
import com.android.wm.shell.ShellTaskOrganizer;
import com.android.wm.shell.automotive.mumd.host.AutoTransitionHandlerMediator;
import com.android.wm.shell.automotive.mumd.host.CarWmShellHost;
import com.android.wm.shell.automotive.mumd.host.CarWmShellHostInjector;
import com.android.wm.shell.automotive.mumd.remote.RemoteAutoCaptionController;
import com.android.wm.shell.automotive.mumd.remote.RemoteAutoDecorManager;
import com.android.wm.shell.automotive.mumd.remote.RemoteAutoLayoutManager;
import com.android.wm.shell.automotive.mumd.remote.RemoteAutoTaskRepository;
import com.android.wm.shell.automotive.mumd.remote.RemoteAutoTaskStackControllerImpl;
import com.android.wm.shell.automotive.mumd.remote.internal.CarWmShellProxy;
import com.android.wm.shell.automotive.mumd.remote.internal.CarWmShellProxyInjector;
import com.android.wm.shell.automotive.mumd.remote.internal.RootTaskDisplayAreaOrganizerProxy;
import com.android.wm.shell.automotive.mumd.remote.internal.ShellTaskOrganizerProxy;
import com.android.wm.shell.automotive.mumd.remote.internal.TransitionsProxy;
import com.android.wm.shell.automotive.visibilitybarrier.VisibilityBarrierModule;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.compatui.letterbox.DelegateLetterboxTransitionObserver;
import com.android.wm.shell.compatui.letterbox.LetterboxCommandHandler;
import com.android.wm.shell.compatui.letterbox.config.IgnoreLetterboxDependenciesHelper;
import com.android.wm.shell.compatui.letterbox.config.LetterboxDependenciesHelper;
import com.android.wm.shell.compatui.letterbox.lifecycle.LetterboxCleanupAdapter;
import com.android.wm.shell.compatui.letterbox.state.LetterboxTaskListenerAdapter;
import com.android.wm.shell.dagger.LetterboxModule;
import com.android.wm.shell.dagger.ShellCreateTriggerOverride;
import com.android.wm.shell.dagger.WMSingleton;
import com.android.wm.shell.shared.annotations.ShellMainThread;
import com.android.wm.shell.transition.Transitions;

import dagger.Binds;
import dagger.Lazy;
import dagger.Module;
import dagger.Provides;
import dagger.multibindings.IntoSet;

import java.util.Optional;

@Module(includes = {LetterboxModule.class, VisibilityBarrierModule.class})
public abstract class AutoShellModule {
    public static final String AUTO_WM_SHELL = "AutoWmShell";

    @WMSingleton
    @Provides
    static Optional<CarWmShellHostInjector> provideCarWmShellHostInjector(CarWmShellHost host) {
        if (isDriverMUMDScalableUIEnabled()) {
            return Optional.of(new CarWmShellHostInjector(host));
        } else {
            return Optional.empty();
        }
    }

    @WMSingleton
    @Provides
    static Optional<CarWmShellProxyInjector> provideCarWmShellProxyInjector(
            Lazy<ShellTaskOrganizerProxy> shellTaskOrganizerProxy,
            Lazy<RootTaskDisplayAreaOrganizerProxy> rootTaskDisplayAreaOrganizerProxy,
            Lazy<TransitionsProxy> transitionsProxy) {
        if (isSecondaryMUMDScalableUIEnabled()) {
            return Optional.of(new CarWmShellProxyInjector(
                    shellTaskOrganizerProxy.get(),
                    rootTaskDisplayAreaOrganizerProxy.get(),
                    transitionsProxy.get()));
        } else {
            return Optional.empty();
        }
    }

    @WMSingleton
    @Provides
    static AutoTaskStackController provideAutoTaskStackController(ShellTaskOrganizer taskOrganizer,
            @ShellMainThread ShellExecutor shellMainThread, Transitions transitions,
            RootTaskDisplayAreaOrganizer rootTdaOrganizer, Context context,
            AutoTaskRepository autoTaskRepository, AutoTransitionHandlerMediator handlerMediator,
            AutoWmShellCommandHandler unused,
            Optional<CarWmShellProxyInjector> proxyInjectorOptional) {
        if (isSecondaryMUMDScalableUIEnabled()
                && proxyInjectorOptional.isPresent()) {
            return new RemoteAutoTaskStackControllerImpl(
                    proxyInjectorOptional.get().getShellTaskOrganizerProxy(),
                    shellMainThread,
                    proxyInjectorOptional.get().getTransitions(),
                    proxyInjectorOptional.get().getRootTaskDisplayAreaOrganizerProxy(),
                    context, autoTaskRepository, handlerMediator, unused);
        } else {
            return new AutoTaskStackControllerImpl(taskOrganizer, shellMainThread, transitions,
                    rootTdaOrganizer, context, autoTaskRepository, handlerMediator, unused);
        }
    }

    @Provides
    static AutoTaskStackControllerImpl provideAutoTaskStackControllerImpl(
            AutoTaskStackController autoTaskStackController) {
        return (AutoTaskStackControllerImpl) autoTaskStackController;
    }

    @Binds
    @IntoSet
    abstract AutoShellInitializable bindAutoTaskStackControllerInitializer(
            AutoTaskStackControllerImpl autoTaskStackController);

    @Binds
    @IntoSet
    abstract AutoShellInitializable bindCarServiceProviderInitializer(
            CarServiceProvider carServiceProvider);

    @Binds
    @IntoSet
    abstract AutoShellInitializable bindProtoLogInitializer(
            CarWmShellProtoLogInitializer protoLogInitializer);

    @WMSingleton
    @ShellCreateTriggerOverride
    @Provides
    static Object provideIndependentShellComponentsToCreate(
            AutoShellInitializer initializer,
            @NonNull DelegateLetterboxTransitionObserver letterboxTransitionObserver,
            @NonNull LetterboxCommandHandler letterboxCommandHandler,
            @NonNull LetterboxTaskListenerAdapter letterboxTaskListenerAdapter,
            @NonNull LetterboxCleanupAdapter letterboxCleanupAdapter) {
        return new Object();
    }

    @WMSingleton
    @Provides
    static LetterboxDependenciesHelper provideLetterboxDependenciesHelper() {
        return new IgnoreLetterboxDependenciesHelper();
    }

    @WMSingleton
    @Provides
    static AutoCaptionController provideAutoCaptionController(Context context,
            AutoTaskRepository autoTaskRepository,
            RootTaskDisplayAreaOrganizer rootTaskDisplayAreaOrganizer,
            AutoDecorManager autoDecorManager,
            AutoSurfaceTransactionFactory autoSurfaceTransactionFactory,
            Optional<CarWmShellProxyInjector> proxyInjectorOptional,
            CarServiceProvider carServiceProvider) {
        if (isSecondaryMUMDScalableUIEnabled()
                && proxyInjectorOptional.isPresent()) {
            return new RemoteAutoCaptionController(context,
                    autoTaskRepository,
                    proxyInjectorOptional.get().getRootTaskDisplayAreaOrganizerProxy(),
                    autoDecorManager, autoSurfaceTransactionFactory,
                    carServiceProvider);
        } else {
            return new AutoCaptionController(context, autoTaskRepository,
                    rootTaskDisplayAreaOrganizer, autoDecorManager,
                    carServiceProvider,
                    autoSurfaceTransactionFactory);
        }
    }

    @WMSingleton
    @Provides
    static AutoDecorManager provideAutoDecorManager(Context context,
            DisplayController displayController, RootTaskDisplayAreaOrganizer rootTdaOrganizer,
            AutoTaskRepository autoTaskRepository,
            Optional<CarWmShellProxyInjector> proxyInjectorOptional, CarWmShellProxy proxy) {
        if (isSecondaryMUMDScalableUIEnabled()
                && proxyInjectorOptional.isPresent()) {
            return new RemoteAutoDecorManager(context, displayController,
                    proxyInjectorOptional.get().getRootTaskDisplayAreaOrganizerProxy(),
                    autoTaskRepository, proxy);
        } else {
            return new AutoDecorManager(context, displayController, rootTdaOrganizer,
                    autoTaskRepository);
        }
    }

    @WMSingleton
    @Provides
    static AutoLayoutManager provideAutoLayoutManager(ShellTaskOrganizer shellTaskOrganizer,
            AutoTaskRepository autoTaskRepository,
            RootTaskDisplayAreaOrganizer rootTaskDisplayAreaOrganizer,
            Optional<CarWmShellProxyInjector> proxyInjectorOptional) {
        if (isSecondaryMUMDScalableUIEnabled()
                && proxyInjectorOptional.isPresent()) {
            return new RemoteAutoLayoutManager(
                    proxyInjectorOptional.get().getShellTaskOrganizerProxy(),
                    autoTaskRepository,
                    proxyInjectorOptional.get().getRootTaskDisplayAreaOrganizerProxy());
        } else {
            return new AutoLayoutManager(shellTaskOrganizer, autoTaskRepository,
                    rootTaskDisplayAreaOrganizer);
        }
    }

    @WMSingleton
    @Provides
    static AutoTaskRepository provideAutoTaskRepository(Context context,
            ShellTaskOrganizer shellTaskOrganizer,
            Optional<CarWmShellProxyInjector> proxyInjector,
            CarServiceProvider carServiceProvider) {
        if (isSecondaryMUMDScalableUIEnabled()) {
            return new RemoteAutoTaskRepository(context,
                    proxyInjector.map(CarWmShellProxyInjector::getShellTaskOrganizerProxy)
                                .orElse(null),
                    carServiceProvider);
        } else {
            return new AutoTaskRepository(context, shellTaskOrganizer, carServiceProvider);
        }
    }
}
