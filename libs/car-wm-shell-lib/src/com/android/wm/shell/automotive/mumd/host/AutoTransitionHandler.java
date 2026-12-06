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

import static com.android.wm.shell.automotive.Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL;

import android.annotation.FlaggedApi;
import android.os.Handler;
import android.os.IBinder;
import android.os.RemoteException;
import android.util.Log;
import android.view.SurfaceControl;
import android.window.TransitionInfo;
import android.window.TransitionRequestInfo;
import android.window.WindowContainerTransaction;


import com.android.wm.shell.automotive.mumd.remote.internal.ITransitionHandler;
import com.android.wm.shell.automotive.mumd.remote.internal.StartAnimationResultForProxy;
import com.android.wm.shell.automotive.mumd.remote.internal.TransitionsProxy;
import com.android.wm.shell.transition.Transitions.TransitionFinishCallback;
import com.android.wm.shell.transition.Transitions.TransitionHandler;

/**
 * A TransitionHandler for the proxy side, created on the host side.
 *
 * When {@link TransitionsProxy#addHandler(TransitionHandler)}
 * is called on the proxy side, it is created on the host side and wraps the proxy's
 * ITransitionHandler object. See {@link AutoTransitionHandlerMediator}.
 */
@FlaggedApi(FLAG_ENABLE_MUMD_CAR_WM_SHELL)
public class AutoTransitionHandler implements TransitionHandler {
    private static final String TAG = AutoTransitionHandler.class.getSimpleName();

    private ITransitionHandler mRemoteTransitionHandler;
    private Handler mMainHandler;

    public AutoTransitionHandler(Handler mainHandler, ITransitionHandler remoteTransitionHandler) {
        mRemoteTransitionHandler = remoteTransitionHandler;
        mMainHandler = mainHandler;
    }

    @Override
    public boolean startAnimation(IBinder transition, TransitionInfo info,
            SurfaceControl.Transaction startTransaction,
            SurfaceControl.Transaction finishTransaction,
            TransitionFinishCallback finishCallback) {
        try {
            StartAnimationResultForProxy result = mRemoteTransitionHandler.startAnimation(
                    transition, info, startTransaction, finishTransaction,
                    transformToMergedFinishTransitionCallback(finishCallback, finishTransaction));
            if (!result.consumed()) {
                startTransaction.merge(result.startTransaction());
                finishTransaction.merge(result.finishTransaction());
            }
            return result.consumed();
        } catch (RemoteException re) {
            Log.e(TAG, "Failed to startAnimation", re);
            return false;
        }
    }

    @Override
    public void mergeAnimation(IBinder transition, TransitionInfo info,
            SurfaceControl.Transaction startTransaction, IBinder mergeTarget,
            TransitionFinishCallback finishCallback) {
        try {
            mRemoteTransitionHandler.mergeAnimation(transition, info, startTransaction, mergeTarget,
                    transformToMergedFinishTransitionCallback(finishCallback, null));
        } catch (RemoteException re) {
            Log.e(TAG, "Failed to mergeAnimation", re);
        }
    }

    private IBinder transformToMergedFinishTransitionCallback(
            TransitionFinishCallback finishCallback, SurfaceControl.Transaction finishTransaction) {
        return new ITransitionFinishCallback.Stub() {
            public void onTransitionFinished(WindowContainerTransaction wct,
                    SurfaceControl.Transaction finishTransactionFromProxy) {
                mMainHandler.postAtFrontOfQueue(() -> {
                    if (finishTransaction != null && finishTransactionFromProxy != null) {
                        finishTransaction.merge(finishTransactionFromProxy);
                    }
                    finishCallback.onTransitionFinished(wct);
                });
            }
        };
    }

    @Override
    public WindowContainerTransaction handleRequest(IBinder transition,
            TransitionRequestInfo request) {
        try {
            return mRemoteTransitionHandler.handleRequest(transition, request);
        } catch (RemoteException re) {
            Log.e(TAG, "Failed to handleRequest", re);
            return null;
        }
    }

    @Override
    public void onTransitionConsumed(IBinder transition, boolean aborted,
            SurfaceControl.Transaction finishTransaction) {
        try {
            SurfaceControl.Transaction finishTransactionFromProxy =
                    mRemoteTransitionHandler.onTransitionConsumed(
                            transition, aborted, finishTransaction);
            if (finishTransactionFromProxy != null) {
                finishTransaction.merge(finishTransactionFromProxy);
            }
        } catch (RemoteException re) {
            Log.e(TAG, "Failed to onTransitionConsumed", re);
        }
    }
}
