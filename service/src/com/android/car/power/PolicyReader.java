/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.car.power;

import static android.car.hardware.power.PowerComponentUtil.FIRST_POWER_COMPONENT;
import static android.car.hardware.power.PowerComponentUtil.INVALID_POWER_COMPONENT;
import static android.car.hardware.power.PowerComponentUtil.LAST_POWER_COMPONENT;
import static android.car.hardware.power.PowerComponentUtil.powerComponentToString;
import static android.car.hardware.power.PowerComponentUtil.toPowerComponent;
import static android.frameworks.automotive.powerpolicy.PowerComponent.MINIMUM_CUSTOM_COMPONENT_VALUE;

import static com.android.car.internal.common.CommonConstants.EMPTY_INT_ARRAY;
import static com.android.car.internal.ExcludeFromCodeCoverageGeneratedReport.DUMP_INFO;

import android.annotation.Nullable;
import android.car.builtin.util.Slogf;
import android.car.hardware.power.CarPowerPolicy;
import android.car.hardware.power.PowerComponent;
import android.hardware.automotive.vehicle.VehicleApPowerStateReport;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.SparseArray;
import android.util.SparseBooleanArray;
import android.util.proto.ProtoOutputStream;

import com.android.car.CarLog;
import com.android.car.CarServiceUtils;
import com.android.car.internal.ExcludeFromCodeCoverageGeneratedReport;
import com.android.car.internal.util.IndentingPrintWriter;
import com.android.car.internal.util.Lists;
import com.android.car.power.CarPowerDumpProto.PolicyReaderProto;
import com.android.car.power.CarPowerDumpProto.PolicyReaderProto.ComponentNameToValue;
import com.android.car.power.CarPowerDumpProto.PolicyReaderProto.PowerPolicy;
import com.android.internal.annotations.VisibleForTesting;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Helper class to read and manage vendor power policies.
 *
 * <p>{@code CarPowerManagementService} manages power policies through {@code PolicyReader}. This
 * class is not thread-safe, and must be used in the main thread or with additional serialization.
 */
public final class PolicyReader {
    public static final String POWER_STATE_WAIT_FOR_VHAL = "WaitForVHAL";
    public static final String POWER_STATE_ON = "On";

    static final String SYSTEM_POWER_POLICY_PREFIX = "system_power_policy_";
    // System power policy used for disabling user interaction in Silent Mode or Garage
    // Mode.
    static final String POWER_POLICY_ID_NO_USER_INTERACTION = SYSTEM_POWER_POLICY_PREFIX
            + "no_user_interaction";
    // System power policy used for preparing Suspend-to-RAM.
    static final String POWER_POLICY_ID_SUSPEND_PREP = SYSTEM_POWER_POLICY_PREFIX
            + "suspend_prep";
    // System power policy used for turning all components on.
    static final String POWER_POLICY_ID_ALL_ON = SYSTEM_POWER_POLICY_PREFIX + "all_on";
    // System power policy used to represent minimal on state.
    static final String POWER_POLICY_ID_INITIAL_ON = SYSTEM_POWER_POLICY_PREFIX + "initial_on";

    static final int INVALID_POWER_STATE = -1;

    private static final String TAG = CarLog.tagFor(PolicyReader.class);

    private static final int[] ALL_COMPONENTS;
    private static final int[] NO_COMPONENTS = EMPTY_INT_ARRAY;
    private static final int[] INITIAL_ON_COMPONENTS = {
            PowerComponent.AUDIO, PowerComponent.DISPLAY, PowerComponent.CPU
    };
    private static final CarPowerPolicy POWER_POLICY_ALL_ON;
    private static final CarPowerPolicy POWER_POLICY_INITIAL_ON;

    static {
        int allCount = LAST_POWER_COMPONENT - FIRST_POWER_COMPONENT + 1;
        ALL_COMPONENTS = new int[allCount];
        int[] initialOnDisabledComponents = new int[allCount - INITIAL_ON_COMPONENTS.length];
        int pos = 0;
        for (int c = FIRST_POWER_COMPONENT; c <= LAST_POWER_COMPONENT; c++) {
            ALL_COMPONENTS[c - FIRST_POWER_COMPONENT] = c;
            if (!containsComponent(INITIAL_ON_COMPONENTS, c)) {
                initialOnDisabledComponents[pos++] = c;
            }
        }

        POWER_POLICY_ALL_ON = new CarPowerPolicy(POWER_POLICY_ID_ALL_ON, ALL_COMPONENTS.clone(),
                NO_COMPONENTS.clone());
        POWER_POLICY_INITIAL_ON = new CarPowerPolicy(POWER_POLICY_ID_INITIAL_ON,
                INITIAL_ON_COMPONENTS.clone(), initialOnDisabledComponents);
    }
    private ArrayMap<String, CarPowerPolicy> mRegisteredPowerPolicies;
    private ArrayMap<String, Integer> mCustomComponents = new ArrayMap<>();

    /**
     * Gets {@code CarPowerPolicy} corresponding to the given policy ID.
     */
    @Nullable
    CarPowerPolicy getPowerPolicy(String policyId) {
        return mRegisteredPowerPolicies.get(policyId);
    }



    void init() {
        Slogf.d(TAG, "PolicyReader is initializing");
        initPolicies();
    }

    /**
     * Creates and registers a new power policy.
     *
     * @return {@code PolicyOperationStatus.OK}, if successful. Otherwise, the other values.
     */
    @PolicyOperationStatus.ErrorCode
    int definePowerPolicy(String policyId, String[] enabledComponents,
            String[] disabledComponents) {
        // policyId cannot be empty or null
        if (policyId == null || policyId.length() == 0) {
            int error = PolicyOperationStatus.ERROR_INVALID_POWER_POLICY_ID;
            Slogf.w(TAG,
                    PolicyOperationStatus.errorCodeToString(error, "policyId cannot be empty"));
            return error;
        }
        if (mRegisteredPowerPolicies.containsKey(policyId)) {
            int error = PolicyOperationStatus.ERROR_DOUBLE_REGISTERED_POWER_POLICY_ID;
            Slogf.w(TAG, PolicyOperationStatus.errorCodeToString(error, policyId));
            return error;
        }
        SparseBooleanArray components = new SparseBooleanArray();
        int status = parseComponents(enabledComponents, true, components);
        if (status != PolicyOperationStatus.OK) {
            return status;
        }
        status = parseComponents(disabledComponents, false, components);
        if (status != PolicyOperationStatus.OK) {
            return status;
        }
        CarPowerPolicy policy = new CarPowerPolicy(policyId, toIntArray(components, true),
                toIntArray(components, false));
        mRegisteredPowerPolicies.put(policyId, policy);
        return PolicyOperationStatus.OK;
    }

    void removePowerPolicy(String policyId) {
        mRegisteredPowerPolicies.remove(policyId);
    }
    @ExcludeFromCodeCoverageGeneratedReport(reason = DUMP_INFO)
    void dump(IndentingPrintWriter writer) {
        int size = mCustomComponents.size();
        writer.printf("Registered custom components:");
        if (size == 0) {
            writer.printf(" none\n");
        } else {
            writer.printf("\n");
            writer.increaseIndent();
            for (int i = 0; i < size; i++) {
                Object key = mCustomComponents.keyAt(i);
                writer.printf("Component name: %s, value: %s\n", key, mCustomComponents.get(key));
            }
            writer.decreaseIndent();
        }

        size = mRegisteredPowerPolicies.size();
        writer.printf("Registered power policies:");
        if (size == 0) {
            writer.printf(" none\n");
        } else {
            writer.printf("\n");
            writer.increaseIndent();
            for (int i = 0; i < size; i++) {
                writer.println(mRegisteredPowerPolicies.valueAt(i).toString());
            }
            writer.decreaseIndent();
        }
    }

    @ExcludeFromCodeCoverageGeneratedReport(reason = DUMP_INFO)
    void dumpProtoPowerPolicies(
            ProtoOutputStream proto, long fieldNumber, ArrayMap<String, CarPowerPolicy> policies) {
        for (int i = 0; i < policies.size(); i++) {
            long policiesToken = proto.start(fieldNumber);
            CarPowerPolicy powerPolicy = policies.valueAt(i);
            proto.write(PowerPolicy.POLICY_ID, powerPolicy.getPolicyId());
            int[] enabledComponents = powerPolicy.getEnabledComponents();
            for (int j = 0; j < enabledComponents.length; j++) {
                proto.write(PowerPolicy.ENABLED_COMPONENTS,
                        powerComponentToString(enabledComponents[j]));
            }
            int[] disabledComponents = powerPolicy.getDisabledComponents();
            for (int j = 0; j < disabledComponents.length; j++) {
                proto.write(PowerPolicy.DISABLED_COMPONENTS,
                        powerComponentToString(disabledComponents[j]));
            }
            proto.end(policiesToken);
        }
    }

    @ExcludeFromCodeCoverageGeneratedReport(reason = DUMP_INFO)
    void dumpProto(ProtoOutputStream proto) {
        long policyReaderToken = proto.start(CarPowerDumpProto.POLICY_READER);

        for (int i = 0; i < mCustomComponents.size(); i++) {
            long customComponentMappingsToken = proto.start(
                    PolicyReaderProto.CUSTOM_COMPONENT_MAPPINGS);
            Object key = mCustomComponents.keyAt(i);
            proto.write(ComponentNameToValue.COMPONENT_NAME, key.toString());
            proto.write(ComponentNameToValue.COMPONENT_VALUE,
                        mCustomComponents.get(key).intValue());
            proto.end(customComponentMappingsToken);
        }

        dumpProtoPowerPolicies(
                proto, PolicyReaderProto.REGISTERED_POWER_POLICIES, mRegisteredPowerPolicies);

        proto.end(policyReaderToken);
    }

    @VisibleForTesting
    void initPolicies() {
        mRegisteredPowerPolicies = new ArrayMap<>();
        mRegisteredPowerPolicies.put(POWER_POLICY_ID_ALL_ON, POWER_POLICY_ALL_ON);
        mRegisteredPowerPolicies.put(POWER_POLICY_ID_INITIAL_ON, POWER_POLICY_INITIAL_ON);
    }

    @PolicyOperationStatus.ErrorCode
    int parseComponents(String[] componentArr, boolean enabled, SparseBooleanArray components) {
        ArrayList<Integer> customComponentIds = new ArrayList<>();
        for (int i = 0; i < componentArr.length; i++) {
            int component = toPowerComponent(componentArr[i], false);
            if (component == INVALID_POWER_COMPONENT) {
                try {
                    component = Integer.parseInt(componentArr[i]);
                } catch (NumberFormatException e) {
                    Slogf.e(TAG, "Error parsing component ID " + e.toString());
                    return PolicyOperationStatus.ERROR_INVALID_POWER_COMPONENT;
                }

                if (component < MINIMUM_CUSTOM_COMPONENT_VALUE) {
                    int error = PolicyOperationStatus.ERROR_INVALID_POWER_COMPONENT;
                    Slogf.w(TAG, PolicyOperationStatus.errorCodeToString(error, componentArr[i]));
                    return error;
                }
            }
            if (components.indexOfKey(component) >= 0) {
                int error = PolicyOperationStatus.ERROR_DUPLICATED_POWER_COMPONENT;
                Slogf.w(TAG, PolicyOperationStatus.errorCodeToString(error, componentArr[i]));
                return error;
            }
            components.put(component, enabled);
            customComponentIds.add(component);
        }
        for (int i = 0; i < customComponentIds.size(); ++i) {
            int componentId = customComponentIds.get(i);
            // Add only new components
            if (!mCustomComponents.containsValue(componentId)) {
                mCustomComponents.put(String.valueOf(componentId), componentId);
            }
        }
        return PolicyOperationStatus.OK;
    }

    static int toPowerState(String state) {
        if (state == null) {
            return INVALID_POWER_STATE;
        }
        switch (state) {
            case POWER_STATE_WAIT_FOR_VHAL:
                return VehicleApPowerStateReport.WAIT_FOR_VHAL;
            case POWER_STATE_ON:
                return VehicleApPowerStateReport.ON;
            default:
                return INVALID_POWER_STATE;
        }
    }

    static String vhalPowerStateToString(int state) {
        switch (state) {
            case VehicleApPowerStateReport.WAIT_FOR_VHAL:
                return POWER_STATE_WAIT_FOR_VHAL;
            case VehicleApPowerStateReport.ON:
                return POWER_STATE_ON;
            default:
                return "unknown power state";
        }
    }

    static boolean isSystemPowerPolicy(String policyId) {
        return policyId == null ? false : policyId.startsWith(SYSTEM_POWER_POLICY_PREFIX);
    }

    private static int[] toIntArray(SparseBooleanArray array, boolean value) {
        int arraySize = array.size();
        int returnSize = 0;
        for (int i = 0; i < arraySize; i++) {
            if (array.valueAt(i) == value) returnSize++;
        }
        int[] ret = new int[returnSize];
        int count = 0;
        for (int i = 0; i < arraySize; i++) {
            if (array.valueAt(i) == value) {
                ret[count++] = array.keyAt(i);
            }
        }
        return ret;
    }

    private static boolean containsComponent(int[] arr, int component) {
        for (int element : arr) {
            if (element == component) return true;
        }
        return false;
    }

    ArrayMap<String, Integer> getCustomComponents() {
        return mCustomComponents;
    }

    @VisibleForTesting
    Set<Integer> getAllComponents() {
        Set<Integer> allComponents = new ArraySet<>(Lists.asImmutableList(ALL_COMPONENTS));
        allComponents.addAll(mCustomComponents.values());
        return allComponents;
    }
}
