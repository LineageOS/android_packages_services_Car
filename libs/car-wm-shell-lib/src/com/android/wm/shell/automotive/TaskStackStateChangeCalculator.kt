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

package com.android.wm.shell.automotive

import android.app.ActivityTaskManager.INVALID_TASK_ID
import android.graphics.Rect
import android.view.WindowManager
import android.window.TransitionInfo
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.Flags
import com.android.wm.shell.automotive.CarWmShellProtoLogGroups.CAR_WM_SHELL_TASK_STACK_CONTROLLER
import com.android.wm.shell.automotive.mumd.common.AutoWmShellUtils
import com.android.wm.shell.shared.TransitionUtil

/**
 * Calculates task stack changes based on what actually changed in window manager.
 * This is necessary because the WindowManager might make changes to task visibility (e.g.,
 * hiding a task stack) that were not explicitly requested by the client in the
 * [AutoTaskStackTransaction].
 * This class ensures that the internal [AutoTaskStackState] accurately reflects the current
 * state of the task stacks after a transition, handling cases where:
 * 1. A task stack becomes invisible due to a closing transition, even if it was not explicitly
 *    requested to be invisible by the client.
 * 2. A task stack becoming visible due to an app task launching inside it (this happens
 *    implicitly where core brings the task stack (or root task) to the front) even if it was
 *    not explicitly requested by the client.
 * 3. A requested task stack change is not included in the changes list because it either is
 *    already in the requested state or it has moved to a different state than what was
 *    requested.
 */
object TaskStackStateChangeCalculator {

    private class AccumulatedTaskStackChange(val taskStackId: Int) {
        var bounds: Rect? = null
        var transitionVisibility: Boolean? = null
        var requestedVisibility: Boolean? = null
        var layer: Int? = null
        var isBecomingEmpty: Boolean = false
    }

    fun calculate(
        taskStackMap: Map<Int, AutoTaskStack>,
        taskStackStateMap: Map<Int, AutoTaskStackState>,
        transitionChanges: List<TransitionInfo.Change>,
        requestedChanges: Map<Int, AutoTaskStackState>
    ): List<TaskStackStateChange> {
        val accumulators = mutableMapOf<Int, AccumulatedTaskStackChange>()

        // Step 1: Process and accumulate transition changes first
        for (change in transitionChanges) {
            val taskInfo = change.taskInfo ?: continue
            // task stack.
            val (taskStackId, isTaskStackChange) = when {
                taskStackMap.containsKey(taskInfo.taskId) -> taskInfo.taskId to true
                taskInfo.parentTaskId != INVALID_TASK_ID &&
                        taskStackMap.containsKey(taskInfo.parentTaskId)
                    -> taskInfo.parentTaskId to false
                else -> {
                    // This change is not for a known root task stack or its immediate child.
                    continue
                }
            }

            val acc = accumulators.getOrPut(taskStackId) { AccumulatedTaskStackChange(taskStackId) }

            if (isTaskStackChange) {
                // Determine visibility for root stack
                if (TransitionUtil.isClosingMode(change.mode)) {
                    acc.transitionVisibility = false
                } else if (TransitionUtil.isOpeningMode(change.mode)) {
                    acc.transitionVisibility = true
                } else {
                    acc.transitionVisibility = change.taskInfo?.isVisible
                }

                // Check for empty root task stack.
                // Note: When the last activity in a task is finishing (the task is vanishing),
                // `numActivities` might still report > 0 during the TRANSIT_CLOSE transition.
                // `topActivity` being null provides the reliable signal that the task is emptying.
                val isBecomingEmptyCondition =
                    taskInfo.numActivities == 0 ||
                        (Flags.enableAutoTaskStackController() && taskInfo.topActivity == null)
                if (TransitionUtil.isClosingMode(change.mode) && isBecomingEmptyCondition) {
                    acc.isBecomingEmpty = true
                    ProtoLog.i(
                        CAR_WM_SHELL_TASK_STACK_CONTROLLER,
                        "Root task stack %d became empty",
                        taskStackId
                    )
                }
            } else {
                // Opening child task forces parent to become visible
                if (TransitionUtil.isOpeningMode(change.mode) ||
                    (AutoWmShellUtils.isMUMDScalableUIEnabled() &&
                            change.mode == WindowManager.TRANSIT_CHANGE &&
                            (taskStackStateMap[taskStackId]
                                ?.isAboveBarrier ?: false) != taskInfo.isVisible)) {
                    acc.transitionVisibility = true
                }

                // Closing child task checks if the parent task becomes empty
                if (TransitionUtil.isClosingMode(change.mode) && taskInfo.parentTaskHasNoContent) {
                    acc.isBecomingEmpty = true
                    acc.transitionVisibility = false
                    ProtoLog.i(
                        CAR_WM_SHELL_TASK_STACK_CONTROLLER,
                        "Parent task stack %d became empty due to child task %d closing",
                        taskStackId,
                        taskInfo.taskId
                    )
                }
            }
        }

        // Step 2: Merge client-requested changes into the accumulators
        for ((taskStackId, requestedState) in requestedChanges) {
            val acc = accumulators.getOrPut(taskStackId) {
                AccumulatedTaskStackChange(taskStackId)
            }
            acc.bounds = acc.bounds ?: requestedState.bounds
            acc.requestedVisibility = acc.requestedVisibility ?: requestedState.isAboveBarrier
            acc.layer = acc.layer ?: requestedState.layer
        }

        // Step 3: Reconcile accumulators with base states and build final changes
        val taskStackChanges = mutableListOf<TaskStackStateChange>()
        for (acc in accumulators.values) {
            val taskStackId = acc.taskStackId
            val taskStack = taskStackMap[taskStackId] ?: continue
            val baseState = taskStackStateMap[taskStackId] ?: AutoTaskStackState(
                isAboveBarrier = false,
                layer = AutoTaskStackController.UNKNOWN_Z_LAYER
            )

            // Calculate final visibility:
            // - If calculated via transition: use transition visibility.
            // - If requested by client but missing from transition: reconcile against actual WM visibility.
            // - Otherwise, fallback to the current base state visibility.
            val finalVisibility = if (acc.transitionVisibility != null) {
                acc.transitionVisibility!!
            } else if (acc.requestedVisibility != null) {
                val actualWmVisibility =
                    (taskStack as? RootTaskStack)?.rootTaskInfo?.isVisible ?: false
                if (acc.requestedVisibility == actualWmVisibility) {
                    acc.requestedVisibility!!
                } else {
                    actualWmVisibility
                }
            } else {
                baseState.isAboveBarrier
            }

            val finalLayer = acc.layer ?: baseState.layer
            val finalBounds = acc.bounds ?: baseState.bounds

            val finalState = AutoTaskStackState(finalBounds, finalVisibility, finalLayer)

            val isStateChanged = finalVisibility != baseState.isAboveBarrier ||
                    finalLayer != baseState.layer ||
                    finalBounds != baseState.bounds

            val isBecomingEmpty = acc.isBecomingEmpty

            if (isStateChanged || isBecomingEmpty) {
                val reason = when {
                    isBecomingEmpty -> "task stack became empty"
                    acc.transitionVisibility != null &&
                        finalVisibility != baseState.isAboveBarrier ->
                        "visibility changed to $finalVisibility due to transition mode"
                    acc.requestedVisibility != null &&
                        finalVisibility != baseState.isAboveBarrier ->
                        "visibility reconciled to actual WM visibility " +
                            "$finalVisibility (requested ${acc.requestedVisibility})"
                    finalLayer != baseState.layer -> "layer changed to $finalLayer"
                    finalBounds != baseState.bounds -> "bounds changed to $finalBounds"
                    else -> "state change"
                }
                ProtoLog.i(
                    CAR_WM_SHELL_TASK_STACK_CONTROLLER,
                    "Reconciled task stack change for %d (%s), reason: %s, " +
                        "visibility: %b, layer: %d, bounds: %s",
                    taskStackId,
                    taskStackMap[taskStackId]?.name ?: "",
                    reason,
                    finalVisibility,
                    finalLayer,
                    finalBounds.toString()
                )

                taskStackChanges.add(
                    TaskStackStateChange(
                        taskId = taskStackId,
                        state = finalState,
                        isBecomingEmpty = isBecomingEmpty
                    )
                )
            }
        }

        return taskStackChanges
    }
}
