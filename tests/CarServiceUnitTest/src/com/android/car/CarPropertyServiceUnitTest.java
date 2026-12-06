/*
 * Copyright (C) 2022 The Android Open Source Project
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

import static android.car.hardware.property.CarPropertyManager.SENSOR_RATE_ONCHANGE;

import static com.android.car.internal.property.CarPropertyHelper.SYNC_OP_LIMIT_TRY_AGAIN;
import static com.android.car.internal.property.CarPropertyHelper.newPropIdAreaId;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.car.Car;
import android.car.VehicleAreaType;
import android.car.VehicleAreaWindow;
import android.car.VehiclePropertyIds;
import android.car.builtin.os.BuildHelper;
import android.car.feature.FeatureFlags;
import android.car.hardware.CarPropertyConfig;
import android.car.hardware.CarPropertyValue;
import android.car.hardware.property.AreaIdConfig;
import android.car.hardware.property.CarPropertyEvent;
import android.car.hardware.property.CarPropertyManager;
import android.car.hardware.property.ICarPropertyEventListener;
import android.car.hardware.property.VehicleHalStatusCode;
import android.car.test.AbstractExpectableTestCase;
import android.car.test.NoActiveHandlerThreadCheckerRule;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.ServiceSpecificException;
import android.util.Log;
import android.util.SparseArray;
import android.util.SparseIntArray;

import com.android.car.hal.PropertyHalService;
import com.android.car.internal.property.AsyncPropertyServiceRequest;
import com.android.car.internal.property.AsyncPropertyServiceRequestList;
import com.android.car.internal.property.CarPropertyConfigList;
import com.android.car.internal.property.CarPropertyErrorCodes;
import com.android.car.internal.property.CarSubscription;
import com.android.car.internal.property.IAsyncPropertyResultCallback;
import com.android.car.internal.property.ICancellationSignal;
import com.android.car.internal.property.ISupportedValuesChangeCallback;
import com.android.car.internal.property.MinMaxSupportedPropertyValue;
import com.android.car.internal.property.PropIdAreaId;
import com.android.car.internal.property.RawPropertyValue;
import com.android.car.internal.util.FunctionalUtils.ThrowingRunnable;
import com.android.car.internal.util.Lists;
import com.android.car.logging.HistogramFactoryInterface;
import com.android.modules.expresslog.Histogram;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class CarPropertyServiceUnitTest extends AbstractExpectableTestCase {
    private static final String TAG = CarLog.tagFor(CarPropertyServiceUnitTest.class);
    private static final int DEFAULT_CALLBACK_TIMEOUT = 5000;

    @Rule
    public NoActiveHandlerThreadCheckerRule mNoActiveHandlerThreadCheckerRule =
            new NoActiveHandlerThreadCheckerRule();

    @Mock
    private Context mContext;
    @Mock
    private PropertyHalService mHalService;
    @Mock
    private ICarPropertyEventListener mICarPropertyEventListener;
    @Mock
    private IBinder mIBinder;
    @Mock
    private IAsyncPropertyResultCallback mAsyncPropertyResultCallback;
    @Mock
    private FeatureFlags mFeatureFlags;
    @Mock
    private HistogramFactoryInterface mHistogramFactory;
    @Captor
    private ArgumentCaptor<List<CarPropertyEvent>> mPropertyEventCaptor;
    @Mock
    private ISupportedValuesChangeCallback mSupportedValuesChangeCallback;
    @Mock
    private CarPropertyService.MinMaxSupportedPropertyValueHelper
                mMinMaxSupportedPropertyValueHelper;

    private CarPropertyService mService;

    private final SparseArray<CarPropertyConfig<?>> mConfigs = new SparseArray<>();

    private static final int SPEED_ID = VehiclePropertyIds.PERF_VEHICLE_SPEED;
    private static final int HVAC_TEMP = VehiclePropertyIds.HVAC_TEMPERATURE_SET;
    private static final int CONTINUOUS_READ_ONLY_PROPERTY_ID = 98732;
    private static final int WRITE_ONLY_INT_PROPERTY_ID = 12345;
    private static final int WRITE_ONLY_LONG_PROPERTY_ID = 22345;
    private static final int WRITE_ONLY_FLOAT_PROPERTY_ID = 32345;
    private static final int WRITE_ONLY_ENUM_PROPERTY_ID = 112345;
    private static final int WRITE_ONLY_OTHER_ENUM_PROPERTY_ID =
            VehiclePropertyIds.CRUISE_CONTROL_TYPE;
    private static final int READ_WRITE_INT_PROPERTY_ID = 42345;
    private static final int ON_CHANGE_ZONED_PROPERTY_ID = 52345;
    private static final int CONTINUOUS_ZONED_PROPERTY_ID = 62345;

    private static final int ON_CHANGE_READ_WRITE_PROPERTY_ID = 1111;
    private static final int NO_PERMISSION_PROPERTY_ID = 13292;
    private static final int GLOBAL_AREA_ID = 0;
    private static final int NOT_SUPPORTED_AREA_ID = -1;
    private static final float MIN_SAMPLE_RATE = 2;
    private static final float MAX_SAMPLE_RATE = 10;
    private static final long ASYNC_TIMEOUT_MS = 1000L;
    private static final int MIN_INT_VALUE = 10;
    private static final int MAX_INT_VALUE = 20;
    private static final long MIN_LONG_VALUE = 100;
    private static final long MAX_LONG_VALUE = 200;
    private static final float MIN_FLOAT_VALUE = 0.5f;
    private static final float MAX_FLOAT_VALUE = 5.5f;
    private static final List<Integer> SUPPORTED_ENUM_VALUES = List.of(-1, 0, 1, 2, 4, 5);
    private static final Integer UNSUPPORTED_ENUM_VALUE = 3;
    private static final Integer SUPPORTED_ERROR_STATE_ENUM_VALUE = -1;
    private static final Integer SUPPORTED_OTHER_STATE_ENUM_VALUE = 0;
    private static final int TEST_VALUE = 18;
    private static final float TEST_SPEED_MIN_VALUE = 1.23f;
    private static final CarPropertyValue TEST_PROPERTY_VALUE = new CarPropertyValue(
            READ_WRITE_INT_PROPERTY_ID, /* areaId= */ 0, TEST_VALUE);
    private static final int NO_ERROR = 0;
    private static final int VENDOR_ERROR_CODE = 0x1234;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);

        when(mICarPropertyEventListener.asBinder()).thenReturn(mIBinder);

        mConfigs.put(SPEED_ID, CarPropertyConfig.newBuilder(Float.class, SPEED_ID,
                VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL, 1).addAreaIdConfig(
                        new AreaIdConfig.Builder<Float>(
                                CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ, GLOBAL_AREA_ID)
                        .setSupportVariableUpdateRate(true).setMinValue(TEST_SPEED_MIN_VALUE)
                        .build())
                .setAccess(CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ).setChangeMode(
                CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_CONTINUOUS).setMaxSampleRate(
                100).setMinSampleRate(1).build());
        when(mHalService.isReadable(mContext, SPEED_ID)).thenReturn(true);
        // HVAC_TEMP is actually not a global property, but for simplicity, make it global here.
        mConfigs.put(HVAC_TEMP, CarPropertyConfig.newBuilder(Float.class, HVAC_TEMP,
                        VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL)
                .addAreaIdConfig(new AreaIdConfig.Builder(
                        CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ, GLOBAL_AREA_ID).build())
                .setAccess(CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ).build());
        when(mHalService.isReadable(mContext, HVAC_TEMP)).thenReturn(true);
        mConfigs.put(VehiclePropertyIds.GEAR_SELECTION,
                CarPropertyConfig.newBuilder(Integer.class, VehiclePropertyIds.GEAR_SELECTION,
                                VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL)
                        .addAreaIdConfig(new AreaIdConfig.Builder(
                                CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ, GLOBAL_AREA_ID)
                                .build())
                        .setAccess(CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ).build());
        // Property with read or read/write access
        when(mHalService.isReadable(mContext, CONTINUOUS_READ_ONLY_PROPERTY_ID))
                .thenReturn(true);
        mConfigs.put(CONTINUOUS_READ_ONLY_PROPERTY_ID, CarPropertyConfig.newBuilder(Integer.class,
                CONTINUOUS_READ_ONLY_PROPERTY_ID, VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL,
                1).addAreaIdConfig(new AreaIdConfig.Builder<Integer>(
                        CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ, GLOBAL_AREA_ID)
                        .setSupportVariableUpdateRate(true).build()).setAccess(
                CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ).setChangeMode(
                CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_CONTINUOUS).setMinSampleRate(
                MIN_SAMPLE_RATE).setMaxSampleRate(MAX_SAMPLE_RATE).build());
        when(mHalService.isWritable(mContext, WRITE_ONLY_INT_PROPERTY_ID))
                .thenReturn(true);
        mConfigs.put(WRITE_ONLY_INT_PROPERTY_ID, CarPropertyConfig.newBuilder(Integer.class,
                WRITE_ONLY_INT_PROPERTY_ID, VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL, 1)
                .addAreaIdConfig(new AreaIdConfig.Builder<Integer>(
                        CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_WRITE, GLOBAL_AREA_ID)
                        .setMinValue(MIN_INT_VALUE).setMaxValue(MAX_INT_VALUE).build())
                .setAccess(CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_WRITE)
                .build());
        when(mHalService.isWritable(mContext, WRITE_ONLY_LONG_PROPERTY_ID))
                .thenReturn(true);
        mConfigs.put(WRITE_ONLY_LONG_PROPERTY_ID, CarPropertyConfig.newBuilder(Long.class,
                WRITE_ONLY_LONG_PROPERTY_ID, VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL, 1)
                .addAreaIdConfig(new AreaIdConfig.Builder<Long>(
                        CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_WRITE, GLOBAL_AREA_ID)
                        .setMinValue(MIN_LONG_VALUE).setMaxValue(MAX_LONG_VALUE).build())
                .setAccess(CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_WRITE)
                .build());
        when(mHalService.isWritable(mContext, WRITE_ONLY_FLOAT_PROPERTY_ID))
                .thenReturn(true);
        mConfigs.put(WRITE_ONLY_FLOAT_PROPERTY_ID, CarPropertyConfig.newBuilder(Float.class,
                WRITE_ONLY_FLOAT_PROPERTY_ID, VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL, 1)
                .addAreaIdConfig(new AreaIdConfig.Builder<Float>(
                        CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_WRITE, GLOBAL_AREA_ID)
                        .setMinValue(MIN_FLOAT_VALUE).setMaxValue(MAX_FLOAT_VALUE).build())
                .setAccess(CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_WRITE)
                .build());
        when(mHalService.isWritable(mContext, WRITE_ONLY_ENUM_PROPERTY_ID))
                .thenReturn(true);
        mConfigs.put(WRITE_ONLY_ENUM_PROPERTY_ID, CarPropertyConfig.newBuilder(Integer.class,
                WRITE_ONLY_ENUM_PROPERTY_ID, VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL,
                1).addAreaIdConfig(new AreaIdConfig.Builder(
                        CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_WRITE, GLOBAL_AREA_ID)
                .setSupportedEnumValues(SUPPORTED_ENUM_VALUES).build())
                .setAccess(CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_WRITE).build());
        when(mHalService.isWritable(mContext, WRITE_ONLY_OTHER_ENUM_PROPERTY_ID))
                .thenReturn(true);
        mConfigs.put(WRITE_ONLY_OTHER_ENUM_PROPERTY_ID, CarPropertyConfig.newBuilder(Integer.class,
                WRITE_ONLY_OTHER_ENUM_PROPERTY_ID, VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL,
                1).addAreaIdConfig(new AreaIdConfig.Builder(
                        CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_WRITE, GLOBAL_AREA_ID)
                .setSupportedEnumValues(SUPPORTED_ENUM_VALUES).build())
                .setAccess(CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_WRITE).build());
        when(mHalService.isReadable(mContext, ON_CHANGE_READ_WRITE_PROPERTY_ID))
                .thenReturn(true);
        when(mHalService.isWritable(mContext, ON_CHANGE_READ_WRITE_PROPERTY_ID))
                .thenReturn(true);
        mConfigs.put(ON_CHANGE_READ_WRITE_PROPERTY_ID, CarPropertyConfig.newBuilder(Integer.class,
                ON_CHANGE_READ_WRITE_PROPERTY_ID, VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL, 1)
                .addAreaIdConfig(new AreaIdConfig.Builder(
                        CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ_WRITE, GLOBAL_AREA_ID)
                        .build())
                .setAccess(CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ_WRITE)
                .setChangeMode(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_ONCHANGE).build());
        mConfigs.put(NO_PERMISSION_PROPERTY_ID, CarPropertyConfig.newBuilder(Integer.class,
                NO_PERMISSION_PROPERTY_ID, VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL, 1)
                .addAreaIdConfig(new AreaIdConfig.Builder(
                        CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ_WRITE, GLOBAL_AREA_ID)
                        .build())
                .setAccess(CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ_WRITE).build());

        when(mHalService.isReadable(mContext, READ_WRITE_INT_PROPERTY_ID))
                .thenReturn(true);
        when(mHalService.isWritable(mContext, READ_WRITE_INT_PROPERTY_ID))
                .thenReturn(true);
        mConfigs.put(READ_WRITE_INT_PROPERTY_ID, CarPropertyConfig.newBuilder(Integer.class,
                READ_WRITE_INT_PROPERTY_ID, VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL, 1)
                .addAreaIdConfig(new AreaIdConfig.Builder<Integer>(
                        CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ_WRITE, GLOBAL_AREA_ID)
                        .setMinValue(MIN_INT_VALUE).setMaxValue(MAX_INT_VALUE).build())
                .setAccess(CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ_WRITE)
                .build());

        mConfigs.put(ON_CHANGE_ZONED_PROPERTY_ID, CarPropertyConfig.newBuilder(Float.class,
                ON_CHANGE_ZONED_PROPERTY_ID, VehicleAreaType.VEHICLE_AREA_TYPE_WINDOW, 1)
                .addAreaIdConfig(new AreaIdConfig.Builder<Float>(
                        CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ,
                        VehicleAreaWindow.WINDOW_ROW_1_LEFT).build())
                .addAreaIdConfig(new AreaIdConfig.Builder<Float>(
                        CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ,
                        VehicleAreaWindow.WINDOW_ROW_1_RIGHT).build())
                .setAccess(CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ)
                .setChangeMode(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_ONCHANGE)
                .setMaxSampleRate(100)
                .setMinSampleRate(1)
                .build());
        when(mHalService.isReadable(mContext, ON_CHANGE_ZONED_PROPERTY_ID)).thenReturn(true);

        mConfigs.put(CONTINUOUS_ZONED_PROPERTY_ID, CarPropertyConfig.newBuilder(Float.class,
                CONTINUOUS_ZONED_PROPERTY_ID, VehicleAreaType.VEHICLE_AREA_TYPE_WINDOW, 1)
                .addAreaIdConfig(new AreaIdConfig.Builder<Float>(
                        CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ,
                        VehicleAreaWindow.WINDOW_ROW_1_LEFT).build())
                .addAreaIdConfig(new AreaIdConfig.Builder<Float>(
                        CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ,
                        VehicleAreaWindow.WINDOW_ROW_1_RIGHT).build())
                .setAccess(CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ)
                .setChangeMode(CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_CONTINUOUS)
                .setMaxSampleRate(100)
                .setMinSampleRate(1)
                .build());
        when(mHalService.isReadable(mContext, CONTINUOUS_ZONED_PROPERTY_ID)).thenReturn(true);

        when(mHalService.getPropertyList()).thenReturn(mConfigs);

        when(mFeatureFlags.variableUpdateRate()).thenReturn(true);
        when(mFeatureFlags.alwaysSendInitialValueEvent()).thenReturn(true);
        when(mFeatureFlags.carPropertySimulation()).thenReturn(true);
        when(mFeatureFlags.carPropertySupportedValue()).thenReturn(true);
        when(mFeatureFlags.carPropertyStatusDetailedNotAvailable()).thenReturn(true);
        when(mFeatureFlags.carPropertyVendorErrorCodePermission()).thenReturn(true);

        when(mHistogramFactory.newUniformHistogram(any(), anyInt(), anyFloat(), anyFloat()))
                .thenReturn(mock(Histogram.class));
        when(mHistogramFactory.newScaledRangeHistogram(any(), anyInt(), anyInt(), anyFloat(),
                anyFloat())).thenReturn(mock(Histogram.class));

        // We cannot use a real MinMaxSupportedPropertyValue because its field type:
        // ParcelableHolder is not supported on host.
        when(mHalService.getMinMaxSupportedValue(anyInt(), anyInt(), any()))
                .thenReturn(mock(MinMaxSupportedPropertyValue.class));

        mService = new CarPropertyService.Builder()
                .setContext(mContext)
                .setPropertyHalService(mHalService)
                .setFeatureFlags(mFeatureFlags)
                .setHistogramFactory(mHistogramFactory)
                .setMinMaxSupportedPropertyValueHelper(mMinMaxSupportedPropertyValueHelper)
                .build();
        mService.init();
    }

    @After
    public void tearDown() {
        mService.destroy();
    }

    @Test
    public void testGetPropertyConfigList() {
        var result = mService.getPropertyConfigList(new int[] {
                READ_WRITE_INT_PROPERTY_ID, ON_CHANGE_ZONED_PROPERTY_ID});

        assertThat(result.missingPermissionPropIds.length).isEqualTo(0);
        assertThat(result.unsupportedPropIds.length).isEqualTo(0);
        assertThat(result.carPropertyConfigList.getConfigs()).containsExactly(
                mConfigs.get(READ_WRITE_INT_PROPERTY_ID),
                mConfigs.get(ON_CHANGE_ZONED_PROPERTY_ID));
    }

    @Test
    public void testGetPropertyConfigList_noReadOrWritePermission() {
        var result = mService.getPropertyConfigList(new int[] {
                READ_WRITE_INT_PROPERTY_ID, NO_PERMISSION_PROPERTY_ID});

        assertThat(result.missingPermissionPropIds).isEqualTo(new int[] {
                NO_PERMISSION_PROPERTY_ID});
        assertThat(result.unsupportedPropIds.length).isEqualTo(0);
        assertThat(result.carPropertyConfigList.getConfigs()).containsExactly(
                mConfigs.get(READ_WRITE_INT_PROPERTY_ID));
    }

    @Test
    public void testGetPropertyConfigList_noConfig() {
        int invalidPropertyID = -1;
        var result = mService.getPropertyConfigList(new int[] {
                READ_WRITE_INT_PROPERTY_ID, invalidPropertyID});

        assertThat(result.unsupportedPropIds).isEqualTo(new int[] {invalidPropertyID});
        assertThat(result.missingPermissionPropIds.length).isEqualTo(0);
        assertThat(result.carPropertyConfigList.getConfigs()).containsExactly(
                mConfigs.get(READ_WRITE_INT_PROPERTY_ID));
    }

    @Test
    public void testGetPropertiesAsync() {
        AsyncPropertyServiceRequest getPropertyServiceRequest = new AsyncPropertyServiceRequest(0,
                SPEED_ID, 0);
        List<AsyncPropertyServiceRequest> requests = List.of(getPropertyServiceRequest);
        ICancellationSignal mockSignal = mock(ICancellationSignal.class);
        when(mHalService.getCarPropertyValuesAsync(
                        eq(requests), any(), eq(ASYNC_TIMEOUT_MS), anyLong(), anyBoolean()))
                .thenReturn(mockSignal);

        ICancellationSignal signal =
                mService.getPropertiesAsync(
                        new AsyncPropertyServiceRequestList(requests),
                        mAsyncPropertyResultCallback,
                        ASYNC_TIMEOUT_MS);

        assertThat(signal).isSameInstanceAs(mockSignal);
    }

    @Test
    public void testGetPropertiesAsync_throwsExceptionBecauseOfNullRequests() {
        assertThrows(NullPointerException.class,
                () -> mService.getPropertiesAsync(null, mAsyncPropertyResultCallback,
                        ASYNC_TIMEOUT_MS));
    }

    @Test
    public void testGetPropertiesAsync_throwsExceptionBecauseOfNullCallback() {
        assertThrows(NullPointerException.class,
                () -> mService.getPropertiesAsync(new AsyncPropertyServiceRequestList(List.of()),
                        null, ASYNC_TIMEOUT_MS));
    }

    @Test
    public void testGetPropertiesAsync_propertyIdNotSupported() {
        int invalidPropertyID = -1;
        AsyncPropertyServiceRequest getPropertyServiceRequest = new AsyncPropertyServiceRequest(0,
                invalidPropertyID, 0);

        assertThrows(IllegalArgumentException.class, () -> mService.getPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(getPropertyServiceRequest)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS));
    }

    @Test
    public void testGetPropertiesAsync_noReadPermission() {
        AsyncPropertyServiceRequest getPropertyServiceRequest = new AsyncPropertyServiceRequest(0,
                SPEED_ID, 0);
        when(mHalService.isReadable(mContext, SPEED_ID)).thenReturn(false);

        assertThrows(SecurityException.class, () -> mService.getPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(getPropertyServiceRequest)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS));
    }

    @Test
    public void testGetPropertiesAsync_propertyNotReadable() {
        AsyncPropertyServiceRequest getPropertyServiceRequest = new AsyncPropertyServiceRequest(0,
                WRITE_ONLY_INT_PROPERTY_ID, 0);

        assertThrows(IllegalArgumentException.class, () -> mService.getPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(getPropertyServiceRequest)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS));
    }

    @Test
    public void testGetPropertiesAsync_areaIdNotSupported() {
        AsyncPropertyServiceRequest getPropertyServiceRequest = new AsyncPropertyServiceRequest(0,
                HVAC_TEMP, NOT_SUPPORTED_AREA_ID);

        assertThrows(IllegalArgumentException.class, () -> mService.getPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(getPropertyServiceRequest)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS));
    }

    @Test
    public void testGetPropertiesAsync_timeoutNotPositiveNumber() {
        AsyncPropertyServiceRequest getPropertyServiceRequest = new AsyncPropertyServiceRequest(0,
                SPEED_ID, 0);

        assertThrows(IllegalArgumentException.class, () -> mService.getPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(getPropertyServiceRequest)),
                mAsyncPropertyResultCallback, /* timeoutInMs= */ 0));
    }

    @Test
    public void testSetPropertiesAsync() {
        AsyncPropertyServiceRequest request = new AsyncPropertyServiceRequest(
                0, READ_WRITE_INT_PROPERTY_ID, 0, TEST_PROPERTY_VALUE);
        List<AsyncPropertyServiceRequest> requests = List.of(request);
        ICancellationSignal mockSignal = mock(ICancellationSignal.class);
        when(mHalService.setCarPropertyValuesAsync(
                        eq(requests), any(), eq(ASYNC_TIMEOUT_MS), anyLong(), anyBoolean()))
                .thenReturn(mockSignal);

        ICancellationSignal signal =
                mService.setPropertiesAsync(
                        new AsyncPropertyServiceRequestList(requests),
                        mAsyncPropertyResultCallback,
                        ASYNC_TIMEOUT_MS);

        assertThat(signal).isSameInstanceAs(mockSignal);
    }

    @Test
    public void testSetPropertiesAsync_noWaitForPropertyUpdate() {
        AsyncPropertyServiceRequest request = new AsyncPropertyServiceRequest(
                0, WRITE_ONLY_INT_PROPERTY_ID, 0, new CarPropertyValue(WRITE_ONLY_INT_PROPERTY_ID,
                        /* areaId= */ 0, /* value= */ 13));
        request.setWaitForPropertyUpdate(false);
        List<AsyncPropertyServiceRequest> requests = List.of(request);
        ICancellationSignal mockSignal = mock(ICancellationSignal.class);
        when(mHalService.setCarPropertyValuesAsync(
                        eq(requests), any(), eq(ASYNC_TIMEOUT_MS), anyLong(), anyBoolean()))
                .thenReturn(mockSignal);

        ICancellationSignal signal =
                mService.setPropertiesAsync(
                        new AsyncPropertyServiceRequestList(requests),
                        mAsyncPropertyResultCallback,
                        ASYNC_TIMEOUT_MS);

        assertThat(signal).isSameInstanceAs(mockSignal);
    }

    @Test
    public void testSetPropertiesAsync_throwsExceptionBecauseOfNullRequests() {
        assertThrows(NullPointerException.class,
                () -> mService.setPropertiesAsync(null, mAsyncPropertyResultCallback,
                        ASYNC_TIMEOUT_MS));
    }

    @Test
    public void testSetPropertiesAsync_throwsExceptionBecauseOfNullCallback() {
        assertThrows(NullPointerException.class,
                () -> mService.setPropertiesAsync(new AsyncPropertyServiceRequestList(List.of()),
                        null, ASYNC_TIMEOUT_MS));
    }

    @Test
    public void testSetPropertiesAsync_mismatchPropertyId() {
        AsyncPropertyServiceRequest request = new AsyncPropertyServiceRequest(
                0, READ_WRITE_INT_PROPERTY_ID, 0, new CarPropertyValue(SPEED_ID, 0, 1));

        assertThrows(IllegalArgumentException.class, () -> mService.setPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(request)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS));
    }

    @Test
    public void testSetPropertiesAsync_mismatchAreaId() {
        AsyncPropertyServiceRequest request = new AsyncPropertyServiceRequest(
                0, READ_WRITE_INT_PROPERTY_ID, 0, new CarPropertyValue(
                        READ_WRITE_INT_PROPERTY_ID, /* areaId= */ 1, 1));

        assertThrows(IllegalArgumentException.class, () -> mService.setPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(request)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS));
    }

    @Test
    public void testSetPropertiesAsync_nullPropertyValueToSet() {
        AsyncPropertyServiceRequest request = new AsyncPropertyServiceRequest(
                0, READ_WRITE_INT_PROPERTY_ID, 0, /* carPropertyValue= */ null);

        assertThrows(NullPointerException.class, () -> mService.setPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(request)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS));
    }

    @Test
    public void testSetPropertiesAsync_mismatchPropertyType() {
        AsyncPropertyServiceRequest request = new AsyncPropertyServiceRequest(
                0, READ_WRITE_INT_PROPERTY_ID, 0, new CarPropertyValue(READ_WRITE_INT_PROPERTY_ID,
                        0, Float.valueOf(1.1f)));

        assertThrows(IllegalArgumentException.class, () -> mService.setPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(request)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS));
    }

    @Test
    public void testSetPropertiesAsync_valueLargerThanMaxValue_noDynamicSupportedValues() {
        when(mFeatureFlags.carPropertySupportedValue()).thenReturn(false);

        AsyncPropertyServiceRequest request = new AsyncPropertyServiceRequest(
                0, READ_WRITE_INT_PROPERTY_ID, 0, new CarPropertyValue(READ_WRITE_INT_PROPERTY_ID,
                        0, MAX_INT_VALUE + 1));

        assertThrows(IllegalArgumentException.class, () -> mService.setPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(request)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS));
    }

    @Test
    public void testSetPropertiesAsync_valueLargerThanMaxValue_IntValue() {
        int propId = READ_WRITE_INT_PROPERTY_ID;
        when(mMinMaxSupportedPropertyValueHelper.getMaxValue(any())).thenReturn(
                new RawPropertyValue(MAX_INT_VALUE));

        AsyncPropertyServiceRequest request = new AsyncPropertyServiceRequest(
                0, propId, 0, new CarPropertyValue(propId, 0, MAX_INT_VALUE + 1));

        assertThrows(IllegalArgumentException.class, () -> mService.setPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(request)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS));

        var request2 = new AsyncPropertyServiceRequest(
                0, propId, 0, new CarPropertyValue(propId, 0, MAX_INT_VALUE));

        // Must not throw exception.
        mService.setPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(request2)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS);
    }

    @Test
    public void testSetPropertiesAsync_valueLargerThanMaxValue_LongValue() {
        int propId = WRITE_ONLY_LONG_PROPERTY_ID;
        when(mMinMaxSupportedPropertyValueHelper.getMaxValue(any())).thenReturn(
                new RawPropertyValue(MAX_LONG_VALUE));

        AsyncPropertyServiceRequest request = new AsyncPropertyServiceRequest(
                0, propId, 0, new CarPropertyValue(propId, 0, MAX_LONG_VALUE + 1L));
        // The property is not readable so we cannot wait for property update.
        request.setWaitForPropertyUpdate(false);

        assertThrows(IllegalArgumentException.class, () -> mService.setPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(request)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS));

        var request2 = new AsyncPropertyServiceRequest(
                0, propId, 0, new CarPropertyValue(propId, 0, MAX_LONG_VALUE));
        // The property is not readable so we cannot wait for property update.
        request2.setWaitForPropertyUpdate(false);

        // Must not throw exception.
        mService.setPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(request2)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS);
    }

    @Test
    public void testSetPropertiesAsync_valueLargerThanMaxValue_FloatValue() {
        float maxValue = 1 / 3.f;
        int propId = WRITE_ONLY_FLOAT_PROPERTY_ID;
        when(mMinMaxSupportedPropertyValueHelper.getMaxValue(any())).thenReturn(
                new RawPropertyValue(maxValue));

        AsyncPropertyServiceRequest request = new AsyncPropertyServiceRequest(
                0, propId, 0, new CarPropertyValue(propId, 0, maxValue + 0.01f));
        // The property is not readable so we cannot wait for property update.
        request.setWaitForPropertyUpdate(false);

        assertThrows(IllegalArgumentException.class, () -> mService.setPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(request)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS));

        // The calculated float might not be exactly the same as maxValue.
        var request2 = new AsyncPropertyServiceRequest(
                0, propId, 0, new CarPropertyValue(propId, 0, 1 / 9.f * 3.f));
        // The property is not readable so we cannot wait for property update.
        request2.setWaitForPropertyUpdate(false);

        // Must not throw exception.
        mService.setPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(request2)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS);
    }

    @Test
    public void testSetPropertiesAsync_valueSmallerThanMinValue_noDynamicSupportedValue() {
        when(mFeatureFlags.carPropertySupportedValue()).thenReturn(false);

        AsyncPropertyServiceRequest request = new AsyncPropertyServiceRequest(
                0, READ_WRITE_INT_PROPERTY_ID, 0, new CarPropertyValue(READ_WRITE_INT_PROPERTY_ID,
                        0, MIN_INT_VALUE - 1));

        assertThrows(IllegalArgumentException.class, () -> mService.setPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(request)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS));
    }

    @Test
    public void testSetPropertiesAsync_valueSmallerThanMinValue_IntValue() {
        int propId = READ_WRITE_INT_PROPERTY_ID;
        when(mMinMaxSupportedPropertyValueHelper.getMinValue(any())).thenReturn(
                new RawPropertyValue(MIN_INT_VALUE));

        AsyncPropertyServiceRequest request = new AsyncPropertyServiceRequest(
                0, propId, 0, new CarPropertyValue(propId, 0, MIN_INT_VALUE - 1));

        assertThrows(IllegalArgumentException.class, () -> mService.setPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(request)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS));

        var request2 = new AsyncPropertyServiceRequest(
                0, propId, 0, new CarPropertyValue(propId, 0, MIN_INT_VALUE));

        // Must not throw exception.
        mService.setPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(request2)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS);
    }

    @Test
    public void testSetPropertiesAsync_valueSmallerThanMinValue_LongValue() {
        int propId = WRITE_ONLY_LONG_PROPERTY_ID;
        when(mMinMaxSupportedPropertyValueHelper.getMinValue(any())).thenReturn(
                new RawPropertyValue(MIN_LONG_VALUE));

        AsyncPropertyServiceRequest request = new AsyncPropertyServiceRequest(
                0, propId, 0, new CarPropertyValue(propId, 0, MIN_LONG_VALUE - 1L));
        // The property is not readable so we cannot wait for property update.
        request.setWaitForPropertyUpdate(false);

        assertThrows(IllegalArgumentException.class, () -> mService.setPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(request)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS));

        var request2 = new AsyncPropertyServiceRequest(
                0, propId, 0, new CarPropertyValue(propId, 0, MIN_LONG_VALUE));
        // The property is not readable so we cannot wait for property update.
        request2.setWaitForPropertyUpdate(false);

        // Must not throw exception.
        mService.setPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(request2)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS);
    }

    @Test
    public void testSetPropertiesAsync_valueSmallerThanMinValue_FloatValue() {
        float minValue = 1 / 3.f;
        int propId = WRITE_ONLY_FLOAT_PROPERTY_ID;
        when(mMinMaxSupportedPropertyValueHelper.getMinValue(any())).thenReturn(
                new RawPropertyValue(minValue));

        AsyncPropertyServiceRequest request = new AsyncPropertyServiceRequest(
                0, propId, 0, new CarPropertyValue(propId, 0, minValue - 0.01f));
        // The property is not readable so we cannot wait for property update.
        request.setWaitForPropertyUpdate(false);

        assertThrows(IllegalArgumentException.class, () -> mService.setPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(request)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS));

        // The calculated float might not be exactly the same as maxValue.
        var request2 = new AsyncPropertyServiceRequest(
                0, propId, 0, new CarPropertyValue(propId, 0, 1 / 9.f * 3.f));
        // The property is not readable so we cannot wait for property update.
        request2.setWaitForPropertyUpdate(false);

        // Must not throw exception.
        mService.setPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(request2)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS);
    }

    @Test
    public void testSetPropertiesAsync_propertyIdNotSupported() {
        int invalidPropertyID = -1;
        AsyncPropertyServiceRequest request = new AsyncPropertyServiceRequest(
                0, invalidPropertyID, 0, TEST_PROPERTY_VALUE);

        assertThrows(IllegalArgumentException.class, () -> mService.setPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(request)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS));
    }

    @Test
    public void testSetPropertiesAsync_noWritePermission() {
        AsyncPropertyServiceRequest request = new AsyncPropertyServiceRequest(
                0, READ_WRITE_INT_PROPERTY_ID, 0, TEST_PROPERTY_VALUE);
        when(mHalService.isWritable(mContext, READ_WRITE_INT_PROPERTY_ID))
                .thenReturn(false);

        assertThrows(SecurityException.class, () -> mService.setPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(request)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS));
    }

    @Test
    public void testSetPropertiesAsync_propertyNotWrittable() {
        AsyncPropertyServiceRequest request = new AsyncPropertyServiceRequest(0,
                SPEED_ID, 0, TEST_PROPERTY_VALUE);

        assertThrows(IllegalArgumentException.class, () -> mService.setPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(request)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS));
    }

    // By default waitForPropertyUpdate is true, which requires the read permisison as well.
    @Test
    public void testSetPropertiesAsync_noReadPermission() {
        AsyncPropertyServiceRequest request = new AsyncPropertyServiceRequest(
                0, READ_WRITE_INT_PROPERTY_ID, 0, TEST_PROPERTY_VALUE);
        when(mHalService.isReadable(mContext, READ_WRITE_INT_PROPERTY_ID))
                .thenReturn(false);

        assertThrows(SecurityException.class, () -> mService.setPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(request)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS));
    }

    // By default waitForPropertyUpdate is true, which requires the read permisison as well.
    @Test
    public void testSetPropertiesAsync_propertyNotReadable() {
        AsyncPropertyServiceRequest request = new AsyncPropertyServiceRequest(0,
                WRITE_ONLY_INT_PROPERTY_ID, 0, TEST_PROPERTY_VALUE);

        assertThrows(IllegalArgumentException.class, () -> mService.setPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(request)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS));
    }

    @Test
    public void testSetPropertiesAsync_areaIdNotSupported() {
        AsyncPropertyServiceRequest request = new AsyncPropertyServiceRequest(
                0, READ_WRITE_INT_PROPERTY_ID, NOT_SUPPORTED_AREA_ID, TEST_PROPERTY_VALUE);

        assertThrows(IllegalArgumentException.class, () -> mService.setPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(request)),
                mAsyncPropertyResultCallback, ASYNC_TIMEOUT_MS));
    }

    @Test
    public void testSetPropertiesAsync_timeoutNotPositiveNumber() {
        AsyncPropertyServiceRequest request = new AsyncPropertyServiceRequest(
                0, READ_WRITE_INT_PROPERTY_ID, 0, TEST_PROPERTY_VALUE);

        assertThrows(IllegalArgumentException.class, () -> mService.setPropertiesAsync(
                new AsyncPropertyServiceRequestList(List.of(request)),
                mAsyncPropertyResultCallback, /* timeoutInMs= */ 0));
    }

    @Test
    public void testRegisterUnregisterForContinuousProperty() throws Exception {
        ICarPropertyEventListener mMockHandler1 = createMockEventListener();
        ICarPropertyEventListener mMockHandler2 = createMockEventListener();
        long timestampNanos = Duration.ofSeconds(1).toNanos();
        CarPropertyValue<Float> mValue =
                new CarPropertyValue<>(SPEED_ID, 0, timestampNanos, 0f);
        when(mHalService.getProperty(SPEED_ID, 0)).thenReturn(mValue);

        // Register the first listener.
        mService.registerListener(SPEED_ID, /* updateRateHz= */ 10, mMockHandler1);

        // Wait until we get the on property change event for the initial value.
        verify(mMockHandler1, timeout(5000)).onEvent(any());

        verify(mHalService).subscribeProperty(List.of(createCarSubscriptionOption(SPEED_ID,
                new int[]{0}, 10f, /* enableVur= */ true)));
        verify(mHalService).getProperty(SPEED_ID, 0);

        // Clean up invocation state.
        clearInvocations(mHalService);

        // Register the second listener.
        mService.registerListener(SPEED_ID, /* updateRateHz= */ 20, mMockHandler2);

        // Wait until we get the on property change event for the initial value.
        verify(mMockHandler2, timeout(5000)).onEvent(any());

        verify(mHalService).subscribeProperty(List.of(createCarSubscriptionOption(SPEED_ID,
                new int[]{0}, 20f, /* enableVur= */ true)));
        verify(mHalService).getProperty(SPEED_ID, 0);

        // Clean up invocation state.
        clearInvocations(mHalService);

        // Unregister the second listener, the first listener must still be registered.
        mService.unregisterListener(SPEED_ID, mMockHandler2);

        // The property must not be unsubscribed.
        verify(mHalService, never()).unsubscribeProperty(anyInt());
        // The subscription rate must be updated.
        verify(mHalService).subscribeProperty(List.of(createCarSubscriptionOption(SPEED_ID,
                new int[]{0}, 10f, /* enableVur= */ true)));

        // Unregister the first listener. We have no more listeners, must cause unsubscription.
        mService.unregisterListener(SPEED_ID, mMockHandler1);

        verify(mHalService).unsubscribeProperty(SPEED_ID);
    }

    @Test
    public void testRegisterForMultipleProperties() throws Exception {
        ICarPropertyEventListener mockHandler = createMockEventListener();
        long timestampNanos = Duration.ofSeconds(1).toNanos();
        CarPropertyValue<Float> mValue =
                new CarPropertyValue<>(HVAC_TEMP, 0, timestampNanos, 0f);
        when(mHalService.getProperty(HVAC_TEMP, 0)).thenReturn(mValue);
        mValue = new CarPropertyValue<>(SPEED_ID, 0, timestampNanos, 0f);
        when(mHalService.getProperty(SPEED_ID, 0)).thenReturn(mValue);

        mService.registerListener(List.of(
                createCarSubscriptionOption(SPEED_ID, new int[]{0}, 20f),
                        createCarSubscriptionOption(HVAC_TEMP, new int[]{0}, 0f)),
                mockHandler);
        verify(mockHandler, timeout(5000)).onEvent(any());

        verify(mHalService).subscribeProperty(List.of(
                createCarSubscriptionOption(SPEED_ID, new int[]{0}, 20f),
                createCarSubscriptionOption(HVAC_TEMP, new int[]{0}, 0f)));
        verify(mHalService).getProperty(HVAC_TEMP, 0);
        verify(mHalService).getProperty(SPEED_ID, 0);

        // Clean up invocation state.
        clearInvocations(mHalService);

        // Unregister the second listener, the first listener must still be registered.
        mService.unregisterListener(HVAC_TEMP, mockHandler);
        verify(mHalService).unsubscribeProperty(HVAC_TEMP);

        // Clean up invocation state.
        clearInvocations(mHalService);

        mService.unregisterListener(SPEED_ID, mockHandler);
        verify(mHalService).unsubscribeProperty(SPEED_ID);
    }

    @Test
    public void testRegisterUnregisterForOnChangeProperty() throws Exception {
        ICarPropertyEventListener mMockHandler1 = createMockEventListener();
        ICarPropertyEventListener mMockHandler2 = createMockEventListener();
        long timestampNanos = Duration.ofSeconds(1).toNanos();
        CarPropertyValue<Float> mValue =
                new CarPropertyValue<>(HVAC_TEMP, 0, timestampNanos, 0f);
        when(mHalService.getProperty(HVAC_TEMP, 0)).thenReturn(mValue);

        // Register the first listener.
        mService.registerListener(HVAC_TEMP, /* updateRateHz= */ SENSOR_RATE_ONCHANGE,
                mMockHandler1);

        // Wait until we get the on property change event for the initial value.
        verify(mMockHandler1, timeout(5000)).onEvent(any());

        verify(mHalService).subscribeProperty(List.of(createCarSubscriptionOption(
                HVAC_TEMP, new int[]{0}, 0f)));
        verify(mHalService).getProperty(HVAC_TEMP, 0);

        // Clean up invocation state.
        clearInvocations(mHalService);

        // Register the second listener.
        mService.registerListener(HVAC_TEMP, /* updateRateHz= */ SENSOR_RATE_ONCHANGE,
                mMockHandler2);

        // Wait until we get the on property change event for the initial value.
        verify(mMockHandler2, timeout(5000)).onEvent(any());

        // Must not subscribe again.
        verify(mHalService, never()).subscribeProperty(any());
        verify(mHalService).getProperty(HVAC_TEMP, 0);

        // Clean up invocation state.
        clearInvocations(mHalService);

        // Unregister the second listener, the first listener must still be registered.
        mService.unregisterListener(HVAC_TEMP, mMockHandler2);

        // The property must not be unsubscribed.
        verify(mHalService, never()).unsubscribeProperty(anyInt());

        // Unregister the first listener. We have no more listeners, must cause unsubscription.
        mService.unregisterListener(HVAC_TEMP, mMockHandler1);

        verify(mHalService).unsubscribeProperty(HVAC_TEMP);
    }

    @Test
    public void testRegisterListenerWithSubscription() throws Exception {
        ICarPropertyEventListener mockHandler = createMockEventListener();
        long timestampNanos = Duration.ofSeconds(1).toNanos();
        CarPropertyValue<Float> speedValue = new CarPropertyValue<>(
                SPEED_ID, 0, timestampNanos, 0f);
        when(mHalService.getProperty(SPEED_ID, 0)).thenReturn(speedValue);
        CarPropertyValue<Float> hvacValue = new CarPropertyValue<>(
                HVAC_TEMP, 0, timestampNanos, 0f);
        when(mHalService.getProperty(HVAC_TEMP, 0)).thenReturn(hvacValue);

        List<CarSubscription> subscribeOptions = List.of(
                createCarSubscriptionOption(SPEED_ID, new int[]{0}, 20f),
                createCarSubscriptionOption(HVAC_TEMP, new int[]{0}, 0f));
        mService.registerListener(subscribeOptions, mockHandler);

        // Verify the two initial value responses arrive.
        verify(mockHandler, timeout(5000)).onEvent(mPropertyEventCaptor.capture());
        List<CarPropertyEvent> eventList = mPropertyEventCaptor.getValue();
        assertWithMessage("Must receive two initial value events").that(eventList).hasSize(2);
        List<CarPropertyValue> eventValues = new ArrayList<>();
        for (int i = 0; i < eventList.size(); i++) {
            eventValues.add(eventList.get(i).getCarPropertyValue());
        }
        assertWithMessage("Received expected value events").that(
                eventValues).containsExactly(speedValue, hvacValue);
        verify(mHalService).subscribeProperty(subscribeOptions);
        // Verify the initial get value requests are sent.
        verify(mHalService).getProperty(SPEED_ID, 0);
        verify(mHalService).getProperty(HVAC_TEMP, 0);
    }

    @Test
    public void testRegisterListenerWithSubscription_enableVurAndResolution() throws Exception {
        ICarPropertyEventListener mockHandler = createMockEventListener();
        long timestampNanos = Duration.ofSeconds(1).toNanos();
        CarPropertyValue<Float> speedValue = new CarPropertyValue<>(
                SPEED_ID, 0, timestampNanos, 0f);
        when(mHalService.getProperty(SPEED_ID, 0)).thenReturn(speedValue);
        CarPropertyValue<Float> hvacValue = new CarPropertyValue<>(
                HVAC_TEMP, 0, timestampNanos, 0f);
        when(mHalService.getProperty(HVAC_TEMP, 0)).thenReturn(hvacValue);

        List<CarSubscription> subscribeOptions = List.of(
                createCarSubscriptionOption(SPEED_ID, new int[]{0}, 20f, /* enableVur= */ true,
                        /* resolution */ 1.0f),
                // This is an on-change property, so Vur must have no effect.
                createCarSubscriptionOption(HVAC_TEMP, new int[]{0}, 0f, /* enableVur= */ true,
                        /* resolution */ 1.0f));
        List<CarSubscription> sanitizedOptions = List.of(
                createCarSubscriptionOption(SPEED_ID, new int[]{0}, 20f, /* enableVur= */ true,
                        /* resolution */ 1.0f),
                // This is an on-change property, so Vur must have no effect.
                createCarSubscriptionOption(HVAC_TEMP, new int[]{0}, 0f, /* enableVur= */ false,
                        /* resolution */ 0.0f));
        mService.registerListener(subscribeOptions, mockHandler);

        // Verify the two initial value responses arrive.
        verify(mockHandler, timeout(5000)).onEvent(mPropertyEventCaptor.capture());
        verify(mHalService).subscribeProperty(sanitizedOptions);
    }

    @Test
    public void testRegisterListenerWithSubscription_VurFeatureOff() throws Exception {
        when(mFeatureFlags.variableUpdateRate()).thenReturn(false);

        ICarPropertyEventListener mockHandler = createMockEventListener();
        long timestampNanos = Duration.ofSeconds(1).toNanos();
        CarPropertyValue<Float> speedValue = new CarPropertyValue<>(
                SPEED_ID, 0, timestampNanos, 0f);
        when(mHalService.getProperty(SPEED_ID, 0)).thenReturn(speedValue);
        CarPropertyValue<Float> hvacValue = new CarPropertyValue<>(
                HVAC_TEMP, 0, timestampNanos, 0f);
        when(mHalService.getProperty(HVAC_TEMP, 0)).thenReturn(hvacValue);

        List<CarSubscription> subscribeOptions = List.of(
                createCarSubscriptionOption(SPEED_ID, new int[]{0}, 20f, /* enableVur= */ true));
        List<CarSubscription> sanitizedOptions = List.of(
                createCarSubscriptionOption(SPEED_ID, new int[]{0}, 20f, /* enableVur= */ false));
        mService.registerListener(subscribeOptions, mockHandler);

        // Verify the two initial value responses arrive.
        verify(mockHandler, timeout(5000)).onEvent(mPropertyEventCaptor.capture());
        verify(mHalService).subscribeProperty(sanitizedOptions);
    }

    @Test
    public void testRegisterListenerWithSubscription_exceptionFromPropertyHalService()
            throws Exception {
        ICarPropertyEventListener mockHandler = createMockEventListener();
        doThrow(new ServiceSpecificException(0)).when(mHalService).subscribeProperty(any());

        List<CarSubscription> subscribeOptions = List.of(
                createCarSubscriptionOption(SPEED_ID, new int[]{0}, 20f),
                createCarSubscriptionOption(HVAC_TEMP, new int[]{0}, 0f));

        assertThrows(ServiceSpecificException.class, () ->
                mService.registerListener(subscribeOptions, mockHandler));
    }

    @Test
    public void testRegisterListenerWithSubscription_exceptionFromPropertyHalService_retry()
            throws Exception {
        ICarPropertyEventListener mockHandler = createMockEventListener();
        doThrow(new ServiceSpecificException(0)).when(mHalService).subscribeProperty(any());
        CarPropertyValue mockValue = mock(CarPropertyValue.class);
        when(mHalService.getProperty(anyInt(), anyInt())).thenReturn(mockValue);

        List<CarSubscription> subscribeOptions = List.of(
                createCarSubscriptionOption(SPEED_ID, new int[]{0}, 20f),
                createCarSubscriptionOption(HVAC_TEMP, new int[]{0}, 0f));

        assertThrows(ServiceSpecificException.class, () ->
                mService.registerListener(subscribeOptions, mockHandler));

        // Finish the async get initial value task.
        mService.finishHandlerTasks(/*timeoutInMs=*/ 1000);

        // Simulate the error goes away.
        clearInvocations(mHalService);
        doNothing().when(mHalService).subscribeProperty(any());

        mService.registerListener(subscribeOptions, mockHandler);

        // Verify that the retry request must go to PropertyHalService.
        verify(mHalService).subscribeProperty(subscribeOptions);
    }

    @Test
    public void testregisterListener_alreadySubscribedOptionFilteredOut() {
        ICarPropertyEventListener mockHandler1 = mock(ICarPropertyEventListener.class);
        ICarPropertyEventListener mockHandler2 = mock(ICarPropertyEventListener.class);
        IBinder mockBinder1 = mock(IBinder.class);
        IBinder mockBinder2 = mock(IBinder.class);
        when(mockHandler1.asBinder()).thenReturn(mockBinder1);
        when(mockHandler2.asBinder()).thenReturn(mockBinder2);
        CarPropertyValue mockValue = mock(CarPropertyValue.class);
        when(mHalService.getProperty(anyInt(), anyInt())).thenReturn(mockValue);

        // Client 1
        // On-change:
        // [left -> 0f]
        // Continuous:
        // [left -> 20f, right -> 20f]
        List<CarSubscription> firstSubscribeOptions = List.of(
                createCarSubscriptionOption(ON_CHANGE_ZONED_PROPERTY_ID, new int[]{
                        VehicleAreaWindow.WINDOW_ROW_1_LEFT}, 0f),
                createCarSubscriptionOption(CONTINUOUS_ZONED_PROPERTY_ID, new int[]{
                        VehicleAreaWindow.WINDOW_ROW_1_LEFT, VehicleAreaWindow.WINDOW_ROW_1_RIGHT},
                        20f));
        mService.registerListener(firstSubscribeOptions, mockHandler1);

        verify(mHalService).subscribeProperty(firstSubscribeOptions);

        // Client 2
        // On-change:
        // [left -> 0f (filtered out), right -> 0f]
        // Continuous:
        // [left -> 10f (filtered out), right -> 30f]
        //
        // The request received by PropertyHalService should be:
        // On-change:
        // [right -> 0f]
        // Continuous:
        // [right -> 30f]
        List<CarSubscription> secondSubscribeOptions = List.of(
                createCarSubscriptionOption(ON_CHANGE_ZONED_PROPERTY_ID, new int[]{
                        VehicleAreaWindow.WINDOW_ROW_1_LEFT, VehicleAreaWindow.WINDOW_ROW_1_RIGHT},
                        0f),
                createCarSubscriptionOption(CONTINUOUS_ZONED_PROPERTY_ID, new int[]{
                        VehicleAreaWindow.WINDOW_ROW_1_LEFT}, 10f),
                createCarSubscriptionOption(CONTINUOUS_ZONED_PROPERTY_ID, new int[]{
                        VehicleAreaWindow.WINDOW_ROW_1_RIGHT}, 30f));
        mService.registerListener(secondSubscribeOptions, mockHandler2);

        verify(mHalService).subscribeProperty(List.of(
                createCarSubscriptionOption(ON_CHANGE_ZONED_PROPERTY_ID, new int[]{
                        VehicleAreaWindow.WINDOW_ROW_1_RIGHT}, 0f),
                createCarSubscriptionOption(CONTINUOUS_ZONED_PROPERTY_ID, new int[]{
                        VehicleAreaWindow.WINDOW_ROW_1_RIGHT}, 30f)
        ));

        clearInvocations(mHalService);

        // Unregister client 1 for on-change [left -> 0f]
        // Since client2 still registered for on-change [left -> 0f], nothing changes.
        mService.unregisterListener(ON_CHANGE_ZONED_PROPERTY_ID, mockHandler1);

        verify(mHalService, never()).subscribeProperty(any());
        verify(mHalService, never()).unsubscribeProperty(anyInt());

        // Unregister client 1 for continuous property, left should be 10 because client 2 registers
        // to left at 10. Right should still be subscribed at 30 and no change.
        mService.unregisterListener(CONTINUOUS_ZONED_PROPERTY_ID, mockHandler1);

        verify(mHalService).subscribeProperty(List.of(
                createCarSubscriptionOption(CONTINUOUS_ZONED_PROPERTY_ID, new int[]{
                        VehicleAreaWindow.WINDOW_ROW_1_LEFT}, 10f)));

        // Unregister client 2 for on-change property, should cause unsubscribe for the property.
        mService.unregisterListener(ON_CHANGE_ZONED_PROPERTY_ID, mockHandler2);

        verify(mHalService).unsubscribeProperty(ON_CHANGE_ZONED_PROPERTY_ID);

        // Unregister client 2 for continuous property, should cause unsubscribe for the property.
        clearInvocations(mHalService);
        mService.unregisterListener(CONTINUOUS_ZONED_PROPERTY_ID, mockHandler2);

        verify(mHalService).unsubscribeProperty(CONTINUOUS_ZONED_PROPERTY_ID);
    }

    @Test
    public void testRegisterListenerWithSubscription_unregisterListener() {
        ICarPropertyEventListener mockHandler1 = mock(ICarPropertyEventListener.class);
        ICarPropertyEventListener mockHandler2 = mock(ICarPropertyEventListener.class);
        IBinder mockBinder1 = mock(IBinder.class);
        IBinder mockBinder2 = mock(IBinder.class);
        when(mockHandler1.asBinder()).thenReturn(mockBinder1);
        when(mockHandler2.asBinder()).thenReturn(mockBinder2);
        CarPropertyValue mockValue = mock(CarPropertyValue.class);
        when(mHalService.getProperty(anyInt(), anyInt())).thenReturn(mockValue);

        // Client 1
        // On-change:
        // [left -> 0f]
        // Continuous:
        // [left -> 20f, right -> 20f]
        List<CarSubscription> firstSubscribeOptions = List.of(
                createCarSubscriptionOption(ON_CHANGE_ZONED_PROPERTY_ID, new int[]{
                        VehicleAreaWindow.WINDOW_ROW_1_LEFT}, 0f),
                createCarSubscriptionOption(CONTINUOUS_ZONED_PROPERTY_ID, new int[]{
                        VehicleAreaWindow.WINDOW_ROW_1_LEFT, VehicleAreaWindow.WINDOW_ROW_1_RIGHT},
                        20f));
        mService.registerListener(firstSubscribeOptions, mockHandler1);

        // Client 2
        // On-change:
        // [left -> 0f (filtered out), right -> 0f]
        // Continuous:
        // [left -> 10f (filtered out), right -> 30f]
        List<CarSubscription> secondSubscribeOptions = List.of(
                createCarSubscriptionOption(ON_CHANGE_ZONED_PROPERTY_ID, new int[]{
                        VehicleAreaWindow.WINDOW_ROW_1_LEFT, VehicleAreaWindow.WINDOW_ROW_1_RIGHT},
                        0f),
                createCarSubscriptionOption(CONTINUOUS_ZONED_PROPERTY_ID, new int[]{
                        VehicleAreaWindow.WINDOW_ROW_1_LEFT}, 10f),
                createCarSubscriptionOption(CONTINUOUS_ZONED_PROPERTY_ID, new int[]{
                        VehicleAreaWindow.WINDOW_ROW_1_RIGHT}, 30f));
        mService.registerListener(secondSubscribeOptions, mockHandler2);

        clearInvocations(mHalService);

        // Unregister client 2 for on-change. This should cause right to be unsubscribed. However,
        // we do not have unsubscribe API for zone, so we will do nothing.
        mService.unregisterListener(ON_CHANGE_ZONED_PROPERTY_ID, mockHandler2);

        verify(mHalService, never()).subscribeProperty(any());
        verify(mHalService, never()).unsubscribeProperty(anyInt());

        // Unregister client 1 for on-change, now no client is registered to on-change.
        mService.unregisterListener(ON_CHANGE_ZONED_PROPERTY_ID, mockHandler1);

        verify(mHalService).unsubscribeProperty(ON_CHANGE_ZONED_PROPERTY_ID);

        // Unregister client 2 for continuous. This should update right from 30f to 20f.
        clearInvocations(mHalService);
        mService.unregisterListener(CONTINUOUS_ZONED_PROPERTY_ID, mockHandler2);

        verify(mHalService).subscribeProperty(List.of(
                createCarSubscriptionOption(CONTINUOUS_ZONED_PROPERTY_ID, new int[]{
                        VehicleAreaWindow.WINDOW_ROW_1_RIGHT}, 20f)));
        verify(mHalService, never()).unsubscribeProperty(anyInt());

        clearInvocations(mHalService);
        // Unregister client 1 for on-change, now no client is registered to continuous.
        mService.unregisterListener(CONTINUOUS_ZONED_PROPERTY_ID, mockHandler1);

        verify(mHalService, never()).subscribeProperty(any());
        verify(mHalService).unsubscribeProperty(CONTINUOUS_ZONED_PROPERTY_ID);
    }

    @Test
    public void testregisterListener_emptyAreaIds() throws Exception {
        ICarPropertyEventListener mockHandler = createMockEventListener();

        assertThrows(IllegalArgumentException.class, () ->
                mService.registerListener(List.of(
                        createCarSubscriptionOption(ON_CHANGE_ZONED_PROPERTY_ID, new int[]{}, 0f)),
                mockHandler));
    }

    @Test
    public void testregisterListener_nullAreaIds() throws Exception {
        ICarPropertyEventListener mockHandler = createMockEventListener();

        assertThrows(IllegalArgumentException.class, () ->
                mService.registerListener(List.of(
                        createCarSubscriptionOption(ON_CHANGE_ZONED_PROPERTY_ID,
                                /* areaId= */ null, 0f)),
                mockHandler));
    }

    @Test
    public void testUnregisterListener_exceptionFromPropertyHalService()
            throws Exception {
        ICarPropertyEventListener mockHandler = createMockEventListener();
        CarPropertyValue mockValue = mock(CarPropertyValue.class);
        when(mHalService.getProperty(anyInt(), anyInt())).thenReturn(mockValue);
        doThrow(new ServiceSpecificException(0)).when(mHalService).unsubscribeProperty(anyInt());

        List<CarSubscription> subscribeOptions = List.of(
                createCarSubscriptionOption(SPEED_ID, new int[]{0}, 20f),
                createCarSubscriptionOption(HVAC_TEMP, new int[]{0}, 0f));

        mService.registerListener(subscribeOptions, mockHandler);

        assertThrows(ServiceSpecificException.class, () ->
                mService.unregisterListener(SPEED_ID, mockHandler));
    }

    @Test
    public void testUnregisterListener_exceptionFromPropertyHalService_retry()
            throws Exception {
        ICarPropertyEventListener mockHandler = createMockEventListener();
        CarPropertyValue mockValue = mock(CarPropertyValue.class);
        when(mHalService.getProperty(anyInt(), anyInt())).thenReturn(mockValue);
        doThrow(new ServiceSpecificException(0)).when(mHalService).unsubscribeProperty(anyInt());

        List<CarSubscription> subscribeOptions = List.of(
                createCarSubscriptionOption(SPEED_ID, new int[]{0}, 20f),
                createCarSubscriptionOption(HVAC_TEMP, new int[]{0}, 0f));

        mService.registerListener(subscribeOptions, mockHandler);

        assertThrows(ServiceSpecificException.class, () ->
                mService.unregisterListener(SPEED_ID, mockHandler));

        // Finish the async get initial value task.
        mService.finishHandlerTasks(/*timeoutInMs=*/ 1000);

        // Simulate the error goes away.
        clearInvocations(mHalService);
        doNothing().when(mHalService).unsubscribeProperty(anyInt());

        mService.unregisterListener(SPEED_ID, mockHandler);

        // The retry request must go to PropertyHalService.
        verify(mHalService).unsubscribeProperty(SPEED_ID);
    }

    @Test
    public void testOnPropertySetError() throws Exception {
        int areaId = 0;
        int propertyId = WRITE_ONLY_INT_PROPERTY_ID;
        CarPropertyValue<Integer> value = new CarPropertyValue<>(
                propertyId, areaId, MIN_INT_VALUE);
        ICarPropertyEventListener mockEventListener = mock(ICarPropertyEventListener.class);
        IBinder mBinder = mock(IBinder.class);
        when(mockEventListener.asBinder()).thenReturn(mBinder);
        mService.setProperty(value, mockEventListener);

        int errorCode = 2;
        mService.onPropertySetError(propertyId, areaId, errorCode);

        verify(mockEventListener).onEvent(mPropertyEventCaptor.capture());

        List<CarPropertyEvent> events = mPropertyEventCaptor.getValue();
        assertThat(events).containsExactly(CarPropertyEvent.createErrorEventWithErrorCode(
                propertyId, areaId, errorCode
        ));
    }

    @Test
    public void testOnPropertySetError_unregisterProperty() throws Exception {
        int areaId = 0;
        int propertyId = WRITE_ONLY_INT_PROPERTY_ID;
        CarPropertyValue<Integer> value = new CarPropertyValue<>(
                propertyId, areaId, MIN_INT_VALUE);
        ICarPropertyEventListener mockEventListener = mock(ICarPropertyEventListener.class);
        IBinder mBinder = mock(IBinder.class);
        when(mockEventListener.asBinder()).thenReturn(mBinder);
        mService.setProperty(value, mockEventListener);

        int errorCode = 2;
        mService.onPropertySetError(propertyId, areaId, errorCode);

        verify(mockEventListener).onEvent(any());
        clearInvocations(mockEventListener);

        // After unregisterListener, the listener must not receive onPropertyError event.
        mService.unregisterListener(propertyId, mockEventListener);
        mService.onPropertySetError(propertyId, areaId, errorCode);

        verify(mockEventListener, never()).onEvent(any());
    }

    private static class EventListener extends ICarPropertyEventListener.Stub{
        private final CarPropertyService mService;
        private List<CarPropertyEvent> mEvents;
        private Exception mException;

        EventListener(CarPropertyService service) {
            mService = service;
        }

        @Override
        public void onEvent(List<CarPropertyEvent> events) throws RemoteException {
            CountDownLatch latch = new CountDownLatch(1);
            new Thread(() -> {
                // Call a function in CarPropertyService to make sure there is no dead lock. This
                // call doesn't actually do anything. We must use a new thread here because
                // the same thread can obtain the same lock again even if there is a dead lock.
                mService.getReadPermission(0);
                latch.countDown();
            }, "onEventThread").start();
            try {
                if (!latch.await(5, TimeUnit.SECONDS)) {
                    mException = new Exception("timeout waiting for getReadPermission, dead lock?");
                    return;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                mException = new Exception("waiting for onEvent thread interrupted");
                return;
            }
            mEvents = events;
        }

        List<CarPropertyEvent> getEvents() throws Exception {
            if (mException != null) {
                throw mException;
            }
            return mEvents;
        }
    }

    @Test
    public void testOnEventCallback_MustNotHaveDeadLock() throws Exception {
        // This test checks that CarPropertyService must not hold any lock while calling
        // ICarPropertyListener's onEvent callback, otherwise it might cause dead lock if
        // the callback calls another function in CarPropertyService that requires the same lock.
        mService.init();

        CarPropertyValue<Float> value = new CarPropertyValue<Float>(HVAC_TEMP, 0, 1.0f);
        when(mHalService.getProperty(HVAC_TEMP, 0)).thenReturn(value);
        EventListener listener = new EventListener(mService);

        mService.registerListener(HVAC_TEMP, /* updateRateHz= */ SENSOR_RATE_ONCHANGE, listener);
        List<CarPropertyEvent> events = List.of(new CarPropertyEvent(0, value));
        mService.onPropertyChange(events);

        List<CarPropertyEvent> actualEvents = listener.getEvents();

        assertThat(actualEvents.size()).isEqualTo(events.size());
        for (int i = 0; i < events.size(); i++) {
            CarPropertyEvent actualEvent = actualEvents.get(i);
            CarPropertyEvent expectedEvent = events.get(i);
            assertThat(actualEvent.getEventType()).isEqualTo(expectedEvent.getEventType());
            assertThat(actualEvent.getErrorCode()).isEqualTo(expectedEvent.getErrorCode());
            CarPropertyValue actualCarPropertyValue = actualEvent.getCarPropertyValue();
            CarPropertyValue expectedCarPropertyValue = expectedEvent.getCarPropertyValue();
            assertThat(actualCarPropertyValue.getPropertyId()).isEqualTo(
                    expectedCarPropertyValue.getPropertyId());
            assertThat(actualCarPropertyValue.getAreaId()).isEqualTo(
                    expectedCarPropertyValue.getAreaId());
            assertThat(actualCarPropertyValue.getStatus()).isEqualTo(
                    expectedCarPropertyValue.getStatus());
            assertThat(actualCarPropertyValue.getTimestamp()).isEqualTo(
                    expectedCarPropertyValue.getTimestamp());
            assertThat(actualCarPropertyValue.getValue()).isEqualTo(
                    expectedCarPropertyValue.getValue());
        }
    }

    @Test
    public void testOnPropertyEventChange_vendorStatusFilteredOut_withoutPermission()
            throws Exception {
        doReturn(PackageManager.PERMISSION_DENIED).when(mContext)
                .checkCallingOrSelfPermission(Car.PERMISSION_READ_PROPERTY_VENDOR_STATUS);

        mService.init();

        int vendorStatus = 1234;
        CarPropertyValue<Float> value = new CarPropertyValue.Builder<Float>(HVAC_TEMP, 0)
                .setTimestampNanos(0)
                .setSystemStatus(CarPropertyValue.STATUS_NOT_AVAILABLE_DISABLED)
                .setVendorStatus(vendorStatus)
                .setValue(0.f)
                .build();

        when(mHalService.getProperty(HVAC_TEMP, 0)).thenReturn(value);

        ICarPropertyEventListener listener = createMockEventListener();
        mService.registerListener(HVAC_TEMP, /* updateRateHz= */ SENSOR_RATE_ONCHANGE, listener);

        // Wait until we get the on property change event for the initial value.
        verify(listener, timeout(DEFAULT_CALLBACK_TIMEOUT)).onEvent(any());
        clearInvocations(listener);

        List<CarPropertyEvent> events = List.of(new CarPropertyEvent(
                CarPropertyEvent.PROPERTY_EVENT_PROPERTY_CHANGE, value));
        mService.onPropertyChange(events);

        verify(listener, timeout(DEFAULT_CALLBACK_TIMEOUT)).onEvent(mPropertyEventCaptor.capture());

        List<CarPropertyEvent> eventList = mPropertyEventCaptor.getValue();
        assertWithMessage("Must receive 1 value event").that(eventList).hasSize(1);
        CarPropertyValue carPropertyValue = eventList.get(0).getCarPropertyValue();

        assertWithMessage("Received expected property value").that(carPropertyValue)
                .isEqualTo(value.cloneWithVendorStatusFiltered());
    }

    @Test
    public void testOnPropertyEventChange_vendorStatusNotFilteredOut_withPermission()
            throws Exception {
        doReturn(PackageManager.PERMISSION_GRANTED).when(mContext)
                .checkCallingOrSelfPermission(Car.PERMISSION_READ_PROPERTY_VENDOR_STATUS);

        mService.init();

        int vendorStatus = 1234;
        CarPropertyValue<Float> value = new CarPropertyValue.Builder<Float>(HVAC_TEMP, 0)
                .setTimestampNanos(0)
                .setSystemStatus(CarPropertyValue.STATUS_NOT_AVAILABLE_DISABLED)
                .setVendorStatus(vendorStatus)
                .setValue(0.f)
                .build();

        when(mHalService.getProperty(HVAC_TEMP, 0)).thenReturn(value);

        ICarPropertyEventListener listener = createMockEventListener();
        mService.registerListener(HVAC_TEMP, /* updateRateHz= */ SENSOR_RATE_ONCHANGE, listener);

        // Wait until we get the on property change event for the initial value.
        verify(listener, timeout(DEFAULT_CALLBACK_TIMEOUT)).onEvent(any());
        clearInvocations(listener);

        List<CarPropertyEvent> events = List.of(new CarPropertyEvent(
                CarPropertyEvent.PROPERTY_EVENT_PROPERTY_CHANGE, value));
        mService.onPropertyChange(events);

        verify(listener, timeout(DEFAULT_CALLBACK_TIMEOUT)).onEvent(mPropertyEventCaptor.capture());

        List<CarPropertyEvent> eventList = mPropertyEventCaptor.getValue();
        assertWithMessage("Must receive 1 value event").that(eventList).hasSize(1);
        CarPropertyValue carPropertyValue = eventList.get(0).getCarPropertyValue();

        assertWithMessage("Received expected property value").that(carPropertyValue)
                .isEqualTo(value);
    }

    @Test
    public void getProperty_throwsExceptionBecauseOfUnsupportedPropertyId() {
        assertThrows(IllegalArgumentException.class,
                () -> mService.getProperty(VehiclePropertyIds.INVALID,
                        VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL));
    }

    @Test
    public void getProperty_throwsExceptionBecausePropertyIsNotReadable() {
        assertThrows(IllegalArgumentException.class,
                () -> mService.getProperty(WRITE_ONLY_INT_PROPERTY_ID,
                        VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL));
    }

    @Test
    public void getProperty_throwsSecurityExceptionIfPlatformDoesNotHavePermissionToRead() {
        assertThrows(SecurityException.class,
                () -> mService.getProperty(VehiclePropertyIds.GEAR_SELECTION, 0));
    }

    @Test
    public void getProperty_throwsSecurityExceptionIfAppDoesNotHavePermissionToRead() {
        when(mHalService.isReadable(mContext, VehiclePropertyIds.GEAR_SELECTION))
                .thenReturn(false);
        assertThrows(SecurityException.class,
                () -> mService.getProperty(VehiclePropertyIds.GEAR_SELECTION, 0));
    }

    @Test
    public void getProperty_throwsExceptionBecauseOfUnsupportedAreaId() {
        assertThrows(IllegalArgumentException.class,
                () -> mService.getProperty(ON_CHANGE_READ_WRITE_PROPERTY_ID,
                        NOT_SUPPORTED_AREA_ID));
    }

    @Test
    public void testGetProperty_vendorErrorCode_withoutPermission() {
        doReturn(PackageManager.PERMISSION_DENIED)
                .when(mContext)
                .checkCallingOrSelfPermission(Car.PERMISSION_READ_PROPERTY_VENDOR_ERROR_CODE);
        int vhalStatusCode = VehicleHalStatusCode.STATUS_NOT_AVAILABLE | (VENDOR_ERROR_CODE << 16);
        doThrow(new ServiceSpecificException(vhalStatusCode))
                .when(mHalService)
                .getProperty(SPEED_ID, 0);

        ServiceSpecificException exception =
                assertThrows(
                        ServiceSpecificException.class, () -> mService.getProperty(SPEED_ID, 0));
        assertThat(CarPropertyErrorCodes.getVhalVendorErrorCode(exception.errorCode))
                .isEqualTo(NO_ERROR);
    }

    @Test
    public void testGetProperty_vendorErrorCode_withPermission() {
        doReturn(PackageManager.PERMISSION_GRANTED)
                .when(mContext)
                .checkCallingOrSelfPermission(Car.PERMISSION_READ_PROPERTY_VENDOR_ERROR_CODE);
        int vhalStatusCode = VehicleHalStatusCode.STATUS_NOT_AVAILABLE | (VENDOR_ERROR_CODE << 16);
        doThrow(new ServiceSpecificException(vhalStatusCode))
                .when(mHalService)
                .getProperty(SPEED_ID, 0);

        ServiceSpecificException exception =
                assertThrows(
                        ServiceSpecificException.class, () -> mService.getProperty(SPEED_ID, 0));
        assertThat(CarPropertyErrorCodes.getVhalVendorErrorCode(exception.errorCode))
                .isEqualTo(VENDOR_ERROR_CODE);
    }

    @Test
    public void setProperty_throwsExceptionBecauseOfNullCarPropertyValue() {
        assertThrows(NullPointerException.class,
                () -> mService.setProperty(null, mICarPropertyEventListener));
    }

    @Test
    public void setProperty_throwsExceptionBecauseOfNullListener() {
        assertThrows(NullPointerException.class, () -> mService.setProperty(
                new CarPropertyValue(ON_CHANGE_READ_WRITE_PROPERTY_ID, GLOBAL_AREA_ID,
                        Integer.MAX_VALUE), null));
    }

    @Test
    public void setProperty_throwsExceptionBecauseOfUnsupportedPropertyId() {
        assertThrows(IllegalArgumentException.class, () -> mService.setProperty(
                new CarPropertyValue(VehiclePropertyIds.INVALID, GLOBAL_AREA_ID, Integer.MAX_VALUE),
                mICarPropertyEventListener));
    }

    @Test
    public void setProperty_throwsExceptionBecausePropertyIsNotWritable() {
        assertThrows(IllegalArgumentException.class, () -> mService.setProperty(
                new CarPropertyValue(CONTINUOUS_READ_ONLY_PROPERTY_ID, GLOBAL_AREA_ID,
                        Integer.MAX_VALUE), mICarPropertyEventListener));
    }

    @Test
    public void setProperty_throwsSecurityExceptionIfPlatformDoesNotHavePermissionToWrite() {
        assertThrows(SecurityException.class, () -> mService.setProperty(
                new CarPropertyValue(NO_PERMISSION_PROPERTY_ID, GLOBAL_AREA_ID, Integer.MAX_VALUE),
                mICarPropertyEventListener));
    }

    @Test
    public void setProperty_throwsSecurityExceptionIfAppDoesNotHavePermissionToWrite() {
        when(mHalService.isWritable(mContext, NO_PERMISSION_PROPERTY_ID))
                .thenReturn(false);
        assertThrows(SecurityException.class, () -> mService.setProperty(
                new CarPropertyValue(NO_PERMISSION_PROPERTY_ID, GLOBAL_AREA_ID, Integer.MAX_VALUE),
                mICarPropertyEventListener));
    }

    @Test
    public void setProperty_throwsExceptionBecauseOfUnsupportedAreaId() {
        assertThrows(IllegalArgumentException.class, () -> mService.setProperty(
                new CarPropertyValue(ON_CHANGE_READ_WRITE_PROPERTY_ID, NOT_SUPPORTED_AREA_ID,
                        Integer.MAX_VALUE), mICarPropertyEventListener));
    }

    @Test
    public void setProperty_throwsExceptionBecauseOfSetValueTypeMismatch() {
        assertThrows(IllegalArgumentException.class, () -> mService.setProperty(
                new CarPropertyValue(WRITE_ONLY_INT_PROPERTY_ID, GLOBAL_AREA_ID, Float.MAX_VALUE),
                mICarPropertyEventListener));
    }

    @Test
    public void setProperty_throwsExceptionIntSetValueTooSmall_noDynamicSupportedValue() {
        when(mFeatureFlags.carPropertySupportedValue()).thenReturn(false);

        assertThrows(IllegalArgumentException.class, () -> mService.setProperty(
                new CarPropertyValue(WRITE_ONLY_INT_PROPERTY_ID, GLOBAL_AREA_ID, MIN_INT_VALUE - 1),
                mICarPropertyEventListener));
    }

    @Test
    public void setProperty_throwsExceptionIntSetValueWithinRange() {
        when(mMinMaxSupportedPropertyValueHelper.getMinValue(any())).thenReturn(
                new RawPropertyValue(MIN_INT_VALUE));
        when(mMinMaxSupportedPropertyValueHelper.getMaxValue(any())).thenReturn(
                new RawPropertyValue(MAX_INT_VALUE));

        // No exception.
        mService.setProperty(
                new CarPropertyValue(WRITE_ONLY_INT_PROPERTY_ID, GLOBAL_AREA_ID, MIN_INT_VALUE + 1),
                mICarPropertyEventListener);
    }

    @Test
    public void setProperty_throwsExceptionIntSetValueTooSmall() {
        when(mMinMaxSupportedPropertyValueHelper.getMinValue(any())).thenReturn(
                new RawPropertyValue(MIN_INT_VALUE));

        assertThrows(IllegalArgumentException.class, () -> mService.setProperty(
                new CarPropertyValue(WRITE_ONLY_INT_PROPERTY_ID, GLOBAL_AREA_ID, MIN_INT_VALUE - 1),
                mICarPropertyEventListener));
    }

    @Test
    public void setProperty_throwsExceptionIntSetValueTooLarge_noDynamicSupportedValue() {
        when(mFeatureFlags.carPropertySupportedValue()).thenReturn(false);

        assertThrows(IllegalArgumentException.class, () -> mService.setProperty(
                new CarPropertyValue(WRITE_ONLY_INT_PROPERTY_ID, GLOBAL_AREA_ID, MAX_INT_VALUE + 1),
                mICarPropertyEventListener));
    }

    @Test
    public void setProperty_throwsExceptionIntSetValueTooLarge() {
        when(mMinMaxSupportedPropertyValueHelper.getMaxValue(any())).thenReturn(
                new RawPropertyValue(MAX_INT_VALUE));

        assertThrows(IllegalArgumentException.class, () -> mService.setProperty(
                new CarPropertyValue(WRITE_ONLY_INT_PROPERTY_ID, GLOBAL_AREA_ID, MAX_INT_VALUE + 1),
                mICarPropertyEventListener));
    }

    @Test
    public void setProperty_throwsExceptionLongSetValueTooSmall_noDynamicSupportedValue() {
        when(mFeatureFlags.carPropertySupportedValue()).thenReturn(false);

        assertThrows(IllegalArgumentException.class, () -> mService.setProperty(
                new CarPropertyValue(WRITE_ONLY_LONG_PROPERTY_ID, GLOBAL_AREA_ID,
                        MIN_LONG_VALUE - 1), mICarPropertyEventListener));
    }

    @Test
    public void setProperty_throwsExceptionLongSetValueTooSmall() {
        when(mMinMaxSupportedPropertyValueHelper.getMinValue(any())).thenReturn(
                new RawPropertyValue(MIN_LONG_VALUE));

        assertThrows(IllegalArgumentException.class, () -> mService.setProperty(
                new CarPropertyValue(WRITE_ONLY_LONG_PROPERTY_ID, GLOBAL_AREA_ID,
                        MIN_LONG_VALUE - 1), mICarPropertyEventListener));
    }

    @Test
    public void setProperty_throwsExceptionLongSetValueTooLarge_noDynamicSupportedValue() {
        when(mFeatureFlags.carPropertySupportedValue()).thenReturn(false);

        assertThrows(IllegalArgumentException.class, () -> mService.setProperty(
                new CarPropertyValue(WRITE_ONLY_LONG_PROPERTY_ID, GLOBAL_AREA_ID,
                        MAX_LONG_VALUE + 1), mICarPropertyEventListener));
    }

    @Test
    public void setProperty_throwsExceptionLongSetValueTooLarge() {
        when(mMinMaxSupportedPropertyValueHelper.getMaxValue(any())).thenReturn(
                new RawPropertyValue(MAX_LONG_VALUE));

        assertThrows(IllegalArgumentException.class, () -> mService.setProperty(
                new CarPropertyValue(WRITE_ONLY_LONG_PROPERTY_ID, GLOBAL_AREA_ID,
                        MAX_LONG_VALUE + 1), mICarPropertyEventListener));
    }

    @Test
    public void setProperty_throwsExceptionFloatSetValueTooSmall_noDynamicSupportedValue() {
        when(mFeatureFlags.carPropertySupportedValue()).thenReturn(false);

        assertThrows(IllegalArgumentException.class, () -> mService.setProperty(
                new CarPropertyValue(WRITE_ONLY_FLOAT_PROPERTY_ID, GLOBAL_AREA_ID,
                        MIN_FLOAT_VALUE - 1), mICarPropertyEventListener));
    }

    @Test
    public void setProperty_throwsExceptionFloatSetValueTooSmall() {
        when(mMinMaxSupportedPropertyValueHelper.getMinValue(any())).thenReturn(
                new RawPropertyValue(MIN_FLOAT_VALUE));

        assertThrows(IllegalArgumentException.class, () -> mService.setProperty(
                new CarPropertyValue(WRITE_ONLY_FLOAT_PROPERTY_ID, GLOBAL_AREA_ID,
                        MIN_FLOAT_VALUE - 1), mICarPropertyEventListener));
    }

    @Test
    public void setProperty_throwsExceptionFloatSetValueTooLarge_noDynamicSupportedValue() {
        when(mFeatureFlags.carPropertySupportedValue()).thenReturn(false);

        assertThrows(IllegalArgumentException.class, () -> mService.setProperty(
                new CarPropertyValue(WRITE_ONLY_FLOAT_PROPERTY_ID, GLOBAL_AREA_ID,
                        MAX_FLOAT_VALUE + 1), mICarPropertyEventListener));
    }

    @Test
    public void setProperty_throwsExceptionFloatSetValueTooLarge() {
        when(mMinMaxSupportedPropertyValueHelper.getMaxValue(any())).thenReturn(
                new RawPropertyValue(MAX_FLOAT_VALUE));

        assertThrows(IllegalArgumentException.class, () -> mService.setProperty(
                new CarPropertyValue(WRITE_ONLY_FLOAT_PROPERTY_ID, GLOBAL_AREA_ID,
                        MAX_FLOAT_VALUE + 1), mICarPropertyEventListener));
    }

    @Test
    public void setProperty_setNotSupportedValue_noDynamicSupportedValue() {
        when(mFeatureFlags.carPropertySupportedValue()).thenReturn(false);

        assertThrows(IllegalArgumentException.class, () -> mService.setProperty(
                new CarPropertyValue(WRITE_ONLY_ENUM_PROPERTY_ID, GLOBAL_AREA_ID,
                        UNSUPPORTED_ENUM_VALUE), mICarPropertyEventListener));

        // No exception
        mService.setProperty(
                new CarPropertyValue(WRITE_ONLY_ENUM_PROPERTY_ID, GLOBAL_AREA_ID,
                        SUPPORTED_ENUM_VALUES.get(0)), mICarPropertyEventListener);
    }

    @Test
    public void setProperty_setNotSupportedValue_intValue() {
        List<RawPropertyValue> supportedValues = new ArrayList<>();
        for (int i = 0; i < SUPPORTED_ENUM_VALUES.size(); i++) {
            supportedValues.add(new RawPropertyValue(SUPPORTED_ENUM_VALUES.get(i)));
        }

        when(mHalService.getSupportedValuesList(anyInt(), anyInt(), any())).thenReturn(
                supportedValues);

        assertThrows(IllegalArgumentException.class, () -> mService.setProperty(
                new CarPropertyValue(WRITE_ONLY_ENUM_PROPERTY_ID, GLOBAL_AREA_ID,
                        UNSUPPORTED_ENUM_VALUE), mICarPropertyEventListener));

        // No exception
        mService.setProperty(
                new CarPropertyValue(WRITE_ONLY_ENUM_PROPERTY_ID, GLOBAL_AREA_ID,
                        SUPPORTED_ENUM_VALUES.get(0)), mICarPropertyEventListener);
    }

    @Test
    public void setProperty_setNotSupportedValue_longValue() {
        int propId = WRITE_ONLY_LONG_PROPERTY_ID;
        List<RawPropertyValue> supportedValues = List.of(
                new RawPropertyValue(1L), new RawPropertyValue(2L));
        // Change the config to set HasSupportedValuesList to true.
        mConfigs.put(propId, CarPropertyConfig.newBuilder(Long.class,
                propId, VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL, 1)
                .addAreaIdConfig(new AreaIdConfig.Builder<Long>(
                        CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_WRITE, GLOBAL_AREA_ID)
                        .setHasSupportedValuesList(true).build())
                .setAccess(CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_WRITE)
                .build());

        when(mHalService.getSupportedValuesList(anyInt(), anyInt(), any())).thenReturn(
                supportedValues);

        assertThrows(IllegalArgumentException.class, () -> mService.setProperty(
                new CarPropertyValue(propId, GLOBAL_AREA_ID, 3L),
                mICarPropertyEventListener));

        // No exception
        mService.setProperty(
                new CarPropertyValue(propId, GLOBAL_AREA_ID, 2L),
                mICarPropertyEventListener);
    }

    @Test
    public void setProperty_setNotSupportedValue_floatValue() {
        int propId = WRITE_ONLY_FLOAT_PROPERTY_ID;
        List<RawPropertyValue> supportedValues = List.of(
                new RawPropertyValue(1.f), new RawPropertyValue(2.f));
        // Change the config to set HasSupportedValuesList to true.
        mConfigs.put(propId, CarPropertyConfig.newBuilder(Float.class,
                propId, VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL, 1)
                .addAreaIdConfig(new AreaIdConfig.Builder<Float>(
                        CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_WRITE, GLOBAL_AREA_ID)
                        .setHasSupportedValuesList(true).build())
                .setAccess(CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_WRITE)
                .build());

        when(mHalService.getSupportedValuesList(anyInt(), anyInt(), any())).thenReturn(
                supportedValues);

        assertThrows(IllegalArgumentException.class, () -> mService.setProperty(
                new CarPropertyValue(propId, GLOBAL_AREA_ID, 1.5f),
                mICarPropertyEventListener));

        // No exception, the value to set might not be exactly the same as the supported value.
        mService.setProperty(
                new CarPropertyValue(propId, GLOBAL_AREA_ID, 1 / 3.f * 3.f),
                mICarPropertyEventListener);
    }

    @Test
    public void setProperty_throwsExceptionBecauseOfSetValueIsErrorStateEnum() {
        assertThrows(IllegalArgumentException.class, () -> mService.setProperty(
                new CarPropertyValue(WRITE_ONLY_OTHER_ENUM_PROPERTY_ID, GLOBAL_AREA_ID,
                        SUPPORTED_ERROR_STATE_ENUM_VALUE), mICarPropertyEventListener));
    }

    @Test
    public void setProperty_throwsExceptionBecauseOfSetValueIsOtherStateEnum() {
        assertThrows(IllegalArgumentException.class, () -> mService.setProperty(
                new CarPropertyValue(WRITE_ONLY_OTHER_ENUM_PROPERTY_ID, GLOBAL_AREA_ID,
                        SUPPORTED_OTHER_STATE_ENUM_VALUE), mICarPropertyEventListener));
    }

    @Test
    public void testSetProperty_vendorErrorCode_withoutPermission() {
        doReturn(PackageManager.PERMISSION_DENIED)
                .when(mContext)
                .checkCallingOrSelfPermission(Car.PERMISSION_READ_PROPERTY_VENDOR_ERROR_CODE);
        int vhalStatusCode = VehicleHalStatusCode.STATUS_NOT_AVAILABLE | (VENDOR_ERROR_CODE << 16);
        doThrow(new ServiceSpecificException(vhalStatusCode)).when(mHalService).setProperty(any());

        ServiceSpecificException exception =
                assertThrows(
                        ServiceSpecificException.class,
                        () ->
                                mService.setProperty(
                                        new CarPropertyValue(
                                                WRITE_ONLY_INT_PROPERTY_ID,
                                                GLOBAL_AREA_ID,
                                                Integer.valueOf(11)),
                                        mICarPropertyEventListener));
        assertThat(CarPropertyErrorCodes.getVhalVendorErrorCode(exception.errorCode))
                .isEqualTo(NO_ERROR);
    }

    @Test
    public void testSetProperty_vendorErrorCode_withPermission() {
        doReturn(PackageManager.PERMISSION_GRANTED)
                .when(mContext)
                .checkCallingOrSelfPermission(Car.PERMISSION_READ_PROPERTY_VENDOR_ERROR_CODE);
        int vhalStatusCode = VehicleHalStatusCode.STATUS_NOT_AVAILABLE | (VENDOR_ERROR_CODE << 16);
        doThrow(new ServiceSpecificException(vhalStatusCode)).when(mHalService).setProperty(any());

        ServiceSpecificException exception =
                assertThrows(
                        ServiceSpecificException.class,
                        () ->
                                mService.setProperty(
                                        new CarPropertyValue(
                                                WRITE_ONLY_INT_PROPERTY_ID,
                                                GLOBAL_AREA_ID,
                                                Integer.valueOf(11)),
                                        mICarPropertyEventListener));
        assertThat(CarPropertyErrorCodes.getVhalVendorErrorCode(exception.errorCode))
                .isEqualTo(VENDOR_ERROR_CODE);
    }

    @Test
    public void registerListener_throwsExceptionBecauseOfNullListener() {
        assertThrows(NullPointerException.class,
                () -> mService.registerListener(ON_CHANGE_READ_WRITE_PROPERTY_ID,
                        CarPropertyManager.SENSOR_RATE_NORMAL,
                        /* carPropertyEventListener= */ null));
    }

    @Test
    public void registerListener_throwsExceptionBecauseOfUnsupportedPropertyId() {
        assertThrows(IllegalArgumentException.class,
                () -> mService.registerListener(VehiclePropertyIds.INVALID,
                        CarPropertyManager.SENSOR_RATE_NORMAL, mICarPropertyEventListener));
    }

    @Test
    public void registerListener_throwsExceptionBecausePropertyIsNotReadable() {
        assertThrows(IllegalArgumentException.class,
                () -> mService.registerListener(WRITE_ONLY_INT_PROPERTY_ID,
                        CarPropertyManager.SENSOR_RATE_NORMAL, mICarPropertyEventListener));
    }

    @Test
    public void registerListener_throwsSecurityExceptionIfPlatformDoesNotHavePermissionToRead() {
        assertThrows(SecurityException.class,
                () -> mService.registerListener(NO_PERMISSION_PROPERTY_ID, 0,
                        mICarPropertyEventListener));
    }

    @Test
    public void registerListener_throwsSecurityExceptionIfAppDoesNotHavePermissionToRead() {
        when(mHalService.isReadable(mContext, NO_PERMISSION_PROPERTY_ID))
                .thenReturn(false);
        assertThrows(SecurityException.class,
                () -> mService.registerListener(NO_PERMISSION_PROPERTY_ID, 0,
                        mICarPropertyEventListener));
    }

    @Test
    public void registerListener_updatesRateForNonContinuousProperty() {
        mService.registerListener(ON_CHANGE_READ_WRITE_PROPERTY_ID,
                CarPropertyManager.SENSOR_RATE_FAST, mICarPropertyEventListener);
        verify(mHalService).subscribeProperty(List.of(createCarSubscriptionOption(
                ON_CHANGE_READ_WRITE_PROPERTY_ID, new int[]{0}, SENSOR_RATE_ONCHANGE)));
    }

    @Test
    public void registerListener_VurDefaultOn() {
        mService.registerListener(CONTINUOUS_READ_ONLY_PROPERTY_ID, MIN_SAMPLE_RATE,
                mICarPropertyEventListener);

        verify(mHalService).subscribeProperty(List.of(createCarSubscriptionOption(
                CONTINUOUS_READ_ONLY_PROPERTY_ID, new int[]{0}, MIN_SAMPLE_RATE,
                /* enableVur= */ true, /* resolution */ 0.0f)));
    }

    @Test
    public void registerListener_VurExplicitOn() {
        mService.registerListener(CONTINUOUS_READ_ONLY_PROPERTY_ID, MIN_SAMPLE_RATE,
                /* enableVariableUpdateRate= */ true,
                mICarPropertyEventListener);

        verify(mHalService).subscribeProperty(List.of(createCarSubscriptionOption(
                CONTINUOUS_READ_ONLY_PROPERTY_ID, new int[]{0}, MIN_SAMPLE_RATE,
                /* enableVur= */ true, /* resolution */ 0.0f)));
    }

    @Test
    public void registerListener_VurExplicitOff() {
        mService.registerListener(CONTINUOUS_READ_ONLY_PROPERTY_ID, MIN_SAMPLE_RATE,
                /* enableVariableUpdateRate= */ false,
                mICarPropertyEventListener);

        verify(mHalService).subscribeProperty(List.of(createCarSubscriptionOption(
                CONTINUOUS_READ_ONLY_PROPERTY_ID, new int[]{0}, MIN_SAMPLE_RATE,
                /* enableVur= */ false, /* resolution */ 0.0f)));
    }

    @Test
    public void registerListener_VurFalseWhenFeatureOff() {
        when(mFeatureFlags.variableUpdateRate()).thenReturn(false);

        mService.registerListener(CONTINUOUS_READ_ONLY_PROPERTY_ID, MIN_SAMPLE_RATE,
                mICarPropertyEventListener);

        verify(mHalService).subscribeProperty(List.of(createCarSubscriptionOption(
                CONTINUOUS_READ_ONLY_PROPERTY_ID, new int[]{0}, MIN_SAMPLE_RATE,
                /* enableVur= */ false, /* resolution */ 0.0f)));
    }

    @Test
    public void registerListener_Resolution() {
        mService.registerListener(CONTINUOUS_READ_ONLY_PROPERTY_ID, MIN_SAMPLE_RATE,
                /* enableVariableUpdateRate= */ true, /* resolution */ 1.0f,
                mICarPropertyEventListener);

        verify(mHalService).subscribeProperty(List.of(createCarSubscriptionOption(
                CONTINUOUS_READ_ONLY_PROPERTY_ID, new int[]{0}, MIN_SAMPLE_RATE,
                /* enableVur= */ true, /* resolution */ 1.0f)));
    }

    @Test
    public void registerListener_updatesRateToMinForContinuousProperty() {
        mService.registerListener(CONTINUOUS_READ_ONLY_PROPERTY_ID, MIN_SAMPLE_RATE - 1,
                mICarPropertyEventListener);
        verify(mHalService).subscribeProperty(List.of(createCarSubscriptionOption(
                CONTINUOUS_READ_ONLY_PROPERTY_ID, new int[]{0}, MIN_SAMPLE_RATE,
                /* enableVur= */ true, /* resolution */ 0.0f)));
    }

    @Test
    public void registerListener_updatesRateToMaxForContinuousProperty() {
        mService.registerListener(CONTINUOUS_READ_ONLY_PROPERTY_ID, MAX_SAMPLE_RATE + 1,
                mICarPropertyEventListener);
        verify(mHalService).subscribeProperty(List.of(createCarSubscriptionOption(
                CONTINUOUS_READ_ONLY_PROPERTY_ID, new int[]{0}, MAX_SAMPLE_RATE,
                /* enableVur= */ true, /* resolution */ 0.0f)));
    }

    @Test
    public void registerListenerSafe_VurExplicitOn() {
        mService.registerListenerSafe(CONTINUOUS_READ_ONLY_PROPERTY_ID, MIN_SAMPLE_RATE,
                /* enableVariableUpdateRate= */ true,
                mICarPropertyEventListener);

        verify(mHalService).subscribeProperty(List.of(createCarSubscriptionOption(
                CONTINUOUS_READ_ONLY_PROPERTY_ID, new int[]{0}, MIN_SAMPLE_RATE,
                /* enableVur= */ true, /* resolution */ 0.0f)));
    }

    @Test
    public void registerListenerSafe_returnsTrueWhenSuccessful() {
        assertThat(mService.registerListenerSafe(ON_CHANGE_READ_WRITE_PROPERTY_ID,
                CarPropertyManager.SENSOR_RATE_NORMAL, mICarPropertyEventListener)).isTrue();
    }

    @Test
    public void registerListenerSafe_noExceptionBecauseOfUnsupportedPropertyIdAndReturnsFalse() {
        assertThat(mService.registerListenerSafe(VehiclePropertyIds.INVALID,
                CarPropertyManager.SENSOR_RATE_NORMAL, mICarPropertyEventListener)).isFalse();
    }

    @Test
    public void unregisterListener_throwsExceptionBecauseOfNullListener() {
        assertThrows(NullPointerException.class,
                () -> mService.unregisterListener(ON_CHANGE_READ_WRITE_PROPERTY_ID,
                        /* iCarPropertyEventListener= */ null));
    }

    @Test
    public void unregisterListener_throwsExceptionBecauseOfUnsupportedPropertyId() {
        assertThrows(IllegalArgumentException.class,
                () -> mService.unregisterListener(VehiclePropertyIds.INVALID,
                        mICarPropertyEventListener));
    }

    @Test
    public void unregisterListenerSafe_returnsTrueWhenSuccessful() {
        assertThat(mService.unregisterListenerSafe(ON_CHANGE_READ_WRITE_PROPERTY_ID,
                mICarPropertyEventListener)).isTrue();
    }

    @Test
    public void unregisterListenerSafe_noExceptionBecauseOfUnsupportedPropertyIdAndReturnsFalse() {
        assertThat(mService.unregisterListenerSafe(VehiclePropertyIds.INVALID,
                mICarPropertyEventListener)).isFalse();
    }



    // Test that limited number of sync operations are allowed at once.
    @Test
    public void testSyncOperationLimit() throws Exception {
        CountDownLatch startCd = new CountDownLatch(16);
        CountDownLatch finishCd = new CountDownLatch(16);
        CountDownLatch returnCd = new CountDownLatch(1);
        when(mHalService.getProperty(CONTINUOUS_READ_ONLY_PROPERTY_ID, 0))
                .thenReturn(new CarPropertyValue(HVAC_TEMP, /* areaId= */ 0, Float.valueOf(11f)));
        doAnswer((invocation) -> {
            // Notify the operation has started.
            startCd.countDown();

            Log.d(TAG, "simulate sync operation ongoing, waiting for signal before finish.");

            // Wait for the signal before finishing the operation.
            returnCd.await(10, TimeUnit.SECONDS);
            return null;
        }).when(mHalService).setProperty(any());
        doReturn(PackageManager.PERMISSION_DENIED)
                .when(mContext)
                .checkCallingOrSelfPermission(Car.PERMISSION_READ_PROPERTY_VENDOR_ERROR_CODE);

        runWithSyncOperationLimit(startCd, finishCd, returnCd, () -> {
            // The 17th request must throw exception.
            Exception e = assertThrows(ServiceSpecificException.class, () -> mService.getProperty(
                    CONTINUOUS_READ_ONLY_PROPERTY_ID, /* areaId= */ 0));
            assertThat(((ServiceSpecificException) e).errorCode).isEqualTo(SYNC_OP_LIMIT_TRY_AGAIN);
        });
    }

    @Test
    public void getSupportedNoReadPermPropIds() throws Exception {
        int invalidPropertyID = -1;
        assertThat(mService.getSupportedNoReadPermPropIds(new int[] {
                CONTINUOUS_READ_ONLY_PROPERTY_ID, WRITE_ONLY_INT_PROPERTY_ID, invalidPropertyID
        })).isEqualTo(new int[]{WRITE_ONLY_INT_PROPERTY_ID});
    }

    @Test
    public void isSupportedAndHasWritePermissionOnly_unsupported() throws Exception {
        assertThat(mService.isSupportedAndHasWritePermissionOnly(-1)).isFalse();
    }

    @Test
    public void isSupportedAndHasWritePermissionOnly_writeOnly() throws Exception {
        assertThat(mService.isSupportedAndHasWritePermissionOnly(WRITE_ONLY_INT_PROPERTY_ID))
                .isTrue();
    }

    @Test
    public void isSupportedAndHasWritePermissionOnly_readOnly() throws Exception {
        assertThat(mService.isSupportedAndHasWritePermissionOnly(CONTINUOUS_READ_ONLY_PROPERTY_ID))
                .isFalse();
    }

    @Test
    public void testGetAndDispatchInitialValue() throws Exception {
        ICarPropertyEventListener mockHandler = createMockEventListener();
        long timestampNanos = Duration.ofSeconds(1).toNanos();
        CarPropertyValue<Float> speedValue = new CarPropertyValue<>(
                SPEED_ID, 0, timestampNanos, 0f);
        when(mHalService.getProperty(SPEED_ID, 0)).thenReturn(speedValue);
        CarPropertyValue<Float> hvacValue = new CarPropertyValue<>(
                HVAC_TEMP, 0, timestampNanos, 0f);
        when(mHalService.getProperty(HVAC_TEMP, 0)).thenReturn(hvacValue);

        PropIdAreaId propIdAreaId1 = newPropIdAreaId(SPEED_ID, 0);
        PropIdAreaId propIdAreaId2 = newPropIdAreaId(HVAC_TEMP, 0);
        mService.getAndDispatchInitialValue(List.of(propIdAreaId1, propIdAreaId2), mockHandler);

        // Verify the two initial value responses arrive.
        verify(mockHandler, timeout(DEFAULT_CALLBACK_TIMEOUT)).onEvent(
                mPropertyEventCaptor.capture());
        List<CarPropertyEvent> eventList = mPropertyEventCaptor.getValue();
        assertWithMessage("Must receive two initial value events").that(eventList).hasSize(2);
        List<CarPropertyValue> eventValues = new ArrayList<>();
        for (int i = 0; i < eventList.size(); i++) {
            eventValues.add(eventList.get(i).getCarPropertyValue());
        }
        assertWithMessage("Received expected value events").that(
                eventValues).containsExactly(speedValue, hvacValue);
    }

    @Test
    public void testGetAndDispatchInitialValue_mustNotFilterEvents() throws Exception {
        ICarPropertyEventListener mockHandler = createMockEventListener();
        long timestampNanos = Duration.ofSeconds(1).toNanos();
        CarPropertyValue<Float> speedValue = new CarPropertyValue<>(
                SPEED_ID, 0, timestampNanos, 0f);
        when(mHalService.getProperty(SPEED_ID, 0)).thenReturn(speedValue);

        PropIdAreaId propIdAreaId = newPropIdAreaId(SPEED_ID, 0);
        // Two initial value requests must cause two callbacks. The events must not be filtered.
        mService.getAndDispatchInitialValue(List.of(propIdAreaId), mockHandler);
        mService.getAndDispatchInitialValue(List.of(propIdAreaId), mockHandler);

        // Verify the two initial value responses arrive.
        verify(mockHandler, timeout(DEFAULT_CALLBACK_TIMEOUT).times(2)).onEvent(any());
    }

    @Test
    public void testGetAndDispatchInitialValue_serviceSpecificException_flagDisabled()
            throws Exception {
        when(mFeatureFlags.carPropertyStatusDetailedNotAvailable()).thenReturn(false);

        List<Integer> statusCodes =
                List.of(
                        VehicleHalStatusCode.STATUS_NOT_AVAILABLE,
                        VehicleHalStatusCode.STATUS_NOT_AVAILABLE_DISABLED,
                        VehicleHalStatusCode.STATUS_NOT_AVAILABLE_SPEED_LOW,
                        VehicleHalStatusCode.STATUS_NOT_AVAILABLE_SPEED_HIGH,
                        VehicleHalStatusCode.STATUS_NOT_AVAILABLE_POOR_VISIBILITY,
                        VehicleHalStatusCode.STATUS_NOT_AVAILABLE_SAFETY,
                        VehicleHalStatusCode.STATUS_NOT_AVAILABLE_SUBSYSTEM_NOT_CONNECTED);

        for (int statusCode : statusCodes) {
            ICarPropertyEventListener mockHandler = createMockEventListener();
            doThrow(new ServiceSpecificException(statusCode))
                    .when(mHalService)
                    .getProperty(SPEED_ID, 0);

            mService.getAndDispatchInitialValue(List.of(newPropIdAreaId(SPEED_ID, 0)), mockHandler);

            verify(mockHandler, timeout(DEFAULT_CALLBACK_TIMEOUT))
                    .onEvent(mPropertyEventCaptor.capture());

            List<CarPropertyEvent> eventList = mPropertyEventCaptor.getValue();

            assertThat(eventList).hasSize(1);
            assertThat(eventList.get(0).getCarPropertyValue().getPropertyStatus())
                    .isEqualTo(CarPropertyValue.STATUS_UNAVAILABLE);
        }
    }

    @Test
    public void testGetAndDispatchInitialValue_serviceSpecificException_flagEnabled()
            throws Exception {
        SparseIntArray statusCodeToCarPropertyStatus = new SparseIntArray();
        statusCodeToCarPropertyStatus.put(
                VehicleHalStatusCode.STATUS_INTERNAL_ERROR,
                CarPropertyValue.STATUS_ERROR);
        statusCodeToCarPropertyStatus.put(
                VehicleHalStatusCode.STATUS_NOT_AVAILABLE,
                CarPropertyValue.STATUS_NOT_AVAILABLE_GENERAL);
        statusCodeToCarPropertyStatus.put(
                VehicleHalStatusCode.STATUS_NOT_AVAILABLE_DISABLED,
                CarPropertyValue.STATUS_NOT_AVAILABLE_DISABLED);
        statusCodeToCarPropertyStatus.put(
                VehicleHalStatusCode.STATUS_NOT_AVAILABLE_SPEED_LOW,
                CarPropertyValue.STATUS_NOT_AVAILABLE_SPEED_LOW);
        statusCodeToCarPropertyStatus.put(
                VehicleHalStatusCode.STATUS_NOT_AVAILABLE_SPEED_HIGH,
                CarPropertyValue.STATUS_NOT_AVAILABLE_SPEED_HIGH);
        statusCodeToCarPropertyStatus.put(
                VehicleHalStatusCode.STATUS_NOT_AVAILABLE_POOR_VISIBILITY,
                CarPropertyValue.STATUS_NOT_AVAILABLE_POOR_VISIBILITY);
        statusCodeToCarPropertyStatus.put(
                VehicleHalStatusCode.STATUS_NOT_AVAILABLE_SAFETY,
                CarPropertyValue.STATUS_NOT_AVAILABLE_SAFETY);
        statusCodeToCarPropertyStatus.put(
                VehicleHalStatusCode.STATUS_NOT_AVAILABLE_SUBSYSTEM_NOT_CONNECTED,
                CarPropertyValue.STATUS_NOT_AVAILABLE_SUBSYSTEM_NOT_CONNECTED);

        for (int i = 0; i < statusCodeToCarPropertyStatus.size(); i++) {
            int statusCode = statusCodeToCarPropertyStatus.keyAt(i);
            int carPropertyStatus = statusCodeToCarPropertyStatus.valueAt(i);
            ICarPropertyEventListener mockHandler = createMockEventListener();
            doThrow(new ServiceSpecificException(statusCode))
                    .when(mHalService)
                    .getProperty(SPEED_ID, 0);

            mService.getAndDispatchInitialValue(List.of(newPropIdAreaId(SPEED_ID, 0)), mockHandler);

            verify(mockHandler, timeout(DEFAULT_CALLBACK_TIMEOUT))
                    .onEvent(mPropertyEventCaptor.capture());

            List<CarPropertyEvent> eventList = mPropertyEventCaptor.getValue();

            assertThat(eventList).hasSize(1);
            assertThat(eventList.get(0).getCarPropertyValue().getPropertyStatus())
                    .isEqualTo(carPropertyStatus);
        }
    }

    @Test
    public void testGetAndDispatchInitialValue_serviceSpecificException_withVendorStatusPermission()
            throws Exception {
        doReturn(PackageManager.PERMISSION_GRANTED)
                .when(mContext)
                .checkCallingOrSelfPermission(Car.PERMISSION_READ_PROPERTY_VENDOR_STATUS);
        int vhalStatusCode = VehicleHalStatusCode.STATUS_INTERNAL_ERROR | (VENDOR_ERROR_CODE << 16);
        ICarPropertyEventListener mockHandler = createMockEventListener();
        doThrow(new ServiceSpecificException(vhalStatusCode))
                .when(mHalService)
                .getProperty(SPEED_ID, 0);

        mService.getAndDispatchInitialValue(List.of(newPropIdAreaId(SPEED_ID, 0)), mockHandler);

        verify(mockHandler, timeout(DEFAULT_CALLBACK_TIMEOUT))
                .onEvent(mPropertyEventCaptor.capture());

        List<CarPropertyEvent> eventList = mPropertyEventCaptor.getValue();

        assertThat(eventList).hasSize(1);
        assertThat(
                        eventList
                                .get(0)
                                .getCarPropertyValue()
                                .cloneWithPermissionToReadPropertyVendorStatus()
                                .getPropertyVendorStatus())
                .isEqualTo(VENDOR_ERROR_CODE);
    }

    @Test
    public void
            testGetAndDispatchInitialValue_serviceSpecificException_withoutVendorStatusPermission()
                    throws Exception {
        doReturn(PackageManager.PERMISSION_DENIED)
                .when(mContext)
                .checkCallingOrSelfPermission(Car.PERMISSION_READ_PROPERTY_VENDOR_STATUS);
        int vhalStatusCode = VehicleHalStatusCode.STATUS_INTERNAL_ERROR | (VENDOR_ERROR_CODE << 16);
        ICarPropertyEventListener mockHandler = createMockEventListener();
        doThrow(new ServiceSpecificException(vhalStatusCode))
                .when(mHalService)
                .getProperty(SPEED_ID, 0);

        mService.getAndDispatchInitialValue(List.of(newPropIdAreaId(SPEED_ID, 0)), mockHandler);

        verify(mockHandler, timeout(DEFAULT_CALLBACK_TIMEOUT))
                .onEvent(mPropertyEventCaptor.capture());

        List<CarPropertyEvent> eventList = mPropertyEventCaptor.getValue();

        assertThat(eventList).hasSize(1);
        assertThat(
                        eventList
                                .get(0)
                                .getCarPropertyValue()
                                .cloneWithPermissionToReadPropertyVendorStatus()
                                .getPropertyVendorStatus())
                .isEqualTo(NO_ERROR);
    }

    @Test
    public void testGetMinMaxSupportedValue() throws Exception {
        MinMaxSupportedPropertyValue minMaxSupportedPropertyValue = mock(
                MinMaxSupportedPropertyValue.class);
        ArgumentCaptor<AreaIdConfig> areaIdConfigCaptor = ArgumentCaptor.forClass(
                AreaIdConfig.class);
        when(mHalService.getMinMaxSupportedValue(eq(SPEED_ID), eq(0),
                areaIdConfigCaptor.capture())).thenReturn(minMaxSupportedPropertyValue);

        expectThat(mService.getMinMaxSupportedValue(SPEED_ID, 0)).isEqualTo(
                minMaxSupportedPropertyValue);
        expectThat(areaIdConfigCaptor.getValue().getMinValue()).isEqualTo(TEST_SPEED_MIN_VALUE);
        expectThat(areaIdConfigCaptor.getValue().getMaxValue()).isNull();
    }

    @Test
    public void testGetMinMaxSupportedValue_propertyIdNotSupported() throws Exception {
        int invalidPropertyID = -1;

        assertThrows(IllegalArgumentException.class, () ->
                mService.getMinMaxSupportedValue(invalidPropertyID, 0));
    }

    @Test
    public void testGetMinMaxSupportedValue_areaIdNotSupported() throws Exception {
        assertThrows(IllegalArgumentException.class, () ->
                mService.getMinMaxSupportedValue(SPEED_ID, 1));
    }

    @Test
    public void testGetMinMaxSupportedValue_noPermission() throws Exception {
        when(mHalService.isReadable(mContext, SPEED_ID)).thenReturn(false);
        when(mHalService.isWritable(mContext, SPEED_ID)).thenReturn(false);

        assertThrows(SecurityException.class, () ->
                mService.getMinMaxSupportedValue(SPEED_ID, 0));
    }

    @Test
    public void testGetSupportedValuesList() throws Exception {
        List<RawPropertyValue> supportedValuesList = mock(List.class);
        ArgumentCaptor<AreaIdConfig> areaIdConfigCaptor = ArgumentCaptor.forClass(
                AreaIdConfig.class);
        when(mHalService.getSupportedValuesList(eq(SPEED_ID), eq(0),
                areaIdConfigCaptor.capture())).thenReturn(supportedValuesList);

        expectThat(mService.getSupportedValuesList(SPEED_ID, 0)).isEqualTo(supportedValuesList);
        expectThat(areaIdConfigCaptor.getValue().getMinValue()).isEqualTo(TEST_SPEED_MIN_VALUE);
        expectThat(areaIdConfigCaptor.getValue().getMaxValue()).isNull();
    }

    @Test
    public void testGetSupportedValuesList_propertyIdNotSupported() throws Exception {
        int invalidPropertyID = -1;

        assertThrows(IllegalArgumentException.class, () ->
                mService.getSupportedValuesList(invalidPropertyID, 0));
    }

    @Test
    public void testGetSupportedValuesList_areaIdNotSupported() throws Exception {
        assertThrows(IllegalArgumentException.class, () ->
                mService.getSupportedValuesList(SPEED_ID, 1));
    }

    @Test
    public void testGetSupportedValuesList_noPermission() throws Exception {
        when(mHalService.isReadable(mContext, SPEED_ID)).thenReturn(false);
        when(mHalService.isWritable(mContext, SPEED_ID)).thenReturn(false);

        assertThrows(SecurityException.class, () ->
                mService.getSupportedValuesList(SPEED_ID, 0));
    }

    @Test
    public void testRegisterSupportedValuesChangeCallback() throws Exception {
        var propIdAreaIds = List.of(newPropIdAreaId(SPEED_ID, 0));

        mService.registerSupportedValuesChangeCallback(propIdAreaIds,
                mSupportedValuesChangeCallback);

        verify(mHalService).registerSupportedValuesChangeCallback(propIdAreaIds,
                mSupportedValuesChangeCallback);
    }

    @Test
    public void testRegisterSupportedValuesChangeCallback_propertyIdNotSupported()
            throws Exception {
        assertThrows(IllegalArgumentException.class, () -> {
            mService.registerSupportedValuesChangeCallback(List.of(newPropIdAreaId(-1, 0)),
                    mSupportedValuesChangeCallback);
        });
    }

    @Test
    public void testRegisterSupportedValuesChangeCallback_areaIdNotSupported()
            throws Exception {
        assertThrows(IllegalArgumentException.class, () -> {
            mService.registerSupportedValuesChangeCallback(List.of(newPropIdAreaId(SPEED_ID, -1)),
                    mSupportedValuesChangeCallback);
        });
    }

    @Test
    public void testRegisterSupportedValuesChangeCallback_noPermission()
            throws Exception {
        when(mHalService.isReadable(mContext, SPEED_ID)).thenReturn(false);
        when(mHalService.isWritable(mContext, SPEED_ID)).thenReturn(false);

        assertThrows(SecurityException.class, () -> {
            mService.registerSupportedValuesChangeCallback(List.of(newPropIdAreaId(SPEED_ID, 0)),
                    mSupportedValuesChangeCallback);
        });
    }

    @Test
    public void testUnregisterSupportedValuesChangeCallback() {
        var propIdAreaIds = List.of(newPropIdAreaId(SPEED_ID, 0));

        mService.unregisterSupportedValuesChangeCallback(propIdAreaIds,
                mSupportedValuesChangeCallback);

        verify(mHalService).unregisterSupportedValuesChangeCallback(propIdAreaIds,
                mSupportedValuesChangeCallback);
    }

    private static PropIdAreaId newPropIdAreaId(int propId, int areaId) {
        PropIdAreaId propIdAreaId = new PropIdAreaId();
        propIdAreaId.propId = propId;
        propIdAreaId.areaId = areaId;
        return propIdAreaId;
    }

    /** Creates a {@code CarSubscription} with Vur off. */
    private static CarSubscription createCarSubscriptionOption(int propertyId,
            int[] areaId, float updateRateHz) {
        return createCarSubscriptionOption(propertyId, areaId, updateRateHz,
                /* enableVur= */ false, /*resolution*/ 0.0f);
    }

    /** Creates a {@code CarSubscription}. */
    private static CarSubscription createCarSubscriptionOption(int propertyId,
            int[] areaId, float updateRateHz, boolean enableVur) {
        return createCarSubscriptionOption(propertyId, areaId, updateRateHz,
                enableVur, /*resolution*/ 0.0f);
    }

    /** Creates a {@code CarSubscription}. */
    private static CarSubscription createCarSubscriptionOption(int propertyId,
            int[] areaId, float updateRateHz, boolean enableVur, float resolution) {
        CarSubscription options = new CarSubscription();
        options.propertyId = propertyId;
        options.areaIds = areaId;
        options.updateRateHz = updateRateHz;
        options.enableVariableUpdateRate = enableVur;
        options.resolution = resolution;
        return options;
    }

    @Test
    public void testIsRecordingVehiclePropertiesTrue() {
        Assume.assumeTrue(BuildHelper.isDebuggableBuild());
        doReturn(PackageManager.PERMISSION_GRANTED).when(mContext)
                .checkCallingOrSelfPermission(Car.PERMISSION_RECORD_VEHICLE_PROPERTIES);
        when(mHalService.isRecordingVehicleProperties()).thenReturn(true);

        assertWithMessage("Is recording vehicle properties")
                .that(mService.isRecordingVehicleProperties()).isTrue();
    }

    @Test
    public void testIsRecordingVehiclePropertiesFalse() {
        Assume.assumeTrue(BuildHelper.isDebuggableBuild());
        doReturn(PackageManager.PERMISSION_GRANTED).when(mContext)
                .checkCallingOrSelfPermission(Car.PERMISSION_RECORD_VEHICLE_PROPERTIES);
        when(mHalService.isRecordingVehicleProperties()).thenReturn(false);

        assertWithMessage("Is recording vehicle properties")
                .that(mService.isRecordingVehicleProperties()).isFalse();
    }

    @Test
    public void testStopRecordingVehicleProperties() {
        Assume.assumeTrue(BuildHelper.isDebuggableBuild());
        doReturn(PackageManager.PERMISSION_GRANTED).when(mContext)
                .checkCallingOrSelfPermission(Car.PERMISSION_RECORD_VEHICLE_PROPERTIES);

        mService.stopRecordingVehicleProperties(mICarPropertyEventListener);

        verify(mHalService).stopRecordingVehicleProperties(mICarPropertyEventListener);
    }

    @Test
    public void testRegisterRecordingListener() {
        Assume.assumeTrue(BuildHelper.isDebuggableBuild());
        doReturn(PackageManager.PERMISSION_GRANTED).when(mContext)
                .checkCallingOrSelfPermission(Car.PERMISSION_RECORD_VEHICLE_PROPERTIES);
        List<CarPropertyConfig> carPropertyConfigList = new ArrayList<>();
        carPropertyConfigList.add(CarPropertyConfig.newBuilder(Integer.class,
                        VehiclePropertyIds.GEAR_SELECTION, VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL)
                .addAreaIdConfig(new AreaIdConfig.Builder(
                        CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ, GLOBAL_AREA_ID)
                        .build())
                .setAccess(CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ).build());
        when(mHalService.registerRecordingListener(mICarPropertyEventListener))
                .thenReturn(carPropertyConfigList);

        CarPropertyConfigList result = mService.registerRecordingListener(
                mICarPropertyEventListener);

        assertWithMessage("Register recording listener")
                .that(result.getConfigs()).isEqualTo(carPropertyConfigList);
    }

    @Test
    public void testEnableInjectionMode() {
        Assume.assumeTrue(BuildHelper.isDebuggableBuild());
        doReturn(PackageManager.PERMISSION_GRANTED).when(mContext)
                .checkCallingOrSelfPermission(Car.PERMISSION_INJECT_VEHICLE_PROPERTIES);
        int[] propertyIds = {1, 2, 3};

        mService.enableInjectionMode(propertyIds);

        verify(mHalService).enableInjectionMode(eq(Lists.asImmutableList(propertyIds)));
    }

    @Test
    public void testDisableInjectionMode() {
        Assume.assumeTrue(BuildHelper.isDebuggableBuild());
        doReturn(PackageManager.PERMISSION_GRANTED).when(mContext)
                .checkCallingOrSelfPermission(Car.PERMISSION_INJECT_VEHICLE_PROPERTIES);

        mService.disableInjectionMode();

        verify(mHalService).disableInjectionMode();
    }

    @Test
    public void testIsVehiclePropertyInjectionModeEnabledTrue() {
        Assume.assumeTrue(BuildHelper.isDebuggableBuild());
        doReturn(PackageManager.PERMISSION_GRANTED).when(mContext)
                .checkCallingOrSelfPermission(Car.PERMISSION_INJECT_VEHICLE_PROPERTIES);
        when(mHalService.isVehiclePropertyInjectionModeEnabled()).thenReturn(true);

        boolean result = mService.isVehiclePropertyInjectionModeEnabled();

        assertWithMessage("Is vehicle property injection mode enabled")
                .that(result).isTrue();
    }

    @Test
    public void testIsVehiclePropertyInjectionModeEnabledFalse() {
        Assume.assumeTrue(BuildHelper.isDebuggableBuild());
        doReturn(PackageManager.PERMISSION_GRANTED).when(mContext)
                .checkCallingOrSelfPermission(Car.PERMISSION_INJECT_VEHICLE_PROPERTIES);
        when(mHalService.isVehiclePropertyInjectionModeEnabled()).thenReturn(false);

        boolean result = mService.isVehiclePropertyInjectionModeEnabled();

        assertWithMessage("Is vehicle property injection mode enabled")
                .that(result).isFalse();
    }

    @Test
    public void testGetLastInjectedVehicleProperty() {
        Assume.assumeTrue(BuildHelper.isDebuggableBuild());
        doReturn(PackageManager.PERMISSION_GRANTED).when(mContext)
                .checkCallingOrSelfPermission(Car.PERMISSION_INJECT_VEHICLE_PROPERTIES);
        int propertyId = 123;
        CarPropertyValue expectedValue = new CarPropertyValue(SPEED_ID, 0, 66f);
        when(mHalService.getLastInjectedVehicleProperty(propertyId)).thenReturn(expectedValue);

        CarPropertyValue result = mService.getLastInjectedVehicleProperty(propertyId);

        assertWithMessage("Get last injected vehicle property")
                .that(result).isEqualTo(expectedValue);
    }

    @Test
    public void testInjectVehicleProperties() {
        Assume.assumeTrue(BuildHelper.isDebuggableBuild());
        doReturn(PackageManager.PERMISSION_GRANTED).when(mContext)
                .checkCallingOrSelfPermission(Car.PERMISSION_INJECT_VEHICLE_PROPERTIES);
        List<CarPropertyValue> valuesToInject = new ArrayList<>();
        valuesToInject.add(new CarPropertyValue(SPEED_ID, 0, 100f));
        valuesToInject.add(new CarPropertyValue(READ_WRITE_INT_PROPERTY_ID, 0, 0.5f));

        mService.injectVehicleProperties(valuesToInject);

        verify(mHalService).injectVehicleProperties(valuesToInject);
    }

    @Test
    public void testRegisterRecordingListener_nonDebuggableBuild() {
        Assume.assumeFalse(BuildHelper.isDebuggableBuild());

        IllegalStateException thrown = assertThrows(IllegalStateException.class, () ->
                mService.registerRecordingListener(mICarPropertyEventListener));

        assertWithMessage("Recording listener non-debuggable build")
                .that(thrown).hasMessageThat().contains("Build is not eng or user-debug");
    }

    @Test
    public void testIsRecordingVehicleProperties_nonDebuggableBuild() {
        Assume.assumeFalse(BuildHelper.isDebuggableBuild());

        IllegalStateException thrown = assertThrows(IllegalStateException.class, () ->
                mService.isRecordingVehicleProperties());

        assertWithMessage("IsRecordingVehicleProperties non-debuggable build")
                .that(thrown).hasMessageThat().contains("Build is not eng or user-debug");
    }

    @Test
    public void testStopRecordingVehicleProperties_nonDebuggableBuild() {
        Assume.assumeFalse(BuildHelper.isDebuggableBuild());

        IllegalStateException thrown = assertThrows(IllegalStateException.class, () ->
                mService.stopRecordingVehicleProperties(mICarPropertyEventListener));

        assertWithMessage("StopRecordingVehicleProperties non-debuggable build")
                .that(thrown).hasMessageThat().contains("Build is not eng or user-debug");
    }

    @Test
    public void testEnableInjectionMode_nonDebuggableBuild() {
        Assume.assumeFalse(BuildHelper.isDebuggableBuild());

        IllegalStateException thrown = assertThrows(IllegalStateException.class, () ->
                mService.enableInjectionMode(new int[]{}));

        assertWithMessage("EnableInjectionMode non-debuggable build").that(thrown)
                .hasMessageThat().contains("Build is not eng or user-debug");
    }

    @Test
    public void testDisableInjectionMode_nonDebuggableBuild() {
        Assume.assumeFalse(BuildHelper.isDebuggableBuild());

        IllegalStateException thrown = assertThrows(IllegalStateException.class, () ->
                mService.disableInjectionMode());

        assertWithMessage("DisableInjectionMode non-debuggable build").that(thrown)
                .hasMessageThat().contains("Build is not eng or user-debug");
    }

    @Test
    public void testIsVehiclePropertyInjectionModeEnabled_nonDebuggableBuild() {
        Assume.assumeFalse(BuildHelper.isDebuggableBuild());

        IllegalStateException thrown = assertThrows(IllegalStateException.class, () ->
                mService.isVehiclePropertyInjectionModeEnabled());

        assertWithMessage("IsVehiclePropertyInjectionModeEnabled non-debuggable build")
                .that(thrown).hasMessageThat().contains("Build is not eng or user-debug");
    }

    @Test
    public void testGetLastInjectedVehicleProperty_nonDebuggableBuild() {
        Assume.assumeFalse(BuildHelper.isDebuggableBuild());

        IllegalStateException thrown = assertThrows(IllegalStateException.class, () ->
                mService.getLastInjectedVehicleProperty(1));

        assertWithMessage("GetLastInjectedVehicleProperty non-debuggable build")
                .that(thrown).hasMessageThat().contains("Build is not eng or user-debug");
    }

    @Test
    public void testInjectVehicleProperties_nonDebuggableBuild() {
        Assume.assumeFalse(BuildHelper.isDebuggableBuild());

        IllegalStateException thrown = assertThrows(IllegalStateException.class, () ->
                mService.injectVehicleProperties(List.of()));

        assertWithMessage("InjectVehicleProperties non-debuggable build").that(thrown)
                .hasMessageThat().contains("Build is not eng or user-debug");
    }

    @Test
    public void testGetAndDispatchInitialValue_syncOperationLimitReached_initialValueRetrieved()
            throws Exception {
        CountDownLatch startCd = new CountDownLatch(16);
        CountDownLatch finishCd = new CountDownLatch(16);
        CountDownLatch returnCd = new CountDownLatch(1);

        // Mock getProperty to return a valid value
        when(mHalService.getProperty(SPEED_ID, 0))
                .thenReturn(new CarPropertyValue<>(SPEED_ID, 0, 20.0f));

        // Mock setProperty to block so we can fill up the sync op limit
        doAnswer(
                        (invocation) -> {
                            startCd.countDown();
                            returnCd.await(10, TimeUnit.SECONDS);
                            return null;
                        })
                .when(mHalService)
                .setProperty(any());

        // Start 16 concurrent sync operations to reach the limit
        runWithSyncOperationLimit(startCd, finishCd, returnCd, () -> {
            // Now call getAndDispatchInitialValue
            ICarPropertyEventListener mockListener = createMockEventListener();
            List<PropIdAreaId> propIdAreaIds = List.of(newPropIdAreaId(SPEED_ID, 0));

            mService.getAndDispatchInitialValue(propIdAreaIds, mockListener);

            // Verify that the listener receives a CarPropertyEvent with STATUS_AVAILABLE
            verify(mockListener, timeout(DEFAULT_CALLBACK_TIMEOUT))
                    .onEvent(mPropertyEventCaptor.capture());

            List<CarPropertyEvent> events = mPropertyEventCaptor.getValue();

            assertThat(events).hasSize(1);
            assertThat(events.get(0).getCarPropertyValue().getStatus())
                    .isEqualTo(CarPropertyValue.STATUS_AVAILABLE);
        });
    }

    // Runs a test action under conditions where the sync operation limit of the service
    // has been reached by executing 16 blocking concurrent setProperty operations, and
    // ensures proper cleanup of executor services and latches.
    private void runWithSyncOperationLimit(CountDownLatch startCd, CountDownLatch finishCd,
            CountDownLatch returnCd, ThrowingRunnable testAction) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(16);
        try {
            for (int i = 0; i < 16; i++) {
                executor.execute(() -> {
                    mService.setProperty(
                            new CarPropertyValue<>(WRITE_ONLY_INT_PROPERTY_ID, GLOBAL_AREA_ID,
                                    Integer.valueOf(11)),
                            mICarPropertyEventListener);
                    finishCd.countDown();
                });
            }

            // Wait until 16 requests are ongoing.
            startCd.await(10, TimeUnit.SECONDS);

            testAction.run();

            // Unblock the operations.
            returnCd.countDown();
            assertWithMessage("All setProperty operations finished within 10 seconds")
                    .that(finishCd.await(10, TimeUnit.SECONDS)).isTrue();
        } finally {
            returnCd.countDown();
            executor.shutdown();
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        }
    }

    private ICarPropertyEventListener createMockEventListener() {
        ICarPropertyEventListener mockHandler = mock(ICarPropertyEventListener.class);
        IBinder mockBinder = mock(IBinder.class);
        when(mockHandler.asBinder()).thenReturn(mockBinder);
        return mockHandler;
    }
}
