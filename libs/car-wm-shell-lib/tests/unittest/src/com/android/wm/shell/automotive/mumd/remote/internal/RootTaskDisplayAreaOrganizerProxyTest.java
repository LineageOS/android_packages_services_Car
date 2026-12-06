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

package com.android.wm.shell.automotive.mumd.remote.internal;

import static com.google.common.truth.Truth.assertWithMessage;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.SurfaceControl;
import android.window.DisplayAreaInfo;

import androidx.test.filters.SmallTest;

import com.android.wm.shell.automotive.Flags;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.sysui.ShellInit;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@SmallTest
@EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
public class RootTaskDisplayAreaOrganizerProxyTest {

    @Rule public SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock private ShellExecutor mMainExecutor;
    @Mock private Context mContext;
    @Mock private ShellInit mShellInit;
    @Mock private CarWmShellProxy mProxy;

    private RootTaskDisplayAreaOrganizerProxy mOrganizerProxy;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);

        mOrganizerProxy = new RootTaskDisplayAreaOrganizerProxy(
                mMainExecutor,
                mContext,
                mShellInit,
                mProxy
        );
    }

    @Test
    public void getDisplayAreaLeash_delegatesToProxy() {
        // Arrange
        int displayId = 10;
        SurfaceControl mockLeash = mock(SurfaceControl.class);
        when(mProxy.getDisplayAreaLeash(displayId)).thenReturn(mockLeash);

        // Act
        SurfaceControl result = mOrganizerProxy.getDisplayAreaLeash(displayId);

        // Assert
        verify(mProxy).getDisplayAreaLeash(eq(displayId));
        assertWithMessage("Should return the leash provided by proxy")
                .that(result).isEqualTo(mockLeash);
    }

    @Test
    public void getDisplayAreaInfo_delegatesToProxy() {
        // Arrange
        int displayId = 20;
        DisplayAreaInfo mockInfo = mock(DisplayAreaInfo.class);
        when(mProxy.getDisplayAreaInfo(displayId)).thenReturn(mockInfo);

        // Act
        DisplayAreaInfo result = mOrganizerProxy.getDisplayAreaInfo(displayId);

        // Assert
        verify(mProxy).getDisplayAreaInfo(eq(displayId));
        assertWithMessage("Should return the info provided by proxy")
                .that(result).isEqualTo(mockInfo);
    }
}
