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

package com.google.android.car.kitchensink.controlbar;

import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.car.kitchensink.R;

/**
 * A landing fragment for the Flexible Control Bar Resizer Playground.
 */
public class ControlBarResizerFragment extends Fragment {

    private static final String TAG = "ControlBarResizerFragment";

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.control_bar_resizer_fragment, container, false);

        Button launchButton = view.findViewById(R.id.launch_playground_button);
        launchButton.setOnClickListener(v -> {
            Intent intent = new Intent();
            intent.setComponent(new ComponentName("com.android.car.carlauncher",
                    "com.android.car.carlauncher.homescreen.flexiblecontrolbar"
                            + ".ControlBarDebugActivity"));
            try {
                startActivity(intent);
            } catch (ActivityNotFoundException | SecurityException e) {
                Log.e(TAG, "Could not launch ControlBarDebugActivity", e);
            }
        });

        return view;
    }
}
