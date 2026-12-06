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

package com.android.car.stub.launcher;

import android.app.Activity;
import android.app.PendingIntent;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.LauncherApps;
import android.os.Bundle;
import android.util.Log;

import java.util.UUID;

/**
 * Activity that intercepts widget pin requests, forwards them to CarLauncher,
 * and waits for user confirmation before calling accept() with a placeholder widget ID
 * to satisfy the framework and trigger the app's success callback.
 */
public class PinForwarderActivity extends Activity {
    private static final String TAG = "PinForwarderActivity";
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);
    private static final String ACTION_RESPONSE =
            "com.android.car.stub.launcher.ACTION_CONFIRMATION_RESPONSE";
    private static final String EXTRA_RESPONSE_ACCEPTED = "response_accepted";
    private static final int REQUEST_CODE_REPLY = 1001;
    private static final int APPWIDGET_HOST_ID = 2048;
    private static final String ACTION_MANUAL_PIN_SUFFIX = ".ACTION_MANUAL_PIN_WIDGET";
    private static final String KEY_UNIQUE_ACTION = "unique_action";
    private static final String EXTRA_APPWIDGET_PROVIDER = "appwidget_provider";
    private static final String EXTRA_REPLY_PENDING_INTENT = "reply_pending_intent";

    private LauncherApps.PinItemRequest mRequest;
    private AppWidgetHost mAppWidgetHost;
    private String mUniqueAction;
    private boolean mReceiverRegistered = false;

    private final BroadcastReceiver mResponseReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (mUniqueAction == null || !mUniqueAction.equals(intent.getAction())) {
                return;
            }
            boolean accepted = intent.getBooleanExtra(EXTRA_RESPONSE_ACCEPTED, false);
            if (DEBUG) {
                Log.d(TAG, "Received confirmation response: accepted=" + accepted);
            }
            if (!accepted || mRequest == null || !mRequest.isValid()) {
                finish();
                return;
            }

            int placeholderId = AppWidgetManager.INVALID_APPWIDGET_ID;
            try {
                placeholderId = mAppWidgetHost.allocateAppWidgetId();
                if (DEBUG) {
                    Log.d(TAG, "Allocated placeholder widget ID for accept: " + placeholderId);
                }
                Bundle options = new Bundle();
                options.putInt(AppWidgetManager.EXTRA_APPWIDGET_ID, placeholderId);
                boolean success = mRequest.accept(options);
                if (DEBUG) {
                    Log.d(TAG, "PinItemRequest.accept() returned: " + success);
                }
            } catch (Exception e) {
                Log.e(TAG, "Error accepting pin request", e);
            } finally {
                // Always delete the placeholder ID to prevent leaking it in the system server.
                if (placeholderId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    mAppWidgetHost.deleteAppWidgetId(placeholderId);
                }
            }
            finish();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        mAppWidgetHost = new AppWidgetHost(this, APPWIDGET_HOST_ID); // Placeholder host ID

        Intent intent = getIntent();
        if (intent == null) {
            finish();
            return;
        }

        mRequest = intent.getParcelableExtra(LauncherApps.EXTRA_PIN_ITEM_REQUEST,
                LauncherApps.PinItemRequest.class);
        if (mRequest == null || mRequest.getRequestType()
                != LauncherApps.PinItemRequest.REQUEST_TYPE_APPWIDGET) {
            Log.e(TAG, "Invalid or missing PinItemRequest");
            finish();
            return;
        }

        AppWidgetProviderInfo info = mRequest.getAppWidgetProviderInfo(this);
        if (info == null) {
            Log.e(TAG, "AppWidgetProviderInfo is null");
            finish();
            return;
        }

        ComponentName provider = info.provider;
        if (DEBUG) {
            Log.d(TAG, "Forwarding widget provider: " + provider
                    + ", waiting for confirmation...");
        }

        // Restore or generate a unique action for this instance.
        // A unique action prevents PendingIntent collision/reuse when multiple
        // pin requests are processed concurrently.
        if (savedInstanceState != null) {
            mUniqueAction = savedInstanceState.getString(KEY_UNIQUE_ACTION);
        } else {
            mUniqueAction = ACTION_RESPONSE + "_" + UUID.randomUUID().toString();
        }

        // Register private receiver for CarLauncher response.
        // It must be NOT_EXPORTED to prevent spoofing.
        registerReceiver(mResponseReceiver,
                new IntentFilter(mUniqueAction),
                Context.RECEIVER_NOT_EXPORTED);
        mReceiverRegistered = true;

        // Only send the broadcast on first creation. If recreated (e.g., due to Day/Night mode
        // switching), the dialog is already shown, so we only re-register the receiver to catch
        // the reply.
        if (savedInstanceState == null) {
            // Create secure reply PendingIntent
            Intent replyTarget = new Intent(mUniqueAction)
                    .setPackage(getPackageName());
            PendingIntent replyPendingIntent = PendingIntent.getBroadcast(
                    this,
                    REQUEST_CODE_REPLY,
                    replyTarget,
                    PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_MUTABLE);

            // Forward to CarLauncher
            String launcherPackage = getString(R.string.config_car_launcher_package_name);
            String actionManualPin = launcherPackage + ACTION_MANUAL_PIN_SUFFIX;
            Intent forward = new Intent(actionManualPin);
            forward.setPackage(launcherPackage);
            forward.putExtra(EXTRA_APPWIDGET_PROVIDER, provider);
            forward.putExtra(EXTRA_REPLY_PENDING_INTENT, replyPendingIntent);
            sendBroadcast(forward);
        }

        // Do NOT call finish() yet, wait for response
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(KEY_UNIQUE_ACTION, mUniqueAction);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (mReceiverRegistered) {
            // Ensure we don't leak the receiver.
            unregisterReceiver(mResponseReceiver);
            mReceiverRegistered = false;
        }
    }
}
