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

package android.car.widget.remotecompose.support;

import android.annotation.Hide;

/**
 * Internal metadata structure defining vehicle property mapping attributes.
 *
 * @param id the VHAL property ID.
 * @param arrayIndex the index to extract if the property is an array (-1 if not).
 * @param matchValue the value to check presence of if the property is an enum array (-1 if not).
 */
@Hide
public record PropertyInfo(
        int id,
        int arrayIndex,
        int matchValue) {

    public PropertyInfo(int id) {
        this(id, -1, -1);
    }

    /** @hide */
    public static PropertyInfo of(int id) {
        return new PropertyInfo(id, -1, -1);
    }

    /** @hide */
    public static PropertyInfo withArrayIndex(int id, int arrayIndex) {
        return new PropertyInfo(id, arrayIndex, -1);
    }

    /** @hide */
    public static PropertyInfo withMatchValue(int id, int matchValue) {
        return new PropertyInfo(id, -1, matchValue);
    }
}
