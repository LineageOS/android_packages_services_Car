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

import android.content.Context;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

public class AceNotificationListenerService extends NotificationListenerService {
    private static final String TAG = "AceNotifListener";

    /**
     * Listener for ranking update events.
     */
    public interface RankingUpdateListener {
        /**
         * Called when the notification ranking map is updated.
         *
         * @param summary A string summary of the ranking update.
         */
        void onRankingUpdated(String summary);
    }

    private static RankingUpdateListener sListener;
    private String mLatestNotificationKey = null;

    /**
     * Sets the ranking update listener.
     *
     * @param listener The listener to set.
     */
    public static void setRankingUpdateListener(RankingUpdateListener listener) {
        sListener = listener;
    }

    /**
     * Enables the AceNotificationListenerService dynamically.
     *
     * @param context The context of the calling application.
     */
    public static void enable(Context context) {
        try {
            android.app.NotificationManager nm =
                    context.getSystemService(android.app.NotificationManager.class);
            android.content.ComponentName component =
                    new android.content.ComponentName(context,
                            AceNotificationListenerService.class);
            nm.setNotificationListenerAccessGranted(component, true);
            Log.i(TAG, "Successfully enabled and approved AceNotificationListenerService "
                    + "dynamically.");
        } catch (Exception e) {
            Log.e(TAG, "Failed to enable AceNotificationListenerService "
                    + "via NotificationManager", e);
        }
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        Log.i(TAG, "AceNotificationListenerService connected!");
        dumpRankingMap(super.getCurrentRanking());
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn, RankingMap rankingMap) {
        super.onNotificationPosted(sbn, rankingMap);
        if (sbn == null) return;

        mLatestNotificationKey = sbn.getKey();

        Log.i(TAG, "Notification posted: pkg=" + sbn.getPackageName()
                + ", id=" + sbn.getId()
                + ", category=" + sbn.getNotification().category);

        if (sbn.getNotification().extras != null) {
            String title = sbn.getNotification().extras.getString(
                    android.app.Notification.EXTRA_TITLE);
            String text = sbn.getNotification().extras.getString(
                    android.app.Notification.EXTRA_TEXT);
            Log.i(TAG, "Notification content: Title='" + title + "', Text='" + text + "'");
        }

        dumpRankingMap(rankingMap);
    }

    @Override
    public void onNotificationRankingUpdate(RankingMap rankingMap) {
        super.onNotificationRankingUpdate(rankingMap);
        dumpRankingMap(rankingMap);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        super.onNotificationRemoved(sbn);
        if (sbn == null) return;
        Log.i(TAG, "Notification removed: pkg=" + sbn.getPackageName() + ", id=" + sbn.getId());
    }

    private void dumpRankingMap(RankingMap rankingMap) {
        if (rankingMap == null) return;
        if (mLatestNotificationKey == null) return;

        Ranking ranking = new Ranking();
        if (rankingMap.getRanking(mLatestNotificationKey, ranking)) {
            int smartActions = ranking.getSmartActions() != null
                    ? ranking.getSmartActions().size() : 0;
            int smartReplies = ranking.getSmartReplies() != null
                    ? ranking.getSmartReplies().size() : 0;

            StringBuilder actionsDetails = new StringBuilder();
            if (smartActions > 0) {
                int i = 0;
                for (android.app.Notification.Action action : ranking.getSmartActions()) {
                    boolean hasRemoteInputs = action.getRemoteInputs() != null
                            && action.getRemoteInputs().length > 0;
                    String remoteInputsStr = "none";
                    if (hasRemoteInputs) {
                        StringBuilder riBuilder = new StringBuilder("[");
                        for (android.app.RemoteInput ri : action.getRemoteInputs()) {
                            riBuilder.append("{label='").append(ri.getLabel())
                                    .append("', resultKey='").append(ri.getResultKey())
                                    .append("'}, ");
                        }
                        riBuilder.append("]");
                        remoteInputsStr = riBuilder.toString();
                    }

                    boolean hasExtras = action.getExtras() != null && !action.getExtras().isEmpty();
                    String extrasStr = hasExtras ? action.getExtras().toString() : "none";

                    String iconStr = action.getIcon() != null
                            ? action.getIcon().toString() : "null";
                    actionsDetails.append("\n    Action[").append(i++).append("]: ")
                                  .append("title='").append(action.title).append("'")
                                  .append(", icon=").append(iconStr)
                                  .append(", isContextual=").append(action.isContextual())
                                  .append(", semanticAction=").append(action.getSemanticAction())
                                  .append(", allowGeneratedReplies=")
                                  .append(action.getAllowGeneratedReplies())
                                  .append(", isAuthenticationRequired=")
                                  .append(action.isAuthenticationRequired())
                                  .append(", remoteInputs=").append(remoteInputsStr)
                                  .append(", extras=").append(extrasStr)
                                  .append(", actionIntent=").append(action.actionIntent != null
                                          ? action.actionIntent.toString() : "null");
                }
            }

            StringBuilder repliesDetails = new StringBuilder();
            if (smartReplies > 0) {
                int i = 0;
                for (CharSequence reply : ranking.getSmartReplies()) {
                    repliesDetails.append("\n    Reply[").append(i++).append("]: '")
                                  .append(reply).append("'");
                }
            }

            Log.i(TAG, "Ranking for key: " + mLatestNotificationKey
                    + " | Rank: " + ranking.getRank()
                    + " | Importance: " + ranking.getImportance()
                    + " | Explanation: " + ranking.getImportanceExplanation()
                    + " | OverrideGroupKey: " + ranking.getOverrideGroupKey()
                    + " | Channel: "
                    + (ranking.getChannel() != null ? ranking.getChannel().getId() : "null")
                    + " | SuppressedVisualEffects: " + ranking.getSuppressedVisualEffects()
                    + " | MatchesInterruptionFilter: " + ranking.matchesInterruptionFilter()
                    + " | ShowBadge: " + ranking.canShowBadge()
                    + " | UserSentiment: " + ranking.getUserSentiment()
                    + " | Suspended: " + ranking.isSuspended()
                    + " | LastAudiblyAlertedMillis: " + ranking.getLastAudiblyAlertedMillis()
                    + " | SmartActions: " + smartActions + actionsDetails.toString()
                    + " | SmartReplies: " + smartReplies + repliesDetails.toString()
                    + " | CanBubble: " + ranking.canBubble()
                    + " | IsBubble: " + ranking.isBubble()
                    + " | IsConversation: " + ranking.isConversation());

            if (smartActions > 0 || smartReplies > 0) {
                String summary = "Smart Action / Reply Received!\n"
                        + "Key: " + mLatestNotificationKey + "\n"
                        + "Smart Actions: " + smartActions
                        + " | Smart Replies: " + smartReplies + "\n"
                        + "Rank: " + ranking.getRank() + " | Importance: " + ranking.getImportance()
                        + (smartActions > 0 ? "\nActions:" + actionsDetails.toString() : "")
                        + (smartReplies > 0 ? "\nReplies:" + repliesDetails.toString() : "");

                if (sListener != null) {
                    sListener.onRankingUpdated(summary);
                }
            }
        }
    }
}
