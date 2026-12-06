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

package android.car.builtin.remotecompose;

import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.content.Context;

/**
 * Interface for listening to document and view lifecycle events on
 * {@link CarRemoteComposePlayer}.
 */
@SystemApi(client = SystemApi.Client.MODULE_LIBRARIES)
public interface CarRemoteComposeDocumentLifecycleListener {
    /**
     * Called when a new document is set on the player.
     */
    @SystemApi(client = SystemApi.Client.MODULE_LIBRARIES)
    void onDocumentSet(@NonNull Context context, @NonNull CarRemoteComposeDocumentBridge bridge);

    /**
     * Called when the player is detached from the window.
     */
    @SystemApi(client = SystemApi.Client.MODULE_LIBRARIES)
    void onDetachedFromWindow();

    /**
     * Called when the player is attached to the window.
     */
    @SystemApi(client = SystemApi.Client.MODULE_LIBRARIES)
    default void onAttachedToWindow(@NonNull Context context) {}

    /**
     * Called when the document is cleared from the player.
     */
    @SystemApi(client = SystemApi.Client.MODULE_LIBRARIES)
    default void onDocumentCleared() {}
}
