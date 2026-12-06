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

package com.google.android.car.kitchensink.keyguard;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Button;

import androidx.annotation.Nullable;

import com.google.android.car.kitchensink.R;

/**
 * Test activity that can be shown when the keyguard is locked.
 * <p>
 * Usage:
 * adb shell am start -n com.google.android.car.kitchensink/.keyguard.TestShowWhenLockedActivity
 */
public class TestShowWhenLockedActivity extends Activity {

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setShowWhenLocked(true);
        setContentView(R.layout.show_when_locked_activity);

        Button closeButton = findViewById(R.id.show_when_locked_close_button);
        if (closeButton != null) {
            closeButton.setOnClickListener(v -> finish());
        }
    }
}
