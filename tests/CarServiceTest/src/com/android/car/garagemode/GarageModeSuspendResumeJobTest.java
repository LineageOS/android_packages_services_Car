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

package com.android.car.garagemode;

import static com.android.compatibility.common.util.ShellUtils.runShellCommand;
import static com.google.common.truth.Truth.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.os.PersistableBundle;
import android.util.Log;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.MediumTest;

import com.android.compatibility.common.util.PollingCheck;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.TimeUnit;

/**
 * Tests Garage Mode with suspend / resume and long running jobs.
 */
@RunWith(AndroidJUnit4.class)
@MediumTest
public class GarageModeSuspendResumeJobTest {

    private static final String TAG = "GarageModeSuspendResumeJobTest";
    private static final long TIMEOUT_MS = 25_000L;

    private Context mContext;
    private JobScheduler mJobScheduler;
    private CompliantGarageJobService mCompliantService;

    @Before
    public void setUp() {
        mContext = ApplicationProvider.getApplicationContext();
        mJobScheduler = mContext.getSystemService(JobScheduler.class);
        mJobScheduler.cancelAll();
        mCompliantService = new CompliantGarageJobService();
    }

    @After
    public void tearDown() {
        if (mJobScheduler != null) {
            mJobScheduler.cancelAll();
        }
        try {
            executeShellCommand("cmd car_service resume");
        } catch (Exception e) {
            Log.w(TAG, "Best effort resume during tearDown failed", e);
        }

        CompliantGarageJobService.clearInstanceForTest();
    }

    /**
     * Tests that a compliant job stops on onStopJob.
     */
    @Test
    public void testCompliantJob_unit_stopsOnJobStop() throws Exception {
        mCompliantService.onStartJob(createMockParams(101));
        PollingCheck.check("Worker thread failed to start", TIMEOUT_MS,
                () -> mCompliantService.isWorkerThreadRunning());

        mCompliantService.onStopJob(createMockParams(101));

        assertThat(mCompliantService.getCompletionLatch().await(
                TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        assertThat(mCompliantService.isWorkerThreadRunning()).isFalse();
    }

    /**
     * Tests real CPMS Suspend-to-RAM and Garage Mode execution.
     */
    @Test
    public void testRealSystemSuspendResume_garageModeExecution() throws Exception {
        ComponentName compliantComp =
                new ComponentName(mContext, CompliantGarageJobService.class);
        PersistableBundle extras = new PersistableBundle();
        extras.putInt(CompliantGarageJobService.EXTRA_WORK_DURATION_TICKS, 5);
        extras.putLong(CompliantGarageJobService.EXTRA_TICK_INTERVAL_MS, 100L);
        JobInfo jobInfo = new JobInfo.Builder(301, compliantComp)
                .setRequiresDeviceIdle(true)
                .setExtras(extras)
                .build();
        int result = mJobScheduler.schedule(jobInfo);
        assertThat(result).isEqualTo(JobScheduler.RESULT_SUCCESS);

        // Trigger real simulated Suspend-to-RAM with automatic wakeup after 3 seconds
        String output = executeShellCommand(
                "cmd car_service suspend --simulate --wakeup-after 3");
        assertThat(output).doesNotContain("failed");

        PollingCheck.check("Job instance never created", TIMEOUT_MS,
                () -> CompliantGarageJobService.getInstance() != null);
        CompliantGarageJobService scheduledInstance =
                CompliantGarageJobService.getInstance();
        assertThat(scheduledInstance).isNotNull();

        assertThat(scheduledInstance.getCompletionLatch().await(
                TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        assertThat(scheduledInstance.isWorkerThreadRunning()).isFalse();
    }

    private String executeShellCommand(String command) {
        return runShellCommand(command);
    }

    private JobParameters createMockParams(int jobId) {
        JobParameters params = mock(JobParameters.class);
        doReturn(jobId).when(params).getJobId();
        return params;
    }
}