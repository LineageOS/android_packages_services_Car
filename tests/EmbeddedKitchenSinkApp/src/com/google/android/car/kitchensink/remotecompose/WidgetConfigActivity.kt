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

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.car.VehicleAreaType
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.FrameLayout
import android.widget.Spinner
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.android.car.oem.tokens.Token
import com.google.android.car.kitchensink.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class WidgetConfigActivity : AppCompatActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private var activePreviewJob: Job? = null
    private lateinit var container: FrameLayout
    private var selectedPropertyToken = "none"
    private var selectedPropertyLabel = "Hello World!"
    private var selectedZone = ""
    private lateinit var areaSpinner: Spinner
    private lateinit var areaContainer: View

    private var selectedBackgroundToken = DEFAULT_BG_TOKEN
    private var selectedTextToken = DEFAULT_TEXT_TOKEN
    private var selectedShapeToken = DEFAULT_SHAPE_TOKEN

    private lateinit var propertySpinner: Spinner
    private var isRecreated = false
    private val permissionHandler = PropertyPermissionHandler(
        caller = this,
        getContext = { this },
        getSpinner = { propertySpinner },
        onPermissionGranted = { index ->
            val token = SharedWidgetUi.PROPERTY_TOKENS[index]
            applyPropertySelection(token)
        }
    )

    private data class ActivityWidgetConfig(
        val bg: String,
        val text: String,
        val shape: String,
        val property: String
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        Token.applyOemTokenStyle(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.widget_config)
        isRecreated = savedInstanceState != null
        permissionHandler.restoreState(savedInstanceState)

        setResult(RESULT_CANCELED)

        val intent = intent
        val extras = intent.extras
        if (extras != null) {
            appWidgetId = extras.getInt(
                AppWidgetManager.EXTRA_APPWIDGET_ID,
                AppWidgetManager.INVALID_APPWIDGET_ID
            )
        }

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        container = findViewById(R.id.container)
        areaSpinner = findViewById(R.id.area_spinner)
        areaContainer = findViewById(R.id.area_container)

        lifecycleScope.launch {
            val config = withContext(Dispatchers.IO) {
                val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val bg = prefs.getString(
                    PREF_PREFIX_KEY_BG_TOKEN + appWidgetId,
                    DEFAULT_BG_TOKEN
                ) ?: DEFAULT_BG_TOKEN

                val text = prefs.getString(
                    PREF_PREFIX_KEY_TEXT_TOKEN + appWidgetId,
                    DEFAULT_TEXT_TOKEN
                ) ?: DEFAULT_TEXT_TOKEN

                val shape = prefs.getString(
                    PREF_PREFIX_KEY_SHAPE_TOKEN + appWidgetId,
                    DEFAULT_SHAPE_TOKEN
                ) ?: DEFAULT_SHAPE_TOKEN

                val savedPropertyToken = prefs.getString(
                    PREF_PREFIX_KEY_PROPERTY_TOKEN + appWidgetId,
                    DEFAULT_PROPERTY_TOKEN
                ) ?: DEFAULT_PROPERTY_TOKEN

                ActivityWidgetConfig(bg, text, shape, savedPropertyToken)
            }

            selectedBackgroundToken = config.bg
            selectedTextToken = config.text
            selectedShapeToken = config.shape
            selectedPropertyToken = config.property

            val basePropertyToken = getBasePropertyToken(config.property)
            selectedZone = getZoneSuffix(config.property, basePropertyToken)

            initUi(basePropertyToken)
        }
    }

    private fun initUi(basePropertyToken: String) {
        val spinner = findViewById<Spinner>(R.id.token_pair_spinner)
        val adapter = ArrayAdapter(
            this,
            R.layout.widget_spinner_item,
            SharedWidgetUi.TOKEN_PAIRS.map { it.displayName }
        )
        adapter.setDropDownViewResource(R.layout.widget_spinner_dropdown_item)
        spinner.adapter = adapter

        val pairIndex = SharedWidgetUi.TOKEN_PAIRS.indexOfFirst {
            it.backgroundToken == selectedBackgroundToken && it.textToken == selectedTextToken
        }
        if (pairIndex != -1) {
            spinner.setSelection(pairIndex)
        } else {
            val defaultIndex = SharedWidgetUi.TOKEN_PAIRS.indexOfFirst {
                it.backgroundToken == DEFAULT_BG_TOKEN && it.textToken == DEFAULT_TEXT_TOKEN
            }
            spinner.setSelection(if (defaultIndex != -1) defaultIndex else 0)
        }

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

        val shapeSpinner = findViewById<Spinner>(R.id.shape_token_spinner)
        val shapeAdapter = ArrayAdapter(
            this,
            R.layout.widget_spinner_item,
            SharedWidgetUi.SHAPE_TOKENS.map { it.displayName }
        )
        shapeAdapter.setDropDownViewResource(R.layout.widget_spinner_dropdown_item)
        shapeSpinner.adapter = shapeAdapter

        val shapeIndex = SharedWidgetUi.SHAPE_TOKENS.indexOfFirst {
            it.tokenName == selectedShapeToken
        }
        if (shapeIndex != -1) {
            shapeSpinner.setSelection(shapeIndex)
        } else {
            val defaultShapeIndex = SharedWidgetUi.SHAPE_TOKENS.indexOfFirst {
                it.tokenName == DEFAULT_SHAPE_TOKEN
            }
            shapeSpinner.setSelection(if (defaultShapeIndex != -1) defaultShapeIndex else 0)
        }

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

        propertySpinner = findViewById(R.id.property_token_spinner)
        val propertyAdapter = ArrayAdapter(
            this,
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
        propertySpinner.adapter = propertyAdapter

        if (!isRecreated) {
            val propertyIndex = SharedWidgetUi.PROPERTY_TOKENS.indexOfFirst {
                it.tokenName == basePropertyToken
            }
            permissionHandler.setCurrentIndex(if (propertyIndex != -1) propertyIndex else 0)
        } else {
            propertySpinner.setSelection(permissionHandler.currentPropertyIndex)
        }

        propertySpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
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

        findViewById<Button>(R.id.btn_save).setOnClickListener {
            savePreferences()

            val appWidgetManager = AppWidgetManager.getInstance(this)
            WidgetProvider.updateAppWidgetAsync(
                this@WidgetConfigActivity,
                appWidgetManager,
                appWidgetId
            )

            val resultValue = Intent()
            resultValue.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            setResult(Activity.RESULT_OK, resultValue)
            finish()
        }

        updatePreview()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        permissionHandler.saveState(outState)
    }

    private fun applyPropertySelection(token: SharedWidgetUi.PropertyToken) {
        if (token.tokenName == "none") {
            selectedPropertyLabel = "Hello World!"
            selectedPropertyToken = "none"
            selectedZone = ""
            areaContainer.visibility = View.GONE
            updatePreview()
        } else if (token.areaType == VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL) {
            selectedPropertyLabel = "${token.shortDescription}: ${token.dummyValue}"
            selectedPropertyToken = token.tokenName
            selectedZone = ""
            areaContainer.visibility = View.GONE
            updatePreview()
        } else {
            updateAreaSpinner(token)
        }
    }

    private fun updatePreview() {
        activePreviewJob?.cancel()
        activePreviewJob = SharedWidgetUi.updatePreview(
            context = this,
            scope = lifecycleScope,
            container = container,
            backgroundToken = selectedBackgroundToken,
            textToken = selectedTextToken,
            shapeToken = selectedShapeToken,
            labelText = selectedPropertyLabel,
            propertyToken = selectedPropertyToken,
            previewSize = 120
        )
    }

    private fun savePreferences() {
        val prefs =
            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        prefs.putString(
            PREF_PREFIX_KEY_BG_TOKEN + appWidgetId,
            selectedBackgroundToken
        )
        prefs.putString(
            PREF_PREFIX_KEY_TEXT_TOKEN + appWidgetId,
            selectedTextToken
        )
        prefs.putString(
            PREF_PREFIX_KEY_SHAPE_TOKEN + appWidgetId,
            selectedShapeToken
        )
        prefs.putString(
            PREF_PREFIX_KEY_PROPERTY_TOKEN + appWidgetId,
            selectedPropertyToken
        )
        prefs.apply()
    }

    private fun updateAreaSpinner(token: SharedWidgetUi.PropertyToken) {
        if (token.areaType == VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL ||
            token.tokenName == "none"
        ) {
            areaContainer.visibility = View.GONE
            selectedZone = ""
            selectedPropertyToken = token.tokenName
            return
        }

        areaContainer.visibility = View.VISIBLE
        val options = SharedWidgetUi.getAreaOptions(token.tokenName)
        if (options.isEmpty()) {
            areaContainer.visibility = View.GONE
            selectedZone = ""
            selectedPropertyToken = token.tokenName
            return
        }

        val adapter = ArrayAdapter(
            this,
            R.layout.widget_spinner_item,
            options.map { it.displayName }
        )
        adapter.setDropDownViewResource(
            R.layout.widget_spinner_dropdown_item
        )
        areaSpinner.adapter = adapter

        var optionIndex = options.indexOfFirst { it.suffix == selectedZone }
        if (optionIndex == -1) {
            optionIndex = 0
            selectedZone = options[0].suffix
        }
        areaSpinner.setSelection(optionIndex)

        val selectedOption = options[optionIndex]
        selectedPropertyToken = token.tokenName + "." + selectedOption.suffix
        selectedPropertyLabel =
            "${token.shortDescription} (${selectedOption.displayName}): " +
            "${token.dummyValue}"

        areaSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long
            ) {
                if (position >= 0 && position < options.size) {
                    val opt = options[position]
                    selectedZone = opt.suffix
                    selectedPropertyToken = token.tokenName + "." + opt.suffix
                    selectedPropertyLabel =
                        "${token.shortDescription} (${opt.displayName}): " +
                        "${token.dummyValue}"
                    updatePreview()
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        updatePreview()
    }

    private fun getBasePropertyToken(token: String): String {
        return SharedWidgetUi.getBasePropertyToken(token)
    }

    private fun getZoneSuffix(token: String, baseToken: String): String {
        if (token == baseToken) return ""
        if (token.startsWith(baseToken + ".")) {
            return token.substring(baseToken.length + 1)
        }
        return ""
    }

    companion object {
        const val PREFS_NAME = "com.android.car.remotecompose.testwidget.WidgetPrefs"
        const val PREF_PREFIX_KEY_BG_TOKEN = "appwidget_bg_token_"
        const val PREF_PREFIX_KEY_TEXT_TOKEN = "appwidget_text_token_"
        const val PREF_PREFIX_KEY_SHAPE_TOKEN = "appwidget_shape_token_"
        const val PREF_PREFIX_KEY_PROPERTY_TOKEN = "appwidget_property_token_"
        const val DEFAULT_BG_TOKEN = SharedWidgetUi.DEFAULT_BG_TOKEN
        const val DEFAULT_TEXT_TOKEN = SharedWidgetUi.DEFAULT_TEXT_TOKEN
        const val DEFAULT_SHAPE_TOKEN = SharedWidgetUi.DEFAULT_SHAPE_TOKEN
        const val DEFAULT_PROPERTY_TOKEN = "none"
    }
}
