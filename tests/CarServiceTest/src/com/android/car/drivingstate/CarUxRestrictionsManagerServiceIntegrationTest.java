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

package com.android.car.drivingstate;

import static android.app.ActivityTaskManager.INVALID_TASK_ID;
import static android.car.CarOccupantZoneManager.DISPLAY_TYPE_MAIN;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager.RunningTaskInfo;
import android.car.Car;
import android.car.VehicleAreaSeat;
import android.car.drivingstate.CarDrivingStateEvent;
import android.car.drivingstate.CarDrivingStateManager;
import android.car.drivingstate.CarUxRestrictions;
import android.car.drivingstate.CarUxRestrictionsConfiguration;
import android.car.drivingstate.CarUxRestrictionsManager;
import android.car.feature.Flags;
import android.car.hardware.CarPropertyValue;
import android.content.Context;
import android.hardware.automotive.vehicle.VehicleGear;
import android.hardware.automotive.vehicle.VehicleProperty;
import android.os.Binder;
import android.os.IBinder;
import android.os.Looper;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.ContextThemeWrapper;
import android.view.Display;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.car.CarLocalServices;
import com.android.car.MockedCarTestBase;
import com.android.car.am.CarActivityService;
import com.android.car.hal.test.AidlVehiclePropValueBuilder;

import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

/**
 * Integration tests for {@link CarUxRestrictionsManagerService}'s handling of per-root-task
 * UX restrictions. This verifies that multi-window containers (root tasks) receive accurate
 * configurations and fallbacks during VHAL state transitions.
 *
 * <p>// TODO(b/543430642): Add support for dynamic on-the-fly task panel creation via WindowManager
 * Shell so integration tests can exercise real task containers instead of simulated events.
 */
@RunWith(AndroidJUnit4.class)
@SmallTest
@EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
public class CarUxRestrictionsManagerServiceIntegrationTest extends MockedCarTestBase {
    @ClassRule
    public static final SetFlagsRule.ClassRule mClassRule = new SetFlagsRule.ClassRule();
    @Rule
    public final SetFlagsRule mSetFlagsRule = mClassRule.createSetFlagsRule();

    private CarUxRestrictionsManager mCarUxRManager;
    private CarDrivingStateManager mDrivingStateManager;
    private CarDrivingStateTestListener mDrivingStateTestListener;
    private CarActivityService mCarActivityService;
    private IBinder mMockToken;

    private static final String ROOT_TASK_NAME_RELAXED = "TEST_ROOT_TASK_RELAXED";
    private static final String ROOT_TASK_NAME_STRICT = "TEST_ROOT_TASK_STRICT";

    @Override
    protected void configureMockedHal() {
        addAidlProperty(
                VehicleProperty.PERF_VEHICLE_SPEED,
                AidlVehiclePropValueBuilder.newBuilder(VehicleProperty.PERF_VEHICLE_SPEED)
                        .addFloatValues(0f)
                        .build());
        addAidlProperty(
                VehicleProperty.GEAR_SELECTION,
                AidlVehiclePropValueBuilder.newBuilder(VehicleProperty.GEAR_SELECTION)
                        .addIntValues(VehicleGear.GEAR_PARK)
                        .build());
        addAidlProperty(
                VehicleProperty.PARKING_BRAKE_ON,
                AidlVehiclePropValueBuilder.newBuilder(VehicleProperty.PARKING_BRAKE_ON)
                        .setBooleanValue(false)
                        .build());
        addAidlProperty(
                VehicleProperty.IGNITION_STATE,
                AidlVehiclePropValueBuilder.newBuilder(VehicleProperty.IGNITION_STATE)
                        .addIntValues(0)
                        .build());
        addAidlStaticProperty(
                VehicleProperty.INFO_DRIVER_SEAT,
                AidlVehiclePropValueBuilder.newBuilder(VehicleProperty.INFO_DRIVER_SEAT)
                        .addIntValues(VehicleAreaSeat.SEAT_ROW_1_LEFT)
                        .build());
    }

    @Override
    public void setUp() throws Exception {
        if (Looper.myLooper() == null) {
            Looper.prepare();
        }
        super.setUp();
        mCarUxRManager =
                (CarUxRestrictionsManager) getCar().getCarManager(Car.CAR_UX_RESTRICTION_SERVICE);
        assertThat(mCarUxRManager).isNotNull();
        mDrivingStateManager =
                (CarDrivingStateManager) getCar().getCarManager(Car.CAR_DRIVING_STATE_SERVICE);
        assertThat(mDrivingStateManager).isNotNull();
        mDrivingStateTestListener = new CarDrivingStateTestListener();
        mDrivingStateManager.registerListener(mDrivingStateTestListener);

        mCarActivityService = CarLocalServices.getService(CarActivityService.class);
        mMockToken = new Binder();
        mCarActivityService.registerTaskMonitor(mMockToken);

        ((MockedCarTestContext) getContext()).setAllowedPermissions(
                new String[] {
                        Car.PERMISSION_CAR_UX_RESTRICTIONS_CONFIGURATION,
                        Manifest.permission.MANAGE_ACTIVITY_TASKS
                });
        mCarUxRManager.updateRootTaskUxRestrictionsConfigurations(
                mMockToken, createTestConfigurations());
    }

    @Override
    public void tearDown() throws Exception {
        if (mCarActivityService != null && mMockToken != null) {
            mCarActivityService.unregisterTaskMonitor(mMockToken);
        }
        if (mCarUxRManager != null && mDrivingStateTestListener != null) {
            mCarUxRManager.unregisterListenerForUiContext(mDrivingStateTestListener);
        }
        if (mDrivingStateManager != null) {
            mDrivingStateManager.unregisterListener();
        }
        super.tearDown();
    }

    /**
     * Verifies that moving a task between heavily restricted and relaxed root tasks actively
     * updates the driving restrictions dispatched to listeners when the vehicle is in a
     * moving state.
     */
    @Test
    public void testTaskMovedToDifferentRootTask_receiveUpdatedRestrictions() throws Exception {
        createRootTask(ROOT_TASK_NAME_RELAXED, /* taskId= */ 200);
        createRootTask(ROOT_TASK_NAME_STRICT, /* taskId= */ 300);
        createChildTask(/* childTaskId= */ 101, /* parentTaskId= */ 200);
        Context uiContext = createUiContextForTask(/* taskId= */ 101);
        registerListenerForTask(uiContext);
        triggerVehicleMovingState();
        CarUxRestrictions r1 = mCarUxRManager.getCurrentCarUxRestrictions(uiContext);

        updateChildTaskParent(/* childTaskId= */ 101, /* newParentTaskId= */ 300);
        CarUxRestrictions r2 = mDrivingStateTestListener.waitForUxRestrictionsChange(
                /* expectedDo= */ true);

        assertThat(r1).isNotNull();
        assertThat(r1.isRequiresDistractionOptimization()).isFalse();
        assertThat(r2).isNotNull();
        assertThat(r2.isRequiresDistractionOptimization()).isTrue();
    }

    /**
     * Verifies that when a generic task appears in an unknown or unmapped root task container,
     * the system gracefully falls back to the safest restriction state based on the vehicle speed.
     */
    @Test
    public void testDefaultFallbackRestrictions_fallsbackToRestrictedState() throws Exception {
        createChildTask(/* childTaskId= */ 999, /* parentTaskId= */ INVALID_TASK_ID);
        Context uiContext = createUiContextForTask(/* taskId= */ 999);
        registerListenerForTask(uiContext);

        triggerVehicleMovingState();
        CarUxRestrictions r = mDrivingStateTestListener.waitForUxRestrictionsChange(true);

        assertThat(r).isNotNull();
        assertThat(r.isRequiresDistractionOptimization()).isTrue();
    }

    // TODO(b/546185057): Add tests for user switch scenario, system ui RRO update scenario ->
    // with different orders of the callbacks

    private RunningTaskInfo buildTaskInfo(int taskId, int parentTaskId) {
        RunningTaskInfo info = new RunningTaskInfo();
        info.taskId = taskId;
        info.parentTaskId = parentTaskId;
        info.displayId = Display.DEFAULT_DISPLAY;
        return info;
    }

    private void createRootTask(String rootTaskName, int taskId) {
        RunningTaskInfo rootTask = buildTaskInfo(taskId, INVALID_TASK_ID);
        mCarActivityService.onRootTaskAppeared(rootTaskName, rootTask, /* rootTaskToken= */ null);
    }

    private void createChildTask(int childTaskId, int parentTaskId) {
        RunningTaskInfo childTask = buildTaskInfo(childTaskId, parentTaskId);
        mCarActivityService.onTaskAppeared(mMockToken, childTask, /* leash= */ null);
    }

    private void updateChildTaskParent(int childTaskId, int newParentTaskId) {
        RunningTaskInfo updatedTask = buildTaskInfo(childTaskId, newParentTaskId);
        mCarActivityService.onTaskInfoChanged(mMockToken, updatedTask);
    }

    private Context createUiContextForTask(int taskId) {
        Activity mockActivity = mock(Activity.class);
        when(mockActivity.getTaskId()).thenReturn(taskId);
        when(mockActivity.isUiContext()).thenReturn(true);
        return new ContextThemeWrapper(mockActivity, 0);
    }

    private void registerListenerForTask(Context uiContext) {
        mCarUxRManager.registerListenerForUiContext(
                uiContext, Runnable::run, mDrivingStateTestListener);
    }

    private List<CarUxRestrictionsConfiguration> createTestConfigurations() {
        CarUxRestrictionsConfiguration relaxedConfig =
                new CarUxRestrictionsConfiguration.Builder()
                        .setOccupantZoneId(0)
                        .setDisplayType(DISPLAY_TYPE_MAIN)
                        .setRootTaskName(ROOT_TASK_NAME_RELAXED)
                        .setUxRestrictions(
                                CarDrivingStateEvent.DRIVING_STATE_MOVING,
                                /* requiresOptimization= */ false,
                                CarUxRestrictions.UX_RESTRICTIONS_BASELINE)
                        .build();

        CarUxRestrictionsConfiguration strictConfig =
                new CarUxRestrictionsConfiguration.Builder()
                        .setOccupantZoneId(0)
                        .setDisplayType(DISPLAY_TYPE_MAIN)
                        .setRootTaskName(ROOT_TASK_NAME_STRICT)
                        .setUxRestrictions(
                                CarDrivingStateEvent.DRIVING_STATE_MOVING,
                                /* requiresOptimization= */ true,
                                CarUxRestrictions.UX_RESTRICTIONS_FULLY_RESTRICTED)
                        .build();

        return List.of(relaxedConfig, strictConfig);
    }

    private void triggerVehicleMovingState() {
        mDrivingStateTestListener.reset();
        aidlInjectVehicleSpeedEvent(
                /* value= */ 15f, /* status= */ CarPropertyValue.STATUS_AVAILABLE);
        aidlInjectIntEvent(
                /* propertyId= */ VehicleProperty.GEAR_SELECTION,
                /* value= */ VehicleGear.GEAR_DRIVE,
                /* status= */ CarPropertyValue.STATUS_AVAILABLE);
        try {
            mDrivingStateTestListener.waitForDrivingStateChange();
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }
    }
}
