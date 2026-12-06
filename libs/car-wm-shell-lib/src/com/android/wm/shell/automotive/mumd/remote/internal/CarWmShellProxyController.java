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
package com.android.wm.shell.automotive.mumd.remote.internal;

import static com.android.wm.shell.automotive.Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL;
import static com.android.wm.shell.automotive.mumd.common.AutoWmShellUtils.isSecondaryMUMDScalableUIEnabled;

import android.annotation.FlaggedApi;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Process;
import android.os.RemoteException;
import android.os.UserHandle;
import android.util.Log;

import com.android.internal.annotations.VisibleForTesting;
import com.android.wm.shell.automotive.mumd.host.ICarWmShellHost;
import com.android.wm.shell.dagger.WMSingleton;
import com.android.wm.shell.shared.annotations.ShellMainThread;

import java.util.List;

import javax.inject.Inject;

/**
 * A controller that manages the connection to the CarWmShellHostService.
 */
@WMSingleton
public class CarWmShellProxyController {
    private static final String TAG = CarWmShellProxyController.class.getSimpleName();
    private static final boolean DEBUG = Build.isDebuggable();

    @VisibleForTesting
    static final String ACTION_CONNECT_TO_HOST =
            "com.android.wm.shell.automotive.action.CAR_WM_SHELL_HOST_SERVICE";
    private static final long DEFERRED_CALLBACK_MILLIS = 5000;
    private static final long MAX_BACKOFF_MILLIS = 5 * 60 * 1000;
    private static final long BACKOFF_MILLIS = 1000;

    private Context mContext;
    private Handler mHandler;
    private CarWmShellProxy mProxy;
    private IBinder mHost;

    private boolean mBound;
    private int mConnectionBackoffAttempts;
    private final Intent mHostServiceIntent;
    private Runnable mOnServiceConnectedCallback;
    private final String mSystemUIPackageName;

    private final Runnable mConnectionRunnable = () ->
            startConnectionToHost("runnable: startConnectionToHost");

    private final Runnable mDeferredConnectionCallback = () -> {
        Log.w(TAG, "Binder supposed established connection but actual connection to service "
                + "timed out, trying again");
        retryConnectionWithBackoff();
    };

    private final IBinder.DeathRecipient mHostServiceDeathRcpt = this::cleanupAfterDeath;

    private ServiceConnection mServiceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            if (DEBUG) {
                Log.i(TAG, "Host service connected.");
            }
            mConnectionBackoffAttempts = 0;
            mHandler.removeCallbacks(mDeferredConnectionCallback);
            mHandler.removeCallbacks(mConnectionRunnable);

            ICarWmShellHost host = ICarWmShellHost.Stub.asInterface(service);
            try {
                service.linkToDeath(mHostServiceDeathRcpt, /* flags= */ 0);
                host.addProxy(mContext.getUserId(), mProxy);
            } catch (RemoteException e) {
                Log.e(TAG, "Lost connection to Host service", e);
                disconnectFromHostService("Lost connection to Host service");
                retryConnectionWithBackoff();
                return;
            }

            mProxy.setHost(host);
            mHost = service;

            if (mOnServiceConnectedCallback != null) {
                mHandler.post(mOnServiceConnectedCallback);
            }
        }

        @Override
        public void onNullBinding(ComponentName name) {
            Log.w(TAG, "Null binding of '" + name + "', try reconnecting");
            retryConnectionWithBackoff();
        }

        @Override
        public void onBindingDied(ComponentName name) {
            Log.w(TAG, "Binding died of '" + name + "', try reconnecting");
            retryConnectionWithBackoff();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            Log.w(TAG, "Service disconnected.");
        }
    };

    @Inject
    public CarWmShellProxyController(Context context, @ShellMainThread Handler handler,
            CarWmShellProxy proxy) {
        mContext = context;
        mProxy = proxy;
        mHandler = handler;
        mSystemUIPackageName = context.getResources()
                .getString(com.android.internal.R.string.config_systemUi);
        mHostServiceIntent = new Intent(ACTION_CONNECT_TO_HOST).setPackage(mSystemUIPackageName);
    }

    /**
     * Starts the controller and connects to the host service.
     */
    @FlaggedApi(FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void start(Runnable serviceConnectedCallback) {
        if (!isSecondaryMUMDScalableUIEnabled()) {
            return;
        }
        if (DEBUG) {
            Log.d(TAG, "CarWmShellProxyController is starting. userId=" + Process.myUserHandle());
        }
        mOnServiceConnectedCallback = serviceConnectedCallback;
        startConnectionToHost("Start of CarWmShellProxyController");
    }

    /**
     * Updates display ids for a passenger.
     *
     * The Transition handler for passengers is registered to the transition handler mediator of
     * car-wm-shell for user 0. After the transition handlers for the passengers are registered,
     * the appropriate transition handler for each transition is selected based on the display ID
     * of the logged-in user. This display ID must be sent to the host via the proxy.
     *
     * @param userId The user id to update display IDs
     * @param displayIds The display IDs for user
     */
    @FlaggedApi(FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void updateDisplayIdsForUser(int userId, List<Integer> displayIds) {
        mProxy.updateDisplayIdsForUser(userId, displayIds);
    }

    private void startConnectionToHost(String reason) {
        disconnectFromHostService(reason);

        try {
            mBound = mContext.bindServiceAsUser(mHostServiceIntent,
                    mServiceConnection,
                    Context.BIND_AUTO_CREATE | Context.BIND_FOREGROUND_SERVICE_WHILE_AWAKE,
                    UserHandle.SYSTEM);
        } catch (SecurityException e) {
            Log.e(TAG, "Unable to bind because of security error", e);
        }
        if (mBound) {
            // Ensure that connection has been established even if it thinks it is bound
            mHandler.postDelayed(mDeferredConnectionCallback, DEFERRED_CALLBACK_MILLIS);
        } else {
            // Retry after exponential backoff timeout
            retryConnectionWithBackoff();
        }
    }

    private void cleanupAfterDeath() {
        Log.w(TAG, "Host service died. Try to reconnect...");
        retryConnectionWithBackoff();
    }

    private void disconnectFromHostService(String disconnectReason) {
        if (DEBUG) {
            Log.d(TAG, "disconnectedFromHostService bound?: " + mBound
                    + " disconnectReason: " + disconnectReason);
        }

        if (mBound) {
            mContext.unbindService(mServiceConnection);
            mBound = false;
        }

        if (mHost != null) {
            mHost.unlinkToDeath(mHostServiceDeathRcpt, /* flags= */ 0);
            mHost = null;
        }
    }

    private void retryConnectionWithBackoff() {
        if (mHandler.hasCallbacks(mConnectionRunnable)) {
            return;
        }
        final long timeoutMs = (long) Math.min(
                Math.scalb(BACKOFF_MILLIS, mConnectionBackoffAttempts), MAX_BACKOFF_MILLIS);
        mHandler.postDelayed(mConnectionRunnable, timeoutMs);
        mConnectionBackoffAttempts++;
        Log.w(TAG, "Failed to connect on attempt " + mConnectionBackoffAttempts
                + " will try again in " + timeoutMs + "ms");
    }
}
