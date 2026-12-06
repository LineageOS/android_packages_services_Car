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

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.filters.SmallTest;

import com.android.wm.shell.automotive.Flags;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@SmallTest
@EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
public class CarWmShellProxyInjectorTest {

    @Rule public SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock private ShellTaskOrganizerProxy mMockShellTaskOrganizer;
    @Mock private RootTaskDisplayAreaOrganizerProxy mMockRootTaskDisplayAreaOrganizer;
    @Mock private TransitionsProxy mMockTransitions;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
    }

    @Test
    public void constructor_setsAllProxiesCorrectly() {
        // Arrange & Act
        CarWmShellProxyInjector injector = new CarWmShellProxyInjector(
                mMockShellTaskOrganizer,
                mMockRootTaskDisplayAreaOrganizer,
                mMockTransitions
        );

        // Assert
        assertWithMessage("ShellTaskOrganizerProxy should match")
                .that(injector.getShellTaskOrganizerProxy())
                .isEqualTo(mMockShellTaskOrganizer);
        assertWithMessage("RootTaskDisplayAreaOrganizerProxy should match")
                .that(injector.getRootTaskDisplayAreaOrganizerProxy())
                .isEqualTo(mMockRootTaskDisplayAreaOrganizer);
        assertWithMessage("TransitionsProxy should match")
                .that(injector.getTransitions())
                .isEqualTo(mMockTransitions);
    }

    @Test
    public void emptyConstructor_returnsNulls() {
        // Act
        CarWmShellProxyInjector injector = new CarWmShellProxyInjector();

        // Assert
        assertThat(injector.getShellTaskOrganizerProxy()).isNull();
        assertThat(injector.getRootTaskDisplayAreaOrganizerProxy()).isNull();
        assertThat(injector.getTransitions()).isNull();
    }
}
