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

import static com.android.wm.shell.automotive.Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL;
import static com.android.wm.shell.automotive.mumd.common.AutoWmShellUtils.copyTransaction;
import static com.android.wm.shell.automotive.mumd.common.AutoWmShellUtils.getSyncResult;
import static com.android.wm.shell.automotive.mumd.common.ShellSyncRunner.sync;

import android.annotation.FlaggedApi;
import android.app.ActivityManager.RunningTaskInfo;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.RemoteException;
import android.util.Log;
import android.view.SurfaceControl;
import android.view.SurfaceControlViewHost.SurfacePackage;
import android.window.DisplayAreaInfo;
import android.window.TaskAppearedInfo;
import android.window.TaskCreationParams;
import android.window.TransitionInfo;
import android.window.TransitionRequestInfo;
import android.window.WindowContainerTransaction;

import com.android.wm.shell.ShellTaskOrganizer.TaskListener;
import com.android.wm.shell.automotive.AutoTaskStackController;
import com.android.wm.shell.automotive.mumd.host.ICarWmShellHost;
import com.android.wm.shell.automotive.mumd.host.ITransitionFinishCallback;
import com.android.wm.shell.automotive.mumd.remote.RemoteAutoTaskStackControllerImpl;
import com.android.wm.shell.dagger.WMSingleton;
import com.android.wm.shell.shared.annotations.ShellMainThread;
import com.android.wm.shell.transition.Transitions.TransitionHandler;

import dagger.Lazy;

import java.util.List;

import javax.inject.Inject;

/**
 * A proxy that implements binder routing to the host. (for wm-shell)
 *
 * While SysUI operates with the scalable UI library and car-wm-shell, there is only one instance of
 * wm-shell system-wide. To integrate with wm-shell, the proxy routes the necessary calls to the
 * host, which acts as a wrapper, for wm-shell via binder.
 *
 */
@FlaggedApi(FLAG_ENABLE_MUMD_CAR_WM_SHELL)
@WMSingleton
public class CarWmShellProxy extends ICarWmShellProxy.Stub {
    private static final String TAG = CarWmShellProxy.class.getSimpleName();
    private static final boolean DEBUG = Build.isDebuggable();

    private Context mContext;
    private ICarWmShellHost mHost;
    private Handler mMainHandler;
    private Lazy<AutoTaskStackController> mAutoTaskStackController;

    @Inject
    public CarWmShellProxy(Context context,
            Lazy<AutoTaskStackController> autoTaskStackController,
            @ShellMainThread Handler mainHandler) {
        mContext = context;
        mAutoTaskStackController = autoTaskStackController;
        mMainHandler = mainHandler;
    }

    /**
     * Sets the host for the proxy.
     */
    public void setHost(ICarWmShellHost host) {
        mHost = host;
        if (DEBUG) {
            Log.d(TAG, "setHost: host=" + host + " mHost=" + mHost);
        }
        // RemoteAutoTaskStackController is initialized when host is connected.
        // AutoTaskStackController implements AutoShellInitializable, but AutoShellInitializer is
        // not added to shell init in passenger side. So we need to call that directly at the
        // appropriate location. When this method is called, Transitions#addHandler() is invoked and
        // the TransitionHandler is registered with the mediator.
        ((RemoteAutoTaskStackControllerImpl) mAutoTaskStackController.get()).initialize();
    }

    /**
     * Calls the host to update the display IDs for the user on the proxy side.
     *
     * @param userId The user id for the displayIds
     * @param displayIds The list of display id for user
     */
    public void updateDisplayIdsForUser(int userId, List<Integer> displayIds) {
        if (mHost != null) {
            try {
                int[] displayIdArray = null;
                if (displayIds != null) {
                    displayIdArray = new int[displayIds.size()];
                    for (int i = 0; i < displayIds.size(); i++) {
                        displayIdArray[i] = displayIds.get(i);
                    }
                }
                mHost.updateDisplayIdsForUser(userId, displayIdArray);
            } catch (RemoteException re) {
                Log.e(TAG, "Failed to updateDisplayIdsForUser", re);
            }
        }
    }

    // Routing call to the host - Start
    /* For Transitions */
    /**
     * Starts a transition.
     */
    public IBinder startTransition(int type, WindowContainerTransaction wct) {
        if (DEBUG) {
            Log.d(TAG, "startTransition: displayId=" + mContext.getDisplayId());
        }
        return sync(mMainHandler,
                resultCallback -> mHost.startTransition(type, wct, resultCallback),
                "CarWmShellProxy#startTransition");
    }

    /**
     * Adds a transition handler.
     */
    public void addHandler(TransitionHandler transitionHandler) {
        try {
            mHost.addHandler(new ITransitionHandler.Stub() {
                @Override
                public StartAnimationResultForProxy startAnimation(
                        IBinder transition,
                        TransitionInfo info,
                        SurfaceControl.Transaction startTransaction,
                        SurfaceControl.Transaction finishTransaction,
                        IBinder finishCallback) {
                    if (DEBUG) {
                        Log.d(TAG, "startAnimation: info.id=" + info.getDebugId() + " changes="
                                + info.getChanges());
                    }

                    boolean consumed = getSyncResult(mMainHandler,
                            () -> transitionHandler.startAnimation(transition, info,
                                    startTransaction, finishTransaction,
                                    wct -> onTransitionFinished(finishCallback, wct,
                                            finishTransaction)),
                            "startAnimation");
                    return new StartAnimationResultForProxy(consumed, startTransaction,
                            finishTransaction);
                }

                @Override
                public void mergeAnimation(IBinder transition, TransitionInfo info,
                        SurfaceControl.Transaction startTransaction, IBinder mergeTarget,
                        IBinder finishCallback) {
                    if (DEBUG) {
                        Log.d(TAG, "mergeAnimation: info=" + info);
                    }
                    mMainHandler.post(() -> transitionHandler.mergeAnimation(transition, info,
                            startTransaction, mergeTarget,
                            wct -> onTransitionFinished(finishCallback, wct, null)));
                }

                @Override
                public WindowContainerTransaction handleRequest(IBinder transition,
                        TransitionRequestInfo request) {
                    return transitionHandler.handleRequest(transition, request);
                }

                @Override
                public SurfaceControl.Transaction onTransitionConsumed(IBinder transition,
                        boolean aborted, SurfaceControl.Transaction finishTransaction) {
                    return getSyncResult(mMainHandler,
                            () -> {
                                transitionHandler.onTransitionConsumed(
                                        transition, aborted, finishTransaction);
                                return copyTransaction(finishTransaction);
                            }, "onTransitionConsumed");
                }
            });
        } catch (RemoteException re) {
            Log.e(TAG, "Failed to addHandler", re);
        }
    }

    private void onTransitionFinished(IBinder finishCallback, WindowContainerTransaction wct,
            SurfaceControl.Transaction finishTransaction) {
        ITransitionFinishCallback finishCallbackInterface =
                ITransitionFinishCallback.Stub.asInterface(finishCallback);
        try {
            finishCallbackInterface.onTransitionFinished(wct, copyTransaction(finishTransaction));
        } catch (RemoteException re) {
            Log.e(TAG, "Failed to onTransitionFinished.", re);
        }
    }

    /* For ShellTaskOrganizer */
    /**
     * Creates a task.
     */
    public TaskAppearedInfo createTask(
            TaskCreationParams params, TaskListener listener) {
        try {
            return mHost.createTask(params, new ITaskListener.Stub() {
                @Override
                public void onTaskAppeared(RunningTaskInfo taskInfo, SurfaceControl leash) {
                    listener.onTaskAppeared(taskInfo, leash);
                }

                @Override
                public void onTaskInfoChanged(RunningTaskInfo taskInfo) {
                    listener.onTaskInfoChanged(taskInfo);
                }

                @Override
                public void onTaskVanished(RunningTaskInfo taskInfo) {
                    listener.onTaskVanished(taskInfo);
                }

                @Override
                public void onBackOnTaskRoot(RunningTaskInfo taskInfo,
                        boolean isFromMoveActivityTaskToBack, boolean isOptInOnBackInvoked,
                        boolean hasOpaqueSibling) {
                    listener.onBackOnTaskRoot(taskInfo, isFromMoveActivityTaskToBack,
                            isOptInOnBackInvoked, hasOpaqueSibling);
                }

                @Override
                public void reparentChildSurfaceToTask(int taskId, SurfaceControl sc,
                        SurfaceControl.Transaction t) {
                    listener.reparentChildSurfaceToTask(taskId, sc, t);
                }
            });
        } catch (RemoteException re) {
            Log.e(TAG, "Failed to createTask", re);
            return null;
        }
    }

    /**
     * Gets running tasks.
     */
    public List<RunningTaskInfo> getRunningTasks() {
        try {
            return mHost.getRunningTasks();
        } catch (RemoteException re) {
            Log.e(TAG, "Failed to getRunningTasks", re);
            return null;
        }
    }

    /**
     * Gets running tasks for a specific display.
     */
    public List<RunningTaskInfo> getRunningTasks(int displayId) {
        try {
            return mHost.getRunningTasksForDisplay(displayId);
        } catch (RemoteException re) {
            Log.e(TAG, "Failed to getRunningTasksForDisplay", re);
            return null;
        }
    }

    /* For RootTaskDisplayAreaOrganizer */
    /**
     * Gets the display area leash.
     */
    public SurfaceControl getDisplayAreaLeash(int displayId) {
        try {
            return mHost.getDisplayAreaLeash(displayId);
        } catch (RemoteException re) {
            Log.e(TAG, "Failed to getDisplayAreaLeash", re);
            return null;
        }
    }

    /**
     * Gets the display area info.
     */
    public DisplayAreaInfo getDisplayAreaInfo(int displayId) {
        try {
            return mHost.getDisplayAreaInfo(displayId);
        } catch (RemoteException re) {
            Log.e(TAG, "Failed to getDisplayAreaInfo", re);
            return null;
        }
    }

    /* For DecorPanel */
    /**
     * Adds a {@link SurfacePackage} to the host for rendering. This is typically used by the
     * DecorPanel to display window decorations or overlays managed by the host.
     *
     * @param surfacePackage The surface package to be added.
     */
    public void onAutoDecorAdded(SurfacePackage surfacePackage) {
        try {
            mHost.onAutoDecorAdded(surfacePackage);
        } catch (RemoteException re) {
            Log.e(TAG, "Failed to onAutoDecorAdded", re);
        }
    }

    /**
     * Removes a {@link SurfacePackage} from the host. This is typically used to clean up
     * window decorations or overlays previously added via {@link #onAutoDecorAdded}.
     *
     * @param surfacePackage The surface package to be removed.
     */
    public void onAutoDecorRemoved(SurfacePackage surfacePackage) {
        try {
            mHost.onAutoDecorRemoved(surfacePackage);
        } catch (RemoteException re) {
            Log.e(TAG, "Failed to onAutoDecorRemoved", re);
        }
    }
    // Routing call to the host - End
}
