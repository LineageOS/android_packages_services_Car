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
import android.car.VehicleAreaDoor;
import android.car.VehicleAreaMirror;
import android.car.VehicleAreaSeat;
import android.car.VehicleAreaType;
import android.car.VehicleAreaWheel;
import android.car.VehicleAreaWindow;
import android.car.VehiclePropertyIds;
import android.util.Log;

import com.android.internal.annotations.VisibleForTesting;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Internal mapping and resolution utility for Car Properties in RemoteCompose.
 */
@Hide
public final class CarPropertyMapping {
    private static final String TAG = "CarPropertyMapping";

    static final String ZONE_GLOBAL = "global";
    static final String ZONE_DRIVER = "driver";
    static final String ZONE_PASSENGER = "passenger";
    private static final String ZONE_REAR_LEFT = "rear_left";
    private static final String ZONE_REAR_RIGHT = "rear_right";
    private static final String ZONE_ROW2_LEFT = "row2_left";
    private static final String ZONE_ROW2_RIGHT = "row2_right";
    private static final String ZONE_ROW2_CENTER = "row2_center";
    private static final String ZONE_DOOR_HOOD = "hood";
    private static final String ZONE_DOOR_REAR = "rear";
    private static final String ZONE_ROW3_LEFT = "row3_left";
    private static final String ZONE_ROW3_RIGHT = "row3_right";
    private static final String ZONE_ROW3_CENTER = "row3_center";
    private static final String ZONE_ROW1_LEFT = "row1_left";
    private static final String ZONE_ROW1_RIGHT = "row1_right";
    private static final String ZONE_ROW1_CENTER = "row1_center";
    private static final String ZONE_FRONT_LEFT = "front_left";
    private static final String ZONE_FRONT_RIGHT = "front_right";
    private static final String ZONE_FRONT_WINDSHIELD = "front_windshield";
    private static final String ZONE_REAR_WINDSHIELD = "rear_windshield";

    private static final String CONST_SEAT_UNKNOWN = "seat_unknown";
    private static final String CONST_SEAT_ROW_1_LEFT = "seat_row_1_left";
    private static final String CONST_SEAT_ROW_1_RIGHT = "seat_row_1_right";
    private static final String CONST_SEAT_ROW_1_CENTER = "seat_row_1_center";
    private static final String CONST_SEAT_ROW_2_LEFT = "seat_row_2_left";
    private static final String CONST_SEAT_ROW_2_RIGHT = "seat_row_2_right";
    private static final String CONST_SEAT_ROW_2_CENTER = "seat_row_2_center";
    private static final String CONST_SEAT_ROW_3_LEFT = "seat_row_3_left";
    private static final String CONST_SEAT_ROW_3_RIGHT = "seat_row_3_right";
    private static final String CONST_SEAT_ROW_3_CENTER = "seat_row_3_center";

    private static final String CONST_DOOR_ROW_1_LEFT = "door_row_1_left";
    private static final String CONST_DOOR_ROW_1_RIGHT = "door_row_1_right";
    private static final String CONST_DOOR_ROW_2_LEFT = "door_row_2_left";
    private static final String CONST_DOOR_ROW_2_RIGHT = "door_row_2_right";
    private static final String CONST_DOOR_ROW_3_LEFT = "door_row_3_left";
    private static final String CONST_DOOR_ROW_3_RIGHT = "door_row_3_right";
    private static final String CONST_DOOR_HOOD = "door_hood";
    private static final String CONST_DOOR_REAR = "door_rear";

    // Maps seat zone tokens to physical area IDs
    private static final Map<String, Integer> sSeatAreaMapping = Map.ofEntries(
            Map.entry(CONST_SEAT_UNKNOWN, VehicleAreaSeat.SEAT_UNKNOWN),
            Map.entry(ZONE_REAR_LEFT, VehicleAreaSeat.SEAT_ROW_2_LEFT),
            Map.entry(ZONE_ROW2_LEFT, VehicleAreaSeat.SEAT_ROW_2_LEFT),
            Map.entry(CONST_SEAT_ROW_2_LEFT, VehicleAreaSeat.SEAT_ROW_2_LEFT),
            Map.entry(ZONE_REAR_RIGHT, VehicleAreaSeat.SEAT_ROW_2_RIGHT),
            Map.entry(ZONE_ROW2_RIGHT, VehicleAreaSeat.SEAT_ROW_2_RIGHT),
            Map.entry(CONST_SEAT_ROW_2_RIGHT, VehicleAreaSeat.SEAT_ROW_2_RIGHT),
            Map.entry(ZONE_ROW2_CENTER, VehicleAreaSeat.SEAT_ROW_2_CENTER),
            Map.entry(CONST_SEAT_ROW_2_CENTER, VehicleAreaSeat.SEAT_ROW_2_CENTER),
            Map.entry(ZONE_ROW3_LEFT, VehicleAreaSeat.SEAT_ROW_3_LEFT),
            Map.entry(CONST_SEAT_ROW_3_LEFT, VehicleAreaSeat.SEAT_ROW_3_LEFT),
            Map.entry(ZONE_ROW3_RIGHT, VehicleAreaSeat.SEAT_ROW_3_RIGHT),
            Map.entry(CONST_SEAT_ROW_3_RIGHT, VehicleAreaSeat.SEAT_ROW_3_RIGHT),
            Map.entry(ZONE_ROW3_CENTER, VehicleAreaSeat.SEAT_ROW_3_CENTER),
            Map.entry(CONST_SEAT_ROW_3_CENTER, VehicleAreaSeat.SEAT_ROW_3_CENTER),
            Map.entry(CONST_SEAT_ROW_1_LEFT, VehicleAreaSeat.SEAT_ROW_1_LEFT),
            Map.entry(CONST_SEAT_ROW_1_RIGHT, VehicleAreaSeat.SEAT_ROW_1_RIGHT),
            Map.entry(CONST_SEAT_ROW_1_CENTER, VehicleAreaSeat.SEAT_ROW_1_CENTER),
            Map.entry(ZONE_ROW1_LEFT, VehicleAreaSeat.SEAT_ROW_1_LEFT),
            Map.entry(ZONE_ROW1_RIGHT, VehicleAreaSeat.SEAT_ROW_1_RIGHT),
            Map.entry(ZONE_ROW1_CENTER, VehicleAreaSeat.SEAT_ROW_1_CENTER)
    );

    // Maps door zone tokens to physical area IDs
    private static final Map<String, Integer> sDoorAreaMapping = Map.ofEntries(
            Map.entry(ZONE_REAR_LEFT, VehicleAreaDoor.DOOR_ROW_2_LEFT),
            Map.entry(ZONE_ROW2_LEFT, VehicleAreaDoor.DOOR_ROW_2_LEFT),
            Map.entry(CONST_DOOR_ROW_2_LEFT, VehicleAreaDoor.DOOR_ROW_2_LEFT),
            Map.entry(ZONE_REAR_RIGHT, VehicleAreaDoor.DOOR_ROW_2_RIGHT),
            Map.entry(ZONE_ROW2_RIGHT, VehicleAreaDoor.DOOR_ROW_2_RIGHT),
            Map.entry(CONST_DOOR_ROW_2_RIGHT, VehicleAreaDoor.DOOR_ROW_2_RIGHT),
            Map.entry(ZONE_ROW3_LEFT, VehicleAreaDoor.DOOR_ROW_3_LEFT),
            Map.entry(CONST_DOOR_ROW_3_LEFT, VehicleAreaDoor.DOOR_ROW_3_LEFT),
            Map.entry(ZONE_ROW3_RIGHT, VehicleAreaDoor.DOOR_ROW_3_RIGHT),
            Map.entry(CONST_DOOR_ROW_3_RIGHT, VehicleAreaDoor.DOOR_ROW_3_RIGHT),
            Map.entry(ZONE_DOOR_HOOD, VehicleAreaDoor.DOOR_HOOD),
            Map.entry(CONST_DOOR_HOOD, VehicleAreaDoor.DOOR_HOOD),
            Map.entry(ZONE_DOOR_REAR, VehicleAreaDoor.DOOR_REAR),
            Map.entry(CONST_DOOR_REAR, VehicleAreaDoor.DOOR_REAR),
            Map.entry(CONST_DOOR_ROW_1_LEFT, VehicleAreaDoor.DOOR_ROW_1_LEFT),
            Map.entry(CONST_DOOR_ROW_1_RIGHT, VehicleAreaDoor.DOOR_ROW_1_RIGHT),
            Map.entry(ZONE_ROW1_LEFT, VehicleAreaDoor.DOOR_ROW_1_LEFT),
            Map.entry(ZONE_ROW1_RIGHT, VehicleAreaDoor.DOOR_ROW_1_RIGHT)
    );

    // Maps wheel zone tokens to physical area IDs
    private static final Map<String, Integer> sWheelAreaMapping = Map.ofEntries(
            Map.entry(ZONE_FRONT_LEFT, VehicleAreaWheel.WHEEL_LEFT_FRONT),
            Map.entry(ZONE_FRONT_RIGHT, VehicleAreaWheel.WHEEL_RIGHT_FRONT),
            Map.entry(ZONE_REAR_LEFT, VehicleAreaWheel.WHEEL_LEFT_REAR),
            Map.entry(ZONE_REAR_RIGHT, VehicleAreaWheel.WHEEL_RIGHT_REAR)
    );

    // Maps mirror zone tokens to physical area IDs
    private static final Map<String, Integer> sMirrorAreaMapping = Map.of(
            "mirror_left", VehicleAreaMirror.MIRROR_DRIVER_LEFT,
            "mirror_right", VehicleAreaMirror.MIRROR_DRIVER_RIGHT,
            "mirror_center", VehicleAreaMirror.MIRROR_DRIVER_CENTER
    );

    // Maps window zone tokens to physical area IDs
    private static final Map<String, Integer> sWindowAreaMapping = Map.ofEntries(
            Map.entry("window_row_1_left", VehicleAreaWindow.WINDOW_ROW_1_LEFT),
            Map.entry(ZONE_ROW1_LEFT, VehicleAreaWindow.WINDOW_ROW_1_LEFT),
            Map.entry("window_row_1_right", VehicleAreaWindow.WINDOW_ROW_1_RIGHT),
            Map.entry(ZONE_ROW1_RIGHT, VehicleAreaWindow.WINDOW_ROW_1_RIGHT),
            Map.entry("window_row_2_left", VehicleAreaWindow.WINDOW_ROW_2_LEFT),
            Map.entry(ZONE_ROW2_LEFT, VehicleAreaWindow.WINDOW_ROW_2_LEFT),
            Map.entry("window_row_2_right", VehicleAreaWindow.WINDOW_ROW_2_RIGHT),
            Map.entry(ZONE_ROW2_RIGHT, VehicleAreaWindow.WINDOW_ROW_2_RIGHT),
            Map.entry("window_row_3_left", VehicleAreaWindow.WINDOW_ROW_3_LEFT),
            Map.entry(ZONE_ROW3_LEFT, VehicleAreaWindow.WINDOW_ROW_3_LEFT),
            Map.entry("window_row_3_right", VehicleAreaWindow.WINDOW_ROW_3_RIGHT),
            Map.entry(ZONE_ROW3_RIGHT, VehicleAreaWindow.WINDOW_ROW_3_RIGHT),
            Map.entry("window_front_windshield", VehicleAreaWindow.WINDOW_FRONT_WINDSHIELD),
            Map.entry(ZONE_FRONT_WINDSHIELD, VehicleAreaWindow.WINDOW_FRONT_WINDSHIELD),
            Map.entry("window_rear_windshield", VehicleAreaWindow.WINDOW_REAR_WINDSHIELD),
            Map.entry(ZONE_REAR_WINDSHIELD, VehicleAreaWindow.WINDOW_REAR_WINDSHIELD)
    );

    private static final Map<String, PropertyInfo> sMapping = Map.ofEntries(
            // CAR_ENERGY
            Map.entry("car.vhal.ev_battery_instantaneous_charge_rate",
                    new PropertyInfo(VehiclePropertyIds.EV_BATTERY_INSTANTANEOUS_CHARGE_RATE)),
            Map.entry("car.vhal.ev_battery_level",
                    new PropertyInfo(VehiclePropertyIds.EV_BATTERY_LEVEL)),
            Map.entry("car.vhal.fuel_level",
                    new PropertyInfo(VehiclePropertyIds.FUEL_LEVEL)),
            Map.entry("car.vhal.fuel_level_low",
                    new PropertyInfo(VehiclePropertyIds.FUEL_LEVEL_LOW)),
            Map.entry("car.vhal.range_remaining",
                    new PropertyInfo(VehiclePropertyIds.RANGE_REMAINING)),

            // CAR_ENERGY_PORTS
            Map.entry("car.vhal.ev_charge_port_connected",
                    new PropertyInfo(VehiclePropertyIds.EV_CHARGE_PORT_CONNECTED)),
            Map.entry("car.vhal.ev_charge_port_open",
                    new PropertyInfo(VehiclePropertyIds.EV_CHARGE_PORT_OPEN)),
            Map.entry("car.vhal.fuel_door_open",
                    new PropertyInfo(VehiclePropertyIds.FUEL_DOOR_OPEN)),

            // CAR_EXTERIOR_ENVIRONMENT
            Map.entry("car.vhal.outside_temperature",
                    new PropertyInfo(VehiclePropertyIds.ENV_OUTSIDE_TEMPERATURE)),
            Map.entry("car.vhal.night_mode",
                    new PropertyInfo(VehiclePropertyIds.NIGHT_MODE)),


            // CAR_POWERTRAIN
            Map.entry("car.vhal.current_gear",
                    new PropertyInfo(VehiclePropertyIds.CURRENT_GEAR)),
            Map.entry("car.vhal.gear_selection",
                    new PropertyInfo(VehiclePropertyIds.GEAR_SELECTION)),
            Map.entry("car.vhal.ignition_state",
                    new PropertyInfo(VehiclePropertyIds.IGNITION_STATE)),
            Map.entry("car.vhal.parking_brake_on",
                    new PropertyInfo(VehiclePropertyIds.PARKING_BRAKE_ON)),

            // CAR_SPEED
            Map.entry("car.vhal.speed",
                    new PropertyInfo(VehiclePropertyIds.PERF_VEHICLE_SPEED)),
            Map.entry("car.vhal.speed_display",
                    new PropertyInfo(VehiclePropertyIds.PERF_VEHICLE_SPEED_DISPLAY)),

            // CONTROL_CAR_CLIMATE
            Map.entry("car.vhal.hvac_auto_on",
                    new PropertyInfo(VehiclePropertyIds.HVAC_AUTO_ON)),
            Map.entry("car.vhal.hvac_auto_recirc_on",
                    new PropertyInfo(VehiclePropertyIds.HVAC_AUTO_RECIRC_ON)),
            Map.entry("car.vhal.hvac_defroster",
                    new PropertyInfo(VehiclePropertyIds.HVAC_DEFROSTER)),
            Map.entry("car.vhal.hvac_dual_on",
                    new PropertyInfo(VehiclePropertyIds.HVAC_DUAL_ON)),
            Map.entry("car.vhal.hvac_fan_direction",
                    new PropertyInfo(VehiclePropertyIds.HVAC_FAN_DIRECTION)),
            Map.entry("car.vhal.hvac_fan_speed",
                    new PropertyInfo(VehiclePropertyIds.HVAC_FAN_SPEED)),
            Map.entry("car.vhal.hvac_max_ac_on",
                    new PropertyInfo(VehiclePropertyIds.HVAC_MAX_AC_ON)),
            Map.entry("car.vhal.hvac_max_defrost_on",
                    new PropertyInfo(VehiclePropertyIds.HVAC_MAX_DEFROST_ON)),
            Map.entry("car.vhal.hvac_power_on",
                    new PropertyInfo(VehiclePropertyIds.HVAC_POWER_ON)),
            Map.entry("car.vhal.hvac_ac_on",
                    new PropertyInfo(VehiclePropertyIds.HVAC_AC_ON)),
            Map.entry("car.vhal.hvac_recirc_on",
                    new PropertyInfo(VehiclePropertyIds.HVAC_RECIRC_ON)),
            Map.entry("car.vhal.hvac_seat_temperature",
                    new PropertyInfo(VehiclePropertyIds.HVAC_SEAT_TEMPERATURE)),
            Map.entry("car.vhal.hvac_seat_ventilation",
                    new PropertyInfo(VehiclePropertyIds.HVAC_SEAT_VENTILATION)),
            Map.entry("car.vhal.hvac_steering_wheel_heat",
                    new PropertyInfo(VehiclePropertyIds.HVAC_STEERING_WHEEL_HEAT)),
            Map.entry("car.vhal.hvac_temperature_current",
                    new PropertyInfo(VehiclePropertyIds.HVAC_TEMPERATURE_CURRENT)),
            Map.entry("car.vhal.hvac_temperature_display_units",
                    new PropertyInfo(VehiclePropertyIds.HVAC_TEMPERATURE_DISPLAY_UNITS)),
            Map.entry("car.vhal.hvac_temperature_set",
                    new PropertyInfo(VehiclePropertyIds.HVAC_TEMPERATURE_SET)),

            // CONTROL_CAR_DOORS
            Map.entry("car.vhal.door_lock",
                    new PropertyInfo(VehiclePropertyIds.DOOR_LOCK)),
            Map.entry("car.vhal.door_pos",
                    new PropertyInfo(VehiclePropertyIds.DOOR_POS)),

            // CONTROL_CAR_WINDOWS
            Map.entry("car.vhal.window_lock",
                    new PropertyInfo(VehiclePropertyIds.WINDOW_LOCK)),
            Map.entry("car.vhal.window_pos",
                    new PropertyInfo(VehiclePropertyIds.WINDOW_POS)),

            // READ_DISPLAY_UNITS
            Map.entry("car.vhal.fuel_volume_display_units",
                    new PropertyInfo(VehiclePropertyIds.FUEL_VOLUME_DISPLAY_UNITS)),
            Map.entry("car.vhal.tire_pressure_display_units",
                    new PropertyInfo(VehiclePropertyIds.TIRE_PRESSURE_DISPLAY_UNITS)),
            Map.entry("car.vhal.ev_battery_display_units",
                    new PropertyInfo(VehiclePropertyIds.EV_BATTERY_DISPLAY_UNITS)),
            Map.entry("car.vhal.distance_display_units",
                    new PropertyInfo(VehiclePropertyIds.DISTANCE_DISPLAY_UNITS)),
            Map.entry("car.vhal.fuel_consumption_units_distance_over_volume",
                    new PropertyInfo(
                            VehiclePropertyIds.FUEL_CONSUMPTION_UNITS_DISTANCE_OVER_VOLUME)),
            Map.entry("car.vhal.vehicle_speed_display_units",
                    new PropertyInfo(VehiclePropertyIds.VEHICLE_SPEED_DISPLAY_UNITS)),

            // READ_CAR_STEERING
            Map.entry("car.vhal.perf_steering_angle",
                    new PropertyInfo(VehiclePropertyIds.PERF_STEERING_ANGLE)),

            // ADAS
            Map.entry("car.vhal.cruise_control_enabled",
                    new PropertyInfo(VehiclePropertyIds.CRUISE_CONTROL_ENABLED)),

            // Android 13+ / CAR_ENERGY
            Map.entry("car.vhal.ev_charge_current_draw_limit",
                    new PropertyInfo(VehiclePropertyIds.EV_CHARGE_CURRENT_DRAW_LIMIT)),
            Map.entry("car.vhal.ev_charge_percent_limit",
                    new PropertyInfo(VehiclePropertyIds.EV_CHARGE_PERCENT_LIMIT)),
            Map.entry("car.vhal.ev_charge_state",
                    new PropertyInfo(VehiclePropertyIds.EV_CHARGE_STATE)),
            Map.entry("car.vhal.ev_charge_switch",
                    new PropertyInfo(VehiclePropertyIds.EV_CHARGE_SWITCH)),
            Map.entry("car.vhal.ev_charge_time_remaining",
                    new PropertyInfo(VehiclePropertyIds.EV_CHARGE_TIME_REMAINING)),
            Map.entry("car.vhal.ev_regenerative_braking_state",
                    new PropertyInfo(VehiclePropertyIds.EV_REGENERATIVE_BRAKING_STATE)),

            // Android 14+
            Map.entry("car.vhal.perf_odometer",
                    new PropertyInfo(VehiclePropertyIds.PERF_ODOMETER)),

            Map.entry("car.vhal.seat_occupancy",
                    new PropertyInfo(VehiclePropertyIds.SEAT_OCCUPANCY)),
            Map.entry("car.vhal.headlights_state",
                    new PropertyInfo(VehiclePropertyIds.HEADLIGHTS_STATE)),
            Map.entry("car.vhal.tire_pressure",
                    new PropertyInfo(VehiclePropertyIds.TIRE_PRESSURE)),

            // Android 15+
            Map.entry("car.vhal.windshield_wipers_state",
                    new PropertyInfo(VehiclePropertyIds.WINDSHIELD_WIPERS_STATE)),
            Map.entry("car.vhal.high_beam_lights_state",
                    new PropertyInfo(VehiclePropertyIds.HIGH_BEAM_LIGHTS_STATE)),
            Map.entry("car.vhal.front_fog_lights_state",
                    new PropertyInfo(VehiclePropertyIds.FRONT_FOG_LIGHTS_STATE)),
            Map.entry("car.vhal.rear_fog_lights_state",
                    new PropertyInfo(VehiclePropertyIds.REAR_FOG_LIGHTS_STATE)),
            Map.entry("car.vhal.fog_lights_state",
                    new PropertyInfo(VehiclePropertyIds.FOG_LIGHTS_STATE)),

            // --- SEMANTIC ARRAY SPLITTING ---


            // WHEEL_TICK (Index-based)
            Map.entry("car.vhal.wheel_tick.reset_count",
                    PropertyInfo.withArrayIndex(VehiclePropertyIds.WHEEL_TICK, 0)),
            Map.entry("car.vhal.wheel_tick.front_left",
                    PropertyInfo.withArrayIndex(VehiclePropertyIds.WHEEL_TICK, 1)),
            Map.entry("car.vhal.wheel_tick.front_right",
                    PropertyInfo.withArrayIndex(VehiclePropertyIds.WHEEL_TICK, 2)),
            Map.entry("car.vhal.wheel_tick.rear_right",
                    PropertyInfo.withArrayIndex(VehiclePropertyIds.WHEEL_TICK, 3)),
            Map.entry("car.vhal.wheel_tick.rear_left",
                    PropertyInfo.withArrayIndex(VehiclePropertyIds.WHEEL_TICK, 4))
    );

    private static final Map<String, PropertyInfo> sTestMapping = new HashMap<>();

    static boolean containsMapping(String varName) {
        return sTestMapping.containsKey(varName) || sMapping.containsKey(varName);
    }

    static Iterable<String> getMappingKeys() {
        if (sTestMapping.isEmpty()) {
            return sMapping.keySet();
        }
        Set<String> keys = new HashSet<>(sMapping.keySet());
        keys.addAll(sTestMapping.keySet());
        return keys;
    }

    static PropertyInfo getMapping(String varName) {
        PropertyInfo info = sTestMapping.get(varName);
        if (info != null) {
            return info;
        }
        return sMapping.get(varName);
    }

    /**
     * Adds a temporary mapping override for testing.
     */
    @VisibleForTesting
    @Hide
    public static void addTestMapping(String varName, PropertyInfo info) {
        sTestMapping.put(varName, info);
    }

    /**
     * Clears all temporary test mapping overrides.
     */
    @VisibleForTesting
    @Hide
    public static void clearTestMappings() {
        sTestMapping.clear();
    }

    static int resolveAreaId(int areaType, String zone, int driverSeatId,
            int passengerSeatId) {
        if (areaType == VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL) {
            if (zone == null || zone.isEmpty() || zone.equalsIgnoreCase(ZONE_GLOBAL)) {
                return 0;
            }
            return -1;
        }

        boolean isUnzoned = (zone == null || zone.isEmpty()
                || zone.equalsIgnoreCase(ZONE_GLOBAL));

        String normalized;
        if (isUnzoned) {
            if (areaType == VehicleAreaType.VEHICLE_AREA_TYPE_SEAT
                    || areaType == VehicleAreaType.VEHICLE_AREA_TYPE_DOOR) {
                normalized = ZONE_DRIVER;
            } else {
                return -1;
            }
        } else {
            normalized = zone.toLowerCase(Locale.ROOT);
        }

        switch (areaType) {
            case VehicleAreaType.VEHICLE_AREA_TYPE_SEAT -> {
                return resolveSeatAreaId(normalized, driverSeatId, passengerSeatId);
            }
            case VehicleAreaType.VEHICLE_AREA_TYPE_WHEEL -> {
                return resolveWheelAreaId(normalized);
            }
            case VehicleAreaType.VEHICLE_AREA_TYPE_DOOR -> {
                return resolveDoorAreaId(normalized, driverSeatId, passengerSeatId);
            }
            case VehicleAreaType.VEHICLE_AREA_TYPE_MIRROR -> {
                return resolveMirrorAreaId(normalized);
            }
            case VehicleAreaType.VEHICLE_AREA_TYPE_WINDOW -> {
                return resolveWindowAreaId(normalized);
            }
            default -> {
                return -1;
            }
        }
    }

    private static int resolveSeatAreaId(String normalized, int driverSeatId,
            int passengerSeatId) {
        if (normalized.equals(ZONE_DRIVER)) {
            if (driverSeatId == -1) {
                Log.w(TAG, "Driver VHAL zone requested, but vehicle layout is UNDEFINED. "
                        + "Rejecting token.");
                return -1;
            }
            return driverSeatId;
        }
        if (normalized.equals(ZONE_PASSENGER)) {
            if (passengerSeatId == -1) {
                Log.w(TAG, "Passenger VHAL zone requested, but vehicle layout is UNDEFINED. "
                        + "Rejecting token.");
                return -1;
            }
            return passengerSeatId;
        }
        return sSeatAreaMapping.getOrDefault(normalized, -1);
    }

    private static int resolveDoorAreaId(String normalized, int driverSeatId,
            int passengerSeatId) {
        if (normalized.equals(ZONE_DRIVER)) {
            if (driverSeatId == -1) {
                Log.w(TAG, "Driver VHAL zone requested, but vehicle layout is UNDEFINED. "
                        + "Rejecting token.");
                return -1;
            }
            return (driverSeatId == VehicleAreaSeat.SEAT_ROW_1_RIGHT)
                    ? VehicleAreaDoor.DOOR_ROW_1_RIGHT : VehicleAreaDoor.DOOR_ROW_1_LEFT;
        }
        if (normalized.equals(ZONE_PASSENGER)) {
            if (passengerSeatId == -1) {
                Log.w(TAG, "Passenger VHAL zone requested, but vehicle layout is UNDEFINED. "
                        + "Rejecting token.");
                return -1;
            }
            return (passengerSeatId == VehicleAreaSeat.SEAT_ROW_1_RIGHT)
                    ? VehicleAreaDoor.DOOR_ROW_1_RIGHT : VehicleAreaDoor.DOOR_ROW_1_LEFT;
        }
        return sDoorAreaMapping.getOrDefault(normalized, -1);
    }

    private static int resolveWheelAreaId(String normalized) {
        return sWheelAreaMapping.getOrDefault(normalized, -1);
    }

    private static int resolveMirrorAreaId(String normalized) {
        return sMirrorAreaMapping.getOrDefault(normalized, -1);
    }

    private static int resolveWindowAreaId(String normalized) {
        return sWindowAreaMapping.getOrDefault(normalized, -1);
    }
}
