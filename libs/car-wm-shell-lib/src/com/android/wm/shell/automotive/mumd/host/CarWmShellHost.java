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
import static com.android.wm.shell.automotive.mumd.remote.internal.IStartTransitionResult.KEY_CALLBACK_RESULT;

import android.annotation.FlaggedApi;
import android.app.ActivityManager.RunningTaskInfo;
import android.content.Context;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.os.UserHandle;
import android.util.Log;
import android.util.SparseArray;
import android.view.SurfaceControl;
import android.view.SurfaceControlViewHost.SurfacePackage;
import android.window.DisplayAreaInfo;
import android.window.TaskAppearedInfo;
import android.window.TaskCreationParams;
import android.window.WindowContainerTransaction;
import android.window.WindowContainerTransactionCallback;

import androidx.annotation.GuardedBy;
import androidx.annotation.NonNull;

import com.android.internal.protolog.ProtoLog;
import com.android.wm.shell.RootTaskDisplayAreaOrganizer;
import com.android.wm.shell.ShellTaskOrganizer;
import static com.android.wm.shell.automotive.CarWmShellProtoLogGroups.CAR_WM_SHELL;
import static com.android.wm.shell.automotive.CarWmShellProtoLogGroups.CAR_WM_SHELL_DECOR;
import com.android.wm.shell.automotive.mumd.common.AutoWmShellUtils;
import com.android.wm.shell.automotive.mumd.remote.internal.ICarWmShellProxy;
import com.android.wm.shell.automotive.mumd.remote.internal.IStartTransitionResult;
import com.android.wm.shell.automotive.mumd.remote.internal.ITaskListener;
import com.android.wm.shell.automotive.mumd.remote.internal.ITransitionHandler;
import com.android.wm.shell.shared.annotations.ShellMainThread;
import com.android.wm.shell.transition.Transitions;

import java.util.ArrayList;
import java.util.List;

import javax.inject.Inject;

/**
 * A host that forwards requests from proxies to the wm-shell in MUMD scalable ui.
 *
 * The host can directly call methods on the wm-shell. The following is a list of wm-shell classes
 * that the host can currently connect to for proxies.
 * - Transitions, ShellTaskOrganizer, RootTaskDisplayAreaOrganizer
 */
@FlaggedApi(FLAG_ENABLE_MUMD_CAR_WM_SHELL)
public class CarWmShellHost extends ICarWmShellHost.Stub {
    private static final String TAG = CarWmShellHost.class.getSimpleName();

    private ShellTaskOrganizer mShellTaskOrganizer;
    private RootTaskDisplayAreaOrganizer mRootTaskDisplayAreaOrganizer;
    private Transitions mTransitions;
    private Handler mMainHandler;
    private AutoTransitionHandlerMediator mTransitionHandlerMediator;

    @GuardedBy("mLock")
    private RemoteCallbackList<ICarWmShellProxy> mProxies;
    @GuardedBy("mLock")
    private SparseArray<ProxyInfo> mProxyInfos;
    private Object mLock = new Object();
    private final Context mContext;

    @Inject
    public CarWmShellHost(Context context,
            ShellTaskOrganizer shellTaskOrganizer,
            RootTaskDisplayAreaOrganizer rootTaskDisplayAreaOrganizer,
            Transitions transitions,
            @ShellMainThread Handler mainHandler,
            AutoTransitionHandlerMediator transitionHandlerMediator) {
        mContext = context;
        mShellTaskOrganizer = shellTaskOrganizer;
        mRootTaskDisplayAreaOrganizer = rootTaskDisplayAreaOrganizer;
        mTransitions = transitions;
        mMainHandler = mainHandler;
        mTransitionHandlerMediator = transitionHandlerMediator;

        mProxies = new RemoteCallbackList<ICarWmShellProxy>();
        mProxyInfos = new SparseArray<>();
    }

    private void validateDisplayId(int displayId) {
        int callingUserId = UserHandle.getCallingUserId();
        if (callingUserId == UserHandle.USER_SYSTEM) {
            return;
        }
        int mainDisplayId = AutoWmShellUtils.getMainDisplayIdAssignedToUser(
                mContext, callingUserId);
        if (displayId != mainDisplayId) {
            throw new SecurityException("DisplayId " + displayId
                    + " is not assigned to calling user " + callingUserId
                    + " (assigned mainDisplayId is " + mainDisplayId + ")");
        }
    }

    /**
     * Updates the display IDs of the transition handler.
     *
     * The updated display IDs are used when selecting which transition handler to use in the
     * transition handler mediator.
     *
     * @param userId The user id for the transition handler
     * @param displayIds The display IDs of the occupant zone the user is logged into
     */
    @Override
    public void updateDisplayIdsForUser(int userId, int[] displayIds) {
        int callingUserId = UserHandle.getCallingUserId();
        if (userId != callingUserId) {
            throw new SecurityException("Calling userId " + callingUserId
                    + " does not match parameter userId " + userId);
        }
        List<Integer> displayIdList = new ArrayList<>();
        if (displayIds != null) {
            for (int id : displayIds) {
                displayIdList.add(id);
            }
        }
        mTransitionHandlerMediator.updateDisplayIdsForUser(userId, displayIdList);
    }

    /**
     * Adds a {@link SurfacePackage} to the collection managed for the calling user.
     *
     * This allows the host to track surface packages associated with a specific proxy so they
     * can be properly released and detached when the proxy dies or is removed.
     *
     * @param surfacePackage The surface package to be managed by the host.
     */
    @Override
    public void onAutoDecorAdded(SurfacePackage surfacePackage) {
        if (surfacePackage == null) {
            return;
        }
        int userId = UserHandle.getCallingUserId();
        ProtoLog.d(CAR_WM_SHELL_DECOR, "onAutoDecorAdded: userId=%d, surfacePackage=%s", userId,
                surfacePackage);
        synchronized (mLock) {
            if (mProxyInfos.contains(userId)) {
                mProxyInfos.get(userId).mAutoDecorHosts.add(new AutoDecorHost(surfacePackage));
            } else {
                ProtoLog.w(CAR_WM_SHELL_DECOR, "onAutoDecorAdded: No proxy found for userId=%d",
                        userId);
            }
        }
    }

    /**
     * Removes a {@link SurfacePackage} from the collection managed for the calling user.
     *
     * This stops the host from tracking the specified surface package for the proxy
     * associated with the calling user.
     *
     * @param surfacePackage The surface package to be removed from the host's management.
     */
    @Override
    public void onAutoDecorRemoved(SurfacePackage surfacePackage) {
        if (surfacePackage == null) {
            return;
        }
        int userId = UserHandle.getCallingUserId();
        ProtoLog.d(CAR_WM_SHELL_DECOR, "onAutoDecorRemoved : userId=%d, surfacePackage=%s", userId,
                surfacePackage);
        synchronized (mLock) {
            if (mProxyInfos.contains(userId)) {
                mProxyInfos.get(userId).mAutoDecorHosts.removeIf(
                        host -> host.mSurfacePackage.equals(surfacePackage));
            } else {
                ProtoLog.w(CAR_WM_SHELL_DECOR, "onAutoDecorRemoved: No proxy found for userId=%d",
                        userId);
            }
        }
    }

    /**
     * Registers a proxy for a specific user.
     *
     * This method tracks the {@link ICarWmShellProxy} associated with the given {@code userId},
     * initializes a {@link ProxyInfo} container for user-specific resources, and sets up a
     * death recipient to ensure proper cleanup if the proxy process terminates.
     *
     * @param userId The ID of the user associated with this proxy.
     * @param proxy The binder object representing the proxy interface.
     */
    @Override
    public void addProxy(int userId, IBinder proxy) {
        ProtoLog.d(CAR_WM_SHELL, "addProxy: userId=%d, proxy=%s", userId, proxy);
        int callingUserId = UserHandle.getCallingUserId();
        if (userId != callingUserId) {
            throw new SecurityException("Calling userId " + callingUserId
                    + " does not match parameter userId " + userId);
        }
        synchronized (mLock) {
            ICarWmShellProxy carWmShellProxy = ICarWmShellProxy.Stub.asInterface(proxy);
            mProxies.register(carWmShellProxy, userId);
            mProxyInfos.put(userId, new ProxyInfo());

            try {
                carWmShellProxy.asBinder().linkToDeath(
                        new DeathRecipient(userId), /* flags= */ 0);
            } catch (RemoteException re) {
                Log.e(TAG, "Failed to addProxy", re);
            }
        }
    }

    /**
     * Cleans up all host-side resources for the given user when its proxy is removed or disposed.
     *
     * This method removes the associated transition handler and performs a comprehensive cleanup
     * of user-specific resources including:
     * <ul>
     *     <li>Unregistering all task listeners from the shell task organizer.</li>
     *     <li>Detaching and releasing all surface packages (decor panels).</li>
     *     <li>Clearing launch roots and deleting root tasks via a synchronous window
     *     container transaction.</li>
     * </ul>
     *
     * @param userId The ID of the user whose proxy and resources should be cleaned up.
     */
    private void cleanupHostOnProxyRemoval(int userId) {
        ProxyInfo proxyInfo = null;
        synchronized (mLock) {
            mTransitionHandlerMediator.removeTransitionHandler(userId);
            proxyInfo = mProxyInfos.get(userId);
            if (proxyInfo == null) {
                return;
            }
            proxyInfo = ProxyInfo.copyFrom(proxyInfo);
            mProxyInfos.remove(userId);
        }

        // Remove task listeners
        for (RemoteTaskListenerWrapper listener : proxyInfo.mTaskListeners) {
            mShellTaskOrganizer.removeListener(listener);
        }

        // Remove decor panels
        for (AutoDecorHost autoDecorHost : proxyInfo.mAutoDecorHosts) {
            autoDecorHost.release();
        }

        // Remove task panels
        WindowContainerTransaction wct = new WindowContainerTransaction();
        for (TaskAppearedInfo info : proxyInfo.mRootTaskStackInfos) {
            // Clear launch root so no new tasks are launched into these root tasks
            wct.setLaunchRoot(info.getTaskInfo().token, null, null);
        }
        // Apply transaction synchronously to ensure WMS state is updated before deleting tasks
        mShellTaskOrganizer.applySyncTransaction(wct, getTransactionCallback(proxyInfo));
    }

    private WindowContainerTransactionCallback getTransactionCallback(ProxyInfo proxyInfo) {
        return new WindowContainerTransactionCallback() {
            @Override
            public void onTransactionReady(int id, @NonNull SurfaceControl.Transaction t) {
                t.apply();
                for (TaskAppearedInfo info : proxyInfo.mRootTaskStackInfos) {
                    mShellTaskOrganizer.deleteTask(info.getTaskInfo().token);
                }
            }
        };
    }

    /* For Transitions */
    /**
     * Delegates {@link Transitions#startTransition(int, WindowContainerTransaction,
     * Transitions.TransitionHandler)} from proxy to wm-shell.
     *
     * Since it needs to be executed on the main thread of the wm-shell, 'startTransition' is
     * posted into the main handler. The binder thread must wait until the main handler has
     * completed it.
     */
    @Override
    public void startTransition(int type, WindowContainerTransaction wct,
            IStartTransitionResult callback) {
        ProtoLog.d(CAR_WM_SHELL, "startTransition: type=%d wct=%s callingUid=%d", type, wct,
                Binder.getCallingUid());

        mMainHandler.post(() -> {
            IBinder transition = mTransitions.startTransition(type, wct,
                    mTransitionHandlerMediator);
            Bundle result = new Bundle();
            result.putBinder(KEY_CALLBACK_RESULT, transition);
            try {
                callback.onResult(result);
            } catch (RemoteException re) {
                Log.e(TAG, "Failed to startTransition.", re);
            }
        });
    }

    /**
     * Intercepts {@link Transitions#addHandler(Transitions.TransitionHandler)} from proxy and adds
     * this handler with calling user id to the transition handler mediator.
     *
     * @param handler The transition handler for the proxy
     */
    @Override
    public void addHandler(IBinder handler) {
        int userId = UserHandle.getCallingUserId();
        ITransitionHandler remoteHandler = ITransitionHandler.Stub.asInterface(handler);
        mTransitionHandlerMediator.addTransitionHandlerForUser(
                new AutoTransitionHandler(mMainHandler, remoteHandler), userId);

        ProtoLog.d(CAR_WM_SHELL, "addHandler: userId=%d handler=%s", userId, handler);
    }

    /* For ShellTaskOrganizer */

    /**
     * Delegates {@link ShellTaskOrganizer#createTask(TaskCreationParams,
     * ShellTaskOrganizer.TaskListener)} from proxy to the wm-shell.
     *
     * @param listener The task listener for the proxy. It is added to mTaskListeners with calling
     *                 user id so that host can remove it when the proxy is died.
     */
    @Override
    public TaskAppearedInfo createTask(TaskCreationParams params, IBinder listener) {
        ProtoLog.d(CAR_WM_SHELL, "createTask: name=%s displayId=%d", params.getName(),
                params.getDisplayId());
        validateDisplayId(params.getDisplayId());
        int userId = UserHandle.getCallingUserId();
        ITaskListener remoteListener = ITaskListener.Stub.asInterface(listener);
        RemoteTaskListenerWrapper remoteTaskListenerWrapper =
                new RemoteTaskListenerWrapper(remoteListener);
        synchronized (mLock) {
            if (mProxyInfos.contains(userId)) {
                mProxyInfos.get(userId).mTaskListeners.add(remoteTaskListenerWrapper);
            } else {
                ProtoLog.w(CAR_WM_SHELL, "createTask: No proxy found for userId=%d", userId);
            }
        }

        TaskAppearedInfo taskAppearedInfo = mShellTaskOrganizer.createTask(params,
                remoteTaskListenerWrapper);

        synchronized (mLock) {
            if (mProxyInfos.contains(userId)) {
                if (taskAppearedInfo == null) {
                    mProxyInfos.get(userId).mTaskListeners.remove(remoteTaskListenerWrapper);
                } else {
                    mProxyInfos.get(userId).mRootTaskStackInfos.add(taskAppearedInfo);
                }
            } else {
                ProtoLog.w(CAR_WM_SHELL, "createTask (post-create): No proxy found for userId=%d",
                        userId);
            }
        }
        return taskAppearedInfo;
    }

    /**
     * Delegates {@link ShellTaskOrganizer#getRunningTasks()} from proxy to the wm-shell.
     */
    @Override
    public List<RunningTaskInfo> getRunningTasks() {
        int callingUserId = UserHandle.getCallingUserId();
        List<RunningTaskInfo> tasks = mShellTaskOrganizer.getRunningTasks();
        if (callingUserId == UserHandle.USER_SYSTEM) {
            return tasks;
        }
        int mainDisplayId = AutoWmShellUtils.getMainDisplayIdAssignedToUser(
                mContext, callingUserId);
        List<RunningTaskInfo> filteredTasks = new ArrayList<>();
        for (RunningTaskInfo task : tasks) {
            if (task.displayId == mainDisplayId) {
                filteredTasks.add(task);
            }
        }
        return filteredTasks;
    }

    /**
     * Delegates {@link ShellTaskOrganizer#getRunningTasks(int)} from proxy to the wm-shell.
     */
    @Override
    public List<RunningTaskInfo> getRunningTasksForDisplay(int displayId) {
        validateDisplayId(displayId);
        return mShellTaskOrganizer.getRunningTasks(displayId);
    }

    /* For RootTaskDisplayAreaOrganizer */

    /**
     * Delegates {@link RootTaskDisplayAreaOrganizer#getDisplayAreaLeash(int)} from proxy to the
     * wm-shell.
     */
    @Override
    public SurfaceControl getDisplayAreaLeash(int displayId) {
        validateDisplayId(displayId);
        SurfaceControl sc = new SurfaceControl();
        SurfaceControl leash = mRootTaskDisplayAreaOrganizer.getDisplayAreaLeash(displayId);
        if (leash.isValid()) {
            sc.copyFrom(leash, "getDisplayAreaLeash");
        }
        return sc;
    }

    /**
     * Delegates {@link RootTaskDisplayAreaOrganizer#getDisplayAreaInfo(int)} from proxy to the
     * wm-shell.
     */
    @Override
    public DisplayAreaInfo getDisplayAreaInfo(int displayId) {
        validateDisplayId(displayId);
        return mRootTaskDisplayAreaOrganizer.getDisplayAreaInfo(displayId);
    }

    private class DeathRecipient implements IBinder.DeathRecipient {
        private int mUserId;

        DeathRecipient(int userId) {
            mUserId = userId;
        }

        @Override
        public void binderDied() {
            /**
             * If the Passenger SystemUI is terminated due to user logout or process kill,
             * it is necessary to clean up the panels associated with that user.
             */
            ProtoLog.d(CAR_WM_SHELL, "Proxy died. userId=%d", mUserId);
            cleanupHostOnProxyRemoval(mUserId);
        }
    }

    /**
     * Data class for proxy.
     */
    private static class ProxyInfo {
        List<TaskAppearedInfo> mRootTaskStackInfos;
        List<AutoDecorHost> mAutoDecorHosts;
        private List<RemoteTaskListenerWrapper> mTaskListeners;

        private ProxyInfo() {
            mRootTaskStackInfos = new ArrayList<>();
            mAutoDecorHosts = new ArrayList<>();
            mTaskListeners = new ArrayList<>();
        }

        private ProxyInfo(List<TaskAppearedInfo> rootTaskStackInfos,
                List<AutoDecorHost> autoDecorHosts,
                List<RemoteTaskListenerWrapper> taskListeners) {
            this.mRootTaskStackInfos = rootTaskStackInfos;
            this.mAutoDecorHosts = autoDecorHosts;
            this.mTaskListeners = taskListeners;
        }

        private static ProxyInfo copyFrom(ProxyInfo other) {
            return new ProxyInfo(new ArrayList<>(other.mRootTaskStackInfos),
                    new ArrayList<>(other.mAutoDecorHosts), new ArrayList<>(other.mTaskListeners));
        }
    }

    /**
     * A wrapper for {@link SurfacePackage} to manage its lifecycle on the host side.
     *
     * Note: This cleanup logic is typically handled on the client side (e.g., in
     * RemoteAutoDecorManager). However, this host-side implementation is necessary to ensure
     * proper cleanup if the remote proxy process terminates unexpectedly, preventing stale
     * surfaces from remaining in the WindowManager.
     */
    private static class AutoDecorHost {
        private final SurfacePackage mSurfacePackage;

        AutoDecorHost(SurfacePackage surfacePackage) {
            mSurfacePackage = surfacePackage;
        }

        void release() {
            if (mSurfacePackage == null) {
                return;
            }
            SurfaceControl viewSurface = mSurfacePackage.getSurfaceControl();
            SurfaceControl.Transaction t = new SurfaceControl.Transaction();
            t.reparent(viewSurface, null);
            t.apply();
            mSurfacePackage.release();
        }
    }
}
