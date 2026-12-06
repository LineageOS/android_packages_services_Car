/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.wm.shell.automotive;


import static com.android.dx.mockito.inline.extended.ExtendedMockito.when;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verifyNoMoreInteractions;

import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;

import android.graphics.Rect;
import android.view.SurfaceControl;
import android.view.SurfaceControlViewHost;
import android.window.SurfaceSyncGroup;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

public class AutoSurfaceTransactionTest {

    private static final int TEST_TASK_ID = 5;
    private AutoSurfaceTransaction mTransaction;
    @Mock
    private AutoDecor mDecor;
    @Mock
    private SurfaceControlViewHost mViewHost;
    @Mock
    private SurfaceControl mSurface;
    @Mock
    private SurfaceSyncGroup mSurfaceSyncGroup;
    @Mock
    private SurfaceControl.Transaction mSurfaceTransaction;
    @Mock
    private SurfaceControlViewHost.SurfacePackage mSurfacePackage;
    @Mock
    private AutoTaskRepository mAutoTaskRepository;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mTransaction = new AutoSurfaceTransaction("TestTransaction", mSurfaceSyncGroup,
                mSurfaceTransaction, mAutoTaskRepository);
        when(mViewHost.getSurfacePackage()).thenReturn(mSurfacePackage);
        when(mSurfacePackage.getSurfaceControl()).thenReturn(mSurface);
        when(mDecor.getViewHost()).thenReturn(mViewHost);
        when(mAutoTaskRepository.getSurfaceControl(TEST_TASK_ID)).thenReturn(mSurface);
    }

    @Test
    public void testSetBounds() {
        Rect newBounds = new Rect(50, 50, 150, 150);

        mTransaction.setBounds(mDecor, newBounds);
        mTransaction.apply();

        verify(mSurfaceTransaction).setPosition(mSurface, newBounds.left, newBounds.top);
        verify(mSurfaceSyncGroup).add(eq(mSurfacePackage), any());
        verify(mDecor).updateBounds(newBounds);
    }

    @Test
    public void testSetZOrder() {
        int zOrder = 10;

        mTransaction.setZOrder(mDecor, zOrder);
        mTransaction.apply();

        verify(mSurfaceTransaction).setLayer(mSurface, zOrder);
        verify(mDecor).updateZOrder(zOrder);
    }

    @Test
    public void testSetVisibility() {
        mTransaction.setVisibility(mDecor, false);
        mTransaction.apply();

        verify(mSurfaceTransaction).setVisibility(mSurface, false);
        verify(mDecor).updateVisibility(false);
    }

    @Test
    public void testSetCornerRadius() {
        Rect bounds = new Rect(0, 0, 100, 50);
        when(mDecor.getBounds()).thenReturn(bounds);

        float cornerRadius = 5;

        mTransaction.setCornerRadius(mDecor, cornerRadius);
        mTransaction.apply();

        verify(mSurfaceTransaction).setCrop(mSurface, bounds);
        verify(mSurfaceTransaction).setCornerRadius(mSurface, cornerRadius);
    }

    @Test
    public void testSetCornerRadiusPerSide() {
        Rect bounds = new Rect(0, 0, 100, 50);
        when(mDecor.getBounds()).thenReturn(bounds);
        float topLeft = 5;
        float topRight = 10;
        float bottomLeft = 15;
        float bottomRight = 20;

        mTransaction.setCornerRadius(mDecor, topLeft, topRight, bottomLeft, bottomRight);
        mTransaction.apply();

        verify(mSurfaceTransaction).setCrop(mSurface, bounds);
        verify(mSurfaceTransaction).setCornerRadius(mSurface, topLeft, topRight, bottomLeft,
                bottomRight);
    }

    @Test
    public void testSetCornerRadius_nullViewHost() {
        when(mDecor.getViewHost()).thenReturn(null);
        float cornerRadius = 5;

        mTransaction.setCornerRadius(mDecor, cornerRadius);
        mTransaction.apply();

        verify(mDecor).getViewHost();
        verifyNoMoreInteractions(mSurfaceTransaction);
    }

    @Test
    public void testSetCrop() {
        Rect bounds = new Rect(0, 0, 100, 50);

        mTransaction.setCrop(mDecor, bounds);
        mTransaction.apply();

        verify(mSurfaceTransaction).setCrop(mSurface, bounds);
    }

    @Test
    public void testSetScale() {
        float scaleX = 0.5f;
        float scaleY = 0.8f;

        mTransaction.setScale(mDecor, scaleX, scaleY);
        mTransaction.apply();

        verify(mSurfaceTransaction).setScale(mSurface, scaleX, scaleY);
    }

    @Test
    public void testSetMatrix() {
        float dsdx = 1.0f;
        float dtdx = 0.1f;
        float dtdy = 0.2f;
        float dsdy = 1.1f;

        mTransaction.setMatrix(mDecor, dsdx, dtdx, dtdy, dsdy);
        mTransaction.apply();

        verify(mSurfaceTransaction).setMatrix(mSurface, dsdx, dtdx, dtdy, dsdy);
    }

    @Test
    public void testSetTaskCornerRadius() {
        float cornerRadius = 5;

        mTransaction.setTaskSurfaceCornerRadius(TEST_TASK_ID, cornerRadius);

        // Verify it is NOT committed to repository yet
        verify(mAutoTaskRepository, never()).setTaskCornerRadii(anyInt(), any());

        mTransaction.apply();

        // Verify it IS committed to repository after apply
        verify(mAutoTaskRepository).setTaskCornerRadii(eq(TEST_TASK_ID),
                aryEq(new float[]{cornerRadius, cornerRadius, cornerRadius, cornerRadius}));
        verify(mSurfaceTransaction).setCornerRadius(mSurface, cornerRadius);
    }

    @Test
    public void testSetTaskCornerRadiusPerSide() {
        float topLeft = 5;
        float topRight = 10;
        float bottomLeft = 15;
        float bottomRight = 20;

        mTransaction.setTaskSurfaceCornerRadius(TEST_TASK_ID, topLeft, topRight, bottomLeft,
                bottomRight);

        // Verify it is NOT committed to repository yet
        verify(mAutoTaskRepository, never()).setTaskCornerRadii(anyInt(), any());

        mTransaction.apply();

        // Verify it IS committed to repository after apply
        verify(mAutoTaskRepository).setTaskCornerRadii(eq(TEST_TASK_ID),
                aryEq(new float[]{topLeft, topRight, bottomLeft, bottomRight}));
        verify(mSurfaceTransaction).setCornerRadius(mSurface, topLeft, topRight, bottomLeft,
                bottomRight);
    }

    @Test
    public void testSetTaskSurfaceCrop() {
        Rect bounds = new Rect(0, 0, 100, 50);

        mTransaction.setTaskSurfaceCrop(TEST_TASK_ID, bounds);
        mTransaction.apply();

        verify(mSurfaceTransaction).setCrop(mSurface, bounds);
    }

    @Test
    public void testSetTaskSurfacePosition() {
        mTransaction.setTaskSurfacePosition(TEST_TASK_ID, 100, 200);
        mTransaction.apply();

        verify(mSurfaceTransaction).setPosition(mSurface, 100, 200);
    }

    @Test
    public void testSetTaskSurfaceScale() {
        float scaleX = 0.5f;
        float scaleY = 0.8f;

        mTransaction.setTaskSurfaceScale(TEST_TASK_ID, scaleX, scaleY);
        mTransaction.apply();

        verify(mSurfaceTransaction).setScale(mSurface, scaleX, scaleY);
    }

    @Test
    public void testSetTaskSurfaceMatrix() {
        float dsdx = 1.0f;
        float dtdx = 0.1f;
        float dtdy = 0.2f;
        float dsdy = 1.1f;

        mTransaction.setTaskSurfaceMatrix(TEST_TASK_ID, dsdx, dtdx, dtdy, dsdy);
        mTransaction.apply();

        verify(mSurfaceTransaction).setMatrix(mSurface, dsdx, dtdx, dtdy, dsdy);
    }
}
