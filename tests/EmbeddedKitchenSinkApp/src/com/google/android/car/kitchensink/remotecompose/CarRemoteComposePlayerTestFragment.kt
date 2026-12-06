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

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.Spinner
import android.widget.Toast
import androidx.compose.remote.creation.compose.capture.captureSingleRemoteDocument
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.car.kitchensink.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CarRemoteComposePlayerTestFragment : Fragment() {

    private var activePreviewJob: Job? = null
    private var mContainer: FrameLayout? = null

    private var mAreaContainer: LinearLayout? = null
    private var mAreaSpinner: Spinner? = null

    private var selectedBackgroundToken = SharedWidgetUi.DEFAULT_BG_TOKEN
    private var selectedTextToken = SharedWidgetUi.DEFAULT_TEXT_TOKEN
    private var selectedShapeToken = SharedWidgetUi.DEFAULT_SHAPE_TOKEN
    private var selectedPropertyLabel = "Hello World!"
    private var selectedPropertyToken = "none"
    private var selectedAreaSuffix = "driver"

    private var mPropertySpinner: Spinner? = null
    private val permissionHandler = PropertyPermissionHandler(
        caller = this,
        getContext = { context },
        getSpinner = { mPropertySpinner },
        onPermissionGranted = { index ->
            val token = SharedWidgetUi.PROPERTY_TOKENS[index]
            applyPropertySelection(token)
        }
    )

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.fragment_car_remote_compose_player_test, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        permissionHandler.restoreState(savedInstanceState)

        mContainer = view.findViewById(R.id.container)
        mAreaContainer = view.findViewById(R.id.area_container)
        mAreaSpinner = view.findViewById(R.id.area_spinner)

        val context = requireContext()

        mAreaSpinner?.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long
            ) {
                val options = SharedWidgetUi.getAreaOptions(selectedPropertyToken)
                if (position >= 0 && position < options.size) {
                    selectedAreaSuffix = options[position].suffix
                }
                updatePreview()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        val spinner = view.findViewById<Spinner>(R.id.token_pair_spinner)
        val adapter = ArrayAdapter(
            context,
            R.layout.widget_spinner_item,
            SharedWidgetUi.TOKEN_PAIRS.map { it.displayName }
        )
        adapter.setDropDownViewResource(R.layout.widget_spinner_dropdown_item)
        spinner.adapter = adapter

        val defaultIndex = SharedWidgetUi.TOKEN_PAIRS.indexOfFirst {
            it.backgroundToken == "color.car.surface_container_high" &&
                it.textToken == "color.car.on_surface"
        }
        spinner.setSelection(if (defaultIndex != -1) defaultIndex else 0)

        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long
            ) {
                val pair = SharedWidgetUi.TOKEN_PAIRS[position]
                selectedBackgroundToken = pair.backgroundToken
                selectedTextToken = pair.textToken

                updatePreview()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        val shapeSpinner = view.findViewById<Spinner>(R.id.shape_token_spinner)
        val shapeAdapter = ArrayAdapter(
            context,
            R.layout.widget_spinner_item,
            SharedWidgetUi.SHAPE_TOKENS.map { it.displayName }
        )
        shapeAdapter.setDropDownViewResource(R.layout.widget_spinner_dropdown_item)
        shapeSpinner.adapter = shapeAdapter

        val shapeIndex = SharedWidgetUi.SHAPE_TOKENS.indexOfFirst { it.displayName == "Medium" }
        shapeSpinner.setSelection(if (shapeIndex != -1) shapeIndex else 0)

        shapeSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long
            ) {
                val token = SharedWidgetUi.SHAPE_TOKENS[position]
                selectedShapeToken = token.tokenName
                updatePreview()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        mPropertySpinner = view.findViewById(R.id.property_token_spinner)
        val propertyAdapter = ArrayAdapter(
            context,
            R.layout.widget_spinner_item,
            SharedWidgetUi.PROPERTY_TOKENS.map { token ->
                if (token.tokenName == "none") {
                    token.displayName
                } else {
                    "${token.displayName} (Default Value: ${token.dummyValue})"
                }
            }
        )
        propertyAdapter.setDropDownViewResource(R.layout.widget_spinner_dropdown_item)
        mPropertySpinner?.adapter = propertyAdapter
        savedInstanceState?.let {
            mPropertySpinner?.setSelection(permissionHandler.currentPropertyIndex)
        }

        mPropertySpinner?.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long
            ) {
                val token = SharedWidgetUi.PROPERTY_TOKENS[position]
                val requiredPermission = SharedWidgetUi.getRequiredPermission(token.tokenName)
                permissionHandler.handleItemSelected(position, requiredPermission) {
                    applyPropertySelection(token)
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        updatePreview()
        registerWidgetPreview()

        view.findViewById<Button>(R.id.btn_pin_widget).setOnClickListener {
            pinWidget()
        }
    }

    private fun pinWidget() {
        val context = context ?: return
        val appWidgetManager = AppWidgetManager.getInstance(context)
        val provider = ComponentName(context, WidgetProvider::class.java)

        if (appWidgetManager.isRequestPinAppWidgetSupported) {
            val success = appWidgetManager.requestPinAppWidget(provider, null, null)
            Toast.makeText(context, "Pin request sent: $success", Toast.LENGTH_SHORT).show()
            if (success) {
                activity?.moveTaskToBack(true)
            }
        } else {
            Toast.makeText(context, "Pin not supported", Toast.LENGTH_SHORT).show()
            Log.e(TAG, "isRequestPinAppWidgetSupported is false!")
        }
    }

    private fun applyPropertySelection(token: SharedWidgetUi.PropertyToken) {
        val context = context ?: return
        selectedPropertyToken = token.tokenName
        selectedPropertyLabel = if (token.tokenName == "none") {
            "Hello World!"
        } else {
            "${token.shortDescription}: ${token.dummyValue}"
        }

        val isZoned = SharedWidgetUi.isZonedVhalProperty(token.tokenName)
        if (isZoned) {
            mAreaContainer?.visibility = View.VISIBLE
            val options = SharedWidgetUi.getAreaOptions(token.tokenName)
            val areaAdapter = ArrayAdapter(
                context,
                R.layout.widget_spinner_item,
                options.map { it.displayName }
            )
            areaAdapter.setDropDownViewResource(
                R.layout.widget_spinner_dropdown_item
            )
            mAreaSpinner?.adapter = areaAdapter

            selectedAreaSuffix = if (options.isNotEmpty()) {
                val selectedIndex = mAreaSpinner?.selectedItemPosition ?: 0
                options.getOrElse(selectedIndex) { options.first() }.suffix
            } else {
                ""
            }
        } else {
            mAreaContainer?.visibility = View.GONE
        }

        updatePreview()
    }

    private fun updatePreview() {
        val context = context ?: return
        val container = mContainer ?: return
        activePreviewJob?.cancel()

        val compiledPropertyToken = if (SharedWidgetUi.isZonedVhalProperty(selectedPropertyToken)) {
            "$selectedPropertyToken.$selectedAreaSuffix"
        } else {
            selectedPropertyToken
        }

        activePreviewJob = SharedWidgetUi.updatePreview(
            context = context,
            scope = viewLifecycleOwner.lifecycleScope,
            container = container,
            backgroundToken = selectedBackgroundToken,
            textToken = selectedTextToken,
            shapeToken = selectedShapeToken,
            labelText = selectedPropertyLabel,
            propertyToken = compiledPropertyToken,
            previewSize = 250
        )
    }

    private fun registerWidgetPreview() {
        val context = context ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val appWidgetManager = AppWidgetManager.getInstance(context)
                val provider = ComponentName(context, WidgetProvider::class.java)

                val doc = withContext(Dispatchers.Default) {
                    captureSingleRemoteDocument(context) {
                        SharedWidgetUi.Content(
                            backgroundToken = "color.system_primary_dark",
                            textToken = "color.system_on_primary_dark"
                        )
                    }
                }

                val instructions = RemoteViews.DrawInstructions.Builder(listOf(doc.bytes)).build()
                val views = RemoteViews(instructions)

                val success = withContext(Dispatchers.IO) {
                    appWidgetManager.setWidgetPreview(
                        provider,
                        AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN,
                        views
                    )
                }
                Log.d(
                    TAG,
                    "Widget preview registration success: $success"
                )
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.e(TAG, "Failed to register widget preview", e)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        permissionHandler.saveState(outState)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        mContainer = null
        mAreaContainer = null
        mAreaSpinner = null
    }

    companion object {
        private const val TAG = "CarRemoteComposePlayerTestFragment"
    }
}
