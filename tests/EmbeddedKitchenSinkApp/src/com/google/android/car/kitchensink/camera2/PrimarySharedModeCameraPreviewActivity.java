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
package com.google.android.car.kitchensink.camera2;

import android.app.ActivityManager;
import android.app.IActivityManager;
import android.content.om.OverlayInfo;
import android.content.om.OverlayManager;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.UserHandle;
import android.util.Log;
import android.view.View;
import android.widget.Button;

import androidx.activity.OnBackPressedCallback;

import com.google.android.car.kitchensink.R;

public class PrimarySharedModeCameraPreviewActivity extends BaseSharedModeCameraPreviewActivity {
    private static final String TAG = PrimarySharedModeCameraPreviewActivity.class.getSimpleName();

    public static final String SPLIT_SCREEN_OVERLAY_PACKAGE_NAME =
            "com.google.android.car.kitchensink.camera2.split.overlay";

    private boolean mIsQuitting;

    @Override
    protected String getTagForSubclass() {
        return TAG;
    }

    @Override
    protected void setupContentViewForSubclass() {
        enableSplitScreenRuntimeOverlay();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Button quitButton = (Button) findViewById(R.id.quit_button);
        quitButton.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        mIsQuitting = true;
                        finish();
                    }
                });

        getOnBackPressedDispatcher()
                .addCallback(
                        this,
                        new OnBackPressedCallback(true) {
                            @Override
                            public void handleOnBackPressed() {
                                mIsQuitting = true;
                                setEnabled(false);
                                getOnBackPressedDispatcher().onBackPressed();
                            }
                        });
    }

    private void enableSplitScreenRuntimeOverlay() {
        OverlayManager overlayManager = getSystemService(OverlayManager.class);

        try {
            OverlayInfo overlayInfo =
                    overlayManager.getOverlayInfo(
                            SPLIT_SCREEN_OVERLAY_PACKAGE_NAME, UserHandle.SYSTEM);
            if (overlayInfo == null) {
                Log.w(TAG, "There was an issue retrieving details for the overlay");
            } else {
                if (!overlayInfo.isEnabled()) {
                    Log.i(TAG, "Enabling and restarting SystemUI to enable the overlay");
                    overlayManager.setEnabled(
                            SPLIT_SCREEN_OVERLAY_PACKAGE_NAME,
                            /* enable= */ true,
                            UserHandle.SYSTEM);
                    restartSystemUI();
                } else {
                    Log.i(TAG, "Skipping the SystemUI restart as the overlay is already enabled");
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to toggle the split-screen overlay", e);
        }
    }

    private void restartSystemUI() {
        Log.i(TAG, "Restarting SystemUI to apply overlay changes...");
        try {
            int systemUiPackageUid =
                    getPackageManager().getPackageUid("com.android.systemui", /* flags= */ 0);
            int systemUiAppId = UserHandle.getAppId(systemUiPackageUid);
            IActivityManager activityManager = ActivityManager.getService();
            activityManager.killUid(
                    systemUiAppId, UserHandle.USER_SYSTEM, /* reason= */ "restart SystemUI");
        } catch (PackageManager.NameNotFoundException e) {
            Log.e(TAG, "SystemUI package not found", e);
        } catch (Exception e) {
            Log.e(TAG, "Failed to restart SystemUI", e);
        }
    }

    @Override
    protected void onDestroy() {
        if (mIsQuitting) {
            OverlayManager overlayManager = getSystemService(OverlayManager.class);
            try {
                Log.i(TAG, "Disabling overlay: " + SPLIT_SCREEN_OVERLAY_PACKAGE_NAME);
                overlayManager.setEnabled(
                        SPLIT_SCREEN_OVERLAY_PACKAGE_NAME, /* enable= */ false, UserHandle.SYSTEM);

                restartSystemUI();
            } catch (Exception e) {
                Log.e(TAG, "Failed to disable the split-screen overlay", e);
            }
        }

        super.onDestroy();
    }
}
