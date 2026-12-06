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

@file:JvmName("CarServiceUtils")

package com.android.wm.shell.automotive

import android.car.content.pm.CarPackageManager
import android.content.pm.PackageManager
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.automotive.CarWmShellProtoLogGroups.CAR_WM_SHELL_UTILS

/**
 * Checks if the package requires display compatibility.
 */
fun CarPackageManager?.requiresDisplayCompat(packageName: String, userId: Int): Boolean {
    if (this == null) {
        return false
    }
    return try {
        this.requiresDisplayCompatForUser(packageName, userId)
    } catch (e: PackageManager.NameNotFoundException) {
        ProtoLog.e(
            CAR_WM_SHELL_UTILS,
            "Package name not found: %s for user %d",
            packageName,
            userId
        )
        false
    }
}
