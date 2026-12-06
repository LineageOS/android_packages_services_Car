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

import static android.view.Display.INVALID_DISPLAY;

import static com.android.wm.shell.automotive.Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL;
import static com.android.wm.shell.automotive.mumd.common.AutoWmShellUtils.getMainDisplayIdAssignedToUser;
import static com.android.wm.shell.automotive.mumd.common.AutoWmShellUtils.isDriverMUMDScalableUIEnabled;

import android.annotation.FlaggedApi;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.util.Log;
import android.util.SparseArray;
import android.view.SurfaceControl;
import android.window.TransitionInfo;
import android.window.TransitionInfo.Change;
import android.window.TransitionRequestInfo;
import android.window.WindowContainerTransaction;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.wm.shell.dagger.WMSingleton;
import com.android.wm.shell.shared.annotations.ShellMainThread;
import com.android.wm.shell.transition.TransitionDispatchState;
import com.android.wm.shell.transition.Transitions;
import com.android.wm.shell.transition.Transitions.TransitionFinishCallback;
import com.android.wm.shell.transition.Transitions.TransitionHandler;

import java.util.ArrayList;
import java.util.List;

import javax.inject.Inject;

/**
 * A mediator that manages and invokes registered transition handlers in MUMD scalable ui.
 *
 * Within a single transition, there may be changes triggered by different displays. However, in a
 * MUMD environment, each SysUI is designed to operate only on its own display. This class provides
 * the capability to determine and execute the appropriate transition handler, not by the transition
 * token, but based on the changes contained within the transition.
 */
@WMSingleton
public class AutoTransitionHandlerMediator implements TransitionHandler {
    private static final String TAG = AutoTransitionHandlerMediator.class.getSimpleName();
    private static final boolean DEBUG = Build.isDebuggable();

    private Context mContext;
    private Transitions mTransitions;
    private SparseArray<TransitionHandlerInfo> mAutoTransitionHandlers;
    private Boolean mStartAnimResult;
    private Object mLock = new Object();

    @Inject
    public AutoTransitionHandlerMediator(Context context, Transitions transitions,
            @ShellMainThread Handler mainHandler) {
        if (isDriverMUMDScalableUIEnabled()) {
            mContext = context;
            mTransitions = transitions;
            mAutoTransitionHandlers = new SparseArray<>();

            init();
        }
    }

    private void init() {
        if (DEBUG) {
            Log.d(TAG, "init transition mediator: addHandler");
        }
        mTransitions.addHandler(this);
    }

    /**
     * Adds a transition handler. This method is called when
     * {@link Transitions#addHandler(TransitionHandler)} is invoked from the Driver or Passenger
     * SysUI.
     *
     * @param handler The TransitionHandler for the user
     * @param userId User ID for adding a TransitionHandler
     */
    @FlaggedApi(FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void addTransitionHandlerForUser(TransitionHandler handler, int userId) {
        if (DEBUG) {
            Log.d(TAG, "addTransitionHandlerForUser: userId=" + userId + " handler=" + handler);
        }
        synchronized (mLock) {
            if (!mAutoTransitionHandlers.contains(userId)) {
                // The selection of which transition handler to execute is based on the user's
                // display IDs. However, due to timing, the display IDs of the occupant zone the
                // user belongs to may not be available when addHandler() is called. In such cases,
                // the user's main display is registered first during addHandler(), and the other
                // displays are updated later when onOccupantZoneConfigChanged() is called.
                int mainDisplayId = getMainDisplayIdAssignedToUser(mContext, userId);
                ArrayList<Integer> displayIds = new ArrayList<>();
                displayIds.add(mainDisplayId);
                mAutoTransitionHandlers.put(userId, new TransitionHandlerInfo(userId, displayIds,
                        handler));
            }
            TransitionHandlerInfo info = mAutoTransitionHandlers.get(userId);
            info.transitionHandler = handler;
        }
    }

    /**
     * Updates the display IDs for the TransitionHandler of Driver or Passengers.
     *
     * @param userId The user id for transition handler
     * @param displayIds The display IDs belonging to the user
     */
    @FlaggedApi(FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void updateDisplayIdsForUser(int userId, @NonNull List<Integer> displayIds) {
        synchronized (mLock) {
            if (!mAutoTransitionHandlers.contains(userId)) {
                Log.w(TAG, "No user to update display.");
                return;
            }
            TransitionHandlerInfo info = mAutoTransitionHandlers.get(userId);
            displayIds.removeIf(d -> info.displayIds.contains(d));
            info.displayIds.addAll(displayIds);
            if (DEBUG) {
                Log.d(TAG, "updateDisplayIdsForUser: displayIds=" + info.displayIds);
            }
        }
    }

    /**
     * Removes the user's Transition handler. This should be invoked when a passenger logs out or
     * when the SysUI is terminated.
     *
     * @param userId The user id for transitio handler
     */
    @FlaggedApi(FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    public void removeTransitionHandler(int userId) {
        synchronized (mLock) {
            mAutoTransitionHandlers.remove(userId);
        }
    }

    /**
     * Delegates {@link TransitionHandler#startAnimation(IBinder, TransitionInfo,
     * TransitionDispatchState, SurfaceControl.Transaction, SurfaceControl.Transaction,
     * TransitionFinishCallback)} to the appropriate transition handlers.
     *
     * A transition handler is selected if its display ID matches the display ID of a task in
     * Changes.
     *
     */
    @Override
    public boolean startAnimation(
            @NonNull IBinder transition, @NonNull TransitionInfo info,
            @NonNull SurfaceControl.Transaction startTransaction,
            @NonNull SurfaceControl.Transaction finishTransaction,
            @NonNull TransitionFinishCallback finishCallback) {
        if (DEBUG) {
            Log.d(TAG, "startAnimation: info=" + info);
        }
        mStartAnimResult = false;
        List<TransitionHandlerInfo> handlers = copyOfHandlers();
        for (TransitionHandlerInfo handler : handlers) {
            if (hasChangesForDisplayIds(info, handler.displayIds)) {
                // The result of startAnimation is combined with the previous result using
                // logical OR. In Transitions class, only one mediator is registered as the handler,
                // and a process is considered successful through this mediator if at least one of
                // its registered handlers has executed the animation.
                mStartAnimResult = handler.transitionHandler.startAnimation(transition, info,
                        startTransaction, finishTransaction, finishCallback) || mStartAnimResult;
            }
        }
        if (DEBUG) {
            Log.d(TAG, "    startAnimation mStartAnimResult=" + mStartAnimResult);
        }
        return mStartAnimResult;
    }

    /**
     * Delegates {@link TransitionHandler#mergeAnimation(IBinder, TransitionInfo,
     * SurfaceControl.Transaction, IBinder, TransitionFinishCallback)} to the appropriate
     * transition handlers.
     *
     * A transition handler is selected if its display ID matches the display ID of a task in
     * Changes.
     */
    @Override
    public void mergeAnimation(@NonNull IBinder transition, @NonNull TransitionInfo info,
            @NonNull SurfaceControl.Transaction startTransaction,
            @NonNull IBinder mergeTarget, @NonNull TransitionFinishCallback finishCallback) {
        if (DEBUG) {
            Log.d(TAG, "mergeAnimation: info=" + info);
        }
        List<TransitionHandlerInfo> handlers = copyOfHandlers();
        for (TransitionHandlerInfo handler : handlers) {
            if (hasChangesForDisplayIds(info, handler.displayIds)) {
                handler.transitionHandler.mergeAnimation(transition, info, startTransaction,
                        mergeTarget, finishCallback);
            }
        }
    }

    /**
     * Delegates {@link TransitionHandler#handleRequest(IBinder, TransitionRequestInfo)} to the
     * appropriate transition handler.
     *
     * A transition handler is selected if its display ID matches the display ID of a trigger task.
     */
    @Nullable
    @Override
    public WindowContainerTransaction handleRequest(@NonNull IBinder transition,
            @NonNull TransitionRequestInfo request) {
        if (DEBUG) {
            Log.d(TAG, "handleRequest: request=" + request);
        }
        List<TransitionHandlerInfo> handlers = copyOfHandlers();
        WindowContainerTransaction result = new WindowContainerTransaction();
        for (TransitionHandlerInfo handler : handlers) {
            if (canHandleRequest(request, handler.userId, handler.displayIds)) {
                WindowContainerTransaction wct =
                        handler.transitionHandler.handleRequest(transition, request);
                // Calls merge on all returned WCTs and returns the combined result as one.
                if (wct != null) {
                    try {
                        result.merge(wct, true);
                    } catch (IllegalArgumentException iae) {
                        Log.e(TAG, iae.getMessage(), iae);
                        return null;
                    }
                }
            }
        }
        return result;
    }

    /**
     * Delegates {@link TransitionHandler#onTransitionConsumed(IBinder, boolean,
     * SurfaceControl.Transaction)} to the all the transition handlers.
     *
     */
    @Override
    public void onTransitionConsumed(@NonNull IBinder transition, boolean aborted,
            @Nullable SurfaceControl.Transaction finishTransaction) {
        if (DEBUG) {
            Log.d(TAG, "onTransitionConsumed: transition=" + transition + " aborted=" + aborted);
        }
        List<TransitionHandlerInfo> handlers = copyOfHandlers();
        for (TransitionHandlerInfo handler : handlers) {
            handler.transitionHandler.onTransitionConsumed(transition, aborted, finishTransaction);
        }
    }

    // Checks if there is a change associated with the display ID.
    private boolean hasChangesForDisplayIds(TransitionInfo info, List<Integer> displayIds) {
        for (Change c : info.getChanges()) {
            if (c.getTaskInfo() == null && c.getEndDisplayId() == INVALID_DISPLAY) {
                continue;
            }
            for (int displayId : displayIds) {
                if (c.getTaskInfo() != null && c.getTaskInfo().displayId == displayId) {
                    if (DEBUG) {
                        Log.d(TAG, "hasChangesForDisplayIds: matched task display=" + displayId);
                    }
                    return true;
                }
                if (c.getEndDisplayId() == displayId) {
                    if (DEBUG) {
                        Log.d(TAG, "hasChangesForDisplayIds: matched end display, display="
                                + displayId);
                    }
                    return true;
                }
            }
        }

        for (int i = 0; i < info.getRootCount(); ++i) {
            int displayId = info.getRoot(i).getDisplayId();
            if (displayId != INVALID_DISPLAY && displayIds.contains(displayId)) {
                if (DEBUG) {
                    Log.d(TAG, "matched display via root: " + displayId);
                }
                return true;
            }
        }
        return false;
    }

    // Checks if there is a handler associated with the display ID of trigger task.
    private boolean canHandleRequest(TransitionRequestInfo request, int userId,
            List<Integer> displayIds) {
        if (request.getTriggerTask() == null) {
            if (DEBUG) {
                Log.d(TAG, "canHandleRequest trigger task is null, true: " + userId);
            }
            return true;
        }
        for (int displayId : displayIds) {
            if (request.getTriggerTask().displayId == displayId) {
                if (DEBUG) {
                    Log.d(TAG, "canHandleRequest display id is matched, true: " + userId
                            + " display id=" + displayId);
                }
                return true;
            }
        }
        return false;
    }

    // Copies handlers. Avoids lock contention when calling each handler.
    private List<TransitionHandlerInfo> copyOfHandlers() {
        ArrayList<TransitionHandlerInfo> list = new ArrayList<>();
        synchronized (mLock) {
            for (int i = 0; i < mAutoTransitionHandlers.size(); i++) {
                list.add(mAutoTransitionHandlers.valueAt(i));
            }
        }
        return list;
    }

    /**
     * A data class that stores information about the TransitionHandler. (user id, display ids)
     */
    private static class TransitionHandlerInfo {
        public int userId;
        public List<Integer> displayIds;
        @Nullable public TransitionHandler transitionHandler;

        TransitionHandlerInfo(int userId, List<Integer> displayIds,
                TransitionHandler transitionHandler) {
            this.userId = userId;
            this.displayIds = displayIds;
            this.transitionHandler = transitionHandler;
        }
    }
}
