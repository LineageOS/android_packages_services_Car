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
package com.android.car;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import android.annotation.UserIdInt;
import android.car.VehiclePropertyIds;
import android.car.builtin.os.BuildHelper;
import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.automotive.vehicle.VehicleGear;
import android.hardware.automotive.vehicle.VehiclePropError;
import android.os.Process;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.ArrayMap;
import android.view.Display;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.car.hal.HalPropValueBuilder;
import com.android.car.hal.VehicleHal;
import com.android.car.internal.util.IndentingPrintWriter;
import com.android.car.pm.CarPackageManagerService;
import com.android.car.systeminterface.SystemInterface;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Map;

@RunWith(AndroidJUnit4.class)
public class CarShellCommandTest extends MockedCarTestBase {
    private static final int CURRENT_USER_ID = 0;
    private static final int RESULT_OK = 0;
    private static final int RESULT_ERROR = -1;
    private static final String COMMAND_GET_DENSITY_SCALE_FACTOR = "get-density-scale-factor";
    private static final String COMMAND_SET_DENSITY_SCALE_FACTOR = "set-density-scale-factor";
    private static final String PARAM_USER = "--user";
    private static final String PARAM_DISPLAY = "--display";

    // Testing Constants
    private static final int VEHICLE_SPEED_PROP_ID = VehiclePropertyIds.PERF_VEHICLE_SPEED;
    private static final int HVAC_TEMPERATURE_PROP_ID = VehiclePropertyIds.HVAC_TEMPERATURE_SET;
    private static final int DEFAULT_GLOBAL_AREA_ID = 1;
    private static final String DEFAULT_VEHICLE_SPEED_STRING = "10.5";
    private static final String DEFAULT_ERROR_CODE = "10";
    private static final float DEFAULT_SAMPLE_RATE_HZ = 10.0f;
    private static final long DEFAULT_DURATION_S = 5;
    private static final String DEFAULT_DELAY_TIME_STRING = "10";
    private static final int DEFAULT_ALL_PROPERTIES_OR_AREAS = Integer.parseInt(
            CarShellCommand.PARAM_ALL_PROPERTIES_OR_AREA_IDS);

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    @Mock
    private Context mContext;
    @Mock
    private VehicleHal mVehicleHal;
    @Mock
    private CarFeatureController mCarFeatureController;
    @Mock
    private SystemInterface mSystemInterface;
    @Mock
    private IndentingPrintWriter mIndentingPrintWriter;
    @Mock
    private CarPackageManagerService mCarPackageManagerService;
    private CarShellCommand mCarShellCommand;
    private int mCallingUid = Process.ROOT_UID;

    @Override
    protected MockitoSession createMockingSession() {
        return mockitoSession()
                .initMocks(this)
                .spyStatic(BuildHelper.class)
                .strictness(Strictness.LENIENT)
                .startMocking();
    }

    @Override
    public void setUp() throws Exception {
        super.setUp();
        Map<Class, CarSystemService> allServicesByClazz = new ArrayMap<>();
        allServicesByClazz.put(CarPackageManagerService.class, mCarPackageManagerService);
        mCarShellCommand =
                new CarShellCommand(mContext, mVehicleHal, mCarFeatureController, mSystemInterface,
                        allServicesByClazz) {
                    @Override
                    @UserIdInt
                    int getActivityManagerCurrentUser() {
                        return CURRENT_USER_ID;
                    }

                    @Override
                    int getCallingUid() {
                        return mCallingUid;
                    }
                };
    }

    @Test
    public void getDensityScaleFactor_validPkg_defaultUserDisplay() {
        String testPkg = "test.displaycompat";
        int userId = CURRENT_USER_ID;
        int displayId = Display.DEFAULT_DISPLAY;
        float densityScaleFactor = 0.5f;
        when(mCarPackageManagerService.getDensityScaleFactor(eq(testPkg),
                eq(userId), eq(displayId))).thenReturn(densityScaleFactor);

        int resultCode = mCarShellCommand.exec(
                new String[]{COMMAND_GET_DENSITY_SCALE_FACTOR, testPkg},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mIndentingPrintWriter).println(eq(densityScaleFactor));
    }

    @Test
    public void getDensityScaleFactor_invalidPkg_defaultUserDisplay() {
        String testPkg = "test.displaycompat.invalid";
        int userId = CURRENT_USER_ID;
        int displayId = Display.DEFAULT_DISPLAY;
        when(mCarPackageManagerService.getDensityScaleFactor(eq(testPkg),
                eq(userId), eq(displayId))).thenThrow(new IllegalArgumentException());

        int resultCode = mCarShellCommand.exec(
                new String[]{COMMAND_GET_DENSITY_SCALE_FACTOR, testPkg},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
    }

    @Test
    public void getDensityScaleFactor_validPkgUser_defaultDisplay() {
        String testPkg = "test.displaycompat";
        int userId = 20;
        int displayId = Display.DEFAULT_DISPLAY;
        float densityScaleFactor = 0.5f;
        when(mCarPackageManagerService.getDensityScaleFactor(eq(testPkg),
                eq(userId), eq(displayId))).thenReturn(densityScaleFactor);

        int resultCode = mCarShellCommand.exec(
                new String[]{COMMAND_GET_DENSITY_SCALE_FACTOR, testPkg,
                        PARAM_USER, String.valueOf(userId)},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mIndentingPrintWriter).println(eq(densityScaleFactor));
    }

    @Test
    public void getDensityScaleFactor_validPkg_inValidUser_defaultDisplay() {
        String testPkg = "test.displaycompat";
        int userId = 100;
        int displayId = Display.DEFAULT_DISPLAY;
        when(mCarPackageManagerService.getDensityScaleFactor(eq(testPkg),
                eq(userId), eq(displayId))).thenThrow(new IllegalArgumentException());

        int resultCode = mCarShellCommand.exec(
                new String[]{COMMAND_GET_DENSITY_SCALE_FACTOR, testPkg,
                        PARAM_USER, String.valueOf(userId)},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
    }

    @Test
    public void getDensityScaleFactor_validPkgDisplay_defaultUser() {
        String testPkg = "test.displaycompat";
        int userId = CURRENT_USER_ID;
        int displayId = 10;
        float densityScaleFactor = 0.5f;
        when(mCarPackageManagerService.getDensityScaleFactor(eq(testPkg),
                eq(userId), eq(displayId))).thenReturn(densityScaleFactor);

        int resultCode = mCarShellCommand.exec(
                new String[]{COMMAND_GET_DENSITY_SCALE_FACTOR, testPkg,
                        PARAM_DISPLAY, String.valueOf(displayId)},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mIndentingPrintWriter).println(eq(densityScaleFactor));
    }

    @Test
    public void getDensityScaleFactor_validPkg_invalidDisplay_defaultUser() {
        String testPkg = "test.displaycompat";
        int userId = CURRENT_USER_ID;
        int displayId = 100;
        when(mCarPackageManagerService.getDensityScaleFactor(eq(testPkg),
                eq(userId), eq(displayId))).thenThrow(new IllegalArgumentException());

        int resultCode = mCarShellCommand.exec(
                new String[]{COMMAND_GET_DENSITY_SCALE_FACTOR, testPkg,
                        PARAM_DISPLAY, String.valueOf(displayId)},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
    }

    @Test
    public void getDensityScaleFactor_nullPkg_validUserDisplay() {
        String testPkg = "test.displaycompat";
        int userId = CURRENT_USER_ID;
        int displayId = 100;
        float densityScaleFactor = 0.5f;
        when(mCarPackageManagerService.getDensityScaleFactor(eq(testPkg),
                eq(userId), eq(displayId))).thenReturn(densityScaleFactor);

        int resultCode = mCarShellCommand.exec(
                new String[]{COMMAND_GET_DENSITY_SCALE_FACTOR,
                        PARAM_DISPLAY, String.valueOf(displayId),
                        PARAM_USER, String.valueOf(userId)},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
    }

    @Test
    public void getDensityScaleFactor_multiplePkg_validUserDisplay() {
        String testPkg1 = "test.displaycompat.1";
        String testPkg2 = "test.displaycompat.2";
        int userId = CURRENT_USER_ID;
        int displayId = 100;
        float densityScaleFactor = 0.5f;
        when(mCarPackageManagerService.getDensityScaleFactor(eq(testPkg1),
                eq(userId), eq(displayId))).thenReturn(densityScaleFactor);
        when(mCarPackageManagerService.getDensityScaleFactor(eq(testPkg2),
                eq(userId), eq(displayId))).thenReturn(densityScaleFactor);

        int resultCode = mCarShellCommand.exec(
                new String[]{COMMAND_GET_DENSITY_SCALE_FACTOR,
                        testPkg1, testPkg2,
                        PARAM_DISPLAY, String.valueOf(displayId),
                        PARAM_USER, String.valueOf(userId)},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
    }

    @Test
    public void setDensityScaleFactor_validPkg_defaultUserDisplay() {
        String testPkg = "test.displaycompat";
        int userId = CURRENT_USER_ID;
        int displayId = Display.DEFAULT_DISPLAY;
        float densityScaleFactor = 0.5f;

        int resultCode = mCarShellCommand.exec(
                new String[]{COMMAND_SET_DENSITY_SCALE_FACTOR,
                        testPkg, String.valueOf(densityScaleFactor)},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mCarPackageManagerService).setDensityScaleFactor(eq(testPkg), eq(userId),
                eq(displayId), eq(densityScaleFactor));
    }

    @Test
    public void setDensityScaleFactor_invalidPkg_defaultUserDisplay() {
        String testPkg = "test.displaycompat.invalid";
        int userId = CURRENT_USER_ID;
        int displayId = Display.DEFAULT_DISPLAY;
        float densityScaleFactor = 0.5f;
        doThrow(new IllegalArgumentException()).when(mCarPackageManagerService)
                .setDensityScaleFactor(eq(testPkg), eq(userId), eq(displayId),
                        eq(densityScaleFactor));

        int resultCode = mCarShellCommand.exec(
                new String[]{COMMAND_SET_DENSITY_SCALE_FACTOR,
                        testPkg, String.valueOf(densityScaleFactor)},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
    }

    @Test
    public void setDensityScaleFactor_validPkgUser_defaultDisplay() {
        String testPkg = "test.displaycompat";
        int userId = 20;
        int displayId = Display.DEFAULT_DISPLAY;
        float densityScaleFactor = 0.5f;

        int resultCode = mCarShellCommand.exec(
                new String[]{COMMAND_SET_DENSITY_SCALE_FACTOR,
                        testPkg, String.valueOf(densityScaleFactor),
                        PARAM_USER, String.valueOf(userId)},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mCarPackageManagerService).setDensityScaleFactor(eq(testPkg), eq(userId),
                eq(displayId), eq(densityScaleFactor));
    }

    @Test
    public void setDensityScaleFactor_validPkg_inValidUser_defaultDisplay() {
        String testPkg = "test.displaycompat";
        int userId = 100;
        int displayId = Display.DEFAULT_DISPLAY;
        float densityScaleFactor = 0.5f;
        doThrow(new IllegalArgumentException()).when(mCarPackageManagerService)
                .setDensityScaleFactor(eq(testPkg), eq(userId), eq(displayId),
                        eq(densityScaleFactor));

        int resultCode = mCarShellCommand.exec(
                new String[]{COMMAND_SET_DENSITY_SCALE_FACTOR,
                        testPkg, String.valueOf(densityScaleFactor),
                        PARAM_USER, String.valueOf(userId)},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
    }

    @Test
    public void setDensityScaleFactor_validPkgDisplay_defaultUser() {
        String testPkg = "test.displaycompat";
        int userId = CURRENT_USER_ID;
        int displayId = 10;
        float densityScaleFactor = 0.5f;

        int resultCode = mCarShellCommand.exec(
                new String[]{COMMAND_SET_DENSITY_SCALE_FACTOR,
                        testPkg, String.valueOf(densityScaleFactor),
                        PARAM_DISPLAY, String.valueOf(displayId)},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mCarPackageManagerService).setDensityScaleFactor(eq(testPkg), eq(userId),
                eq(displayId), eq(densityScaleFactor));
    }

    @Test
    public void setDensityScaleFactor_validPkg_invalidDisplay_defaultUser() {
        String testPkg = "test.displaycompat";
        int userId = CURRENT_USER_ID;
        int displayId = 100;
        float densityScaleFactor = 0.5f;
        doThrow(new IllegalArgumentException()).when(mCarPackageManagerService)
                .setDensityScaleFactor(eq(testPkg), eq(userId), eq(displayId),
                        eq(densityScaleFactor));

        int resultCode = mCarShellCommand.exec(
                new String[]{COMMAND_SET_DENSITY_SCALE_FACTOR,
                        testPkg, String.valueOf(densityScaleFactor),
                        PARAM_DISPLAY, String.valueOf(displayId)},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
    }

    @Test
    public void setDensityScaleFactor_nullPkg_validUserDisplay() {
        int userId = CURRENT_USER_ID;
        int displayId = 100;
        float densityScaleFactor = 0.5f;

        int resultCode = mCarShellCommand.exec(
                new String[]{COMMAND_SET_DENSITY_SCALE_FACTOR,
                        String.valueOf(densityScaleFactor),
                        PARAM_DISPLAY, String.valueOf(displayId),
                        PARAM_USER, String.valueOf(userId)},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
    }

    @Test
    public void setDensityScaleFactor_multiplePkg_validUserDisplay() {
        String testPkg1 = "test.displaycompat.1";
        String testPkg2 = "test.displaycompat.2";
        int userId = CURRENT_USER_ID;
        int displayId = 100;
        float densityScaleFactor = 0.5f;

        int resultCode = mCarShellCommand.exec(
                new String[]{COMMAND_SET_DENSITY_SCALE_FACTOR,
                        testPkg1, testPkg2, String.valueOf(densityScaleFactor),
                        PARAM_DISPLAY, String.valueOf(displayId),
                        PARAM_USER, String.valueOf(userId)},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
    }

    @Test
    public void setDensityScaleFactor_nullScaleFactor_validPkgUserDisplay() {
        String testPkg = "test.displaycompat";
        int userId = CURRENT_USER_ID;
        int displayId = 100;

        int resultCode = mCarShellCommand.exec(
                new String[]{COMMAND_SET_DENSITY_SCALE_FACTOR,
                        testPkg,
                        PARAM_DISPLAY, String.valueOf(displayId),
                        PARAM_USER, String.valueOf(userId)},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
    }

    @Test
    public void setDensityScaleFactor_invalidScaleFactor_validPkgUserDisplay() {
        String testPkg = "test.displaycompat";
        int userId = CURRENT_USER_ID;
        int displayId = 100;
        float densityScaleFactor = -5f;

        int resultCode = mCarShellCommand.exec(
                new String[]{COMMAND_SET_DENSITY_SCALE_FACTOR,
                        testPkg, String.valueOf(densityScaleFactor),
                        PARAM_DISPLAY, String.valueOf(displayId),
                        PARAM_USER, String.valueOf(userId)},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
    }

    @Test
    public void setDensityScaleFactor_multipleScaleFactor_validPkgUserDisplay() {
        String testPkg = "test.displaycompat";
        int userId = CURRENT_USER_ID;
        int displayId = 100;
        float densityScaleFactor1 = 0.4f;
        float densityScaleFactor2 = 0.5f;

        int resultCode = mCarShellCommand.exec(
                new String[]{COMMAND_SET_DENSITY_SCALE_FACTOR,
                        testPkg,
                        String.valueOf(densityScaleFactor1), String.valueOf(densityScaleFactor2),
                        PARAM_DISPLAY, String.valueOf(displayId),
                        PARAM_USER, String.valueOf(userId)},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
    }

    @Test
    public void injectErrorEvent_validArgs() {
        int resultCode = mCarShellCommand.exec(
                new String[]{
                        CarShellCommand.COMMAND_INJECT_ERROR_EVENT,
                        String.valueOf(VEHICLE_SPEED_PROP_ID),
                        String.valueOf(DEFAULT_GLOBAL_AREA_ID), DEFAULT_ERROR_CODE},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_OK);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<VehiclePropError>> captor = ArgumentCaptor.forClass(List.class);
        verify(mVehicleHal).onPropertySetError(captor.capture());

        List<VehiclePropError> errors = captor.getValue();
        assertThat(errors).hasSize(1);
        assertThat(errors.get(0).propId).isEqualTo(VEHICLE_SPEED_PROP_ID);
        assertThat(errors.get(0).areaId).isEqualTo(DEFAULT_GLOBAL_AREA_ID);
        assertThat(errors.get(0).errorCode).isEqualTo(Integer.decode(DEFAULT_ERROR_CODE));
    }

    @Test
    public void injectErrorEvent_invalidArgs_tooFew() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_INJECT_ERROR_EVENT,
                        String.valueOf(VEHICLE_SPEED_PROP_ID)},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).println("Incorrect number of arguments.");
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void injectErrorEvent_invalidArgs_tooMany() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_INJECT_ERROR_EVENT,
                        String.valueOf(VEHICLE_SPEED_PROP_ID),
                        String.valueOf(DEFAULT_GLOBAL_AREA_ID), DEFAULT_ERROR_CODE, "extra"},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).println("Incorrect number of arguments.");
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void injectErrorEvent_invalidArgs_badPropertyId() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_INJECT_ERROR_EVENT,
                        "not_a_number",
                        String.valueOf(DEFAULT_GLOBAL_AREA_ID), DEFAULT_ERROR_CODE},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).println(contains("Invalid arguments: "));
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void injectErrorEvent_invalidArgs_badAreaId() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_INJECT_ERROR_EVENT,
                        String.valueOf(VEHICLE_SPEED_PROP_ID),
                        "not_a_number", DEFAULT_ERROR_CODE},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).println(contains("Invalid arguments: "));
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void injectErrorEvent_invalidArgs_badErrorCode() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_INJECT_ERROR_EVENT,
                        String.valueOf(VEHICLE_SPEED_PROP_ID),
                        String.valueOf(DEFAULT_GLOBAL_AREA_ID), "10.7"},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).println(contains("Invalid arguments: "));
        verifyNoInteractions(mVehicleHal);
    }


    @Test
    public void injectVhalEvent_validArgs_withAreaId() {
        int resultCode = mCarShellCommand.exec(
                new String[]{
                        CarShellCommand.COMMAND_INJECT_VHAL_EVENT,
                        String.valueOf(HVAC_TEMPERATURE_PROP_ID),
                        String.valueOf(DEFAULT_GLOBAL_AREA_ID), DEFAULT_VEHICLE_SPEED_STRING},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mVehicleHal).injectVhalEvent(eq(HVAC_TEMPERATURE_PROP_ID),
                eq(DEFAULT_GLOBAL_AREA_ID), eq(DEFAULT_VEHICLE_SPEED_STRING), eq(0));
    }

    @Test
    public void injectVhalEvent_validArgs_globalArea() {
        int defaultAreaId = 0;

        int resultCode = mCarShellCommand.exec(
                new String[]{
                        CarShellCommand.COMMAND_INJECT_VHAL_EVENT,
                        String.valueOf(VEHICLE_SPEED_PROP_ID),
                        DEFAULT_VEHICLE_SPEED_STRING},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mVehicleHal).injectVhalEvent(eq(VEHICLE_SPEED_PROP_ID), eq(defaultAreaId),
                eq(DEFAULT_VEHICLE_SPEED_STRING), eq(0));
    }

    @Test
    public void injectVhalEvent_validArgs_withDelayTime() {
        int defaultAreaId = 0;

        int resultCode = mCarShellCommand.exec(
                new String[]{
                        CarShellCommand.COMMAND_INJECT_VHAL_EVENT,
                        String.valueOf(VEHICLE_SPEED_PROP_ID),
                        DEFAULT_VEHICLE_SPEED_STRING,
                        "-t",
                        DEFAULT_DELAY_TIME_STRING},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mVehicleHal).injectVhalEvent(eq(VEHICLE_SPEED_PROP_ID), eq(defaultAreaId),
                eq(DEFAULT_VEHICLE_SPEED_STRING), eq(Integer.parseInt(DEFAULT_DELAY_TIME_STRING)));
    }

    @Test
    public void injectVhalEvent_validArgs_withNegativeValue() {
        int resultCode = mCarShellCommand.exec(
                new String[]{
                        CarShellCommand.COMMAND_INJECT_VHAL_EVENT,
                        String.valueOf(HVAC_TEMPERATURE_PROP_ID),
                        String.valueOf(DEFAULT_GLOBAL_AREA_ID), "-10.5"},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mVehicleHal).injectVhalEvent(eq(HVAC_TEMPERATURE_PROP_ID),
                eq(DEFAULT_GLOBAL_AREA_ID), eq("-10.5"), eq(0));
    }

    @Test
    public void injectVhalEvent_invalidArgs_tooFew() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_INJECT_VHAL_EVENT,
                        String.valueOf(VEHICLE_SPEED_PROP_ID)},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).println("Incorrect number of arguments.");
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void injectVhalEvent_invalidArgs_tooMany() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_INJECT_VHAL_EVENT,
                        String.valueOf(VEHICLE_SPEED_PROP_ID),
                        DEFAULT_VEHICLE_SPEED_STRING, "-t",
                        String.valueOf(DEFAULT_DURATION_S), "1", "2"},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).println("Incorrect number of arguments.");
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void injectVhalEvent_invalidArgs_badPropertyId() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_INJECT_VHAL_EVENT, "not_a_number",
                        DEFAULT_VEHICLE_SPEED_STRING},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).printf(eq("Invalid arguments: %s\n"), anyString());
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void injectVhalEvent_invalidArgs_badAreaId() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_INJECT_VHAL_EVENT,
                        String.valueOf(VEHICLE_SPEED_PROP_ID),
                        "not_a_number", DEFAULT_VEHICLE_SPEED_STRING,
                        "-t", DEFAULT_DELAY_TIME_STRING},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).printf(eq("Invalid arguments: %s\n"), anyString());
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void injectVhalEvent_invalidArgs_missingAreaId() {
        int resultCode = mCarShellCommand.exec(
                new String[]{
                        CarShellCommand.COMMAND_INJECT_VHAL_EVENT,
                        String.valueOf(HVAC_TEMPERATURE_PROP_ID),
                        DEFAULT_VEHICLE_SPEED_STRING},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).println(contains("is not a global area type property"));
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void injectVhalEvent_invalidArgs_badFlag_5args() {
        int resultCode = mCarShellCommand.exec(
                new String[]{
                        CarShellCommand.COMMAND_INJECT_VHAL_EVENT,
                        String.valueOf(VEHICLE_SPEED_PROP_ID),
                        DEFAULT_VEHICLE_SPEED_STRING,
                        "-x",
                        DEFAULT_DELAY_TIME_STRING},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).println("Invalid flag: -x. Only '-t' is supported.");
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void injectVhalEvent_invalidArgs_badFlag_6args() {
        int resultCode = mCarShellCommand.exec(
                new String[]{
                        CarShellCommand.COMMAND_INJECT_VHAL_EVENT,
                        String.valueOf(HVAC_TEMPERATURE_PROP_ID),
                        String.valueOf(DEFAULT_GLOBAL_AREA_ID),
                        DEFAULT_VEHICLE_SPEED_STRING,
                        "-x",
                        DEFAULT_DELAY_TIME_STRING},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).println("Invalid flag: -x. Only '-t' is supported.");
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void injectVhalEvent_invalidArgs_badDelayTime() {
        int resultCode = mCarShellCommand.exec(
                new String[]{
                        CarShellCommand.COMMAND_INJECT_VHAL_EVENT,
                        String.valueOf(VEHICLE_SPEED_PROP_ID),
                        DEFAULT_VEHICLE_SPEED_STRING,
                        "-t",
                        "not_a_number"},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).println(contains(
                "Invalid arguments: Failed to decode delay time from: not_a_number"));
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void injectContinuousEvents_validArgs_allFlags() {
        int resultCode = mCarShellCommand.exec(
                new String[]{
                        CarShellCommand.COMMAND_INJECT_CONTINUOUS_EVENT,
                        String.valueOf(VEHICLE_SPEED_PROP_ID),
                        DEFAULT_VEHICLE_SPEED_STRING,
                        "-z", String.valueOf(DEFAULT_GLOBAL_AREA_ID),
                        "-s", String.valueOf(DEFAULT_SAMPLE_RATE_HZ),
                        "-d", String.valueOf(DEFAULT_DURATION_S)},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mVehicleHal).injectContinuousVhalEvent(eq(VEHICLE_SPEED_PROP_ID),
                eq(DEFAULT_GLOBAL_AREA_ID), eq(DEFAULT_VEHICLE_SPEED_STRING),
                eq(DEFAULT_SAMPLE_RATE_HZ), eq(DEFAULT_DURATION_S));
    }

    @Test
    public void injectContinuousEvents_validArgs_noFlags() {
        int defaultAreaId = Integer.parseInt(
                CarShellCommand.PARAM_VEHICLE_PROPERTY_GLOBAL_AREA_ID);
        float defaultSampleRate = Float.parseFloat(
                CarShellCommand.PARAM_INJECT_EVENT_DEFAULT_RATE_HZ);
        long defaultDurationTime = Long.parseLong(
                CarShellCommand.PARAM_INJECT_EVENT_DEFAULT_DURATION_S);

        int resultCode = mCarShellCommand.exec(
                new String[]{
                        CarShellCommand.COMMAND_INJECT_CONTINUOUS_EVENT,
                        String.valueOf(VEHICLE_SPEED_PROP_ID),
                        DEFAULT_VEHICLE_SPEED_STRING},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mVehicleHal).injectContinuousVhalEvent(eq(VEHICLE_SPEED_PROP_ID), eq(defaultAreaId),
                eq(DEFAULT_VEHICLE_SPEED_STRING), eq(defaultSampleRate), eq(defaultDurationTime));
    }

    @Test
    public void injectContinuousEvents_invalidArgs_tooFew() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_INJECT_CONTINUOUS_EVENT,
                        String.valueOf(VEHICLE_SPEED_PROP_ID)},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).println("Incorrect number of arguments.");
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void injectContinuousEvents_invalidArgs_badPropertyId() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_INJECT_CONTINUOUS_EVENT,
                        "not_a_number", DEFAULT_VEHICLE_SPEED_STRING,
                        "-z", String.valueOf(DEFAULT_GLOBAL_AREA_ID),
                        "-s", String.valueOf(DEFAULT_SAMPLE_RATE_HZ),
                        "-d", String.valueOf(DEFAULT_DURATION_S)},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).printf(eq("Invalid arguments: %s\n"),
                any());
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void injectContinuousEvents_invalidArgs_badAreaId() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_INJECT_CONTINUOUS_EVENT,
                        String.valueOf(VEHICLE_SPEED_PROP_ID), DEFAULT_VEHICLE_SPEED_STRING,
                        "-z", "not_a_number",
                        "-s", String.valueOf(DEFAULT_SAMPLE_RATE_HZ),
                        "-d", String.valueOf(DEFAULT_DURATION_S)},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).printf(eq("Invalid arguments: %s\n"),
                any());
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void injectContinuousEvents_invalidArgs_badSampleRate() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_INJECT_CONTINUOUS_EVENT,
                        String.valueOf(VEHICLE_SPEED_PROP_ID), DEFAULT_VEHICLE_SPEED_STRING,
                        "-s", "not_a_number"},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).printf(eq("Invalid arguments: %s\n"),
                any());
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void injectContinuousEvents_invalidArgs_nonPositiveSampleRate() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_INJECT_CONTINUOUS_EVENT,
                        String.valueOf(VEHICLE_SPEED_PROP_ID), DEFAULT_VEHICLE_SPEED_STRING,
                        "-s", "0"},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).printf(eq("SampleRate: %s is an invalid value. "
                + "SampleRate must be greater than 0.\n"), eq("0"));
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void injectContinuousEvents_invalidArgs_badDuration() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_INJECT_CONTINUOUS_EVENT,
                        String.valueOf(VEHICLE_SPEED_PROP_ID), DEFAULT_VEHICLE_SPEED_STRING,
                        "-d", "not_a_number"},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).printf(eq("Invalid arguments: %s\n"),
                any());
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void injectContinuousEvents_invalidArgs_danglingFlag() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_INJECT_CONTINUOUS_EVENT,
                        String.valueOf(VEHICLE_SPEED_PROP_ID), DEFAULT_VEHICLE_SPEED_STRING,
                        "-s"}, // Dangling flag
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).println("Missing value for flag: -s");
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void injectContinuousEvents_invalidArgs_invalidFlag() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_INJECT_CONTINUOUS_EVENT,
                        String.valueOf(VEHICLE_SPEED_PROP_ID), DEFAULT_VEHICLE_SPEED_STRING,
                        "-x", "123"}, // Invalid flag
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).printf(eq("%s is an invalid flag.\n"), eq("-x"));
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void injectContinuousEvents_invalidArgs_nonFlagArgument() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_INJECT_CONTINUOUS_EVENT,
                        String.valueOf(VEHICLE_SPEED_PROP_ID), DEFAULT_VEHICLE_SPEED_STRING,
                        "-z", "1",
                        "extra_arg"}, // Extra unpaired argument
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).printf(eq("%s is an invalid flag.\n"), eq("extra_arg"));
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void emulateDrivingState_noPermission_fails() {
        String testCmd = "emulate-driving-state";
        mCallingUid = 10000; // Not root, not shell

        assertThrows(SecurityException.class, () -> mCarShellCommand.exec(
                new String[]{testCmd, "drive"}, mIndentingPrintWriter));
    }

    @Test
    public void emulateDrivingState_withPermission_succeeds() {
        String testCmd = "emulate-driving-state";
        mCallingUid = Process.ROOT_UID;

        int resultCode = mCarShellCommand.exec(
                new String[]{testCmd, "park"}, mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mVehicleHal, atLeastOnce()).injectVhalEvent(
                anyInt(), anyInt(), anyString(), anyInt());
    }

    @Test
    public void injectVhalEvent_noPermission_fails() {
        String testCmd = "inject-vhal-event";
        mCallingUid = 10000; // Not root, not shell

        assertThrows(SecurityException.class, () -> mCarShellCommand.exec(
                new String[]{testCmd, "PERF_VEHICLE_SPEED", "0", "10"}, mIndentingPrintWriter));
    }

    @Test
    public void injectVhalEvent_withPermission_succeeds() {
        String testCmd = "inject-vhal-event";
        mCallingUid = Process.ROOT_UID;

        int resultCode = mCarShellCommand.exec(
                new String[]{testCmd, "PERF_VEHICLE_SPEED", "0", "10"}, mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mVehicleHal).injectVhalEvent(anyInt(), anyInt(), anyString(), anyInt());
    }

    @Test
    public void emulateDrivingState_onUserBuild_fails() {
        String testCmd = "emulate-driving-state";
        doReturn(true).when(BuildHelper::isUserBuild);
        mCallingUid = Process.ROOT_UID;

        SecurityException exception = assertThrows(SecurityException.class,
                () -> mCarShellCommand.exec(
                        new String[]{testCmd, "drive"}, mIndentingPrintWriter));
        assertThat(exception).hasMessageThat().contains("requires non-user build");
    }

    @Test
    public void injectVhalEvent_onUserBuild_fails() {
        String testCmd = "inject-vhal-event";
        doReturn(true).when(BuildHelper::isUserBuild);
        mCallingUid = Process.ROOT_UID;

        SecurityException exception = assertThrows(SecurityException.class,
                () -> mCarShellCommand.exec(
                        new String[]{testCmd, "PERF_VEHICLE_SPEED", "0", "10"},
                        mIndentingPrintWriter));
        assertThat(exception).hasMessageThat().contains("requires non-user build");
    }

    @Test
    public void setPropertyValue_validArgs() throws Exception {
        int resultCode = mCarShellCommand.exec(
                new String[]{
                        CarShellCommand.COMMAND_SET_PROPERTY_VALUE,
                        String.valueOf(HVAC_TEMPERATURE_PROP_ID),
                        String.valueOf(DEFAULT_GLOBAL_AREA_ID), DEFAULT_VEHICLE_SPEED_STRING},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mVehicleHal).setPropertyFromCommand(eq(HVAC_TEMPERATURE_PROP_ID),
                eq(DEFAULT_GLOBAL_AREA_ID),
                eq(DEFAULT_VEHICLE_SPEED_STRING),
                eq(mIndentingPrintWriter));
    }

    @Test
    public void setPropertyValue_invalidArgs_tooFew() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_SET_PROPERTY_VALUE,
                        String.valueOf(VEHICLE_SPEED_PROP_ID)},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).println("Invalid command syntax:");

        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void setPropertyValue_invalidArgs_tooMany() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_SET_PROPERTY_VALUE,
                        String.valueOf(VEHICLE_SPEED_PROP_ID),
                        String.valueOf(DEFAULT_GLOBAL_AREA_ID),
                        DEFAULT_VEHICLE_SPEED_STRING, "extra"},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).println("Invalid command syntax:");
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void setPropertyValue_inconsistentAreaId() {
        int areaId = 0;

        int resultCode = mCarShellCommand.exec(
                new String[]{
                        CarShellCommand.COMMAND_SET_PROPERTY_VALUE,
                        String.valueOf(HVAC_TEMPERATURE_PROP_ID),
                        String.valueOf(areaId), DEFAULT_VEHICLE_SPEED_STRING},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).println(contains(
                "Property area type is inconsistent with given area ID: "));
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void setPropertyValue_halException() throws Exception {
        doThrow(new IllegalArgumentException("Test exception")).when(mVehicleHal)
                .setPropertyFromCommand(anyInt(), anyInt(), anyString(), any());

        int resultCode = mCarShellCommand.exec(
                new String[]{
                        CarShellCommand.COMMAND_SET_PROPERTY_VALUE,
                        String.valueOf(HVAC_TEMPERATURE_PROP_ID),
                        String.valueOf(DEFAULT_GLOBAL_AREA_ID), DEFAULT_VEHICLE_SPEED_STRING},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).println(contains("Cannot set a property: "));
    }

    @Test
    public void setPropertyValue_invalidArgs_badPropertyId() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_SET_PROPERTY_VALUE,
                        "not_a_number",
                        String.valueOf(DEFAULT_GLOBAL_AREA_ID), DEFAULT_VEHICLE_SPEED_STRING},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).println(contains("Invalid arguments: "));
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void setPropertyValue_invalidArgs_badAreaId() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_SET_PROPERTY_VALUE,
                        String.valueOf(VEHICLE_SPEED_PROP_ID),
                        "not_a_number", DEFAULT_VEHICLE_SPEED_STRING},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).println(contains("Invalid arguments: "));
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void getPropertyValue_validArgs_noArgs() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_GET_PROPERTY_VALUE},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mVehicleHal).dumpPropertyValueByCommand(eq(mIndentingPrintWriter),
                eq(DEFAULT_ALL_PROPERTIES_OR_AREAS),
                eq(DEFAULT_ALL_PROPERTIES_OR_AREAS));
    }

    @Test
    public void getPropertyValue_validArgs_propertyOnly() {
        int resultCode = mCarShellCommand.exec(
                new String[]{
                        CarShellCommand.COMMAND_GET_PROPERTY_VALUE,
                        String.valueOf(VEHICLE_SPEED_PROP_ID)
                },
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mVehicleHal).dumpPropertyValueByCommand(eq(mIndentingPrintWriter),
                eq(VEHICLE_SPEED_PROP_ID),
                eq(DEFAULT_ALL_PROPERTIES_OR_AREAS));
    }

    @Test
    public void getPropertyValue_validArgs_propertyAndArea() {
        int resultCode = mCarShellCommand.exec(
                new String[]{
                        CarShellCommand.COMMAND_GET_PROPERTY_VALUE,
                        String.valueOf(HVAC_TEMPERATURE_PROP_ID),
                        String.valueOf(DEFAULT_GLOBAL_AREA_ID)},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mVehicleHal).dumpPropertyValueByCommand(eq(mIndentingPrintWriter),
                eq(HVAC_TEMPERATURE_PROP_ID),
                eq(DEFAULT_GLOBAL_AREA_ID));
    }

    @Test
    public void getPropertyValue_invalidArgs_tooMany() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_GET_PROPERTY_VALUE,
                        String.valueOf(VEHICLE_SPEED_PROP_ID),
                        String.valueOf(DEFAULT_GLOBAL_AREA_ID), "extra"},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).println("Incorrect number of arguments.");
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void getPropertyValue_invalidArgs_badPropertyId() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_GET_PROPERTY_VALUE, "not_a_number"},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        ArgumentCaptor<String> captor =
                ArgumentCaptor.forClass(String.class);
        verify(mIndentingPrintWriter).printf(eq("Invalid arguments: %s\n"),
                captor.capture());
        assertThat(captor.getValue()).contains("not_a_number");
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void getPropertyValue_invalidArgs_badAreaId() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_GET_PROPERTY_VALUE,
                             String.valueOf(VEHICLE_SPEED_PROP_ID),
                             "not_a_number"},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        ArgumentCaptor<String> captor =
                ArgumentCaptor.forClass(String.class);
        verify(mIndentingPrintWriter).printf(eq("Invalid arguments: %s\n"),
                captor.capture());
        assertThat(captor.getValue()).contains("not_a_number");
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void getCarPropertyConfig_validArgs_noArgs() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_GET_CARPROPERTYCONFIG},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mVehicleHal).dumpPropertyConfigs(eq(mIndentingPrintWriter),
                eq(DEFAULT_ALL_PROPERTIES_OR_AREAS));
    }

    @Test
    public void getCarPropertyConfig_validArgs_withPropertyId() {
        int resultCode = mCarShellCommand.exec(
                new String[]{
                        CarShellCommand.COMMAND_GET_CARPROPERTYCONFIG,
                        String.valueOf(VEHICLE_SPEED_PROP_ID)
                },
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mVehicleHal).dumpPropertyConfigs(eq(mIndentingPrintWriter),
                eq(VEHICLE_SPEED_PROP_ID));
    }

    @Test
    public void getCarPropertyConfig_invalidArgs_tooMany() {
        int resultCode = mCarShellCommand.exec(
                new String[]{
                        CarShellCommand.COMMAND_GET_CARPROPERTYCONFIG,
                        String.valueOf(VEHICLE_SPEED_PROP_ID),
                        "extra"
                },
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).println("Incorrect number of arguments.");
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void getCarPropertyConfig_invalidArgs_badPropertyId() {
        int resultCode = mCarShellCommand.exec(
                new String[]{CarShellCommand.COMMAND_GET_CARPROPERTYCONFIG, "not_a_number"},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).printf(eq("Invalid property ID: \"%s\"\n"),
                eq("not_a_number"));
        verifyNoInteractions(mVehicleHal);
    }
    @Test
    public void emulateDrivingState_tooFewArgs() {
        int resultCode = mCarShellCommand.exec(
                new String[]{"emulate-driving-state"},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).println("Invalid usage, must pass driving state");
        verify(mIndentingPrintWriter).println(
                "Usage: emulate-driving-state <drive|park|reverse|neutral>");
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void emulateDrivingState_tooManyArgs() {
        int resultCode = mCarShellCommand.exec(
                new String[]{"emulate-driving-state", "drive", "extra"},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).println("Invalid usage, must pass driving state");
        verify(mIndentingPrintWriter).println(
                "Usage: emulate-driving-state <drive|park|reverse|neutral>");
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void emulateDrivingState_invalidMode() {
        int resultCode = mCarShellCommand.exec(
                new String[]{"emulate-driving-state", "invalid_mode"},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_ERROR);
        verify(mIndentingPrintWriter).printf(
                eq("invalid driving mode %s; must be %s, %s, %s or %s\n"),
                eq("invalid_mode"), eq("drive"), eq("park"), eq("reverse"), eq("neutral"));
        verifyNoInteractions(mVehicleHal);
    }

    @Test
    public void emulateDrivingState_drive() {
        int resultCode = mCarShellCommand.exec(
                new String[]{"emulate-driving-state", "drive"},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mVehicleHal).injectVhalEvent(eq(VehiclePropertyIds.PERF_VEHICLE_SPEED),
                eq(0), eq("80"), eq(2000));
        verify(mVehicleHal).injectVhalEvent(eq(VehiclePropertyIds.GEAR_SELECTION),
                eq(0), eq(Integer.toString(VehicleGear.GEAR_8)), eq(0));
        verify(mVehicleHal).injectVhalEvent(eq(VehiclePropertyIds.PARKING_BRAKE_ON),
                eq(0), eq("false"), eq(0));
    }

    @Test
    public void emulateDrivingState_park() {
        int resultCode = mCarShellCommand.exec(
                new String[]{"emulate-driving-state", "park"},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mVehicleHal).injectVhalEvent(eq(VehiclePropertyIds.PERF_VEHICLE_SPEED),
                eq(0), eq("0"), eq(0));
        verify(mVehicleHal).injectVhalEvent(eq(VehiclePropertyIds.GEAR_SELECTION),
                eq(0), eq(Integer.toString(VehicleGear.GEAR_PARK)), eq(0));
    }

    @Test
    public void emulateDrivingState_reverse() {
        int resultCode = mCarShellCommand.exec(
                new String[]{"emulate-driving-state", "reverse"},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mVehicleHal).injectVhalEvent(eq(VehiclePropertyIds.PERF_VEHICLE_SPEED),
                eq(0), eq("5"), eq(2000));
        verify(mVehicleHal).injectVhalEvent(eq(VehiclePropertyIds.GEAR_SELECTION),
                eq(0), eq(Integer.toString(VehicleGear.GEAR_REVERSE)), eq(0));
        verify(mVehicleHal).injectVhalEvent(eq(VehiclePropertyIds.PARKING_BRAKE_ON),
                eq(0), eq("false"), eq(0));
    }

    @Test
    public void emulateDrivingState_neutral() {
        int resultCode = mCarShellCommand.exec(
                new String[]{"emulate-driving-state", "neutral"},
                mIndentingPrintWriter);

        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mVehicleHal).injectVhalEvent(eq(VehiclePropertyIds.PERF_VEHICLE_SPEED),
                eq(0), eq("0"), eq(0));
        verify(mVehicleHal).injectVhalEvent(eq(VehiclePropertyIds.GEAR_SELECTION),
                eq(0), eq(Integer.toString(VehicleGear.GEAR_NEUTRAL)), eq(0));
        verify(mVehicleHal).injectVhalEvent(eq(VehiclePropertyIds.PARKING_BRAKE_ON),
                eq(0), eq("true"), eq(0));
    }

    @Test
    public void testEchoReverseBytes_invalidPropertyId_skipped() {
        int invalidPropId = 12345;
        int requestSize = 10;

        HalPropValueBuilder mockBuilder = mock(HalPropValueBuilder.class);
        when(mVehicleHal.getHalPropValueBuilder()).thenReturn(mockBuilder);
        when(mockBuilder.build(eq(invalidPropId), anyInt(), any(byte[].class)))
                .thenThrow(new IllegalArgumentException("Not supported"));

        // Execute the command with an invalid property ID
        int resultCode = mCarShellCommand.exec(
                new String[]{"test-echo-reverse-bytes", String.valueOf(invalidPropId),
                        String.valueOf(requestSize)},
                mIndentingPrintWriter);

        // Verify that the command completes successfully but skips the operation
        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mIndentingPrintWriter).println(
                startsWith("Test Skipped: The property: "
                        + invalidPropId + " is not supported"));
    }

    @Test
    public void getVhalBackend_onUserBuild_withoutPermission_fails() {
        String testCmd = "get-vhal-backend";
        doReturn(true).when(BuildHelper::isUserBuild);
        mCallingUid = Process.ROOT_UID;
        when(mContext.checkCallingOrSelfPermission(android.car.Car.PERMISSION_CAR_INFO))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        SecurityException exception = assertThrows(SecurityException.class,
                () -> mCarShellCommand.exec(
                        new String[]{testCmd}, mIndentingPrintWriter));

        // Verifies that the command is recognized but rejected due to missing permission
        assertThat(exception).hasMessageThat().contains("requires permission:"
                + android.car.Car.PERMISSION_CAR_INFO);
    }

    @Test
    public void getVhalBackend_onUserBuild_withPermission_succeeds() {
        String testCmd = "get-vhal-backend";
        doReturn(true).when(BuildHelper::isUserBuild);
        mCallingUid = Process.ROOT_UID;
        when(mContext.checkCallingOrSelfPermission(android.car.Car.PERMISSION_CAR_INFO))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        when(mVehicleHal.isAidlVhal()).thenReturn(true);

        int resultCode = mCarShellCommand.exec(new String[]{testCmd}, mIndentingPrintWriter);

        // Verifies that the command executes successfully when the permission is granted
        assertThat(resultCode).isEqualTo(RESULT_OK);
        verify(mIndentingPrintWriter).println("Vehicle HAL backend: AIDL");
    }

    @Test
    public void testHelp_containsFixedActivityModeCommands() {
        mCarShellCommand.exec(new String[]{"-h"}, mIndentingPrintWriter);

        verify(mIndentingPrintWriter).printf(
                org.mockito.ArgumentMatchers.eq("\t%s displayId packageName activityName\n"),
                org.mockito.ArgumentMatchers.eq("start-fixed-activity-mode"));
        verify(mIndentingPrintWriter).printf(
                org.mockito.ArgumentMatchers.eq("\t%s displayId\n"),
                org.mockito.ArgumentMatchers.eq("stop-fixed-activity-mode"));
    }
}
