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

package com.android.wm.shell.automotive.mumd.remote;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.Looper;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.Display;
import android.view.SurfaceControl;
import android.view.SurfaceControlViewHost;
import android.view.SurfaceControlViewHost.SurfacePackage;
import android.view.View;

import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.wm.shell.automotive.AutoDecor;
import com.android.wm.shell.automotive.AutoTaskRepository;
import com.android.wm.shell.automotive.Flags;
import com.android.wm.shell.automotive.mumd.remote.internal.CarWmShellProxy;
import com.android.wm.shell.automotive.mumd.remote.internal.RootTaskDisplayAreaOrganizerProxy;
import com.android.wm.shell.common.DisplayController;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@SmallTest
@EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
public class RemoteAutoDecorManagerTest {

    @Rule
    public SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private RemoteAutoDecorManager mRemoteAutoDecorManager;

    @Mock private DisplayController mDisplayController;
    @Mock private RootTaskDisplayAreaOrganizerProxy mRootTaskDisplayAreaOrganizer;
    @Mock private AutoTaskRepository mAutoTaskRepository;
    @Mock private CarWmShellProxy mProxy;
    @Mock private AutoDecor mAutoDecor;
    @Mock private SurfaceControlViewHost mViewHost;
    @Mock private SurfaceControlViewHost.SurfacePackage mSurfacePackage;
    @Mock private View mView;

    private Rect mBounds;
    private SurfaceControl mParentSurface;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        Context context = InstrumentationRegistry.getInstrumentation().getContext();
        mBounds = new Rect(10, 20, 100, 200);
        mParentSurface = (new SurfaceControl.Builder()).setName("test").build();

        DisplayManager mDisplayManager = context.getSystemService(DisplayManager.class);
        Display defaultDisplay = mDisplayManager.getDisplay(Display.DEFAULT_DISPLAY);

        when(mRootTaskDisplayAreaOrganizer.getDisplayAreaLeash(any(Integer.class))).thenReturn(
                mParentSurface);
        when(mDisplayController.getDisplay(any(Integer.class))).thenReturn(defaultDisplay);

        mRemoteAutoDecorManager = new RemoteAutoDecorManager(
                context,
                mDisplayController,
                mRootTaskDisplayAreaOrganizer,
                mAutoTaskRepository,
                mProxy
        );
    }

    @Test
    public void attachAutoDecorToDisplay_withSurfacePackage_registersWithProxy() {
        // Arrange
        Looper.prepare();
        AutoDecor autoDecor = mRemoteAutoDecorManager.createAutoDecor(
                mView, 0, mBounds, "testDecor");

        // Act
        mRemoteAutoDecorManager.attachAutoDecorToDisplay(autoDecor, 1);

        // Assert
        verify(mProxy).onAutoDecorAdded(any(SurfacePackage.class));
    }

    @Test
    public void attachAutoDecorToDisplay_noViewHost_doesNotRegisterWithProxy() {
        // Arrange
        RemoteAutoDecorManager remoteAutoDecorManager = new RemoteAutoDecorManager(
                mock(Context.class),
                mock(DisplayController.class),
                mRootTaskDisplayAreaOrganizer,
                mAutoTaskRepository,
                mProxy
        );
        AutoDecor autoDecor = remoteAutoDecorManager.createAutoDecor(
                mView, 0, mBounds, "testDecor");

        // Act
        remoteAutoDecorManager.attachAutoDecorToDisplay(autoDecor, 1);

        // Assert
        verify(mProxy, never()).onAutoDecorAdded(any());
    }

    @Test
    public void removeAutoDecor_withSurfacePackage_unregistersFromProxyBeforeRemoval() {
        // Arrange
        when(mAutoDecor.getViewHost()).thenReturn(mViewHost);
        when(mViewHost.getSurfacePackage()).thenReturn(mSurfacePackage);

        // Act
        mRemoteAutoDecorManager.removeAutoDecor(mAutoDecor);

        // Assert
        verify(mProxy).onAutoDecorRemoved(mSurfacePackage);
    }

    @Test
    public void removeAutoDecor_nullSurfacePackage_doesNotCallProxy() {
        // Arrange
        when(mAutoDecor.getViewHost()).thenReturn(mViewHost);
        when(mViewHost.getSurfacePackage()).thenReturn(null);

        // Act
        mRemoteAutoDecorManager.removeAutoDecor(mAutoDecor);

        // Assert
        verify(mProxy, never()).onAutoDecorRemoved(any());
    }
}
