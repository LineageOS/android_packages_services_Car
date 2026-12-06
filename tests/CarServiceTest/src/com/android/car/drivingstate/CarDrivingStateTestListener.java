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

package com.android.car.drivingstate;

import android.car.drivingstate.CarDrivingStateEvent;
import android.car.drivingstate.CarDrivingStateManager;
import android.car.drivingstate.CarUxRestrictions;
import android.car.drivingstate.CarUxRestrictionsManager;
import android.os.SystemClock;
import android.util.Log;

import com.android.internal.annotations.GuardedBy;

/**
 * A test listener that monitors and caches changes to car driving states and UX restrictions,
 * providing blocking mechanisms to synchronize tests with state transitions.
 */
public final class CarDrivingStateTestListener implements
        CarDrivingStateManager.CarDrivingStateEventListener,
        CarUxRestrictionsManager.OnUxRestrictionsChangedListener {

    private static final String TAG = CarDrivingStateTestListener.class.getSimpleName();
    private static final long DEFAULT_WAIT_TIMEOUT_MS = 3000;

    private final Object mDrivingStateLock = new Object();
    @GuardedBy("mDrivingStateLock")
    private CarDrivingStateEvent mLastEvent = null;

    private final Object mUxRLock = new Object();
    @GuardedBy("mUxRLock")
    private CarUxRestrictions mLastRestrictions = null;

    /**
     * Resets the listener state by clearing the cached events and restrictions.
     */
    public void reset() {
        synchronized (mDrivingStateLock) {
            mLastEvent = null;
        }
        synchronized (mUxRLock) {
            mLastRestrictions = null;
        }
    }

    /**
     * Blocks until a driving state event is received, or times out.
     */
    public CarDrivingStateEvent waitForDrivingStateChange() throws InterruptedException {
        long start = SystemClock.uptimeMillis();

        synchronized (mDrivingStateLock) {
            while (mLastEvent == null
                    && (start + DEFAULT_WAIT_TIMEOUT_MS > SystemClock.uptimeMillis())) {
                mDrivingStateLock.wait(100L);
            }
            return mLastEvent;
        }
    }

    @Override
    public void onDrivingStateChanged(CarDrivingStateEvent event) {
        Log.d(TAG, "onDrivingStateChanged, event: " + event.eventValue);
        synchronized (mDrivingStateLock) {
            mLastEvent = event;
            mDrivingStateLock.notifyAll();
        }
    }

    /**
     * Blocks until the active restrictions match the expected restrictions, or times out.
     */
    public CarUxRestrictions waitForUxRestrictionsChange(int expectedRestrictions)
            throws InterruptedException {
        long start = SystemClock.uptimeMillis();
        synchronized (mUxRLock) {
            while ((mLastRestrictions == null
                    || mLastRestrictions.getActiveRestrictions() != expectedRestrictions)
                    && (start + DEFAULT_WAIT_TIMEOUT_MS > SystemClock.uptimeMillis())) {
                mUxRLock.wait(100L);
            }
            return mLastRestrictions;
        }
    }

    /**
     * Blocks until the requires DO status matches the expected DO status, or times out.
     */
    public CarUxRestrictions waitForUxRestrictionsChange(boolean expectedDo)
            throws InterruptedException {
        long start = SystemClock.uptimeMillis();
        synchronized (mUxRLock) {
            while ((mLastRestrictions == null
                    || mLastRestrictions.isRequiresDistractionOptimization() != expectedDo)
                    && (start + DEFAULT_WAIT_TIMEOUT_MS > SystemClock.uptimeMillis())) {
                mUxRLock.wait(100L);
            }
            return mLastRestrictions;
        }
    }

    @Override
    public void onUxRestrictionsChanged(CarUxRestrictions restrictions) {
        Log.d(TAG, "onUxRestrictionsChanged, restrictions: "
                + restrictions.getActiveRestrictions());
        synchronized (mUxRLock) {
            mLastRestrictions = restrictions;
            mUxRLock.notifyAll();
        }
    }
}
