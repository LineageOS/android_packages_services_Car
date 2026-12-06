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

package com.android.wm.shell.automotive.visibilitybarrier

import android.app.ActivityManager
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.testing.AndroidTestingRunner
import android.view.Display.DEFAULT_DISPLAY
import android.view.SurfaceControl
import android.window.TaskAppearedInfo
import android.window.TaskCreationParams
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import android.window.WindowContainerTransaction.HierarchyOp.HIERARCHY_OP_TYPE_REORDER
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.automotive.AutoTaskRepository
import com.android.wm.shell.automotive.CarWmShellTestCase
import com.android.wm.shell.automotive.Flags.FLAG_ENABLE_ROOT_TASK_VISIBILITY_BARRIER
import com.android.wm.shell.automotive.utility.TestRunningTaskInfoBuilder
import com.android.wm.shell.automotive.utility.TestShellExecutor
import com.android.wm.shell.common.ShellExecutor
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mock
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when` as whenever
import org.mockito.kotlin.argumentCaptor

/**
 * Unit tests for [RootTaskLevelBarrierController].
 *
 * Build/Install/Run:
 *  atest CarWMShellUnitTests:RootTaskLevelBarrierControllerTest
 */
@SmallTest
@RunWith(AndroidTestingRunner::class)
class RootTaskLevelBarrierControllerTest : CarWmShellTestCase() {

    @get:Rule val setFlagRules = SetFlagsRule()

    @Mock
    private lateinit var taskOrganizer: ShellTaskOrganizer

    @Mock
    private lateinit var autoTaskRepository: AutoTaskRepository

    private val shellMainThread: ShellExecutor = TestShellExecutor()

    private lateinit var controller: RootTaskLevelBarrierController

    @Before
    fun setUp() {
        controller = RootTaskLevelBarrierController(
            taskOrganizer,
            autoTaskRepository,
            shellMainThread
        )
    }

    @Test
    @EnableFlags(FLAG_ENABLE_ROOT_TASK_VISIBILITY_BARRIER)
    fun initialize_flagEnabled_registersRootTaskStackListener() {
        // Act
        controller.initialize()

        // Verify
        verify(autoTaskRepository).registerRootTaskStackListener(controller)
    }

    @Test
    @DisableFlags(FLAG_ENABLE_ROOT_TASK_VISIBILITY_BARRIER)
    fun initialize_flagDisabled_doesNotRegisterRootTaskStackListener() {
        // Act
        controller.initialize()

        // Verify
        verify(autoTaskRepository, never()).registerRootTaskStackListener(any())
    }

    @Test
    fun createBarrierForRootTask_createsChildBarrierTask() {
        // Arrange
        val rootTaskId = 200
        val leash = mock(SurfaceControl::class.java)
        val rootTaskInfo = createMockTaskInfo(DEFAULT_DISPLAY, rootTaskId)
        val barrierTaskInfo = createMockTaskInfo(DEFAULT_DISPLAY, 201)
        setupTaskOrganizerMock(barrierTaskInfo, leash)
        whenever(autoTaskRepository.getRootTaskBarrierToken(anyInt())).thenReturn(null)

        // Act
        val resultToken = controller.createBarrierForRootTask(rootTaskInfo)

        // Verify
        val params = argumentCaptor<TaskCreationParams>().let { paramsCaptor ->
            verify(taskOrganizer).createTask(paramsCaptor.capture(), any())
            paramsCaptor.firstValue
        }
        assertThat(params.displayId).isEqualTo(DEFAULT_DISPLAY)
        assertThat(params.parentContainer).isEqualTo(rootTaskInfo.token)
        assertThat(params.isVisibilityBarrier).isTrue()
        assertThat(resultToken).isEqualTo(barrierTaskInfo.token)
        verify(autoTaskRepository).setRootTaskBarrierToken(rootTaskId, barrierTaskInfo.token)
        verifyVisibilityBarrierConfiguration(barrierTaskInfo.token)
    }

    @Test
    fun removeBarrierForRootTask_deletesRootTaskBarrier() {
        // Arrange
        val rootTaskId = 200
        val barrierToken = mock(WindowContainerToken::class.java)
        whenever(autoTaskRepository.getRootTaskBarrierToken(rootTaskId)).thenReturn(barrierToken)

        // Act
        controller.removeBarrierForRootTask(rootTaskId)

        // Verify
        verify(taskOrganizer).deleteTask(barrierToken)
        verify(autoTaskRepository).removeRootTaskBarrierToken(rootTaskId)
    }

    @Test
    fun removeBarrierForRootTask_barrierDoesNotExist_doesNothing() {
        // Arrange
        val rootTaskId = 201
        whenever(autoTaskRepository.getRootTaskBarrierToken(rootTaskId)).thenReturn(null)

        // Act
        controller.removeBarrierForRootTask(rootTaskId)

        // Verify
        verify(taskOrganizer, never()).deleteTask(any())
        verify(autoTaskRepository, never()).removeRootTaskBarrierToken(anyInt())
    }

    private fun createMockTaskInfo(displayId: Int, taskId: Int): ActivityManager.RunningTaskInfo {
        return TestRunningTaskInfoBuilder()
            .setTaskId(taskId)
            .setDisplayId(displayId)
            .build()
    }

    private fun setupTaskOrganizerMock(
        taskInfo: ActivityManager.RunningTaskInfo,
        leash: SurfaceControl
    ): ShellTaskOrganizer.TaskListener {
        var capturedListener: ShellTaskOrganizer.TaskListener? = null
        whenever(taskOrganizer.createTask(any(), any())).thenAnswer {
            capturedListener = it.arguments[1] as? ShellTaskOrganizer.TaskListener
            TaskAppearedInfo(taskInfo, leash)
        }
        return object : ShellTaskOrganizer.TaskListener {
            override fun onTaskAppeared(
                info: ActivityManager.RunningTaskInfo,
                leash: SurfaceControl
            ) {
                capturedListener?.onTaskAppeared(info, leash)
            }

            override fun onTaskVanished(info: ActivityManager.RunningTaskInfo) {
                capturedListener?.onTaskVanished(info)
            }
        }
    }

    private fun verifyVisibilityBarrierConfiguration(token: WindowContainerToken) {
        val binder = token.asBinder()
        val wct = argumentCaptor<WindowContainerTransaction>().let { wctCaptor ->
            verify(taskOrganizer).applyTransaction(wctCaptor.capture())
            wctCaptor.firstValue
        }

        // Verify hierarchy ops
        assertThat(wct.hierarchyOps.map { it.type })
            .contains(HIERARCHY_OP_TYPE_REORDER)
        val reorderOp = wct.hierarchyOps.find {
            it.type == HIERARCHY_OP_TYPE_REORDER
        }!!
        assertThat(reorderOp.container).isEqualTo(binder)
        assertThat(reorderOp.toTop).isFalse()

        // Verify changes
        assertThat(wct.changes[binder]).isNotNull()
        val change = wct.changes[binder]!!
        assertThat(change.forceExcludedFromRecents).isTrue()
        assertThat(change.forceTranslucent).isTrue()
        assertThat(change.focusable).isFalse()
    }
}
