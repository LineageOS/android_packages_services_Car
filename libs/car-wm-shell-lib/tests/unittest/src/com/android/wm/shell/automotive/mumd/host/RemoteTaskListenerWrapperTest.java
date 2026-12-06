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

package com.android.wm.shell.automotive.mumd.host;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import android.app.ActivityManager.RunningTaskInfo;
import android.os.RemoteException;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.SurfaceControl;

import androidx.test.filters.SmallTest;

import com.android.wm.shell.automotive.Flags;
import com.android.wm.shell.automotive.mumd.remote.internal.ITaskListener;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@SmallTest
@EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
public class RemoteTaskListenerWrapperTest {

    @Rule
    public SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private ITaskListener mMockRemoteListener;

    private RemoteTaskListenerWrapper mWrapper;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mWrapper = new RemoteTaskListenerWrapper(mMockRemoteListener);
    }

    @Test
    public void onTaskAppeared_delegatesToRemote() throws RemoteException {
        // Arrange
        RunningTaskInfo taskInfo = new RunningTaskInfo();
        SurfaceControl leash = mock(SurfaceControl.class);

        // Act
        mWrapper.onTaskAppeared(taskInfo, leash);

        // Assert
        verify(mMockRemoteListener).onTaskAppeared(taskInfo, leash);
    }

    @Test
    public void onTaskInfoChanged_delegatesToRemote() throws RemoteException {
        // Arrange
        RunningTaskInfo taskInfo = new RunningTaskInfo();

        // Act
        mWrapper.onTaskInfoChanged(taskInfo);

        // Assert
        verify(mMockRemoteListener).onTaskInfoChanged(taskInfo);
    }

    @Test
    public void onTaskVanished_delegatesToRemote() throws RemoteException {
        // Arrange
        RunningTaskInfo taskInfo = new RunningTaskInfo();

        // Act
        mWrapper.onTaskVanished(taskInfo);

        // Assert
        verify(mMockRemoteListener).onTaskVanished(taskInfo);
    }

    @Test
    public void onBackOnTaskRoot_delegatesToRemote() throws RemoteException {
        // Arrange
        RunningTaskInfo taskInfo = new RunningTaskInfo();

        // Act
        mWrapper.onBackOnTaskRoot(taskInfo, true, false, true);

        // Assert
        verify(mMockRemoteListener).onBackOnTaskRoot(taskInfo, true, false, true);
    }

    @Test
    public void reparentChildSurfaceToTask_delegatesToRemote() throws RemoteException {
        // Arrange
        int taskId = 123;
        SurfaceControl sc = mock(SurfaceControl.class);
        SurfaceControl.Transaction t = mock(SurfaceControl.Transaction.class);

        // Act
        mWrapper.reparentChildSurfaceToTask(taskId, sc, t);

        // Assert
        verify(mMockRemoteListener).reparentChildSurfaceToTask(taskId, sc, t);
    }

    @Test
    public void onTaskAppeared_handlesRemoteException() throws RemoteException {
        // Arrange
        doThrow(new RemoteException("Binder error")).when(mMockRemoteListener)
                .onTaskAppeared(any(), any());

        // Act
        mWrapper.onTaskAppeared(new RunningTaskInfo(), mock(SurfaceControl.class));

        // Assert
        verify(mMockRemoteListener).onTaskAppeared(any(), any());
    }
}
