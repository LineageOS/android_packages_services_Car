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

package android.car.app;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.car.Car;
import android.car.feature.Flags;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.RemoteException;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

@RunWith(MockitoJUnitRunner.class)
public final class CarActivityManagerUnitTest {

    private static final int TASK_ID = 123;
    private static final int DISPLAY_ID = 456;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private Car mCar;
    @Mock
    private Context mContext;
    @Mock
    private ICarActivityService mService;

    private CarActivityManager mCarActivityManager;

    @Before
    public void setUp() {
        when(mCar.getContext()).thenReturn(mContext);
        mCarActivityManager = new CarActivityManager(mCar, mService);
    }

    @Test
    @EnableFlags(Flags.FLAG_MOVE_TASK_TO_DISPLAY)
    public void moveTaskToDisplay_flagEnabled_callsService() throws RemoteException {
        mCarActivityManager.moveTaskToDisplay(TASK_ID, DISPLAY_ID);

        verify(mService).moveTaskToDisplay(TASK_ID, DISPLAY_ID);
    }

    @Test
    @DisableFlags(Flags.FLAG_MOVE_TASK_TO_DISPLAY)
    public void moveTaskToDisplay_flagDisabled_doesNotCallService() throws RemoteException {
        mCarActivityManager.moveTaskToDisplay(TASK_ID, DISPLAY_ID);

        verify(mService, never()).moveTaskToDisplay(TASK_ID, DISPLAY_ID);
    }

    @Test
    @EnableFlags(Flags.FLAG_MOVE_TASK_TO_DISPLAY)
    public void moveTaskToDisplay_remoteException_handled() throws RemoteException {
        RemoteException remoteException = new RemoteException("Test RemoteException");
        doThrow(remoteException).when(mService).moveTaskToDisplay(TASK_ID, DISPLAY_ID);

        mCarActivityManager.moveTaskToDisplay(TASK_ID, DISPLAY_ID);

        verify(mCar).handleRemoteExceptionFromCarService(remoteException);
    }

    @Test
    public void moveRootTaskToDisplay_callsServiceMoveRootTaskToDisplay() throws RemoteException {
        mCarActivityManager.moveRootTaskToDisplay(TASK_ID, DISPLAY_ID);

        verify(mService).moveRootTaskToDisplay(TASK_ID, DISPLAY_ID);
    }

    @Test
    public void registerCarSystemUIProxy() throws RemoteException {
        CarSystemUIProxy mockProxy = mock(CarSystemUIProxy.class);
        ArgumentCaptor<ICarSystemUIProxy> proxyCaptor =
                ArgumentCaptor.forClass(ICarSystemUIProxy.class);

        mCarActivityManager.registerCarSystemUIProxy(mockProxy);

        verify(mService).registerCarSystemUIProxy(proxyCaptor.capture());
        assertThat(proxyCaptor.getValue()).isNotNull();
    }

    @Test
    @EnableFlags(Flags.FLAG_MOVE_TASK_TO_DISPLAY)
    public void carSystemUIProxy_delegatesMoveTaskToDisplay() throws RemoteException {
        when(mContext.checkCallingOrSelfPermission(Car.PERMISSION_CONTROL_CAR_APP_LAUNCH))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        CarSystemUIProxy mockProxy = mock(CarSystemUIProxy.class);
        ArgumentCaptor<ICarSystemUIProxy> proxyCaptor =
                ArgumentCaptor.forClass(ICarSystemUIProxy.class);
        mCarActivityManager.registerCarSystemUIProxy(mockProxy);
        verify(mService).registerCarSystemUIProxy(proxyCaptor.capture());
        ICarSystemUIProxy aidlProxy = proxyCaptor.getValue();

        aidlProxy.moveTaskToDisplay(TASK_ID, DISPLAY_ID);

        verify(mockProxy).moveTaskToDisplay(TASK_ID, DISPLAY_ID);
    }

    @Test
    @EnableFlags(Flags.FLAG_MOVE_TASK_TO_DISPLAY)
    public void carSystemUIProxy_moveTaskToDisplay_unauthorizedCaller_doesNotForwardCall()
            throws RemoteException {
        when(mContext.checkCallingOrSelfPermission(Car.PERMISSION_CONTROL_CAR_APP_LAUNCH))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        CarSystemUIProxy mockProxy = mock(CarSystemUIProxy.class);
        ArgumentCaptor<ICarSystemUIProxy> proxyCaptor =
                ArgumentCaptor.forClass(ICarSystemUIProxy.class);
        mCarActivityManager.registerCarSystemUIProxy(mockProxy);
        verify(mService).registerCarSystemUIProxy(proxyCaptor.capture());
        ICarSystemUIProxy aidlProxy = proxyCaptor.getValue();

        aidlProxy.moveTaskToDisplay(TASK_ID, DISPLAY_ID);

        verify(mockProxy, never()).moveTaskToDisplay(TASK_ID, DISPLAY_ID);
    }

    @Test
    @EnableFlags(Flags.FLAG_MOVE_TASK_TO_DISPLAY)
    public void carSystemUIProxy_moveTaskToDisplay_handlesSecurityException()
            throws RemoteException {
        when(mContext.checkCallingOrSelfPermission(Car.PERMISSION_CONTROL_CAR_APP_LAUNCH))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        CarSystemUIProxy mockProxy = mock(CarSystemUIProxy.class);
        doThrow(new SecurityException("Test SecurityException"))
                .when(mockProxy).moveTaskToDisplay(TASK_ID, DISPLAY_ID);
        ArgumentCaptor<ICarSystemUIProxy> proxyCaptor =
                ArgumentCaptor.forClass(ICarSystemUIProxy.class);
        mCarActivityManager.registerCarSystemUIProxy(mockProxy);
        verify(mService).registerCarSystemUIProxy(proxyCaptor.capture());
        ICarSystemUIProxy aidlProxy = proxyCaptor.getValue();

        aidlProxy.moveTaskToDisplay(TASK_ID, DISPLAY_ID);

        verify(mockProxy).moveTaskToDisplay(TASK_ID, DISPLAY_ID);
    }
}
