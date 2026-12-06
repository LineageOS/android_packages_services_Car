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

package android.car.widget.remotecompose.support;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import android.car.Car;
import android.car.VehicleAreaDoor;
import android.car.VehicleAreaSeat;
import android.car.VehicleAreaType;
import android.car.VehicleAreaWheel;
import android.car.VehicleAreaWindow;
import android.car.VehiclePropertyIds;
import android.car.builtin.remotecompose.CarRemoteComposeDocumentBridge;
import android.car.hardware.CarPropertyConfig;
import android.car.hardware.CarPropertyValue;
import android.car.hardware.property.CarPropertyManager;
import android.car.hardware.property.Subscription;
import android.content.Context;
import android.content.pm.PackageManager;
import android.view.View;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;
import java.util.concurrent.Executor;

@RunWith(JUnit4.class)
public class CarPropertySupportTest {

    @Mock
    private Context mMockContext;
    @Mock
    private PackageManager mMockPackageManager;
    @Mock
    private CarPropertyManager mMockCarPropertyManager;
    @Mock
    private CarRemoteComposeDocumentBridge mMockBridge;
    @Mock
    private Car mMockCar;

    private CarPropertySupport mSupport;
    private CarPropertyManager.CarPropertyEventCallback mRegisteredCallback;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);

        when(mMockContext.getPackageManager()).thenReturn(mMockPackageManager);
        when(mMockContext.getApplicationContext()).thenReturn(mMockContext);
        when(mMockContext.getMainExecutor()).thenReturn(Runnable::run);
        when(mMockCar.getCarManager(Car.PROPERTY_SERVICE)).thenReturn(mMockCarPropertyManager);
        when(mMockContext.checkSelfPermission(any(String.class)))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        when(mMockPackageManager.checkPermission(any(String.class), any(String.class)))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        doAnswer(invocation -> {
            mRegisteredCallback = invocation.getArgument(2);
            return true;
        }).when(mMockCarPropertyManager).subscribePropertyEvents(any(), any(), any());

        // Natively respect the NonNull interface contracts by defaulting to empty arrays
        when(mMockBridge.getNamedFloats()).thenReturn(new String[0]);
        when(mMockBridge.getNamedInts()).thenReturn(new String[0]);
        when(mMockBridge.getNamedLongs()).thenReturn(new String[0]);
        when(mMockBridge.getNamedStrings()).thenReturn(new String[0]);
        when(mMockBridge.getNamedColors()).thenReturn(new String[0]);

        when(mMockCarPropertyManager.getIntProperty(VehiclePropertyIds.INFO_DRIVER_SEAT, 0))
                .thenReturn(VehicleAreaSeat.SEAT_ROW_1_LEFT);

        when(mMockCarPropertyManager.getReadPermission(VehiclePropertyIds.EV_BATTERY_LEVEL))
                .thenReturn(Car.PERMISSION_ENERGY);
        when(mMockCarPropertyManager.getReadPermission(VehiclePropertyIds.FUEL_LEVEL))
                .thenReturn(Car.PERMISSION_ENERGY);
        when(mMockCarPropertyManager.getReadPermission(VehiclePropertyIds.RANGE_REMAINING))
                .thenReturn("(" + Car.PERMISSION_ENERGY + " || "
                        + Car.PERMISSION_ADJUST_RANGE_REMAINING + ")");
        when(mMockCarPropertyManager.getReadPermission(
                VehiclePropertyIds.PERF_VEHICLE_SPEED_DISPLAY))
                .thenReturn(Car.PERMISSION_SPEED);
        when(mMockCarPropertyManager.getReadPermission(VehiclePropertyIds.PERF_VEHICLE_SPEED))
                .thenReturn(Car.PERMISSION_SPEED);
        when(mMockCarPropertyManager.getReadPermission(VehiclePropertyIds.CURRENT_GEAR))
                .thenReturn(Car.PERMISSION_POWERTRAIN);
        when(mMockCarPropertyManager.getReadPermission(VehiclePropertyIds.GEAR_SELECTION))
                .thenReturn(Car.PERMISSION_POWERTRAIN);
        when(mMockCarPropertyManager.getReadPermission(VehiclePropertyIds.EV_CHARGE_TIME_REMAINING))
                .thenReturn(Car.PERMISSION_ENERGY);
        when(mMockCarPropertyManager.getReadPermission(VehiclePropertyIds.HVAC_TEMPERATURE_SET))
                .thenReturn(Car.PERMISSION_CONTROL_CAR_CLIMATE);
        when(mMockCarPropertyManager.getReadPermission(VehiclePropertyIds.HVAC_AC_ON))
                .thenReturn(Car.PERMISSION_CONTROL_CAR_CLIMATE);
        when(mMockCarPropertyManager.getReadPermission(VehiclePropertyIds.HVAC_AUTO_ON))
                .thenReturn(Car.PERMISSION_CONTROL_CAR_CLIMATE);
        when(mMockCarPropertyManager.getReadPermission(VehiclePropertyIds.HVAC_POWER_ON))
                .thenReturn(Car.PERMISSION_CONTROL_CAR_CLIMATE);
        when(mMockCarPropertyManager.getReadPermission(VehiclePropertyIds.ENV_OUTSIDE_TEMPERATURE))
                .thenReturn(Car.PERMISSION_EXTERIOR_ENVIRONMENT);
        when(mMockCarPropertyManager.getReadPermission(VehiclePropertyIds.DOOR_LOCK))
                .thenReturn(Car.PERMISSION_CONTROL_CAR_DOORS);
        when(mMockCarPropertyManager.getReadPermission(VehiclePropertyIds.CRUISE_CONTROL_ENABLED))
                .thenReturn(Car.PERMISSION_READ_ADAS_SETTINGS);

        when(mMockCarPropertyManager.generateGetPropertyRequest(anyInt(), anyInt()))
                .thenAnswer(inv -> {
                    int propId = inv.getArgument(0);
                    int areaId = inv.getArgument(1);
                    CarPropertyManager.GetPropertyRequest req =
                            mock(CarPropertyManager.GetPropertyRequest.class);
                    when(req.getPropertyId()).thenReturn(propId);
                    when(req.getAreaId()).thenReturn(areaId);
                    return req;
                });

        mSupport = new CarPropertySupport(mMockCar, mMockCarPropertyManager, "com.mock.provider");
    }

    @After
    public void tearDown() {
        CarPropertyMapping.clearTestMappings();
    }

    private void verifyAsyncQuery(int expectedPropertyId, int expectedAreaId) {
        ArgumentCaptor<List<CarPropertyManager.GetPropertyRequest>> queryCap =
                ArgumentCaptor.forClass(List.class);
        verify(mMockCarPropertyManager).getPropertiesAsync(
                queryCap.capture(), anyLong(), any(), any(), any());
        List<CarPropertyManager.GetPropertyRequest> requests = queryCap.getValue();
        assertThat(requests).hasSize(1);
        assertThat(requests.get(0).getPropertyId()).isEqualTo(expectedPropertyId);
        assertThat(requests.get(0).getAreaId()).isEqualTo(expectedAreaId);
    }

    @Test
    public void onDocumentSet_registersCallback() {
        when(mMockBridge.getNamedInts()).thenReturn(new String[]{"car.vhal.current_gear"});
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[0]);
        when(mockConfig.getChangeMode())
                .thenReturn(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_ONCHANGE);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.CURRENT_GEAR))
                .thenReturn((CarPropertyConfig) mockConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        assertThat(mRegisteredCallback).isNotNull();
    }

    @Test
    public void onChangeCallback_mapsIntCorrectly() {
        when(mMockBridge.getNamedInts()).thenReturn(new String[]{"car.vhal.current_gear"});
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[0]);
        when(mockConfig.getChangeMode())
                .thenReturn(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_ONCHANGE);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.CURRENT_GEAR))
                .thenReturn((CarPropertyConfig) mockConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        CarPropertyValue<Integer> eventValue = new CarPropertyValue<>(
                VehiclePropertyIds.CURRENT_GEAR, 0, 4);

        mRegisteredCallback.onChangeEvent(eventValue);

        verify(mMockBridge).setLocalInt("car.vhal.current_gear", 4);
        verify(mMockBridge).invalidate();
    }

    @Test
    public void onChangeCallback_mapsFloatCorrectly() {
        when(mMockBridge.getNamedFloats()).thenReturn(new String[]{"car.vhal.speed"});
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[0]);
        when(mockConfig.getChangeMode())
                .thenReturn(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_CONTINUOUS);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.PERF_VEHICLE_SPEED))
                .thenReturn((CarPropertyConfig) mockConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        CarPropertyValue<Float> eventValue = new CarPropertyValue<>(
                VehiclePropertyIds.PERF_VEHICLE_SPEED, 0, 60.5f);

        mRegisteredCallback.onChangeEvent(eventValue);

        verify(mMockBridge).setLocalFloat("car.vhal.speed", 60.5f);
        verify(mMockBridge).invalidate();
    }

    @Test
    public void onChangeCallback_mapsDoubleToFloatCorrectly() {
        when(mMockBridge.getNamedFloats()).thenReturn(new String[]{"car.vhal.speed"});
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[0]);
        when(mockConfig.getChangeMode())
                .thenReturn(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_CONTINUOUS);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.PERF_VEHICLE_SPEED))
                .thenReturn((CarPropertyConfig) mockConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        CarPropertyValue<Double> eventValue = new CarPropertyValue<>(
                VehiclePropertyIds.PERF_VEHICLE_SPEED, 0, 60.5d);

        mRegisteredCallback.onChangeEvent(eventValue);

        verify(mMockBridge).setLocalFloat("car.vhal.speed", 60.5f);
        verify(mMockBridge).invalidate();
    }

    @Test
    public void onChangeCallback_mapsLongCorrectly() {
        when(mMockBridge.getNamedLongs())
                .thenReturn(new String[]{"car.vhal.ev_charge_time_remaining"});
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[0]);
        when(mockConfig.getChangeMode())
                .thenReturn(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_ONCHANGE);
        when(mMockCarPropertyManager.getCarPropertyConfig(
                VehiclePropertyIds.EV_CHARGE_TIME_REMAINING))
                .thenReturn((CarPropertyConfig) mockConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        CarPropertyValue<Long> eventValue = new CarPropertyValue<>(
                VehiclePropertyIds.EV_CHARGE_TIME_REMAINING, 0, 120L);

        mRegisteredCallback.onChangeEvent(eventValue);

        verify(mMockBridge).setLong("car.vhal.ev_charge_time_remaining", 120L);
        verify(mMockBridge, never())
                .setLocalFloat(eq("car.vhal.ev_charge_time_remaining"), anyFloat());
        verify(mMockBridge).invalidate();
    }

    @Test
    public void onChangeCallback_mapsBooleanToIntCorrectly() {
        when(mMockBridge.getNamedInts()).thenReturn(new String[]{"car.vhal.door_lock"});
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[]{VehicleAreaDoor.DOOR_ROW_1_LEFT});
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_DOOR);
        when(mockConfig.getChangeMode())
                .thenReturn(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_ONCHANGE);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.DOOR_LOCK))
                .thenReturn((CarPropertyConfig) mockConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        CarPropertyValue<Boolean> eventValue = new CarPropertyValue<>(
                VehiclePropertyIds.DOOR_LOCK, VehicleAreaDoor.DOOR_ROW_1_LEFT, true);

        mRegisteredCallback.onChangeEvent(eventValue);

        verify(mMockBridge).setLocalInt("car.vhal.door_lock", 1);
        verify(mMockBridge).invalidate();
    }

    @Test
    public void onChangeCallback_convertsLongToFloatCorrectly() {
        // Document expects a Float variable
        when(mMockBridge.getNamedFloats())
                .thenReturn(new String[]{"car.vhal.ev_charge_time_remaining"});
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[0]);
        when(mockConfig.getChangeMode())
                .thenReturn(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_ONCHANGE);
        when(mMockCarPropertyManager.getCarPropertyConfig(
                VehiclePropertyIds.EV_CHARGE_TIME_REMAINING))
                .thenReturn((CarPropertyConfig) mockConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        // VHAL returns Long
        CarPropertyValue<Long> eventValue = new CarPropertyValue<>(
                VehiclePropertyIds.EV_CHARGE_TIME_REMAINING, 0, 120L);

        mRegisteredCallback.onChangeEvent(eventValue);

        // Verify it was converted and set as Float
        verify(mMockBridge).setLocalFloat("car.vhal.ev_charge_time_remaining", 120.0f);
        verify(mMockBridge).invalidate();
    }

    @Test
    public void onChangeCallback_convertsLongToStringCorrectly() {
        // Document expects a String variable
        when(mMockBridge.getNamedStrings())
                .thenReturn(new String[]{"car.vhal.ev_charge_time_remaining"});
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[0]);
        when(mockConfig.getChangeMode())
                .thenReturn(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_ONCHANGE);
        when(mMockCarPropertyManager.getCarPropertyConfig(
                VehiclePropertyIds.EV_CHARGE_TIME_REMAINING))
                .thenReturn((CarPropertyConfig) mockConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        // VHAL returns Long
        CarPropertyValue<Long> eventValue = new CarPropertyValue<>(
                VehiclePropertyIds.EV_CHARGE_TIME_REMAINING, 0, 120L);

        mRegisteredCallback.onChangeEvent(eventValue);

        // Verify it was converted and set as String
        verify(mMockBridge).setLocalString("car.vhal.ev_charge_time_remaining", "120");
        verify(mMockBridge).invalidate();
    }

    @Test
    public void onChangeCallback_convertsFloatToStringCorrectly() {
        // Document expects a String variable
        when(mMockBridge.getNamedStrings()).thenReturn(new String[]{"car.vhal.speed"});
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[0]);
        when(mockConfig.getChangeMode())
                .thenReturn(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_CONTINUOUS);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.PERF_VEHICLE_SPEED))
                .thenReturn((CarPropertyConfig) mockConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        // VHAL returns Float
        CarPropertyValue<Float> eventValue = new CarPropertyValue<>(
                VehiclePropertyIds.PERF_VEHICLE_SPEED, 0, 60.5f);

        mRegisteredCallback.onChangeEvent(eventValue);

        // Verify it was converted and set as String
        verify(mMockBridge).setLocalString("car.vhal.speed", "60.5");
        verify(mMockBridge).invalidate();
    }

    @Test
    public void onChangeCallback_failsGracefullyOnIncompatibleType() {
        // Document expects a Float variable
        when(mMockBridge.getNamedFloats()).thenReturn(new String[]{"car.vhal.speed"});
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[0]);
        when(mockConfig.getChangeMode())
                .thenReturn(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_CONTINUOUS);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.PERF_VEHICLE_SPEED))
                .thenReturn((CarPropertyConfig) mockConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        // VHAL returns incompatible String value (which cannot be parsed as float)
        CarPropertyValue<String> eventValue = new CarPropertyValue<>(
                VehiclePropertyIds.PERF_VEHICLE_SPEED, 0, "not_a_float");

        mRegisteredCallback.onChangeEvent(eventValue);

        // Verify it did not crash, did NOT update the bridge, and did NOT invalidate
        verify(mMockBridge, never()).setLocalFloat(eq("car.vhal.speed"), anyFloat());
        verify(mMockBridge, never()).invalidate();
    }

    @Test
    public void registerProperties_subscribesWithDynamicRate() {
        when(mMockBridge.getNamedFloats()).thenReturn(new String[]{"car.vhal.speed"});
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[0]);
        when(mockConfig.getChangeMode())
                .thenReturn(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_CONTINUOUS);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.PERF_VEHICLE_SPEED))
                .thenReturn((CarPropertyConfig) mockConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        ArgumentCaptor<List<Subscription>> cap = ArgumentCaptor.forClass(List.class);

        verify(mMockCarPropertyManager).subscribePropertyEvents(cap.capture(),
                any(Executor.class), any());

        List<Subscription> subs = cap.getValue();

        assertThat(subs).hasSize(1);
        assertThat(subs.get(0).getPropertyId())
                .isEqualTo(VehiclePropertyIds.PERF_VEHICLE_SPEED);
        assertThat(subs.get(0).getUpdateRateHz())
                .isEqualTo(CarPropertyManager.SENSOR_RATE_NORMAL);
    }

    @Test
    public void registerProperties_subscribesOnChangeForToggles() {
        when(mMockBridge.getNamedInts()).thenReturn(new String[]{"car.vhal.current_gear"});
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[0]);
        when(mockConfig.getChangeMode())
                .thenReturn(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_ONCHANGE);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.CURRENT_GEAR))
                .thenReturn((CarPropertyConfig) mockConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        ArgumentCaptor<List<Subscription>> cap = ArgumentCaptor.forClass(List.class);

        verify(mMockCarPropertyManager).subscribePropertyEvents(cap.capture(),
                any(Executor.class), any());

        List<Subscription> subs = cap.getValue();

        assertThat(subs).hasSize(1);
        assertThat(subs.get(0).getPropertyId()).isEqualTo(VehiclePropertyIds.CURRENT_GEAR);
        assertThat(subs.get(0).getUpdateRateHz())
                .isEqualTo(CarPropertyManager.SENSOR_RATE_ONCHANGE);
    }

    @Test
    public void onDetachedFromWindow_unsubscribesCleanly() {
        mSupport.onDocumentSet(mMockContext, mMockBridge);

        mSupport.onDetachedFromWindow();

        verify(mMockCarPropertyManager).unsubscribePropertyEvents(any());
    }

    @Test
    public void onDetachedFromWindow_doesNotDisconnectExternalCar() {
        Car mockCar = mock(Car.class);
        CarPropertySupport support = new CarPropertySupport(
                mockCar, mMockCarPropertyManager, "com.mock.provider");
        support.onDetachedFromWindow();

        verify(mockCar, never()).disconnect();
    }


    @Test
    public void registryMapping_evBatteryLevel() {
        PropertyInfo info =
                CarPropertySupport.getPropertyInfo("car.vhal.ev_battery_level");

        assertThat(info).isNotNull();
        assertThat(info.id()).isEqualTo(VehiclePropertyIds.EV_BATTERY_LEVEL);
    }

    @Test
    public void registryMapping_fuelLevel() {
        PropertyInfo info =
                CarPropertySupport.getPropertyInfo("car.vhal.fuel_level");

        assertThat(info).isNotNull();
        assertThat(info.id()).isEqualTo(VehiclePropertyIds.FUEL_LEVEL);
    }

    @Test
    public void registryMapping_rangeRemaining() {
        PropertyInfo info =
                CarPropertySupport.getPropertyInfo("car.vhal.range_remaining");

        assertThat(info).isNotNull();
        assertThat(info.id()).isEqualTo(VehiclePropertyIds.RANGE_REMAINING);

    }

    @Test
    public void registryMapping_speedDisplay() {
        PropertyInfo info =
                CarPropertySupport.getPropertyInfo("car.vhal.speed_display");

        assertThat(info).isNotNull();
        assertThat(info.id()).isEqualTo(VehiclePropertyIds.PERF_VEHICLE_SPEED_DISPLAY);
    }

    @Test
    public void registryMapping_speed() {
        PropertyInfo info =
                CarPropertySupport.getPropertyInfo("car.vhal.speed");

        assertThat(info).isNotNull();
        assertThat(info.id()).isEqualTo(VehiclePropertyIds.PERF_VEHICLE_SPEED);
    }

    @Test
    public void registryMapping_currentGear() {
        PropertyInfo info =
                CarPropertySupport.getPropertyInfo("car.vhal.current_gear");

        assertThat(info).isNotNull();
        assertThat(info.id()).isEqualTo(VehiclePropertyIds.CURRENT_GEAR);
    }

    @Test
    public void registryMapping_gearSelection() {
        PropertyInfo info =
                CarPropertySupport.getPropertyInfo("car.vhal.gear_selection");

        assertThat(info).isNotNull();
        assertThat(info.id()).isEqualTo(VehiclePropertyIds.GEAR_SELECTION);
    }

    @Test
    public void registryMapping_evChargeTime() {
        PropertyInfo info =
                CarPropertySupport.getPropertyInfo("car.vhal.ev_charge_time_remaining");

        assertThat(info).isNotNull();
        assertThat(info.id()).isEqualTo(VehiclePropertyIds.EV_CHARGE_TIME_REMAINING);
    }

    @Test
    public void registryMapping_hvacTemperatureSet() {
        PropertyInfo info =
                CarPropertySupport.getPropertyInfo("car.vhal.hvac_temperature_set");

        assertThat(info).isNotNull();
        assertThat(info.id()).isEqualTo(VehiclePropertyIds.HVAC_TEMPERATURE_SET);
    }

    @Test
    public void registryMapping_hvacAcOn() {
        PropertyInfo info =
                CarPropertySupport.getPropertyInfo("car.vhal.hvac_ac_on");

        assertThat(info).isNotNull();
        assertThat(info.id()).isEqualTo(VehiclePropertyIds.HVAC_AC_ON);
    }

    @Test
    public void registryMapping_hvacAutoOn() {
        PropertyInfo info =
                CarPropertySupport.getPropertyInfo("car.vhal.hvac_auto_on");

        assertThat(info).isNotNull();
        assertThat(info.id()).isEqualTo(VehiclePropertyIds.HVAC_AUTO_ON);
    }

    @Test
    public void registryMapping_hvacPowerOn() {
        PropertyInfo info =
                CarPropertySupport.getPropertyInfo("car.vhal.hvac_power_on");

        assertThat(info).isNotNull();
        assertThat(info.id()).isEqualTo(VehiclePropertyIds.HVAC_POWER_ON);
    }

    @Test
    public void registryMapping_outsideTemp() {
        PropertyInfo info =
                CarPropertySupport.getPropertyInfo("car.vhal.outside_temperature");

        assertThat(info).isNotNull();
        assertThat(info.id()).isEqualTo(VehiclePropertyIds.ENV_OUTSIDE_TEMPERATURE);
    }

    @Test
    public void registryMapping_doorLock() {
        PropertyInfo info =
                CarPropertySupport.getPropertyInfo("car.vhal.door_lock");

        assertThat(info).isNotNull();
        assertThat(info.id()).isEqualTo(VehiclePropertyIds.DOOR_LOCK);
    }

    @Test
    public void registryMapping_cruiseControl() {
        PropertyInfo info =
                CarPropertySupport.getPropertyInfo("car.vhal.cruise_control_enabled");

        assertThat(info).isNotNull();
        assertThat(info.id()).isEqualTo(VehiclePropertyIds.CRUISE_CONTROL_ENABLED);
    }

    @Test
    public void permissionCondition_orLogic_grantsAccessWhenOneGranted() {
        // 1. Override the mock to return an OR condition for a specific property
        when(mMockCarPropertyManager.getReadPermission(VehiclePropertyIds.EV_BATTERY_LEVEL))
                .thenReturn("(android.car.permission.PERM_A || android.car.permission.PERM_B)");

        // 2. Setup the Context to DENY the first, but GRANT the second
        when(mMockContext.checkSelfPermission("android.car.permission.PERM_A"))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        when(mMockContext.checkSelfPermission("android.car.permission.PERM_B"))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        // Request variable
        when(mMockBridge.getNamedFloats()).thenReturn(new String[]{"car.vhal.ev_battery_level"});
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[0]);
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.EV_BATTERY_LEVEL))
                .thenReturn((CarPropertyConfig) mockConfig);

        // Trigger flow
        mSupport.onDocumentSet(mMockContext, mMockBridge);

        // Verify access succeeded (subscribed)
        verify(mMockCarPropertyManager).subscribePropertyEvents(any(), any(), any());
    }

    @Test
    public void permissionCondition_andLogic_deniesAccessWhenOneDenied() {
        // 1. Override the mock to return an AND condition
        when(mMockCarPropertyManager.getReadPermission(VehiclePropertyIds.EV_BATTERY_LEVEL))
                .thenReturn("(android.car.permission.PERM_A && android.car.permission.PERM_B)");

        // 2. Setup the Context to GRANT the first, but DENY the second
        when(mMockContext.checkSelfPermission("android.car.permission.PERM_A"))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        when(mMockContext.checkSelfPermission("android.car.permission.PERM_B"))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        // Request variable
        when(mMockBridge.getNamedFloats()).thenReturn(new String[]{"car.vhal.ev_battery_level"});
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[0]);
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.EV_BATTERY_LEVEL))
                .thenReturn((CarPropertyConfig) mockConfig);

        // Trigger flow
        mSupport.onDocumentSet(mMockContext, mMockBridge);

        // Verify access failed (never subscribed)
        verify(mMockCarPropertyManager, never()).subscribePropertyEvents(any(), any(), any());
    }

    @Test
    public void resolveAreaId_globalProperty() {
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[0]);
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.PERF_VEHICLE_SPEED))
                .thenReturn((CarPropertyConfig) mockConfig);
        when(mMockBridge.getNamedFloats()).thenReturn(new String[]{"car.vhal.speed"});

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        ArgumentCaptor<List<Subscription>> cap = ArgumentCaptor.forClass(List.class);
        verify(mMockCarPropertyManager).subscribePropertyEvents(cap.capture(),
                any(Executor.class), any());
        verifyAsyncQuery(VehiclePropertyIds.PERF_VEHICLE_SPEED, 0);
    }

    @Test
    public void resolveAreaId_seatZonedProperty_driverLhd() {
        when(mMockCarPropertyManager.getIntProperty(VehiclePropertyIds.INFO_DRIVER_SEAT, 0))
                .thenReturn(VehicleAreaSeat.SEAT_ROW_1_LEFT);
        CarPropertySupport lhdSupport = new CarPropertySupport(mMockCarPropertyManager,
                "com.mock.provider");
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[]{VehicleAreaSeat.SEAT_ROW_1_LEFT});
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_SEAT);
        when(mMockCarPropertyManager.getCarPropertyConfig(
                VehiclePropertyIds.HVAC_TEMPERATURE_SET))
                .thenReturn((CarPropertyConfig) mockConfig);
        when(mMockBridge.getNamedFloats())
                .thenReturn(new String[]{"car.vhal.hvac_temperature_set.driver"});

        lhdSupport.onDocumentSet(mMockContext, mMockBridge);

        verifyAsyncQuery(VehiclePropertyIds.HVAC_TEMPERATURE_SET,
                VehicleAreaSeat.SEAT_ROW_1_LEFT);
    }

    @Test
    public void resolveAreaId_seatZonedProperty_driverRhd() {
        when(mMockCarPropertyManager.getIntProperty(VehiclePropertyIds.INFO_DRIVER_SEAT, 0))
                .thenReturn(VehicleAreaSeat.SEAT_ROW_1_RIGHT);
        CarPropertySupport rhdSupport = new CarPropertySupport(mMockCarPropertyManager,
                "com.mock.provider");
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[]{VehicleAreaSeat.SEAT_ROW_1_RIGHT});
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_SEAT);
        when(mMockCarPropertyManager.getCarPropertyConfig(
                VehiclePropertyIds.HVAC_TEMPERATURE_SET))
                .thenReturn((CarPropertyConfig) mockConfig);
        when(mMockBridge.getNamedFloats())
                .thenReturn(new String[]{"car.vhal.hvac_temperature_set.driver"});

        rhdSupport.onDocumentSet(mMockContext, mMockBridge);

        verifyAsyncQuery(VehiclePropertyIds.HVAC_TEMPERATURE_SET,
                VehicleAreaSeat.SEAT_ROW_1_RIGHT);
    }

    @Test
    public void resolveAreaId_doorZonedProperty_driverLhd() {
        when(mMockCarPropertyManager.getIntProperty(VehiclePropertyIds.INFO_DRIVER_SEAT, 0))
                .thenReturn(VehicleAreaSeat.SEAT_ROW_1_LEFT);
        CarPropertySupport lhdSupport = new CarPropertySupport(mMockCarPropertyManager,
                "com.mock.provider");
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[]{VehicleAreaDoor.DOOR_ROW_1_LEFT});
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_DOOR);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.DOOR_LOCK))
                .thenReturn((CarPropertyConfig) mockConfig);
        when(mMockBridge.getNamedInts()).thenReturn(new String[]{"car.vhal.door_lock.driver"});

        lhdSupport.onDocumentSet(mMockContext, mMockBridge);

        verifyAsyncQuery(VehiclePropertyIds.DOOR_LOCK, VehicleAreaDoor.DOOR_ROW_1_LEFT);
    }

    @Test
    public void resolveAreaId_doorZonedProperty_driverRhd() {
        when(mMockCarPropertyManager.getIntProperty(VehiclePropertyIds.INFO_DRIVER_SEAT, 0))
                .thenReturn(VehicleAreaSeat.SEAT_ROW_1_RIGHT);
        CarPropertySupport rhdSupport = new CarPropertySupport(mMockCarPropertyManager,
                "com.mock.provider");
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[]{VehicleAreaDoor.DOOR_ROW_1_RIGHT});
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_DOOR);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.DOOR_LOCK))
                .thenReturn((CarPropertyConfig) mockConfig);
        when(mMockBridge.getNamedInts()).thenReturn(new String[]{"car.vhal.door_lock.driver"});

        rhdSupport.onDocumentSet(mMockContext, mMockBridge);

        verifyAsyncQuery(VehiclePropertyIds.DOOR_LOCK, VehicleAreaDoor.DOOR_ROW_1_RIGHT);
    }

    @Test
    public void resolveAreaId_seatZonedProperty_row3Left() {
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[]{VehicleAreaSeat.SEAT_ROW_3_LEFT});
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_SEAT);
        when(mMockCarPropertyManager.getCarPropertyConfig(
                VehiclePropertyIds.HVAC_TEMPERATURE_SET))
                .thenReturn((CarPropertyConfig) mockConfig);
        when(mMockBridge.getNamedFloats())
                .thenReturn(new String[]{"car.vhal.hvac_temperature_set.row3_left"});

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        verifyAsyncQuery(VehiclePropertyIds.HVAC_TEMPERATURE_SET,
                VehicleAreaSeat.SEAT_ROW_3_LEFT);
    }

    @Test
    public void resolveAreaId_seatZonedProperty_constantOverride() {
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[]{VehicleAreaSeat.SEAT_ROW_1_RIGHT});
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_SEAT);
        when(mMockCarPropertyManager.getCarPropertyConfig(
                VehiclePropertyIds.HVAC_TEMPERATURE_SET))
                .thenReturn((CarPropertyConfig) mockConfig);
        when(mMockBridge.getNamedFloats())
                .thenReturn(new String[]{"car.vhal.hvac_temperature_set.seat_row_1_right"});

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        verifyAsyncQuery(VehiclePropertyIds.HVAC_TEMPERATURE_SET,
                VehicleAreaSeat.SEAT_ROW_1_RIGHT);
    }

    @Test
    public void resolveAreaId_seatZonedProperty_row2Center() {
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[]{VehicleAreaSeat.SEAT_ROW_2_CENTER});
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_SEAT);
        when(mMockCarPropertyManager.getCarPropertyConfig(
                VehiclePropertyIds.HVAC_TEMPERATURE_SET))
                .thenReturn((CarPropertyConfig) mockConfig);
        when(mMockBridge.getNamedFloats())
                .thenReturn(new String[]{"car.vhal.hvac_temperature_set.row2_center"});

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        verifyAsyncQuery(VehiclePropertyIds.HVAC_TEMPERATURE_SET,
                VehicleAreaSeat.SEAT_ROW_2_CENTER);
    }

    @Test
    public void resolveAreaId_seatZonedProperty_row3CenterConstant() {
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[]{VehicleAreaSeat.SEAT_ROW_3_CENTER});
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_SEAT);
        when(mMockCarPropertyManager.getCarPropertyConfig(
                VehiclePropertyIds.HVAC_TEMPERATURE_SET))
                .thenReturn((CarPropertyConfig) mockConfig);
        when(mMockBridge.getNamedFloats())
                .thenReturn(new String[]{"car.vhal.hvac_temperature_set.seat_row_3_center"});

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        verifyAsyncQuery(VehiclePropertyIds.HVAC_TEMPERATURE_SET,
                VehicleAreaSeat.SEAT_ROW_3_CENTER);
    }

    @Test
    public void resolveAreaId_doorZonedProperty_hood() {
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[]{VehicleAreaDoor.DOOR_HOOD});
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_DOOR);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.DOOR_LOCK))
                .thenReturn((CarPropertyConfig) mockConfig);
        when(mMockBridge.getNamedInts()).thenReturn(new String[]{"car.vhal.door_lock.hood"});

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        verifyAsyncQuery(VehiclePropertyIds.DOOR_LOCK, VehicleAreaDoor.DOOR_HOOD);
    }

    @Test
    public void resolveAreaId_doorZonedProperty_rearConstant() {
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[]{VehicleAreaDoor.DOOR_REAR});
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_DOOR);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.DOOR_LOCK))
                .thenReturn((CarPropertyConfig) mockConfig);
        when(mMockBridge.getNamedInts()).thenReturn(new String[]{"car.vhal.door_lock.door_rear"});

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        verifyAsyncQuery(VehiclePropertyIds.DOOR_LOCK, VehicleAreaDoor.DOOR_REAR);
    }

    @Test
    public void resolveAreaId_invalidZoneToken() {
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[0]);
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_SEAT);
        when(mMockCarPropertyManager.getCarPropertyConfig(
                VehiclePropertyIds.HVAC_TEMPERATURE_SET))
                .thenReturn((CarPropertyConfig) mockConfig);
        when(mMockBridge.getNamedFloats())
                .thenReturn(new String[]{"car.vhal.hvac_temperature_set.invalid_zone_alias"});

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        verify(mMockCarPropertyManager, never()).getPropertiesAsync(
                any(), anyLong(), any(), any(), any());
    }

    @Test
    public void onDocumentSet_withZonedFloatVar() {
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[]{VehicleAreaSeat.SEAT_ROW_1_LEFT});
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_SEAT);
        when(mMockCarPropertyManager.getCarPropertyConfig(
                VehiclePropertyIds.HVAC_TEMPERATURE_SET))
                .thenReturn((CarPropertyConfig) mockConfig);
        when(mMockBridge.getNamedFloats())
                .thenReturn(new String[]{"car.vhal.hvac_temperature_set.driver"});

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        ArgumentCaptor<CarPropertyManager.GetPropertyCallback> cbCap =
                ArgumentCaptor.forClass(CarPropertyManager.GetPropertyCallback.class);
        verify(mMockCarPropertyManager).getPropertiesAsync(
                any(), anyLong(), any(), any(), cbCap.capture());

        CarPropertyManager.GetPropertyResult<Float> result =
                mock(CarPropertyManager.GetPropertyResult.class);
        when(result.getPropertyId()).thenReturn(VehiclePropertyIds.HVAC_TEMPERATURE_SET);
        when(result.getAreaId()).thenReturn(VehicleAreaSeat.SEAT_ROW_1_LEFT);
        when(result.getValue()).thenReturn(22.5f);

        cbCap.getValue().onSuccess(result);

        verify(mMockBridge).setLocalFloat("car.vhal.hvac_temperature_set.driver", 22.5f);
        verify(mMockBridge, never()).setLocalFloat(
                eq("car.vhal.hvac_temperature_set.passenger"), anyFloat());
        verify(mMockBridge).invalidate();
    }

    @Test
    public void resolveAreaId_undefinedLayout() {
        when(mMockCarPropertyManager.getIntProperty(VehiclePropertyIds.INFO_DRIVER_SEAT, 0))
                .thenThrow(new SecurityException("Missing CAR_INFO permission"));
        CarPropertySupport undefinedSupport = new CarPropertySupport(mMockCarPropertyManager,
                "com.mock.provider");
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[0]);
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_SEAT);
        when(mMockCarPropertyManager.getCarPropertyConfig(
                VehiclePropertyIds.HVAC_TEMPERATURE_SET))
                .thenReturn((CarPropertyConfig) mockConfig);
        when(mMockBridge.getNamedFloats())
                .thenReturn(new String[]{"car.vhal.hvac_temperature_set.driver"});

        undefinedSupport.onDocumentSet(mMockContext, mMockBridge);

        verify(mMockCarPropertyManager, never()).getPropertiesAsync(
                any(), anyLong(), any(), any(), any());
    }


    @Test
    public void onDocumentSet_emptyDocument_doesNothing() {
        mSupport.onDocumentSet(mMockContext, mMockBridge);

        verify(mMockCarPropertyManager, never()).subscribePropertyEvents(
                any(), any(), any());
    }

    @Test
    public void registerProperties_missingHostPermission() {
        when(mMockBridge.getNamedFloats()).thenReturn(new String[]{"car.vhal.speed"});
        when(mMockContext.checkSelfPermission(Car.PERMISSION_SPEED))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        verify(mMockCarPropertyManager, never()).subscribePropertyEvents(
                any(), any(), any());
    }

    @Test
    public void registerProperties_missingProviderPermission() {
        when(mMockBridge.getNamedFloats()).thenReturn(new String[]{"car.vhal.speed"});
        when(mMockPackageManager.checkPermission(Car.PERMISSION_SPEED, "com.mock.provider"))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        verify(mMockCarPropertyManager, never()).subscribePropertyEvents(
                any(), any(), any());
    }

    @Test
    public void registerProperties_multiplePermissions_oneGranted_succeeds() {
        when(mMockBridge.getNamedFloats()).thenReturn(new String[]{"car.vhal.range_remaining"});
        // Grant ADJUST_RANGE_REMAINING, deny ENERGY
        when(mMockContext.checkSelfPermission(Car.PERMISSION_ENERGY))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        when(mMockContext.checkSelfPermission(Car.PERMISSION_ADJUST_RANGE_REMAINING))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        // Provider permissions
        when(mMockPackageManager.checkPermission(Car.PERMISSION_ENERGY, "com.mock.provider"))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        when(mMockPackageManager.checkPermission(
                Car.PERMISSION_ADJUST_RANGE_REMAINING, "com.mock.provider"))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getChangeMode())
                .thenReturn(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_ONCHANGE);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.RANGE_REMAINING))
                .thenReturn((CarPropertyConfig) mockConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        verify(mMockCarPropertyManager).subscribePropertyEvents(any(), any(), any());
    }

    @Test
    public void registerProperties_multiplePermissions_noneGranted_fails() {
        when(mMockBridge.getNamedFloats()).thenReturn(new String[]{"car.vhal.range_remaining"});
        // Deny both
        when(mMockContext.checkSelfPermission(Car.PERMISSION_ENERGY))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        when(mMockContext.checkSelfPermission(Car.PERMISSION_ADJUST_RANGE_REMAINING))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.RANGE_REMAINING))
                .thenReturn((CarPropertyConfig) mockConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        verify(mMockCarPropertyManager, never()).subscribePropertyEvents(any(), any(), any());
    }

    @Test
    public void registerProperties_unsupportedProperty() {
        when(mMockBridge.getNamedFloats()).thenReturn(new String[]{"car.vhal.unsupported_prop"});

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        verify(mMockCarPropertyManager, never()).subscribePropertyEvents(
                any(), any(), any());
    }

    @Test
    public void registerProperties_duplicateVarName() {
        when(mMockBridge.getNamedFloats())
                .thenReturn(new String[]{"car.vhal.speed", "car.vhal.speed"});
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[0]);
        when(mockConfig.getChangeMode())
                .thenReturn(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_CONTINUOUS);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.PERF_VEHICLE_SPEED))
                .thenReturn((CarPropertyConfig) mockConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        verify(mMockCarPropertyManager).subscribePropertyEvents(any(), any(), any());
    }

    @Test
    public void registerProperties_multipleVarsSameKey() {
        when(mMockBridge.getNamedFloats())
                .thenReturn(new String[]{
                        "car.vhal.hvac_temperature_set",
                        "car.vhal.hvac_temperature_set.driver"
                });
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[]{VehicleAreaSeat.SEAT_ROW_1_LEFT});
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_SEAT);
        when(mockConfig.getChangeMode())
                .thenReturn(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_CONTINUOUS);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.HVAC_TEMPERATURE_SET))
                .thenReturn((CarPropertyConfig) mockConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        CarPropertyValue<Float> eventValue = new CarPropertyValue<>(
                VehiclePropertyIds.HVAC_TEMPERATURE_SET, VehicleAreaSeat.SEAT_ROW_1_LEFT, 22.0f);

        mRegisteredCallback.onChangeEvent(eventValue);

        verify(mMockBridge).setLocalFloat("car.vhal.hvac_temperature_set", 22.0f);
        verify(mMockBridge).setLocalFloat("car.vhal.hvac_temperature_set.driver", 22.0f);
        verify(mMockBridge).invalidate();
    }

    @Test
    public void onDocumentSet_calledMultipleTimes() {
        when(mMockBridge.getNamedFloats()).thenReturn(new String[]{"car.vhal.speed"});
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[0]);
        when(mockConfig.getChangeMode())
                .thenReturn(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_CONTINUOUS);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.PERF_VEHICLE_SPEED))
                .thenReturn((CarPropertyConfig) mockConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        when(mMockBridge.getNamedFloats()).thenReturn(new String[]{"car.vhal.ev_battery_level"});
        CarPropertyConfig<?> mockBatConfig = mock(CarPropertyConfig.class);
        when(mockBatConfig.getAreaIds()).thenReturn(new int[0]);
        when(mockBatConfig.getChangeMode())
                .thenReturn(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_ONCHANGE);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.EV_BATTERY_LEVEL))
                .thenReturn((CarPropertyConfig) mockBatConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        verify(mMockCarPropertyManager).unsubscribePropertyEvents(any());
        verify(mMockCarPropertyManager, times(2)).subscribePropertyEvents(
                any(), any(), any());
    }

    @Test
    public void registerProperties_multipleAreasSameProperty() {
        when(mMockBridge.getNamedFloats()).thenReturn(new String[]{
                "car.vhal.hvac_temperature_set.driver",
                "car.vhal.hvac_temperature_set.passenger"
        });
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[]{
                VehicleAreaSeat.SEAT_ROW_1_LEFT, VehicleAreaSeat.SEAT_ROW_1_RIGHT
        });
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_SEAT);
        when(mockConfig.getChangeMode())
                .thenReturn(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_ONCHANGE);
        when(mMockCarPropertyManager.getCarPropertyConfig(
                VehiclePropertyIds.HVAC_TEMPERATURE_SET))
                .thenReturn((CarPropertyConfig) mockConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        ArgumentCaptor<List<Subscription>> cap = ArgumentCaptor.forClass(List.class);
        verify(mMockCarPropertyManager).subscribePropertyEvents(cap.capture(),
                any(Executor.class), any());

        List<Subscription> subs = cap.getValue();
        assertThat(subs).hasSize(1);
        assertThat(subs.get(0).getPropertyId())
                .isEqualTo(VehiclePropertyIds.HVAC_TEMPERATURE_SET);
    }

    @Test
    public void registerProperties_nullConfigSkipped() {
        when(mMockBridge.getNamedFloats()).thenReturn(new String[]{"car.vhal.speed"});
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.PERF_VEHICLE_SPEED))
                .thenReturn(null);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        verify(mMockCarPropertyManager, never()).subscribePropertyEvents(any(), any(), any());
    }

    @Test
    public void resolveAreaId_supportedAreaId_allowed() {
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_SEAT);
        when(mockConfig.getAreaIds()).thenReturn(new int[]{VehicleAreaSeat.SEAT_ROW_1_RIGHT});
        when(mMockCarPropertyManager.getCarPropertyConfig(
                VehiclePropertyIds.HVAC_TEMPERATURE_SET))
                .thenReturn((CarPropertyConfig) mockConfig);
        when(mMockBridge.getNamedFloats())
                .thenReturn(new String[]{"car.vhal.hvac_temperature_set.seat_row_1_right"});

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        verifyAsyncQuery(VehiclePropertyIds.HVAC_TEMPERATURE_SET,
                VehicleAreaSeat.SEAT_ROW_1_RIGHT);
    }

    @Test
    public void resolveAreaId_unsupportedAreaId_filtered() {
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_SEAT);
        when(mockConfig.getAreaIds()).thenReturn(new int[]{VehicleAreaSeat.SEAT_ROW_1_LEFT});
        when(mMockCarPropertyManager.getCarPropertyConfig(
                VehiclePropertyIds.HVAC_TEMPERATURE_SET))
                .thenReturn((CarPropertyConfig) mockConfig);
        when(mMockBridge.getNamedFloats())
                .thenReturn(new String[]{"car.vhal.hvac_temperature_set.seat_row_1_right"});

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        verify(mMockCarPropertyManager, never()).getPropertiesAsync(
                any(), anyLong(), any(), any(), any());
    }

    @Test
    public void resolveAreaId_combinatorialAreaId_mapped() {
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_SEAT);
        // 0x44 = ROW_2_RIGHT (0x40) | ROW_1_RIGHT (0x04)
        int combinatorialAreaId =
                VehicleAreaSeat.SEAT_ROW_2_RIGHT | VehicleAreaSeat.SEAT_ROW_1_RIGHT;
        when(mockConfig.getAreaIds()).thenReturn(new int[]{combinatorialAreaId});
        when(mMockCarPropertyManager.getCarPropertyConfig(
                VehiclePropertyIds.HVAC_TEMPERATURE_SET))
                .thenReturn((CarPropertyConfig) mockConfig);
        when(mMockBridge.getNamedFloats())
                .thenReturn(new String[]{"car.vhal.hvac_temperature_set.passenger"});

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        // Should map passenger (4) to the combinatorial ID (0x44)
        verifyAsyncQuery(VehiclePropertyIds.HVAC_TEMPERATURE_SET, combinatorialAreaId);
    }

    @Test
    public void resolveAreaId_globalProperty_mismatchedZonedRequest_rejected() {
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(new int[0]);
        // VHAL says GLOBAL
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL);
        when(mMockCarPropertyManager.getCarPropertyConfig(
                VehiclePropertyIds.HVAC_TEMPERATURE_SET))
                .thenReturn((CarPropertyConfig) mockConfig);
        // Request zoned variable (resolves to area ID 1)
        when(mMockBridge.getNamedFloats())
                .thenReturn(new String[]{"car.vhal.hvac_temperature_set.driver"});

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        // Should be rejected, so no async query
        verify(mMockCarPropertyManager, never()).getPropertiesAsync(
                any(), anyLong(), any(), any(), any());
    }

    @Test
    public void onChangeCallback_mapsStringCorrectly() {
        CarPropertyMapping.addTestMapping("car.vhal.test_string",
                new PropertyInfo(9999));
        when(mMockBridge.getNamedStrings()).thenReturn(new String[]{"car.vhal.test_string"});
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getChangeMode())
                .thenReturn(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_STATIC);
        when(mMockCarPropertyManager.getCarPropertyConfig(9999))
                .thenReturn((CarPropertyConfig) mockConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        CarPropertyValue<String> eventValue = new CarPropertyValue<>(
                9999, 0, "Google");

        mRegisteredCallback.onChangeEvent(eventValue);

        verify(mMockBridge).setLocalString("car.vhal.test_string", "Google");
        verify(mMockBridge).invalidate();
    }

    @Test
    public void onChangeCallback_convertsArrayToStringCorrectly() {
        CarPropertyMapping.addTestMapping("car.vhal.test_array_str",
                new PropertyInfo(9995));
        when(mMockBridge.getNamedStrings()).thenReturn(new String[]{"car.vhal.test_array_str"});
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getChangeMode())
                .thenReturn(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_STATIC);
        when(mMockCarPropertyManager.getCarPropertyConfig(9995))
                .thenReturn((CarPropertyConfig) mockConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        Integer[] activeEnums = new Integer[]{1, 10};
        CarPropertyValue<Integer[]> eventValue = new CarPropertyValue<>(
                9995, 0, activeEnums);

        mRegisteredCallback.onChangeEvent(eventValue);

        verify(mMockBridge).setLocalString("car.vhal.test_array_str", "[1, 10]");
        verify(mMockBridge).invalidate();
    }

    @Test
    public void onChangeCallback_convertsByteArrayToStringCorrectly() {
        CarPropertyMapping.addTestMapping("car.vhal.test_byte_array_str",
                new PropertyInfo(9994));
        when(mMockBridge.getNamedStrings())
                .thenReturn(new String[]{"car.vhal.test_byte_array_str"});
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getChangeMode())
                .thenReturn(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_STATIC);
        when(mMockCarPropertyManager.getCarPropertyConfig(9994))
                .thenReturn((CarPropertyConfig) mockConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        byte[] bytes = new byte[]{65, 66, 67}; // "ABC"
        CarPropertyValue<byte[]> eventValue = new CarPropertyValue<>(
                9994, 0, bytes);

        mRegisteredCallback.onChangeEvent(eventValue);

        verify(mMockBridge).setLocalString("car.vhal.test_byte_array_str", "[65, 66, 67]");
        verify(mMockBridge).invalidate();
    }

    @Test
    public void onChangeCallback_mapsArrayElementCorrectly() {
        CarPropertyMapping.addTestMapping("car.vhal.test_array.elem2",
                PropertyInfo.withArrayIndex(9998, 2));
        CarPropertyMapping.addTestMapping("car.vhal.test_array.elem0",
                PropertyInfo.withArrayIndex(9998, 0));
        when(mMockBridge.getNamedInts()).thenReturn(new String[]{
                "car.vhal.test_array.elem2",
                "car.vhal.test_array.elem0"
        });
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getChangeMode())
                .thenReturn(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_STATIC);
        when(mMockCarPropertyManager.getCarPropertyConfig(9998))
                .thenReturn((CarPropertyConfig) mockConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        Integer[] dimensions = new Integer[]{1500, 4800, 1800, 2000, 2700, 1550, 1560, 11000};
        CarPropertyValue<Integer[]> eventValue = new CarPropertyValue<>(
                9998, 0, dimensions);

        mRegisteredCallback.onChangeEvent(eventValue);

        verify(mMockBridge).setLocalInt("car.vhal.test_array.elem2", 1800);
        verify(mMockBridge).setLocalInt("car.vhal.test_array.elem0", 1500);
        verify(mMockBridge).invalidate();
    }

    @Test
    public void onChangeCallback_mapsEnumPresenceCorrectly() {
        CarPropertyMapping.addTestMapping("car.vhal.test_enum.supports_val10",
                PropertyInfo.withMatchValue(9997, 10));
        CarPropertyMapping.addTestMapping("car.vhal.test_enum.supports_val3",
                PropertyInfo.withMatchValue(9997, 3));
        when(mMockBridge.getNamedInts()).thenReturn(new String[]{
                "car.vhal.test_enum.supports_val10",
                "car.vhal.test_enum.supports_val3"
        });
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getChangeMode())
                .thenReturn(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_STATIC);
        when(mMockCarPropertyManager.getCarPropertyConfig(9997))
                .thenReturn((CarPropertyConfig) mockConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        Integer[] activeEnums = new Integer[]{1, 10};
        CarPropertyValue<Integer[]> eventValue = new CarPropertyValue<>(
                9997, 0, activeEnums);

        mRegisteredCallback.onChangeEvent(eventValue);

        verify(mMockBridge).setLocalInt("car.vhal.test_enum.supports_val10", 1);
        verify(mMockBridge).setLocalInt("car.vhal.test_enum.supports_val3", 0);
        verify(mMockBridge).invalidate();
    }

    @Test
    public void onChangeCallback_mapsScalarEnumPresenceCorrectly() {
        CarPropertyMapping.addTestMapping("car.vhal.test_enum.supports_val10",
                PropertyInfo.withMatchValue(9997, 10));
        CarPropertyMapping.addTestMapping("car.vhal.test_enum.supports_val3",
                PropertyInfo.withMatchValue(9997, 3));
        when(mMockBridge.getNamedInts()).thenReturn(new String[]{
                "car.vhal.test_enum.supports_val10",
                "car.vhal.test_enum.supports_val3"
        });
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getChangeMode())
                .thenReturn(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_STATIC);
        when(mMockCarPropertyManager.getCarPropertyConfig(9997))
                .thenReturn((CarPropertyConfig) mockConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        // VHAL returns scalar Integer 10 instead of int[]
        CarPropertyValue<Integer> eventValue = new CarPropertyValue<>(
                9997, 0, 10);

        mRegisteredCallback.onChangeEvent(eventValue);

        verify(mMockBridge).setLocalInt("car.vhal.test_enum.supports_val10", 1);
        verify(mMockBridge).setLocalInt("car.vhal.test_enum.supports_val3", 0);
        verify(mMockBridge).invalidate();
    }

    @Test
    public void resolveAreaId_zonedProperty_missingSuffix_filtered() {
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_WHEEL);
        when(mockConfig.getAreaIds()).thenReturn(new int[]{
                VehicleAreaWheel.WHEEL_LEFT_FRONT,
        });
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.TIRE_PRESSURE))
                .thenReturn((CarPropertyConfig) mockConfig);
        when(mMockBridge.getNamedFloats()).thenReturn(new String[]{
                "car.vhal.tire_pressure"
        });

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        verify(mMockCarPropertyManager, never()).getPropertiesAsync(
                any(), anyLong(), any(), any(), any());
    }

    @Test
    public void resolveAreaId_wheelProperty() {
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_WHEEL);
        when(mockConfig.getAreaIds()).thenReturn(new int[]{
                VehicleAreaWheel.WHEEL_LEFT_FRONT,
                VehicleAreaWheel.WHEEL_RIGHT_REAR
        });
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.TIRE_PRESSURE))
                .thenReturn((CarPropertyConfig) mockConfig);
        when(mMockBridge.getNamedFloats()).thenReturn(new String[]{
                "car.vhal.tire_pressure.front_left",
                "car.vhal.tire_pressure.rear_right"
        });

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        ArgumentCaptor<List<CarPropertyManager.GetPropertyRequest>> queryCap =
                ArgumentCaptor.forClass(List.class);
        verify(mMockCarPropertyManager).getPropertiesAsync(
                queryCap.capture(), anyLong(), any(), any(), any());
        List<CarPropertyManager.GetPropertyRequest> requests = queryCap.getValue();
        assertThat(requests).hasSize(2);

        boolean foundFL = false;
        boolean foundRR = false;
        for (CarPropertyManager.GetPropertyRequest req : requests) {
            if (req.getPropertyId() == VehiclePropertyIds.TIRE_PRESSURE) {
                if (req.getAreaId() == VehicleAreaWheel.WHEEL_LEFT_FRONT) {
                    foundFL = true;
                } else if (req.getAreaId() == VehicleAreaWheel.WHEEL_RIGHT_REAR) {
                    foundRR = true;
                }
            }
        }
        assertThat(foundFL).isTrue();
        assertThat(foundRR).isTrue();
    }

    @Test
    public void registryMapping_testProperties() {
        CarPropertyMapping.addTestMapping("car.vhal.test_array.elem2",
                PropertyInfo.withArrayIndex(9998, 2));
        CarPropertyMapping.addTestMapping("car.vhal.test_enum.supports_val10",
                PropertyInfo.withMatchValue(9997, 10));
        PropertyInfo infoDimensions =
                CarPropertySupport.getPropertyInfo("car.vhal.test_array.elem2");
        assertThat(infoDimensions).isNotNull();
        assertThat(infoDimensions.id()).isEqualTo(9998);
        assertThat(infoDimensions.arrayIndex()).isEqualTo(2);

        PropertyInfo infoFuel =
                CarPropertySupport.getPropertyInfo("car.vhal.test_enum.supports_val10");
        assertThat(infoFuel).isNotNull();
        assertThat(infoFuel.id()).isEqualTo(9997);
        assertThat(infoFuel.matchValue()).isEqualTo(10);

        PropertyInfo infoTire =
                CarPropertySupport.getPropertyInfo("car.vhal.tire_pressure");
        assertThat(infoTire).isNotNull();
        assertThat(infoTire.id()).isEqualTo(VehiclePropertyIds.TIRE_PRESSURE);
    }

    @Test
    public void resolveAreaId_windowZonedProperty_row1Left() {
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(
                new int[]{VehicleAreaWindow.WINDOW_ROW_1_LEFT});
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_WINDOW);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.WINDOW_POS))
                .thenReturn((CarPropertyConfig) mockConfig);
        when(mMockBridge.getNamedInts())
                .thenReturn(new String[]{"car.vhal.window_pos.row1_left"});

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        verifyAsyncQuery(VehiclePropertyIds.WINDOW_POS,
                VehicleAreaWindow.WINDOW_ROW_1_LEFT);
    }

    @Test
    public void resolveAreaId_windowZonedProperty_windowRow1Left() {
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(
                new int[]{VehicleAreaWindow.WINDOW_ROW_1_LEFT});
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_WINDOW);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.WINDOW_POS))
                .thenReturn((CarPropertyConfig) mockConfig);
        when(mMockBridge.getNamedInts())
                .thenReturn(new String[]{"car.vhal.window_pos.window_row_1_left"});

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        verifyAsyncQuery(VehiclePropertyIds.WINDOW_POS,
                VehicleAreaWindow.WINDOW_ROW_1_LEFT);
    }

    @Test
    public void resolveAreaId_windowZonedProperty_frontWindshield() {
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaIds()).thenReturn(
                new int[]{VehicleAreaWindow.WINDOW_FRONT_WINDSHIELD});
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_WINDOW);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.WINDOW_POS))
                .thenReturn((CarPropertyConfig) mockConfig);
        when(mMockBridge.getNamedInts())
                .thenReturn(new String[]{"car.vhal.window_pos.front_windshield"});

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        verifyAsyncQuery(VehiclePropertyIds.WINDOW_POS,
                VehicleAreaWindow.WINDOW_FRONT_WINDSHIELD);
    }

    @Test
    public void resolveAreaId_seatUnknownAreaZeroSupported_returnsZeroAreaId() {
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_SEAT);
        when(mockConfig.getAreaIds()).thenReturn(new int[]{1, 2, 0});
        when(mMockCarPropertyManager.getCarPropertyConfig(
                VehiclePropertyIds.HVAC_TEMPERATURE_SET))
                .thenReturn((CarPropertyConfig) mockConfig);
        when(mMockBridge.getNamedFloats())
                .thenReturn(new String[]{"car.vhal.hvac_temperature_set.seat_unknown"});

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        verifyAsyncQuery(VehiclePropertyIds.HVAC_TEMPERATURE_SET, 0);
    }

    @Test
    public void resolveAreaId_seatUnknownAreaZeroNotSupported_rejected() {
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getAreaType()).thenReturn(VehicleAreaType.VEHICLE_AREA_TYPE_SEAT);
        when(mockConfig.getAreaIds()).thenReturn(new int[]{1, 2});
        when(mMockCarPropertyManager.getCarPropertyConfig(
                VehiclePropertyIds.HVAC_TEMPERATURE_SET))
                .thenReturn((CarPropertyConfig) mockConfig);
        when(mMockBridge.getNamedFloats())
                .thenReturn(new String[]{"car.vhal.hvac_temperature_set.seat_unknown"});

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        verify(mMockCarPropertyManager, never()).getPropertiesAsync(
                any(), anyLong(), any(), any(), any());
    }

    @Test
    public void onChangeCallback_mapsIntegerArrayEnumPresenceCorrectly_withNulls() {
        CarPropertyMapping.addTestMapping("car.vhal.test_enum.supports_val10",
                PropertyInfo.withMatchValue(9997, 10));
        when(mMockBridge.getNamedInts()).thenReturn(new String[]{
                "car.vhal.test_enum.supports_val10"
        });
        CarPropertyConfig<?> mockConfig = mock(CarPropertyConfig.class);
        when(mockConfig.getChangeMode())
                .thenReturn(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_STATIC);
        when(mMockCarPropertyManager.getCarPropertyConfig(9997))
                .thenReturn((CarPropertyConfig) mockConfig);

        mSupport.onDocumentSet(mMockContext, mMockBridge);

        // Integer[] with null element
        Integer[] activeEnums = new Integer[]{1, null, 10};
        CarPropertyValue<Integer[]> eventValue = new CarPropertyValue<>(
                9997, 0, activeEnums);

        mRegisteredCallback.onChangeEvent(eventValue);

        verify(mMockBridge).setLocalInt("car.vhal.test_enum.supports_val10", 1);
        verify(mMockBridge).invalidate();
    }
    private CarRemoteComposeDocumentBridge setupMockViewBridge(boolean attached) {
        View mockView = mock(View.class, withSettings()
                .extraInterfaces(CarRemoteComposeDocumentBridge.class));
        CarRemoteComposeDocumentBridge bridge = (CarRemoteComposeDocumentBridge) mockView;
        when(mockView.isAttachedToWindow()).thenReturn(attached);

        when(bridge.getNamedFloats()).thenReturn(new String[]{"car.vhal.speed"});
        when(bridge.getNamedInts()).thenReturn(new String[0]);
        when(bridge.getNamedLongs()).thenReturn(new String[0]);
        when(bridge.getNamedStrings()).thenReturn(new String[0]);
        when(bridge.getNamedColors()).thenReturn(new String[0]);

        return bridge;
    }

    private void setupSpeedProperty() {
        CarPropertyConfig<?> config = mockConfig(VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL);
        when(mMockCarPropertyManager.getCarPropertyConfig(VehiclePropertyIds.PERF_VEHICLE_SPEED))
                .thenReturn((CarPropertyConfig) config);
    }

    @Test
    public void onDocumentSet_bridgeViewDetached_doesNotSubscribe() {
        setupSpeedProperty();
        CarRemoteComposeDocumentBridge bridge = setupMockViewBridge(/* attached= */ false);

        mSupport.onDocumentSet(mMockContext, bridge);

        verify(mMockCarPropertyManager, never()).subscribePropertyEvents(any(), any(), any());
    }

    @Test
    public void onAttachedToWindow_afterDetachedDocumentSet_subscribes() {
        setupSpeedProperty();
        CarRemoteComposeDocumentBridge bridge = setupMockViewBridge(/* attached= */ false);
        mSupport.onDocumentSet(mMockContext, bridge);

        // Simulate attach
        when(((View) bridge).isAttachedToWindow()).thenReturn(true);
        mSupport.onAttachedToWindow(mMockContext);

        verify(mMockCarPropertyManager, times(1)).subscribePropertyEvents(any(), any(), any());
    }

    @Test
    public void onDetachedFromWindow_unsubscribes_butRetainsBridge() {
        setupSpeedProperty();
        CarRemoteComposeDocumentBridge bridge = setupMockViewBridge(/* attached= */ true);
        mSupport.onDocumentSet(mMockContext, bridge);

        verify(mMockCarPropertyManager, times(1)).subscribePropertyEvents(any(), any(), any());

        // Detach
        mSupport.onDetachedFromWindow();
        verify(mMockCarPropertyManager, times(1)).unsubscribePropertyEvents(any());

        // Re-attach
        mSupport.onAttachedToWindow(mMockContext);
        // Should subscribe again (total 2 times)
        verify(mMockCarPropertyManager, times(2)).subscribePropertyEvents(any(), any(), any());
    }

    @Test
    public void onDocumentCleared_unsubscribes_andClearsBridge() {
        setupSpeedProperty();
        CarRemoteComposeDocumentBridge bridge = setupMockViewBridge(/* attached= */ true);
        mSupport.onDocumentSet(mMockContext, bridge);

        verify(mMockCarPropertyManager, times(1)).subscribePropertyEvents(any(), any(), any());

        // Clear document
        mSupport.onDocumentCleared();
        verify(mMockCarPropertyManager, times(1)).unsubscribePropertyEvents(any());

        // Re-attach should NOT subscribe because bridge is cleared
        mSupport.onAttachedToWindow(mMockContext);
        verify(mMockCarPropertyManager, times(1))
                .subscribePropertyEvents(any(), any(), any()); // Still 1
    }

    @Test
    public void onAttachedToWindow_beforeDocumentSet_doesNotSubscribe() {
        setupSpeedProperty();
        mSupport.onAttachedToWindow(mMockContext);
        verify(mMockCarPropertyManager, never()).subscribePropertyEvents(any(), any(), any());
    }

    private static CarPropertyConfig<?> mockConfig(int areaType) {
        CarPropertyConfig<?> config = mock(CarPropertyConfig.class);
        when(config.getAreaType()).thenReturn(areaType);
        when(config.getAreaIds()).thenReturn(new int[0]);
        return config;
    }
}
