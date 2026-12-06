/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.wm.shell.automotive;

import android.app.ActivityManager;
import android.view.View;

import androidx.annotation.NonNull;

/**
 * A controller for creating and managing caption bar views.
 */
public interface AutoCaptionBarViewController {
    /**
     * Gets the view for the caption bar.
     *
     * @param taskInfo The running task information.
     * @return The view for the caption bar.
     */
    @NonNull
    View createView(@NonNull ActivityManager.RunningTaskInfo taskInfo);

    /**
     * Gets the view for the caption bar using the caption bar bounds.
     *
     * @param taskInfo The running task information.
     * @param captionBarBounds The bounding rectangle of the caption bar region.
     * @return The view for the caption bar.
     */
    @NonNull
    default View createView(@NonNull ActivityManager.RunningTaskInfo taskInfo,
            @NonNull android.graphics.Rect captionBarBounds) {
        return createView(taskInfo);
    }

    /**
     * Update the caption view with new taskInfo.
     *
     * @param captionView The view for the caption bar.
     * @param taskInfo The running task information.
     */
    void updateView(@NonNull View captionView,
            @NonNull ActivityManager.RunningTaskInfo taskInfo);

    /**
     * Update the caption view with new taskInfo and bounds.
     *
     * @param captionView The view for the caption bar.
     * @param taskInfo The running task information.
     * @param captionBarBounds The bounding rectangle of the caption bar region.
     */
    default void updateView(@NonNull View captionView,
            @NonNull ActivityManager.RunningTaskInfo taskInfo,
            @NonNull android.graphics.Rect captionBarBounds) {
        updateView(captionView, taskInfo);
    }
}
