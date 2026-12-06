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

package com.google.android.car.kitchensink.remotecompose

import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Spinner
import android.widget.Toast
import androidx.activity.result.ActivityResultCaller
import androidx.activity.result.contract.ActivityResultContracts

/**
 * Helper class to handle runtime permission requests for VHAL properties.
 * It manages the permission launcher, state, and spinner reversion logic.
 */
class PropertyPermissionHandler(
    caller: ActivityResultCaller,
    private val getContext: () -> Context?,
    private val getSpinner: () -> Spinner?,
    private val onPermissionGranted: (Int) -> Unit
) {
    var currentPropertyIndex = 0
        private set
    private var pendingPropertyIndex = -1

    private val requestPermissionLauncher = caller.registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        val context = getContext() ?: return@registerForActivityResult
        if (isGranted) {
            if (pendingPropertyIndex != -1) {
                currentPropertyIndex = pendingPropertyIndex
                onPermissionGranted(currentPropertyIndex)
            }
        } else {
            Toast.makeText(
                context,
                "Permission denied, reverting selection",
                Toast.LENGTH_SHORT
            ).show()
            getSpinner()?.setSelection(currentPropertyIndex)
        }
        pendingPropertyIndex = -1
    }

    /**
     * Handles spinner item selection. Checks for required permission and requests it if missing.
     *
     * @param position The selected position in the spinner.
     * @param requiredPermission The required permission for the selection, or null if none.
     * @param applySelection Callback to apply the selection if permission is granted.
     */
    fun handleItemSelected(position: Int, requiredPermission: String?, applySelection: () -> Unit) {
        val context = getContext() ?: return
        if (position != currentPropertyIndex &&
            requiredPermission != null &&
            context.checkSelfPermission(requiredPermission) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingPropertyIndex = position
            requestPermissionLauncher.launch(requiredPermission)
        } else {
            currentPropertyIndex = position
            applySelection()
        }
    }

    /**
     * Sets the current property index and updates the spinner selection without triggering checks.
     */
    fun setCurrentIndex(index: Int) {
        currentPropertyIndex = index
        getSpinner()?.setSelection(index)
    }

    /**
     * Saves the handler state to the bundle.
     */
    fun saveState(outState: Bundle) {
        outState.putInt(KEY_CURRENT_INDEX, currentPropertyIndex)
        outState.putInt(KEY_PENDING_INDEX, pendingPropertyIndex)
    }

    /**
     * Restores the handler state from the bundle.
     */
    fun restoreState(savedInstanceState: Bundle?) {
        savedInstanceState?.let {
            currentPropertyIndex = it.getInt(KEY_CURRENT_INDEX, 0)
            pendingPropertyIndex = it.getInt(KEY_PENDING_INDEX, -1)
        }
    }

    companion object {
        private const val KEY_CURRENT_INDEX = "PropertyPermissionHandler.currentPropertyIndex"
        private const val KEY_PENDING_INDEX = "PropertyPermissionHandler.pendingPropertyIndex"
    }
}
