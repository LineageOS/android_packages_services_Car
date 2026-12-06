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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.car.builtin.remotecompose.CarRemoteComposeDocumentBridge;
import android.car.test.AbstractExpectableTestCase;
import android.content.Context;
import android.content.res.Resources;
import android.content.res.Resources.Theme;
import android.util.DisplayMetrics;
import android.util.TypedValue;

import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import java.util.HashSet;
import java.util.Set;

@SmallTest
@RunWith(MockitoJUnitRunner.class)
public final class OemTokenSupportTest extends AbstractExpectableTestCase {

    private static final String DUMMY_PACKAGE = "android.car.test.widget";
    private static final int ATTR_ID_BASE = 0x7f010000;

    // List of all OEM attributes we expect OemTokenSupport to query.
    private static final Set<String> EXPECTED_ATTRIBUTES = new HashSet<>();
    static {
        // Critical Colors
        EXPECTED_ATTRIBUTES.add("oemColorPrimary");
        EXPECTED_ATTRIBUTES.add("oemColorPrimaryContainer");
        EXPECTED_ATTRIBUTES.add("oemColorOnPrimary");
        EXPECTED_ATTRIBUTES.add("oemColorOnPrimaryContainer");
        EXPECTED_ATTRIBUTES.add("oemColorSecondary");
        EXPECTED_ATTRIBUTES.add("oemColorSecondaryContainer");
        EXPECTED_ATTRIBUTES.add("oemColorOnSecondary");
        EXPECTED_ATTRIBUTES.add("oemColorOnSecondaryContainer");
        EXPECTED_ATTRIBUTES.add("oemColorTertiary");
        EXPECTED_ATTRIBUTES.add("oemColorTertiaryContainer");
        EXPECTED_ATTRIBUTES.add("oemColorOnTertiary");
        EXPECTED_ATTRIBUTES.add("oemColorOnTertiaryContainer");
        EXPECTED_ATTRIBUTES.add("oemColorError");
        EXPECTED_ATTRIBUTES.add("oemColorErrorContainer");
        EXPECTED_ATTRIBUTES.add("oemColorOnError");
        EXPECTED_ATTRIBUTES.add("oemColorOnErrorContainer");
        EXPECTED_ATTRIBUTES.add("oemColorSurface");
        EXPECTED_ATTRIBUTES.add("oemColorSurfaceBright");
        EXPECTED_ATTRIBUTES.add("oemColorSurfaceDim");
        EXPECTED_ATTRIBUTES.add("oemColorSurfaceVariant");
        EXPECTED_ATTRIBUTES.add("oemColorSurfaceContainer");
        EXPECTED_ATTRIBUTES.add("oemColorSurfaceContainerLow");
        EXPECTED_ATTRIBUTES.add("oemColorSurfaceContainerLowest");
        EXPECTED_ATTRIBUTES.add("oemColorSurfaceContainerHigh");
        EXPECTED_ATTRIBUTES.add("oemColorSurfaceContainerHighest");
        EXPECTED_ATTRIBUTES.add("oemColorOnSurface");
        EXPECTED_ATTRIBUTES.add("oemColorOnSurfaceVariant");
        EXPECTED_ATTRIBUTES.add("oemColorOutline");
        EXPECTED_ATTRIBUTES.add("oemColorOutlineVariant");

        // Palettes (Accent 1-3, Neutral 1-2)
        String[] oemPrefixes = {"Primary", "Secondary", "Tertiary", "Neutral", "NeutralVariant"};
        int[] oemStops = {100, 99, 95, 90, 80, 70, 60, 50, 40, 30, 20, 10, 0};
        for (String oemName : oemPrefixes) {
            for (int stop : oemStops) {
                EXPECTED_ATTRIBUTES.add("oemColor" + oemName + "Palette" + stop);
            }
        }

        // Shapes
        EXPECTED_ATTRIBUTES.add("oemShapeCornerNone");
        EXPECTED_ATTRIBUTES.add("oemShapeCornerExtraSmall");
        EXPECTED_ATTRIBUTES.add("oemShapeCornerSmall");
        EXPECTED_ATTRIBUTES.add("oemShapeCornerMedium");
        EXPECTED_ATTRIBUTES.add("oemShapeCornerLarge");
        EXPECTED_ATTRIBUTES.add("oemShapeCornerExtraLarge");
        EXPECTED_ATTRIBUTES.add("oemShapeCornerFull");
    }

    @Mock private Context mContext;
    @Mock private Resources mResources;
    @Mock private Theme mTheme;
    @Mock private CarRemoteComposeDocumentBridge mBridge;

    private OemTokenSupport mSupport;

    @Before
    public void setUp() throws Exception {
        mSupport = new OemTokenSupport();

        when(mContext.getResources()).thenReturn(mResources);
        when(mContext.getTheme()).thenReturn(mTheme);
        when(mContext.getPackageName()).thenReturn(DUMMY_PACKAGE);

        when(mBridge.getNamedColors()).thenReturn(new String[0]);
        when(mBridge.getNamedFloats()).thenReturn(new String[0]);



        // We loop over known attributes and create EXPLICIT, static stubs.
        // This complies with go/unit-testing-practices by avoiding dynamic logic in mocks.
        for (String attrName : EXPECTED_ATTRIBUTES) {
            int attrId = ATTR_ID_BASE + Math.abs(attrName.hashCode() % 1000);
            when(mResources.getIdentifier(eq(attrName), eq("attr"), eq(DUMMY_PACKAGE)))
                    .thenReturn(attrId);
        }
    }

    @Test
    public void onDocumentSet_emptyDocument_doesNothing() {
        mSupport.onDocumentSet(mContext, mBridge);

        verify(mBridge, never()).setLocalColor(anyString(), anyInt());
        verify(mBridge, never()).setLocalFloat(anyString(), anyFloat());
        verify(mBridge, never()).invalidate();
    }

    @Test
    public void onDocumentSet_resolvesColorAndPushesToHelper() {
        String tokenName = "color.system_primary_dark";
        String oemAttr = "oemColorPrimary";
        int attrId = ATTR_ID_BASE + Math.abs(oemAttr.hashCode() % 1000);
        int resolvedColor = 0xFF112233;

        when(mBridge.getNamedColors()).thenReturn(new String[]{tokenName});

        doAnswer(invocation -> {
            TypedValue value = invocation.getArgument(1);
            value.type = TypedValue.TYPE_INT_COLOR_ARGB8;
            value.data = resolvedColor;
            return true;
        }).when(mTheme).resolveAttribute(eq(attrId), any(TypedValue.class), eq(true));

        mSupport.onDocumentSet(mContext, mBridge);

        // Verify behavior: color was resolved and pushed
        verify(mBridge).setLocalColor(tokenName, resolvedColor);
        verify(mBridge).invalidate();
    }

    @Test
    public void onDocumentSet_resolvesPalettesProgrammatically() {
        String[] palettes = {"accent1", "accent2", "accent3", "neutral1", "neutral2"};
        String[] oemPrefixes = {"Primary", "Secondary", "Tertiary", "Neutral", "NeutralVariant"};
        int[] systemStops = {0, 10, 50, 100, 200, 300, 400, 500, 600, 700, 800, 900, 1000};
        int[] oemStops    = {100, 99, 95, 90,  80,  70,  60,  50,  40,  30,  20,  10,  0};

        // Build an array of all 65 palette tokens to test bulk resolution
        int totalTokens = palettes.length * systemStops.length;
        String[] allTokens = new String[totalTokens];
        int idx = 0;
        for (String palette : palettes) {
            for (int stop : systemStops) {
                allTokens[idx++] = "color.system_" + palette + "_" + stop;
            }
        }

        when(mBridge.getNamedColors()).thenReturn(allTokens);

        // Stub resolveAttribute to return a unique color equal to the attribute ID.
        // This allows us to verify that the correct attribute ID was resolved for each token.
        doAnswer(invocation -> {
            int id = invocation.getArgument(0);
            TypedValue value = invocation.getArgument(1);
            value.type = TypedValue.TYPE_INT_COLOR_ARGB8;
            value.data = id; // Use ID as color data for verification
            return true;
        }).when(mTheme).resolveAttribute(anyInt(), any(TypedValue.class), eq(true));

        mSupport.onDocumentSet(mContext, mBridge);

        // Verify all 65 mappings using standard Mockito verify() inside the loop.
        for (int p = 0; p < palettes.length; p++) {
            String systemName = palettes[p];
            String oemName = oemPrefixes[p];

            for (int i = 0; i < systemStops.length; i++) {
                String token = "color.system_" + systemName + "_" + systemStops[i];
                String attrName = "oemColor" + oemName + "Palette" + oemStops[i];
                int expectedAttrId = ATTR_ID_BASE + Math.abs(attrName.hashCode() % 1000);

                verify(mBridge).setLocalColor(token, expectedAttrId);
            }
        }
        verify(mBridge).invalidate();
    }

    @Test
    public void onDocumentSet_resolvesShapeAndPushesToHelper() {
        String tokenName = "car.shape.corner.small";
        String oemAttr = "oemShapeCornerSmall";
        int attrId = ATTR_ID_BASE + Math.abs(oemAttr.hashCode() % 1000);
        float resolvedDimension = 8.0f;
        DisplayMetrics dm = new DisplayMetrics();
        dm.density = 1.0f;

        when(mBridge.getNamedFloats()).thenReturn(new String[]{tokenName});
        when(mResources.getDisplayMetrics()).thenReturn(dm);

        // Stub resolveAttribute to return a dimension.
        doAnswer(invocation -> {
            TypedValue value = invocation.getArgument(1);
            value.type = TypedValue.TYPE_DIMENSION;
            value.data = TypedValue.createComplexDimension(
                    (int) resolvedDimension, TypedValue.COMPLEX_UNIT_PX);
            return true;
        }).when(mTheme).resolveAttribute(eq(attrId), any(TypedValue.class), eq(true));

        mSupport.onDocumentSet(mContext, mBridge);

        // Verify float was resolved and pushed
        verify(mBridge).setLocalFloat(tokenName, resolvedDimension);
        verify(mBridge).invalidate();
    }

    @Test
    public void onDocumentSet_missingAttribute_continuesSilently() {
        String tokenName = "color.system_primary_dark";
        String oemAttr = "oemColorPrimary";

        when(mBridge.getNamedColors()).thenReturn(new String[]{tokenName});

        // Force getIdentifier to return 0 (missing attribute)
        when(mResources.getIdentifier(eq(oemAttr), eq("attr"), eq(DUMMY_PACKAGE))).thenReturn(0);

        mSupport.onDocumentSet(mContext, mBridge);

        // Verify setLocalColor is NEVER called for this token
        verify(mBridge, never()).setLocalColor(eq(tokenName), anyInt());
        verify(mBridge, never()).invalidate();
    }

    @Test
    public void onDocumentSet_mixedSuccess_pushedValidAndInvalidates() {
        String validToken = "color.system_primary_dark";
        String validOemAttr = "oemColorPrimary";
        int validAttrId = ATTR_ID_BASE + Math.abs(validOemAttr.hashCode() % 1000);
        int resolvedColor = 0xFF112233;

        String missingToken = "color.system_secondary_dark";
        String missingOemAttr = "oemColorSecondary";

        when(mBridge.getNamedColors()).thenReturn(new String[]{validToken, missingToken});

        // Force getIdentifier to return 0 for missing attribute
        when(mResources.getIdentifier(eq(missingOemAttr), eq("attr"), eq(DUMMY_PACKAGE)))
                .thenReturn(0);

        // Stub resolveAttribute for valid ID
        doAnswer(invocation -> {
            TypedValue value = invocation.getArgument(1);
            value.type = TypedValue.TYPE_INT_COLOR_ARGB8;
            value.data = resolvedColor;
            return true;
        }).when(mTheme).resolveAttribute(eq(validAttrId), any(TypedValue.class), eq(true));

        mSupport.onDocumentSet(mContext, mBridge);

        // Verify behavior: valid color was resolved and pushed
        verify(mBridge).setLocalColor(validToken, resolvedColor);
        // Verify behavior: missing color was NEVER pushed
        verify(mBridge, never()).setLocalColor(eq(missingToken), anyInt());
        // Verify behavior: invalidate was called because at least one update succeeded
        verify(mBridge).invalidate();
    }
}
