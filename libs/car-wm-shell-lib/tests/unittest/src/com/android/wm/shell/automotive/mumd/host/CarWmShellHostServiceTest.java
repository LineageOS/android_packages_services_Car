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

package com.android.wm.shell.automotive.mumd.host;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import android.content.Intent;
import android.os.IBinder;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.filters.SmallTest;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.wm.shell.automotive.Flags;
import com.android.wm.shell.automotive.mumd.common.AutoWmShellUtils;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

@SmallTest
public class CarWmShellHostServiceTest {

    private MockitoSession mSession;
    private CarWmShellHostService mService;

    @Rule
    public SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Before
    public void setUp() {
        mSession = ExtendedMockito.mockitoSession()
                .initMocks(this)
                .spyStatic(AutoWmShellUtils.class)
                .spyStatic(CarWmShellHostInjector.class)
                .strictness(Strictness.LENIENT)
                .startMocking();

        mService = spy(new CarWmShellHostService());
    }

    @After
    public void tearDown() {
        if (mSession != null) {
            mSession.finishMocking();
            mSession = null;
        }
    }

    @Test
    public void onBind_returnsHostFromInjector() {
        // Arrange
        CarWmShellHost mockHost = mock(CarWmShellHost.class);
        doReturn(mockHost).when(() -> CarWmShellHostInjector.getHost());
        Intent intent = new Intent();

        // Act
        IBinder binder = mService.onBind(intent);

        // Assert
        assertWithMessage("Binder should not be null").that(binder).isNotNull();
        assertThat(binder).isEqualTo(mockHost);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void onCreate_whenFeatureEnabled_doesNotStopService() {
        // Arrange
        doReturn(true).when(() -> AutoWmShellUtils.isDriverMUMDScalableUIEnabled());

        // Act
        mService.onCreate();

        // Assert
        verify(mService, never()).stopSelf();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void onCreate_whenFeatureDisabled_stopsService() {
        // Arrange
        doReturn(false).when(() -> AutoWmShellUtils.isDriverMUMDScalableUIEnabled());

        // Act
        mService.onCreate();

        // Assert
        verify(mService).stopSelf();
    }
}
