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

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ActivityManager.RunningTaskInfo;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.window.TaskAppearedInfo;
import android.window.TaskCreationParams;

import androidx.test.filters.SmallTest;

import com.android.wm.shell.ShellTaskOrganizer;
import com.android.wm.shell.automotive.Flags;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.sysui.ShellCommandHandler;
import com.android.wm.shell.sysui.ShellInit;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@SmallTest
@EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
public class ShellTaskOrganizerProxyTest {

    @Rule public SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock private ShellInit mShellInit;
    @Mock private ShellCommandHandler mShellCommandHandler;
    @Mock private RootTaskDisplayAreaOrganizerProxy mRootTaskDisplayAreaOrganizer;
    @Mock private ShellExecutor mMainExecutor;
    @Mock private CarWmShellProxy mProxy;

    private ShellTaskOrganizerProxy mOrganizerProxy;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);

        mOrganizerProxy = new ShellTaskOrganizerProxy(
                mShellInit,
                mShellCommandHandler,
                mRootTaskDisplayAreaOrganizer,
                Optional.empty(), /* compatUI */
                Optional.empty(), /* unfoldAnimationController */
                Optional.empty(), /* recentTasks */
                mMainExecutor,
                mProxy
        );
    }

    @Test
    public void createTask_delegatesToProxy() {
        // Arrange
        TaskCreationParams params = mock(TaskCreationParams.class);
        ShellTaskOrganizer.TaskListener listener = mock(ShellTaskOrganizer.TaskListener.class);
        TaskAppearedInfo expectedInfo = mock(TaskAppearedInfo.class);

        when(mProxy.createTask(params, listener)).thenReturn(expectedInfo);

        // Act
        TaskAppearedInfo result = mOrganizerProxy.createTask(params, listener);

        // Assert
        verify(mProxy).createTask(eq(params), eq(listener));
        assertThat(result).isEqualTo(expectedInfo);
    }

    @Test
    public void getRunningTasks_delegatesToProxy() {
        // Arrange
        ArrayList<RunningTaskInfo> expectedTasks = new ArrayList<>();
        expectedTasks.add(new RunningTaskInfo());

        when(mProxy.getRunningTasks()).thenReturn((List) expectedTasks);

        // Act
        ArrayList<RunningTaskInfo> result = mOrganizerProxy.getRunningTasks();

        // Assert
        verify(mProxy).getRunningTasks();
        assertThat(result).isEqualTo(expectedTasks);
    }

    @Test
    public void getRunningTasksWithDisplayId_delegatesToProxy() {
        // Arrange
        int displayId = 2;
        ArrayList<RunningTaskInfo> expectedTasks = new ArrayList<>();
        expectedTasks.add(new RunningTaskInfo());

        when(mProxy.getRunningTasks(displayId)).thenReturn((List) expectedTasks);

        // Act
        ArrayList<RunningTaskInfo> result = mOrganizerProxy.getRunningTasks(displayId);

        // Assert
        verify(mProxy).getRunningTasks(eq(displayId));
        assertThat(result).isEqualTo(expectedTasks);
    }
}
