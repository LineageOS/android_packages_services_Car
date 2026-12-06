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

import android.annotation.SuppressLint
import android.car.Car
import android.car.VehicleAreaType
import android.car.widget.remotecompose.CarRemoteComposeApplier
import android.content.Context
import android.util.Log
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.remote.creation.compose.ExperimentalRemoteCreationComposeApi
import androidx.compose.remote.creation.compose.action.Action
import androidx.compose.remote.creation.compose.capture.captureSingleRemoteDocument
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteRow
import androidx.compose.remote.creation.compose.layout.RemoteText
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.clickable
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.height
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.modifier.width
import androidx.compose.remote.creation.compose.shapes.RemoteRoundedCornerShape
import androidx.compose.remote.creation.compose.state.RemoteState
import androidx.compose.remote.creation.compose.state.RemoteString
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rememberNamedRemoteColor
import androidx.compose.remote.creation.compose.state.rememberNamedRemoteFloat
import androidx.compose.remote.creation.compose.state.rememberNamedRemoteInt
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rsp
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.android.car.oem.tokens.Token
import java.text.DecimalFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@SuppressLint("RestrictedApiAndroidX", "RestrictedApi")
@OptIn(ExperimentalRemoteCreationComposeApi::class)
object SharedWidgetUi {
    private const val TAG = "SharedWidgetUi"

    const val DEFAULT_BG_TOKEN = "color.car.surface_container_high"
    const val DEFAULT_TEXT_TOKEN = "color.car.on_surface"
    const val DEFAULT_SHAPE_TOKEN = "car.shape.corner.medium"

    // Static named constants to eliminate hardcoded magic numeric fallback literals
    const val FALLBACK_BATTERY = -1.0f
    const val FALLBACK_FUEL = -1.0f
    const val FALLBACK_RANGE = -1.0f
    const val FALLBACK_SPEED = -999.0f
    const val FALLBACK_GEAR = -1f
    const val FALLBACK_TEMP = -999.9f
    const val FALLBACK_TOGGLE = -1f

    // Static named string constants for VHAL keys to avoid magic duplicate literals
    const val KEY_SPEED = "car.vhal.speed"
    const val KEY_SPEED_DISPLAY = "car.vhal.speed_display"
    const val KEY_EV_BATTERY_LEVEL = "car.vhal.ev_battery_level"
    const val KEY_FUEL_LEVEL = "car.vhal.fuel_level"
    const val KEY_RANGE_REMAINING = "car.vhal.range_remaining"
    const val KEY_EV_CHARGE_TIME_REMAINING = "car.vhal.ev_charge_time_remaining"
    const val KEY_OUTSIDE_TEMPERATURE = "car.vhal.outside_temperature"
    const val KEY_HVAC_TEMPERATURE_SET = "car.vhal.hvac_temperature_set"
    const val KEY_CURRENT_GEAR = "car.vhal.current_gear"
    const val KEY_GEAR_SELECTION = "car.vhal.gear_selection"
    const val KEY_DOOR_LOCK = "car.vhal.door_lock"
    const val KEY_HVAC_AC_ON = "car.vhal.hvac_ac_on"
    const val KEY_HVAC_AUTO_ON = "car.vhal.hvac_auto_on"
    const val KEY_HVAC_POWER_ON = "car.vhal.hvac_power_on"
    const val KEY_CRUISE_CONTROL_ENABLED = "car.vhal.cruise_control_enabled"
    const val KEY_HVAC_FAN_SPEED = "car.vhal.hvac_fan_speed"
    const val KEY_TIRE_PRESSURE = "car.vhal.tire_pressure"
    const val KEY_PARKING_BRAKE_ON = "car.vhal.parking_brake_on"
    const val KEY_PERF_ODOMETER = "car.vhal.perf_odometer"
    const val KEY_SEAT_OCCUPANCY = "car.vhal.seat_occupancy"
    const val KEY_HEADLIGHTS_STATE = "car.vhal.headlights_state"
    const val KEY_WINDSHIELD_WIPERS_STATE = "car.vhal.windshield_wipers_state"
    const val KEY_HIGH_BEAM_LIGHTS_STATE = "car.vhal.high_beam_lights_state"
    const val KEY_FRONT_FOG_LIGHTS_STATE = "car.vhal.front_fog_lights_state"
    const val KEY_REAR_FOG_LIGHTS_STATE = "car.vhal.rear_fog_lights_state"
    const val KEY_FOG_LIGHTS_STATE = "car.vhal.fog_lights_state"
    const val KEY_WHEEL_TICK_RESET_COUNT = "car.vhal.wheel_tick.reset_count"
    const val KEY_WHEEL_TICK_FRONT_LEFT = "car.vhal.wheel_tick.front_left"
    const val KEY_WHEEL_TICK_FRONT_RIGHT = "car.vhal.wheel_tick.front_right"
    const val KEY_WHEEL_TICK_REAR_RIGHT = "car.vhal.wheel_tick.rear_right"
    const val KEY_WHEEL_TICK_REAR_LEFT = "car.vhal.wheel_tick.rear_left"

    data class PropertyToken(
        val displayName: String,
        val tokenName: String,
        val shortDescription: String,
        val numericFallback: Float,
        val isFloat: Boolean,
        val unit: String = "",
        val areaType: Int = VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL
    ) {
        val dummyValue: String
            get() = if (tokenName == "none") {
                ""
            } else if (numericFallback % 1.0f == 0.0f) {
                "${numericFallback.toInt()}$unit"
            } else {
                "$numericFallback$unit"
            }
    }

    val PROPERTY_TOKENS = listOf(
        PropertyToken("None (Hello World)", "none", "Hello World!", 0f, true, ""),
        PropertyToken(
            "EV Battery Level",
            KEY_EV_BATTERY_LEVEL,
            "Battery Level",
            FALLBACK_BATTERY,
            true,
            " Wh"
        ),
        PropertyToken(
            "Fuel Level",
            KEY_FUEL_LEVEL,
            "Fuel Level",
            FALLBACK_FUEL,
            true,
            " mL"
        ),
        PropertyToken(
            "Range Remaining",
            KEY_RANGE_REMAINING,
            "Range",
            FALLBACK_RANGE,
            true,
            " m"
        ),
        PropertyToken(
            "Speed (Display)",
            KEY_SPEED_DISPLAY,
            "Speed (Display)",
            FALLBACK_SPEED,
            true,
            " m/s"
        ),
        PropertyToken("Speed", KEY_SPEED, "Speed", FALLBACK_SPEED, true, " m/s"),
        PropertyToken(
            "Current Gear",
            KEY_CURRENT_GEAR,
            "Gear",
            FALLBACK_GEAR,
            false,
            ""
        ),
        PropertyToken(
            "Gear Selection",
            KEY_GEAR_SELECTION,
            "Selected Gear",
            FALLBACK_GEAR,
            false,
            ""
        ),
        PropertyToken(
            "EV Charge Time Remaining",
            KEY_EV_CHARGE_TIME_REMAINING,
            "Charge Time",
            FALLBACK_RANGE,
            true,
            "s"
        ),
        PropertyToken(
            "HVAC Temp Set",
            KEY_HVAC_TEMPERATURE_SET,
            "HVAC Temp",
            FALLBACK_TEMP,
            true,
            "°C",
            VehicleAreaType.VEHICLE_AREA_TYPE_SEAT
        ),
        PropertyToken(
            "HVAC AC On",
            KEY_HVAC_AC_ON,
            "HVAC AC",
            FALLBACK_TOGGLE,
            false,
            "",
            VehicleAreaType.VEHICLE_AREA_TYPE_SEAT
        ),
        PropertyToken(
            "HVAC Auto On",
            KEY_HVAC_AUTO_ON,
            "HVAC Auto",
            FALLBACK_TOGGLE,
            false,
            "",
            VehicleAreaType.VEHICLE_AREA_TYPE_SEAT
        ),
        PropertyToken(
            "HVAC Power On",
            KEY_HVAC_POWER_ON,
            "HVAC Power",
            FALLBACK_TOGGLE,
            false,
            "",
            VehicleAreaType.VEHICLE_AREA_TYPE_SEAT
        ),
        PropertyToken(
            "Outside Temperature",
            KEY_OUTSIDE_TEMPERATURE,
            "Outside Temp",
            FALLBACK_TEMP,
            true,
            "°C"
        ),
        PropertyToken(
            "Door Lock",
            KEY_DOOR_LOCK,
            "Doors",
            FALLBACK_TOGGLE,
            false,
            "",
            VehicleAreaType.VEHICLE_AREA_TYPE_DOOR
        ),
        PropertyToken(
            "Cruise Control Enabled",
            KEY_CRUISE_CONTROL_ENABLED,
            "Cruise Control",
            FALLBACK_TOGGLE,
            false,
            ""
        ),
        PropertyToken(
            "HVAC Fan Speed",
            KEY_HVAC_FAN_SPEED,
            "Fan Speed",
            FALLBACK_TOGGLE,
            false,
            "",
            VehicleAreaType.VEHICLE_AREA_TYPE_SEAT
        ),
        PropertyToken(
            "Tire Pressure",
            KEY_TIRE_PRESSURE,
            "Tire Pressure",
            -1f,
            true,
            " psi",
            VehicleAreaType.VEHICLE_AREA_TYPE_WHEEL
        ),
        PropertyToken(
            "Parking Brake On",
            KEY_PARKING_BRAKE_ON,
            "Parking Brake",
            FALLBACK_TOGGLE,
            false,
            ""
        ),
        PropertyToken(
            "Odometer",
            KEY_PERF_ODOMETER,
            "Odometer",
            -1f,
            true,
            " km"
        ),
        PropertyToken(
            "Seat Occupancy",
            KEY_SEAT_OCCUPANCY,
            "Occupancy",
            -1f,
            false,
            "",
            VehicleAreaType.VEHICLE_AREA_TYPE_SEAT
        ),
        PropertyToken(
            "Headlights State",
            KEY_HEADLIGHTS_STATE,
            "Headlights",
            -1f,
            false,
            ""
        ),
        PropertyToken(
            "Wipers State",
            KEY_WINDSHIELD_WIPERS_STATE,
            "Wipers",
            -1f,
            false,
            ""
        ),
        PropertyToken(
            "High Beam Lights State",
            KEY_HIGH_BEAM_LIGHTS_STATE,
            "High Beams",
            -1f,
            false,
            ""
        ),
        PropertyToken(
            "Front Fog Lights State",
            KEY_FRONT_FOG_LIGHTS_STATE,
            "Front Fog",
            -1f,
            false,
            ""
        ),
        PropertyToken(
            "Rear Fog Lights State",
            KEY_REAR_FOG_LIGHTS_STATE,
            "Rear Fog",
            -1f,
            false,
            ""
        ),
        PropertyToken(
            "Fog Lights State",
            KEY_FOG_LIGHTS_STATE,
            "Fog",
            -1f,
            false,
            ""
        ),
        PropertyToken(
            "Wheel Tick (Reset Count)",
            KEY_WHEEL_TICK_RESET_COUNT,
            "Reset Count",
            -1f,
            false,
            ""
        ),
        PropertyToken(
            "Wheel Tick (Front Left)",
            KEY_WHEEL_TICK_FRONT_LEFT,
            "Front Left",
            -1f,
            false,
            ""
        ),
        PropertyToken(
            "Wheel Tick (Front Right)",
            KEY_WHEEL_TICK_FRONT_RIGHT,
            "Front Right",
            -1f,
            false,
            ""
        ),
        PropertyToken(
            "Wheel Tick (Rear Right)",
            KEY_WHEEL_TICK_REAR_RIGHT,
            "Rear Right",
            -1f,
            false,
            ""
        ),
        PropertyToken(
            "Wheel Tick (Rear Left)",
            KEY_WHEEL_TICK_REAR_LEFT,
            "Rear Left",
            -1f,
            false,
            ""
        )
    )

    data class TokenPair(
        val displayName: String,
        val backgroundToken: String,
        val textToken: String
    )

    val TOKEN_PAIRS = listOf(
        // Standard System Mappings
        TokenPair("Primary", "color.system_primary_dark", "color.system_on_primary_dark"),
        TokenPair(
            "Primary Container",
            "color.system_primary_container_dark",
            "color.system_on_primary_container_dark"
        ),
        TokenPair("Secondary", "color.system_secondary_dark", "color.system_on_secondary_dark"),
        TokenPair(
            "Secondary Container",
            "color.system_secondary_container_dark",
            "color.system_on_secondary_container_dark"
        ),
        TokenPair("Tertiary", "color.system_tertiary_dark", "color.system_on_tertiary_dark"),
        TokenPair(
            "Tertiary Container",
            "color.system_tertiary_container_dark",
            "color.system_on_tertiary_container_dark"
        ),
        TokenPair("Error", "color.system_error_dark", "color.system_on_error_dark"),
        TokenPair(
            "Error Container",
            "color.system_error_container_dark",
            "color.system_on_error_container_dark"
        ),
        TokenPair("Surface", "color.system_surface_dark", "color.system_on_surface_dark"),
        TokenPair(
            "Surface Variant",
            "color.system_surface_variant_dark",
            "color.system_on_surface_variant_dark"
        ),
        TokenPair("Background", "color.system_background_dark", "color.system_on_background_dark"),
        TokenPair(
            "Surface Container",
            "color.system_surface_container_dark",
            "color.system_on_surface_dark"
        ),
        TokenPair(
            "Surface Container Low",
            "color.system_surface_container_low_dark",
            "color.system_on_surface_dark"
        ),
        TokenPair(
            "Surface Container Lowest",
            "color.system_surface_container_lowest_dark",
            "color.system_on_surface_dark"
        ),
        TokenPair(
            "Surface Container High",
            "color.system_surface_container_high_dark",
            "color.system_on_surface_dark"
        ),
        TokenPair(
            "Surface Container Highest",
            "color.system_surface_container_highest_dark",
            "color.system_on_surface_dark"
        ),

        // Car Specific UI Mappings
        TokenPair("Car Primary", "color.car.primary", "color.car.on_primary"),
        TokenPair(
            "Car Primary Container",
            "color.car.primary_container",
            "color.car.on_primary_container"
        ),
        TokenPair("Car Secondary", "color.car.secondary", "color.car.on_secondary"),
        TokenPair(
            "Car Secondary Container",
            "color.car.secondary_container",
            "color.car.on_secondary_container"
        ),
        TokenPair("Car Tertiary", "color.car.tertiary", "color.car.on_tertiary"),
        TokenPair(
            "Car Tertiary Container",
            "color.car.tertiary_container",
            "color.car.on_tertiary_container"
        ),
        TokenPair("Car Error", "color.car.error", "color.car.on_error"),
        TokenPair(
            "Car Error Container",
            "color.car.error_container",
            "color.car.on_error_container"
        ),
        TokenPair("Car Surface", "color.car.surface", "color.car.on_surface"),
        TokenPair(
            "Car Surface Variant",
            "color.car.surface_variant",
            "color.car.on_surface_variant"
        ),
        TokenPair(
            "Car Surface Inverse",
            "color.car.surface_inverse",
            "color.car.on_surface_inverse"
        ),
        TokenPair("Car Surface Container", "color.car.surface_container", "color.car.on_surface"),
        TokenPair(
            "Car Surface Container Low",
            "color.car.surface_container_low",
            "color.car.on_surface"
        ),
        TokenPair(
            "Car Surface Container Lowest",
            "color.car.surface_container_lowest",
            "color.car.on_surface"
        ),
        TokenPair(
            "Car Surface Container High",
            "color.car.surface_container_high",
            "color.car.on_surface"
        ),
        TokenPair(
            "Car Surface Container Highest",
            "color.car.surface_container_highest",
            "color.car.on_surface"
        ),
        TokenPair("Car Blue", "color.car.blue", "color.car.on_blue"),
        TokenPair("Car Blue Container", "color.car.blue_container", "color.car.on_blue_container"),
        TokenPair("Car Red", "color.car.red", "color.car.on_red"),
        TokenPair("Car Red Container", "color.car.red_container", "color.car.on_red_container"),
        TokenPair("Car Green", "color.car.green", "color.car.on_green"),
        TokenPair(
            "Car Green Container",
            "color.car.green_container",
            "color.car.on_green_container"
        ),
        TokenPair("Car Yellow", "color.car.yellow", "color.car.on_yellow"),
        TokenPair(
            "Car Yellow Container",
            "color.car.yellow_container",
            "color.car.on_yellow_container"
        )
    )

    fun getBasePropertyToken(token: String): String {
        return PROPERTY_TOKENS.firstOrNull {
            it.tokenName != "none" &&
                (token == it.tokenName || token.startsWith("${it.tokenName}."))
        }?.tokenName ?: token
    }

    fun isZonedVhalProperty(tokenName: String): Boolean {
        val baseToken = getBasePropertyToken(tokenName)
        return PROPERTY_TOKENS.firstOrNull {
            it.tokenName == baseToken
        }?.areaType != VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL
    }

    fun getRequiredPermission(tokenName: String): String? {
        val baseToken = getBasePropertyToken(tokenName)
        return when (baseToken) {
            KEY_EV_BATTERY_LEVEL,
            KEY_FUEL_LEVEL,
            KEY_RANGE_REMAINING,
            KEY_EV_CHARGE_TIME_REMAINING ->
                Car.PERMISSION_ENERGY
            KEY_SPEED, KEY_SPEED_DISPLAY,
            KEY_WHEEL_TICK_RESET_COUNT,
            KEY_WHEEL_TICK_FRONT_LEFT,
            KEY_WHEEL_TICK_FRONT_RIGHT,
            KEY_WHEEL_TICK_REAR_RIGHT,
            KEY_WHEEL_TICK_REAR_LEFT ->
                Car.PERMISSION_SPEED
            KEY_HVAC_FAN_SPEED ->
                Car.PERMISSION_CONTROL_CAR_CLIMATE
            KEY_TIRE_PRESSURE ->
                Car.PERMISSION_TIRES
            KEY_PARKING_BRAKE_ON ->
                Car.PERMISSION_POWERTRAIN
            KEY_PERF_ODOMETER ->
                Car.PERMISSION_MILEAGE
            KEY_SEAT_OCCUPANCY ->
                Car.PERMISSION_CONTROL_CAR_SEATS
            KEY_HEADLIGHTS_STATE,
            KEY_WINDSHIELD_WIPERS_STATE,
            KEY_HIGH_BEAM_LIGHTS_STATE,
            KEY_FRONT_FOG_LIGHTS_STATE,
            KEY_REAR_FOG_LIGHTS_STATE,
            KEY_FOG_LIGHTS_STATE ->
                Car.PERMISSION_CONTROL_EXTERIOR_LIGHTS
            else -> null
        }
    }

    data class AreaOption(
        val displayName: String,
        val suffix: String
    )

    val SEAT_AREA_OPTIONS = listOf(
        // Clean Logical Aliases (Driver/Passenger)
        AreaOption("Driver Seat", "driver"),
        AreaOption("Passenger Seat", "passenger"),
        AreaOption("Rear Left Seat", "rear_left"),
        AreaOption("Rear Right Seat", "rear_right"),

        // Raw AOSP Seat Physical Suffixes
        AreaOption("Row 1 Left Seat", "row_1_left"),
        AreaOption("Row 1 Right Seat", "row_1_right"),
        AreaOption("Row 2 Left Seat", "row_2_left"),
        AreaOption("Row 2 Right Seat", "row_2_right"),
        AreaOption("Row 2 Center Seat", "row_2_center"),
        AreaOption("Global Seats", "global")
    )

    val DOOR_AREA_OPTIONS = listOf(
        // Clean Logical Aliases (Driver/Passenger)
        AreaOption("Driver Door", "driver"),
        AreaOption("Passenger Door", "passenger"),
        AreaOption("Rear Left Door", "rear_left"),
        AreaOption("Rear Right Door", "rear_right"),

        // Raw AOSP Door Physical Suffixes
        AreaOption("Row 1 Left Door", "row_1_left"),
        AreaOption("Row 1 Right Door", "row_1_right"),
        AreaOption("Row 2 Left Door", "row_2_left"),
        AreaOption("Row 2 Right Door", "row_2_right"),
        AreaOption("Global Doors", "global")
    )

    val WHEEL_AREA_OPTIONS = listOf(
        AreaOption("Front Left Wheel", "front_left"),
        AreaOption("Front Right Wheel", "front_right"),
        AreaOption("Rear Left Wheel", "rear_left"),
        AreaOption("Rear Right Wheel", "rear_right")
    )

    fun getAreaOptions(tokenName: String): List<AreaOption> {
        val baseToken = getBasePropertyToken(tokenName)
        val token = PROPERTY_TOKENS.firstOrNull { it.tokenName == baseToken }
        return when (token?.areaType) {
            VehicleAreaType.VEHICLE_AREA_TYPE_DOOR -> DOOR_AREA_OPTIONS
            VehicleAreaType.VEHICLE_AREA_TYPE_SEAT -> SEAT_AREA_OPTIONS
            VehicleAreaType.VEHICLE_AREA_TYPE_WHEEL -> WHEEL_AREA_OPTIONS
            else -> emptyList()
        }
    }

    data class ShapeToken(
        val displayName: String,
        val tokenName: String
    )

    val SHAPE_TOKENS = listOf(
        ShapeToken("None", "car.shape.corner.none"),
        ShapeToken("Extra Small", "car.shape.corner.extra_small"),
        ShapeToken("Small", "car.shape.corner.small"),
        ShapeToken("Medium", "car.shape.corner.medium"),
        ShapeToken("Large", "car.shape.corner.large"),
        ShapeToken("Extra Large", "car.shape.corner.extra_large"),
        ShapeToken("Full", "car.shape.corner.full")
    )

    @Composable
    fun Content(
        backgroundToken: String,
        textToken: String,
        shapeToken: String = "car.shape.corner.medium",
        backgroundFallback: Color = Color.Gray,
        textFallback: Color = Color.White,
        onClickActionId: Int? = null,
        onClickAction: Action? = null,
        labelText: String = "Hello World!",
        propertyToken: String = "none",
        applyPadding: Boolean = true
    ) {
        Log.d(TAG, "Content Composable called with propertyToken: $propertyToken")
        val cleanPropertyToken = getBasePropertyToken(propertyToken)
        val backgroundColor =
            rememberNamedRemoteColor(backgroundToken, backgroundFallback, RemoteState.Domain.None)
        val textColor = rememberNamedRemoteColor(textToken, textFallback, RemoteState.Domain.None)
        val cornerRadius = rememberNamedRemoteFloat(shapeToken, RemoteState.Domain.None) { 0f.rf }

        // Declare all VHAL variables at root scope to force dynamic root-level index registration
        val speed =
            rememberNamedRemoteFloat(KEY_SPEED, RemoteState.Domain.None) { FALLBACK_SPEED.rf }
        val speedDisplay =
            rememberNamedRemoteFloat(
                KEY_SPEED_DISPLAY,
                RemoteState.Domain.None
            ) { FALLBACK_SPEED.rf }
        val evBattery =
            rememberNamedRemoteFloat(
                KEY_EV_BATTERY_LEVEL,
                RemoteState.Domain.None
            ) { FALLBACK_BATTERY.rf }
        val fuelLevel =
            rememberNamedRemoteFloat(KEY_FUEL_LEVEL, RemoteState.Domain.None) { FALLBACK_FUEL.rf }
        val range =
            rememberNamedRemoteFloat(
                KEY_RANGE_REMAINING,
                RemoteState.Domain.None
            ) { FALLBACK_RANGE.rf }
        val evChargeTime =
            rememberNamedRemoteFloat(
                KEY_EV_CHARGE_TIME_REMAINING,
                RemoteState.Domain.None
            ) { FALLBACK_RANGE.rf }
        val outsideTemp =
            rememberNamedRemoteFloat(
                KEY_OUTSIDE_TEMPERATURE,
                RemoteState.Domain.None
            ) { FALLBACK_TEMP.rf }
        val hvacTemp = rememberNamedRemoteFloat(
            if (propertyToken.startsWith(
                    KEY_HVAC_TEMPERATURE_SET
                )) {
                    propertyToken
                } else {
                    KEY_HVAC_TEMPERATURE_SET
                },
            RemoteState.Domain.None
        ) { FALLBACK_TEMP.rf }
        val currentGear =
            rememberNamedRemoteInt(KEY_CURRENT_GEAR, FALLBACK_GEAR.toInt(), RemoteState.Domain.None)
        val gearSelection =
            rememberNamedRemoteInt(
                KEY_GEAR_SELECTION,
                FALLBACK_GEAR.toInt(),
                RemoteState.Domain.None
            )
        val doorLock = rememberNamedRemoteInt(
            if (propertyToken.startsWith(KEY_DOOR_LOCK)) propertyToken else KEY_DOOR_LOCK,
            FALLBACK_TOGGLE.toInt(),
            RemoteState.Domain.None
        )
        val hvacAc = rememberNamedRemoteInt(
            if (propertyToken.startsWith(KEY_HVAC_AC_ON)) propertyToken else KEY_HVAC_AC_ON,
            FALLBACK_TOGGLE.toInt(),
            RemoteState.Domain.None
        )
        val hvacAuto = rememberNamedRemoteInt(
            if (propertyToken.startsWith(KEY_HVAC_AUTO_ON)) propertyToken else KEY_HVAC_AUTO_ON,
            FALLBACK_TOGGLE.toInt(),
            RemoteState.Domain.None
        )
        val hvacPower = rememberNamedRemoteInt(
            if (propertyToken.startsWith(KEY_HVAC_POWER_ON)) propertyToken else KEY_HVAC_POWER_ON,
            FALLBACK_TOGGLE.toInt(),
            RemoteState.Domain.None
        )
        val cruiseControl =
            rememberNamedRemoteInt(
                KEY_CRUISE_CONTROL_ENABLED,
                FALLBACK_TOGGLE.toInt(),
                RemoteState.Domain.None
            )
        val hvacFanSpeed = rememberNamedRemoteInt(
            if (propertyToken.startsWith(KEY_HVAC_FAN_SPEED)) propertyToken else KEY_HVAC_FAN_SPEED,
            FALLBACK_TOGGLE.toInt(),
            RemoteState.Domain.None
        )
        val tirePressure = rememberNamedRemoteFloat(
            if (propertyToken.startsWith(KEY_TIRE_PRESSURE)) propertyToken else KEY_TIRE_PRESSURE,
            RemoteState.Domain.None
        ) { -1f.rf }
        val parkingBrakeOn =
            rememberNamedRemoteInt(
                KEY_PARKING_BRAKE_ON,
                FALLBACK_TOGGLE.toInt(),
                RemoteState.Domain.None
            )
        val odometer = rememberNamedRemoteFloat(
            if (propertyToken.startsWith(KEY_PERF_ODOMETER)) propertyToken else KEY_PERF_ODOMETER,
            RemoteState.Domain.None
        ) { -1f.rf }
        val seatOccupancy = rememberNamedRemoteInt(
            if (propertyToken.startsWith(KEY_SEAT_OCCUPANCY)) propertyToken else KEY_SEAT_OCCUPANCY,
            -1,
            RemoteState.Domain.None
        )
        val headlightsState = rememberNamedRemoteInt(
            if (propertyToken.startsWith(
                    KEY_HEADLIGHTS_STATE
                )) {
                    propertyToken
                } else {
                    KEY_HEADLIGHTS_STATE
                },
            -1,
            RemoteState.Domain.None
        )
        val wipersState = rememberNamedRemoteInt(
            if (propertyToken.startsWith(
                    KEY_WINDSHIELD_WIPERS_STATE
                )) {
                    propertyToken
                } else {
                    KEY_WINDSHIELD_WIPERS_STATE
                },
            -1,
            RemoteState.Domain.None
        )
        val highBeamState = rememberNamedRemoteInt(
            if (propertyToken.startsWith(
                    KEY_HIGH_BEAM_LIGHTS_STATE
                )) {
                    propertyToken
                } else {
                    KEY_HIGH_BEAM_LIGHTS_STATE
                },
            -1,
            RemoteState.Domain.None
        )
        val frontFogState = rememberNamedRemoteInt(
            if (propertyToken.startsWith(
                    KEY_FRONT_FOG_LIGHTS_STATE
                )) {
                    propertyToken
                } else {
                    KEY_FRONT_FOG_LIGHTS_STATE
                },
            -1,
            RemoteState.Domain.None
        )
        val rearFogState = rememberNamedRemoteInt(
            if (propertyToken.startsWith(
                    KEY_REAR_FOG_LIGHTS_STATE
                )) {
                    propertyToken
                } else {
                    KEY_REAR_FOG_LIGHTS_STATE
                },
            -1,
            RemoteState.Domain.None
        )
        val fogState = rememberNamedRemoteInt(
            if (propertyToken.startsWith(
                    KEY_FOG_LIGHTS_STATE
                )) {
                    propertyToken
                } else {
                    KEY_FOG_LIGHTS_STATE
                },
            -1,
            RemoteState.Domain.None
        )
        val wheelTickReset = rememberNamedRemoteFloat(
            KEY_WHEEL_TICK_RESET_COUNT,
            RemoteState.Domain.None
        ) { -1f.rf }
        val wheelTickFl = rememberNamedRemoteFloat(
            KEY_WHEEL_TICK_FRONT_LEFT,
            RemoteState.Domain.None
        ) { -1f.rf }
        val wheelTickFr = rememberNamedRemoteFloat(
            KEY_WHEEL_TICK_FRONT_RIGHT,
            RemoteState.Domain.None
        ) { -1f.rf }
        val wheelTickRr = rememberNamedRemoteFloat(
            KEY_WHEEL_TICK_REAR_RIGHT,
            RemoteState.Domain.None
        ) { -1f.rf }
        val wheelTickRl = rememberNamedRemoteFloat(
            KEY_WHEEL_TICK_REAR_LEFT,
            RemoteState.Domain.None
        ) { -1f.rf }

        // Workaround to force VHAL property serialization. RemoteCompose compiler prunes
        // variables that are only used in toRemoteString() transitions.
        val dummyWidth = when (cleanPropertyToken) {
            KEY_SPEED -> speed
            KEY_SPEED_DISPLAY -> speedDisplay
            KEY_EV_BATTERY_LEVEL -> evBattery
            KEY_FUEL_LEVEL -> fuelLevel
            KEY_RANGE_REMAINING -> range
            KEY_EV_CHARGE_TIME_REMAINING -> evChargeTime
            KEY_OUTSIDE_TEMPERATURE -> outsideTemp
            KEY_HVAC_TEMPERATURE_SET -> hvacTemp
            KEY_CURRENT_GEAR -> currentGear.toRemoteFloat()
            KEY_GEAR_SELECTION -> gearSelection.toRemoteFloat()
            KEY_DOOR_LOCK -> doorLock.toRemoteFloat()
            KEY_HVAC_AC_ON -> hvacAc.toRemoteFloat()
            KEY_HVAC_AUTO_ON -> hvacAuto.toRemoteFloat()
            KEY_HVAC_POWER_ON -> hvacPower.toRemoteFloat()
            KEY_CRUISE_CONTROL_ENABLED -> cruiseControl.toRemoteFloat()
            KEY_HVAC_FAN_SPEED -> hvacFanSpeed.toRemoteFloat()
            KEY_TIRE_PRESSURE -> tirePressure
            KEY_PARKING_BRAKE_ON -> parkingBrakeOn.toRemoteFloat()
            KEY_PERF_ODOMETER -> odometer
            KEY_SEAT_OCCUPANCY -> seatOccupancy.toRemoteFloat()
            KEY_HEADLIGHTS_STATE -> headlightsState.toRemoteFloat()
            KEY_WINDSHIELD_WIPERS_STATE -> wipersState.toRemoteFloat()
            KEY_HIGH_BEAM_LIGHTS_STATE -> highBeamState.toRemoteFloat()
            KEY_FRONT_FOG_LIGHTS_STATE -> frontFogState.toRemoteFloat()
            KEY_REAR_FOG_LIGHTS_STATE -> rearFogState.toRemoteFloat()
            KEY_FOG_LIGHTS_STATE -> fogState.toRemoteFloat()
            KEY_WHEEL_TICK_RESET_COUNT -> wheelTickReset
            KEY_WHEEL_TICK_FRONT_LEFT -> wheelTickFl
            KEY_WHEEL_TICK_FRONT_RIGHT -> wheelTickFr
            KEY_WHEEL_TICK_REAR_RIGHT -> wheelTickRr
            KEY_WHEEL_TICK_REAR_LEFT -> wheelTickRl
            else -> 0f.rf
        }
        RemoteBox(modifier = RemoteModifier.width(dummyWidth).height(0.rdp).background(textColor))

        val baseModifier = RemoteModifier.fillMaxSize()
            .let { if (applyPadding) it.padding(16.rdp) else it }
            .clip(RemoteRoundedCornerShape(cornerRadius))
            .background(backgroundColor)

        val modifier = if (onClickAction != null) {
            baseModifier.clickable(onClickAction)
        } else {
            baseModifier
        }

        RemoteBox(
            modifier = modifier,
            contentAlignment = RemoteAlignment.Center
        ) {
            if (propertyToken == "none") {
                RemoteText(RemoteString(labelText), color = textColor)
            } else {
                RemoteColumn(
                    modifier = RemoteModifier.padding(8.rdp),
                    horizontalAlignment = RemoteAlignment.CenterHorizontally
                ) {
                    val token = PROPERTY_TOKENS.firstOrNull { it.tokenName == cleanPropertyToken }
                    val desc = token?.shortDescription ?: ""

                    val suffixIndex = propertyToken.lastIndexOf('.')
                    val suffix = if (suffixIndex != -1) {
                        propertyToken.substring(
                            suffixIndex + 1
                        )
                    } else {
                        ""
                    }
                    val options = getAreaOptions(cleanPropertyToken)
                    val areaName = options.firstOrNull { it.suffix == suffix }?.displayName
                    val displayDesc = desc

                    // 1. VHAL Property Description on top
                    RemoteText(
                        RemoteString(displayDesc),
                        textColor,
                        14.rsp
                    )

                    // 2. Target Cockpit Zone Name stacked vertically below it
                    if (areaName != null) {
                        RemoteBox(modifier = RemoteModifier.size(2.rdp))
                        RemoteText(
                            RemoteString(areaName),
                            textColor,
                            11.rsp
                        )
                    }

                    // Spatial padding
                    RemoteBox(modifier = RemoteModifier.size(4.rdp))

                    // 3. Emphasized value row directly below it
                    RemoteRow(
                        modifier = RemoteModifier.padding(top = 4.rdp),
                        verticalAlignment = RemoteAlignment.CenterVertically
                    ) {
                        val valueString: RemoteString? = when (cleanPropertyToken) {
                            KEY_SPEED -> speed.toRemoteString(DecimalFormat("0"))
                            KEY_SPEED_DISPLAY -> speedDisplay.toRemoteString(DecimalFormat("0"))
                            KEY_EV_BATTERY_LEVEL -> evBattery.toRemoteString(DecimalFormat("0"))
                            KEY_FUEL_LEVEL -> fuelLevel.toRemoteString(DecimalFormat("0"))
                            KEY_RANGE_REMAINING -> range.toRemoteString(DecimalFormat("0"))
                            KEY_EV_CHARGE_TIME_REMAINING -> evChargeTime.toRemoteString(
                                DecimalFormat("0")
                            )
                            KEY_OUTSIDE_TEMPERATURE -> outsideTemp.toRemoteString(
                                DecimalFormat("0.0")
                            )
                            KEY_HVAC_TEMPERATURE_SET -> hvacTemp.toRemoteString(
                                DecimalFormat("0.0")
                            )
                            KEY_CURRENT_GEAR -> currentGear.toRemoteString(DecimalFormat("0"))
                            KEY_GEAR_SELECTION -> gearSelection.toRemoteString(DecimalFormat("0"))
                            KEY_DOOR_LOCK -> doorLock.toRemoteString(DecimalFormat("0"))
                            KEY_HVAC_AC_ON -> hvacAc.toRemoteString(DecimalFormat("0"))
                            KEY_HVAC_AUTO_ON -> hvacAuto.toRemoteString(DecimalFormat("0"))
                            KEY_HVAC_POWER_ON -> hvacPower.toRemoteString(DecimalFormat("0"))
                            KEY_CRUISE_CONTROL_ENABLED -> cruiseControl.toRemoteString(
                                DecimalFormat("0")
                            )
                            KEY_HVAC_FAN_SPEED -> hvacFanSpeed.toRemoteString(DecimalFormat("0"))
                            KEY_TIRE_PRESSURE -> tirePressure.toRemoteString(DecimalFormat("0.0"))
                            KEY_PARKING_BRAKE_ON -> parkingBrakeOn.toRemoteString(
                                DecimalFormat("0")
                            )
                            KEY_PERF_ODOMETER -> odometer.toRemoteString(DecimalFormat("0"))
                            KEY_SEAT_OCCUPANCY -> seatOccupancy.toRemoteString(DecimalFormat("0"))
                            KEY_HEADLIGHTS_STATE -> headlightsState.toRemoteString(
                                DecimalFormat("0")
                            )
                            KEY_WINDSHIELD_WIPERS_STATE -> wipersState.toRemoteString(
                                DecimalFormat("0")
                            )
                            KEY_HIGH_BEAM_LIGHTS_STATE -> highBeamState.toRemoteString(
                                DecimalFormat("0")
                            )
                            KEY_FRONT_FOG_LIGHTS_STATE -> frontFogState.toRemoteString(
                                DecimalFormat("0")
                            )
                            KEY_REAR_FOG_LIGHTS_STATE -> rearFogState.toRemoteString(
                                DecimalFormat("0")
                            )
                            KEY_FOG_LIGHTS_STATE -> fogState.toRemoteString(DecimalFormat("0"))
                            KEY_WHEEL_TICK_RESET_COUNT -> wheelTickReset.toRemoteString(
                                DecimalFormat("0")
                            )
                            KEY_WHEEL_TICK_FRONT_LEFT -> wheelTickFl.toRemoteString(
                                DecimalFormat("0")
                            )
                            KEY_WHEEL_TICK_FRONT_RIGHT -> wheelTickFr.toRemoteString(
                                DecimalFormat("0")
                            )
                            KEY_WHEEL_TICK_REAR_RIGHT -> wheelTickRr.toRemoteString(
                                DecimalFormat("0")
                            )
                            KEY_WHEEL_TICK_REAR_LEFT -> wheelTickRl.toRemoteString(
                                DecimalFormat("0")
                            )
                            else -> null
                        }

                        if (valueString != null) {
                            RemoteText(valueString, textColor, 32.rsp)
                        } else {
                            RemoteText(RemoteString("ERROR"), textColor, 20.rsp)
                        }
                        if (token != null && token.unit.isNotEmpty()) {
                            RemoteBox(modifier = RemoteModifier.size(2.rdp))
                            RemoteText(
                                RemoteString(token.unit),
                                textColor,
                                16.rsp,
                                modifier = RemoteModifier.padding(bottom = 2.rdp)
                            )
                        }
                    }
                }
            }
        }
    }

    fun updatePreview(
        context: Context,
        scope: CoroutineScope,
        container: FrameLayout,
        backgroundToken: String,
        textToken: String,
        shapeToken: String = "car.shape.corner.medium",
        labelText: String = "Hello World!",
        propertyToken: String = "none",
        previewSize: Int
    ): Job {
        Log.d(TAG, "updatePreview called with propertyToken: $propertyToken")
        return scope.launch {
            try {
                val doc = withContext(Dispatchers.Default) {
                    captureSingleRemoteDocument(context) {
                        Content(
                            backgroundToken = backgroundToken,
                            textToken = textToken,
                            shapeToken = shapeToken,
                            backgroundFallback = Color.Gray,
                            textFallback = Color.White,
                            labelText = labelText,
                            propertyToken = propertyToken
                        )
                    }
                }

                val instructions = RemoteViews.DrawInstructions.Builder(listOf(doc.bytes)).build()
                val views = RemoteViews(instructions)

                val baseThemedContext = Token.createOemStyledContext(context)
                val themedContext = CarRemoteComposeApplier.createContext(
                    baseThemedContext,
                    context.packageName
                )

                val inflatedView = views.apply(themedContext, container)

                inflatedView.layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )

                container.removeAllViews()
                container.addView(inflatedView)

                val player = inflatedView as?
                    com.android.internal.widget.remotecompose.player.RemoteComposePlayer
                if (player != null) {
                    Log.d(
                        TAG,
                        "Player named colors: " +
                            (player.namedColors?.joinToString() ?: "null")
                    )
                    Log.d(
                        TAG,
                        "Player named floats: " +
                            (player.namedFloats?.joinToString() ?: "null")
                    )
                } else {
                    Log.w(
                        TAG,
                        "Inflated view is not a RemoteComposePlayer " +
                            "(Class: ${inflatedView?.javaClass?.name ?: "null"})"
                    )
                }

                Log.d(
                    TAG,
                    "Preview updated successfully: bg=$backgroundToken, text=$textToken"
                )
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.e(TAG, "Failed to update preview", e)
            }
        }
    }
}
