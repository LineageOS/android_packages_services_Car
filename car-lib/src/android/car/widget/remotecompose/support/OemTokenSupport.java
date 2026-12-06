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
import android.annotation.NonNull;
import android.car.builtin.os.BuildHelper;
import android.car.builtin.remotecompose.CarRemoteComposeDocumentBridge;
import android.car.builtin.remotecompose.CarRemoteComposeDocumentLifecycleListener;
import android.content.Context;
import android.content.res.Resources;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Log;
import android.util.TypedValue;

import java.util.Map;
import java.util.Set;

/**
 * Extension to bridge OEM Design Tokens to RemoteCompose from the current theme.
 * This class maps standard system variables to car-specific OEM attributes using
 * an explicit hardcoded mapping for colors and programmatic naming for shapes.
 */
@Hide
public final class OemTokenSupport implements CarRemoteComposeDocumentLifecycleListener {
    private static final String TAG = "OEMTokenSupport";
    private static final boolean DEBUG = BuildHelper.isDebuggableBuild()
            || BuildHelper.isEngBuild();

    private static final Map<String, String> COLOR_MAPPINGS = new ArrayMap<>();
    private static final Map<String, String> SHAPE_MAPPINGS = new ArrayMap<>();

    static {


        // Color Mappings (206 explicit entries)
        COLOR_MAPPINGS.put("color.system_primary_dark", "oemColorPrimary");
        COLOR_MAPPINGS.put("color.system_primary_light", "oemColorPrimary");
        COLOR_MAPPINGS.put("color.system_primary_fixed", "oemColorPrimary");
        COLOR_MAPPINGS.put("color.system_primary_fixed_dim", "oemColorPrimary");
        COLOR_MAPPINGS.put("color.system_primary_container_dark", "oemColorPrimaryContainer");
        COLOR_MAPPINGS.put("color.system_primary_container_light", "oemColorPrimaryContainer");
        COLOR_MAPPINGS.put("color.system_on_primary_dark", "oemColorOnPrimary");
        COLOR_MAPPINGS.put("color.system_on_primary_light", "oemColorOnPrimary");
        COLOR_MAPPINGS.put("color.system_on_primary_fixed", "oemColorOnPrimary");
        COLOR_MAPPINGS.put("color.system_on_primary_fixed_variant", "oemColorOnPrimary");
        COLOR_MAPPINGS.put("color.system_on_primary_container_dark", "oemColorOnPrimaryContainer");
        COLOR_MAPPINGS.put("color.system_on_primary_container_light", "oemColorOnPrimaryContainer");
        COLOR_MAPPINGS.put("color.system_secondary_dark", "oemColorSecondary");
        COLOR_MAPPINGS.put("color.system_secondary_light", "oemColorSecondary");
        COLOR_MAPPINGS.put("color.system_secondary_fixed", "oemColorSecondary");
        COLOR_MAPPINGS.put("color.system_secondary_fixed_dim", "oemColorSecondary");
        COLOR_MAPPINGS.put("color.system_secondary_container_dark", "oemColorSecondaryContainer");
        COLOR_MAPPINGS.put("color.system_secondary_container_light", "oemColorSecondaryContainer");
        COLOR_MAPPINGS.put("color.system_on_secondary_dark", "oemColorOnSecondary");
        COLOR_MAPPINGS.put("color.system_on_secondary_light", "oemColorOnSecondary");
        COLOR_MAPPINGS.put("color.system_on_secondary_fixed", "oemColorOnSecondary");
        COLOR_MAPPINGS.put(
                "color.system_on_secondary_fixed_variant",
                "oemColorOnSecondary");
        COLOR_MAPPINGS.put(
                "color.system_on_secondary_container_dark",
                "oemColorOnSecondaryContainer");
        COLOR_MAPPINGS.put(
                "color.system_on_secondary_container_light",
                "oemColorOnSecondaryContainer");
        COLOR_MAPPINGS.put("color.system_tertiary_dark", "oemColorTertiary");
        COLOR_MAPPINGS.put("color.system_tertiary_light", "oemColorTertiary");
        COLOR_MAPPINGS.put("color.system_tertiary_fixed", "oemColorTertiary");
        COLOR_MAPPINGS.put("color.system_tertiary_fixed_dim", "oemColorTertiary");
        COLOR_MAPPINGS.put("color.system_tertiary_container_dark", "oemColorTertiaryContainer");
        COLOR_MAPPINGS.put("color.system_tertiary_container_light", "oemColorTertiaryContainer");
        COLOR_MAPPINGS.put("color.system_on_tertiary_dark", "oemColorOnTertiary");
        COLOR_MAPPINGS.put("color.system_on_tertiary_light", "oemColorOnTertiary");
        COLOR_MAPPINGS.put("color.system_on_tertiary_fixed", "oemColorOnTertiary");
        COLOR_MAPPINGS.put(
                "color.system_on_tertiary_fixed_variant",
                "oemColorOnTertiary");
        COLOR_MAPPINGS.put(
                "color.system_on_tertiary_container_dark",
                "oemColorOnTertiaryContainer");
        COLOR_MAPPINGS.put(
                "color.system_on_tertiary_container_light",
                "oemColorOnTertiaryContainer");
        COLOR_MAPPINGS.put("color.system_error_dark", "oemColorError");
        COLOR_MAPPINGS.put("color.system_error_light", "oemColorError");
        COLOR_MAPPINGS.put("color.system_error_fixed", "oemColorError");
        COLOR_MAPPINGS.put("color.system_error_container_dark", "oemColorErrorContainer");
        COLOR_MAPPINGS.put("color.system_error_container_light", "oemColorErrorContainer");
        COLOR_MAPPINGS.put("color.system_on_error_dark", "oemColorOnError");
        COLOR_MAPPINGS.put("color.system_on_error_light", "oemColorOnError");
        COLOR_MAPPINGS.put("color.system_on_error_container_dark", "oemColorOnErrorContainer");
        COLOR_MAPPINGS.put("color.system_on_error_container_light", "oemColorOnErrorContainer");
        COLOR_MAPPINGS.put("color.system_surface_dark", "oemColorSurface");
        COLOR_MAPPINGS.put("color.system_surface_light", "oemColorSurface");
        COLOR_MAPPINGS.put("color.system_surface_bright_dark", "oemColorSurfaceBright");
        COLOR_MAPPINGS.put("color.system_surface_bright_light", "oemColorSurfaceBright");
        COLOR_MAPPINGS.put("color.system_surface_dim_dark", "oemColorSurfaceDim");
        COLOR_MAPPINGS.put("color.system_surface_dim_light", "oemColorSurfaceDim");
        COLOR_MAPPINGS.put("color.system_surface_variant_dark", "oemColorSurfaceVariant");
        COLOR_MAPPINGS.put("color.system_surface_variant_light", "oemColorSurfaceVariant");
        COLOR_MAPPINGS.put("color.system_surface_container_dark", "oemColorSurfaceContainer");
        COLOR_MAPPINGS.put(
                "color.system_surface_container_light",
                "oemColorSurfaceContainer");
        COLOR_MAPPINGS.put(
                "color.system_surface_container_low_dark",
                "oemColorSurfaceContainerLow");
        COLOR_MAPPINGS.put(
                "color.system_surface_container_low_light",
                "oemColorSurfaceContainerLow");
        COLOR_MAPPINGS.put(
                "color.system_surface_container_lowest_dark",
                "oemColorSurfaceContainerLowest");
        COLOR_MAPPINGS.put(
                "color.system_surface_container_lowest_light",
                "oemColorSurfaceContainerLowest");
        COLOR_MAPPINGS.put(
                "color.system_surface_container_high_dark",
                "oemColorSurfaceContainerHigh");
        COLOR_MAPPINGS.put(
                "color.system_surface_container_high_light",
                "oemColorSurfaceContainerHigh");
        COLOR_MAPPINGS.put(
                "color.system_surface_container_highest_dark",
                "oemColorSurfaceContainerHighest");
        COLOR_MAPPINGS.put(
                "color.system_surface_container_highest_light",
                "oemColorSurfaceContainerHighest");
        COLOR_MAPPINGS.put("color.system_background_dark", "oemColorSurface");
        COLOR_MAPPINGS.put("color.system_background_light", "oemColorSurface");
        COLOR_MAPPINGS.put("color.system_on_surface_dark", "oemColorOnSurface");
        COLOR_MAPPINGS.put("color.system_on_surface_light", "oemColorOnSurface");
        COLOR_MAPPINGS.put("color.system_on_surface_variant_dark", "oemColorOnSurfaceVariant");
        COLOR_MAPPINGS.put("color.system_on_surface_variant_light", "oemColorOnSurfaceVariant");
        COLOR_MAPPINGS.put("color.system_on_background_dark", "oemColorOnSurface");
        COLOR_MAPPINGS.put("color.system_on_background_light", "oemColorOnSurface");
        COLOR_MAPPINGS.put("color.system_outline_dark", "oemColorOutline");
        COLOR_MAPPINGS.put("color.system_outline_light", "oemColorOutline");
        COLOR_MAPPINGS.put("color.system_outline_variant_dark", "oemColorOutlineVariant");
        COLOR_MAPPINGS.put("color.system_outline_variant_light", "oemColorOutlineVariant");
        COLOR_MAPPINGS.put("color.system_control_activated_dark", "oemColorPrimary");
        COLOR_MAPPINGS.put("color.system_control_activated_light", "oemColorPrimary");
        COLOR_MAPPINGS.put("color.system_control_highlight_dark", "oemColorPrimary");
        COLOR_MAPPINGS.put("color.system_control_highlight_light", "oemColorPrimary");
        COLOR_MAPPINGS.put("color.system_control_normal_dark", "oemColorOutline");
        COLOR_MAPPINGS.put("color.system_control_normal_light", "oemColorOutline");
        COLOR_MAPPINGS.put("color.system_surface_disabled", "oemColorSurface");
        COLOR_MAPPINGS.put("color.system_on_surface_disabled", "oemColorOnSurface");
        COLOR_MAPPINGS.put("color.system_outline_disabled", "oemColorOutline");
        COLOR_MAPPINGS.put("color.system_accent1_0", "oemColorPrimaryPalette100");
        COLOR_MAPPINGS.put("color.system_accent1_10", "oemColorPrimaryPalette99");
        COLOR_MAPPINGS.put("color.system_accent1_50", "oemColorPrimaryPalette95");
        COLOR_MAPPINGS.put("color.system_accent1_100", "oemColorPrimaryPalette90");
        COLOR_MAPPINGS.put("color.system_accent1_200", "oemColorPrimaryPalette80");
        COLOR_MAPPINGS.put("color.system_accent1_300", "oemColorPrimaryPalette70");
        COLOR_MAPPINGS.put("color.system_accent1_400", "oemColorPrimaryPalette60");
        COLOR_MAPPINGS.put("color.system_accent1_500", "oemColorPrimaryPalette50");
        COLOR_MAPPINGS.put("color.system_accent1_600", "oemColorPrimaryPalette40");
        COLOR_MAPPINGS.put("color.system_accent1_700", "oemColorPrimaryPalette30");
        COLOR_MAPPINGS.put("color.system_accent1_800", "oemColorPrimaryPalette20");
        COLOR_MAPPINGS.put("color.system_accent1_900", "oemColorPrimaryPalette10");
        COLOR_MAPPINGS.put("color.system_accent1_1000", "oemColorPrimaryPalette0");
        COLOR_MAPPINGS.put("color.system_accent2_0", "oemColorSecondaryPalette100");
        COLOR_MAPPINGS.put("color.system_accent2_10", "oemColorSecondaryPalette99");
        COLOR_MAPPINGS.put("color.system_accent2_50", "oemColorSecondaryPalette95");
        COLOR_MAPPINGS.put("color.system_accent2_100", "oemColorSecondaryPalette90");
        COLOR_MAPPINGS.put("color.system_accent2_200", "oemColorSecondaryPalette80");
        COLOR_MAPPINGS.put("color.system_accent2_300", "oemColorSecondaryPalette70");
        COLOR_MAPPINGS.put("color.system_accent2_400", "oemColorSecondaryPalette60");
        COLOR_MAPPINGS.put("color.system_accent2_500", "oemColorSecondaryPalette50");
        COLOR_MAPPINGS.put("color.system_accent2_600", "oemColorSecondaryPalette40");
        COLOR_MAPPINGS.put("color.system_accent2_700", "oemColorSecondaryPalette30");
        COLOR_MAPPINGS.put("color.system_accent2_800", "oemColorSecondaryPalette20");
        COLOR_MAPPINGS.put("color.system_accent2_900", "oemColorSecondaryPalette10");
        COLOR_MAPPINGS.put("color.system_accent2_1000", "oemColorSecondaryPalette0");
        COLOR_MAPPINGS.put("color.system_accent3_0", "oemColorTertiaryPalette100");
        COLOR_MAPPINGS.put("color.system_accent3_10", "oemColorTertiaryPalette99");
        COLOR_MAPPINGS.put("color.system_accent3_50", "oemColorTertiaryPalette95");
        COLOR_MAPPINGS.put("color.system_accent3_100", "oemColorTertiaryPalette90");
        COLOR_MAPPINGS.put("color.system_accent3_200", "oemColorTertiaryPalette80");
        COLOR_MAPPINGS.put("color.system_accent3_300", "oemColorTertiaryPalette70");
        COLOR_MAPPINGS.put("color.system_accent3_400", "oemColorTertiaryPalette60");
        COLOR_MAPPINGS.put("color.system_accent3_500", "oemColorTertiaryPalette50");
        COLOR_MAPPINGS.put("color.system_accent3_600", "oemColorTertiaryPalette40");
        COLOR_MAPPINGS.put("color.system_accent3_700", "oemColorTertiaryPalette30");
        COLOR_MAPPINGS.put("color.system_accent3_800", "oemColorTertiaryPalette20");
        COLOR_MAPPINGS.put("color.system_accent3_900", "oemColorTertiaryPalette10");
        COLOR_MAPPINGS.put("color.system_accent3_1000", "oemColorTertiaryPalette0");
        COLOR_MAPPINGS.put("color.system_neutral1_0", "oemColorNeutralPalette100");
        COLOR_MAPPINGS.put("color.system_neutral1_10", "oemColorNeutralPalette99");
        COLOR_MAPPINGS.put("color.system_neutral1_50", "oemColorNeutralPalette95");
        COLOR_MAPPINGS.put("color.system_neutral1_100", "oemColorNeutralPalette90");
        COLOR_MAPPINGS.put("color.system_neutral1_200", "oemColorNeutralPalette80");
        COLOR_MAPPINGS.put("color.system_neutral1_300", "oemColorNeutralPalette70");
        COLOR_MAPPINGS.put("color.system_neutral1_400", "oemColorNeutralPalette60");
        COLOR_MAPPINGS.put("color.system_neutral1_500", "oemColorNeutralPalette50");
        COLOR_MAPPINGS.put("color.system_neutral1_600", "oemColorNeutralPalette40");
        COLOR_MAPPINGS.put("color.system_neutral1_700", "oemColorNeutralPalette30");
        COLOR_MAPPINGS.put("color.system_neutral1_800", "oemColorNeutralPalette20");
        COLOR_MAPPINGS.put("color.system_neutral1_900", "oemColorNeutralPalette10");
        COLOR_MAPPINGS.put("color.system_neutral1_1000", "oemColorNeutralPalette0");
        COLOR_MAPPINGS.put("color.system_neutral2_0", "oemColorNeutralVariantPalette100");
        COLOR_MAPPINGS.put("color.system_neutral2_10", "oemColorNeutralVariantPalette99");
        COLOR_MAPPINGS.put("color.system_neutral2_50", "oemColorNeutralVariantPalette95");
        COLOR_MAPPINGS.put("color.system_neutral2_100", "oemColorNeutralVariantPalette90");
        COLOR_MAPPINGS.put("color.system_neutral2_200", "oemColorNeutralVariantPalette80");
        COLOR_MAPPINGS.put("color.system_neutral2_300", "oemColorNeutralVariantPalette70");
        COLOR_MAPPINGS.put("color.system_neutral2_400", "oemColorNeutralVariantPalette60");
        COLOR_MAPPINGS.put("color.system_neutral2_500", "oemColorNeutralVariantPalette50");
        COLOR_MAPPINGS.put("color.system_neutral2_600", "oemColorNeutralVariantPalette40");
        COLOR_MAPPINGS.put("color.system_neutral2_700", "oemColorNeutralVariantPalette30");
        COLOR_MAPPINGS.put("color.system_neutral2_800", "oemColorNeutralVariantPalette20");
        COLOR_MAPPINGS.put("color.system_neutral2_900", "oemColorNeutralVariantPalette10");
        COLOR_MAPPINGS.put("color.system_neutral2_1000", "oemColorNeutralVariantPalette0");
        COLOR_MAPPINGS.put("color.car.primary", "oemColorPrimary");
        COLOR_MAPPINGS.put("color.car.on_primary", "oemColorOnPrimary");
        COLOR_MAPPINGS.put("color.car.primary_container", "oemColorPrimaryContainer");
        COLOR_MAPPINGS.put("color.car.on_primary_container", "oemColorOnPrimaryContainer");
        COLOR_MAPPINGS.put("color.car.secondary", "oemColorSecondary");
        COLOR_MAPPINGS.put("color.car.on_secondary", "oemColorOnSecondary");
        COLOR_MAPPINGS.put("color.car.secondary_container", "oemColorSecondaryContainer");
        COLOR_MAPPINGS.put("color.car.on_secondary_container", "oemColorOnSecondaryContainer");
        COLOR_MAPPINGS.put("color.car.tertiary", "oemColorTertiary");
        COLOR_MAPPINGS.put("color.car.on_tertiary", "oemColorOnTertiary");
        COLOR_MAPPINGS.put("color.car.tertiary_container", "oemColorTertiaryContainer");
        COLOR_MAPPINGS.put("color.car.on_tertiary_container", "oemColorOnTertiaryContainer");
        COLOR_MAPPINGS.put("color.car.error", "oemColorError");
        COLOR_MAPPINGS.put("color.car.on_error", "oemColorOnError");
        COLOR_MAPPINGS.put("color.car.error_container", "oemColorErrorContainer");
        COLOR_MAPPINGS.put("color.car.on_error_container", "oemColorOnErrorContainer");
        COLOR_MAPPINGS.put("color.car.surface", "oemColorSurface");
        COLOR_MAPPINGS.put("color.car.on_surface", "oemColorOnSurface");
        COLOR_MAPPINGS.put("color.car.surface_variant", "oemColorSurfaceVariant");
        COLOR_MAPPINGS.put("color.car.on_surface_variant", "oemColorOnSurfaceVariant");
        COLOR_MAPPINGS.put("color.car.surface_inverse", "oemColorSurfaceInverse");
        COLOR_MAPPINGS.put("color.car.on_surface_inverse", "oemColorOnSurfaceInverse");
        COLOR_MAPPINGS.put("color.car.primary_inverse", "oemColorPrimaryInverse");
        COLOR_MAPPINGS.put("color.car.outline", "oemColorOutline");
        COLOR_MAPPINGS.put("color.car.scrim", "oemColorScrim");
        COLOR_MAPPINGS.put("color.car.outline_variant", "oemColorOutlineVariant");
        COLOR_MAPPINGS.put("color.car.surface_tint", "oemColorSurfaceTint");
        COLOR_MAPPINGS.put("color.car.surface_dim", "oemColorSurfaceDim");
        COLOR_MAPPINGS.put("color.car.surface_bright", "oemColorSurfaceBright");
        COLOR_MAPPINGS.put("color.car.surface_container", "oemColorSurfaceContainer");
        COLOR_MAPPINGS.put("color.car.surface_container_low", "oemColorSurfaceContainerLow");
        COLOR_MAPPINGS.put("color.car.surface_container_lowest", "oemColorSurfaceContainerLowest");
        COLOR_MAPPINGS.put("color.car.surface_container_high", "oemColorSurfaceContainerHigh");
        COLOR_MAPPINGS.put(
                "color.car.surface_container_highest",
                "oemColorSurfaceContainerHighest");
        COLOR_MAPPINGS.put("color.car.blue", "oemColorBlue");
        COLOR_MAPPINGS.put("color.car.on_blue", "oemColorOnBlue");
        COLOR_MAPPINGS.put("color.car.blue_container", "oemColorBlueContainer");
        COLOR_MAPPINGS.put("color.car.on_blue_container", "oemColorOnBlueContainer");
        COLOR_MAPPINGS.put("color.car.red", "oemColorRed");
        COLOR_MAPPINGS.put("color.car.on_red", "oemColorOnRed");
        COLOR_MAPPINGS.put("color.car.red_container", "oemColorRedContainer");
        COLOR_MAPPINGS.put("color.car.on_red_container", "oemColorOnRedContainer");
        COLOR_MAPPINGS.put("color.car.green", "oemColorGreen");
        COLOR_MAPPINGS.put("color.car.on_green", "oemColorOnGreen");
        COLOR_MAPPINGS.put("color.car.green_container", "oemColorGreenContainer");
        COLOR_MAPPINGS.put("color.car.on_green_container", "oemColorOnGreenContainer");
        COLOR_MAPPINGS.put("color.car.yellow", "oemColorYellow");
        COLOR_MAPPINGS.put("color.car.on_yellow", "oemColorOnYellow");
        COLOR_MAPPINGS.put("color.car.yellow_container", "oemColorYellowContainer");
        COLOR_MAPPINGS.put("color.car.on_yellow_container", "oemColorOnYellowContainer");

        // Shape Mappings (7 explicit entries)
        SHAPE_MAPPINGS.put("car.shape.corner.none", "oemShapeCornerNone");
        SHAPE_MAPPINGS.put("car.shape.corner.extra_small", "oemShapeCornerExtraSmall");
        SHAPE_MAPPINGS.put("car.shape.corner.small", "oemShapeCornerSmall");
        SHAPE_MAPPINGS.put("car.shape.corner.medium", "oemShapeCornerMedium");
        SHAPE_MAPPINGS.put("car.shape.corner.large", "oemShapeCornerLarge");
        SHAPE_MAPPINGS.put("car.shape.corner.extra_large", "oemShapeCornerExtraLarge");
        SHAPE_MAPPINGS.put("car.shape.corner.full", "oemShapeCornerFull");
    }

    // Cache resolved attribute IDs to maximize performance.
    private final Map<String, Integer> mResolvedAttrIds = new ArrayMap<>();
    private final Set<String> mLoggedMissingAttrs = new ArraySet<>();

    @Override
    public void onDocumentSet(@NonNull Context context,
            @NonNull CarRemoteComposeDocumentBridge bridge) {

        String[] namedColors = bridge.getNamedColors();
        String[] namedFloats = bridge.getNamedFloats();

        boolean hasColors = namedColors.length > 0;
        boolean hasFloats = namedFloats.length > 0;

        if (DEBUG) {
            Log.d(TAG, "onDocumentSet() called on OemTokenSupport. namedColors: "
                    + namedColors.length + ", namedFloats: "
                    + namedFloats.length);
        }

        if (!hasColors && !hasFloats) {
            if (DEBUG) {
                Log.d(TAG, "No design tokens declared in this document. Skipping.");
            }
            return;
        }

        Resources res = context.getResources();
        String packageName = context.getPackageName();
        Resources.Theme theme = context.getTheme();
        TypedValue outValue = new TypedValue();
        boolean updated = false;

        if (hasColors) {
            for (String varName : namedColors) {
                if (varName == null) continue;
                String attrName = COLOR_MAPPINGS.get(varName);
                if (attrName == null) continue;

                int attrId = getOrResolveAttrId(res, packageName, attrName);
                if (attrId == 0) continue;

                if (theme.resolveAttribute(attrId, outValue, true)) {
                    if (outValue.type >= TypedValue.TYPE_FIRST_COLOR_INT
                            && outValue.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                        int color = (outValue.resourceId == 0)
                                ? outValue.data
                                : context.getColor(outValue.resourceId);
                        bridge.setLocalColor(varName, color);
                        if (DEBUG) {
                            Log.d(TAG, "Mapped color token: " + varName
                                    + " -> attr: " + attrName
                                    + " = " + String.format(
                                            java.util.Locale.US, "#%08X", color));
                        }
                        updated = true;
                    }
                }
            }
        }

        if (hasFloats) {
            for (String varName : namedFloats) {
                if (varName == null) continue;
                String attrName = SHAPE_MAPPINGS.get(varName);
                if (attrName == null) continue;

                int attrId = getOrResolveAttrId(res, packageName, attrName);
                if (attrId == 0) continue;

                if (theme.resolveAttribute(attrId, outValue, true)) {
                    if (outValue.type == TypedValue.TYPE_DIMENSION) {
                        float value = outValue.getDimension(res.getDisplayMetrics());
                        bridge.setLocalFloat(varName, value);
                        if (DEBUG) {
                            Log.d(TAG, "Mapped shape/float token: " + varName
                                    + " -> attr: " + attrName + " = " + value);
                        }
                        updated = true;
                    }
                }
            }
        }

        if (updated) {
            if (DEBUG) {
                Log.d(TAG, "Design token values applied to document. Invalidating player view.");
            }
            bridge.invalidate();
        }
    }

    @Override
    public void onDetachedFromWindow() {
        // No-op: instance cache will be garbage collected with the view.
    }

    private int getOrResolveAttrId(Resources res, String packageName, String attrName) {
        Integer cachedId = mResolvedAttrIds.get(attrName);
        if (cachedId != null) return cachedId;

        int attrId = res.getIdentifier(attrName, "attr", packageName);

        if (attrId != 0) {
            mResolvedAttrIds.put(attrName, attrId);
        } else if (DEBUG) {
            if (!mLoggedMissingAttrs.contains(attrName)) {
                Log.w(TAG, "OEM Theme is missing required attribute: " + attrName
                        + " (Package: " + packageName + "). This token will not be themed.");
                mLoggedMissingAttrs.add(attrName);
            }
        }
        return attrId;
    }
}
