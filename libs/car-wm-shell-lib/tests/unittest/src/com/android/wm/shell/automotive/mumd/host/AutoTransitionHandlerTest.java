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

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.os.Handler;
import android.os.IBinder;
import android.os.RemoteException;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.window.TransitionInfo;
import android.window.TransitionRequestInfo;
import android.window.WindowContainerTransaction;

import androidx.test.runner.AndroidJUnit4;

import com.android.wm.shell.automotive.Flags;
import com.android.wm.shell.automotive.mumd.remote.internal.ITransitionHandler;
import com.android.wm.shell.transition.Transitions.TransitionFinishCallback;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@RunWith(AndroidJUnit4.class)
@EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
public class AutoTransitionHandlerTest {

    private AutoTransitionHandler mAutoTransitionHandler;

    @Rule
    public SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock private ITransitionHandler mRemoteTransitionHandler;
    @Mock private Handler mMainHandler;
    @Mock private IBinder mTransitionToken;
    @Mock private TransitionInfo mInfo;
    @Mock private android.view.SurfaceControl.Transaction mStartTransaction;
    @Mock private android.view.SurfaceControl.Transaction mFinishTransaction;
    @Mock private TransitionFinishCallback mFinishCallback;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mAutoTransitionHandler = new AutoTransitionHandler(mMainHandler, mRemoteTransitionHandler);

        doAnswer(invocation -> {
            Runnable r = invocation.getArgument(0);
            r.run();
            return true;
        }).when(mMainHandler).postAtFrontOfQueue(any(Runnable.class));
    }

    @Test
    public void startAnimation_success() throws RemoteException {
        // Arrange
        when(mRemoteTransitionHandler.startAnimation(any(), any(), any(), any(), any()))
                .thenReturn(new com.android.wm.shell.automotive.mumd.remote.internal.StartAnimationResultForProxy(true, new android.view.SurfaceControl.Transaction(), new android.view.SurfaceControl.Transaction()));

        // Act
        boolean result = mAutoTransitionHandler.startAnimation(
                mTransitionToken, mInfo, mStartTransaction, mFinishTransaction, mFinishCallback);

        // Assert
        assertThat(result).isTrue();
        verify(mRemoteTransitionHandler).startAnimation(
                eq(mTransitionToken), eq(mInfo), eq(mStartTransaction),
                eq(mFinishTransaction), any());
    }

    @Test
    public void startAnimation_remoteException() throws RemoteException {
        // Arrange
        when(mRemoteTransitionHandler.startAnimation(any(), any(), any(), any(), any()))
                .thenThrow(new RemoteException());

        // Act
        boolean handled = mAutoTransitionHandler.startAnimation(mTransitionToken, mInfo,
                mStartTransaction, mFinishTransaction, mFinishCallback);

        // Assert
        assertThat(handled).isFalse();
    }

    @Test
    public void startAnimation_callbackExecution() throws RemoteException {
        // Arrange
        final ITransitionFinishCallback[] capturedBinder = new ITransitionFinishCallback[1];
        doAnswer(invocation -> {
            capturedBinder[0] =
                    ITransitionFinishCallback.Stub.asInterface(invocation.getArgument(4));
            return new com.android.wm.shell.automotive.mumd.remote.internal.StartAnimationResultForProxy(true, new android.view.SurfaceControl.Transaction(), new android.view.SurfaceControl.Transaction());
        }).when(mRemoteTransitionHandler).startAnimation(any(), any(), any(), any(), any());

        // Act
        mAutoTransitionHandler.startAnimation(mTransitionToken, mInfo, mStartTransaction,
                mFinishTransaction, mFinishCallback);

        WindowContainerTransaction wct = new WindowContainerTransaction();
        capturedBinder[0].onTransitionFinished(wct, null);

        // Assert
        verify(mMainHandler).postAtFrontOfQueue(any(Runnable.class));
        verify(mFinishCallback).onTransitionFinished(wct);
    }

    @Test
    public void mergeAnimation_callsRemoteAndExecutesCallback() throws RemoteException {
        // Arrange
        IBinder mergeTarget = mock(IBinder.class);
        ArgumentCaptor<IBinder> binderCaptor = ArgumentCaptor.forClass(IBinder.class);

        // Act
        mAutoTransitionHandler.mergeAnimation(mTransitionToken, mInfo,
                mStartTransaction, mergeTarget, mFinishCallback);

        // Assert
        verify(mRemoteTransitionHandler).mergeAnimation(
                eq(mTransitionToken), eq(mInfo), eq(mStartTransaction),
                eq(mergeTarget), binderCaptor.capture());

        ITransitionFinishCallback remoteCallback =
                ITransitionFinishCallback.Stub.asInterface(binderCaptor.getValue());

        WindowContainerTransaction wct = new WindowContainerTransaction();
        remoteCallback.onTransitionFinished(wct, null);

        verify(mFinishCallback).onTransitionFinished(wct);
    }

    @Test
    public void handleRequest_returnsWctFromRemote() throws RemoteException {
        // Arrange
        TransitionRequestInfo request = mock(TransitionRequestInfo.class);
        WindowContainerTransaction wct = new WindowContainerTransaction();
        when(mRemoteTransitionHandler.handleRequest(mTransitionToken, request)).thenReturn(wct);

        // Act
        WindowContainerTransaction result =
                mAutoTransitionHandler.handleRequest(mTransitionToken, request);

        // Assert
        assertThat(result).isEqualTo(wct);
        verify(mRemoteTransitionHandler).handleRequest(mTransitionToken, request);
    }

    @Test
    public void onTransitionConsumed_forwardsToRemote() throws RemoteException {
        // Arrange
        boolean aborted = true;

        // Act
        mAutoTransitionHandler.onTransitionConsumed(mTransitionToken, aborted, mFinishTransaction);

        // Assert
        verify(mRemoteTransitionHandler).onTransitionConsumed(
                mTransitionToken, aborted, mFinishTransaction);
    }
}
