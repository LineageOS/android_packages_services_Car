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

package android.car.widget.remotecompose;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.junit.Assert.assertThrows;

import android.appwidget.flags.Flags;
import android.car.test.AbstractExpectableTestCase;
import android.content.Context;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.DisabledOnRavenwood;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.LayoutInflater;
import android.view.View;

import androidx.test.InstrumentationRegistry;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.MockitoJUnitRunner;

@RunWith(MockitoJUnitRunner.class)
public final class CarRemoteComposeApplierTest extends AbstractExpectableTestCase {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Test
    @EnableFlags(Flags.FLAG_REPLACEABLE_REMOTE_COMPOSE_PLAYER)
    @DisabledOnRavenwood(reason = "RemoteComposePlayer ViewGroup is not supported under Ravenwood")
    public void createContext_flagEnabled_returnsWrappedContext() {
        Context baseContext = InstrumentationRegistry.getTargetContext();
        Context wrappedContext = CarRemoteComposeApplier.createContext(
                baseContext, "android.car.test.provider");

        expectThat(wrappedContext).isNotSameInstanceAs(baseContext);

        LayoutInflater inflater = wrappedContext.getSystemService(LayoutInflater.class);
        expectThat(inflater).isNotNull();
    }

    @Test
    @DisableFlags(Flags.FLAG_REPLACEABLE_REMOTE_COMPOSE_PLAYER)
    public void createContext_flagDisabled_returnsBaseContext() {
        Context baseContext = InstrumentationRegistry.getTargetContext();
        Context wrappedContext = CarRemoteComposeApplier.createContext(
                baseContext, "android.car.test.provider");

        expectThat(wrappedContext).isSameInstanceAs(baseContext);
    }

    @Test
    @EnableFlags(Flags.FLAG_REPLACEABLE_REMOTE_COMPOSE_PLAYER)
    public void createContext_nullContext_throwsNpe() {
        assertThrows(NullPointerException.class,
                () -> CarRemoteComposeApplier.createContext(null, "android.car.test.provider"));
    }

    @Test
    @EnableFlags(Flags.FLAG_REPLACEABLE_REMOTE_COMPOSE_PLAYER)
    public void createContext_nullProviderPackage_throwsNpe() {
        Context baseContext = InstrumentationRegistry.getTargetContext();
        assertThrows(NullPointerException.class,
                () -> CarRemoteComposeApplier.createContext(baseContext, null));
    }

    @Test
    @EnableFlags(Flags.FLAG_REPLACEABLE_REMOTE_COMPOSE_PLAYER)
    @DisabledOnRavenwood(reason = "RemoteComposePlayer ViewGroup is not supported under Ravenwood")
    public void createContext_factoryInterceptsRemoteComposePlayer() {
        Context mockContext = mock(Context.class);
        LayoutInflater mockBaseInflater = mock(LayoutInflater.class);
        LayoutInflater mockClonedInflater = mock(LayoutInflater.class);

        when(mockContext.getSystemService(LayoutInflater.class))
                .thenReturn(mockBaseInflater);
        when(mockBaseInflater.cloneInContext(any(Context.class)))
                .thenReturn(mockClonedInflater);
        when(mockContext.getSystemServiceName(LayoutInflater.class))
                .thenReturn(Context.LAYOUT_INFLATER_SERVICE);

        Context wrappedContext = CarRemoteComposeApplier.createContext(
                mockContext, "android.car.test.provider");

        wrappedContext.getSystemService(LayoutInflater.class);

        verify(mockBaseInflater).cloneInContext(wrappedContext);

        ArgumentCaptor<LayoutInflater.Factory2> factoryCaptor =
                ArgumentCaptor.forClass(LayoutInflater.Factory2.class);
        verify(mockClonedInflater).setPrivateFactory(factoryCaptor.capture());

        LayoutInflater.Factory2 factory = factoryCaptor.getValue();
        expectThat(factory).isNotNull();

        Context realContext = InstrumentationRegistry.getTargetContext();
        View view = factory.onCreateView(
                "com.android.internal.widget.remotecompose.player.RemoteComposePlayer",
                realContext, null);

        expectThat(view).isNotNull();
    }
}
