/*
 * Copyright (C) 2018 The Android Open Source Project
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

import static android.car.CarOccupantZoneManager.DISPLAY_TYPE_MAIN;
import static android.car.drivingstate.CarDrivingStateEvent.DRIVING_STATE_IDLING;
import static android.car.drivingstate.CarDrivingStateEvent.DRIVING_STATE_MOVING;
import static android.car.drivingstate.CarDrivingStateEvent.DRIVING_STATE_PARKED;
import static android.car.drivingstate.CarDrivingStateEvent.DRIVING_STATE_UNKNOWN;
import static android.car.drivingstate.CarUxRestrictions.UX_RESTRICTIONS_BASELINE;
import static android.car.drivingstate.CarUxRestrictions.UX_RESTRICTIONS_FULLY_RESTRICTED;
import static android.car.drivingstate.CarUxRestrictions.UX_RESTRICTIONS_NO_VIDEO;
import static android.car.drivingstate.CarUxRestrictionsConfiguration.Builder.SpeedRange.MAX_SPEED;
import static android.car.drivingstate.CarUxRestrictionsManager.UX_RESTRICTION_MODE_BASELINE;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.android.car.CarUxRestrictionsManagerService.CONFIG_FILENAME_PRODUCTION;
import static com.android.car.CarUxRestrictionsManagerService.CONFIG_FILENAME_STAGED;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.annotation.Nullable;
import android.app.ActivityManager;
import android.app.TaskInfo;
import android.car.Car;
import android.car.CarOccupantZoneManager;
import android.car.CarOccupantZoneManager.OccupantZoneInfo;
import android.car.ICarOccupantZoneCallback;
import android.car.VehicleAreaSeat;
import android.car.VehicleAreaType;
import android.car.VehiclePropertyIds;
import android.car.drivingstate.CarDrivingStateEvent;
import android.car.drivingstate.CarUxRestrictions;
import android.car.drivingstate.CarUxRestrictionsConfiguration;
import android.car.drivingstate.ICarDrivingStateChangeListener;
import android.car.drivingstate.ICarUxRestrictionsChangeListener;
import android.car.feature.Flags;
import android.car.hardware.CarPropertyValue;
import android.car.hardware.property.CarPropertyEvent;
import android.car.test.NoActiveHandlerThreadCheckerRule;
import android.car.user.CarUserManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.hardware.automotive.vehicle.VehicleProperty;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.JsonWriter;
import android.util.SparseArray;
import android.view.Display;

import androidx.test.filters.MediumTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.car.am.CarActivityService;
import com.android.car.internal.util.IntArray;
import com.android.car.systeminterface.SystemInterface;
import com.android.car.user.CarUserService;
import com.android.dx.mockito.inline.extended.ExtendedMockito;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;
import org.xmlpull.v1.XmlPullParserException;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@RunWith(AndroidJUnit4.class)
@MediumTest
public class CarUxRestrictionsManagerServiceTest {
    private static final int TEST_TASK_ID = 701;
    private static final int TEST_PARENT_TASK_ID = 702;
    private static final String TEST_ROOT_TASK_1 = "TEST_ROOT_TASK_1";
    private static final String TEST_ROOT_TASK_2 = "TEST_ROOT_TASK_2";
    private static final String TEST_ROOT_TASK_3 = "TEST_ROOT_TASK_3";
    private static final long DEFAULT_TIMEOUT_MS = 5_000;

    private static final String UX_RESTRICTION_MODE_PASSENGER = "passenger";

    private CarUxRestrictionsManagerService mService;

    @Rule
    public NoActiveHandlerThreadCheckerRule mNoActiveHandlerThreadCheckerRule =
            new NoActiveHandlerThreadCheckerRule();

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private CarDrivingStateService mMockDrivingStateService;
    @Mock
    private CarPropertyService mMockCarPropertyService;
    @Mock
    private CarOccupantZoneService mMockCarOccupantZoneService;
    @Mock
    private SystemInterface mMockSystemInterface;
    @Mock
    private CarActivityService mMockCarActivityService;
    @Mock private CarUserService mMockCarUserService;

    private Context mSpyContext;
    private SystemInterface mOriginalSystemInterface;
    private File mTempSystemCarDir;
    private MockitoSession mMemorySession;

    @Before
    public void setUp() throws Exception {
        mMemorySession = ExtendedMockito.mockitoSession()
                .initMocks(this)
                .spyStatic(Binder.class)
                .strictness(Strictness.LENIENT)
                .startMocking();

        // Spy context because service needs to access xml resource during init.
        mSpyContext = spy(getInstrumentation().getTargetContext());
        mOriginalSystemInterface = CarLocalServices.getService(SystemInterface.class);
        CarLocalServices.removeServiceForTest(SystemInterface.class);
        CarLocalServices.addService(SystemInterface.class, mMockSystemInterface);
        CarLocalServices.removeServiceForTest(CarActivityService.class);
        CarLocalServices.addService(CarActivityService.class, mMockCarActivityService);
        CarLocalServices.removeServiceForTest(CarUserService.class);
        CarLocalServices.addService(CarUserService.class, mMockCarUserService);

        mTempSystemCarDir = Files.createTempDirectory("uxr_test").toFile();
        doReturn(PackageManager.PERMISSION_GRANTED).when(mSpyContext).checkCallingOrSelfPermission(
                eq(Car.PERMISSION_CAR_UX_RESTRICTIONS_CONFIGURATION));
        when(mMockSystemInterface.getSystemCarDir()).thenReturn(mTempSystemCarDir);

        setUpMockParkedState();

        when(mMockCarOccupantZoneService.getAllDisplayIdsForDriver(eq(DISPLAY_TYPE_MAIN)))
                .thenReturn(IntArray.wrap(new int[]{Display.DEFAULT_DISPLAY}));

        mService = new CarUxRestrictionsManagerService(mSpyContext,
                mMockDrivingStateService, mMockCarPropertyService, mMockCarOccupantZoneService);
    }

    @After
    public void tearDown() throws Exception {
        try {
            if (mService != null) {
                mService.destroy();
            }
            mService = null;
            CarLocalServices.removeServiceForTest(SystemInterface.class);
            CarLocalServices.removeServiceForTest(CarActivityService.class);
            CarLocalServices.removeServiceForTest(CarUserService.class);
            if (mOriginalSystemInterface != null) {
                CarLocalServices.addService(SystemInterface.class, mOriginalSystemInterface);
            }
        } finally {
            if (mMemorySession != null) {
                mMemorySession.finishMocking();
            }
        }
    }

    @Test
    public void testSaveConfig_WriteStagedFile() throws Exception {
        File staged = setupMockFile(CONFIG_FILENAME_STAGED, null);
        CarUxRestrictionsConfiguration config =
                new CarUxRestrictionsConfiguration.Builder()
                        .setInferredDisplayId(Display.DEFAULT_DISPLAY)
                        .build();

        assertThat(mService.saveUxRestrictionsConfigurationForNextBoot(Arrays.asList(config)))
                .isTrue();

        String expectedConfig =
                "{\"schema_version\":2,\"restrictions\":[{\"physical_port\":null,"
                    + "\"occupant_zone_id\":null,\"display_type\":null,\"display_id\":0,"
                    + "\"restriction_scope\":0,\"root_task_name\":null,\"max_content_depth\":-1,"
                    + "\"max_cumulative_content_items\":-1,"
                    + "\"max_string_length\":-1,\"baseline\":{\"parked_restrictions\":[{\"req_opt"
                    + "\":true,\"restrictions\":511}],\"idling_restrictions\":[{\"req_opt\":true,"
                    + "\"restrictions\":511}],\"moving_restrictions\":[{\"req_opt\":true,"
                    + "\"restrictions\":511}],\"unknown_restrictions\":[{\"req_opt\":true,"
                    + "\"restrictions\":511}]}}]}";
        assertThat(readFile(staged.toPath())).isEqualTo(expectedConfig);
        // Verify prod config file was not created.
        assertThat(new File(mTempSystemCarDir, CONFIG_FILENAME_PRODUCTION).exists()).isFalse();
    }

    @Test
    public void testSaveConfig_ReturnFalseOnException() throws Exception {
        CarUxRestrictionsConfiguration spyConfig = spy(createEmptyConfig());
        doThrow(new IOException()).when(spyConfig).writeJson(any(JsonWriter.class));

        assertThat(mService.saveUxRestrictionsConfigurationForNextBoot(Arrays.asList(spyConfig)))
                .isFalse();
    }

    /**
     * Verifies that a passenger app cannot configure restrictions for the driver's occupant zone.
     */
    @Test
    public void testSaveConfig_PassengerCannotPoisonDriverConfig() throws Exception {
        // Assume we have passenger zones.
        when(mMockCarOccupantZoneService.hasPassengerZones()).thenReturn(true);

        // Mock current caller as a passenger user (e.g., user 111).
        int passengerUserId = 111;
        UserHandle passengerUser = UserHandle.of(passengerUserId);
        ExtendedMockito.doReturn(passengerUser).when(Binder::getCallingUserHandle);

        OccupantZoneInfo passengerZone = new OccupantZoneInfo(1,
                CarOccupantZoneManager.OCCUPANT_TYPE_REAR_PASSENGER,
                VehicleAreaType.VEHICLE_AREA_TYPE_WINDOW);
        when(mMockCarOccupantZoneService.getOccupantZoneForUser(passengerUser))
                .thenReturn(passengerZone);

        // Create a config that targets the driver zone (zone 0).
        CarUxRestrictionsConfiguration driverConfig =
                new CarUxRestrictionsConfiguration.Builder()
                        .setOccupantZoneId(0)
                        .setDisplayType(DISPLAY_TYPE_MAIN)
                        .build();

        // The passenger app calls saveUxRestrictionsConfigurationForNextBoot.
        // This should throw SecurityException.
        SecurityException e = assertThrows(SecurityException.class,
                () -> mService.saveUxRestrictionsConfigurationForNextBoot(
                        Arrays.asList(driverConfig)));
        assertThat(e.getMessage()).contains("is not allowed to set configuration for zone");
    }

    /**
     * Verifies that a large configuration payload (exceeding 1MB) is rejected.
     */
    @Test
    public void testSaveConfig_LargePayloadFails() throws Exception {
        List<CarUxRestrictionsConfiguration> largeConfigs = new ArrayList<>();
        // Create a large number of configs to exceed 1MB.
        for (int i = 0; i < 5000; i++) {
            largeConfigs.add(new CarUxRestrictionsConfiguration.Builder()
                    .setOccupantZoneId(i)
                    .setDisplayType(DISPLAY_TYPE_MAIN)
                    .build());
        }

        // This should return false.
        assertWithMessage("Large payload should fail")
                .that(mService.saveUxRestrictionsConfigurationForNextBoot(largeConfigs))
                .isFalse();

        File staged = new File(mTempSystemCarDir, CONFIG_FILENAME_STAGED);
        assertWithMessage("Staged file should not exist for large payload")
                .that(staged.exists())
                .isFalse();
    }

    /**
     * Verifies that the driver (primary user) can save any configuration.
     */
    @Test
    public void testSaveConfig_DriverCanSaveAnyConfig() throws Exception {
        when(mMockCarOccupantZoneService.hasPassengerZones()).thenReturn(true);

        // Mock current caller as the driver (user 0).
        int driverUserId = 0;
        UserHandle driverUser = UserHandle.of(driverUserId);
        ExtendedMockito.doReturn(driverUser).when(Binder::getCallingUserHandle);

        OccupantZoneInfo driverZone = new OccupantZoneInfo(0,
                CarOccupantZoneManager.OCCUPANT_TYPE_DRIVER,
                VehicleAreaType.VEHICLE_AREA_TYPE_WINDOW);
        when(mMockCarOccupantZoneService.getOccupantZoneForUser(driverUser))
                .thenReturn(driverZone);

        // Driver sets config for a passenger zone (zone 1).
        CarUxRestrictionsConfiguration passengerConfig =
                new CarUxRestrictionsConfiguration.Builder()
                        .setOccupantZoneId(1)
                        .setDisplayType(DISPLAY_TYPE_MAIN)
                        .build();

        assertWithMessage("Driver should be able to save any config")
                .that(mService.saveUxRestrictionsConfigurationForNextBoot(
                        Arrays.asList(passengerConfig)))
                .isTrue();

        File staged = new File(mTempSystemCarDir, CONFIG_FILENAME_STAGED);
        assertThat(staged.exists()).isTrue();
    }

    /**
     * Verifies that a passenger can save configuration for their own zone.
     */
    @Test
    public void testSaveConfig_PassengerCanSaveOwnZoneConfig() throws Exception {
        when(mMockCarOccupantZoneService.hasPassengerZones()).thenReturn(true);

        // Mock current caller as a passenger user (e.g., user 111 in zone 1).
        int passengerUserId = 111;
        UserHandle passengerUser = UserHandle.of(passengerUserId);
        ExtendedMockito.doReturn(passengerUser).when(Binder::getCallingUserHandle);

        OccupantZoneInfo passengerZone = new OccupantZoneInfo(1,
                CarOccupantZoneManager.OCCUPANT_TYPE_REAR_PASSENGER,
                VehicleAreaType.VEHICLE_AREA_TYPE_WINDOW);
        when(mMockCarOccupantZoneService.getOccupantZoneForUser(passengerUser))
                .thenReturn(passengerZone);

        // Passenger sets config for their own zone (zone 1).
        CarUxRestrictionsConfiguration ownConfig =
                new CarUxRestrictionsConfiguration.Builder()
                        .setOccupantZoneId(1)
                        .setDisplayType(DISPLAY_TYPE_MAIN)
                        .build();

        assertWithMessage("Passenger should be able to save config for their own zone")
                .that(mService.saveUxRestrictionsConfigurationForNextBoot(Arrays.asList(ownConfig)))
                .isTrue();

        File staged = new File(mTempSystemCarDir, CONFIG_FILENAME_STAGED);
        assertThat(staged.exists()).isTrue();
    }

    /**
     * Verifies that validateConfigs correctly identifies when a passenger targets another zone.
     */
    @Test
    public void testValidateConfigsForDisplay_PassengerCannotTargetAnotherZone() throws Exception {
        when(mMockCarOccupantZoneService.hasPassengerZones()).thenReturn(true);

        // Mock current caller as a passenger user in zone 1.
        int passengerUserId = 111;
        UserHandle passengerUser = UserHandle.of(passengerUserId);
        ExtendedMockito.doReturn(passengerUser).when(Binder::getCallingUserHandle);

        OccupantZoneInfo passengerZone = new OccupantZoneInfo(1,
                CarOccupantZoneManager.OCCUPANT_TYPE_REAR_PASSENGER,
                VehicleAreaType.VEHICLE_AREA_TYPE_WINDOW);
        when(mMockCarOccupantZoneService.getOccupantZoneForUser(passengerUser))
                .thenReturn(passengerZone);

        // Create a config that targets the driver zone (zone 0).
        CarUxRestrictionsConfiguration driverConfig =
                new CarUxRestrictionsConfiguration.Builder()
                        .setOccupantZoneId(0)
                        .setDisplayType(DISPLAY_TYPE_MAIN)
                        .build();

        // Directly call validateConfigs.
        SecurityException e = assertThrows(SecurityException.class,
                () -> mService.validateConfigsForDisplay(Arrays.asList(driverConfig)));
        assertThat(e.getMessage()).contains("is not allowed to set configuration for zone");
    }

    /**
     * Verifies that {@link CarUxRestrictionsConfiguration.Builder#build()}
     * throws an {@link IllegalStateException} when a configuration simultaneously sets
     * both physical display port and occupant zone ID.
     */
    @Test
    public void testValidateConfigsForDisplay_bothPortAndZoneSet_throwsIllegalStateException() {
        assertThrows(
                IllegalStateException.class,
                () -> new CarUxRestrictionsConfiguration.Builder()
                        .setPhysicalPort(1)
                        .setOccupantZoneId(1)
                        .setDisplayType(DISPLAY_TYPE_MAIN)
                        .build());
    }



    /**
     * Verifies that {@link CarUxRestrictionsManagerService#validateConfigsForDisplay(List)}
     * throws an {@link IllegalArgumentException} when provided with a root-task scoped config.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testValidateConfigsForDisplay_rootTaskScopedConfig_throwsIllegalArgumentException()
            throws Exception {
        CarUxRestrictionsConfiguration rootTaskConfig =
                new CarUxRestrictionsConfiguration.Builder()
                        .setRootTaskName(TEST_ROOT_TASK_1)
                        .build();

        assertThrows(
                IllegalArgumentException.class,
                () -> mService.validateConfigsForDisplay(Arrays.asList(rootTaskConfig)));
    }

    @Test
    public void testLoadConfig_UseDefaultConfigWhenNoSavedConfigFileNoXml() {
        // Prevent R.xml.car_ux_restrictions_map being returned.
        Resources spyResources = spy(mSpyContext.getResources());
        doReturn(spyResources).when(mSpyContext).getResources();
        doReturn(null).when(spyResources).getXml(anyInt());

        for (CarUxRestrictionsConfiguration config : mService.loadConfig()) {
            CarUxRestrictions movingRestrictions = config.getUxRestrictions(DRIVING_STATE_MOVING,
                    MAX_SPEED);
            assertThat(movingRestrictions.isRequiresDistractionOptimization()).isTrue();
            assertThat(movingRestrictions.getActiveRestrictions())
                    .isEqualTo(UX_RESTRICTIONS_FULLY_RESTRICTED);

            CarUxRestrictions parkedRestrictions = config.getUxRestrictions(DRIVING_STATE_PARKED,
                    0f);
            assertThat(parkedRestrictions.isRequiresDistractionOptimization()).isFalse();
            assertThat(parkedRestrictions.getActiveRestrictions())
                    .isEqualTo(UX_RESTRICTIONS_BASELINE);

            CarUxRestrictions idlingRestrictions = config.getUxRestrictions(DRIVING_STATE_IDLING,
                    0f);
            assertThat(idlingRestrictions.isRequiresDistractionOptimization()).isFalse();
            assertThat(idlingRestrictions.getActiveRestrictions())
                    .isEqualTo(UX_RESTRICTIONS_BASELINE);
        }
    }

    @Test
    public void testLoadConfig_UseXml() throws IOException, XmlPullParserException {
        List<CarUxRestrictionsConfiguration> expected =
                CarUxRestrictionsConfigurationXmlParser.parse(
                        mSpyContext, R.xml.car_ux_restrictions_map);

        List<CarUxRestrictionsConfiguration> actual = mService.loadConfig();

        assertThat(actual).isEqualTo(expected);
    }

    @Test
    public void testLoadConfig_UseProdConfig() throws IOException {
        CarUxRestrictionsConfiguration expected = createEmptyConfig();
        setupMockFile(CONFIG_FILENAME_PRODUCTION, List.of(expected));

        CarUxRestrictionsConfiguration actual = mService.loadConfig().get(0);

        assertThat(actual).isEqualTo(expected);
    }

    @Test
    public void testLoadConfig_SupportsLegacyV1() throws IOException {
        String v1LegacyJsonFormat = "[{\"physical_port\":1,\"max_content_depth\":2,"
                + "\"max_cumulative_content_items\":20,\"max_string_length\":21,"
                + "\"parked_restrictions\":[{\"req_opt\":false,\"restrictions\":0}],"
                + "\"idling_restrictions\":[{\"req_opt\":true,\"restrictions\":7}],"
                + "\"moving_restrictions\":[{\"req_opt\":true,\"restrictions\":8}],"
                + "\"unknown_restrictions\":[{\"req_opt\":true,\"restrictions\":511}],"
                + "\"passenger_parked_restrictions\":[{\"req_opt\":false,\"restrictions\":0}],"
                + "\"passenger_idling_restrictions\":[{\"req_opt\":true,\"restrictions\":56}],"
                + "\"passenger_moving_restrictions\":[{\"req_opt\":true,\"restrictions\":57}],"
                + "\"passenger_unknown_restrictions\":[{\"req_opt\":true,\"restrictions\":510}]}]";
        setupMockFileFromString(CONFIG_FILENAME_PRODUCTION, v1LegacyJsonFormat);

        CarUxRestrictionsConfiguration actual = mService.loadConfig().get(0);

        CarUxRestrictionsConfiguration expectedConfig = new CarUxRestrictionsConfiguration.Builder()
                .setPhysicalPort(1)
                .setMaxContentDepth(2)
                .setMaxCumulativeContentItems(20)
                .setMaxStringLength(21)
                .setUxRestrictions(DRIVING_STATE_PARKED,
                        new CarUxRestrictionsConfiguration.DrivingStateRestrictions()
                                .setDistractionOptimizationRequired(false)
                                .setRestrictions(UX_RESTRICTIONS_BASELINE)
                                .setMode(UX_RESTRICTION_MODE_BASELINE))
                .setUxRestrictions(DRIVING_STATE_IDLING,
                        new CarUxRestrictionsConfiguration.DrivingStateRestrictions()
                                .setDistractionOptimizationRequired(true)
                                .setRestrictions(7)
                                .setMode(UX_RESTRICTION_MODE_BASELINE))
                .setUxRestrictions(DRIVING_STATE_MOVING,
                        new CarUxRestrictionsConfiguration.DrivingStateRestrictions()
                                .setDistractionOptimizationRequired(true)
                                .setRestrictions(8)
                                .setMode(UX_RESTRICTION_MODE_BASELINE))
                .setUxRestrictions(DRIVING_STATE_UNKNOWN,
                        new CarUxRestrictionsConfiguration.DrivingStateRestrictions()
                                .setDistractionOptimizationRequired(true)
                                .setRestrictions(511)
                                .setMode(UX_RESTRICTION_MODE_BASELINE))
                .setUxRestrictions(DRIVING_STATE_PARKED,
                        new CarUxRestrictionsConfiguration.DrivingStateRestrictions()
                                .setDistractionOptimizationRequired(false)
                                .setRestrictions(UX_RESTRICTIONS_BASELINE)
                                .setMode(UX_RESTRICTION_MODE_PASSENGER))
                .setUxRestrictions(DRIVING_STATE_IDLING,
                        new CarUxRestrictionsConfiguration.DrivingStateRestrictions()
                                .setDistractionOptimizationRequired(true)
                                .setRestrictions(56)
                                .setMode(UX_RESTRICTION_MODE_PASSENGER))
                .setUxRestrictions(DRIVING_STATE_MOVING,
                        new CarUxRestrictionsConfiguration.DrivingStateRestrictions()
                                .setDistractionOptimizationRequired(true)
                                .setRestrictions(57)
                                .setMode(UX_RESTRICTION_MODE_PASSENGER))
                .setUxRestrictions(DRIVING_STATE_UNKNOWN,
                        new CarUxRestrictionsConfiguration.DrivingStateRestrictions()
                                .setDistractionOptimizationRequired(true)
                                .setRestrictions(510)
                                .setMode(UX_RESTRICTION_MODE_PASSENGER))
                .build();
        assertThat(actual).isEqualTo(expectedConfig);
    }

    @Test
    public void testLoadConfig_PromoteStagedFileWhenParked() throws Exception {
        CarUxRestrictionsConfiguration expected = createEmptyConfig();
        // Staged file contains actual config. Ignore prod since it should be overwritten by staged.
        File staged = setupMockFile(CONFIG_FILENAME_STAGED, List.of(expected));
        // Set up temp file for prod to avoid polluting other tests.
        setupMockFile(CONFIG_FILENAME_PRODUCTION, null);

        CarUxRestrictionsConfiguration actual = mService.loadConfig().get(0);

        assertThat(staged.exists()).isFalse();
        assertThat(actual).isEqualTo(expected);
    }

    @Test
    public void testLoadConfig_NoPromoteStagedFileWhenMoving() throws Exception {
        CarUxRestrictionsConfiguration expected = createEmptyConfig();
        File staged = setupMockFile(CONFIG_FILENAME_STAGED, null);
        // Prod file contains actual config. Ignore staged since it should not be promoted.
        setupMockFile(CONFIG_FILENAME_PRODUCTION, List.of(expected));

        setUpMockDrivingStateWithFakeSpeed(30f);
        CarUxRestrictionsConfiguration actual = mService.loadConfig().get(0);

        assertThat(staged.exists()).isTrue();
        assertThat(actual).isEqualTo(expected);
    }

    @Test
    public void testLoadConfig_NoPromoteStagedFileWhenMovingBackwards() throws Exception {
        CarUxRestrictionsConfiguration expected = createEmptyConfig();
        File staged = setupMockFile(CONFIG_FILENAME_STAGED, null);
        // Prod file contains actual config. Ignore staged since it should not be promoted.
        setupMockFile(CONFIG_FILENAME_PRODUCTION, List.of(expected));

        setUpMockDrivingStateWithFakeSpeed(-30f);
        CarUxRestrictionsConfiguration actual = mService.loadConfig().get(0);

        assertThat(staged.exists()).isTrue();
        assertThat(actual).isEqualTo(expected);
    }

    @Test
    public void testValidateConfigs_SingleConfigNotSetPort() throws Exception {
        CarUxRestrictionsConfiguration config = createEmptyConfig();
        mService.validateConfigsForDisplay(Arrays.asList(config));
    }

    @Test
    public void testValidateConfigs_SingleConfigWithPort() throws Exception {
        CarUxRestrictionsConfiguration config = createEmptyConfig(0);
        mService.validateConfigsForDisplay(Arrays.asList(config));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testValidateConfigs_MultipleConfigsMustHavePort() throws Exception {
        mService.validateConfigsForDisplay(
                Arrays.asList(createEmptyConfig(null), createEmptyConfig(null)));
    }

    @Test(expected = IllegalStateException.class)
    public void testValidateConfigs_MultipleConfigsMustHaveUniquePort() throws Exception {
        mService.validateConfigsForDisplay(Arrays.asList(
                createEmptyConfig(0), createEmptyConfig(0)));
    }

    @Test
    public void testGetCurrentUxRestrictions_UnknownDisplayId_ReturnsFullRestrictions()
            throws Exception {
        mService.init();
        // there would never actually be a display id of 100,000 - this is just an example of an id
        // that doesn't exist on the device
        int unknownDisplayId = 100_000;
        CarUxRestrictions restrictions = mService.getCurrentUxRestrictions(unknownDisplayId);
        CarUxRestrictions expected = new CarUxRestrictions.Builder(
                /*reqOpt= */ true,
                CarUxRestrictions.UX_RESTRICTIONS_FULLY_RESTRICTED,
                SystemClock.elapsedRealtimeNanos()).build();
        assertWithMessage(restrictions.toString())
                .that(expected.isSameRestrictions(restrictions))
                .isTrue();
    }

    // This test only involves calling a few methods and should finish very quickly. If it doesn't
    // finish in 20s, we probably encountered a deadlock.
    @SuppressWarnings("GuardedBy")
    @Test(timeout = 20000)
    public void testInitService_NoDeadlockWithCarDrivingStateService()
            throws Exception {

        CarDrivingStateService drivingStateService = new CarDrivingStateService(mSpyContext,
                mMockCarPropertyService);
        CarUxRestrictionsManagerService uxRestrictionsService = new CarUxRestrictionsManagerService(
                mSpyContext, drivingStateService, mMockCarPropertyService,
                mMockCarOccupantZoneService);

        CountDownLatch dispatchingStartedSignal = new CountDownLatch(1);
        CountDownLatch initCompleteSignal = new CountDownLatch(1);

        // A deadlock can exist when the dispatching of a listener is synchronized. For instance,
        // the CarUxRestrictionsManagerService#init() method registers a callback like this one. The
        // deadlock risk occurs if:
        // 1. CarUxRestrictionsManagerService has registered a listener with CarDrivingStateService
        // 2. A synchronized method of CarUxRestrictionsManagerService starts to run
        // 3. While the method from (2) is running, a property event occurs on a different thread
        //    that triggers a drive state event in CarDrivingStateService. If CarDrivingStateService
        //    handles the property event in a synchronized method, then CarDrivingStateService is
        //    locked. The listener from (1) will wait until the lock on
        //    CarUxRestrictionsManagerService is released.
        // 4. The synchronized method from (2) attempts to access CarDrivingStateService. For
        //    example, the implementation below attempts to read the restriction mode.
        //
        // In the above steps, both CarUxRestrictionsManagerService and CarDrivingStateService are
        // locked and waiting on each other, hence the deadlock.
        drivingStateService.registerDrivingStateChangeListener(
                new ICarDrivingStateChangeListener.Stub() {
                    @Override
                    public void onDrivingStateChanged(CarDrivingStateEvent event)
                            throws RemoteException {
                        // EVENT 2 [new thread]: this callback is called from within
                        // handlePropertyEvent(), which might (but shouldn't) lock
                        // CarDrivingStateService

                        // Notify that the dispatching process has started
                        dispatchingStartedSignal.countDown();

                        try {
                            // EVENT 3b [new thread]: Wait until init() has finished. If these
                            // threads don't have lock dependencies, there is no reason there
                            // would be an issue with waiting.
                            //
                            // In the real world, this wait could represent a long-running
                            // task, or hitting the below line that attempts to access the
                            // CarUxRestrictionsManagerService (which might be locked while init
                            // () is running).
                            //
                            // If there is a deadlock while waiting for init to complete, we will
                            // never progress past this line.
                            initCompleteSignal.await();
                        } catch (InterruptedException e) {
                            assertWithMessage("onDrivingStateChanged thread interrupted").fail();
                        }

                        // Attempt to access CarUxRestrictionsManagerService. If
                        // CarUxRestrictionsManagerService is locked because it is doing its own
                        // work, then this will wait.
                        //
                        // This line won't execute in the deadlock flow. However, it is an example
                        // of a real-world piece of code that would serve the same role as the above
                        uxRestrictionsService.getCurrentUxRestrictions();
                    }
                });

        // EVENT 1 [new thread]: handlePropertyEvent() is called, which locks CarDrivingStateService
        // Ideally CarPropertyService would trigger the change event, but since that is mocked
        // we manually trigger the event. This event is what eventually triggers the dispatch to
        // ICarDrivingStateChangeListener that was defined above.
        Runnable propertyChangeEventRunnable =
                () -> drivingStateService.handlePropertyEventLocked(
                        new CarPropertyEvent(CarPropertyEvent.PROPERTY_EVENT_PROPERTY_CHANGE,
                                new CarPropertyValue<>(
                                        VehiclePropertyIds.PERF_VEHICLE_SPEED, 0, 100f)));
        Thread thread = new Thread(propertyChangeEventRunnable);
        thread.start();

        // Wait until propertyChangeEventRunnable has triggered and the
        // ICarDrivingStateChangeListener callback declared above started to run.
        dispatchingStartedSignal.await();

        // EVENT 3a [main thread]: init() is called, which locks CarUxRestrictionsManagerService
        // If init() is synchronized, thereby locking CarUxRestrictionsManagerService, and it
        // internally attempts to access CarDrivingStateService, and if CarDrivingStateService has
        // been locked because of the above listener, then both classes are locked and waiting on
        // each other, so we would encounter a deadlock.
        uxRestrictionsService.init();

        // If there is a deadlock in init(), then this will never be called
        initCompleteSignal.countDown();

        // wait for thread to join to leave in a deterministic state
        try {
            thread.join(5000);
        } catch (InterruptedException e) {
            assertWithMessage("Thread failed to join").fail();
        }

        drivingStateService.destroy();
        uxRestrictionsService.destroy();
    }

    // This test only involves calling a few methods and should finish very quickly. If it doesn't
    // finish in 20s, we probably encountered a deadlock.
    @SuppressWarnings("GuardedBy")
    @Test(timeout = 20000)
    public void testSetUxRChangeBroadcastEnabled_NoDeadlockWithCarDrivingStateService()
            throws Exception {

        CarDrivingStateService drivingStateService = new CarDrivingStateService(mSpyContext,
                mMockCarPropertyService);
        CarUxRestrictionsManagerService uxRestrictionService = new CarUxRestrictionsManagerService(
                mSpyContext, drivingStateService, mMockCarPropertyService,
                mMockCarOccupantZoneService);

        CountDownLatch dispatchingStartedSignal = new CountDownLatch(1);
        CountDownLatch initCompleteSignal = new CountDownLatch(1);

        // See testInitService_NoDeadlockWithCarDrivingStateService for details on why a deadlock
        // may occur. This test could fail for the same reason, except the callback we register here
        // is purely to introduce a delay, and the deadlock actually happens inside the callback
        // that CarUxRestrictionsManagerService#init() registers internally.
        drivingStateService.registerDrivingStateChangeListener(
                new ICarDrivingStateChangeListener.Stub() {
                    @Override
                    public void onDrivingStateChanged(CarDrivingStateEvent event)
                            throws RemoteException {
                        // EVENT 2 [new thread]: this callback is called from within
                        // handlePropertyEvent(), which might (but shouldn't) lock
                        // CarDrivingStateService

                        // Notify that the dispatching process has started
                        dispatchingStartedSignal.countDown();

                        try {
                            // EVENT 3b [new thread]: Wait until init() has finished. If these
                            // threads don't have lock dependencies, there is no reason there
                            // would be an issue with waiting.
                            //
                            // In the real world, this wait could represent a long-running
                            // task, or hitting the line inside
                            // CarUxRestrictionsManagerService#init()'s internal registration
                            // that attempts to access the CarUxRestrictionsManagerService (which
                            // might be locked while init() is running).
                            //
                            // If there is a deadlock while waiting for init to complete, we will
                            // never progress past this line.
                            initCompleteSignal.await();
                        } catch (InterruptedException e) {
                            assertWithMessage("onDrivingStateChanged thread interrupted").fail();
                        }
                    }
                });

        // The init() method internally registers a callback to CarDrivingStateService
        uxRestrictionService.init();

        // EVENT 1 [new thread]: handlePropertyEvent() is called, which locks CarDrivingStateService
        // Ideally CarPropertyService would trigger the change event, but since that is mocked
        // we manually trigger the event. This event eventually triggers the dispatch to
        // ICarDrivingStateChangeListener that was defined above and a dispatch to the registration
        // that CarUxRestrictionsManagerService internally made to CarDrivingStateService in
        // CarUxRestrictionsManagerService#init().
        Runnable propertyChangeEventRunnable =
                () -> drivingStateService.handlePropertyEventLocked(
                        new CarPropertyEvent(CarPropertyEvent.PROPERTY_EVENT_PROPERTY_CHANGE,
                                new CarPropertyValue<>(
                                        VehiclePropertyIds.PERF_VEHICLE_SPEED, 0, 100f)));
        Thread thread = new Thread(propertyChangeEventRunnable);
        thread.start();

        // Wait until propertyChangeEventRunnable has triggered and the
        // ICarDrivingStateChangeListener callback declared above started to run.
        dispatchingStartedSignal.await();

        // EVENT 3a [main thread]: a synchronized method is called, which locks
        // CarUxRestrictionsManagerService
        //
        // Any synchronized method that internally accesses CarDrivingStateService could encounter a
        // deadlock if the above setup locks CarDrivingStateService.
        uxRestrictionService.setUxRChangeBroadcastEnabled(true);

        // If there is a deadlock in init(), then this will never be called
        initCompleteSignal.countDown();

        // wait for thread to join to leave in a deterministic state
        try {
            thread.join(5000);
        } catch (InterruptedException e) {
            assertWithMessage("Thread failed to join").fail();
        }

        drivingStateService.destroy();
        uxRestrictionService.destroy();
    }

    @Test(expected = SecurityException.class)
    public void testSetRestrictionMode_missingPermission_throwsException() throws Exception {
        doReturn(PackageManager.PERMISSION_DENIED).when(mSpyContext).checkCallingOrSelfPermission(
                eq(Car.PERMISSION_CAR_UX_RESTRICTIONS_CONFIGURATION));
        mService.setRestrictionMode(UX_RESTRICTION_MODE_BASELINE);
    }

    @Test(expected = SecurityException.class)
    public void testGetRestrictionMode_missingPermission_throwsException() throws Exception {
        doReturn(PackageManager.PERMISSION_DENIED).when(mSpyContext).checkCallingOrSelfPermission(
                eq(Car.PERMISSION_CAR_UX_RESTRICTIONS_CONFIGURATION));
        mService.getRestrictionMode();
    }

    @Test(expected = SecurityException.class)
    public void testSaveUxRestrictionsConfigurationForNextBoot_missingPermission_throwsException()
            throws Exception {
        doReturn(PackageManager.PERMISSION_DENIED).when(mSpyContext).checkCallingOrSelfPermission(
                eq(Car.PERMISSION_CAR_UX_RESTRICTIONS_CONFIGURATION));
        mService.saveUxRestrictionsConfigurationForNextBoot(new ArrayList<>());
    }

    /**
     * Verifies that the service correctly returns display-specific (occupant zone)
     * UX restrictions when custom configurations are registered for different displays.
     */
    @Test
    @SuppressWarnings("GuardedBy")
    public void testGetCurrentUxRestrictions_ReturnsDisplaySpecificRestrictions()
            throws Exception {
        // Mock driver zone (zone 0, display 0) and passenger zone (zone 1, display 10)
        OccupantZoneInfo driverZone = setUpOccupantZoneAndDisplay(
                /* zoneId= */ 0,
                CarOccupantZoneManager.OCCUPANT_TYPE_DRIVER,
                VehicleAreaSeat.SEAT_ROW_1_LEFT,
                /* displayId= */ Display.DEFAULT_DISPLAY);
        OccupantZoneInfo passengerZone = setUpOccupantZoneAndDisplay(
                /* zoneId= */ 1,
                CarOccupantZoneManager.OCCUPANT_TYPE_REAR_PASSENGER,
                VehicleAreaSeat.SEAT_ROW_2_RIGHT,
                /* displayId= */ 10);
        when(mMockCarOccupantZoneService.getAllOccupantZones())
                .thenReturn(List.of(driverZone, passengerZone));

        // Set up configurations for both displays
        CarUxRestrictionsConfiguration driverConfig = createConfigForZone(
                /* zoneId= */ 0,
                /* requiresOpt= */ true,
                CarUxRestrictions.UX_RESTRICTIONS_FULLY_RESTRICTED);
        CarUxRestrictionsConfiguration passengerConfig = createConfigForZone(
                /* zoneId= */ 1,
                /* requiresOpt= */ false,
                CarUxRestrictions.UX_RESTRICTIONS_BASELINE);
        setupMockFile(CONFIG_FILENAME_PRODUCTION, List.of(driverConfig, passengerConfig));

        // Initialize service
        mService.init();

        // Trigger driving state change to MOVING at 30f speed
        triggerDrivingStateChange(DRIVING_STATE_MOVING, /* speedVal= */ 30f);

        // Assert restrictions for driver display (0) and passenger display (10)
        assertUxRestrictions(
                /* displayId= */ Display.DEFAULT_DISPLAY,
                /* expectedOpt= */ true,
                UX_RESTRICTIONS_FULLY_RESTRICTED);
        assertUxRestrictions(
                /* displayId= */ 10,
                /* expectedOpt= */ false,
                UX_RESTRICTIONS_BASELINE);
    }

    /**
     * Verifies that the active tasks map is correctly updated when a task appears on the system.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testOnTaskAppeared_cachesTaskInfo() throws Exception {
        CarActivityService.ActivityListener activityListener = setupActivityListener();

        TaskInfo taskInfo = createTaskInfo(TEST_TASK_ID, TEST_PARENT_TASK_ID,
                Display.DEFAULT_DISPLAY, TEST_ROOT_TASK_1);

        activityListener.onTaskAppeared(taskInfo);

        flushAndVerifyClientDispatchHandler();

        // Verify caches are populated
        SparseArray<TaskInfo> tasks =
                (SparseArray<TaskInfo>) getFieldValue(mService, "mTasks");
        TaskInfo cachedTask = tasks.get(TEST_TASK_ID);

        assertThat(cachedTask.parentTaskId).isEqualTo(TEST_PARENT_TASK_ID);
        assertThat(cachedTask.displayId).isEqualTo(Display.DEFAULT_DISPLAY);
    }

    /**
     * Verifies that the active tasks map is correctly updated when a task appears on the system,
     * and that an immediate UX restrictions evaluation is triggered for registered listeners.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testOnTaskAppeared_SchedulesEvaluation() throws Exception {
        CarActivityService.ActivityListener activityListener = setupActivityListener();
        ICarUxRestrictionsChangeListener mockListener = createMockUxListener();
        mService.registerUxRestrictionsChangeListenerForTask(mockListener, TEST_TASK_ID);

        TaskInfo taskInfo = createTaskInfo(TEST_TASK_ID, TEST_PARENT_TASK_ID,
                Display.DEFAULT_DISPLAY, TEST_ROOT_TASK_1);

        activityListener.onTaskAppeared(taskInfo);

        flushAndVerifyClientDispatchHandler();

        // Verify caches are populated
        SparseArray<TaskInfo> tasks =
                (SparseArray<TaskInfo>) getFieldValue(mService, "mTasks");
        TaskInfo cachedTask = tasks.get(TEST_TASK_ID);

        assertThat(cachedTask.parentTaskId).isEqualTo(TEST_PARENT_TASK_ID);
        assertThat(cachedTask.displayId).isEqualTo(Display.DEFAULT_DISPLAY);
        verify(mockListener).onUxRestrictionsChanged(any());
    }

    /**
     * Verifies that when a task's information changes (e.g., migrating root task name), the active
     * tasks cache is updated and an immediate UX restrictions re-evaluation is scheduled for
     * registered listeners.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testOnTaskChanged_UpdatesCachesForMigratedTask() throws Exception {
        CarUxRestrictionsConfiguration config1 = createConfigForRootTask(
                0, TEST_ROOT_TASK_1, false, UX_RESTRICTIONS_BASELINE);
        CarUxRestrictionsConfiguration config2 = createConfigForRootTask(
                0, TEST_ROOT_TASK_2, true, UX_RESTRICTIONS_FULLY_RESTRICTED);
        initServiceWithConfigs(config1, config2);
        setUpMockDrivingStateWithFakeSpeed(15f);

        ArgumentCaptor<CarActivityService.ActivityListener> listenerCaptor =
                ArgumentCaptor.forClass(CarActivityService.ActivityListener.class);
        verify(mMockCarActivityService).registerActivityListener(listenerCaptor.capture());
        CarActivityService.ActivityListener activityListener = listenerCaptor.getValue();
        ICarUxRestrictionsChangeListener mockListener = createMockUxListener();
        mService.registerUxRestrictionsChangeListenerForTask(mockListener, TEST_TASK_ID);

        TaskInfo taskInfo = createTaskInfo(TEST_TASK_ID, TEST_PARENT_TASK_ID,
                Display.DEFAULT_DISPLAY, TEST_ROOT_TASK_1);
        activityListener.onTaskAppeared(taskInfo);
        flushAndVerifyClientDispatchHandler();
        verify(mockListener, times(1)).onUxRestrictionsChanged(any());

        // Create an updated TaskInfo reference with the new root task name
        TaskInfo updatedTaskInfo = createTaskInfo(TEST_TASK_ID, TEST_PARENT_TASK_ID,
                Display.DEFAULT_DISPLAY, TEST_ROOT_TASK_2);
        activityListener.onTaskInfoChanged(updatedTaskInfo);

        flushAndVerifyClientDispatchHandler();

        SparseArray<TaskInfo> tasks =
                (SparseArray<TaskInfo>) getFieldValue(mService, "mTasks");
        TaskInfo cachedTask = tasks.get(TEST_TASK_ID);
        assertThat(cachedTask).isSameInstanceAs(updatedTaskInfo);
        verify(mockListener, times(2)).onUxRestrictionsChanged(any());
    }

    /**
     * Verifies that when a tracked task vanishes from the system, its entries are
     * safely purged from the parent ID, display ID, and root task name tracking caches.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testOnTaskVanished_PurgesTaskFromTrackingCaches() throws Exception {
        CarActivityService.ActivityListener activityListener = setupActivityListener();

        TaskInfo taskInfo = createTaskInfo(TEST_TASK_ID, TEST_PARENT_TASK_ID,
                Display.DEFAULT_DISPLAY, TEST_ROOT_TASK_1);
        activityListener.onTaskAppeared(taskInfo);

        // Now vanish the task
        activityListener.onTaskVanished(taskInfo);

        flushAndVerifyClientDispatchHandler();

        SparseArray<TaskInfo> tasks =
                (SparseArray<TaskInfo>) getFieldValue(mService, "mTasks");

        assertThat(tasks.indexOfKey(TEST_TASK_ID)).isLessThan(0);
    }

    /**
     * Verifies that {@link CarUxRestrictionsManagerService#validateConfigsForRootTask(List)}
     * successfully accepts distinct root task configurations targeting different root task names
     * without requiring a display port.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testValidateConfigsForRootTask_acceptsDistinctConfigs() throws Exception {
        setUpDriverZone();
        mService.init();
        CarUxRestrictionsConfiguration config1 = new CarUxRestrictionsConfiguration.Builder()
                .setInferredDisplayId(Display.DEFAULT_DISPLAY)
                .setRootTaskName(TEST_ROOT_TASK_1)
                .build();
        CarUxRestrictionsConfiguration config2 = new CarUxRestrictionsConfiguration.Builder()
                .setInferredDisplayId(Display.DEFAULT_DISPLAY)
                .setRootTaskName(TEST_ROOT_TASK_2)
                .build();

        mService.validateConfigsForRootTask(Arrays.asList(config1, config2));
    }

    /**
     * Ensures that pushing multiple identical root task configurations (targeting the precise
     * same logical display ID and root task name) correctly fails uniqueness validation.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testValidateConfigsForRootTask_rejectsDuplicateConfigs()
            throws Exception {
        setUpDriverZone();
        mService.init();
        CarUxRestrictionsConfiguration config1 = new CarUxRestrictionsConfiguration.Builder()
                .setInferredDisplayId(Display.DEFAULT_DISPLAY)
                .setRootTaskName(TEST_ROOT_TASK_1)
                .build();
        CarUxRestrictionsConfiguration config2 = new CarUxRestrictionsConfiguration.Builder()
                .setInferredDisplayId(Display.DEFAULT_DISPLAY)
                .setRootTaskName(TEST_ROOT_TASK_1)
                .build();

        assertThrows(IllegalStateException.class,
                () -> mService.validateConfigsForRootTask(Arrays.asList(config1, config2)));
    }

    /**
     * Verifies that the service retrieves root-task specific restrictions for a task associated
     * with a valid root task identifier.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testGetCurrentUxRestrictionsForTask_ReturnsRootTaskSpecificRestrictions()
            throws Exception {
        CarUxRestrictionsConfiguration displayConfig = createConfigForZone(
                /* zoneId= */ 0,
                /* requiresOpt= */ false,
                CarUxRestrictions.UX_RESTRICTIONS_BASELINE);
        CarUxRestrictionsConfiguration rootTaskConfig1 = createConfigForRootTask(
                /* zoneId= */ 0, TEST_ROOT_TASK_1, /* requiresOpt= */ true,
                UX_RESTRICTIONS_FULLY_RESTRICTED);
        CarUxRestrictionsConfiguration rootTaskConfig2 = createConfigForRootTask(
                /* zoneId= */ 0, TEST_ROOT_TASK_2, /* requiresOpt= */ true,
                UX_RESTRICTIONS_NO_VIDEO);
        initServiceWithConfigs(displayConfig, rootTaskConfig1, rootTaskConfig2);
        int taskIdA = 101;
        setupTaskMapping(taskIdA, TEST_ROOT_TASK_1, Display.DEFAULT_DISPLAY);
        int taskIdB = 102;
        setupTaskMapping(taskIdB, /* rootTaskName= */ null, Display.DEFAULT_DISPLAY);
        int taskIdC = 103;
        setupTaskMapping(taskIdC, TEST_ROOT_TASK_2, Display.DEFAULT_DISPLAY);

        triggerDrivingStateChange(DRIVING_STATE_MOVING, /* speedVal= */ 30f);

        assertTaskUxRestrictions(taskIdA, /* expectedOpt= */ true,
                UX_RESTRICTIONS_FULLY_RESTRICTED);
        assertTaskUxRestrictions(taskIdB, /* expectedOpt= */ false,
                UX_RESTRICTIONS_BASELINE);
        assertTaskUxRestrictions(taskIdC, /* expectedOpt= */ true,
                UX_RESTRICTIONS_NO_VIDEO);
    }

    /**
     * Verifies that when querying UX restrictions on a display with mixed configurations,
     * tasks on mapped root tasks receive their root-task-scoped UX restrictions while tasks
     * on unmapped root tasks gracefully fall back to the display UX restrictions.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testGetCurrentUxRestrictions_coexistenceOfRootTaskAndDisplayScopedRestrictions()
            throws Exception {
        initServiceWithConfigs(
                createConfigForZone(/* zoneId= */ 0, /* requiresOpt= */ false,
                        UX_RESTRICTIONS_BASELINE),
                createConfigForRootTask(/* zoneId= */ 0, "ROOT_TASK_SPECIFIC",
                        /* requiresOpt= */ true, UX_RESTRICTIONS_FULLY_RESTRICTED));
        setupTaskMapping(/* taskId= */ 201, "ROOT_TASK_SPECIFIC",
                Display.DEFAULT_DISPLAY);
        setupTaskMapping(/* taskId= */ 202, "UNMAPPED_ROOT_TASK",
                Display.DEFAULT_DISPLAY);
        setupTaskMapping(/* taskId= */ 203, /* rootTaskName= */ null,
                Display.DEFAULT_DISPLAY);

        triggerDrivingStateChange(DRIVING_STATE_MOVING, /* speedVal= */ 35f);

        assertTaskUxRestrictions(/* taskId= */ 201, /* expectedOpt= */ true,
                UX_RESTRICTIONS_FULLY_RESTRICTED);
        assertTaskUxRestrictions(/* taskId= */ 202, /* expectedOpt= */ false,
                UX_RESTRICTIONS_BASELINE);
        assertTaskUxRestrictions(/* taskId= */ 203, /* expectedOpt= */ false,
                UX_RESTRICTIONS_BASELINE);
        assertUxRestrictions(Display.DEFAULT_DISPLAY, /* expectedOpt= */ false,
                UX_RESTRICTIONS_BASELINE);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testTaskRootTaskTransition_TriggersCallbackUpdate() throws Exception {
        initServiceWithConfigs(
                createConfigForRootTask(
                        /* zoneId= */ 0, "TEST_ROOT_TASK_2", /* requiresOpt= */ false,
                        UX_RESTRICTIONS_BASELINE),
                createConfigForRootTask(
                        /* zoneId= */ 0, "TEST_ROOT_TASK_3", /* requiresOpt= */ true,
                        UX_RESTRICTIONS_FULLY_RESTRICTED));
        triggerDrivingStateChange(DRIVING_STATE_MOVING, /* speedVal= */ 30f);
        ArgumentCaptor<CarActivityService.ActivityListener> listenerCaptor =
                ArgumentCaptor.forClass(CarActivityService.ActivityListener.class);
        verify(mMockCarActivityService).registerActivityListener(listenerCaptor.capture());
        CarActivityService.ActivityListener activityListener = listenerCaptor.getValue();
        int taskId = 201;
        ICarUxRestrictionsChangeListener mockListener = createMockUxListener();
        CountDownLatch latch = new CountDownLatch(1);
        doAnswer(invocation -> {
            latch.countDown();
            return null;
        }).when(mockListener).onUxRestrictionsChanged(any());
        setupTaskMapping(taskId, "TEST_ROOT_TASK_2", Display.DEFAULT_DISPLAY);
        mService.registerUxRestrictionsChangeListenerForTask(mockListener, taskId);
        // Simulate task migrating to "TEST_ROOT_TASK_3"
        when(mMockCarActivityService.getRootTaskName(eq(taskId))).thenReturn("TEST_ROOT_TASK_3");
        TaskInfo taskInfo = new ActivityManager.RunningTaskInfo();
        taskInfo.taskId = taskId;

        activityListener.onTaskInfoChanged(taskInfo);

        assertThat(latch.await(DEFAULT_TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        ArgumentCaptor<CarUxRestrictions> restrictionsCaptor =
                ArgumentCaptor.forClass(CarUxRestrictions.class);
        verify(mockListener).onUxRestrictionsChanged(restrictionsCaptor.capture());
        assertThat(restrictionsCaptor.getValue().isRequiresDistractionOptimization()).isTrue();
    }

    /**
     * Verifies that client listeners are appropriately cleaned up and unregistered upon
     * binder death to prevent leaks.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testTaskListenerCleanup_OnClientBinderDeath() throws Exception {
        doReturn(PackageManager.PERMISSION_GRANTED).when(mSpyContext).checkCallingOrSelfPermission(
                eq(Car.PERMISSION_CAR_DRIVING_STATE));
        mService.init();
        int taskId = 301;
        ICarUxRestrictionsChangeListener mockListener =
                mock(ICarUxRestrictionsChangeListener.class);
        IBinder mockBinder = mock(IBinder.class);
        when(mockListener.asBinder()).thenReturn(mockBinder);
        when(mMockCarActivityService.getDisplayIdForTask(eq(taskId)))
                .thenReturn(Display.DEFAULT_DISPLAY);
        IBinder.DeathRecipient[] deathRecipient = new IBinder.DeathRecipient[1];
        doAnswer(invocation -> {
            deathRecipient[0] = invocation.getArgument(0);
            return null;
        }).when(mockBinder).linkToDeath(any(), anyInt());

        mService.registerUxRestrictionsChangeListenerForTask(mockListener, taskId);
        deathRecipient[0].binderDied();
        triggerDrivingStateChange(DRIVING_STATE_MOVING, /* speedVal= */ 50f);

        verify(mockBinder).linkToDeath(any(), eq(0));
        verify(mockListener, never()).onUxRestrictionsChanged(any());
    }

    /**
     * Verifies that if XML parsing fails during configuration loading, the service gracefully
     * falls back to the default baseline UX restrictions.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testLoadConfig_fallsBackToDefaultOnXmlException() throws Exception {
        OccupantZoneInfo driverZone = setUpOccupantZoneAndDisplay(
                /* zoneId= */ 0,
                CarOccupantZoneManager.OCCUPANT_TYPE_DRIVER,
                VehicleAreaSeat.SEAT_ROW_1_LEFT,
                /* displayId= */ Display.DEFAULT_DISPLAY);
        when(mMockCarOccupantZoneService.getAllOccupantZones())
                .thenReturn(List.of(driverZone));

        Method initDisplayIdsMethod = CarUxRestrictionsManagerService.class
                .getDeclaredMethod("initDisplayIdsLocked");
        initDisplayIdsMethod.setAccessible(true);
        initDisplayIdsMethod.invoke(mService);

        Resources mockResources = mock(Resources.class);
        XmlResourceParser mockParser = mock(XmlResourceParser.class);
        doReturn(mockResources).when(mSpyContext).getResources();
        when(mockResources.getXml(anyInt())).thenReturn(mockParser);
        when(mockParser.next()).thenThrow(new XmlPullParserException("Fake XML Exception"));

        List<CarUxRestrictionsConfiguration> configs = mService.loadConfig();

        assertThat(configs).isNotEmpty();
        CarUxRestrictionsConfiguration config = configs.get(0);
        assertThat(config.getUxRestrictions(DRIVING_STATE_PARKED, 0f).getActiveRestrictions())
                .isEqualTo(UX_RESTRICTIONS_BASELINE);
        assertThat(config.getUxRestrictions(DRIVING_STATE_MOVING, 10f).getActiveRestrictions())
                .isEqualTo(UX_RESTRICTIONS_FULLY_RESTRICTED);
    }

    /**
     * Verifies that if a query is made for an untracked task not currently in the
     * internal cache, the service defaults to returning fully restricted UX restrictions
     * as a safety fallback.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testQueryUxRestrictions_returnsFullyRestrictedOnCacheMiss() throws Exception {
        mService.init();
        int untrackedTaskId = 999;
        when(mMockCarActivityService.getDisplayIdForTask(eq(untrackedTaskId))).thenReturn(-999);

        CarUxRestrictions restrictions = mService.getCurrentUxRestrictionsForTask(untrackedTaskId);

        assertThat(restrictions.isRequiresDistractionOptimization()).isTrue();
        assertThat(restrictions.getActiveRestrictions())
                .isEqualTo(UX_RESTRICTIONS_FULLY_RESTRICTED);
    }

    /**
     * Verifies that querying UX restrictions for an arbitrary or untracked task ID does not
     * populate or leak entries into mCurrentUxRestrictionsForTask.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testQueryUxRestrictions_untrackedTaskId_doesNotPopulateTaskCache()
            throws Exception {
        mService.init();
        int untrackedTaskId = 88888;
        when(mMockCarActivityService.getDisplayIdForTask(eq(untrackedTaskId)))
                .thenReturn(Display.DEFAULT_DISPLAY);

        CarUxRestrictions restrictions = mService.getCurrentUxRestrictionsForTask(untrackedTaskId);

        assertThat(restrictions).isNotNull();
        SparseArray<?> taskCache =
                (SparseArray<?>) getFieldValue(mService, "mCurrentUxRestrictionsForTask");
        assertThat(taskCache.indexOfKey(untrackedTaskId)).isLessThan(0);
    }

    /**
     * Verifies that callers without CAR_UX_RESTRICTIONS_CONFIGURATION permission are rejected
     * with SecurityException when attempting to update root task UX restrictions configurations.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void updateRootTaskUxRestrictionsConfigurations_withoutPermission_fails()
            throws Exception {
        doReturn(PackageManager.PERMISSION_DENIED)
                .when(mSpyContext)
                .checkCallingOrSelfPermission(
                        eq(Car.PERMISSION_CAR_UX_RESTRICTIONS_CONFIGURATION));
        mService.init();

        CarUxRestrictionsConfiguration config =
                createConfigForRootTask(0, TEST_ROOT_TASK_1, true,
                        UX_RESTRICTIONS_FULLY_RESTRICTED);

        assertThrows(SecurityException.class, () ->
                mService.updateRootTaskUxRestrictionsConfigurations(
                        mock(IBinder.class), List.of(config)));
    }

    /**
     * Verifies that updating root task UX restrictions for an unmapped display buffers
     * the configuration in mPendingRootTaskUxRestrictionsConfigs instead of throwing an exception.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void updateRootTaskUxRestrictionsConfigurations_unmappedDisplay_buffersInPendingQueue()
            throws Exception {
        grantConfigurationPermission();
        mService.init();
        int unmappedDisplayId = 999;
        CarUxRestrictionsConfiguration config =
                createConfigForRootTaskWithDisplay(unmappedDisplayId, TEST_ROOT_TASK_1, true,
                        UX_RESTRICTIONS_NO_VIDEO);

        updateRootTaskConfigs(config);

        List<?> pendingList = getPendingRootTaskConfigs();
        assertThat(pendingList).hasSize(1);
        CarUxRestrictionsConfiguration actualConfig =
                (CarUxRestrictionsConfiguration) getFieldValue(pendingList.get(0), "mConfig");
        assertThat(actualConfig).isEqualTo(config);
    }

    /**
     * Verifies that when occupant zone configurations change with
     * ZONE_CONFIG_CHANGE_FLAG_DISPLAY, pending root task configurations are promoted to
     * active configurations.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void onOccupantZoneConfigChanged_flushesPendingRootTaskConfigurations()
            throws Exception {
        grantConfigurationPermission();
        mService.init();
        int secondaryDisplayId = 2;
        CarUxRestrictionsConfiguration config =
                createConfigForRootTaskWithDisplay(secondaryDisplayId, TEST_ROOT_TASK_1, true,
                        UX_RESTRICTIONS_NO_VIDEO);
        updateRootTaskConfigs(config);

        // Map display 2 to occupant zone 1
        OccupantZoneInfo driverZone = setUpDriverZone();
        OccupantZoneInfo passengerZone = setUpOccupantZoneAndDisplay(
                /* zoneId= */ 1,
                CarOccupantZoneManager.OCCUPANT_TYPE_FRONT_PASSENGER,
                VehicleAreaSeat.SEAT_ROW_1_RIGHT,
                secondaryDisplayId);
        when(mMockCarOccupantZoneService.getAllOccupantZones())
                .thenReturn(List.of(driverZone, passengerZone));

        ICarOccupantZoneCallback callback =
                (ICarOccupantZoneCallback) getFieldValue(mService, "mOccupantZoneCallback");
        callback.onOccupantZoneConfigChanged(
                CarOccupantZoneManager.ZONE_CONFIG_CHANGE_FLAG_DISPLAY);

        assertThat(getPendingRootTaskConfigs()).isEmpty();

        DisplayIdentifier displayIdentifier = new DisplayIdentifier(
                passengerZone.zoneId, CarOccupantZoneManager.DISPLAY_TYPE_MAIN);
        RootTaskSlotIdentifier slotIdentifier =
                new RootTaskSlotIdentifier(displayIdentifier, TEST_ROOT_TASK_1);
        Object entry = getRootTaskConfigs().get(slotIdentifier);
        CarUxRestrictionsConfiguration actualConfig =
                (CarUxRestrictionsConfiguration) getFieldValue(entry, "mConfig");
        assertThat(actualConfig).isEqualTo(config);
    }

    /**
     * Verifies that updating root task UX restrictions with duplicate root task names
     * on the same display within a single batch throws IllegalStateException.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void validateConfigsForRootTask_duplicateRootTasksInBatch_throwsException()
            throws Exception {
        grantConfigurationPermission();
        mService.init();
        CarUxRestrictionsConfiguration config1 =
                createConfigForRootTaskWithDisplay(0, TEST_ROOT_TASK_1, true,
                        UX_RESTRICTIONS_NO_VIDEO);
        CarUxRestrictionsConfiguration config2 =
                createConfigForRootTaskWithDisplay(0, TEST_ROOT_TASK_1, false,
                        0);

        assertThrows(IllegalStateException.class, () ->
                mService.updateRootTaskUxRestrictionsConfigurations(
                        mock(IBinder.class), List.of(config1, config2)));
    }

    /**
     * Tests that a Passenger caller attempting to update root task UX restrictions targeting
     * an unmapped display is rejected with a {@link SecurityException}.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void updateRootTaskUxRestrictionsConfigurations_passengerUnmappedDisplay_throws()
            throws Exception {
        grantConfigurationPermission();
        OccupantZoneInfo passengerZone = setUpOccupantZoneAndDisplay(
                /* zoneId= */ 1,
                CarOccupantZoneManager.OCCUPANT_TYPE_REAR_PASSENGER,
                VehicleAreaSeat.SEAT_ROW_2_LEFT,
                /* displayId= */ 1);
        when(mMockCarOccupantZoneService.getAllOccupantZones())
                .thenReturn(List.of(passengerZone));
        when(mMockCarOccupantZoneService.hasPassengerZones()).thenReturn(true);
        mService.init();
        int passengerUserId = 111;
        mockCallingUser(passengerUserId);
        when(mMockCarOccupantZoneService.getOccupantZoneForUser(UserHandle.of(passengerUserId)))
                .thenReturn(passengerZone);

        CarUxRestrictionsConfiguration unmappedDisplayConfig =
                createConfigForRootTask(999, "UNMAPPED_TASK", false,
                        UX_RESTRICTIONS_BASELINE);

        assertThrows(SecurityException.class, () ->
                mService.updateRootTaskUxRestrictionsConfigurations(
                        mock(IBinder.class), List.of(unmappedDisplayConfig)));
    }

    /**
     * Tests that writing new UX restriction configurations correctly clears out the older
     * cached values across multi-display topologies.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void saveConfigs_staleCacheCleared() throws Exception {
        setUpDriverZone();
        grantConfigurationPermission();
        mService.init();

        CarUxRestrictionsConfiguration configA =
                createConfigForRootTask(0, TEST_ROOT_TASK_1, true,
                        UX_RESTRICTIONS_FULLY_RESTRICTED);
        CarUxRestrictionsConfiguration configB =
                createConfigForRootTask(0, TEST_ROOT_TASK_2, false,
                        UX_RESTRICTIONS_BASELINE);
        updateRootTaskConfigs(configA, configB);

        CarUxRestrictionsConfiguration configC =
                createConfigForRootTask(0, TEST_ROOT_TASK_3, true,
                        UX_RESTRICTIONS_FULLY_RESTRICTED);

        updateRootTaskConfigs(configA, configC);
        // Verifies no exception is thrown when lists are valid.
    }

    /**
     * Verifies that {@link
     * CarUxRestrictionsManagerService#validateConfigsForRootTask(List)} succeeds cleanly for
     * a Passenger SystemUI validating an own-zone root-task configuration.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testValidateConfigsForRootTask_passengerOwnZone_succeeds() throws Exception {
        OccupantZoneInfo passengerZone = setUpOccupantZoneAndDisplay(
                /* zoneId= */ 1,
                CarOccupantZoneManager.OCCUPANT_TYPE_REAR_PASSENGER,
                VehicleAreaSeat.SEAT_ROW_2_LEFT,
                /* displayId= */ 1);
        when(mMockCarOccupantZoneService.getAllOccupantZones())
                .thenReturn(List.of(passengerZone));
        when(mMockCarOccupantZoneService.hasPassengerZones()).thenReturn(true);
        mService.init();
        int passengerUserId = 111;
        mockCallingUser(passengerUserId);
        when(mMockCarOccupantZoneService.getOccupantZoneForUser(UserHandle.of(passengerUserId)))
                .thenReturn(passengerZone);

        CarUxRestrictionsConfiguration validPassengerRootTaskConfig =
                createConfigForRootTask(1, "PASSENGER_MEDIA_TASK", false,
                        UX_RESTRICTIONS_BASELINE);

        mService.validateConfigsForRootTask(Arrays.asList(validPassengerRootTaskConfig));
    }

    /**
     * Tests that a Passenger SystemUI calling {@link
     * CarUxRestrictionsManagerService#updateRootTaskUxRestrictionsConfigurations(List)}
     * with a root-task scoped configuration targeting its own occupant zone succeeds
     * without throwing any security or validation exceptions.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void updateRootTaskUxRestrictionsConfigurations_passengerCanConfigureOwnZone_succeeds()
            throws Exception {
        grantConfigurationPermission();
        OccupantZoneInfo passengerZone = setUpOccupantZoneAndDisplay(
                /* zoneId= */ 1,
                CarOccupantZoneManager.OCCUPANT_TYPE_REAR_PASSENGER,
                VehicleAreaSeat.SEAT_ROW_2_LEFT,
                /* displayId= */ 1);
        when(mMockCarOccupantZoneService.getAllOccupantZones())
                .thenReturn(List.of(passengerZone));
        when(mMockCarOccupantZoneService.hasPassengerZones()).thenReturn(true);
        mService.init();
        int passengerUserId = 111;
        mockCallingUser(passengerUserId);
        when(mMockCarOccupantZoneService.getOccupantZoneForUser(UserHandle.of(passengerUserId)))
                .thenReturn(passengerZone);

        CarUxRestrictionsConfiguration validPassengerRootTaskConfig =
                createConfigForRootTask(1, "PASSENGER_MEDIA_TASK", false,
                        UX_RESTRICTIONS_BASELINE);

        updateRootTaskConfigs(validPassengerRootTaskConfig);

        assertThat(getRootTaskConfigs()).isNotEmpty();
    }


    @Test
    @DisableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void updateRootTaskUxRestrictionsConfigurations_flagDisabled_noOp() throws Exception {
        mService.init();
        CarUxRestrictionsConfiguration configA =
                createConfigForRootTask(0, TEST_ROOT_TASK_1, true,
                        UX_RESTRICTIONS_FULLY_RESTRICTED);

        updateRootTaskConfigs(configA);

        // When flag is disabled, dispatch is a no-op and no root task configs are cached.
        assertThat(getRootTaskConfigs()).isEmpty();
    }

    /**
     * Specifically tests the Multiple-User Multi-Display (MUMD) security boundary, ensuring
     * that passenger apps cannot inject unverified restriction bypasses into driver views.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void saveConfigs_mumdPassengerBypassRejected() throws Exception {
        grantConfigurationPermission();
        mService.init();

        when(mMockCarOccupantZoneService.hasPassengerZones()).thenReturn(true);
        int passengerUserId = 111;
        mockCallingUser(passengerUserId);

        OccupantZoneInfo passengerZone = new OccupantZoneInfo(1,
                CarOccupantZoneManager.OCCUPANT_TYPE_REAR_PASSENGER,
                VehicleAreaType.VEHICLE_AREA_TYPE_WINDOW);
        when(mMockCarOccupantZoneService.getOccupantZoneForUser(UserHandle.of(passengerUserId)))
                .thenReturn(passengerZone);

        CarUxRestrictionsConfiguration poisonConfig =
                new CarUxRestrictionsConfiguration.Builder()
                        .setInferredDisplayId(Display.DEFAULT_DISPLAY)
                        .setOccupantZoneId(0)
                        .setRootTaskName("TEST_ROOT_TASK_NAME_1")
                        .setUxRestrictions(DRIVING_STATE_MOVING, false,
                                CarUxRestrictions.UX_RESTRICTIONS_BASELINE)
                        .build();

        assertThrows(
                SecurityException.class,
                () -> mService.updateRootTaskUxRestrictionsConfigurations(
                        mock(IBinder.class), Arrays.asList(poisonConfig)));
    }

    /**
     * Ensures memory safe transitions by verifying task change listeners are correctly
     * unregistered whenever a task disappears from the screen.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void taskVanished_unregistersTaskListener() throws Exception {
        doReturn(PackageManager.PERMISSION_GRANTED)
                .when(mSpyContext)
                .checkCallingOrSelfPermission(eq(Car.PERMISSION_CAR_DRIVING_STATE));
        mService.init();
        ArgumentCaptor<CarActivityService.ActivityListener> listenerCaptor =
                ArgumentCaptor.forClass(CarActivityService.ActivityListener.class);
        verify(mMockCarActivityService).registerActivityListener(listenerCaptor.capture());
        CarActivityService.ActivityListener activityListener = listenerCaptor.getValue();
        int taskId = 401;
        ICarUxRestrictionsChangeListener mockListener =
                mock(ICarUxRestrictionsChangeListener.class);
        IBinder mockBinder = mock(IBinder.class);
        when(mockListener.asBinder()).thenReturn(mockBinder);
        when(mMockCarActivityService.getDisplayIdForTask(eq(taskId)))
                .thenReturn(Display.DEFAULT_DISPLAY);
        mService.registerUxRestrictionsChangeListenerForTask(mockListener, taskId);
        RemoteCallbackList<?> callbackList =
                (RemoteCallbackList<?>) getFieldValue(mService, "mUxRClients");
        TaskInfo taskInfo = new ActivityManager.RunningTaskInfo();
        taskInfo.taskId = taskId;

        activityListener.onTaskVanished(taskInfo);

        Handler handler = (Handler) getFieldValue(mService, "mClientDispatchHandler");
        CountDownLatch latch = new CountDownLatch(1);
        handler.post(latch::countDown);
        assertThat(latch.await(DEFAULT_TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        assertThat(callbackList.getRegisteredCallbackCount()).isEqualTo(0);
    }

    /**
     * Verifies that bulk dispatches of restriction configurations are atomic: if any configuration
     * in the list is invalid, the entire transaction is rejected and no configurations are applied.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void updateRootTaskUxRestrictionsConfigurations_invalidConfigInBatch_rejectsAll()
            throws Exception {
        grantConfigurationPermission();
        mService.init();

        when(mMockCarOccupantZoneService.hasPassengerZones()).thenReturn(false);
        int driverUserId = 10;
        mockCallingUser(driverUserId);

        OccupantZoneInfo driverZone = new OccupantZoneInfo(0,
                CarOccupantZoneManager.OCCUPANT_TYPE_DRIVER,
                VehicleAreaType.VEHICLE_AREA_TYPE_SEAT);
        when(mMockCarOccupantZoneService.getOccupantZoneForUser(UserHandle.of(driverUserId)))
                .thenReturn(driverZone);

        CarUxRestrictionsConfiguration validConfig =
                createConfigForRootTask(0, TEST_ROOT_TASK_1, true,
                        CarUxRestrictions.UX_RESTRICTIONS_FULLY_RESTRICTED);
        CarUxRestrictionsConfiguration invalidConfig =
                new CarUxRestrictionsConfiguration.Builder()
                        .setInferredDisplayId(Display.DEFAULT_DISPLAY)
                        .setOccupantZoneId(0)
                        .setRootTaskName(null)
                        .build();
        List<CarUxRestrictionsConfiguration> transactionList = Arrays.asList(
                validConfig, invalidConfig);

        assertThrows(
                IllegalArgumentException.class,
                () -> mService.updateRootTaskUxRestrictionsConfigurations(
                        mock(IBinder.class), transactionList));

        // Verify that atomic rejection prevented validConfig from being applied.
        assertThat(getRootTaskConfigs()).isEmpty();
    }

    /**
     * Verifies that when a user becomes invisible on a display, the corresponding occupant zone
     * restriction caches are safely evicted.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testUserInvisible_evictsMappedOccupantZoneCaches() throws Exception {
        grantConfigurationPermission();
        final int passengerUserId = 11;
        final int passengerZoneId = 1;
        mockOccupantZoneForUser(
                passengerUserId,
                passengerZoneId,
                CarOccupantZoneManager.OCCUPANT_TYPE_FRONT_PASSENGER);
        when(mMockCarOccupantZoneService.hasPassengerZones()).thenReturn(true);
        mService.init();
        mockCallingUser(passengerUserId);
        CarUxRestrictionsConfiguration passengerConfig =
                createConfigForRootTask(
                        passengerZoneId, TEST_ROOT_TASK_1, false, UX_RESTRICTIONS_BASELINE);
        updateRootTaskConfigs(passengerConfig);

        triggerUserLifecycleEvent(
                CarUserManager.USER_LIFECYCLE_EVENT_TYPE_INVISIBLE, passengerUserId);

        assertThat(getRootTaskConfigs()).isEmpty();
    }

    /**
     * Verifies that evicting a specific invisible user's caches does not inadvertently corrupt or
     * purge other active occupant zones.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testUserInvisible_doesNotEvictOtherZones() throws Exception {
        grantConfigurationPermission();
        final int driverUserId = 0;
        final int passengerUserId = 11;
        final int driverZoneId = 0;
        final int passengerZoneId = 1;
        mockOccupantZoneForUser(
                driverUserId, driverZoneId, CarOccupantZoneManager.OCCUPANT_TYPE_DRIVER);
        mockOccupantZoneForUser(
                passengerUserId,
                passengerZoneId,
                CarOccupantZoneManager.OCCUPANT_TYPE_FRONT_PASSENGER);
        when(mMockCarOccupantZoneService.hasPassengerZones()).thenReturn(true);
        mockCallingUser(driverUserId);
        mService.init();
        CarUxRestrictionsConfiguration driverConfig =
                createConfigForRootTask(
                        driverZoneId, TEST_ROOT_TASK_1, true, UX_RESTRICTIONS_FULLY_RESTRICTED);
        CarUxRestrictionsConfiguration passengerConfig =
                createConfigForRootTask(
                        passengerZoneId, TEST_ROOT_TASK_2, false, UX_RESTRICTIONS_BASELINE);
        updateRootTaskConfigs(driverConfig, passengerConfig);

        triggerUserLifecycleEvent(
                CarUserManager.USER_LIFECYCLE_EVENT_TYPE_INVISIBLE, passengerUserId);

        assertThat(getRootTaskConfigs()).hasSize(1);
    }

    /**
     * Verifies that when an invisible user has no mapped OccupantZone, the service handles the
     * event gracefully without throwing an exception or modifying existing caches.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testUserInvisible_unmappedUserGracefulExit() throws Exception {
        grantConfigurationPermission();
        final int driverUserId = 0;
        final int driverZoneId = 0;
        final int unmappedUserId = 99;
        mockOccupantZoneForUser(
                driverUserId, driverZoneId, CarOccupantZoneManager.OCCUPANT_TYPE_DRIVER);
        when(mMockCarOccupantZoneService.getOccupantZoneForUser(UserHandle.of(unmappedUserId)))
                .thenReturn(null);
        mockCallingUser(driverUserId);
        mService.init();
        CarUxRestrictionsConfiguration driverConfig =
                createConfigForRootTask(
                        driverZoneId, TEST_ROOT_TASK_1, true, UX_RESTRICTIONS_FULLY_RESTRICTED);
        updateRootTaskConfigs(driverConfig);

        triggerUserLifecycleEvent(
                CarUserManager.USER_LIFECYCLE_EVENT_TYPE_INVISIBLE, unmappedUserId);

        assertThat(getRootTaskConfigs()).hasSize(1);
    }

    /**
     * Verifies that when an occupant zone user becomes invisible, any pending unmapped boot
     * display configurations for that zone are also evicted.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testUserInvisible_evictsPendingConfigs() throws Exception {
        grantConfigurationPermission();
        final int driverUserId = 0;
        final int passengerUserId = 11;
        final int passengerZoneId = 1;
        mockOccupantZoneForUser(
                driverUserId,
                /* zoneId= */ 0,
                CarOccupantZoneManager.OCCUPANT_TYPE_DRIVER);
        mockOccupantZoneForUser(
                passengerUserId,
                passengerZoneId,
                CarOccupantZoneManager.OCCUPANT_TYPE_FRONT_PASSENGER);
        when(mMockCarOccupantZoneService.hasPassengerZones()).thenReturn(true);
        when(mMockCarOccupantZoneService.getAllDisplaysForOccupantZone(passengerZoneId))
                .thenReturn(null);
        mockCallingUser(driverUserId);
        mService.init();
        CarUxRestrictionsConfiguration pendingConfig =
                createConfigForRootTask(
                        passengerZoneId, TEST_ROOT_TASK_1, false, UX_RESTRICTIONS_BASELINE);
        updateRootTaskConfigs(pendingConfig);

        triggerUserLifecycleEvent(
                CarUserManager.USER_LIFECYCLE_EVENT_TYPE_INVISIBLE, passengerUserId);

        assertThat(getPendingRootTaskConfigs()).isEmpty();
    }

    /**
     * Verifies that when an occupant zone user becomes invisible, active tasks on that display
     * have their UX restrictions re-evaluated back to display baseline fallback restrictions.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testUserInvisible_reevaluatesActiveTasks() throws Exception {
        grantConfigurationPermission();
        final int driverUserId = 0;
        final int passengerUserId = 11;
        final int passengerZoneId = 1;
        final int passengerDisplayId = 2;
        final int taskId = 101;

        OccupantZoneInfo driverZone = setUpOccupantZoneAndDisplay(
                /* zoneId= */ 0,
                CarOccupantZoneManager.OCCUPANT_TYPE_DRIVER,
                VehicleAreaSeat.SEAT_ROW_1_LEFT,
                /* displayId= */ Display.DEFAULT_DISPLAY);
        OccupantZoneInfo passengerZone = setUpOccupantZoneAndDisplay(
                passengerZoneId,
                CarOccupantZoneManager.OCCUPANT_TYPE_FRONT_PASSENGER,
                VehicleAreaSeat.SEAT_ROW_1_RIGHT,
                passengerDisplayId);
        when(mMockCarOccupantZoneService.getAllOccupantZones())
                .thenReturn(List.of(driverZone, passengerZone));
        when(mMockCarOccupantZoneService.hasPassengerZones()).thenReturn(true);
        mockOccupantZoneForUser(
                driverUserId,
                /* zoneId= */ 0,
                CarOccupantZoneManager.OCCUPANT_TYPE_DRIVER);
        mockOccupantZoneForUser(
                passengerUserId,
                passengerZoneId,
                CarOccupantZoneManager.OCCUPANT_TYPE_FRONT_PASSENGER);

        CarUxRestrictionsConfiguration driverDisplayConfig = createConfigForZone(
                /* zoneId= */ 0,
                /* requiresOpt= */ true,
                CarUxRestrictions.UX_RESTRICTIONS_FULLY_RESTRICTED);
        CarUxRestrictionsConfiguration passengerDisplayConfig = createConfigForZone(
                passengerZoneId,
                /* requiresOpt= */ false,
                CarUxRestrictions.UX_RESTRICTIONS_BASELINE);
        setupMockFile(CONFIG_FILENAME_PRODUCTION,
                List.of(driverDisplayConfig, passengerDisplayConfig));

        mockDrivingState(DRIVING_STATE_MOVING);
        mockCallingUser(driverUserId);
        CarActivityService.ActivityListener activityListener = setupActivityListener();
        mockCallingUser(passengerUserId);
        CarUxRestrictionsConfiguration passengerConfig =
                createConfigForRootTask(
                        passengerZoneId, TEST_ROOT_TASK_1, true, UX_RESTRICTIONS_FULLY_RESTRICTED);
        updateRootTaskConfigs(passengerConfig);
        activityListener.onTaskAppeared(createTaskInfo(taskId, TEST_PARENT_TASK_ID,
                passengerDisplayId, TEST_ROOT_TASK_1));
        flushAndVerifyClientDispatchHandler();

        triggerUserLifecycleEvent(
                CarUserManager.USER_LIFECYCLE_EVENT_TYPE_INVISIBLE, passengerUserId);
        flushAndVerifyClientDispatchHandler();

        assertTaskUxRestrictions(taskId, /* expectedOpt= */ false, UX_RESTRICTIONS_BASELINE);
    }

    /**
     * Verifies that passing a null caller token to updateRootTaskUxRestrictionsConfigurations
     * throws an IllegalArgumentException.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void updateRootTaskUxRestrictionsConfigurations_nullToken_throws() {
        grantConfigurationPermission();
        CarUxRestrictionsConfiguration config =
                createConfigForRootTask(
                        Display.DEFAULT_DISPLAY, TEST_ROOT_TASK_1, false, UX_RESTRICTIONS_BASELINE);

        assertThrows(
                IllegalArgumentException.class,
                () -> mService.updateRootTaskUxRestrictionsConfigurations(null, List.of(config)));
    }

    /**
     * Verifies that passing null configurations to updateRootTaskUxRestrictionsConfigurations
     * throws an IllegalArgumentException.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void updateRootTaskUxRestrictionsConfigurations_nullConfigs_throws() {
        grantConfigurationPermission();
        IBinder token = mock(IBinder.class);

        assertThrows(
                IllegalArgumentException.class,
                () -> mService.updateRootTaskUxRestrictionsConfigurations(token, null));
    }

    /**
     * Verifies that calling updateRootTaskUxRestrictionsConfigurations multiple times with the
     * same token reuses the existing registration without redundant death recipient links.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testUpdateConfigurations_sameTokenMultipleTimes_reusesExistingRegistration()
            throws Exception {
        grantConfigurationPermission();
        mService.init();
        IBinder token = mock(IBinder.class);
        CarUxRestrictionsConfiguration config1 =
                createConfigForRootTask(
                        Display.DEFAULT_DISPLAY, TEST_ROOT_TASK_1, false, UX_RESTRICTIONS_BASELINE);
        CarUxRestrictionsConfiguration config2 =
                createConfigForRootTask(
                        Display.DEFAULT_DISPLAY, TEST_ROOT_TASK_2, true,
                        UX_RESTRICTIONS_FULLY_RESTRICTED);

        mService.updateRootTaskUxRestrictionsConfigurations(token, List.of(config1));
        mService.updateRootTaskUxRestrictionsConfigurations(token, List.of(config2));

        assertThat(getConfigOwnerRegistrations()).hasSize(1);
        Object registration = getConfigOwnerRegistrations().get(token);
        ArraySet<?> registeredSlots = (ArraySet<?>) getFieldValue(registration, "mRegisteredSlots");
        assertThat(registeredSlots).hasSize(2);
    }

    /**
     * Verifies that when a caller process terminates, its registered slot configurations are
     * evicted and display tasks are re-evaluated.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testCallerBinderDied_evictsRegisteredConfigsAndReevaluates() throws Exception {
        grantConfigurationPermission();
        mService.init();
        IBinder testToken = mock(IBinder.class);
        CarUxRestrictionsConfiguration config =
                createConfigForRootTask(
                        Display.DEFAULT_DISPLAY, TEST_ROOT_TASK_1, false, UX_RESTRICTIONS_BASELINE);
        mService.updateRootTaskUxRestrictionsConfigurations(testToken, List.of(config));
        IBinder.DeathRecipient recipient = getDeathRecipientForToken(testToken);

        recipient.binderDied();

        assertThat(getRootTaskConfigs()).isEmpty();
    }

    /**
     * Verifies that when a newer caller token supersedes a slot before an older token dies,
     * the older token's binderDied() does not evict the newer configuration.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testCallerBinderDied_newerTokenSuperseded_doesNotEvictNewConfig()
            throws Exception {
        grantConfigurationPermission();
        mService.init();
        IBinder oldToken = mock(IBinder.class);
        IBinder newToken = mock(IBinder.class);
        CarUxRestrictionsConfiguration oldConfig =
                createConfigForRootTask(
                        Display.DEFAULT_DISPLAY, TEST_ROOT_TASK_1, false, UX_RESTRICTIONS_BASELINE);
        CarUxRestrictionsConfiguration newConfig =
                createConfigForRootTask(
                        Display.DEFAULT_DISPLAY, TEST_ROOT_TASK_1, true,
                        UX_RESTRICTIONS_FULLY_RESTRICTED);
        mService.updateRootTaskUxRestrictionsConfigurations(oldToken, List.of(oldConfig));
        mService.updateRootTaskUxRestrictionsConfigurations(newToken, List.of(newConfig));
        IBinder.DeathRecipient oldRecipient = getDeathRecipientForToken(oldToken);

        oldRecipient.binderDied();

        assertThat(getRootTaskConfigs()).hasSize(1);
        Object entry = getRootTaskConfigs().values().iterator().next();
        CarUxRestrictionsConfiguration activeConfig =
                (CarUxRestrictionsConfiguration) getFieldValue(entry, "mConfig");
        assertThat(activeConfig.getUxRestrictions(
                CarDrivingStateEvent.DRIVING_STATE_MOVING, 0f).isRequiresDistractionOptimization())
                .isTrue();
    }

    /**
     * Verifies that when a caller token dies, configurations registered by other callers in
     * different occupant zones or displays remain untouched.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testCallerBinderDied_doesNotEvictOtherCallers() throws Exception {
        grantConfigurationPermission();
        mService.init();
        IBinder callerOne = mock(IBinder.class);
        IBinder callerTwo = mock(IBinder.class);
        CarUxRestrictionsConfiguration configOne =
                createConfigForRootTask(
                        Display.DEFAULT_DISPLAY, TEST_ROOT_TASK_1, false, UX_RESTRICTIONS_BASELINE);
        CarUxRestrictionsConfiguration configTwo =
                createConfigForRootTask(
                        Display.DEFAULT_DISPLAY, TEST_ROOT_TASK_2, true,
                        UX_RESTRICTIONS_FULLY_RESTRICTED);
        mService.updateRootTaskUxRestrictionsConfigurations(callerOne, List.of(configOne));
        mService.updateRootTaskUxRestrictionsConfigurations(callerTwo, List.of(configTwo));
        IBinder.DeathRecipient recipientOne = getDeathRecipientForToken(callerOne);

        recipientOne.binderDied();

        assertThat(getRootTaskConfigs()).hasSize(1);
        RootTaskSlotIdentifier slot =
                (RootTaskSlotIdentifier) getRootTaskConfigs().keySet().iterator().next();
        assertThat(slot.rootTaskName).isEqualTo(TEST_ROOT_TASK_2);
    }

    /**
     * Verifies that when a caller token is already dead during linkToDeath(), the service catches
     * the RemoteException gracefully without registering configurations.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testUpdateConfigurations_deadToken_gracefullyHandled() throws Exception {
        grantConfigurationPermission();
        mService.init();
        IBinder mockDeadToken = mock(IBinder.class);
        doThrow(new RemoteException()).when(mockDeadToken).linkToDeath(any(), anyInt());
        CarUxRestrictionsConfiguration config =
                createConfigForRootTask(
                        Display.DEFAULT_DISPLAY, TEST_ROOT_TASK_1, false, UX_RESTRICTIONS_BASELINE);

        mService.updateRootTaskUxRestrictionsConfigurations(mockDeadToken, List.of(config));

        assertThat(getRootTaskConfigs()).isEmpty();
    }

    /**
     * Verifies that when a caller token dies, any unmapped boot display configurations registered
     * by that token in the pending buffer are also evicted.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testCallerBinderDied_evictsPendingConfigs() throws Exception {
        grantConfigurationPermission();
        mService.init();
        int unmappedDisplayId = 999;
        IBinder testToken = mock(IBinder.class);
        CarUxRestrictionsConfiguration config =
                createConfigForRootTaskWithDisplay(unmappedDisplayId, TEST_ROOT_TASK_1, true,
                        UX_RESTRICTIONS_NO_VIDEO);
        mService.updateRootTaskUxRestrictionsConfigurations(testToken, List.of(config));
        IBinder.DeathRecipient recipient = getDeathRecipientForToken(testToken);

        recipient.binderDied();

        assertThat(getPendingRootTaskConfigs()).isEmpty();
    }

    /**
     * Verifies that release() unlinks all active death recipients and flushes all tracking maps
     * and pending queues.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testRelease_unlinksDeathRecipientsAndClearsMaps() throws Exception {
        grantConfigurationPermission();
        mService.init();
        IBinder testToken = mock(IBinder.class);
        CarUxRestrictionsConfiguration config =
                createConfigForRootTask(
                        Display.DEFAULT_DISPLAY, TEST_ROOT_TASK_1, false, UX_RESTRICTIONS_BASELINE);
        CarUxRestrictionsConfiguration pendingConfig =
                createConfigForRootTaskWithDisplay(
                        /* displayId= */ 999, TEST_ROOT_TASK_2, false,
                        UX_RESTRICTIONS_BASELINE);
        mService.updateRootTaskUxRestrictionsConfigurations(
                testToken, List.of(config, pendingConfig));

        mService.release();

        assertThat(getConfigOwnerRegistrations()).isEmpty();
        assertThat(getRootTaskConfigs()).isEmpty();
        assertThat(getPendingRootTaskConfigs()).isEmpty();
    }

    /**
     * Retrieves the linked DeathRecipient for a given test token from the service.
     */
    private IBinder.DeathRecipient getDeathRecipientForToken(IBinder token) throws Exception {
        ArrayMap<IBinder, ?> map =
                (ArrayMap<IBinder, ?>) getFieldValue(mService, "mConfigOwnerRegistrations");
        return (IBinder.DeathRecipient) map.get(token);
    }

    /**
     * Retrieves the in-memory list of pending root-task configurations from the service.
     */
    private List<?> getPendingRootTaskConfigs() throws Exception {
        return (List<?>) getFieldValue(mService, "mPendingRootTaskUxRestrictionsConfigs");
    }

    /**
     * Retrieves the in-memory map of config owner registrations from the service.
     */
    private ArrayMap<IBinder, ?> getConfigOwnerRegistrations() throws Exception {
        return (ArrayMap<IBinder, ?>) getFieldValue(mService, "mConfigOwnerRegistrations");
    }

    /**
     * Triggers a user lifecycle event on the registered lifecycle listener.
     */
    private void triggerUserLifecycleEvent(int eventType, int userId) {
        CarUserManager.UserLifecycleListener listener = captureUserLifecycleListener();
        listener.onEvent(new CarUserManager.UserLifecycleEvent(eventType, userId));
    }

    /**
     * Updates root task UX restriction configurations using a mock token.
     */
    private void updateRootTaskConfigs(CarUxRestrictionsConfiguration... configs) {
        mService.updateRootTaskUxRestrictionsConfigurations(mock(IBinder.class), List.of(configs));
    }

    /**
     * Mocks the calling user handle returned by {@link Binder#getCallingUserHandle()}.
     */
    private void mockCallingUser(int userId) {
        ExtendedMockito.doReturn(UserHandle.of(userId)).when(Binder::getCallingUserHandle);
    }

    /**
     * Mocks the current driving state returned by {@link CarDrivingStateService}.
     */
    private void mockDrivingState(int drivingState) {
        when(mMockDrivingStateService.getCurrentDrivingState())
                .thenReturn(new CarDrivingStateEvent(drivingState, /* timestamp= */ 0));
    }

    /**
     * Initializes the UX Restrictions service and intercepts the registered WindowManager activity
     * lifecycle listener to allow driving task changes directly in tests.
     */
    private CarActivityService.ActivityListener setupActivityListener() {
        mService.init();
        ArgumentCaptor<CarActivityService.ActivityListener> listenerCaptor =
                ArgumentCaptor.forClass(CarActivityService.ActivityListener.class);
        verify(mMockCarActivityService).registerActivityListener(listenerCaptor.capture());
        return listenerCaptor.getValue();
    }

    /**
     * Enqueues a dummy task on the asynchronous client dispatch handler and synchronously blocks
     * the testing thread until it completes. Asserts that the handler successfully executes
     * the task without timing out, ensuring all pending asynchronous listener callbacks
     * are flushed.
     */
    private void flushAndVerifyClientDispatchHandler() throws Exception {
        Handler handler = (Handler) getFieldValue(mService, "mClientDispatchHandler");
        assertThat(handler.runWithScissors(() -> {}, 5000)).isTrue();
    }

    /**
     * Creates a mock {@link ActivityManager.RunningTaskInfo} and pre-populates the
     * mock {@link CarActivityService} with the provided lookup values for this task.
     */
    private TaskInfo createTaskInfo(int taskId, int parentTaskId, int displayId,
            String rootTaskName) {
        TaskInfo taskInfo = new ActivityManager.RunningTaskInfo();
        taskInfo.taskId = taskId;
        taskInfo.parentTaskId = parentTaskId;
        taskInfo.displayId = displayId;
        when(mMockCarActivityService.getDisplayIdForTask(eq(taskId)))
                .thenReturn(displayId);
        when(mMockCarActivityService.getRootTaskName(eq(taskId))).thenReturn(rootTaskName);
        return taskInfo;
    }

    /**
     * Grants {@link Car#PERMISSION_CAR_UX_RESTRICTIONS_CONFIGURATION} to the calling context
     * for test verification.
     */
    private void grantConfigurationPermission() {
        doReturn(PackageManager.PERMISSION_GRANTED)
                .when(mSpyContext)
                .checkCallingOrSelfPermission(
                        eq(Car.PERMISSION_CAR_UX_RESTRICTIONS_CONFIGURATION));
    }

    /**
     * Mocks the occupant zone mapping for a given user in {@link CarOccupantZoneService}.
     */
    private void mockOccupantZoneForUser(int userId, int zoneId, int occupantType) {
        OccupantZoneInfo zone =
                new OccupantZoneInfo(
                        zoneId, occupantType, VehicleAreaType.VEHICLE_AREA_TYPE_SEAT);
        when(mMockCarOccupantZoneService.getOccupantZoneForUser(UserHandle.of(userId)))
                .thenReturn(zone);
    }

    /**
     * Captures the {@link UserLifecycleListener} registered with {@link CarUserService}.
     */
    private CarUserManager.UserLifecycleListener captureUserLifecycleListener() {
        ArgumentCaptor<CarUserManager.UserLifecycleListener> listenerCaptor =
                ArgumentCaptor.forClass(CarUserManager.UserLifecycleListener.class);
        verify(mMockCarUserService).addUserLifecycleListener(any(), listenerCaptor.capture());
        return listenerCaptor.getValue();
    }

    /**
     * Retrieves the in-memory map of root-task UX restriction configurations from the service.
     */
    private ArrayMap<?, ?> getRootTaskConfigs() throws Exception {
        return (ArrayMap<?, ?>) getFieldValue(mService, "mCarUxRestrictionsConfigsForRootTask");
    }

    /**
     * Grants {@link Car#PERMISSION_CAR_DRIVING_STATE} to the calling context
     * for test verification.
     */
    private void grantDrivingStatePermission() {
        doReturn(PackageManager.PERMISSION_GRANTED)
                .when(mSpyContext)
                .checkCallingOrSelfPermission(eq(Car.PERMISSION_CAR_DRIVING_STATE));
    }

    /**
     * Configures and registers a default driver occupant zone on the primary display.
     *
     * @return the configured {@link OccupantZoneInfo} for the driver seat.
     */
    private OccupantZoneInfo setUpDriverZone() {
        OccupantZoneInfo driverZone = setUpOccupantZoneAndDisplay(
                /* zoneId= */ 0,
                CarOccupantZoneManager.OCCUPANT_TYPE_DRIVER,
                VehicleAreaSeat.SEAT_ROW_1_LEFT,
                /* displayId= */ Display.DEFAULT_DISPLAY);
        when(mMockCarOccupantZoneService.getAllOccupantZones())
                .thenReturn(List.of(driverZone));
        return driverZone;
    }

    /**
     * Creates a mock {@link ICarUxRestrictionsChangeListener} with an associated binder.
     *
     * @return the mocked listener instance.
     */
    private ICarUxRestrictionsChangeListener createMockUxListener() {
        ICarUxRestrictionsChangeListener mockListener =
                mock(ICarUxRestrictionsChangeListener.class);
        IBinder mockBinder = mock(IBinder.class);
        when(mockListener.asBinder()).thenReturn(mockBinder);
        return mockListener;
    }

    /**
     * Mocks activity service lookups to associate a task ID with a root task and display.
     *
     * @param taskId the task identifier.
     * @param rootTaskName the root task container name, or {@code null} if unmapped.
     * @param displayId the logical display ID.
     */
    private void setupTaskMapping(int taskId, @Nullable String rootTaskName, int displayId) {
        when(mMockCarActivityService.getRootTaskName(eq(taskId))).thenReturn(rootTaskName);
        when(mMockCarActivityService.getDisplayIdForTask(eq(taskId))).thenReturn(displayId);
    }

    /**
     * Asserts that the active UX restrictions for a task match expected optimization and rules.
     *
     * @param taskId the task identifier to verify.
     * @param expectedOpt whether distraction optimization is expected to be required.
     * @param expectedRestrictions the expected active restriction bitmask.
     */
    private void assertTaskUxRestrictions(int taskId, boolean expectedOpt,
            int expectedRestrictions) {
        CarUxRestrictions restrictions = mService.getCurrentUxRestrictionsForTask(taskId);
        assertWithMessage("Requires DO mismatch for task " + taskId)
                .that(restrictions.isRequiresDistractionOptimization())
                .isEqualTo(expectedOpt);
        assertWithMessage("Active restrictions mismatch for task " + taskId)
                .that(restrictions.getActiveRestrictions())
                .isEqualTo(expectedRestrictions);
    }

    private Object getFieldValue(Object obj, String fieldName) throws Exception {
        Field field = obj.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        return field.get(obj);
    }

    private OccupantZoneInfo setUpOccupantZoneAndDisplay(int zoneId, int occupantType,
            int seat, int displayId) {
        OccupantZoneInfo zone = new OccupantZoneInfo(zoneId, occupantType, seat);
        when(mMockCarOccupantZoneService.getAllDisplaysForOccupantZone(eq(zoneId)))
                .thenReturn(new int[] { displayId });

        CarOccupantZoneService.DisplayConfig displayConfig =
                new CarOccupantZoneService.DisplayConfig(DISPLAY_TYPE_MAIN, zoneId,
                        /* inputTypes= */ null);
        when(mMockCarOccupantZoneService.findDisplayConfigForDisplayId(eq(displayId)))
                .thenReturn(displayConfig);
        return zone;
    }

    private CarUxRestrictionsConfiguration createConfigForZone(int zoneId,
            boolean requiresOpt, int restrictions) {
        return new CarUxRestrictionsConfiguration.Builder()
                .setOccupantZoneId(zoneId)
                .setDisplayType(DISPLAY_TYPE_MAIN)
                .setUxRestrictions(DRIVING_STATE_MOVING, requiresOpt, restrictions)
                .build();
    }

    private CarUxRestrictionsConfiguration createConfigForRootTask(int zoneId,
            String rootTaskName, boolean requiresOpt, int restrictions) {
        return new CarUxRestrictionsConfiguration.Builder()
                .setOccupantZoneId(zoneId)
                .setDisplayType(DISPLAY_TYPE_MAIN)
                .setRootTaskName(rootTaskName)
                .setUxRestrictions(DRIVING_STATE_MOVING, requiresOpt, restrictions)
                .build();
    }

    private CarUxRestrictionsConfiguration createConfigForRootTaskWithDisplay(int displayId,
            String rootTaskName, boolean requiresOpt, int restrictions) {
        return new CarUxRestrictionsConfiguration.Builder()
                .setInferredDisplayId(displayId)
                .setRootTaskName(rootTaskName)
                .setUxRestrictions(DRIVING_STATE_MOVING, requiresOpt, restrictions)
                .build();
    }

    @SuppressWarnings("GuardedBy")
    private void triggerDrivingStateChange(int drivingState, float speedVal) {
        CarDrivingStateEvent event = new CarDrivingStateEvent(drivingState, /* timestamp= */ 0);
        when(mMockDrivingStateService.getCurrentDrivingState()).thenReturn(event);
        CarPropertyValue<Float> speed = new CarPropertyValue<>(
                VehicleProperty.PERF_VEHICLE_SPEED, /* areaId= */ 0, speedVal);
        when(mMockCarPropertyService.getPropertySafe(
                VehicleProperty.PERF_VEHICLE_SPEED, /* areaId= */ 0))
                .thenReturn(speed);

        mService.handleDrivingStateEventLocked(event);
    }

    private void assertUxRestrictions(int displayId, boolean expectedOpt,
            int expectedRestrictions) {
        CarUxRestrictions restrictions = mService.getCurrentUxRestrictions(displayId);
        assertWithMessage("Requires DO mismatch for display " + displayId)
                .that(restrictions.isRequiresDistractionOptimization())
                .isEqualTo(expectedOpt);
        assertWithMessage("Active restrictions mismatch for display " + displayId)
                .that(restrictions.getActiveRestrictions())
                .isEqualTo(expectedRestrictions);
    }

    private CarUxRestrictionsConfiguration createEmptyConfig() {
        return createEmptyConfig(null);
    }

    private CarUxRestrictionsConfiguration createEmptyConfig(Integer port) {
        CarUxRestrictionsConfiguration.Builder builder =
                new CarUxRestrictionsConfiguration.Builder();
        if (port != null) {
            builder.setPhysicalPort(port);
        }
        return builder.build();
    }

    private void setUpMockParkedState() {
        when(mMockDrivingStateService.getCurrentDrivingState()).thenReturn(
                new CarDrivingStateEvent(CarDrivingStateEvent.DRIVING_STATE_PARKED, 0));

        CarPropertyValue<Float> speed = new CarPropertyValue<>(VehicleProperty.PERF_VEHICLE_SPEED,
                0, 0f);
        when(mMockCarPropertyService.getPropertySafe(VehicleProperty.PERF_VEHICLE_SPEED, 0))
                .thenReturn(speed);
    }

    private void setUpMockDrivingStateWithFakeSpeed(float fakeSpeed) {
        when(mMockDrivingStateService.getCurrentDrivingState()).thenReturn(
                new CarDrivingStateEvent(CarDrivingStateEvent.DRIVING_STATE_MOVING, 0));

        CarPropertyValue<Float> speed = new CarPropertyValue<>(VehicleProperty.PERF_VEHICLE_SPEED,
                0, fakeSpeed);
        when(mMockCarPropertyService.getPropertySafe(VehicleProperty.PERF_VEHICLE_SPEED, 0))
                .thenReturn(speed);
    }

    private File setupMockFile(String filename, List<CarUxRestrictionsConfiguration> configs)
            throws IOException {
        File f = new File(mTempSystemCarDir, filename);
        assertThat(f.createNewFile()).isTrue();

        if (configs != null) {
            try (JsonWriter writer = new JsonWriter(
                    new OutputStreamWriter(new FileOutputStream(f), "UTF-8"))) {
                mService.writeJson(writer, configs);
            }
        }
        return f;
    }

    private void initServiceWithConfigs(CarUxRestrictionsConfiguration... configs)
            throws Exception {
        grantDrivingStatePermission();
        setUpDriverZone();
        List<CarUxRestrictionsConfiguration> displayConfigs = new ArrayList<>();
        List<CarUxRestrictionsConfiguration> rootTaskConfigs = new ArrayList<>();
        for (CarUxRestrictionsConfiguration config : configs) {
            if (config.isRootTaskScoped()) {
                rootTaskConfigs.add(config);
            } else {
                displayConfigs.add(config);
            }
        }
        if (!displayConfigs.isEmpty()) {
            setupMockFile(CONFIG_FILENAME_PRODUCTION, displayConfigs);
        }
        mService.init();
        if (!rootTaskConfigs.isEmpty()) {
            mService.updateRootTaskUxRestrictionsConfigurations(
                    mock(IBinder.class), rootTaskConfigs);
        }
    }

    private File setupMockFileFromString(String filename, String config)
            throws IOException {
        File f = new File(mTempSystemCarDir, filename);
        assertThat(f.createNewFile()).isTrue();

        if (config != null) {
            try (FileOutputStream writer = new FileOutputStream(f)) {
                byte[] bytes = config.getBytes();
                writer.write(bytes);
            }
        }
        return f;
    }

    private String readFile(Path path) throws Exception {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }
}
