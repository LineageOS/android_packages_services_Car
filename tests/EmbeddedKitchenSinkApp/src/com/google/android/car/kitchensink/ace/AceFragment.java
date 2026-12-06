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

package com.google.android.car.kitchensink.ace;

import android.annotation.Nullable;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationCompat.Action;
import androidx.core.app.Person;
import androidx.core.app.RemoteInput;
import androidx.fragment.app.Fragment;

import com.google.android.car.kitchensink.KitchenSinkActivity;
import com.google.android.car.kitchensink.R;

import java.util.Arrays;
import java.util.concurrent.Executors;

/**
 * Fragment to test, inspect, and control Auto Context Engine (ACE) settings and configurations.
 */
public class AceFragment extends Fragment {
    private static final String TAG = "AceFragment";
    private Context mContext;

    // Keys defined directly as robust fallback constants
    private static final String PERSONAL_CONTEXT_ENABLED = "personal_context_enabled";
    private static final String PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT =
            "personal_context_mode_enabled_default";

    // UI Elements: PERSONAL_CONTEXT_ENABLED
    private TextView mStatusCurrentUser;
    private TextView mStatusUser0;
    private Button mBtnEnableCurrent;
    private Button mBtnDisableCurrent;
    private Button mBtnEnableUser0;
    private Button mBtnDisableUser0;

    // UI Elements: PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT
    private TextView mStatusModeCurrentUser;
    private TextView mStatusModeUser0;
    private Button mBtnModeEnableCurrent;
    private Button mBtnModeDisableCurrent;
    private Button mBtnModeEnableUser0;
    private Button mBtnModeDisableUser0;

    // Send Navigation Notification
    private Button mBtnSendNavigation;
    private Button mBtnSendSmartReply;
    private Button mBtnSendSmartCall;
    private Button mBtnSendJsonNavigation;
    private Button mBtnSendJsonRecall;
    private Button mBtnSendJsonCall;
    private Button mBtnSendJsonReminder;

    // Config elements
    private LinearLayout mConfigContainer;

    // Notif Log Text
    private TextView mNotifLogText;

    @Nullable
    @Override
    public View onCreateView(LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.ace_fragment, container, false);
        mContext = requireContext();

        // Bind: PERSONAL_CONTEXT_ENABLED
        mStatusCurrentUser = view.findViewById(R.id.status_current_user);
        mStatusUser0 = view.findViewById(R.id.status_user_0);
        mBtnEnableCurrent = view.findViewById(R.id.btn_enable_current);
        mBtnDisableCurrent = view.findViewById(R.id.btn_disable_current);
        mBtnEnableUser0 = view.findViewById(R.id.btn_enable_user0);
        mBtnDisableUser0 = view.findViewById(R.id.btn_disable_user0);

        // Bind: PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT
        mStatusModeCurrentUser = view.findViewById(R.id.status_mode_current_user);
        mStatusModeUser0 = view.findViewById(R.id.status_mode_user_0);
        mBtnModeEnableCurrent = view.findViewById(R.id.btn_mode_enable_current);
        mBtnModeDisableCurrent = view.findViewById(R.id.btn_mode_disable_current);
        mBtnModeEnableUser0 = view.findViewById(R.id.btn_mode_enable_user0);
        mBtnModeDisableUser0 = view.findViewById(R.id.btn_mode_disable_user0);

        // Bind: Send Navigation Button
        mBtnSendNavigation = view.findViewById(R.id.btn_send_navigation);
        mBtnSendSmartReply = view.findViewById(R.id.btn_send_smart_reply);
        mBtnSendSmartCall = view.findViewById(R.id.btn_send_smart_call);
        mBtnSendJsonNavigation = view.findViewById(R.id.btn_send_json_navigation);
        mBtnSendJsonRecall = view.findViewById(R.id.btn_send_json_recall);
        mBtnSendJsonCall = view.findViewById(R.id.btn_send_json_call);
        mBtnSendJsonReminder = view.findViewById(R.id.btn_send_json_reminder);

        // Bind Config
        mConfigContainer = view.findViewById(R.id.config_container);

        // Bind Notif Log Text
        mNotifLogText = view.findViewById(R.id.notif_log_text);

        setupListeners();
        refreshStatus();
        loadPlatformConfigs();

        // Run dynamic listener activation asynchronously in the background
        Executors.newSingleThreadExecutor().execute(() -> {
            AceNotificationListenerService.enable(mContext);
        });

        AceNotificationListenerService.setRankingUpdateListener(summary -> {
            if (getActivity() != null) {
                getActivity().runOnUiThread(() -> {
                    if (mNotifLogText != null) {
                        mNotifLogText.setText(summary);
                    }
                });
            }
        });

        return view;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        AceNotificationListenerService.setRankingUpdateListener(null);
    }

    private void setupListeners() {
        // Listeners: PERSONAL_CONTEXT_ENABLED
        mBtnEnableCurrent.setOnClickListener(v -> {
            setSecureSetting(PERSONAL_CONTEXT_ENABLED, mContext.getUserId(), 1);
            refreshStatus();
        });
        mBtnDisableCurrent.setOnClickListener(v -> {
            setSecureSetting(PERSONAL_CONTEXT_ENABLED, mContext.getUserId(), 0);
            refreshStatus();
        });
        mBtnEnableUser0.setOnClickListener(v -> {
            setSecureSetting(PERSONAL_CONTEXT_ENABLED, 0, 1);
            refreshStatus();
        });
        mBtnDisableUser0.setOnClickListener(v -> {
            setSecureSetting(PERSONAL_CONTEXT_ENABLED, 0, 0);
            refreshStatus();
        });

        // Listeners: PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT
        mBtnModeEnableCurrent.setOnClickListener(v -> {
            setSecureSetting(PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT, mContext.getUserId(), 1);
            refreshStatus();
        });
        mBtnModeDisableCurrent.setOnClickListener(v -> {
            setSecureSetting(PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT, mContext.getUserId(), 0);
            refreshStatus();
        });
        mBtnModeEnableUser0.setOnClickListener(v -> {
            setSecureSetting(PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT, 0, 1);
            refreshStatus();
        });
        mBtnModeDisableUser0.setOnClickListener(v -> {
            setSecureSetting(PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT, 0, 0);
            refreshStatus();
        });

        // Listener: Send Navigation & Smart Reply
        mBtnSendNavigation.setOnClickListener(v -> sendNavigationNotification());
        if (mBtnSendSmartReply != null) {
            mBtnSendSmartReply.setOnClickListener(v -> sendSmartReplyNotification());
        }
        if (mBtnSendSmartCall != null) {
            mBtnSendSmartCall.setOnClickListener(v -> sendSmartCallNotification());
        }
        if (mBtnSendJsonNavigation != null) {
            mBtnSendJsonNavigation.setOnClickListener(v -> sendJsonNavigationNotification());
        }
        if (mBtnSendJsonRecall != null) {
            mBtnSendJsonRecall.setOnClickListener(v -> sendJsonRecallNotification());
        }
        if (mBtnSendJsonCall != null) {
            mBtnSendJsonCall.setOnClickListener(v -> sendJsonCallNotification());
        }
        if (mBtnSendJsonReminder != null) {
            mBtnSendJsonReminder.setOnClickListener(v -> sendJsonReminderNotification());
        }
    }

    private void setSecureSetting(String key, int userId, int value) {
        try {
            boolean success = Settings.Secure.putIntForUser(
                    mContext.getContentResolver(),
                    key,
                    value,
                    userId);
            Toast.makeText(mContext, "Set " + key + " to " + value
                    + " for User " + userId + " (Success: " + success + ")",
                    Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Log.e(TAG, "Failed to set secure setting " + key + " for user " + userId, e);
            Toast.makeText(mContext, "Error: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void refreshStatus() {
        int currentUserId = mContext.getUserId();
        Executors.newSingleThreadExecutor().execute(() -> {
            // 1. PERSONAL_CONTEXT_ENABLED
            int enabledCurrentVal = getSecureSetting(PERSONAL_CONTEXT_ENABLED, currentUserId);
            int enabledUser0Val = getSecureSetting(PERSONAL_CONTEXT_ENABLED, 0);

            // 2. PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT
            int modeCurrentVal = getSecureSetting(
                    PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT, currentUserId);
            int modeUser0Val = getSecureSetting(PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT, 0);

            if (getActivity() != null) {
                getActivity().runOnUiThread(() -> {
                    mStatusCurrentUser.setText(
                            enabledCurrentVal == 1 ? "ENABLED (1)" : "DISABLED (0)");
                    mStatusCurrentUser.setTextColor(
                            enabledCurrentVal == 1 ? 0xFF00E676 : 0xFFFF1744);

                    mStatusUser0.setText(enabledUser0Val == 1 ? "ENABLED (1)" : "DISABLED (0)");
                    mStatusUser0.setTextColor(enabledUser0Val == 1 ? 0xFF00E676 : 0xFFFF1744);

                    mStatusModeCurrentUser.setText(
                            modeCurrentVal == 1 ? "ENABLED (1)" : "DISABLED (0)");
                    mStatusModeCurrentUser.setTextColor(
                            modeCurrentVal == 1 ? 0xFF00E676 : 0xFFFF1744);

                    mStatusModeUser0.setText(modeUser0Val == 1 ? "ENABLED (1)" : "DISABLED (0)");
                    mStatusModeUser0.setTextColor(modeUser0Val == 1 ? 0xFF00E676 : 0xFFFF1744);
                });
            }
        });
    }

    private int getSecureSetting(String key, int userId) {
        try {
            return Settings.Secure.getIntForUser(
                    mContext.getContentResolver(),
                    key,
                    0,
                    userId);
        } catch (Exception e) {
            Log.e(TAG, "Failed to read secure setting " + key + " for user " + userId, e);
            return -1;
        }
    }

    private void loadPlatformConfigs() {
        mConfigContainer.removeAllViews();
        TextView loadingText = new TextView(mContext);
        loadingText.setText("Loading configurations...");
        loadingText.setTextColor(0xFFFFFFFF);
        mConfigContainer.addView(loadingText);

        Executors.newSingleThreadExecutor().execute(() -> {
            Resources sysRes = null;
            try {
                sysRes = mContext.getPackageManager().getResourcesForApplication("android");
            } catch (Exception e) {
                Log.e(TAG, "Failed to fetch system resources", e);
            }

            String valService = queryFrameworkConfig(
                    sysRes, "config_enablePersonalContextManagerService", "bool");
            String valIntel = queryFrameworkConfig(
                    sysRes, "config_systemVendorIntelligence", "string");
            String valHint = queryFrameworkConfig(
                    sysRes, "config_allowlistPersonalContextHintReceiving", "array");
            String valInsight = queryFrameworkConfig(
                    sysRes, "config_allowlistPersonalContextInsightPublishing", "array");

            if (getActivity() != null) {
                getActivity().runOnUiThread(() -> {
                    mConfigContainer.removeAllViews();
                    addConfigView("config_enablePersonalContextManagerService", valService);
                    addConfigView("config_systemVendorIntelligence", valIntel);
                    addConfigView("config_allowlistPersonalContextHintReceiving", valHint);
                    addConfigView("config_allowlistPersonalContextInsightPublishing", valInsight);
                });
            }
        });
    }

    private void addConfigView(String name, String value) {
        LinearLayout row = new LinearLayout(mContext);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, 8, 0, 8);

        TextView nameTxt = new TextView(mContext);
        nameTxt.setText(name);
        nameTxt.setTextColor(0xFFB0BEC5);
        nameTxt.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14);
        nameTxt.setTextAppearance(R.style.TextAppearance_CarUi_Body2);

        TextView valTxt = new TextView(mContext);
        valTxt.setText(value);
        valTxt.setTextColor(0xFFFFFFFF);
        valTxt.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16);
        valTxt.setPadding(0, 2, 0, 0);
        valTxt.setTypeface(null, android.graphics.Typeface.BOLD);

        row.addView(nameTxt);
        row.addView(valTxt);

        mConfigContainer.addView(row);
    }

    private String queryFrameworkConfig(Resources sysRes, String name, String type) {
        if (sysRes == null) {
            return "Resources unavailable";
        }
        try {
            int id = sysRes.getIdentifier(name, type, "android");
            if (id == 0) {
                return "Not defined in system resources";
            }
            if ("bool".equals(type)) {
                return sysRes.getBoolean(id) ? "TRUE" : "FALSE";
            } else if ("string".equals(type)) {
                String s = sysRes.getString(id);
                return s == null || s.isEmpty() ? "[Empty String]" : s;
            } else if ("array".equals(type)) {
                String[] arr = sysRes.getStringArray(id);
                return arr == null || arr.length == 0 ? "[] (Empty List)" : Arrays.toString(arr);
            }
        } catch (Exception e) {
            return "Error: " + e.getMessage();
        }
        return "Unknown";
    }

    private void sendNavigationNotification() {
        try {
            clearLogcat();

            if (mNotifLogText != null) {
                mNotifLogText.setText("Waiting for Ranking Update...");
            }

            // 2. Post the notification
            NotificationManager nm = (NotificationManager) mContext
                    .getSystemService(android.content.Context.NOTIFICATION_SERVICE);
            String channelId = "ace_navigation_channel";
            NotificationChannel channel = new NotificationChannel(
                    channelId,
                    "ACE Navigation Suggestions",
                    NotificationManager.IMPORTANCE_HIGH);
            nm.createNotificationChannel(channel);

            Notification notification = new Notification.Builder(mContext, channelId)
                    .setContentTitle("Navigation Suggestion")
                    .setContentText("lets meet at googleplex")
                    .setCategory(Notification.CATEGORY_NAVIGATION)
                    .setSmallIcon(R.drawable.car_ic_mode)
                    .build();

            nm.notify(1001, notification);
            Toast.makeText(mContext, "Navigation Notification Sent!",
                    Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Log.e(TAG, "Failed to send navigation notification", e);
            Toast.makeText(mContext, "Error: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void sendSmartReplyNotification() {
        try {
            clearLogcat();

            if (mNotifLogText != null) {
                mNotifLogText.setText("Waiting for Ranking Update...");
            }

            // 2. Post the notification
            NotificationManager nm = (NotificationManager) mContext
                    .getSystemService(android.content.Context.NOTIFICATION_SERVICE);
            String channelId = "ace_smart_reply_channel";
            NotificationChannel channel = new NotificationChannel(
                    channelId,
                    "ACE Smart Reply Suggestions",
                    NotificationManager.IMPORTANCE_HIGH);
            nm.createNotificationChannel(channel);

            Notification notification = new Notification.Builder(mContext, channelId)
                    .setContentTitle("Message from John")
                    .setContentText("what is the number of the nanny")
                    .setCategory(Notification.CATEGORY_MESSAGE)
                    .setSmallIcon(R.drawable.car_ic_mode)
                    .build();

            nm.notify(1002, notification);
            Toast.makeText(mContext, "Smart Reply Notification Sent!",
                    Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Log.e(TAG, "Failed to send smart reply notification", e);
            Toast.makeText(mContext, "Error: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void sendSmartCallNotification() {
        try {
            clearLogcat();

            if (mNotifLogText != null) {
                mNotifLogText.setText("Waiting for Ranking Update...");
            }

            // 2. Post the notification
            NotificationManager nm = (NotificationManager) mContext
                    .getSystemService(android.content.Context.NOTIFICATION_SERVICE);
            String channelId = "ace_smart_call_channel";
            NotificationChannel channel = new NotificationChannel(
                    channelId,
                    "ACE Smart Call Suggestions",
                    NotificationManager.IMPORTANCE_HIGH);
            nm.createNotificationChannel(channel);

            Notification notification = new Notification.Builder(mContext, channelId)
                    .setContentTitle("Message from Sarah")
                    .setContentText("can you call yosemite park")
                    .setCategory(Notification.CATEGORY_MESSAGE)
                    .setSmallIcon(R.drawable.car_ic_mode)
                    .build();

            nm.notify(1003, notification);
            Toast.makeText(mContext, "Smart Action Call Notification Sent!",
                    Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Log.e(TAG, "Failed to send smart call notification", e);
            Toast.makeText(mContext, "Error: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void clearLogcat() {
        try {
            Runtime.getRuntime().exec(new String[]{"logcat", "-c"}).waitFor();
        } catch (Exception e) {
            Log.e(TAG, "Failed to clear logcat buffer", e);
        }
    }

    private void postNotificationDelayed(NotificationManager nm, int id, Notification notification,
            String toastMessage) {
        nm.cancel(id);
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            nm.notify(id, notification);
            Toast.makeText(mContext, toastMessage, Toast.LENGTH_SHORT).show();
        }, 150);
    }

    private PendingIntent createDummyPendingIntent(int id, String action, boolean mutable) {
        Intent intent = new Intent(mContext, KitchenSinkActivity.class).setAction(action);
        int flags = mutable
                ? (PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE)
                : PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getActivity(mContext, id, intent, flags);
    }

    private void sendJsonNavigationNotification() {
        try {
            clearLogcat();

            if (mNotifLogText != null) {
                mNotifLogText.setText("Waiting for Ranking Update...");
            }

            NotificationManager nm = (NotificationManager) mContext
                    .getSystemService(android.content.Context.NOTIFICATION_SERVICE);
            String channelId = "ace_json_nav_channel";
            NotificationChannel channel = new NotificationChannel(
                    channelId,
                    "ACE JSON Navigation Suggestions",
                    NotificationManager.IMPORTANCE_HIGH);
            nm.createNotificationChannel(channel);

            Person user = new Person.Builder()
                    .setName("Driver")
                    .build();
            Person sender = new Person.Builder()
                    .setName("Heather Travis")
                    .build();
            NotificationCompat.MessagingStyle messagingStyle =
                    new NotificationCompat.MessagingStyle(user)
                            .addMessage("Let's meet at Googleplex",
                                    System.currentTimeMillis(), sender);

            PendingIntent playIntent = createDummyPendingIntent(10111, "play", false);
            PendingIntent muteIntent = createDummyPendingIntent(10112, "mute", false);
            PendingIntent replyIntent = createDummyPendingIntent(10113, "reply", true);

            RemoteInput remoteInput = new RemoteInput.Builder("reply_key")
                    .setLabel("Reply")
                    .build();

            Action playAction = new Action.Builder(
                            R.drawable.ic_check_box, "Play", playIntent)
                    .setSemanticAction(Action.SEMANTIC_ACTION_MARK_AS_READ)
                    .setShowsUserInterface(false)
                    .build();

            Action muteAction = new Action.Builder(
                            R.drawable.ic_check_box, "Mute", muteIntent)
                    .setSemanticAction(Action.SEMANTIC_ACTION_MUTE)
                    .setShowsUserInterface(false)
                    .build();

            Action replyAction = new Action.Builder(
                            R.drawable.ic_check_box, "Reply", replyIntent)
                    .setSemanticAction(Action.SEMANTIC_ACTION_REPLY)
                    .setShowsUserInterface(false)
                    .addRemoteInput(remoteInput)
                    .build();

            Notification notification = new NotificationCompat.Builder(mContext, channelId)
                    .setContentTitle("Heather Travis")
                    .setContentText("Let's meet at Googleplex")
                    .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                    .setSmallIcon(R.drawable.car_ic_mode)
                    .setStyle(messagingStyle)
                    .addAction(playAction)
                    .addAction(replyAction)
                    .addAction(muteAction)
                    .build();

            postNotificationDelayed(nm, 1011, notification,
                    "JSON Navigation Notification Sent!");
        } catch (Exception e) {
            Log.e(TAG, "Failed to send JSON navigation notification", e);
            Toast.makeText(mContext, "Error: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void sendJsonRecallNotification() {
        try {
            clearLogcat();

            if (mNotifLogText != null) {
                mNotifLogText.setText("Waiting for Ranking Update...");
            }

            NotificationManager nm = (NotificationManager) mContext
                    .getSystemService(android.content.Context.NOTIFICATION_SERVICE);
            String channelId = "ace_json_recall_channel";
            NotificationChannel channel = new NotificationChannel(
                    channelId,
                    "ACE JSON Recall Suggestions",
                    NotificationManager.IMPORTANCE_HIGH);
            nm.createNotificationChannel(channel);

            Person user = new Person.Builder()
                    .setName("Driver")
                    .build();
            Person sender = new Person.Builder()
                    .setName("Heather Travis")
                    .build();
            NotificationCompat.MessagingStyle messagingStyle =
                    new NotificationCompat.MessagingStyle(user)
                            .addMessage("What's the nanny's number?",
                                    System.currentTimeMillis(), sender);

            PendingIntent playIntent = createDummyPendingIntent(10121, "play", false);
            PendingIntent muteIntent = createDummyPendingIntent(10122, "mute", false);
            PendingIntent replyIntent = createDummyPendingIntent(10123, "reply", true);

            RemoteInput remoteInput = new RemoteInput.Builder("reply_key")
                    .setLabel("Reply")
                    .build();

            Action playAction = new Action.Builder(
                            R.drawable.ic_check_box, "Play", playIntent)
                    .setSemanticAction(Action.SEMANTIC_ACTION_MARK_AS_READ)
                    .setShowsUserInterface(false)
                    .build();

            Action muteAction = new Action.Builder(
                            R.drawable.ic_check_box, "Mute", muteIntent)
                    .setSemanticAction(Action.SEMANTIC_ACTION_MUTE)
                    .setShowsUserInterface(false)
                    .build();

            Action replyAction = new Action.Builder(
                            R.drawable.ic_check_box, "Reply", replyIntent)
                    .setSemanticAction(Action.SEMANTIC_ACTION_REPLY)
                    .setShowsUserInterface(false)
                    .addRemoteInput(remoteInput)
                    .build();

            Notification notification = new NotificationCompat.Builder(mContext, channelId)
                    .setContentTitle("Heather Travis")
                    .setContentText("What's the nanny's number?")
                    .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                    .setSmallIcon(R.drawable.car_ic_mode)
                    .setStyle(messagingStyle)
                    .addAction(playAction)
                    .addAction(replyAction)
                    .addAction(muteAction)
                    .build();

            postNotificationDelayed(nm, 1012, notification,
                    "JSON Recall Notification Sent!");
        } catch (Exception e) {
            Log.e(TAG, "Failed to send JSON recall notification", e);
            Toast.makeText(mContext, "Error: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void sendJsonCallNotification() {
        try {
            clearLogcat();

            if (mNotifLogText != null) {
                mNotifLogText.setText("Waiting for Ranking Update...");
            }

            NotificationManager nm = (NotificationManager) mContext
                    .getSystemService(android.content.Context.NOTIFICATION_SERVICE);
            String channelId = "ace_json_call_channel";
            NotificationChannel channel = new NotificationChannel(
                    channelId,
                    "ACE JSON Call Suggestions",
                    NotificationManager.IMPORTANCE_HIGH);
            nm.createNotificationChannel(channel);

            Person user = new Person.Builder()
                    .setName("Driver")
                    .build();
            Person sender = new Person.Builder()
                    .setName("Heather Travis")
                    .build();
            String callMsg = "Hey! Can you call Yosemite park services and check"
                    + " if the hike to half dome is still open?";
            NotificationCompat.MessagingStyle messagingStyle =
                    new NotificationCompat.MessagingStyle(user)
                            .addMessage(callMsg, System.currentTimeMillis(), sender);

            PendingIntent playIntent = createDummyPendingIntent(10141, "play", false);
            PendingIntent muteIntent = createDummyPendingIntent(10142, "mute", false);
            PendingIntent replyIntent = createDummyPendingIntent(10143, "reply", true);

            RemoteInput remoteInput = new RemoteInput.Builder("reply_key")
                    .setLabel("Reply")
                    .build();

            Action playAction = new Action.Builder(
                            R.drawable.ic_check_box, "Play", playIntent)
                    .setSemanticAction(Action.SEMANTIC_ACTION_MARK_AS_READ)
                    .setShowsUserInterface(false)
                    .build();

            Action muteAction = new Action.Builder(
                            R.drawable.ic_check_box, "Mute", muteIntent)
                    .setSemanticAction(Action.SEMANTIC_ACTION_MUTE)
                    .setShowsUserInterface(false)
                    .build();

            Action replyAction = new Action.Builder(
                            R.drawable.ic_check_box, "Reply", replyIntent)
                    .setSemanticAction(Action.SEMANTIC_ACTION_REPLY)
                    .setShowsUserInterface(false)
                    .addRemoteInput(remoteInput)
                    .build();

            Notification notification = new NotificationCompat.Builder(mContext, channelId)
                    .setContentTitle("Heather Travis")
                    .setContentText(callMsg)
                    .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                    .setSmallIcon(R.drawable.car_ic_mode)
                    .setStyle(messagingStyle)
                    .addAction(playAction)
                    .addAction(replyAction)
                    .addAction(muteAction)
                    .build();

            postNotificationDelayed(nm, 1014, notification,
                    "JSON Call Notification Sent!");
        } catch (Exception e) {
            Log.e(TAG, "Failed to send JSON call notification", e);
            Toast.makeText(mContext, "Error: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void sendJsonReminderNotification() {
        try {
            clearLogcat();

            if (mNotifLogText != null) {
                mNotifLogText.setText("Waiting for Ranking Update...");
            }

            NotificationManager nm = (NotificationManager) mContext
                    .getSystemService(android.content.Context.NOTIFICATION_SERVICE);
            String channelId = "ace_json_remind_channel";
            NotificationChannel channel = new NotificationChannel(
                    channelId,
                    "ACE JSON Reminder Suggestions",
                    NotificationManager.IMPORTANCE_HIGH);
            nm.createNotificationChannel(channel);

            Person user = new Person.Builder()
                    .setName("Driver")
                    .build();
            Person sender = new Person.Builder()
                    .setName("Heather Travis")
                    .build();
            NotificationCompat.MessagingStyle messagingStyle =
                    new NotificationCompat.MessagingStyle(user)
                            .addMessage("Remember to bring the new board game.",
                                    System.currentTimeMillis(), sender);

            PendingIntent playIntent = createDummyPendingIntent(10131, "play", false);
            PendingIntent muteIntent = createDummyPendingIntent(10132, "mute", false);
            PendingIntent replyIntent = createDummyPendingIntent(10133, "reply", true);

            RemoteInput remoteInput = new RemoteInput.Builder("reply_key")
                    .setLabel("Reply")
                    .build();

            Action playAction = new Action.Builder(
                            R.drawable.ic_check_box, "Play", playIntent)
                    .setSemanticAction(Action.SEMANTIC_ACTION_MARK_AS_READ)
                    .setShowsUserInterface(false)
                    .build();

            Action muteAction = new Action.Builder(
                            R.drawable.ic_check_box, "Mute", muteIntent)
                    .setSemanticAction(Action.SEMANTIC_ACTION_MUTE)
                    .setShowsUserInterface(false)
                    .build();

            Action replyAction = new Action.Builder(
                            R.drawable.ic_check_box, "Reply", replyIntent)
                    .setSemanticAction(Action.SEMANTIC_ACTION_REPLY)
                    .setShowsUserInterface(false)
                    .addRemoteInput(remoteInput)
                    .build();

            Notification notification = new NotificationCompat.Builder(mContext, channelId)
                    .setContentTitle("Heather Travis")
                    .setContentText("Remember to bring the new board game.")
                    .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                    .setSmallIcon(R.drawable.car_ic_mode)
                    .setStyle(messagingStyle)
                    .addAction(playAction)
                    .addAction(replyAction)
                    .addAction(muteAction)
                    .build();

            postNotificationDelayed(nm, 1013, notification,
                    "JSON Reminder Notification Sent!");
        } catch (Exception e) {
            Log.e(TAG, "Failed to send JSON reminder notification", e);
            Toast.makeText(mContext, "Error: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

}
