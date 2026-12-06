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

package com.android.car;

import java.util.Objects;

/**
 * Identifies a display by the combination of occupant zone ID and display type.
 */
final class DisplayIdentifier {
    public final int occupantZoneId;
    public final int displayType;
    private int mHashCode;

    DisplayIdentifier(int occupantZoneId, int displayType) {
        this.displayType = displayType;
        this.occupantZoneId = occupantZoneId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || !(o instanceof DisplayIdentifier)) {
            return false;
        }
        DisplayIdentifier that = (DisplayIdentifier) o;
        return occupantZoneId == that.occupantZoneId
            && displayType == that.displayType;
    }

    @Override
    public int hashCode() {
        if (mHashCode == 0) {
            mHashCode = Objects.hash(occupantZoneId, displayType);
        }
        return mHashCode;
    }

    @Override
    public String toString() {
        return "{occupantZoneId=" + occupantZoneId + " displayType="
                + Integer.toHexString(displayType) + "}";
    }
}
