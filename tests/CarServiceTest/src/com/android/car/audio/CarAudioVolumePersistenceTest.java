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

package com.android.car.audio;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.ActivityManager;
import android.car.Car;
import android.car.CarOccupantZoneManager;
import android.car.media.CarAudioManager;
import android.car.media.CarAudioZoneConfigInfo;
import android.content.Context;
import android.os.UserHandle;
import android.provider.Settings;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.MediumTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@RunWith(AndroidJUnit4.class)
@MediumTest
public class CarAudioVolumePersistenceTest {

    @FunctionalInterface
    private interface PersistenceTestRunnable {
        void run(int zoneId, int groupId) throws Exception;
    }

    private Context mContext;
    private Car mCar;
    private CarAudioManager mCarAudioManager;

    @Before
    public void setUp() throws Exception {
        mContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        CountDownLatch latch = new CountDownLatch(1);
        mCar = Car.createCar(mContext, null, 10000, (car, ready) -> {
            if (ready) {
                latch.countDown();
            }
        });
        assertThat(mCar).isNotNull();
        assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        mCarAudioManager = (CarAudioManager) mCar.getCarManager(Car.AUDIO_SERVICE);
        assertThat(mCarAudioManager).isNotNull();
    }

    @After
    public void tearDown() {
        if (mCar != null) {
            mCar.disconnect();
        }
    }

    @Test
    public void testVolumeIndexPersistence() throws Exception {
        runPersistenceTestAcrossAllGroups(this::verifyVolumeIndexPersistence);
    }

    @Test
    public void testVolumePersistenceAtMinBoundary() throws Exception {
        runPersistenceTestAcrossAllGroups(this::verifyVolumePersistenceAtMinBoundary);
    }

    @Test
    public void testVolumePersistenceAtMaxBoundary() throws Exception {
        runPersistenceTestAcrossAllGroups(this::verifyVolumePersistenceAtMaxBoundary);
    }

    private void runPersistenceTestAcrossAllGroups(PersistenceTestRunnable runnable)
            throws Exception {
        List<Integer> zoneIds = mCarAudioManager.getAudioZoneIds();
        assertThat(zoneIds).isNotEmpty();
        for (int zoneId : zoneIds) {
            int groupCount = mCarAudioManager.getVolumeGroupCount(zoneId);
            assertThat(groupCount).isGreaterThan(0);
            for (int groupId = 0; groupId < groupCount; groupId++) {
                runnable.run(zoneId, groupId);
            }
        }
    }

    private int getActiveConfigId(int zoneId) {
        CarAudioZoneConfigInfo configInfo =
                mCarAudioManager.getCurrentAudioZoneConfigInfo(zoneId);
        return configInfo != null ? configInfo.getConfigId() : 0;
    }

    private String getSettingKey(int zoneId, int groupId) {
        int configId = getActiveConfigId(zoneId);
        return "android.car.VOLUME_GROUP/" + zoneId + "/" + configId + "/" + groupId;
    }

    private void verifyVolumeIndexPersistence(int zoneId, int groupId) throws Exception {
        int originalVolume = mCarAudioManager.getGroupVolume(zoneId, groupId);
        int maxVolume = mCarAudioManager.getGroupMaxVolume(zoneId, groupId);
        int minVolume = mCarAudioManager.getGroupMinVolume(zoneId, groupId);

        int targetVolume = originalVolume < maxVolume ? originalVolume + 1 : originalVolume - 1;
        if (targetVolume < minVolume) {
            targetVolume = minVolume;
        }

        setAndVerifyPersistedVolume(zoneId, groupId, targetVolume, originalVolume);
    }

    private void verifyVolumePersistenceAtMinBoundary(int zoneId, int groupId) throws Exception {
        int originalVolume = mCarAudioManager.getGroupVolume(zoneId, groupId);
        int minVolume = mCarAudioManager.getGroupMinVolume(zoneId, groupId);

        setAndVerifyPersistedVolume(zoneId, groupId, minVolume, originalVolume);
    }

    private void verifyVolumePersistenceAtMaxBoundary(int zoneId, int groupId) throws Exception {
        int originalVolume = mCarAudioManager.getGroupVolume(zoneId, groupId);
        int maxVolume = mCarAudioManager.getGroupMaxVolume(zoneId, groupId);

        setAndVerifyPersistedVolume(zoneId, groupId, maxVolume, originalVolume);
    }

    private void setAndVerifyPersistedVolume(int zoneId, int groupId, int targetVolume,
            int originalVolume)
            throws Exception {
        try {
            mCarAudioManager.setGroupVolume(zoneId, groupId, targetVolume, 0);

            assertWithMessage(
                    "Volume index should update immediately in manager for zone: "
                            + zoneId + ", group: " + groupId)
                    .that(mCarAudioManager.getGroupVolume(zoneId, groupId))
                    .isEqualTo(targetVolume);

            String settingKey = getSettingKey(zoneId, groupId);

            // Note: CarAudioService writes to Settings.System synchronously on the calling
            // binder thread, ensuring that direct reads immediately following the set
            // will never flake.
            CarOccupantZoneManager occupantZoneManager = (CarOccupantZoneManager)
                    mCar.getCarManager(Car.CAR_OCCUPANT_ZONE_SERVICE);
            CarOccupantZoneManager.OccupantZoneInfo occupant =
                    occupantZoneManager.getOccupantForAudioZoneId(zoneId);
            int userId = occupant != null
                    ? occupantZoneManager.getUserForOccupant(occupant)
                    : CarOccupantZoneManager.INVALID_USER_ID;

            if (userId == CarOccupantZoneManager.INVALID_USER_ID) {
                userId = ActivityManager.getCurrentUser();
            }

            Context userContext = mContext.createContextAsUser(UserHandle.of(userId), 0);

            int persistedVolume = Settings.System.getInt(
                    userContext.getContentResolver(), settingKey, Integer.MIN_VALUE);

            assertWithMessage(
                    "Volume index must be physically persisted in Settings.System database"
                            + " for zone: " + zoneId + ", group: " + groupId)
                    .that(persistedVolume)
                    .isEqualTo(targetVolume);

        } finally {
            mCarAudioManager.setGroupVolume(zoneId, groupId, originalVolume, 0);
        }
    }
}
