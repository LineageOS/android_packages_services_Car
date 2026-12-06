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

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.os.PersistableBundle;
import android.util.Log;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * JobService that properly implements onStopJob by terminating background work threads.
 */
public class CompliantGarageJobService extends JobService {
    private static final String TAG = "CompliantGarageJob";

    public static final String EXTRA_WORK_DURATION_TICKS = "extra_work_duration_ticks";
    public static final String EXTRA_TICK_INTERVAL_MS = "extra_tick_interval_ms";
    public static final int DEFAULT_WORK_DURATION_TICKS = 300;
    public static final long DEFAULT_TICK_INTERVAL_MS = 1000L;

    private static final AtomicReference<CompliantGarageJobService> sInstance =
            new AtomicReference<>();

    private final Object mLock = new Object();
    private ExecutorService mExecutor;

    private Future<?> mJobFuture;

    private final AtomicBoolean mIsJobRunning = new AtomicBoolean(false);
    private final AtomicBoolean mIsWorkerThreadActive = new AtomicBoolean(false);

    private CountDownLatch mCompletionLatch = new CountDownLatch(1);
    private CountDownLatch mStopLatch = new CountDownLatch(1);

    public static CompliantGarageJobService getInstance() {
        return sInstance.get();
    }

    public static void clearInstanceForTest() {
        CompliantGarageJobService instance = sInstance.getAndSet(null);
        if (instance != null) {
            synchronized (instance.mLock) {
                instance.stopInternalLocked();
            }
        }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        if (params == null) {
            Log.e(TAG, "onStartJob called with null JobParameters");
            return false;
        }
        synchronized (mLock) {
            Log.i(TAG, "onStartJob triggered for job: " + params.getJobId());
            mIsJobRunning.set(true);
            mCompletionLatch = new CountDownLatch(1);
            final CountDownLatch jobLatch = mCompletionLatch;

            mStopLatch = new CountDownLatch(1);
            final CountDownLatch stopLatch = mStopLatch;

            PersistableBundle extras = params.getExtras();
            final int finalDurationTicks = extras != null
                    ? extras.getInt(EXTRA_WORK_DURATION_TICKS, DEFAULT_WORK_DURATION_TICKS)
                    : DEFAULT_WORK_DURATION_TICKS;
            final long finalTickIntervalMs = extras != null
                    ? extras.getLong(EXTRA_TICK_INTERVAL_MS, DEFAULT_TICK_INTERVAL_MS)
                    : DEFAULT_TICK_INTERVAL_MS;

            if (mJobFuture != null && !mJobFuture.isDone()) {
                mJobFuture.cancel(true);
            }

            if (mExecutor == null || mExecutor.isShutdown()) {
                mExecutor = Executors.newSingleThreadExecutor();
            }

            mJobFuture = mExecutor.submit(() -> {
                mIsWorkerThreadActive.set(true);
                try {
                    Log.i(TAG, "Starting long-running maintenance task...");
                    for (int i = 0; i < finalDurationTicks; i++) {
                        if (Thread.currentThread().isInterrupted()) {
                            Log.w(TAG, "Worker thread interrupted. Halting.");
                            break;
                        }
                        if (stopLatch.await(finalTickIntervalMs, TimeUnit.MILLISECONDS)) {
                            Log.w(TAG, "Worker thread received stop signal. Halting.");
                            break;
                        }
                        Log.d(TAG, "Job progress: " + i + " ticks");
                    }
                } catch (InterruptedException e) {
                    Log.w(TAG, "Job worker thread interrupted during sleep.");
                    Thread.currentThread().interrupt();
                } finally {
                    synchronized (mLock) {
                        if (mIsJobRunning.get() && !Thread.currentThread().isInterrupted()) {
                            mIsJobRunning.set(false);
                            try {
                                jobFinished(params, false);
                            } catch (NullPointerException ignored) {
                                // In unit test context, jobFinished may throw NPE due to
                                // uninitialized JobServiceEngine.
                            }
                        }
                    }
                    mIsWorkerThreadActive.set(false);
                    jobLatch.countDown();
                    Log.i(TAG, "Worker thread terminated.");
                }
            });
            sInstance.set(this);
        }
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        synchronized (mLock) {
            if (params == null) {
                Log.e(TAG, "onStopJob called with null JobParameters");
                stopInternalLocked();
                return false;
            }
            Log.i(TAG, "onStopJob called for job: " + params.getJobId());
            stopInternalLocked();
            return false;
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        Log.i(TAG, "onDestroy called - halting all background worker threads.");
        synchronized (mLock) {
            stopInternalLocked();
        }
        sInstance.compareAndSet(this, null);
    }

    private void stopInternalLocked() {
        if (mJobFuture != null && !mJobFuture.isDone()) {
            mJobFuture.cancel(true);
        }
        if (mStopLatch != null) {
            mStopLatch.countDown();
        }
        if (mExecutor != null && !mExecutor.isShutdown()) {
            mExecutor.shutdownNow();
        }
        mIsJobRunning.set(false);
    }

    public boolean isWorkerThreadRunning() {
        return mIsWorkerThreadActive.get();
    }

    public CountDownLatch getCompletionLatch() {
        synchronized (mLock) {
            return mCompletionLatch;
        }
    }
}