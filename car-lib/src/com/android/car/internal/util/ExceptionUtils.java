/*
 * Copyright (C) 2014 The Android Open Source Project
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

package com.android.car.internal.util;

import android.annotation.NonNull;
import android.annotation.Nullable;

import com.android.internal.util.Preconditions;

import java.io.IOException;

// Copied from frameworks/base
/**
 * Utility methods for proxying richer exceptions across Binder calls.
 */
public class ExceptionUtils {
    /**
     * Wraps the given {@link IOException} in a {@link RuntimeException} that can be written to a
     * Parcel.
     *
     * @param e the exception to wrap
     * @return a RuntimeException wrapping the original exception
     */
    public static RuntimeException wrap(IOException e) {
        throw new ParcelableException(e);
    }

    /**
     * Unwraps and rethrows the nested {@link IOException} if the given {@link RuntimeException}
     * is a {@link ParcelableException} wrapping an {@link IOException}.
     *
     * @param e the exception to potentially unwrap
     * @throws IOException if the wrapped exception is an IOException
     */
    public static void maybeUnwrapIOException(RuntimeException e) throws IOException {
        if (e instanceof ParcelableException) {
            ((ParcelableException) e).maybeRethrow(IOException.class);
        }
    }

    /**
     * Returns a complete message by combining the given message prefix with the messages
     * of the throwable and all its causes.
     *
     * @param msg the message prefix, can be null
     * @param throwable the throwable to extract messages from
     * @return the combined message string
     */
    public static String getCompleteMessage(String msg, Throwable throwable) {
        Throwable t = throwable;
        final StringBuilder builder = new StringBuilder();
        if (msg != null) {
            builder.append(msg).append(": ");
        }
        builder.append(t.getMessage());
        while ((t = t.getCause()) != null) {
            builder.append(": ").append(t.getMessage());
        }
        return builder.toString();
    }

    /**
     * Returns a complete message by combining the messages of the throwable and all its causes.
     *
     * @param t the throwable to extract messages from
     * @return the combined message string
     */
    public static String getCompleteMessage(Throwable t) {
        return getCompleteMessage(null, t);
    }

    /**
     * Propagates the throwable if it is an instance of the given class.
     *
     * @param t the throwable to check and propagate
     * @param c the class to check against
     * @param <E> the type of the exception to propagate
     * @throws E if the throwable is an instance of class c
     */
    public static <E extends Throwable> void propagateIfInstanceOf(
            @Nullable Throwable t, Class<E> c) throws E {
        if (t != null && c.isInstance(t)) {
            throw c.cast(t);
        }
    }

    /**
     * @param <E> a checked exception that is ok to throw without wrapping
     */
    public static <E extends Exception> RuntimeException propagate(@NonNull Throwable t, Class<E> c)
            throws E {
        propagateIfInstanceOf(t, c);
        return propagate(t);
    }

    /**
     * Propagates the throwable as a {@link RuntimeException}, wrapping it if necessary.
     * If the throwable is an {@link Error} or {@link RuntimeException}, it is propagated as-is.
     *
     * @param t the throwable to propagate
     * @return a RuntimeException (never actually returns as it always throws)
     */
    public static RuntimeException propagate(@NonNull Throwable t) {
        Preconditions.checkNotNull(t);
        propagateIfInstanceOf(t, Error.class);
        propagateIfInstanceOf(t, RuntimeException.class);
        throw new RuntimeException(t);
    }

    /**
     * Gets the root {@link Throwable#getCause() cause} of {@code t}
     */
    public static @NonNull Throwable getRootCause(@NonNull Throwable throwable) {
        Throwable t = throwable;
        while (t.getCause() != null) t = t.getCause();
        return t;
    }

    /**
     * Appends {@code cause} at the end of the causal chain of {@code t}
     *
     * @return {@code t} for convenience
     */
    public static @NonNull Throwable appendCause(@NonNull Throwable t, @Nullable Throwable cause) {
        if (cause != null) {
            getRootCause(t).initCause(cause);
        }
        return t;
    }


}
