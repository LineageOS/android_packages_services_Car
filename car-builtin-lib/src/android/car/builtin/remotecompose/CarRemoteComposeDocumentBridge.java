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

/**
 * Interface providing access to Car-specific
 * {@link com.android.internal.widget.remotecompose.player.RemoteComposePlayer} functionality.
 * <p>
 * This abstraction layer is necessary because the interface provides a stable System API bridge
 * for car-lib support classes to interact with {@code CarRemoteComposePlayer}, which they
 * cannot access directly due to strict module boundary restrictions.
 */
@SystemApi(client = SystemApi.Client.MODULE_LIBRARIES)
public interface CarRemoteComposeDocumentBridge {
    /**
     * Returns the names of the named colors defined in the document.
     */
    @NonNull
    @SystemApi(client = SystemApi.Client.MODULE_LIBRARIES)
    String[] getNamedColors();

    /**
     * Returns the names of the named floats defined in the document.
     */
    @NonNull
    @SystemApi(client = SystemApi.Client.MODULE_LIBRARIES)
    String[] getNamedFloats();

    /**
     * Returns the names of the named integers defined in the document.
     */
    @NonNull
    @SystemApi(client = SystemApi.Client.MODULE_LIBRARIES)
    String[] getNamedInts();

    /**
     * Returns the names of the named longs defined in the document.
     */
    @NonNull
    @SystemApi(client = SystemApi.Client.MODULE_LIBRARIES)
    String[] getNamedLongs();

    /**
     * Returns the names of the named strings defined in the document.
     */
    @NonNull
    @SystemApi(client = SystemApi.Client.MODULE_LIBRARIES)
    String[] getNamedStrings();

    /**
     * Sets a local color variable.
     */
    @SystemApi(client = SystemApi.Client.MODULE_LIBRARIES)
    void setLocalColor(@NonNull String name, int color);

    /**
     * Sets a local float variable.
     */
    @SystemApi(client = SystemApi.Client.MODULE_LIBRARIES)
    void setLocalFloat(@NonNull String name, float value);

    /**
     * Sets a local integer variable.
     */
    @SystemApi(client = SystemApi.Client.MODULE_LIBRARIES)
    void setLocalInt(@NonNull String name, int value);

    /**
     * Sets a local long variable.
     */
    @SystemApi(client = SystemApi.Client.MODULE_LIBRARIES)
    void setLong(@NonNull String name, long value);

    /**
     * Sets a local string variable.
     */
    @SystemApi(client = SystemApi.Client.MODULE_LIBRARIES)
    void setLocalString(@NonNull String name, @NonNull String value);

    /**
     * Invalidate the whole view.
     */
    @SystemApi(client = SystemApi.Client.MODULE_LIBRARIES)
    void invalidate();
}
