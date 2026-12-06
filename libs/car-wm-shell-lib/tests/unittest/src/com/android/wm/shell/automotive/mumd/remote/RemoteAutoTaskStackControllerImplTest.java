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

import static com.google.common.truth.Truth.assertWithMessage;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.os.IBinder;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.window.TransitionInfo;

import androidx.test.filters.SmallTest;

import com.android.wm.shell.automotive.AutoTaskRepository;
import com.android.wm.shell.automotive.AutoTaskStackTransitionHandlerDelegate;
import com.android.wm.shell.automotive.AutoWmShellCommandHandler;
import com.android.wm.shell.automotive.Flags;
import com.android.wm.shell.automotive.mumd.host.AutoTransitionHandlerMediator;
import com.android.wm.shell.automotive.mumd.remote.internal.RootTaskDisplayAreaOrganizerProxy;
import com.android.wm.shell.automotive.mumd.remote.internal.ShellTaskOrganizerProxy;
import com.android.wm.shell.automotive.mumd.remote.internal.TransitionsProxy;
import com.android.wm.shell.common.ShellExecutor;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@SmallTest
@EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
public class RemoteAutoTaskStackControllerImplTest {

    @Rule public SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock private ShellTaskOrganizerProxy mTaskOrganizer;
    @Mock private ShellExecutor mShellMainThread;
    @Mock private TransitionsProxy mTransitions;
    @Mock private RootTaskDisplayAreaOrganizerProxy mRootTdaOrganizer;
    @Mock private Context mContext;
    @Mock private AutoTaskRepository mAutoTaskRepository;
    @Mock private AutoTransitionHandlerMediator mHandlerMediator;
    @Mock private AutoWmShellCommandHandler mUnused;
    @Mock private AutoTaskStackTransitionHandlerDelegate mMockDelegate;

    private RemoteAutoTaskStackControllerImpl mRemoteController;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);

        mRemoteController = new RemoteAutoTaskStackControllerImpl(
                mTaskOrganizer, mShellMainThread, mTransitions, mRootTdaOrganizer,
                mContext, mAutoTaskRepository, mHandlerMediator, mUnused
        ) {
            @Override
            public AutoTaskStackTransitionHandlerDelegate getAutoTransitionHandlerDelegate() {
                return mMockDelegate;
            }
        };
    }

    @Test
    public void canStartAnimation_returnsTrue_whenDelegateReturnsTrue() {
        // Arrange
        IBinder transition = mock(IBinder.class);
        TransitionInfo info = mock(TransitionInfo.class);
        when(mMockDelegate.canStartAnimation(transition, info)).thenReturn(true);

        // Act
        boolean result = mRemoteController.canStartAnimation(transition, info);

        // Assert
        assertWithMessage("Should return true when delegate allows animation")
                .that(result).isTrue();
    }

    @Test
    public void canStartAnimation_returnsFalse_whenDelegateReturnsFalse() {
        // Arrange
        IBinder transition = mock(IBinder.class);
        TransitionInfo info = mock(TransitionInfo.class);
        when(mMockDelegate.canStartAnimation(transition, info)).thenReturn(false);

        // Act
        boolean result = mRemoteController.canStartAnimation(transition, info);

        // Assert
        assertWithMessage("Should return false when delegate denies animation")
                .that(result).isFalse();
    }
}
