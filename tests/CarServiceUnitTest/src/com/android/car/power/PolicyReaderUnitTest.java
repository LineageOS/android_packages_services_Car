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

package com.android.car.power;

import static com.google.common.truth.Truth.assertThat;

import org.junit.Before;
import org.junit.Test;

public final class PolicyReaderUnitTest {
    private final PolicyReader mPolicyReader = new PolicyReader();

    @Before
    public void setUp() throws Exception {
        mPolicyReader.init();
    }

    @Test
    public void testDefinePowerPolicy() throws Exception {
        // test definition with empty
        assertThat(mPolicyReader.definePowerPolicy("", new String[]{}, new String[]{})).isEqualTo(
                PolicyOperationStatus.ERROR_INVALID_POWER_POLICY_ID);
        // test definition with null string
        assertThat(mPolicyReader.definePowerPolicy(null, new String[]{}, new String[]{})).isEqualTo(
                PolicyOperationStatus.ERROR_INVALID_POWER_POLICY_ID);
        // test policies with duplicate names
        assertThat(mPolicyReader.definePowerPolicy("duplicate_policy", new String[]{},
                new String[]{})).isEqualTo(PolicyOperationStatus.OK);
        assertThat(mPolicyReader.definePowerPolicy("duplicate_policy", new String[]{},
                new String[]{})).isEqualTo(
                PolicyOperationStatus.ERROR_DOUBLE_REGISTERED_POWER_POLICY_ID);
        // test policy with duplicate components
        assertThat(mPolicyReader.definePowerPolicy("policy_with_duplicate_elements",
                new String[]{"AUDIO", "MEDIA", "DISPLAY"}, new String[]{"DISPLAY"})).isEqualTo(
                PolicyOperationStatus.ERROR_DUPLICATED_POWER_COMPONENT);
        // test policy with duplicate custom components
        assertThat(mPolicyReader.definePowerPolicy("policy_with_duplicate_custom_elements",
                new String[]{"1000", "MEDIA"}, new String[]{"1000", "DISPLAY"})).isEqualTo(
                PolicyOperationStatus.ERROR_DUPLICATED_POWER_COMPONENT);
        // test policy with duplicate custom components
        assertThat(mPolicyReader.definePowerPolicy("policy_with_custom_elements",
                new String[]{"1001", "MEDIA"}, new String[]{"1000", "DISPLAY"})).isEqualTo(
                PolicyOperationStatus.OK);
    }

    @Test
    public void testBasicPowerPoliciesRegisteredByDefault() {
        assertThat(mPolicyReader.getPowerPolicy("system_power_policy_all_on")).isNotNull();
        assertThat(mPolicyReader.getPowerPolicy("system_power_policy_initial_on")).isNotNull();
    }
}
