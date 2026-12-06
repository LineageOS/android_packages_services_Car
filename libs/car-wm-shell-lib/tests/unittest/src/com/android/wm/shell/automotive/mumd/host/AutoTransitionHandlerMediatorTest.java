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

import static android.view.WindowManager.TRANSIT_CHANGE;
import static android.view.WindowManager.TRANSIT_OPEN;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.SurfaceControl;
import android.window.TransitionInfo;
import android.window.TransitionRequestInfo;
import android.window.WindowContainerToken;
import android.window.WindowContainerTransaction;

import androidx.test.filters.SmallTest;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.wm.shell.automotive.Flags;
import com.android.wm.shell.automotive.mumd.common.AutoWmShellUtils;
import com.android.wm.shell.transition.Transitions;
import com.android.wm.shell.transition.Transitions.TransitionFinishCallback;
import com.android.wm.shell.transition.Transitions.TransitionHandler;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@SmallTest
@RunWith(org.junit.runners.JUnit4.class)
public class AutoTransitionHandlerMediatorTest {

    private static final int TEST_USER_ID_1 = 10;
    private static final int TEST_USER_ID_2 = 11;
    private static final int TEST_DISPLAY_ID_1 = 0;
    private static final int TEST_DISPLAY_ID_2 = 1;

    @Rule
    public SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock private Context mContext;
    @Mock private Transitions mTransitions;
    @Mock private Handler mMainHandler;
    @Mock private TransitionHandler mMockHandlerUser1;
    @Mock private TransitionHandler mMockHandlerUser2;

    @Mock private IBinder mTransitionToken;
    @Mock private SurfaceControl.Transaction mStartT;
    @Mock private SurfaceControl.Transaction mFinishT;
    @Mock private TransitionFinishCallback mFinishCallback;

    private MockitoSession mSession;
    private AutoTransitionHandlerMediator mMediator;

    @Before
    public void setUp() {
        mSession = ExtendedMockito.mockitoSession()
                .initMocks(this)
                .spyStatic(AutoWmShellUtils.class)
                .strictness(Strictness.LENIENT)
                .startMocking();
        ExtendedMockito.doReturn(true).when(() ->
                AutoWmShellUtils.isDriverMUMDScalableUIEnabled());
        ExtendedMockito.doReturn(TEST_DISPLAY_ID_1).when(() ->
                AutoWmShellUtils.getMainDisplayIdAssignedToUser(any(), eq(TEST_USER_ID_1)));
        ExtendedMockito.doReturn(TEST_DISPLAY_ID_2).when(() ->
                AutoWmShellUtils.getMainDisplayIdAssignedToUser(any(), eq(TEST_USER_ID_2)));

        mMediator = new AutoTransitionHandlerMediator(mContext, mTransitions, mMainHandler);
    }

    @After
    public void tearDown() {
        if (mSession != null) {
            mSession.finishMocking();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void startAnimation_dispatchesToCorrectHandlerBasedOnDisplayId() {
        // Arrange
        mMediator.addTransitionHandlerForUser(mMockHandlerUser1, TEST_USER_ID_1);
        mMediator.addTransitionHandlerForUser(mMockHandlerUser2, TEST_USER_ID_2);

        TransitionInfo info = new TransitionInfo(1, 0);
        TransitionInfo.Change change = new TransitionInfo.Change(null, null);
        ActivityManager.RunningTaskInfo taskInfo = new ActivityManager.RunningTaskInfo();
        taskInfo.displayId = TEST_DISPLAY_ID_1;
        change.setTaskInfo(taskInfo);
        info.addChange(change);

        // Act
        mMediator.startAnimation(mTransitionToken, info, mStartT, mFinishT, mFinishCallback);

        // Assert
        verify(mMockHandlerUser1).startAnimation(
                mTransitionToken, info, mStartT, mFinishT, mFinishCallback);
        verify(mMockHandlerUser2, never()).startAnimation(any(), any(), any(), any(), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void mergeAnimation_matchesTaskDisplayId_delegatesToMatchedHandler() {
        // Arrange
        mMediator.addTransitionHandlerForUser(mMockHandlerUser1, TEST_USER_ID_1);
        mMediator.addTransitionHandlerForUser(mMockHandlerUser2, TEST_USER_ID_2);

        TransitionInfo info = new TransitionInfo(TRANSIT_OPEN, 0);
        TransitionInfo.Change change = new TransitionInfo.Change(null, mock(SurfaceControl.class));
        ActivityManager.RunningTaskInfo taskInfo = new ActivityManager.RunningTaskInfo();
        taskInfo.displayId = TEST_DISPLAY_ID_1;
        change.setTaskInfo(taskInfo);
        info.addChange(change);

        IBinder mergeTarget = new Binder();

        // Act
        mMediator.mergeAnimation(mTransitionToken, info, mStartT, mergeTarget, mFinishCallback);

        // Assert
        verify(mMockHandlerUser1).mergeAnimation(
                eq(mTransitionToken), eq(info), eq(mStartT), eq(mergeTarget), eq(mFinishCallback));
        verify(mMockHandlerUser2, never()).mergeAnimation(any(), any(), any(), any(), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void mergeAnimation_matchesEndDisplayId_delegatesToMatchedHandler() {
        // Arrange
        mMediator.addTransitionHandlerForUser(mMockHandlerUser1, TEST_USER_ID_1);
        mMediator.addTransitionHandlerForUser(mMockHandlerUser2, TEST_USER_ID_2);

        TransitionInfo info = new TransitionInfo(TRANSIT_CHANGE, 0);
        TransitionInfo.Change change = new TransitionInfo.Change(null, mock(SurfaceControl.class));
        change.setTaskInfo(null);
        change.setDisplayId(TEST_DISPLAY_ID_2, TEST_DISPLAY_ID_2);
        info.addChange(change);

        // Act
        mMediator.mergeAnimation(mTransitionToken, info, mStartT, new Binder(), mFinishCallback);

        // Assert
        verify(mMockHandlerUser2).mergeAnimation(any(), eq(info), any(), any(), any());
        verify(mMockHandlerUser1, never()).mergeAnimation(any(), any(), any(), any(), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void handleRequest_mergesMultipleWCTs() {
        // Arrange
        mMediator.addTransitionHandlerForUser(mMockHandlerUser1, TEST_USER_ID_1);
        mMediator.addTransitionHandlerForUser(mMockHandlerUser2, TEST_USER_ID_2);

        TransitionRequestInfo request = mock(TransitionRequestInfo.class);
        when(request.getTriggerTask()).thenReturn(null);

        WindowContainerToken mockToken1 = mock(WindowContainerToken.class);
        when(mockToken1.asBinder()).thenReturn(mock(IBinder.class));
        WindowContainerTransaction wct1 = new WindowContainerTransaction();
        wct1.setWindowingMode(mockToken1, 1 /* WINDOWING_MODE_FULLSCREEN */);

        WindowContainerToken mockToken2 = mock(WindowContainerToken.class);
        when(mockToken2.asBinder()).thenReturn(mock(IBinder.class));
        WindowContainerTransaction wct2 = new WindowContainerTransaction();
        wct2.setWindowingMode(mockToken2, 5 /* WINDOWING_MODE_FREEFORM */);

        when(mMockHandlerUser1.handleRequest(eq(mTransitionToken), eq(request))).thenReturn(wct1);
        when(mMockHandlerUser2.handleRequest(eq(mTransitionToken), eq(request))).thenReturn(wct2);

        // Act
        WindowContainerTransaction result = mMediator.handleRequest(mTransitionToken, request);

        // Assert
        assertThat(result).isNotNull();
        verify(mMockHandlerUser1).handleRequest(mTransitionToken, request);
        verify(mMockHandlerUser2).handleRequest(mTransitionToken, request);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void handleRequest_withMatchedDisplayId_callsHandler() {
        // Arrange
        mMediator.addTransitionHandlerForUser(mMockHandlerUser1, TEST_USER_ID_1);
        mMediator.addTransitionHandlerForUser(mMockHandlerUser2, TEST_USER_ID_2);

        TransitionRequestInfo request = mock(TransitionRequestInfo.class);
        ActivityManager.RunningTaskInfo triggerTask = new ActivityManager.RunningTaskInfo();
        triggerTask.displayId = TEST_DISPLAY_ID_1;
        when(request.getTriggerTask()).thenReturn(triggerTask);

        // Act
        mMediator.handleRequest(mTransitionToken, request);

        // Assert
        verify(mMockHandlerUser1).handleRequest(eq(mTransitionToken), eq(request));
        verify(mMockHandlerUser2, never()).handleRequest(any(), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void onTransitionConsumed_dispatchesToAllHandlers() {
        // Arrange
        mMediator.addTransitionHandlerForUser(mMockHandlerUser1, TEST_USER_ID_1);
        mMediator.addTransitionHandlerForUser(mMockHandlerUser2, TEST_USER_ID_2);

        // Act
        mMediator.onTransitionConsumed(mTransitionToken, true, mFinishT);

        // Assert
        verify(mMockHandlerUser1).onTransitionConsumed(mTransitionToken, true, mFinishT);
        verify(mMockHandlerUser2).onTransitionConsumed(mTransitionToken, true, mFinishT);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void removeTransitionHandler_stopsDispatching() {
        // Arrange
        mMediator.addTransitionHandlerForUser(mMockHandlerUser1, TEST_USER_ID_1);
        mMediator.removeTransitionHandler(TEST_USER_ID_1);

        TransitionInfo info = new TransitionInfo(1, 0); // Empty info

        // Act
        mMediator.startAnimation(mTransitionToken, info, mStartT, mFinishT, mFinishCallback);

        // Assert
        verify(mMockHandlerUser1, never()).startAnimation(any(), any(), any(), any(), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void updateDisplayIdsForUser_addsNewDisplaysAndSkipsDuplicates() {
        // Arrange
        mMediator.addTransitionHandlerForUser(mMockHandlerUser1, TEST_USER_ID_1);

        List<Integer> updateList =
                new ArrayList<>(Arrays.asList(TEST_DISPLAY_ID_1, TEST_DISPLAY_ID_2));
        mMediator.updateDisplayIdsForUser(TEST_USER_ID_1, updateList);

        TransitionInfo info = new TransitionInfo(1, 0);
        TransitionInfo.Change change = new TransitionInfo.Change(null, null);
        ActivityManager.RunningTaskInfo taskInfo = new ActivityManager.RunningTaskInfo();
        taskInfo.displayId = TEST_DISPLAY_ID_2;
        change.setTaskInfo(taskInfo);
        info.addChange(change);

        // Act
        mMediator.startAnimation(mTransitionToken, info, mStartT, mFinishT, mFinishCallback);

        // Assert
        verify(mMockHandlerUser1).startAnimation(
                mTransitionToken, info, mStartT, mFinishT, mFinishCallback);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void startAnimation_withEmptyChanges_matchesDisplayViaRoot_delegatesToMatchedHandler() {
        // Arrange
        mMediator.addTransitionHandlerForUser(mMockHandlerUser1, TEST_USER_ID_1);
        mMediator.addTransitionHandlerForUser(mMockHandlerUser2, TEST_USER_ID_2);

        // info has no changes, but has a root for TEST_DISPLAY_ID_1
        TransitionInfo info = new TransitionInfo(TRANSIT_OPEN, 0);
        info.addRootLeash(TEST_DISPLAY_ID_1, mock(SurfaceControl.class), 0, 0);
        assertThat(info.getChanges()).isEmpty();

        // Act
        mMediator.startAnimation(mTransitionToken, info, mStartT, mFinishT, mFinishCallback);

        // Assert
        verify(mMockHandlerUser1).startAnimation(
                mTransitionToken, info, mStartT, mFinishT, mFinishCallback);
        verify(mMockHandlerUser2, never()).startAnimation(any(), any(), any(), any(), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void mergeAnimation_withEmptyChanges_matchesDisplayViaRoot_delegatesToMatchedHandler() {
        // Arrange
        mMediator.addTransitionHandlerForUser(mMockHandlerUser1, TEST_USER_ID_1);
        mMediator.addTransitionHandlerForUser(mMockHandlerUser2, TEST_USER_ID_2);

        // info has no changes, but has a root for TEST_DISPLAY_ID_2
        TransitionInfo info = new TransitionInfo(TRANSIT_OPEN, 0);
        info.addRootLeash(TEST_DISPLAY_ID_2, mock(SurfaceControl.class), 0, 0);
        assertThat(info.getChanges()).isEmpty();

        IBinder mergeTarget = new Binder();

        // Act
        mMediator.mergeAnimation(mTransitionToken, info, mStartT, mergeTarget, mFinishCallback);

        // Assert
        verify(mMockHandlerUser2).mergeAnimation(
                eq(mTransitionToken), eq(info), eq(mStartT), eq(mergeTarget), eq(mFinishCallback));
        verify(mMockHandlerUser1, never()).mergeAnimation(any(), any(), any(), any(), any());
    }
}
