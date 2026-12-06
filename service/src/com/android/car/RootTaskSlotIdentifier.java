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

import android.annotation.NonNull;

import java.util.Objects;

/**
 * Immutable key uniquely identifying a root task on a logical display within a specific
 * occupant zone.
 *
 * <p>Identifies a root task configuration slot by its target display and root task name.
 * Unlike an ephemeral integer task ID, which changes when a task is killed and recreated
 * by ActivityManager, this identifier matches any active task instance that shares the same
 * root task name on the specified display.
 */
final class RootTaskSlotIdentifier {
    /**
     * The logical display identity (occupant zone ID and display type) hosting the root task.
     */
    @NonNull public final DisplayIdentifier displayIdentifier;

    /** The name of the root task this configuration targets. */
    @NonNull public final String rootTaskName;

    /**
     * Constructs a new {@link RootTaskSlotIdentifier} composing the specified display identity
     * and root task name.
     *
     * @param displayIdentifier The target logical display identity; must not be {@code null}.
     * @param rootTaskName      The target root task name; must not be {@code null}.
     */
    RootTaskSlotIdentifier(@NonNull DisplayIdentifier displayIdentifier,
            @NonNull String rootTaskName) {
        this.displayIdentifier = Objects.requireNonNull(displayIdentifier,
                "displayIdentifier must not be null");
        this.rootTaskName = Objects.requireNonNull(rootTaskName,
                "rootTaskName must not be null");
    }

    /**
     * @return {@code true} if this object represents the same display identity and root task
     *         name as the argument; {@code false} otherwise.
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof RootTaskSlotIdentifier)) {
            return false;
        }
        RootTaskSlotIdentifier that = (RootTaskSlotIdentifier) o;
        return displayIdentifier.equals(that.displayIdentifier)
                && rootTaskName.equals(that.rootTaskName);
    }

    /**
     * Returns a hash code value for this root task identifier, computed from its display
     * identity and root task name.
     *
     * @return A hash code value for this object.
     */
    @Override
    public int hashCode() {
        return Objects.hash(displayIdentifier, rootTaskName);
    }

    /**
     * Returns a string representation of this root task identifier suitable for debugging
     * and logging.
     *
     * @return A string representation formatted as
     *         {@code RootTaskSlotIdentifier{displayIdentifier=..., rootTaskName='...'}}.
     */
    @Override
    public String toString() {
        return "RootTaskSlotIdentifier{displayIdentifier=" + displayIdentifier
                + ", rootTaskName='" + rootTaskName + "'}";
    }
}
