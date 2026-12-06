/*
 * Copyright (C) 2021 The Android Open Source Project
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

package com.android.car.am;

import static android.Manifest.permission.MANAGE_ACTIVITY_TASKS;
import static android.car.feature.Flags.FLAG_ROOT_TASK_CLUSTER;
import static android.car.feature.Flags.FLAG_ROOT_TASK_STICKY_ROUTING_BEHAVIORS;
import static android.view.Display.DEFAULT_DISPLAY;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import android.app.ActivityManager.RunningTaskInfo;
import android.car.Car;
import android.car.app.CarActivityManager;
import android.car.app.ICarSystemUIProxy;
import android.car.feature.Flags;
import android.car.test.NoActiveHandlerThreadCheckerRule;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.os.Binder;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.Display;

import com.android.car.CarLocalServices;
import com.android.car.CarServiceHelperWrapper;
import com.android.car.CarServiceHelperWrapperTimeout;
import com.android.car.R;
import com.android.car.am.CarActivityService.RootTaskListener;
import com.android.car.internal.ICarServiceHelper;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TestName;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import java.util.List;

@RunWith(MockitoJUnitRunner.class)
public class CarActivityServiceUnitTest {

    // Comes from android.window.DisplayAreaOrganizer.FEATURE_DEFAULT_TASK_CONTAINER
    private static final int FEATURE_DEFAULT_TASK_CONTAINER = 1;
    private static final int TASK_ID = 123;
    private static final int DISPLAY_ID = 456;

    private CarActivityService mRealCarActivityService;
    private CarActivityService mCarActivityService;

    private final ComponentName mTestActivity = new ComponentName("test.pkg", "test.activity");

    @Rule
    public NoActiveHandlerThreadCheckerRule mNoActiveHandlerThreadCheckerRule =
            new NoActiveHandlerThreadCheckerRule();
    @Rule
    public TestName mTestName = new TestName();
    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private Context mContext;
    @Mock
    private Resources mMockedResources;
    @Mock
    private ICarServiceHelper mICarServiceHelper;
    @Mock
    private ICarSystemUIProxy mMockCarSystemUIProxy;

    @Before
    public void setUp() {
        doReturn(mMockedResources).when(mContext).getResources();
        doReturn(false).when(mMockedResources)
                .getBoolean(R.bool.config_isUsingAutoTaskStackWindowing);

        mRealCarActivityService = new CarActivityService(mContext);
        mCarActivityService = spy(mRealCarActivityService);

        int nonCurrentUserId = 9999990;
        boolean isNonCurrentUserTest = mTestName.getMethodName().contains("NonCurrentUser");
        int callerId = isNonCurrentUserTest ? nonCurrentUserId : UserHandle.USER_SYSTEM;
        when(mCarActivityService.getCaller()).thenReturn(callerId);

        CarServiceHelperWrapper wrapper = CarServiceHelperWrapper.create();
        wrapper.setCarServiceHelper(mICarServiceHelper);
    }

    @After
    public void tearDown() {
        CarLocalServices.removeServiceForTest(CarServiceHelperWrapper.class);
        mRealCarActivityService.destroy();
    }

    @Test
    public void setPersistentActivityThrowsException_ifICarServiceHelperIsNotSet() {
        // Remove already create one and reset to not set state.
        CarServiceHelperWrapperTimeout.createWithImmediateTimeout();

        assertThrows(IllegalStateException.class,
                () -> mCarActivityService.setPersistentActivity(
                        mTestActivity, DEFAULT_DISPLAY, FEATURE_DEFAULT_TASK_CONTAINER));
    }

    @Test
    public void setPersistentActivityThrowsException_withoutPermission() {
        when(mContext.checkCallingOrSelfPermission(eq(Car.PERMISSION_CONTROL_CAR_APP_LAUNCH)))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        assertThrows(SecurityException.class,
                () -> mCarActivityService.setPersistentActivity(
                        mTestActivity, DEFAULT_DISPLAY, FEATURE_DEFAULT_TASK_CONTAINER));
    }

    @Test
    public void setPersistentActivityInvokesICarServiceHelper() throws RemoteException {
        int displayId = 9;
        int ret = mCarActivityService.setPersistentActivity(
                mTestActivity, displayId, FEATURE_DEFAULT_TASK_CONTAINER);
        assertThat(ret).isEqualTo(CarActivityManager.RESULT_SUCCESS);

        ArgumentCaptor<ComponentName> activityCaptor = ArgumentCaptor.forClass(ComponentName.class);
        ArgumentCaptor<Integer> displayIdCaptor = ArgumentCaptor.forClass(Integer.class);
        ArgumentCaptor<Integer> featureIdCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(mICarServiceHelper).setPersistentActivity(
                activityCaptor.capture(), displayIdCaptor.capture(), featureIdCaptor.capture());

        assertThat(activityCaptor.getValue()).isEqualTo(mTestActivity);
        assertThat(displayIdCaptor.getValue()).isEqualTo(displayId);
        assertThat(featureIdCaptor.getValue()).isEqualTo(FEATURE_DEFAULT_TASK_CONTAINER);
    }

    @Test
    public void setPersistentActivitiesOnRootTaskThrowsException_withoutPermission() {
        when(mContext.checkCallingOrSelfPermission(eq(Car.PERMISSION_CONTROL_CAR_APP_LAUNCH)))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        assertThrows(SecurityException.class,
                () -> mCarActivityService.setPersistentActivitiesOnRootTask(
                        List.of(mTestActivity), new Binder(), 10));
    }

    @Test
    public void setPersistentActivitiesOnRootTaskInvokesICarServiceHelper() throws RemoteException {
        IBinder tempToken = new Binder();
        mCarActivityService.setPersistentActivitiesOnRootTask(List.of(mTestActivity), tempToken,
                10);

        ArgumentCaptor<List<ComponentName>> activityCaptor = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<Binder> rootTaskTokenCaptor = ArgumentCaptor.forClass(Binder.class);
        verify(mICarServiceHelper).setPersistentActivitiesOnRootTask(
                activityCaptor.capture(), rootTaskTokenCaptor.capture(),
                org.mockito.ArgumentMatchers.eq(10));
        assertThat(activityCaptor.getValue()).isEqualTo(List.of(mTestActivity));
        assertThat(rootTaskTokenCaptor.getValue()).isEqualTo(tempToken);
    }

    @Test
    public void setPersistentActivityReturnsErrorForNonCurrentUser() throws RemoteException {
        int ret = mCarActivityService.setPersistentActivity(
                mTestActivity, DEFAULT_DISPLAY, FEATURE_DEFAULT_TASK_CONTAINER);
        assertThat(ret).isEqualTo(CarActivityManager.RESULT_INVALID_USER);
    }

    @Test
    @EnableFlags({FLAG_ROOT_TASK_STICKY_ROUTING_BEHAVIORS})
    public void setLaunchBehaviorForRootTask_withoutPermission_throwsException() {
        when(mContext.checkCallingOrSelfPermission(eq(Car.PERMISSION_CONTROL_CAR_APP_LAUNCH)))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        IBinder token = new Binder();

        assertThrows(SecurityException.class,
                () -> mCarActivityService.setLaunchBehaviorForRootTask(token,
                        CarActivityManager.LAUNCH_BEHAVIOR_REMAIN_IN_SOURCE_ROOT_TASK));
    }

    @Test
    @EnableFlags({FLAG_ROOT_TASK_STICKY_ROUTING_BEHAVIORS})
    public void setLaunchBehaviorForRootTask_invokesCarServiceHelper() throws RemoteException {
        IBinder token = new Binder();
        int behavior = CarActivityManager.LAUNCH_BEHAVIOR_REMAIN_IN_SOURCE_ROOT_TASK;

        mCarActivityService.setLaunchBehaviorForRootTask(token, behavior);

        ArgumentCaptor<IBinder> tokenCaptor = ArgumentCaptor.forClass(IBinder.class);
        ArgumentCaptor<Integer> behaviorCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(mICarServiceHelper).setLaunchBehaviorForRootTask(
                tokenCaptor.capture(), behaviorCaptor.capture());

        assertThat(tokenCaptor.getValue()).isEqualTo(token);
        assertThat(behaviorCaptor.getValue()).isEqualTo(behavior);
    }

    @Test
    @DisableFlags({FLAG_ROOT_TASK_STICKY_ROUTING_BEHAVIORS})
    public void setLaunchBehaviorForRootTask_flagDisabled_doesNothing() throws RemoteException {
        IBinder token = new Binder();
        int behavior = CarActivityManager.LAUNCH_BEHAVIOR_REMAIN_IN_SOURCE_ROOT_TASK;

        mCarActivityService.setLaunchBehaviorForRootTask(token, behavior);

        verify(mICarServiceHelper, never()).setLaunchBehaviorForRootTask(any(), anyInt());
    }

    @Test
    public void getRootTaskInfo() {
        String rootTaskName = "TEST_ROOT_TASK_NAME";
        RunningTaskInfo runningTaskInfo = new RunningTaskInfo();
        mCarActivityService.onRootTaskAppeared(
                rootTaskName, runningTaskInfo, /* rootTaskToken= */ null);

        assertThat(mCarActivityService.getRootTaskInfo(rootTaskName)).isEqualTo(runningTaskInfo);
    }

    @Test
    public void getRootTaskInfo_returnsNullIfNotExist() {
        RunningTaskInfo runningTaskInfo = new RunningTaskInfo();
        mCarActivityService.onRootTaskAppeared(
                "TEST_ROOT_TASK_NAME", runningTaskInfo, /* rootTaskToken= */ null);

        assertThat(mCarActivityService.getRootTaskInfo("NOT_EXISTING_ROOT_TASK")).isNull();
    }

    /**
     * Verifies that `getRootTaskName` correctly returns the root task name when explicitly queried
     * with an existing root task's ID.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void getRootTaskName() {
        String rootTaskName = "TEST_ROOT_TASK_NAME";
        int taskId = 123; // Arbitrary task ID for testing
        RunningTaskInfo runningTaskInfo =
                createRunningTaskInfo(taskId, DEFAULT_DISPLAY, -1);
        mCarActivityService.onRootTaskAppeared(
                rootTaskName, runningTaskInfo, /* rootTaskToken= */ null);

        assertThat(mCarActivityService.getRootTaskName(taskId)).isEqualTo(rootTaskName);
    }

    /**
     * Verifies that `getRootTaskName` returns {@code null} when queried with an untracked
     * or non-existent task ID.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void getRootTaskName_returnsNullIfNotExist() {
        int taskId = 123; // Arbitrary task ID for testing
        RunningTaskInfo runningTaskInfo =
                createRunningTaskInfo(taskId, DEFAULT_DISPLAY, -1);
        mCarActivityService.onRootTaskAppeared(
                "TEST_ROOT_TASK_NAME", runningTaskInfo, /* rootTaskToken= */ null);

        int nonExistentTaskId = 456; // Arbitrary non-existent task ID for testing
        assertThat(mCarActivityService.getRootTaskName(nonExistentTaskId)).isNull();
    }

    /**
     * Verifies that `getDisplayIdForTask` correctly maps and returns the assigned display ID
     * when queried with an existing root task's ID.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void getDisplayIdForTask() {
        String rootTaskName = "TEST_ROOT_TASK_NAME";
        int taskId = 123; // Arbitrary task ID for testing
        int displayId = 2; // Arbitrary display ID for testing
        RunningTaskInfo runningTaskInfo =
                createRunningTaskInfo(taskId, displayId, -1);

        IBinder mockToken = mock(IBinder.class);
        mCarActivityService.registerTaskMonitor(mockToken);
        mCarActivityService.onTaskAppeared(mockToken, runningTaskInfo, /* leash= */ null);

        mCarActivityService.onRootTaskAppeared(
                rootTaskName, runningTaskInfo, /* rootTaskToken= */ null);

        assertThat(mCarActivityService.getDisplayIdForTask(taskId)).isEqualTo(displayId);
    }

    /**
     * Verifies that `getDisplayIdForTask` safely falls back to returning the default mapped
     * display ID when queried with an untracked or non-existent task ID.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void getDisplayIdForTask_returnsDefaultIfNotExist() {
        int nonExistentTaskId = 456; // Arbitrary non-existent task ID for testing
        assertThat(mCarActivityService.getDisplayIdForTask(nonExistentTaskId))
                .isEqualTo(Display.INVALID_DISPLAY);
    }

    @Test
    @EnableFlags({FLAG_ROOT_TASK_CLUSTER})
    public void registerRootTaskListener() {
        RootTaskListener mockListener = mock(RootTaskListener.class);
        mCarActivityService.registerRootTaskListener(mockListener);
        String rootTaskName = "TEST_ROOT_TASK_NAME";
        RunningTaskInfo runningTaskInfo = new RunningTaskInfo();

        mCarActivityService.onRootTaskAppeared(
                rootTaskName, runningTaskInfo, /* rootTaskToken= */ null);
        verify(mockListener).onRootTaskAppeared(rootTaskName);

        mCarActivityService.onRootTaskVanished(runningTaskInfo.getTaskId());
        verify(mockListener).onRootTaskVanished(rootTaskName);
    }

    @Test
    @EnableFlags({FLAG_ROOT_TASK_CLUSTER})
    public void unregisterRootTaskListener() {
        RootTaskListener mockListener = mock(RootTaskListener.class);
        mCarActivityService.registerRootTaskListener(mockListener);
        mCarActivityService.unregisterRootTaskListener(mockListener);
        RunningTaskInfo runningTaskInfo = new RunningTaskInfo();

        mCarActivityService.onRootTaskAppeared(
                "rootTaskName", runningTaskInfo, /* rootTaskToken= */ null);
        verifyNoInteractions(mockListener);

        mCarActivityService.onRootTaskVanished(runningTaskInfo.getTaskId());
        verifyNoInteractions(mockListener);
    }

    @Test
    public void onRootTaskAppearedThrowsException_withoutPermission() {
        when(mContext.checkCallingOrSelfPermission(eq(MANAGE_ACTIVITY_TASKS)))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        assertThrows(SecurityException.class,
                () -> mCarActivityService.onRootTaskAppeared(
                        "TEST_ROOT_TASK", new RunningTaskInfo(), new Binder()));
    }

    @Test
    public void onRootTaskCreatedThrowsException_withoutPermission() {
        when(mContext.checkCallingOrSelfPermission(eq(MANAGE_ACTIVITY_TASKS)))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        assertThrows(SecurityException.class,
                () -> mCarActivityService.onRootTaskCreated(
                        "TEST_ROOT_TASK", new RunningTaskInfo(), new Binder()));
    }

    @Test
    public void onRootTaskVanishedThrowsException_withoutPermission() {
        when(mContext.checkCallingOrSelfPermission(eq(MANAGE_ACTIVITY_TASKS)))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        assertThrows(SecurityException.class,
                () -> mCarActivityService.onRootTaskVanished(1234));
    }

    @Test
    public void onRootTaskVanished_nonExistingTaskId_doesNotThrow() {
        mCarActivityService.onRootTaskVanished(999999);
    }

    @Test
    public void moveTaskToDisplay_withoutPermission_throwsException() {
        when(mContext.checkCallingOrSelfPermission(eq(Car.PERMISSION_CONTROL_CAR_APP_LAUNCH)))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        assertThrows(SecurityException.class,
                () -> mCarActivityService.moveTaskToDisplay(TASK_ID, DISPLAY_ID));
    }

    @Test
    public void moveTaskToDisplay_proxyNotRegistered_noOp() {
        when(mContext.checkCallingOrSelfPermission(eq(Car.PERMISSION_CONTROL_CAR_APP_LAUNCH)))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        mCarActivityService.moveTaskToDisplay(TASK_ID, DISPLAY_ID);

        verifyNoInteractions(mMockCarSystemUIProxy);
    }

    @Test
    @EnableFlags(Flags.FLAG_MOVE_TASK_TO_DISPLAY)
    public void moveTaskToDisplay_invokesCarSystemUIProxy() throws RemoteException {
        when(mContext.checkCallingOrSelfPermission(eq(Car.PERMISSION_CONTROL_CAR_APP_LAUNCH)))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        IBinder mockBinder = mock(IBinder.class);
        when(mMockCarSystemUIProxy.asBinder()).thenReturn(mockBinder);

        mCarActivityService.registerCarSystemUIProxy(mMockCarSystemUIProxy);

        mCarActivityService.moveTaskToDisplay(TASK_ID, DISPLAY_ID);

        verify(mMockCarSystemUIProxy).moveTaskToDisplay(TASK_ID, DISPLAY_ID);
    }

    @Test
    public void moveTaskToDisplay_proxyThrowsRemoteException_throwsRuntimeException()
            throws RemoteException {
        when(mContext.checkCallingOrSelfPermission(eq(Car.PERMISSION_CONTROL_CAR_APP_LAUNCH)))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        IBinder mockBinder = mock(IBinder.class);
        when(mMockCarSystemUIProxy.asBinder()).thenReturn(mockBinder);

        mCarActivityService.registerCarSystemUIProxy(mMockCarSystemUIProxy);

        doThrow(new RemoteException("Test RemoteException"))
                .when(mMockCarSystemUIProxy).moveTaskToDisplay(TASK_ID, DISPLAY_ID);

        assertThrows(RuntimeException.class,
                () -> mCarActivityService.moveTaskToDisplay(TASK_ID, DISPLAY_ID));
    }

    /**
     * Verifies that `getParentRootTaskName` traverses the task hierarchy to return the parent's
     * foundational root task name when queried with a nested child task ID.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void getParentRootTaskName_withChildTaskId_resolvesCorrectly() {
        IBinder mockToken = mock(IBinder.class);
        mCarActivityService.registerTaskMonitor(mockToken);

        String rootTaskName = "TEST_ROOT_TASK_NAME";
        int rootTaskId = 200;
        RunningTaskInfo rootTaskInfo =
                createRunningTaskInfo(rootTaskId, DEFAULT_DISPLAY, -1);
        mCarActivityService.onRootTaskAppeared(
                rootTaskName, rootTaskInfo, /* rootTaskToken= */ null);

        int childTaskId = 101;
        RunningTaskInfo childTaskInfo =
                createRunningTaskInfo(childTaskId, DEFAULT_DISPLAY, rootTaskId);

        mCarActivityService.onTaskAppeared(mockToken, childTaskInfo, /* leash= */ null);

        assertThat(mCarActivityService.getParentRootTaskName(childTaskId)).isEqualTo(rootTaskName);
    }

    /**
     * Verifies that `getDisplayIdForTask` directly returns the child task's locally
     * declared display ID without traversing the parent relationship.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void getDisplayIdForChildTask_returnsDirectDisplayId() {
        IBinder mockToken = mock(IBinder.class);
        mCarActivityService.registerTaskMonitor(mockToken);

        int childTaskId = 101;
        int displayId = 3;
        RunningTaskInfo childTaskInfo =
                createRunningTaskInfo(childTaskId, displayId, -1);

        mCarActivityService.onTaskAppeared(mockToken, childTaskInfo, /* leash= */ null);

        assertThat(mCarActivityService.getDisplayIdForTask(childTaskId)).isEqualTo(displayId);
    }

    private RunningTaskInfo createRunningTaskInfo(int taskId, int displayId,
            int parentTaskId) {
        RunningTaskInfo info = new RunningTaskInfo();
        info.taskId = taskId;
        info.displayId = displayId;
        info.parentTaskId = parentTaskId;
        return info;
    }
}
