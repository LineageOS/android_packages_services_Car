/*
 * Copyright (C) 2025 The Android Open Source Project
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

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doAnswer;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.car.app.CarActivityManager;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.UserHandle;
import android.view.Display;
import android.view.SurfaceControl;
import android.window.WindowContainerToken;

import com.android.wm.shell.ShellTaskOrganizer;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.MockitoSession;
import org.mockito.junit.MockitoJUnitRunner;
import org.mockito.quality.Strictness;

@RunWith(MockitoJUnitRunner.class)
public class AutoTaskRepositoryTest {

    private static final int ROOT_TASK_ID_1 = 10;
    private static final int ROOT_TASK_ID_2 = 11;
    private AutoTaskRepository mTaskRepository;
    private RootTaskStack mRootTaskStack1;
    private RootTaskStack mRootTaskStack2;
    @Mock
    private Context mContext;
    @Mock
    private ShellTaskOrganizer mShellTaskOrganizer;

    @Mock
    private CarActivityManager mCarActivityManager;

    @Mock
    private Display mDisplay0;

    @Mock
    private DisplayManager mDisplayManager;

    @Mock
    private CarServiceProvider mCarServiceProvider;

    private MockitoSession mSession;
    private ActivityManager.RunningTaskInfo mRootTaskStackTask1;
    private ActivityManager.RunningTaskInfo mRootTaskStackTask2;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);

        mSession = mockitoSession()
                .initMocks(this)
                .mockStatic(UserHandle.class)
                .strictness(Strictness.LENIENT)
                .startMocking();

        when(mCarServiceProvider.getCarActivityManager()).thenReturn(mCarActivityManager);

        doAnswer(invocation -> UserHandle.USER_SYSTEM).when(() -> UserHandle.getCallingUserId());

        when(mDisplay0.getDisplayId()).thenReturn(0);
        when(mDisplayManager.getDisplays()).thenReturn(new Display[]{mDisplay0});
        when(mContext.getSystemService(DisplayManager.class)).thenReturn(mDisplayManager);

        doAnswer(invocation -> {
            CarServiceProvider.CarServiceListener listener = invocation.getArgument(0);
            listener.onCarServiceConnectionChanged(true);
            return null;
        }).when(mCarServiceProvider).addListener(any());

        mTaskRepository = new AutoTaskRepository(mContext, mShellTaskOrganizer,
                mCarServiceProvider);
        mRootTaskStackTask1 = createMockTaskInfo(ROOT_TASK_ID_1);
        mRootTaskStackTask2 = createMockTaskInfo(ROOT_TASK_ID_2);
        mRootTaskStack1 = new RootTaskStack(ROOT_TASK_ID_1, 0, mock(SurfaceControl.class),
                "testRootTaskStack1", mRootTaskStackTask1);
        mRootTaskStack2 = new RootTaskStack(ROOT_TASK_ID_2, 0, mock(SurfaceControl.class),
                "testRootTaskStack2", mRootTaskStackTask2);
    }

    @After
    public void tearDown() {
        if (mSession != null) {
            mSession.finishMocking();
        }
    }

    @Test
    public void testAddTask() {
        int taskId = 7;
        ActivityManager.RunningTaskInfo taskInfo1 = createMockTaskInfo(taskId);
        SurfaceControl surfaceControl1 = mock(SurfaceControl.class);

        mTaskRepository.onRootTaskStackAppeared(mRootTaskStack1);
        mTaskRepository.onTaskAppeared(mRootTaskStack1, taskInfo1, surfaceControl1);

        assertThat(mTaskRepository.getTaskStack(mRootTaskStack1)).hasSize(1);
        assertThat(mTaskRepository.getTaskStack(mRootTaskStack1).get(0).taskId).isEqualTo(taskId);
        assertThat(mTaskRepository.getTaskInfo(taskId)).isEqualTo(taskInfo1);
        assertThat(mTaskRepository.getTaskInfo(ROOT_TASK_ID_1)).isEqualTo(mRootTaskStackTask1);
        assertThat(mTaskRepository.getSurfaceControl(taskInfo1)).isEqualTo(surfaceControl1);
        verify(mCarActivityManager).onTaskAppeared(any(), any());
        verify(mCarActivityManager).onRootTaskAppeared(anyString(), any(), any());
    }

    @Test
    public void testUpdateTask() {
        ActivityManager.RunningTaskInfo taskInfo1 = createMockTaskInfo(1);
        SurfaceControl surfaceControl1 = mock(SurfaceControl.class);

        mTaskRepository.onRootTaskStackAppeared(mRootTaskStack1);
        mTaskRepository.onTaskAppeared(mRootTaskStack1, taskInfo1, surfaceControl1);
        mTaskRepository.onTaskChanged(mRootTaskStack1, taskInfo1);

        assertThat(mTaskRepository.getTaskStack(mRootTaskStack1)).hasSize(1);
        assertThat(mTaskRepository.getSurfaceControl(taskInfo1)).isEqualTo(surfaceControl1);
        verify(mCarActivityManager).onTaskAppeared(any(), any());
        verify(mCarActivityManager).onRootTaskAppeared(anyString(), any(), any());
        verify(mCarActivityManager).onTaskInfoChanged(any());
    }


    @Test
    public void testRemoveTask() {
        ActivityManager.RunningTaskInfo taskInfo1 = createMockTaskInfo(1);
        SurfaceControl surfaceControl1 = mock(SurfaceControl.class);

        mTaskRepository.onRootTaskStackAppeared(mRootTaskStack1);
        mTaskRepository.onTaskAppeared(mRootTaskStack1, taskInfo1, surfaceControl1);
        mTaskRepository.onTaskVanished(mRootTaskStack1, taskInfo1);

        assertThat(mTaskRepository.getTaskStack(mRootTaskStack1)).isEmpty();
        assertThat(mTaskRepository.getSurfaceControl(taskInfo1)).isNull();
        verify(mCarActivityManager).onTaskAppeared(any(), any());
        verify(mCarActivityManager).onRootTaskAppeared(anyString(), any(), any());
        verify(mCarActivityManager).onTaskVanished(any());
    }

    @Test
    public void testRemoveRootTaskStack() {
        ActivityManager.RunningTaskInfo taskInfo1 = createMockTaskInfo(1);
        SurfaceControl surfaceControl1 = mock(SurfaceControl.class);

        mTaskRepository.onRootTaskStackAppeared(mRootTaskStack1);
        mTaskRepository.onTaskAppeared(mRootTaskStack1, taskInfo1, surfaceControl1);
        mTaskRepository.onRootTaskStackDestroyed(mRootTaskStack1);

        assertThat(mTaskRepository.getTaskStack(mRootTaskStack1)).isNull();
        verify(mCarActivityManager).onTaskAppeared(any(), any());
        verify(mCarActivityManager).onRootTaskAppeared(anyString(), any(), any());
        verify(mCarActivityManager).onRootTaskVanished(anyInt());
    }

    @Test
    public void testMultipleRootTaskStacks() {
        ActivityManager.RunningTaskInfo taskInfo1 = createMockTaskInfo(1);
        SurfaceControl surfaceControl1 = mock(SurfaceControl.class);
        ActivityManager.RunningTaskInfo taskInfo2 = createMockTaskInfo(2);
        SurfaceControl surfaceControl2 = mock(SurfaceControl.class);

        mTaskRepository.onRootTaskStackAppeared(mRootTaskStack1);
        mTaskRepository.onRootTaskStackAppeared(mRootTaskStack2);
        mTaskRepository.onTaskAppeared(mRootTaskStack1, taskInfo1, surfaceControl1);
        mTaskRepository.onTaskAppeared(mRootTaskStack2, taskInfo2, surfaceControl2);

        assertThat(mTaskRepository.getTaskStack(mRootTaskStack1)).hasSize(1);
        assertThat(mTaskRepository.getTaskStack(mRootTaskStack2)).hasSize(1);
        assertThat(mTaskRepository.getSurfaceControl(taskInfo1)).isEqualTo(surfaceControl1);
        assertThat(mTaskRepository.getSurfaceControl(taskInfo2)).isEqualTo(surfaceControl2);
        assertThat(mTaskRepository.getTaskInfo(ROOT_TASK_ID_1)).isEqualTo(mRootTaskStackTask1);
        assertThat(mTaskRepository.getTaskInfo(ROOT_TASK_ID_2)).isEqualTo(mRootTaskStackTask2);
        verify(mCarActivityManager, times(2)).onTaskAppeared(any(), any());
        verify(mCarActivityManager, times(2)).onRootTaskAppeared(anyString(), any(), any());
    }

    @Test
    public void testAddTask_WithoutRootTask() {
        ActivityManager.RunningTaskInfo taskInfo1 = createMockTaskInfo(1);
        SurfaceControl surfaceControl1 = mock(SurfaceControl.class);

        mTaskRepository.onTaskAppeared(taskInfo1, surfaceControl1);

        assertThat(mTaskRepository.getAppTasksWithNoRootTaskParent()).hasSize(1);
        assertThat(mTaskRepository.getSurfaceControl(taskInfo1)).isEqualTo(surfaceControl1);
        verify(mCarActivityManager).onTaskAppeared(any(), any());
    }

    @Test
    public void testUpdateTask_WithoutRootTask() {
        ActivityManager.RunningTaskInfo taskInfo1 = createMockTaskInfo(1);
        SurfaceControl surfaceControl1 = mock(SurfaceControl.class);

        mTaskRepository.onTaskAppeared(taskInfo1, surfaceControl1);
        mTaskRepository.onTaskChanged(taskInfo1);

        assertThat(mTaskRepository.getAppTasksWithNoRootTaskParent()).hasSize(1);
        assertThat(mTaskRepository.getSurfaceControl(taskInfo1)).isEqualTo(surfaceControl1);
        verify(mCarActivityManager).onTaskAppeared(any(), any());
        verify(mCarActivityManager).onTaskInfoChanged(any());
    }


    @Test
    public void testRemoveTask_WithoutRootTask() {
        ActivityManager.RunningTaskInfo taskInfo1 = createMockTaskInfo(1);
        SurfaceControl surfaceControl1 = mock(SurfaceControl.class);

        mTaskRepository.onTaskAppeared(mRootTaskStack1, taskInfo1, surfaceControl1);
        mTaskRepository.onTaskVanished(mRootTaskStack1, taskInfo1);

        assertThat(mTaskRepository.getAppTasksWithNoRootTaskParent()).isEmpty();
        assertThat(mTaskRepository.getSurfaceControl(taskInfo1)).isNull();
        verify(mCarActivityManager).onTaskAppeared(any(), any());
        verify(mCarActivityManager).onTaskVanished(any());
    }

    @Test
    public void testRemoveBarrierToken_NonExistentKey() {
        int displayId = 2;

        // Removing a key that hasn't been added should not crash
        mTaskRepository.removeBarrierToken(displayId);

        assertThat(mTaskRepository.getBarrierToken(displayId)).isNull();
    }

    @Test
    public void testSetAndGetBarrierToken() {
        int displayId0 = 0;
        int displayId1 = 1;
        WindowContainerToken token0 = mock(WindowContainerToken.class);
        WindowContainerToken token1 = mock(WindowContainerToken.class);

        mTaskRepository.setBarrierToken(displayId0, token0);
        mTaskRepository.setBarrierToken(displayId1, token1);

        assertThat(mTaskRepository.getBarrierToken(displayId0)).isEqualTo(token0);
        assertThat(mTaskRepository.getBarrierToken(displayId1)).isEqualTo(token1);

        mTaskRepository.removeBarrierToken(displayId0);
        assertThat(mTaskRepository.getBarrierToken(displayId0)).isNull();
        assertThat(mTaskRepository.getBarrierToken(displayId1)).isEqualTo(token1);
    }

    @Test
    public void testTaskCornerRadii_storageAndRetrieval() {
        int taskId = 5;
        float[] radii = new float[]{10f, 10f, 10f, 10f};

        mTaskRepository.setTaskCornerRadii(taskId, radii);
        assertThat(mTaskRepository.getTaskCornerRadii(taskId)).isEqualTo(radii);
    }

    @Test
    public void testTaskCornerRadii_cleanupOnRootTaskStackDestroyed() {
        mTaskRepository.onRootTaskStackCreated(mRootTaskStack1);
        float[] rootRadii = new float[]{15f, 15f, 15f, 15f};
        mTaskRepository.setTaskCornerRadii(ROOT_TASK_ID_1, rootRadii);

        mTaskRepository.onRootTaskStackDestroyed(mRootTaskStack1);
        assertThat(mTaskRepository.getTaskCornerRadii(ROOT_TASK_ID_1)).isNull();
    }

    @Test
    public void testRootTaskBarrierToken_storageAndRetrieval() {
        int rootTaskId = 100;
        WindowContainerToken barrierToken = mock(WindowContainerToken.class);

        mTaskRepository.setRootTaskBarrierToken(rootTaskId, barrierToken);
        assertThat(mTaskRepository.getRootTaskBarrierToken(rootTaskId)).isEqualTo(barrierToken);

        mTaskRepository.removeRootTaskBarrierToken(rootTaskId);
        assertThat(mTaskRepository.getRootTaskBarrierToken(rootTaskId)).isNull();
    }

    private ActivityManager.RunningTaskInfo createMockTaskInfo(int taskId) {
        ActivityManager.RunningTaskInfo taskInfo = mock(ActivityManager.RunningTaskInfo.class);
        WindowContainerToken rootTaskToken = mock(WindowContainerToken.class);
        taskInfo.taskId = taskId;
        taskInfo.token = rootTaskToken;
        return taskInfo;
    }
}
