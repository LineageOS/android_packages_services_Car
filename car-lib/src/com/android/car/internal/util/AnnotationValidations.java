/*
 * Copyright (C) 2019 The Android Open Source Project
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

import android.annotation.AppIdInt;
import android.annotation.ColorInt;
import android.annotation.FloatRange;
import android.annotation.IntRange;
import android.annotation.NonNull;
import android.annotation.Size;
import android.annotation.UserIdInt;
import android.car.builtin.util.ValidationHelper;

import java.lang.annotation.Annotation;

/**
 * Validations for common annotations, e.g. {@link IntRange}, {@link UserIdInt}, etc.
 *
 * For usability from generated {@link DataClass} code, all validations are overloads of
 * {@link #validate} with the following shape:
 * {@code
 *      <A extends Annotation> void validate(
 *              Class<A> cls, A ignored, Object value[, (String, Object)... annotationParams])
 * }
 * The ignored {@link Annotation} parameter is used to differentiate between overloads that would
 * otherwise have the same jvm signature. It's usually null at runtime.
 */
public final class AnnotationValidations {
    private AnnotationValidations() {
    }

    /**
     * Validates that the given value is a valid User ID.
     *
     * @param annotation the annotation class
     * @param ignored ignored parameter for overload resolution
     * @param value the value to validate
     */
    public static void validate(Class<UserIdInt> annotation, UserIdInt ignored, int value) {
        if (!ValidationHelper.isUserIdValid(value)) {
            invalid(annotation, value);
        }
    }

    /**
     * Validates that the given value is a valid App ID.
     *
     * @param annotation the annotation class
     * @param ignored ignored parameter for overload resolution
     * @param value the value to validate
     */
    public static void validate(Class<AppIdInt> annotation, AppIdInt ignored, int value) {
        if (!ValidationHelper.isAppIdValid(value)) {
            invalid(annotation, value);
        }
    }

    /**
     * Validates that the given integer value is within the specified range.
     *
     * @param annotation the annotation class
     * @param ignored ignored parameter for overload resolution
     * @param value the value to validate
     * @param paramName1 the name of the first range parameter (e.g., "from", "to")
     * @param param1 the value of the first range parameter
     * @param paramName2 the name of the second range parameter
     * @param param2 the value of the second range parameter
     */
    public static void validate(Class<IntRange> annotation, IntRange ignored, int value,
            String paramName1, long param1, String paramName2, long param2) {
        validate(annotation, ignored, value, paramName1, param1);
        validate(annotation, ignored, value, paramName2, param2);
    }

    /**
     * Validates that the given integer value is within the specified range.
     *
     * @param annotation the annotation class
     * @param ignored ignored parameter for overload resolution
     * @param value the value to validate
     * @param paramName the name of the range parameter (e.g., "from", "to")
     * @param param the value of the range parameter
     */
    public static void validate(Class<IntRange> annotation, IntRange ignored, int value,
            String paramName, long param) {
        switch (paramName) {
            case "from":
                if (value < param) {
                    invalid(annotation, value, paramName, param);
                }
                break;
            case "to":
                if (value > param) {
                    invalid(annotation, value, paramName, param);
                }
                break;
            default:
                break;
        }
    }

    /**
     * Validate a long value with two parameters.
     */
    public static void validate(Class<IntRange> annotation, IntRange ignored, long value,
            String paramName1, long param1, String paramName2, long param2) {
        validate(annotation, ignored, value, paramName1, param1);
        validate(annotation, ignored, value, paramName2, param2);
    }

    /**
     * Validate a long value with one parameter.
     */
    public static void validate(Class<IntRange> annotation, IntRange ignored, long value,
            String paramName, long param) {
        switch (paramName) {
            case "from":
                if (value < param) {
                    invalid(annotation, value, paramName, param);
                }
                break;
            case "to":
                if (value > param) {
                    invalid(annotation, value, paramName, param);
                }
                break;
            default:
                break;
        }
    }

    /**
     * Validates that the given float value is within the specified range.
     *
     * @param annotation the annotation class
     * @param ignored ignored parameter for overload resolution
     * @param value the value to validate
     * @param paramName1 the name of the first range parameter (e.g., "from", "to")
     * @param param1 the value of the first range parameter
     * @param paramName2 the name of the second range parameter
     * @param param2 the value of the second range parameter
     */
    public static void validate(Class<FloatRange> annotation, FloatRange ignored, float value,
            String paramName1, float param1, String paramName2, float param2) {
        validate(annotation, ignored, value, paramName1, param1);
        validate(annotation, ignored, value, paramName2, param2);
    }

    /**
     * Validates that the given float value is within the specified range.
     *
     * @param annotation the annotation class
     * @param ignored ignored parameter for overload resolution
     * @param value the value to validate
     * @param paramName the name of the range parameter (e.g., "from", "to")
     * @param param the value of the range parameter
     */
    public static void validate(Class<FloatRange> annotation, FloatRange ignored, float value,
            String paramName, float param) {
        switch (paramName) {
            case "from":
                if (value < param) invalid(annotation, value, paramName, param);
                break;
            case "to":
                if (value > param) invalid(annotation, value, paramName, param);
                break;
            default:
                break;
        }
    }

    /**
     * Validates that the given value is not {@code null}.
     *
     * @param annotation the annotation class
     * @param ignored ignored parameter for overload resolution
     * @param value the value to validate
     * @throws NullPointerException if the value is null
     */
    public static void validate(Class<NonNull> annotation, NonNull ignored, Object value) {
        if (value == null) {
            throw new NullPointerException();
        }
    }

    /**
     * Validates that the size is within the specified constraints.
     *
     * @param annotation the annotation class
     * @param ignored ignored parameter for overload resolution
     * @param value the size value to validate
     * @param paramName1 the name of the first constraint parameter (e.g., "min", "max", "multiple")
     * @param param1 the value of the first constraint parameter
     * @param paramName2 the name of the second constraint parameter
     * @param param2 the value of the second constraint parameter
     */
    public static void validate(Class<Size> annotation, Size ignored, int value,
            String paramName1, int param1, String paramName2, int param2) {
        validate(annotation, ignored, value, paramName1, param1);
        validate(annotation, ignored, value, paramName2, param2);
    }

    /**
     * Validates that the size is within the specified constraints.
     *
     * @param annotation the annotation class
     * @param ignored ignored parameter for overload resolution
     * @param value the size value to validate
     * @param paramName the name of the constraint parameter (e.g., "min", "max", "multiple",
     *                  "value")
     * @param param the value of the constraint parameter
     */
    public static void validate(Class<Size> annotation, Size ignored, int value,
            String paramName, int param) {
        switch (paramName) {
            case "value": {
                if (param != -1 && value != param) invalid(annotation, value, paramName, param);
            }
            break;
            case "min": {
                if (value < param) invalid(annotation, value, paramName, param);
            }
            break;
            case "max": {
                if (value > param) invalid(annotation, value, paramName, param);
            }
            break;
            case "multiple": {
                if (value % param != 0) invalid(annotation, value, paramName, param);
            }
            break;
            default:
                break;
        }
    }

    /** @deprecated Use other versions. */
    @Deprecated
    public static void validate(Class<? extends Annotation> annotation,
            Annotation ignored, Object value, Object... params) {
    }

    /** @deprecated Use other versions. */
    @Deprecated
    public static void validate(Class<? extends Annotation> annotation,
            Annotation ignored, Object value) {
    }

    /** @deprecated Use other versions. */
    @Deprecated
    public static void validate(Class<? extends Annotation> annotation,
            Annotation ignored, int value, Object... params) {
    }

    /**
     * Validates that the integer value is valid for the specified annotation (e.g.,
     * non-negative for resource IDs or color ints).
     *
     * @param annotation the annotation class
     * @param ignored ignored parameter for overload resolution
     * @param value the value to validate
     */
    public static void validate(Class<? extends Annotation> annotation,
            Annotation ignored, int value) {
        if (("android.annotation".equals(annotation.getPackageName())
                && annotation.getSimpleName().endsWith("Res"))
                || ColorInt.class.equals(annotation)) {
            if (value < 0) {
                invalid(annotation, value);
            }
        }
    }

    /**
     * Validates that the long value is valid for the specified annotation (e.g.,
     * non-negative for long resource IDs).
     *
     * @param annotation the annotation class
     * @param ignored ignored parameter for overload resolution
     * @param value the value to validate
     */
    public static void validate(Class<? extends Annotation> annotation,
            Annotation ignored, long value) {
        if ("android.annotation".equals(annotation.getPackageName())
                && annotation.getSimpleName().endsWith("Long")) {
            if (value < 0L) {
                invalid(annotation, value);
            }
        }
    }

    private static void invalid(Class<? extends Annotation> annotation, Object value) {
        invalid("@" + annotation.getSimpleName(), value);
    }

    private static void invalid(Class<? extends Annotation> annotation, Object value,
            String paramName, Object param) {
        String paramPrefix = "value".equals(paramName) ? "" : paramName + " = ";
        invalid("@" + annotation.getSimpleName() + "(" + paramPrefix + param + ")", value);
    }

    private static void invalid(String valueKind, Object value) {
        throw new IllegalStateException("Invalid " + valueKind + ": " + value);
    }
}
