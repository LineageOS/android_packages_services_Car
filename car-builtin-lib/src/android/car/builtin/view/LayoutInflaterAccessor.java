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

package android.car.builtin.view;

import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.view.LayoutInflater;

/**
 * Accessor class for {@link LayoutInflater} hidden APIs.
 */
@SystemApi(client = SystemApi.Client.MODULE_LIBRARIES)
public final class LayoutInflaterAccessor {
    private LayoutInflaterAccessor() {}

    /**
     * Sets the private factory on the given {@link LayoutInflater}.
     *
     * <p>Used to intercept framework-internal view inflation. Merges the new factory
     * with any existing private factory.
     */
    @SystemApi(client = SystemApi.Client.MODULE_LIBRARIES)
    public static void setPrivateFactory(@NonNull LayoutInflater inflater,
            @NonNull LayoutInflater.Factory2 factory) {
        inflater.setPrivateFactory(factory);
    }
}
