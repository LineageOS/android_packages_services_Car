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

import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.res.Resources;
import android.os.Handler;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.UserHandle;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.filters.SmallTest;

import com.android.wm.shell.automotive.Flags;
import com.android.wm.shell.automotive.mumd.common.AutoWmShellUtils;
import com.android.wm.shell.automotive.mumd.host.ICarWmShellHost;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

import java.util.List;

@SmallTest
public class CarWmShellProxyControllerTest {

    private static final String TEST_SYSUI_PACKAGE = "com.android.systemui";

    private MockitoSession mSession;
    private CarWmShellProxyController mController;

    @Rule public SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock private Context mContext;
    @Mock private Resources mResources;
    @Mock private Handler mMainHandler;
    @Mock private CarWmShellProxy mProxy;
    @Mock private Runnable mOnConnectedCallback;

    @Before
    public void setUp() {
        mSession = mockitoSession()
                .initMocks(this)
                .spyStatic(AutoWmShellUtils.class)
                .strictness(Strictness.LENIENT)
                .startMocking();

        when(mContext.getResources()).thenReturn(mResources);
        when(mResources.getString(com.android.internal.R.string.config_systemUi))
                .thenReturn(TEST_SYSUI_PACKAGE);

        mController = new CarWmShellProxyController(mContext, mMainHandler, mProxy);
    }

    @After
    public void tearDown() {
        if (mSession != null) {
            mSession.finishMocking();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void start_whenFeatureDisabled_doesNothing() {
        // Arrange
        doReturn(false).when(() -> AutoWmShellUtils.isSecondaryMUMDScalableUIEnabled());

        // Act
        mController.start(mOnConnectedCallback);

        // Assert
        verify(mContext, never()).bindServiceAsUser(any(), any(), anyInt(), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void start_whenFeatureEnabled_bindsToHostService() {
        // Arrange
        doReturn(true).when(() -> AutoWmShellUtils.isSecondaryMUMDScalableUIEnabled());
        when(mContext.bindServiceAsUser(any(), any(), anyInt(), any())).thenReturn(true);

        // Act
        mController.start(mOnConnectedCallback);

        // Assert
        verify(mContext).bindServiceAsUser(
                any(Intent.class),
                any(ServiceConnection.class),
                anyInt(),
                eq(UserHandle.SYSTEM));
        verify(mMainHandler).postDelayed(any(Runnable.class), anyLong());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void onServiceConnected_setsHostAndTriggersCallback() throws RemoteException {
        // Arrange
        doReturn(true).when(() -> AutoWmShellUtils.isSecondaryMUMDScalableUIEnabled());
        ArgumentCaptor<ServiceConnection> connectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        mController.start(mOnConnectedCallback);
        verify(mContext).bindServiceAsUser(any(), connectionCaptor.capture(), anyInt(), any());

        IBinder mockBinder = mock(IBinder.class);
        ICarWmShellHost mockHost = mock(ICarWmShellHost.class);

        when(mockBinder.queryLocalInterface(anyString())).thenReturn(mockHost);

        // Act
        connectionCaptor.getValue().onServiceConnected(
                new ComponentName(TEST_SYSUI_PACKAGE, "HostService"), mockBinder);

        // Assert
        verify(mockBinder).linkToDeath(any(), anyInt());
        verify(mockHost).addProxy(anyInt(), eq(mProxy));
        verify(mProxy).setHost(mockHost);
        verify(mMainHandler).post(mOnConnectedCallback);
        verify(mMainHandler, atLeastOnce()).removeCallbacks(any(Runnable.class));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void onNullBinding_triggersRetry() {
        // Arrange
        doReturn(true).when(() -> AutoWmShellUtils.isSecondaryMUMDScalableUIEnabled());
        ArgumentCaptor<ServiceConnection> connectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        mController.start(mOnConnectedCallback);
        verify(mContext).bindServiceAsUser(any(), connectionCaptor.capture(), anyInt(), any());

        // Act
        connectionCaptor.getValue().onNullBinding(
                new ComponentName(TEST_SYSUI_PACKAGE, "HostService"));

        // Assert
        verify(mMainHandler, atLeastOnce()).postDelayed(any(Runnable.class), anyLong());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void onBindingDied_triggersRetry() {
        // Arrange
        doReturn(true).when(() -> AutoWmShellUtils.isSecondaryMUMDScalableUIEnabled());
        ArgumentCaptor<ServiceConnection> connectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);

        mController.start(mOnConnectedCallback);

        verify(mContext).bindServiceAsUser(any(), connectionCaptor.capture(), anyInt(), any());
        ServiceConnection capturedConnection = connectionCaptor.getValue();

        // Act
        ComponentName componentName = new ComponentName(TEST_SYSUI_PACKAGE, "HostService");
        capturedConnection.onBindingDied(componentName);

        // Assert
        verify(mMainHandler, atLeastOnce()).postDelayed(any(Runnable.class), anyLong());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void updateDisplayIdsForUser_delegatesToProxy() {
        // Arrange
        int userId = 10;
        List<Integer> displayIds = List.of(1, 2);

        // Act
        mController.updateDisplayIdsForUser(userId, displayIds);

        // Assert
        verify(mProxy).updateDisplayIdsForUser(userId, displayIds);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void startConnectionToHost_onSecurityException_retriesWithBackoff() {
        // Arrange
        doReturn(true).when(() -> AutoWmShellUtils.isSecondaryMUMDScalableUIEnabled());
        when(mContext.bindServiceAsUser(any(), any(), anyInt(), any()))
                .thenThrow(new SecurityException("Test Security Error"));

        // Act
        mController.start(mOnConnectedCallback);

        // Assert
        verify(mContext).bindServiceAsUser(any(), any(), anyInt(), eq(UserHandle.SYSTEM));
        verify(mMainHandler, atLeastOnce()).postDelayed(any(Runnable.class), anyLong());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void testStart_whenAlreadyBound_disconnectsFirst() {
        // Arrange
        doReturn(true).when(() -> AutoWmShellUtils.isSecondaryMUMDScalableUIEnabled());

        when(mContext.bindServiceAsUser(any(), any(), anyInt(), any()))
                .thenReturn(true);

        // Act
        mController.start(null);
        mController.start(null);

        // Assert
        verify(mContext).unbindService(any(ServiceConnection.class));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void testCleanupAfterDeath_isCalled_whenBinderDies() throws RemoteException {
        // Arrange
        doReturn(true).when(() -> AutoWmShellUtils.isSecondaryMUMDScalableUIEnabled());
        when(mContext.bindServiceAsUser(any(), any(), anyInt(), any())).thenReturn(true);
        mController.start(mOnConnectedCallback);

        ArgumentCaptor<ServiceConnection> connCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        verify(mContext).bindServiceAsUser(any(), connCaptor.capture(), anyInt(), any());

        IBinder mockBinder = mock(IBinder.class);
        connCaptor.getValue().onServiceConnected(
                new ComponentName(TEST_SYSUI_PACKAGE, "Host"), mockBinder);

        ArgumentCaptor<IBinder.DeathRecipient> deathRecipientCaptor =
                ArgumentCaptor.forClass(IBinder.DeathRecipient.class);
        verify(mockBinder).linkToDeath(deathRecipientCaptor.capture(), eq(0));
        IBinder.DeathRecipient capturedRecipient = deathRecipientCaptor.getValue();

        clearInvocations(mMainHandler);

        // Act
        capturedRecipient.binderDied();

        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mMainHandler).postDelayed(runnableCaptor.capture(), anyLong());

        runnableCaptor.getValue().run();

        // Assert
        verify(mockBinder).unlinkToDeath(eq(capturedRecipient), eq(0));
    }
}
