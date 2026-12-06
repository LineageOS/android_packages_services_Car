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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doAnswer;

import android.app.ActivityManager.RunningTaskInfo;
import android.content.Context;
import android.os.Handler;
import android.os.IBinder;
import android.os.RemoteException;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.SurfaceControl;
import android.view.SurfaceControlViewHost;
import android.window.DisplayAreaInfo;
import android.window.TaskAppearedInfo;
import android.window.TaskCreationParams;
import android.window.TransitionInfo;
import android.window.WindowContainerTransaction;

import androidx.test.filters.SmallTest;

import com.android.wm.shell.ShellTaskOrganizer.TaskListener;
import com.android.wm.shell.automotive.AutoTaskStackController;
import com.android.wm.shell.automotive.Flags;
import com.android.wm.shell.automotive.mumd.host.ICarWmShellHost;
import com.android.wm.shell.automotive.mumd.host.ITransitionFinishCallback;
import com.android.wm.shell.automotive.mumd.remote.RemoteAutoTaskStackControllerImpl;
import com.android.wm.shell.transition.Transitions;

import dagger.Lazy;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.ArrayList;
import java.util.List;

@SmallTest
@EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
public class CarWmShellProxyTest {

    @Rule public SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock private Context mContext;
    @Mock private ICarWmShellHost mMockHost;
    @Mock private RemoteAutoTaskStackControllerImpl mMockStackController;
    @Mock private Handler mMainHandler;
    @Mock private IBinder mMockBinder;

    private CarWmShellProxy mProxy;

    private org.mockito.MockitoSession mSession;

    @Before
    public void setUp() {
        mSession = com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession()
                .initMocks(this)
                .spyStatic(com.android.wm.shell.automotive.mumd.common.ShellSyncRunner.class)
                .spyStatic(com.android.wm.shell.automotive.mumd.common.AutoWmShellUtils.class)
                .strictness(org.mockito.quality.Strictness.LENIENT)
                .startMocking();

        com.android.dx.mockito.inline.extended.ExtendedMockito.doAnswer(invocation -> {
            java.util.function.Supplier<?> supplier = invocation.getArgument(1);
            return supplier.get();
        }).when(() -> com.android.wm.shell.automotive.mumd.common.AutoWmShellUtils.getSyncResult(
                eq(mMainHandler),
                any(java.util.function.Supplier.class),
                anyString()));

        dagger.Lazy<AutoTaskStackController> lazyController = () -> mMockStackController;

        mProxy = new CarWmShellProxy(mContext, lazyController, mMainHandler);
        mProxy.setHost(mMockHost);
        when(mMockHost.asBinder()).thenReturn(mMockBinder);
    }

    @org.junit.After
    public void tearDown() {
        if (mSession != null) {
            mSession.finishMocking();
        }
    }

    @Test
    public void updateDisplayIdsForUser_delegatesToHost() throws RemoteException {
        // Arrange
        int userId = 10;
        List<Integer> displayIds = List.of(0, 1);
        int[] displayIdArray = new int[]{0, 1};

        // Act
        mProxy.updateDisplayIdsForUser(userId, displayIds);

        // Assert
        verify(mMockHost).updateDisplayIdsForUser(eq(userId), eq(displayIdArray));
    }

    @Test
    public void startTransition_returnsBinderFromHost() throws RemoteException {
        // Arrange
        WindowContainerTransaction wct = new WindowContainerTransaction();
        IBinder transitionBinder = mock(IBinder.class);

        com.android.dx.mockito.inline.extended.ExtendedMockito.doAnswer(invocation -> {
            com.android.wm.shell.automotive.mumd.common.ShellSyncRunner.RemoteCall<?> call = invocation.getArgument(1);
            IStartTransitionResult resultCallback = new IStartTransitionResult.Stub() {
                @Override
                public void onResult(android.os.Bundle data) {
                }
            };
            doAnswer(hostInv -> {
                IStartTransitionResult cb = hostInv.getArgument(2);
                android.os.Bundle bundle = new android.os.Bundle();
                bundle.putBinder(IStartTransitionResult.KEY_CALLBACK_RESULT, transitionBinder);
                cb.onResult(bundle);
                return null;
            }).when(mMockHost).startTransition(eq(1), eq(wct), any());
            
            call.invoke(resultCallback);
            return transitionBinder;
        }).when(() -> com.android.wm.shell.automotive.mumd.common.ShellSyncRunner.sync(
                eq(mMainHandler),
                any(com.android.wm.shell.automotive.mumd.common.ShellSyncRunner.RemoteCall.class),
                anyString()));

        // Act
        IBinder result = mProxy.startTransition(1, wct);

        // Assert
        assertThat(result).isEqualTo(transitionBinder);
    }

    @Test
    public void addHandler_registersStubWithHost() throws RemoteException {
        // Arrange
        RemoteAutoTaskStackControllerImpl mockTHandler =
                mock(RemoteAutoTaskStackControllerImpl.class);

        // Act
        mProxy.addHandler(mockTHandler);

        // Assert
        verify(mMockHost).addHandler(any(ITransitionHandler.Stub.class));
    }

    @Test
    public void addHandler_startAnimation_delegatesToHandler() throws RemoteException {
        // Arrange
        RemoteAutoTaskStackControllerImpl mockTHandler =
                mock(RemoteAutoTaskStackControllerImpl.class);
        mProxy.addHandler(mockTHandler);
        ITransitionHandler.Stub capturedStub = captureRegisteredStub();
        IBinder transition = mock(IBinder.class);
        TransitionInfo info = mock(TransitionInfo.class);
        SurfaceControl.Transaction startT = mock(SurfaceControl.Transaction.class);
        SurfaceControl.Transaction finishT = mock(SurfaceControl.Transaction.class);

        // Act
        capturedStub.startAnimation(transition, info, startT, finishT, mock(IBinder.class));

        // Assert
        verify(mockTHandler).startAnimation(eq(transition), eq(info), eq(startT), eq(finishT),
                any());
    }

    @Test
    public void addHandler_onTransitionFinished_callsHostCallback() throws RemoteException {
        // Arrange
        RemoteAutoTaskStackControllerImpl mockTHandler =
                mock(RemoteAutoTaskStackControllerImpl.class);
        ITransitionFinishCallback mockFinishInterface = mock(ITransitionFinishCallback.class);
        IBinder mockFinishBinder = mock(IBinder.class);
        when(mockFinishBinder.queryLocalInterface(anyString())).thenReturn(mockFinishInterface);
        mProxy.addHandler(mockTHandler);
        ITransitionHandler.Stub capturedStub = captureRegisteredStub();
        capturedStub.startAnimation(mock(IBinder.class), mock(TransitionInfo.class),
                mock(SurfaceControl.Transaction.class), mock(SurfaceControl.Transaction.class),
                mockFinishBinder);
        ArgumentCaptor<Transitions.TransitionFinishCallback> finishCbCaptor =
                ArgumentCaptor.forClass(Transitions.TransitionFinishCallback.class);
        verify(mockTHandler).startAnimation(any(), any(), any(), any(), finishCbCaptor.capture());
        WindowContainerTransaction mockWct = mock(WindowContainerTransaction.class);

        // Act
        finishCbCaptor.getValue().onTransitionFinished(mockWct);

        // Assert
        verify(mockFinishInterface).onTransitionFinished(eq(mockWct), any());
    }

    @Test
    public void addHandler_onTransitionConsumed_delegatesToHandler() throws RemoteException {
        // Arrange
        RemoteAutoTaskStackControllerImpl mockTHandler =
                mock(RemoteAutoTaskStackControllerImpl.class);
        mProxy.addHandler(mockTHandler);
        ITransitionHandler.Stub capturedStub = captureRegisteredStub();
        IBinder transition = mock(IBinder.class);
        SurfaceControl.Transaction finishT = mock(SurfaceControl.Transaction.class);

        // Act
        capturedStub.onTransitionConsumed(transition, true, finishT);

        // Assert
        verify(mockTHandler).onTransitionConsumed(eq(transition), eq(true), eq(finishT));
    }

    @Test
    public void addHandler_mergeAnimation_delegatesToHandler() throws RemoteException {
        // Arrange
        RemoteAutoTaskStackControllerImpl mockTHandler =
                mock(RemoteAutoTaskStackControllerImpl.class);
        mProxy.addHandler(mockTHandler);
        ITransitionHandler.Stub capturedStub = captureRegisteredStub();
        IBinder transition = mock(IBinder.class);
        TransitionInfo info = mock(TransitionInfo.class);
        SurfaceControl.Transaction t = mock(SurfaceControl.Transaction.class);
        IBinder mergeTarget = mock(IBinder.class);

        // Act
        capturedStub.mergeAnimation(transition, info, t, mergeTarget, mock(IBinder.class));

        // Assert
        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mMainHandler).post(runnableCaptor.capture());
        runnableCaptor.getValue().run();
        verify(mockTHandler).mergeAnimation(eq(transition), eq(info), eq(t), eq(mergeTarget),
                any());
    }

    @Test
    public void createTask_delegatesToHostWithStub() throws RemoteException {
        // Arrange
        TaskCreationParams params = mock(TaskCreationParams.class);
        TaskListener listener = mock(TaskListener.class);
        TaskAppearedInfo info = mock(TaskAppearedInfo.class);

        when(mMockHost.createTask(eq(params), any(IBinder.class))).thenReturn(info);

        // Act
        TaskAppearedInfo result = mProxy.createTask(params, listener);

        // Assert
        verify(mMockHost).createTask(eq(params), any(IBinder.class));
        assertThat(result).isEqualTo(info);
    }

    @Test
    public void getRunningTasks_callsHostGetRunningTasks() throws RemoteException {
        // Arrange
        ArrayList<RunningTaskInfo> tasks = new ArrayList<>();
        when(mMockHost.getRunningTasks()).thenReturn(tasks);

        // Act
        List<RunningTaskInfo> result = mProxy.getRunningTasks();

        // Assert
        verify(mMockHost).getRunningTasks();
        assertThat(result).isEqualTo(tasks);
    }

    @Test
    public void getRunningTasks_withDisplayId_callsHostGetRunningTasks() throws RemoteException {
        // Arrange
        int displayId = 1;
        List<RunningTaskInfo> expectedTasks = new ArrayList<>();
        expectedTasks.add(new RunningTaskInfo());

        when(mMockHost.getRunningTasksForDisplay(displayId)).thenReturn(expectedTasks);

        // Act
        List<RunningTaskInfo> actualTasks = mProxy.getRunningTasks(displayId);

        // Assert
        assertThat(actualTasks).isEqualTo(expectedTasks);
        assertThat(actualTasks.size()).isEqualTo(1);
        verify(mMockHost).getRunningTasksForDisplay(displayId);
    }

    @Test
    public void getDisplayAreaLeash_returnsSurfaceControl() throws RemoteException {
        // Arrange
        SurfaceControl leash = mock(SurfaceControl.class);
        when(mMockHost.getDisplayAreaLeash(0)).thenReturn(leash);

        // Act
        SurfaceControl result = mProxy.getDisplayAreaLeash(0);

        // Assert
        verify(mMockHost).getDisplayAreaLeash(0);
        assertThat(result).isEqualTo(leash);
    }

    @Test
    public void getDisplayAreaInfo_returnsInfoFromHost() throws RemoteException {
        // Arrange
        DisplayAreaInfo info = mock(DisplayAreaInfo.class);
        when(mMockHost.getDisplayAreaInfo(0)).thenReturn(info);

        // Act
        DisplayAreaInfo result = mProxy.getDisplayAreaInfo(0);

        // Assert
        verify(mMockHost).getDisplayAreaInfo(0);
        assertThat(result).isEqualTo(info);
    }

    @Test
    public void onAutoDecorAdded_callHostOnAutoDecorAdded() throws RemoteException {
        // Arrange
        SurfaceControlViewHost.SurfacePackage mockSurfacePackage = mock(
                SurfaceControlViewHost.SurfacePackage.class);

        // Act
        mProxy.onAutoDecorAdded(mockSurfacePackage);

        // Assert
        verify(mMockHost).onAutoDecorAdded(mockSurfacePackage);
    }

    @Test
    public void onAutoDecorRemoved_callHostOnAutoDecorRemoved() throws RemoteException {
        // Arrange
        SurfaceControlViewHost.SurfacePackage mockSurfacePackage = mock(
                SurfaceControlViewHost.SurfacePackage.class);

        // Act
        mProxy.onAutoDecorRemoved(mockSurfacePackage);

        // Assert
        verify(mMockHost).onAutoDecorRemoved(mockSurfacePackage);
    }

    @Test
    public void hostMethod_whenRemoteException_returnsNull() throws RemoteException {
        // Arrange
        doThrow(new RemoteException()).when(mMockHost).getRunningTasks();

        // Act
        List<RunningTaskInfo> result = mProxy.getRunningTasks();

        // Assert
        assertThat(result).isNull();
    }

    private ITransitionHandler.Stub captureRegisteredStub() throws RemoteException {
        ArgumentCaptor<ITransitionHandler.Stub> stubCaptor =
                ArgumentCaptor.forClass(ITransitionHandler.Stub.class);
        verify(mMockHost).addHandler(stubCaptor.capture());
        return stubCaptor.getValue();
    }
}
