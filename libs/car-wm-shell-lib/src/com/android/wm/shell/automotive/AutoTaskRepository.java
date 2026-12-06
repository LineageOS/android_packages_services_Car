/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.wm.shell.automotive;

import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.car.app.CarActivityManager;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.UserHandle;
import android.util.ArraySet;
import android.util.Log;
import android.util.Pair;
import android.util.SparseArray;
import android.view.Display;
import android.view.SurfaceControl;
import android.window.WindowContainerToken;

import com.android.server.utils.Slogf;
import com.android.wm.shell.ShellTaskOrganizer;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

// TODO(b/395767437): Add tasks related to fullscreen and multi window mode outside the root task

/**
 * Repository for tasks.
 *
 * <p>This class is responsible for storing and retrieving tasks. It also provides methods for
 * updating the repository when tasks are created, destroyed, or changed. This class also updates
 * CarService when tasks are created, destroyed or changed.
 */
public class AutoTaskRepository {

    private static final String TAG = "AutoTaskRepository";
    private static final boolean DBG = Log.isLoggable(TAG, Log.DEBUG);

    private final SparseArray<RootTaskStackInfo> mRootTaskStacks = new SparseArray<>();

    /**
     * Map of task id to surface control
     */
    private final SparseArray<SurfaceControl> mSurfaceControlMap = new SparseArray<>();

    private final SparseArray<float[]> mTaskCornerRadiiMap = new SparseArray<>();

    private final SparseArray<Pair<ActivityManager.RunningTaskInfo, SurfaceControl>>
            mPendingTasks = new SparseArray<>();

    private final SparseArray<ActivityManager.RunningTaskInfo> mRunningTasks =
            new SparseArray<>();

    /**
     * Map of task id to task info for tasks that are not part of any root task.
     */
    private final LinkedHashMap<Integer,
            ActivityManager.RunningTaskInfo> mAppTasksWithNoRootTaskParent = new LinkedHashMap<>();
    private final ArraySet<AutoAppTaskListener> mAutoTaskListeners = new ArraySet<>();
    private final ArraySet<RootTaskStackListener> mRootTaskStackListeners =
            new ArraySet<>();

    private final Context mContext;
    private final ShellTaskOrganizer mShellTaskOrganizer;

    // TODO(b/401349206): Move the task reporting outside of the Task Repository
    private CarActivityManager mCarActivityManager;

    /**
     * Cache of root tasks that have appeared before CarService is connected, to be reported
     * once CarService is available.
     */
    private final SparseArray<RootTaskStack> mPendingRootTasks = new SparseArray<>();

    /**
     * Map of displayId to barrier task token
     */
    private final SparseArray<WindowContainerToken> mDisplayToBarrierToken = new SparseArray<>();

    /**
     * Map of rootTaskId to per-root-task barrier task token
     */
    private final SparseArray<WindowContainerToken> mRootTaskToBarrierToken = new SparseArray<>();

    private final CarServiceProvider mCarServiceProvider;

    private final CarServiceProvider.CarServiceListener mCarServiceListener =
            new CarServiceProvider.CarServiceListener() {
                @Override
                public void onCarServiceConnectionChanged(boolean isConnected) {
                    if (isConnected) {
                        mCarActivityManager = mCarServiceProvider.getCarActivityManager();
                        onCarServiceConnectedLocked();
                    } else {
                        mCarActivityManager = null;
                    }
                }
            };

    public AutoTaskRepository(Context context, ShellTaskOrganizer shellTaskOrganizer,
            CarServiceProvider carServiceProvider) {
        mShellTaskOrganizer = shellTaskOrganizer;
        mContext = context;
        mCarServiceProvider = carServiceProvider;
        // register task monitor only for User 0. It is possible that AutoTaskRepository is created
        // for other users if system UI runs any process on any other users.
        if (UserHandle.getCallingUserId() == UserHandle.USER_SYSTEM) {
            mCarServiceProvider.addListener(mCarServiceListener);
        }
    }

    void dump(PrintWriter pw, String prefix) {
        pw.println(prefix + "TaskRepository:");
        for (int i = 0; i < mRootTaskStacks.size(); i++) {
            int rootTaskStackId = mRootTaskStacks.keyAt(i);
            RootTaskStackInfo info = mRootTaskStacks.valueAt(i);
            pw.println(prefix + "  Root task Id: " + rootTaskStackId
                    + ", Name:" + info.mRootTaskStack.getName());
            for (ActivityManager.RunningTaskInfo task : info.getTaskStack()) {
                pw.println(prefix + "     task Id: " + task.taskId + " visible: " + task.isVisible
                        + " user: " + task.userId + " name: "
                        + (task.topActivity != null ? task.topActivity.getClassName() : ""));
            }
        }
        pw.println(prefix + "  Tasks without RootTask:");
        for (ActivityManager.RunningTaskInfo task : getAppTasksWithNoRootTaskParent()) {
            pw.println(prefix + "     task Id: " + task.taskId + " visible: " + task.isVisible
                    + " user: " + task.userId + " name: "
                    + (task.topActivity != null ? task.topActivity.getClassName() : ""));
        }
    }

    @SuppressLint("MissingPermission")
    private void onCarServiceConnectedLocked() {
        Slogf.i(TAG, "onCarServiceConnectedLocked. mPendingTasks count %d. "
                + "mPendingRootTasks count %d", mPendingTasks.size(), mPendingRootTasks.size());

        if (mCarActivityManager == null) {
            // This should never happen since onCarServiceConnectedLocked is only called when
            // connection state is true and the managers should not be null.
            Slogf.w(TAG, "CarActivityManager is null in onCarServiceConnectedLocked");
            return;
        }

        mCarActivityManager.registerTaskMonitor();


        // TODO(b/392757141): Is this required? Do we need to query existing tasks and report
        // them on start?
        DisplayManager displayManager = mContext.getSystemService(DisplayManager.class);
        Display[] displays = displayManager.getDisplays();
        for (Display display : displays) {
            List<ActivityManager.RunningTaskInfo> taskInfos = mShellTaskOrganizer.getRunningTasks(
                    display.getDisplayId());
            for (ActivityManager.RunningTaskInfo taskInfo : taskInfos) {
                if (!mPendingTasks.contains(taskInfo.taskId)) {
                    mPendingTasks.put(taskInfo.taskId, new Pair<>(taskInfo, null));
                }
            }
        }


        for (int i = 0; i < mPendingTasks.size(); i++) {
            mCarActivityManager.onTaskAppeared(mPendingTasks.valueAt(i).first,
                    mPendingTasks.valueAt(i).second);
        }

        for (int i = 0; i < mPendingRootTasks.size(); i++) {
            mCarActivityManager.onRootTaskCreated(mPendingRootTasks.valueAt(i).getName(),
                    mPendingRootTasks.valueAt(i).getRootTaskInfo(),
                    mPendingRootTasks.valueAt(i).getRootTaskInfo().token.asBinder());
            mCarActivityManager.onRootTaskAppeared(mPendingRootTasks.valueAt(i).getName(),
                    mPendingRootTasks.valueAt(i).getRootTaskInfo(),
                    mPendingRootTasks.valueAt(i).getRootTaskInfo().token.asBinder());
        }

        // TODO(b/400851144): handle Car Service crash if required
        mPendingTasks.clear();
        mPendingRootTasks.clear();
    }

    /**
     * Returns the barrier token for the given displayId.
     */
    public WindowContainerToken getBarrierToken(int displayId) {
        return mDisplayToBarrierToken.get(displayId);
    }

    /**
     * Sets the barrier token for the given displayId.
     */
    public void setBarrierToken(int displayId, WindowContainerToken token) {
        mDisplayToBarrierToken.put(displayId, token);
    }

    /**
     * Removes the barrier token for the given displayId.
     */
    public void removeBarrierToken(int displayId) {
        mDisplayToBarrierToken.remove(displayId);
    }

    /**
     * Returns the per-root-task barrier token for the given rootTaskId.
     */
    public WindowContainerToken getRootTaskBarrierToken(int rootTaskId) {
        return mRootTaskToBarrierToken.get(rootTaskId);
    }

    /**
     * Sets the per-root-task barrier token for the given rootTaskId.
     */
    public void setRootTaskBarrierToken(int rootTaskId, WindowContainerToken token) {
        mRootTaskToBarrierToken.put(rootTaskId, token);
    }

    /**
     * Removes the per-root-task barrier token for the given rootTaskId.
     */
    public void removeRootTaskBarrierToken(int rootTaskId) {
        mRootTaskToBarrierToken.remove(rootTaskId);
    }

    SurfaceControl getSurfaceControl(ActivityManager.RunningTaskInfo taskInfo) {
        return mSurfaceControlMap.get(taskInfo.taskId);
    }

    SurfaceControl getSurfaceControl(int taskId) {
        return mSurfaceControlMap.get(taskId);
    }

    /** Stores the last set corner radii for a task leash. */
    public void setTaskCornerRadii(int taskId, float[] radii) {
        mTaskCornerRadiiMap.put(taskId, radii);
    }

    /** Returns the last set corner radii for a task leash, or null if never set. */
    @Nullable
    public float[] getTaskCornerRadii(int taskId) {
        return mTaskCornerRadiiMap.get(taskId);
    }

    List<ActivityManager.RunningTaskInfo> getTaskStack(RootTaskStack rootTaskStack) {
        if (!mRootTaskStacks.contains(rootTaskStack.getId())) return null;
        return mRootTaskStacks.get(rootTaskStack.getId()).getTaskStack();
    }

    // TODO(b/401349206): Refactor it. Save a mapping of task id and taskInfo and use that.
    ActivityManager.RunningTaskInfo getTaskInfo(int taskId) {
        if (mAppTasksWithNoRootTaskParent.get(taskId) != null) {
            return mAppTasksWithNoRootTaskParent.get(taskId);
        }

        for (int i = 0; i < mRootTaskStacks.size(); i++) {
            RootTaskStackInfo rootTaskStackInfo = mRootTaskStacks.valueAt(i);
            if (rootTaskStackInfo.getTaskInfo(taskId) != null) {
                return rootTaskStackInfo.getTaskInfo(taskId);
            }
        }

        return null;
    }

    /**
     * Returns RootTaskStack for root task stack Id.
     */
    RootTaskStack getRootTaskStack(int rootTaskStackId) {
        if (mRootTaskStacks.contains(rootTaskStackId)) {
            return mRootTaskStacks.get(rootTaskStackId).mRootTaskStack;
        }

        return null;
    }

    List<ActivityManager.RunningTaskInfo> getAppTasksWithNoRootTaskParent() {
        return new ArrayList<>(mAppTasksWithNoRootTaskParent.values());
    }

    SparseArray<ActivityManager.RunningTaskInfo> getRunningTasks() {
        return mRunningTasks;
    }

    void addOrUpdateTask(RootTaskStack rootTaskStack, ActivityManager.RunningTaskInfo taskInfo,
            SurfaceControl surfaceControl) {
        RootTaskStackInfo rootTaskStackInfo = mRootTaskStacks.get(rootTaskStack.getId());
        if (rootTaskStackInfo == null) {
            // Should not happen
            Slogf.e(TAG,
                    "addOrUpdateTask called for task %s, while RootTaskStack %s is not "
                            + "populated.", taskInfo, rootTaskStack);
            rootTaskStackInfo = new RootTaskStackInfo(rootTaskStack);
            mRootTaskStacks.put(rootTaskStack.getId(), rootTaskStackInfo);
        }

        rootTaskStackInfo.removeTask(taskInfo.taskId);
        rootTaskStackInfo.addOrUpdateTask(taskInfo.taskId, taskInfo);
        mSurfaceControlMap.append(taskInfo.taskId, surfaceControl);
        mRunningTasks.put(taskInfo.taskId, taskInfo);
    }

    void removeTask(RootTaskStack rootTaskStack, ActivityManager.RunningTaskInfo taskInfo) {
        RootTaskStackInfo rootTaskStackInfo = mRootTaskStacks.get(rootTaskStack.getId());
        if (rootTaskStackInfo == null) {
            // Should not happen
            Slogf.e(TAG,
                    "removeTask called for task %s, while RootTaskStack %s is not "
                            + "populated.", taskInfo, rootTaskStack);
            mSurfaceControlMap.remove(taskInfo.taskId);
            return;
        }

        rootTaskStackInfo.removeTask(taskInfo.taskId);
        mSurfaceControlMap.remove(taskInfo.taskId);
        mRunningTasks.remove(taskInfo.taskId);
    }

    /**
     * Updates task repository when new root task is created
     *
     * @param rootTaskStack new root task stack
     */
    void onRootTaskStackCreated(RootTaskStack rootTaskStack) {
        if (DBG) {
            Slogf.d(TAG, "onRootTaskStackCreated. RootTask Id %d. RootTask Name %s",
                    rootTaskStack.getId(), rootTaskStack.getName());
        }
        mRootTaskStacks.put(rootTaskStack.getId(), new RootTaskStackInfo(rootTaskStack));
        if (mCarActivityManager != null) {
            mCarActivityManager.onRootTaskCreated(rootTaskStack.getName(),
                    rootTaskStack.getRootTaskInfo(),
                    rootTaskStack.getRootTaskInfo().token.asBinder());
        } else {
            mPendingRootTasks.put(rootTaskStack.getRootTaskInfo().taskId, rootTaskStack);
        }
        mSurfaceControlMap.append(rootTaskStack.getRootTaskInfo().taskId, rootTaskStack.getLeash());

        for (RootTaskStackListener listener : mRootTaskStackListeners) {
            listener.onRootTaskStackAppeared(rootTaskStack);
        }
    }

    /**
     * Updates task repository when new root task is appeared
     *
     * @param rootTaskStack new root task stack
     */
    void onRootTaskStackAppeared(RootTaskStack rootTaskStack) {
        if (DBG) {
            Slogf.d(TAG, "onRootTaskStackAppeared. RootTask Id %d. RootTask Name %s",
                    rootTaskStack.getId(), rootTaskStack.getName());
        }
        mRootTaskStacks.put(rootTaskStack.getId(), new RootTaskStackInfo(rootTaskStack));
        if (mCarActivityManager != null) {
            mCarActivityManager.onRootTaskAppeared(rootTaskStack.getName(),
                    rootTaskStack.getRootTaskInfo(),
                    rootTaskStack.getRootTaskInfo().token.asBinder());
        } else {
            mPendingRootTasks.put(rootTaskStack.getRootTaskInfo().taskId, rootTaskStack);
        }
        mRunningTasks.put(rootTaskStack.getRootTaskInfo().taskId,
                rootTaskStack.getRootTaskInfo());
    }

    /**
     * Updates task repository when a root task is destroyed
     *
     * @param rootTaskStack the root task destroyed
     */
    void onRootTaskStackDestroyed(RootTaskStack rootTaskStack) {
        if (DBG) {
            Slogf.d(TAG, "onRootTaskStackDestroyed. RootTask Id %d. RootTask Name %s",
                    rootTaskStack.getId(), rootTaskStack.getName());
        }
        mRootTaskStacks.remove(rootTaskStack.getId());

        if (mCarActivityManager != null) {
            mCarActivityManager.onRootTaskVanished(rootTaskStack.getRootTaskInfo().taskId);
        } else {
            mPendingRootTasks.remove(rootTaskStack.getRootTaskInfo().taskId);
        }
        mSurfaceControlMap.remove(rootTaskStack.getRootTaskInfo().taskId);
        mTaskCornerRadiiMap.remove(rootTaskStack.getRootTaskInfo().taskId);
        mRunningTasks.remove(rootTaskStack.getRootTaskInfo().taskId);

        for (RootTaskStackListener listener : mRootTaskStackListeners) {
            listener.onRootTaskStackDestroyed(rootTaskStack);
        }
    }

    /**
     * Updates the task repository when a new task appeared  in a root task
     *
     * @param rootTaskStack where task appeared.
     * @param task          the task appeared.
     * @param leash         the leash of the task appeared.
     */
    @SuppressLint("MissingPermission")
    void onTaskAppeared(RootTaskStack rootTaskStack, ActivityManager.RunningTaskInfo task,
            SurfaceControl leash) {
        if (DBG) {
            Slogf.d(TAG, "onTaskAppeared. RootTask Id %d. TaskId %d. Name %s. user %d",
                    rootTaskStack.getId(), task.getTaskId(), rootTaskStack.getName(), task.userId);
        }
        addOrUpdateTask(rootTaskStack, task, leash);

        if (mCarActivityManager != null) {
            mCarActivityManager.onTaskAppeared(task, leash);
        } else {
            mPendingTasks.put(task.taskId, new Pair<>(task, leash));
        }

        for (AutoAppTaskListener listener: mAutoTaskListeners) {
            listener.onTaskAppeared(task);
        }
    }

    /**
     * Updates the task repository when a task info change
     *
     * @param rootTaskStack where task changed.
     * @param task          the task changed.
     */
    @SuppressLint("MissingPermission")
    void onTaskChanged(RootTaskStack rootTaskStack, ActivityManager.RunningTaskInfo task) {
        if (DBG) {
            Slogf.d(TAG, "onTaskChanged. RootTask Id %d. TaskId %d. Name %s. user %d",
                    rootTaskStack.getId(), task.getTaskId(), rootTaskStack.getName(), task.userId);
        }
        addOrUpdateTask(rootTaskStack, task, mSurfaceControlMap.get(task.taskId));

        if (mCarActivityManager != null) {
            mCarActivityManager.onTaskInfoChanged(task);
        } else {
            mPendingTasks.put(task.taskId,
                    new Pair<>(task, mSurfaceControlMap.get(task.taskId)));
        }

        for (AutoAppTaskListener listener: mAutoTaskListeners) {
            listener.onTaskChanged(task);
        }
    }

    /**
     * Updates the task repository when a task is vanished
     *
     * @param rootTaskStack where task vanished.
     * @param task          the task vanished.
     */
    @SuppressLint("MissingPermission")
    void onTaskVanished(RootTaskStack rootTaskStack, ActivityManager.RunningTaskInfo task) {
        if (DBG) {
            Slogf.d(TAG, "onTaskDestroyed. RootTask Id %d. TaskId %d. Name %s",
                    rootTaskStack.getId(), task.getTaskId(), rootTaskStack.getName());
        }
        removeTask(rootTaskStack, task);
        if (mCarActivityManager != null) {
            mCarActivityManager.onTaskVanished(task);
        } else {
            mPendingTasks.remove(task.taskId);
        }

        for (AutoAppTaskListener listener: mAutoTaskListeners) {
            listener.onTaskVanished(task);
        }
    }

    /**
     * Updates the task repository when a new task appeared.
     *
     * @param task          the task that appeared.
     * @param leash         the leash of the task that appeared.
     */
    @SuppressLint("MissingPermission")
    public void onTaskAppeared(ActivityManager.RunningTaskInfo task, SurfaceControl leash) {
        if (DBG) {
            Slogf.d(TAG, "onTaskAppeared. TaskId %d. user %d", task.getTaskId(), task.userId);
        }
        mAppTasksWithNoRootTaskParent.put(task.taskId, task);
        mSurfaceControlMap.put(task.taskId, leash);
        mRunningTasks.put(task.taskId, task);

        if (mCarActivityManager != null) {
            mCarActivityManager.onTaskAppeared(task, leash);
        } else {
            mPendingTasks.put(task.taskId, new Pair<>(task, leash));
        }

        for (AutoAppTaskListener listener: mAutoTaskListeners) {
            listener.onTaskAppeared(task);
        }
    }

    /**
     * Updates the task repository when a task info change
     *
     * @param task          the task that changed.
     */
    @SuppressLint("MissingPermission")
    public void onTaskChanged(ActivityManager.RunningTaskInfo task) {
        if (DBG) {
            Slogf.d(TAG, "onTaskChanged. TaskId %d. user %d", task.getTaskId(), task.userId);
        }

        mAppTasksWithNoRootTaskParent.remove(task.taskId);
        mAppTasksWithNoRootTaskParent.put(task.taskId, task);
        mRunningTasks.put(task.taskId, task);

        if (mCarActivityManager != null) {
            mCarActivityManager.onTaskInfoChanged(task);
        } else {
            mPendingTasks.put(task.taskId,
                    new Pair<>(task, mSurfaceControlMap.get(task.taskId)));
        }

        for (AutoAppTaskListener listener: mAutoTaskListeners) {
            listener.onTaskChanged(task);
        }
    }

    /**
     * Updates the task repository when a task is vanished
     *
     * @param task          the task that vanished.
     */
    @SuppressLint("MissingPermission")
    public void onTaskVanished(ActivityManager.RunningTaskInfo task) {
        if (DBG) {
            Slogf.d(TAG, "onTaskDestroyed. TaskId %d.", task.getTaskId());
        }

        mAppTasksWithNoRootTaskParent.remove(task.taskId);
        mSurfaceControlMap.remove(task.taskId);
        mRunningTasks.remove(task.taskId);

        if (mCarActivityManager != null) {
            mCarActivityManager.onTaskVanished(task);
        } else {
            mPendingTasks.remove(task.taskId);
        }

        for (AutoAppTaskListener listener: mAutoTaskListeners) {
            listener.onTaskVanished(task);
        }
    }

    // TODO(b/401349206): Expose this call once listener is moved to car-wm-shell
    void addAppTaskListener(AutoAppTaskListener autoAppTaskListener) {
        mAutoTaskListeners.add(autoAppTaskListener);
    }

    // TODO(b/401349206): Expose this call once listener is moved to car-wm-shell
    void removeAppTaskListener(AutoAppTaskListener autoAppTaskListener) {
        mAutoTaskListeners.remove(autoAppTaskListener);
    }

    // TODO(b/401349206): Expose this call once listener is moved to car-wm-shell
    interface AutoAppTaskListener {
        void onTaskAppeared(ActivityManager.RunningTaskInfo taskInfo);
        void onTaskChanged(ActivityManager.RunningTaskInfo taskInfo);
        void onTaskVanished(ActivityManager.RunningTaskInfo taskInfo);
    }

    /** Registers auto root task stack listener. */
    public void registerRootTaskStackListener(RootTaskStackListener listener) {
        mRootTaskStackListeners.add(listener);
    }

    /** Unregisters auto root task stack listener. */
    public void unregisterRootTaskStackListener(RootTaskStackListener listener) {
        mRootTaskStackListeners.remove(listener);
    }

    /** Returns a list of all current root task stacks. */
    public List<RootTaskStack> getRootTasks() {
        List<RootTaskStack> rootTasks = new ArrayList<>();
        for (int i = 0; i < mRootTaskStacks.size(); i++) {
            rootTasks.add(mRootTaskStacks.valueAt(i).mRootTaskStack);
        }
        for (int i = 0; i < mPendingRootTasks.size(); i++) {
            RootTaskStack pendingTask = mPendingRootTasks.valueAt(i);
            if (!rootTasks.contains(pendingTask)) {
                rootTasks.add(pendingTask);
            }
        }
        return rootTasks;
    }

    /**
     * Data class to hold the task stack for each root task.
     */
    static class RootTaskStackInfo {
        final RootTaskStack mRootTaskStack;
        // Using LinkedHashMap to keep the order in which task are inserted.
        private final LinkedHashMap<Integer,
                ActivityManager.RunningTaskInfo> mTaskStack = new LinkedHashMap<>();

        RootTaskStackInfo(RootTaskStack rootTaskStack) {
            mRootTaskStack = rootTaskStack;
        }

        void removeTask(int taskId) {
            mTaskStack.remove(taskId);
        }

        void addOrUpdateTask(int taskId, ActivityManager.RunningTaskInfo taskInfo) {
            mTaskStack.remove(taskId);
            mTaskStack.put(taskId, taskInfo);
        }

        List<ActivityManager.RunningTaskInfo> getTaskStack() {
            return new ArrayList<>(mTaskStack.values());
        }

        ActivityManager.RunningTaskInfo getTaskInfo(int taskId) {
            if (mRootTaskStack.getRootTaskInfo().taskId == taskId) {
                return mRootTaskStack.getRootTaskInfo();
            }
            return mTaskStack.get(taskId);
        }
    }
}
