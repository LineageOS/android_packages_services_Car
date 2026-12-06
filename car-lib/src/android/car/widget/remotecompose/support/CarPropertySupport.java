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

import android.annotation.Hide;
import android.annotation.NonNull;
import android.car.Car;
import android.car.VehicleAreaSeat;
import android.car.VehicleAreaType;
import android.car.VehiclePropertyIds;
import android.car.builtin.os.BuildHelper;
import android.car.builtin.remotecompose.CarRemoteComposeDocumentBridge;
import android.car.builtin.remotecompose.CarRemoteComposeDocumentLifecycleListener;
import android.car.hardware.CarPropertyConfig;
import android.car.hardware.CarPropertyValue;
import android.car.hardware.property.CarPropertyManager;
import android.car.hardware.property.Subscription;
import android.content.Context;
import android.content.pm.PackageManager;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Log;
import android.view.View;

import com.android.internal.annotations.VisibleForTesting;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Extension to bridge Car Properties to RemoteCompose.
 * Helper class bridging Car Properties to RemoteCompose document variables.
 */
@Hide
public final class CarPropertySupport implements CarRemoteComposeDocumentLifecycleListener {
    private static final String TAG = "CarPropertySupport";
    private static final boolean DEBUG = BuildHelper.isDebuggableBuild()
            || BuildHelper.isEngBuild();
    private static final long GET_PROPERTIES_ASYNC_TIMEOUT_MS = 2000L;


    /**
     * Retrieves the corresponding {@link PropertyInfo} metadata for a given variable name.
     *
     * @param varName the RemoteCompose document variable name.
     * @return the resolved {@link PropertyInfo}, or {@code null} if not supported.
     */
    @Hide
    @VisibleForTesting
    public static PropertyInfo getPropertyInfo(String varName) {
        return CarPropertyMapping.getMapping(varName);
    }

    private static final int TYPE_FLOAT = 1;
    private static final int TYPE_INT = 2;
    private static final int TYPE_LONG = 3;
    private static final int TYPE_STRING = 4;

    private final Map<String, Integer> mVarToType = new ArrayMap<>();

    private record PropertyKey(int propId, int areaId) {}

    // Maps composite VHAL PropertyKey (Property ID + Area ID) to all bound RemoteCompose variable
    // names. This handles 1-to-many bindings (e.g., car.vhal.speed and car.vhal.speed.driver both
    // receiving global areaId = 0 updates) without duplicate binder IPC subscriptions.
    private final Map<PropertyKey, List<String>> mKeyToVarName = new ArrayMap<>();
    private int mDriverSeatId = -1; // Undefined default
    private int mPassengerSeatId = -1; // Undefined default

    private Context mContext;
    private CarRemoteComposeDocumentBridge mBridge;
    private Car mCar;
    private CarPropertyManager mCarPropertyManager;
    private boolean mInitialized = false;
    private boolean mDisconnectOnDetach = true;
    private boolean mIsAttachedToWindow = false;
    private final String mProviderPackage;

    @Hide
    public CarPropertySupport(@NonNull String providerPackage) {
        mProviderPackage = providerPackage;
    }

    @VisibleForTesting
    @Hide
    public CarPropertySupport(CarPropertyManager carPropertyManager,
            @NonNull String providerPackage) {
        this(null, carPropertyManager, providerPackage);
    }

    @VisibleForTesting
    @Hide
    public CarPropertySupport(Car car, CarPropertyManager carPropertyManager,
            @NonNull String providerPackage) {
        mCar = car;
        mCarPropertyManager = carPropertyManager;
        mProviderPackage = providerPackage;
        mDisconnectOnDetach = false;
        resolveDriverAndPassengerSeats();
        mInitialized = true;
    }



    // Dynamically queries vehicle cabin layout from VHAL (INFO_DRIVER_SEAT) to adaptively resolve
    // semantic relative zone tokens ("driver", "passenger") to correct physical LHD/RHD area IDs.
    private void resolveDriverAndPassengerSeats() {
        if (mCarPropertyManager == null) return;
        try {
            mDriverSeatId = mCarPropertyManager.getIntProperty(
                    VehiclePropertyIds.INFO_DRIVER_SEAT, 0);
            switch (mDriverSeatId) {
                case VehicleAreaSeat.SEAT_ROW_1_LEFT ->
                        mPassengerSeatId = VehicleAreaSeat.SEAT_ROW_1_RIGHT;
                case VehicleAreaSeat.SEAT_ROW_1_RIGHT, VehicleAreaSeat.SEAT_ROW_1_CENTER ->
                        mPassengerSeatId = VehicleAreaSeat.SEAT_ROW_1_LEFT;
                default -> {
                    mDriverSeatId = -1; // Reset to undefined on invalid VHAL value
                    mPassengerSeatId = -1;
                }
            }
        } catch (Exception e) {
            if (DEBUG) {
                Log.w(TAG, "Failed to read INFO_DRIVER_SEAT from VHAL. Regional layout "
                        + "remains UNDEFINED; driver and passenger tokens will be strictly "
                        + "rejected.", e);
            }
        }
    }



    private final CarPropertyManager.CarPropertyEventCallback mCallback =
            new CarPropertyManager.CarPropertyEventCallback() {
                @Override
                public void onChangeEvent(CarPropertyValue value) {
                    // Note: We do not need to cache previous values here because CarPropertySupport
                    // binds to the document after it is set, and CarPropertyManager guarantees a
                    // replay callback of the last known value upon subscription. Thus, we will
                    // always receive the initial value immediately.
                    if (mBridge == null) return;

                    int propId = value.getPropertyId();
                    int areaId = value.getAreaId();

                    PropertyKey key = new PropertyKey(propId, areaId);
                    List<String> varNames = mKeyToVarName.get(key);
                    if (varNames == null) {
                        // Route incoming VHAL updates first by exact matching area ID,
                        // then fall back to global area ID = 0 if specific zoned bindings
                        // were not registered.
                        PropertyKey globalKey = new PropertyKey(propId, 0);
                        varNames = mKeyToVarName.get(globalKey);
                    }

                    if (varNames == null) return;

                    boolean anyUpdated = false;
                    for (String varName : varNames) {
                        VarAndZone resolved = resolveBaseVarAndZone(varName);
                        PropertyInfo info = (resolved != null)
                                ? CarPropertyMapping.getMapping(resolved.baseVarName()) : null;
                        Object val = value.getValue();
                        if (info != null) {
                            val = extractValue(val, info);
                        }
                        anyUpdated |= updateVariableValue(varName, val);
                    }
                    if (anyUpdated) {
                        mBridge.invalidate();
                    }
                }

                @Override
                public void onErrorEvent(int propertyId, int zone) {
                    if (DEBUG) {
                        Log.w(TAG, "Error event for property: " + propertyId + " zone: " + zone);
                    }
                }
            };

    // Dispatches strongly-typed VHAL data into RemoteCompose state variables,
    // returning true if a change occurred. This allows caller to batch UI
    // invalidation exactly once per event pass.
    private boolean updateVariableValue(String varName, Object val) {
        if (mBridge == null || val == null) return false;
        Integer targetType = mVarToType.get(varName);
        if (targetType == null) return false;

        boolean updated = false;
        switch (targetType) {
            case TYPE_FLOAT -> {
                Float f = convertToFloat(val);
                if (f != null) {
                    mBridge.setLocalFloat(varName, f);
                    updated = true;
                } else if (DEBUG) {
                    Log.w(TAG, "Failed to convert VHAL value " + val + " (class: "
                            + val.getClass().getName() + ") to Float for: " + varName);
                }
            }
            case TYPE_INT -> {
                Integer i = convertToInt(val);
                if (i != null) {
                    mBridge.setLocalInt(varName, i);
                    updated = true;
                } else if (DEBUG) {
                    Log.w(TAG, "Failed to convert VHAL value " + val + " (class: "
                            + val.getClass().getName() + ") to Integer for: " + varName);
                }
            }
            case TYPE_LONG -> {
                Long l = convertToLong(val);
                if (l != null) {
                    mBridge.setLong(varName, l);
                    updated = true;
                } else if (DEBUG) {
                    Log.w(TAG, "Failed to convert VHAL value " + val + " (class: "
                            + val.getClass().getName() + ") to Long for: " + varName);
                }
            }
            case TYPE_STRING -> {
                String s = convertToString(val);
                if (s != null) {
                    mBridge.setLocalString(varName, s);
                    updated = true;
                } else if (DEBUG) {
                    Log.w(TAG, "Failed to convert VHAL value " + val + " (class: "
                            + val.getClass().getName() + ") to String for: " + varName);
                }
            }
            default -> {
            }
        }

        if (updated && DEBUG) {
            Log.d(TAG, "Successfully mapped VHAL property override: " + varName + " = " + val);
        }
        return updated;
    }

    private void lazyInit(Context context) {
        if (mInitialized) {
            return;
        }
        mContext = context.getApplicationContext();
        mCar = Car.createCar(mContext, null, Car.CAR_WAIT_TIMEOUT_DO_NOT_WAIT,
                (car, ready) -> {
                    if (mContext == null) {
                        return;
                    }
                    if (ready) {
                        mCarPropertyManager = (CarPropertyManager) car.getCarManager(
                                Car.PROPERTY_SERVICE);
                        if (mCarPropertyManager == null) {
                            Log.w(TAG, "CarPropertyManager not available");
                            return;
                        }
                        resolveDriverAndPassengerSeats();
                        if (mBridge != null && mIsAttachedToWindow) {
                            Log.d(TAG, "CarService ready/reconnected, subscribing widgets");
                            onDocumentSetInternal(mContext, mBridge);
                        }
                    } else {
                        handleCarDisconnect();
                    }
                });
        mInitialized = true;
    }

    private void handleCarDisconnect() {
        if (DEBUG) {
            Log.d(TAG, "CarService disconnected");
        }
        mCarPropertyManager = null;
        mKeyToVarName.clear();
    }

    @Override
    public void onDocumentSet(@NonNull Context context,
            @NonNull CarRemoteComposeDocumentBridge bridge) {
        mBridge = bridge;
        mContext = context.getApplicationContext();
        if (bridge instanceof View view) {
            mIsAttachedToWindow = view.isAttachedToWindow();
        } else {
            mIsAttachedToWindow = true;
        }

        boolean wasConnected = mCarPropertyManager != null;
        lazyInit(context);

        if (mCarPropertyManager == null) {
            return;
        }

        if (!wasConnected) {
            return;
        }

        if (mIsAttachedToWindow) {
            onDocumentSetInternal(context, bridge);
        }
    }

    private void onDocumentSetInternal(@NonNull Context context,
            @NonNull CarRemoteComposeDocumentBridge bridge) {
        if (!mKeyToVarName.isEmpty()) {
            // Wipes active subscriptions clean if a document was already set on this
            // instance. This happens when swapping documents dynamically on an existing player
            // (e.g., a widget host reusing the same view to display different widgets, or
            // updating a dynamic layout), preventing duplicate IPC listeners.
            mCarPropertyManager.unsubscribePropertyEvents(mCallback);
            mKeyToVarName.clear();
        }

        List<Subscription> subscriptions = new ArrayList<>();
        Set<Integer> subscribedIds = new ArraySet<>();
        List<CarPropertyManager.GetPropertyRequest> requests = new ArrayList<>();

        mVarToType.clear();

        String[] namedFloats = bridge.getNamedFloats();
        if (namedFloats != null) {
            for (String varName : namedFloats) {
                mVarToType.put(varName, TYPE_FLOAT);
                bindToVhalProperty(context, varName, subscriptions, subscribedIds, requests);
            }
        }

        String[] namedInts = bridge.getNamedInts();
        if (namedInts != null) {
            for (String varName : namedInts) {
                mVarToType.put(varName, TYPE_INT);
                bindToVhalProperty(context, varName, subscriptions, subscribedIds, requests);
            }
        }

        String[] namedLongs = bridge.getNamedLongs();
        if (namedLongs != null) {
            for (String varName : namedLongs) {
                mVarToType.put(varName, TYPE_LONG);
                bindToVhalProperty(context, varName, subscriptions, subscribedIds, requests);
            }
        }

        String[] namedStrings = bridge.getNamedStrings();
        if (namedStrings != null) {
            for (String varName : namedStrings) {
                mVarToType.put(varName, TYPE_STRING);
                bindToVhalProperty(context, varName, subscriptions, subscribedIds, requests);
            }
        }



        if (!subscriptions.isEmpty()) {
            if (DEBUG) {
                Log.d(TAG, "Subscribing to " + subscriptions.size() + " properties");
            }
            mCarPropertyManager.subscribePropertyEvents(
                    subscriptions,
                    context.getMainExecutor(),
                    mCallback);
        }

        if (!requests.isEmpty()) {
            if (DEBUG) {
                Log.d(TAG, "Requesting initial values for " + requests.size() + " properties");
            }
            mCarPropertyManager.getPropertiesAsync(
                    requests,
                    GET_PROPERTIES_ASYNC_TIMEOUT_MS,
                    null,
                    context.getMainExecutor(),
                    new CarPropertyManager.GetPropertyCallback() {
                        @Override
                        public void onSuccess(
                                @NonNull CarPropertyManager.GetPropertyResult<?> result) {

                            CarPropertyValue<?> value = new CarPropertyValue<>(
                                    result.getPropertyId(), result.getAreaId(),
                                    result.getValue());
                            mCallback.onChangeEvent(value);
                        }

                        @Override
                        public void onFailure(
                                @NonNull CarPropertyManager.PropertyAsyncError error) {
                            if (DEBUG) {
                                Log.w(TAG, "Failed async fetch for property ID: "
                                        + error.getPropertyId() + " areaId: "
                                        + error.getAreaId());
                            }
                        }
                    });
        }
    }

    private void bindToVhalProperty(Context context, String varName,
            List<Subscription> subscriptions, Set<Integer> subscribedIds,
            List<CarPropertyManager.GetPropertyRequest> requests) {
        VarAndZone resolved = resolveBaseVarAndZone(varName);
        if (resolved == null) return;

        PropertyInfo info = CarPropertyMapping.getMapping(resolved.baseVarName());
        if (info == null) return;

        String requiredPermission = mCarPropertyManager.getReadPermission(info.id());

        // Check host permission
        if (!checkPermissionCondition(context, requiredPermission)) {
            if (DEBUG) {
                Log.w(TAG, "Host missing required permission: " + requiredPermission
                        + " for property " + varName);
            }
            return;
        }

        // Check provider permission
        PackageManager pm = context.getPackageManager();
        if (!checkPermissionCondition(pm, requiredPermission, mProviderPackage)) {
            if (DEBUG) {
                Log.w(TAG, "Provider " + mProviderPackage + " missing required permission: "
                        + requiredPermission + " for property " + varName);
            }
            return;
        }

        // Dynamically query optimal sensor update subscription rate directly from VHAL config
        CarPropertyConfig<?> config = mCarPropertyManager.getCarPropertyConfig(info.id());
        if (config == null) {
            if (DEBUG) {
                Log.w(TAG, "Property not supported by vehicle: " + varName);
            }
            return;
        }
        float sensorRate = (config.getChangeMode()
                == CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_CONTINUOUS)
                ? CarPropertyManager.SENSOR_RATE_NORMAL
                : CarPropertyManager.SENSOR_RATE_ONCHANGE;

        // Resolve target VHAL Area ID for this variable
        int resolvedAreaId = CarPropertyMapping.resolveAreaId(
                config.getAreaType(), resolved.zoneToken(), mDriverSeatId, mPassengerSeatId);
        if (resolvedAreaId == -1) {
            if (DEBUG) {
                Log.w(TAG, "Failed to resolve area ID for variable: " + varName);
            }
            return;
        }

        int areaId = getSupportedAreaId(config, resolvedAreaId);
        if (areaId == -1) {
            if (DEBUG) {
                Log.w(TAG, "Area ID " + resolvedAreaId + " not supported for property " + info.id()
                        + " (" + varName + ")");
            }
            return;
        }

        // Deduplicate IPC binder subscriptions: computeIfAbsent registers all UI variables
        // bound to this key, but we only create a new binder subscription if this property ID
        // was not already subscribed to during this pass.
        PropertyKey key = new PropertyKey(info.id(), areaId);
        boolean isNewKey = !mKeyToVarName.containsKey(key);
        mKeyToVarName.computeIfAbsent(key, k -> new ArrayList<>()).add(varName);

        if (isNewKey && subscribedIds.add(info.id())) {
            Subscription subscription = new Subscription.Builder(info.id())
                    .setUpdateRateHz(sensorRate)
                    .build();
            subscriptions.add(subscription);
        }

        // Deduplicate initial value fetches: we query each unique PropertyKey exactly once
        if (isNewKey) {
            CarPropertyManager.GetPropertyRequest request =
                    mCarPropertyManager.generateGetPropertyRequest(info.id(), areaId);
            requests.add(request);
        }
    }

    private record VarAndZone(String baseVarName, String zoneToken) {}

    private VarAndZone resolveBaseVarAndZone(String varName) {
        if (CarPropertyMapping.containsMapping(varName)) {
            return new VarAndZone(varName, CarPropertyMapping.ZONE_GLOBAL);
        }
        for (String baseKey : CarPropertyMapping.getMappingKeys()) {
            if (varName.startsWith(baseKey + ".")) {
                String suffix = varName.substring(baseKey.length() + 1);
                return new VarAndZone(baseKey, suffix);
            }
        }
        return null;
    }

    private static int getSupportedAreaId(CarPropertyConfig<?> config, int areaId) {
        if (config.getAreaType() == VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL) {
            return areaId == 0 ? 0 : -1;
        }
        int[] supportedAreaIds = config.getAreaIds();
        // Check if requested areaId is supported (exact match or subset of a supported one)
        if (areaId >= 0) {
            for (int id : supportedAreaIds) {
                boolean matchesArea = (areaId == 0) ? (id == 0) : ((id & areaId) == areaId);
                if (matchesArea) {
                    return id;
                }
            }
        }
        return -1;
    }

    private Object extractValue(Object val, PropertyInfo info) {
        if (info.matchValue() >= 0) {
            return isValuePresent(val, info.matchValue()) ? 1 : 0;
        }
        if (info.arrayIndex() >= 0) {
            return extractArrayElement(val, info.arrayIndex());
        }
        return val;
    }

    private boolean isValuePresent(Object val, int matchValue) {
        switch (val) {
            case Integer i -> {
                return i == matchValue;
            }
            case Integer[] arr -> {
                for (Integer x : arr) {
                    if (x != null && x == matchValue) {
                        return true;
                    }
                }
            }
            default -> {
            }
        }
        return false;
    }

    private Object extractArrayElement(Object val, int index) {
        switch (val) {
            case Object[] arr -> {
                return (index >= 0 && index < arr.length) ? arr[index] : null;
            }
            case byte[] arr -> {
                return (index >= 0 && index < arr.length) ? arr[index] : null;
            }
            default -> {
                return null;
            }
        }
    }

    @Override
    public void onAttachedToWindow(@NonNull Context context) {
        if (DEBUG) {
            Log.d(TAG, "onAttachedToWindow");
        }
        mIsAttachedToWindow = true;
        mContext = context.getApplicationContext();
        if (mBridge != null) {
            boolean wasConnected = mCarPropertyManager != null;
            lazyInit(mContext);
            if (mCarPropertyManager != null && wasConnected) {
                onDocumentSetInternal(mContext, mBridge);
            }
        }
    }

    @Override
    public void onDocumentCleared() {
        if (DEBUG) {
            Log.d(TAG, "onDocumentCleared");
        }
        if (mCarPropertyManager != null) {
            mCarPropertyManager.unsubscribePropertyEvents(mCallback);
        }
        mBridge = null;
        mKeyToVarName.clear();
        mVarToType.clear();
    }

    @Override
    public void onDetachedFromWindow() {
        if (DEBUG) {
            Log.d(TAG, "onDetachedFromWindow");
        }
        mIsAttachedToWindow = false;
        if (mCarPropertyManager != null) {
            mCarPropertyManager.unsubscribePropertyEvents(mCallback);
        }
        if (mDisconnectOnDetach) {
            if (mCar != null) {
                mCar.disconnect();
                mCar = null;
            }
            mCarPropertyManager = null;
            mInitialized = false;
        }
        mContext = null;
        mKeyToVarName.clear();
    }

    private static boolean checkPermissionCondition(Context context, String permissionCondition) {
        return checkPermissionCondition(permissionCondition,
                permission -> context.checkSelfPermission(permission)
                        == PackageManager.PERMISSION_GRANTED);
    }

    private static boolean checkPermissionCondition(PackageManager pm,
            String permissionCondition, String providerPackage) {
        return checkPermissionCondition(permissionCondition,
                permission -> pm.checkPermission(permission, providerPackage)
                        == PackageManager.PERMISSION_GRANTED);
    }

    /**
     * Evaluates a permission condition string.
     * Note: This parser assumes the condition is strictly formatted by the system as either:
     * 1. A single permission (e.g. "android.car.permission.CAR_MILEAGE")
     * 2. A flat OR condition (e.g. "(PERM_A || PERM_B)")
     * 3. A flat AND condition (e.g. "(PERM_A && PERM_B)")
     * Mixed operators or nested parentheses are not supported.
     */
    private static boolean checkPermissionCondition(String permissionCondition,
            Predicate<String> checkFunction) {
        if (permissionCondition == null || permissionCondition.isEmpty()) {
            return true;
        }
        String clean = permissionCondition.replace("(", "").replace(")", "").trim();
        if (clean.contains("||")) {
            String[] parts = clean.split("\\|\\|");
            for (String part : parts) {
                if (checkFunction.test(part.trim())) {
                    return true;
                }
            }
            return false;
        } else if (clean.contains("&&")) {
            String[] parts = clean.split("&&");
            for (String part : parts) {
                if (!checkFunction.test(part.trim())) {
                    return false;
                }
            }
            return true;
        } else {
            return checkFunction.test(clean);
        }
    }

    private static Float convertToFloat(Object val) {
        if (val instanceof Float f) return f;
        if (val instanceof Number n) return n.floatValue();
        if (val instanceof Boolean b) return b ? 1f : 0f;
        if (val instanceof String s) {
            try {
                return Float.parseFloat(s);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private static Integer convertToInt(Object val) {
        if (val instanceof Integer i) return i;
        if (val instanceof Number n) return n.intValue();
        if (val instanceof Boolean b) return b ? 1 : 0;
        if (val instanceof String s) {
            try {
                return Integer.parseInt(s);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private static Long convertToLong(Object val) {
        if (val instanceof Long l) return l;
        if (val instanceof Number n) return n.longValue();
        if (val instanceof Boolean b) return b ? 1L : 0L;
        if (val instanceof String s) {
            try {
                return Long.parseLong(s);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private static String convertToString(Object val) {
        if (val instanceof Object[] arr) {
            return Arrays.toString(arr);
        }
        if (val instanceof byte[] arr) {
            return Arrays.toString(arr);
        }
        return String.valueOf(val);
    }
}
