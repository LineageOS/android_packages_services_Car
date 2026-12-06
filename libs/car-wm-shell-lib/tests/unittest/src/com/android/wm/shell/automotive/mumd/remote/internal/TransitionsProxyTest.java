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

import static com.google.common.truth.Truth.assertWithMessage;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.os.Handler;
import android.os.IBinder;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.window.WindowContainerTransaction;

import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.wm.shell.RootTaskDisplayAreaOrganizer;
import com.android.wm.shell.ShellTaskOrganizer;
import com.android.wm.shell.automotive.Flags;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.common.DisplayInsetsController;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.shared.TransactionPool;
import com.android.wm.shell.sysui.ShellCommandHandler;
import com.android.wm.shell.sysui.ShellController;
import com.android.wm.shell.sysui.ShellInit;
import com.android.wm.shell.transition.FocusTransitionObserver;
import com.android.wm.shell.transition.HomeTransitionObserver;
import com.android.wm.shell.transition.TransitionLeashManager;
import com.android.wm.shell.transition.Transitions;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Optional;

@SmallTest
@EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
public class TransitionsProxyTest {

    private final Context mContext =
            InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Rule public SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    @Mock private ShellInit mShellInit;
    @Mock private ShellCommandHandler mShellCommandHandler;
    @Mock private ShellController mShellController;
    @Mock private ShellTaskOrganizer mOrganizer;
    @Mock private TransactionPool mPool;
    @Mock private DisplayController mDisplayController;
    @Mock private DisplayInsetsController mDisplayInsetsController;
    @Mock private ShellExecutor mMainExecutor;
    @Mock private Handler mMainHandler;
    @Mock private ShellExecutor mAnimExecutor;
    @Mock private Handler mAnimHandler;
    @Mock private TransitionLeashManager mTransitionLeashManager;
    @Mock private RootTaskDisplayAreaOrganizer mRootTDAOrganizer;
    @Mock private HomeTransitionObserver mHomeTransitionObserver;
    @Mock private FocusTransitionObserver mFocusTransitionObserver;
    @Mock private CarWmShellProxy mProxy;

    private TransitionsProxy mTransitionsProxy;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);

        mTransitionsProxy = new TransitionsProxy(
                mContext, mShellInit, mShellCommandHandler, mShellController, mOrganizer,
                mPool, mDisplayController, mDisplayInsetsController, mMainExecutor,
                mMainHandler, mAnimExecutor, mAnimHandler, mTransitionLeashManager,
                mRootTDAOrganizer, mHomeTransitionObserver, mFocusTransitionObserver,
                Optional::empty, mProxy
        );
    }

    @Test
    public void startTransition_delegatesToProxy() {
        // Arrange
        int type = 1;
        WindowContainerTransaction wct = new WindowContainerTransaction();
        Transitions.TransitionHandler handler = mock(Transitions.TransitionHandler.class);
        IBinder expectedBinder = mock(IBinder.class);

        when(mProxy.startTransition(type, wct)).thenReturn(expectedBinder);

        // Act: Call the method under test
        IBinder result = mTransitionsProxy.startTransition(type, wct, handler);

        // Assert: Verify that it calls mProxy.startTransition and ignores the handler
        verify(mProxy).startTransition(eq(type), eq(wct));
        assertWithMessage("Should return the binder from proxy")
                .that(result).isEqualTo(expectedBinder);
    }

    @Test
    public void addHandler_delegatesToProxy() {
        // Arrange
        Transitions.TransitionHandler handler = mock(Transitions.TransitionHandler.class);

        // Act
        mTransitionsProxy.addHandler(handler);

        // Assert
        verify(mProxy).addHandler(eq(handler));
    }
}
