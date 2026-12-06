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

package com.android.wm.shell.automotive

import android.app.ActivityManager.RunningTaskInfo
import android.app.ActivityTaskManager.INVALID_TASK_ID
import android.app.WindowConfiguration.ACTIVITY_TYPE_ASSISTANT
import android.app.WindowConfiguration.ACTIVITY_TYPE_HOME
import android.app.WindowConfiguration.ACTIVITY_TYPE_RECENTS
import android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD
import android.app.WindowConfiguration.ACTIVITY_TYPE_UNDEFINED
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.app.WindowConfiguration.WINDOWING_MODE_UNDEFINED
import android.content.Intent
import android.graphics.Rect
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.testing.AndroidTestingRunner
import android.view.Display.DEFAULT_DISPLAY
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_CHANGE
import android.view.WindowManager.TRANSIT_OPEN
import android.view.WindowManager.TRANSIT_TO_BACK
import android.window.ActivityTransitionInfo
import android.window.DisplayAreaInfo
import android.window.TaskAppearedInfo
import android.window.TaskCreationParams
import android.window.TransitionInfo
import android.window.TransitionRequestInfo
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import android.window.WindowContainerTransaction.HierarchyOp.HIERARCHY_OP_TYPE_REPARENT
import android.window.WindowContainerTransaction.HierarchyOp.HIERARCHY_OP_TYPE_SET_LAUNCH_ROOT
import androidx.test.filters.SmallTest
import com.android.dx.mockito.inline.extended.ExtendedMockito
import com.android.testing.wm.util.TransitionInfoBuilder
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTaskOrganizer.TaskListener
import com.android.wm.shell.automotive.mumd.common.AutoWmShellUtils
import com.android.wm.shell.automotive.mumd.host.AutoTransitionHandlerMediator
import com.android.wm.shell.automotive.utility.TestRunningTaskInfoBuilder
import com.android.wm.shell.automotive.utility.TestShellExecutor
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.transition.Transitions.TransitionFinishCallback
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyFloat
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mock
import org.mockito.Mockito.RETURNS_SELF
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when` as whenever
import org.mockito.MockitoSession
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.never
import org.mockito.quality.Strictness

@SmallTest
@RunWith(AndroidTestingRunner::class)
class AutoTaskStackControllerImplTest : CarWmShellTestCase() {
    @get:Rule val setFlagRules = SetFlagsRule()

    private lateinit var mockSession: MockitoSession

    @Mock
    lateinit var taskOrganizer: ShellTaskOrganizer

    var shellMainThread: ShellExecutor = TestShellExecutor()

    @Mock
    lateinit var transitions: Transitions

    @Mock
    lateinit var rootTdaOrganizer: RootTaskDisplayAreaOrganizer

    @Mock
    lateinit var rootTaskStackListener: RootTaskStackListener

    @Mock
    lateinit var mAutoTaskRepository: AutoTaskRepository

    @Mock
    lateinit var mAutoTransitionHandlerMediator: AutoTransitionHandlerMediator

    @Mock
    lateinit var mAutoWmShellCommandHandler: AutoWmShellCommandHandler

    var mMainThreadHandler: Handler? = null

    private lateinit var controller: AutoTaskStackControllerImpl
    private val displayId = 0
    private lateinit var delegate: TestAutoTaskStackTransitionHandlerDelegate

    private companion object {
        const val TASK_ID = 123
        const val TARGET_DISPLAY_ID = 456
    }

    class TestAutoTaskStackTransitionHandlerDelegate :
        AutoTaskStackTransitionHandlerDelegate {
        var lastStartTransaction: SurfaceControl.Transaction? = null
        var lastFinishTransaction: SurfaceControl.Transaction? = null
        var lastTaskStackStates: List<TaskStackStateChange>? = null
        var handleRequestReturn: AutoTaskStackTransaction? = null
        var play = true
        var startAnimationCalled = false
        var onTransitionConsumedCalled = false
        var mergeAnimationCalled = false

        override fun handleRequest(
            transition: IBinder,
            request: TransitionRequestInfo
        ): AutoTaskStackTransaction? {
            return handleRequestReturn
        }

        override fun startAnimation(
            transition: IBinder,
            changedTaskStacks: List<TaskStackStateChange>,
            info: TransitionInfo,
            startTransaction: SurfaceControl.Transaction,
            finishTransaction: SurfaceControl.Transaction,
            finishCallback: TransitionFinishCallback
        ): Boolean {
            startAnimationCalled = true
            lastStartTransaction = startTransaction
            lastFinishTransaction = finishTransaction
            lastTaskStackStates = changedTaskStacks
            return play
        }

        override fun onTransitionConsumed(
            transition: IBinder,
            changedTaskStacks: List<TaskStackStateChange>,
            aborted: Boolean,
            finishTransaction: SurfaceControl.Transaction?
        ) {
            onTransitionConsumedCalled = true
        }

        override fun mergeAnimation(
            transition: IBinder,
            changedTaskStacks: List<TaskStackStateChange>,
            info: TransitionInfo,
            surfaceTransaction: SurfaceControl.Transaction,
            mergeTarget: IBinder,
            finishCallback: TransitionFinishCallback
        ) {
            mergeAnimationCalled = true
        }
    }

    private fun setupRootTask(
        taskId: Int,
        leash: SurfaceControl = mock(SurfaceControl::class.java),
        task: RunningTaskInfo? = null,
        name: String = ""
    ): Pair<RunningTaskInfo, TaskListener> {
        val taskInfo = task ?: let {
            TestRunningTaskInfoBuilder()
                .setTaskId(taskId).setDisplayId(displayId).build().apply {
                    numActivities = 1
                }
        }
        var listener: TaskListener? = null
        whenever(
            taskOrganizer.createTask(
                any(TaskCreationParams::class.java),
                any(TaskListener::class.java)
            )
        ).thenAnswer {
            listener = it.arguments[1] as ShellTaskOrganizer.TaskListener
            listener!!.onTaskAppeared(taskInfo, leash)
            return@thenAnswer TaskAppearedInfo(taskInfo, leash)
        }
        controller.createRootTaskStack(displayId, name, rootTaskStackListener)
        return Pair(taskInfo, listener!!)
    }

    private fun setupChildTask(
        taskId: Int,
        parentTaskId: Int = -1,
        parentTaskListener: TaskListener,
        leash: SurfaceControl = mock(SurfaceControl::class.java),
        task: RunningTaskInfo? = null,
    ): RunningTaskInfo {
        val taskInfo = task ?: let {
            TestRunningTaskInfoBuilder()
                .setTaskId(taskId)
                .setParentTaskId(parentTaskId)
                .setDisplayId(displayId).build().apply {
                    parentTaskHasNoContent = false
                }
        }
        parentTaskListener.onTaskAppeared(taskInfo, leash)
        return taskInfo
    }

    @Before
    fun setUp() {
        mockSession = ExtendedMockito.mockitoSession()
            .initMocks(this)
            .mockStatic(AutoWmShellUtils::class.java)
            .strictness(Strictness.LENIENT)
            .startMocking()

        whenever(transitions.startTransition(anyInt(), any(), anyOrNull())).thenAnswer {
            mock(IBinder::class.java)
        }

        controller = AutoTaskStackControllerImpl(
            taskOrganizer = taskOrganizer,
            shellMainThread = shellMainThread,
            transitions = transitions,
            rootTdaOrganizer = rootTdaOrganizer,
            context = context,
            autoTaskRepository = mAutoTaskRepository,
            autoTransitionHandlerMediator = mAutoTransitionHandlerMediator,
            unused = mAutoWmShellCommandHandler
        )
        controller.initialize()
        mMainThreadHandler = Handler(Looper.getMainLooper())

        delegate = TestAutoTaskStackTransitionHandlerDelegate()
        controller.autoTransitionHandlerDelegate = delegate
        org.mockito.Mockito.`when`(transitions.startTransition(
            org.mockito.ArgumentMatchers.anyInt(),
            org.mockito.ArgumentMatchers.any(android.window.WindowContainerTransaction::class.java),
            org.mockito.ArgumentMatchers.any(
                com.android.wm.shell.transition.Transitions.TransitionHandler::class.java
            )
        )).thenReturn(org.mockito.Mockito.mock(android.os.IBinder::class.java))
    }

    @After
    fun tearDown() {
        mockSession.finishMocking()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    fun initialize_whenDriverMUMDEnabled_addsTransitionHandler() {
        clearInvocations(mAutoTransitionHandlerMediator)

        ExtendedMockito.doReturn(true).`when` {
            AutoWmShellUtils.isMUMDScalableUIEnabled()
        }
        ExtendedMockito.doReturn(false).`when` {
            AutoWmShellUtils.isSecondaryMUMDScalableUIEnabled()
        }

        controller.initialize()

        verify(mAutoTransitionHandlerMediator).addTransitionHandlerForUser(eq(controller), anyInt())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    fun initialize_whenSecondaryMUMDEnabled_addsTransitionHandler() {
        clearInvocations(transitions)

        ExtendedMockito.doReturn(true).`when` {
            AutoWmShellUtils.isMUMDScalableUIEnabled()
        }
        ExtendedMockito.doReturn(true).`when` {
            AutoWmShellUtils.isSecondaryMUMDScalableUIEnabled()
        }

        controller.initialize()

        verify(transitions).addHandler(controller)
    }

    @Test
    fun createRootTask_rootTaskAppearedBefore_callsOnTaskStackAppeared() {
        // Arrange
        val taskInfo =
            TestRunningTaskInfoBuilder()
                .setTaskId(32).setDisplayId(displayId).build()
        var listener: TaskListener? = null
        whenever(
            taskOrganizer.createTask(
                any(TaskCreationParams::class.java),
                any(TaskListener::class.java)
            )
        ).thenAnswer {
            listener = it.arguments[1] as ShellTaskOrganizer.TaskListener
            val mockLeash = mock(SurfaceControl::class.java)
            listener!!.onTaskAppeared(taskInfo, mockLeash)
            return@thenAnswer TaskAppearedInfo(taskInfo, mockLeash)
        }
        val name = ""

        // Act
        controller.createRootTaskStack(displayId, name, rootTaskStackListener)

        // Assert
        val captor = argumentCaptor<RootTaskStack>()
        verify(rootTaskStackListener).onRootTaskStackAppeared(captor.capture())
        verify(mAutoTaskRepository).onRootTaskStackAppeared(captor.capture())
        verify(mAutoTaskRepository).onRootTaskStackCreated(captor.capture())
        val taskStack = captor.firstValue
        assertThat(taskStack.id).isEqualTo(32)
    }

    @Test
    fun createRootTask_rootTaskAppearedAfter_callsOnTaskStackAppeared() {
        // Arrange
        val taskInfo =
            TestRunningTaskInfoBuilder()
                .setTaskId(32).setDisplayId(displayId).build()
        var listener: TaskListener?
        whenever(
            taskOrganizer.createTask(
                any(TaskCreationParams::class.java),
                any(TaskListener::class.java)
            )
        ).thenAnswer {
            listener = it.arguments[1] as ShellTaskOrganizer.TaskListener
            val mockLeash = mock(SurfaceControl::class.java)
            mMainThreadHandler!!.post {
                listener.onTaskAppeared(taskInfo, mockLeash)
            }
            return@thenAnswer TaskAppearedInfo(taskInfo, mockLeash)
        }
        val name = ""

        // Act
        controller.createRootTaskStack(displayId, name, rootTaskStackListener)
        waitForMainThread()

        // Assert
        val captor = argumentCaptor<RootTaskStack>()
        verify(rootTaskStackListener).onRootTaskStackAppeared(captor.capture())
        verify(mAutoTaskRepository).onRootTaskStackAppeared(captor.capture())
        verify(mAutoTaskRepository).onRootTaskStackCreated(captor.capture())
        val taskStack = captor.firstValue
        assertThat(taskStack.id).isEqualTo(32)
    }

    @Test
    fun rootTaskInfoChanged_callsOnTaskStackInfoChanged() {
        // Arrange
        val (taskInfo, taskListener) = setupRootTask(taskId = 12)

        // Act
        val newTaskInfo = TestRunningTaskInfoBuilder()
            .setDisplayId(displayId)
            .setTaskId(12)
            .setVisible(true)
            .build()
        taskListener.onTaskInfoChanged(newTaskInfo)

        // Assert
        val captor = argumentCaptor<RootTaskStack>()
        verify(rootTaskStackListener).onRootTaskStackInfoChanged(captor.capture())
        assertThat(captor.firstValue.rootTaskInfo.topActivity).isEqualTo(newTaskInfo.topActivity)
    }

    @Test
    fun rootTaskVanished_callsOnTaskStackDestroyed() {
        // Arrange
        val (taskInfo, taskListener) = setupRootTask(taskId = 12)

        // Act
        taskListener.onTaskVanished(taskInfo)

        // Assert
        verify(rootTaskStackListener).onRootTaskStackDestroyed(anyOrNull())
        assertThat(controller.taskStackStateMap[12]).isNull()
    }

    @Test
    fun destroyTaskStack_clearsStateAndCallsOnTaskStackDestroyed() {
        // Arrange
        val (taskInfo, taskListener) = setupRootTask(taskId = 12)
        whenever(
            taskOrganizer.deleteTask(any(WindowContainerToken::class.java))
        ).thenAnswer {
            taskListener.onTaskVanished(taskInfo)
            true
        }

        // Act
        controller.destroyTaskStack(taskStackId = 12)

        // Assert
        verify(rootTaskStackListener).onRootTaskStackDestroyed(anyOrNull())
        assertThat(controller.taskStackStateMap[taskInfo.taskId]).isNull()
    }

    @Test
    fun createRootTask_childTaskAppeared_callsOnTaskAppeared() {
        // Arrange
        val leash = mock(SurfaceControl::class.java)
        val (taskInfo, taskListener) = setupRootTask(taskId = 14)

        // Act
        val childTaskInfo = TestRunningTaskInfoBuilder()
            .setParentTaskId(taskInfo.taskId)
            .setTaskId(101).build()
        taskListener.onTaskAppeared(childTaskInfo, leash)

        // Assert
        verify(rootTaskStackListener).onTaskAppeared(eq(childTaskInfo), eq(leash))
    }

    @Test
    fun createRootTask_childTaskInfoChanged_callsOnTaskInfoChanged() {
        // Arrange
        val (taskInfo, taskListener) = setupRootTask(taskId = 15)
        setupChildTask(taskId = 101, parentTaskListener = taskListener)

        // Act
        val newChildTaskInfo = TestRunningTaskInfoBuilder()
            .setParentTaskId(taskInfo.taskId)
            .setTaskId(101)
            .setVisible(false)
            .build()
        taskListener.onTaskInfoChanged(newChildTaskInfo)

        // Assert
        verify(rootTaskStackListener).onTaskInfoChanged(eq(newChildTaskInfo))
    }

    @Test
    fun createRootTask_childTaskVanished_callsOnTaskVanished() {
        // Arrange
        val (taskInfo, taskListener) = setupRootTask(taskId = 23)
        val childTaskInfo = setupChildTask(taskId = 102, parentTaskListener = taskListener)

        // Act
        taskListener.onTaskVanished(childTaskInfo)

        // Assert
        verify(rootTaskStackListener).onTaskVanished(eq(childTaskInfo))
    }

    @Test
    fun setDefaultTaskStack_setsLaunchRoot() {
        // Arrange
        setupRootTask(taskId = 16)

        // Act
        controller.setDefaultRootTaskStackOnDisplay(displayId, rootTaskStackId = 16)

        // Assert
        val wctCaptor = argumentCaptor<WindowContainerTransaction>()
        verify(taskOrganizer).applyTransaction(wctCaptor.capture())
        assertThat(wctCaptor.firstValue.isEmpty).isFalse()
        assertThat(wctCaptor.firstValue.hierarchyOps).hasSize(2)
        assertThat(wctCaptor.firstValue.hierarchyOps[0].type).isEqualTo(
            HIERARCHY_OP_TYPE_SET_LAUNCH_ROOT
        )
    }

    @Test
    fun setDefaultTaskStack_null_clearsLaunchRoot() {
        // Arrange
        setupRootTask(taskId = 16)
        controller.setDefaultRootTaskStackOnDisplay(displayId, 16)

        // Act
        controller.setDefaultRootTaskStackOnDisplay(displayId, null)

        // Assert
        val wctCaptor = argumentCaptor<WindowContainerTransaction>()
        verify(taskOrganizer, times(2)).applyTransaction(wctCaptor.capture())
        assertThat(wctCaptor.firstValue.isEmpty).isFalse()
        assertThat(wctCaptor.firstValue.hierarchyOps).hasSize(2)

        assertThat(wctCaptor.firstValue.hierarchyOps[0].type).isEqualTo(
            HIERARCHY_OP_TYPE_SET_LAUNCH_ROOT
        )
        assertThat(wctCaptor.firstValue.hierarchyOps[0].windowingModes).isEqualTo(
            intArrayOf(
                WINDOWING_MODE_UNDEFINED,
            )
        )
        assertThat(wctCaptor.firstValue.hierarchyOps[0].activityTypes).isEqualTo(
            intArrayOf(
                ACTIVITY_TYPE_STANDARD,
                ACTIVITY_TYPE_UNDEFINED,
                ACTIVITY_TYPE_RECENTS,
                ACTIVITY_TYPE_ASSISTANT
            )
        )

        assertThat(wctCaptor.secondValue.hierarchyOps).hasSize(1)
        assertThat(wctCaptor.secondValue.hierarchyOps[0].type).isEqualTo(
            HIERARCHY_OP_TYPE_SET_LAUNCH_ROOT
        )
        assertThat(wctCaptor.secondValue.hierarchyOps[0].windowingModes).isNull()
        assertThat(wctCaptor.secondValue.hierarchyOps[0].activityTypes).isNull()
    }

    @Test
    fun setDefaultTaskStack_rootTaskInexistent_NoOp() {
        controller.setDefaultRootTaskStackOnDisplay(displayId, 1)

        verify(taskOrganizer, never()).applyTransaction(anyOrNull())
    }

    private fun setupTransitionReply(transitionId: IBinder) {
        whenever(
            transitions.startTransition(
                anyInt(),
                any(WindowContainerTransaction::class.java),
                any(Transitions.TransitionHandler::class.java)
            )
        ).thenAnswer {
            mMainThreadHandler!!.post({
                controller.startAnimation(
                    transitionId,
                    TransitionInfo(1, 0),
                    mock(SurfaceControl.Transaction::class.java),
                    mock(SurfaceControl.Transaction::class.java),
                    {}
                )
            })
            transitionId
        }
    }

    @Test
    fun startTransition_withTaskStackStates_leadsToCorrectTranslationToWct() {
        // Arrange
        val (taskInfo, taskListener) = setupRootTask(taskId = 17)
        setupChildTask(taskId = 111, parentTaskListener = taskListener)

        val transitionId = Binder()
        setupTransitionReply(transitionId)

        // Act
        val transaction = AutoTaskStackTransaction().setTaskStackState(
            taskInfo.taskId,
            AutoTaskStackState(Rect(10, 10, 10, 10), true, 0)
        )
        controller.startTransition(transaction)

        // Assert
        val wctCaptor = argumentCaptor<WindowContainerTransaction>()
        verify(transitions).startTransition(anyInt(), wctCaptor.capture(), anyOrNull())
        val wct = wctCaptor.firstValue
        val expected = WindowContainerTransaction()
            .setBounds(
                taskInfo.token,
                Rect(10, 10, 10, 10)
            )
            .reorder(taskInfo.token, true)
        assertThat(wct.toString()).isEqualTo(expected.toString())
    }

    @Test
    fun startTransition_withEmptyTransaction_returnsNull() {
        // Verifies that calling startTransition with an empty transaction returns null
        // and does not start a transition.

        // Arrange
        val transaction = AutoTaskStackTransaction()

        // Act
        val result = controller.startTransition(transaction)

        // Assert
        // Expect null because no operations were provided.
        assertThat(result).isNull()
        // Expect that no transition is started.
        verify(transitions, never()).startTransition(
            anyInt(),
            any(WindowContainerTransaction::class.java),
            any(Transitions.TransitionHandler::class.java)
        )
    }

    @Test
    fun startTransition_withTaskStackStates_leadsToCorrectStartAnimation() {
        // Arrange
        val leash = mock(SurfaceControl::class.java)
        val (rootTask, taskListener) = setupRootTask(taskId = 13, leash = leash)
        rootTask.isVisible = true
        val startTransaction = mock(SurfaceControl.Transaction::class.java)
        val finishTransaction = mock(SurfaceControl.Transaction::class.java)
        val claim = Binder()
        val info = TransitionInfoBuilder(TRANSIT_OPEN)
            .addChange(TransitionInfo.Change(rootTask.token, leash).apply {
                taskInfo = rootTask
            })
            .build()

        whenever(
            transitions.startTransition(
                anyInt(),
                any(WindowContainerTransaction::class.java),
                any(Transitions.TransitionHandler::class.java)
            )
        ).thenAnswer {
            mMainThreadHandler!!.post({
                controller.startAnimation(
                    claim,
                    info,
                    startTransaction,
                    finishTransaction,
                    mock(TransitionFinishCallback::class.java)
                )
            })
            claim
        }

        // Act
        val transaction = AutoTaskStackTransaction().setTaskStackState(
            rootTask.taskId,
            AutoTaskStackState(Rect(10, 10, 10, 10), true, 3)
        )
        controller.startTransition(transaction)!!
        waitForMainThread()

        // Assert
        assertThat(delegate.lastStartTransaction).isEqualTo(startTransaction)
        assertThat(delegate.lastFinishTransaction).isEqualTo(finishTransaction)
        assertThat(delegate.lastTaskStackStates).isEqualTo(
            transaction.getTaskStackStates()
                .map { (taskId, state) -> TaskStackStateChange(taskId = taskId, state = state) }
        )
    }

    private fun waitForMainThread() {
        runOnMainThreadAndBlock({})
    }

    /**
     * Posts the given Runnable on the main thread, and blocks the calling thread until it's run.
     */
    private fun runOnMainThreadAndBlock(action: Runnable) {
        val latch = CountDownLatch(1)
        mMainThreadHandler!!.post {
            action.run()
            latch.countDown()
        }
        try {
            latch.await(5, TimeUnit.SECONDS)
        } catch (e: InterruptedException) {
            e.printStackTrace()
        }
    }

    @Test
    fun startTransition_withTaskStackStates_reordersRootTaskLeashes() {
        // Arrange
        val leash13 = mock(SurfaceControl::class.java)
        val leash15 = mock(SurfaceControl::class.java)
        val (rootTask13, taskListener13) = setupRootTask(taskId = 13, leash = leash13)
        val (rootTask15, taskListener15) = setupRootTask(taskId = 15, leash = leash15)

        val tdaLeash = mock(SurfaceControl::class.java)
        val startTransaction = mock(SurfaceControl.Transaction::class.java)
        val finishTransaction = mock(SurfaceControl.Transaction::class.java)
        val claim = Binder()
        val info = TransitionInfoBuilder(TRANSIT_OPEN)
            .addChange(TransitionInfo.Change(rootTask13.token, leash13).apply {
                taskInfo = rootTask13
            })
            .addChange(TransitionInfo.Change(rootTask15.token, leash15).apply {
                taskInfo = rootTask15
            })
            .build()

        whenever(
            transitions.startTransition(
                anyInt(),
                any(WindowContainerTransaction::class.java),
                any(Transitions.TransitionHandler::class.java)
            )
        ).thenAnswer {
            mMainThreadHandler!!.post({
                controller.startAnimation(
                    claim,
                    info,
                    startTransaction,
                    finishTransaction,
                    mock(TransitionFinishCallback::class.java)
                )
            })
            claim
        }
        whenever(rootTdaOrganizer.getDisplayAreaLeash(anyInt())).thenReturn(tdaLeash)

        // Act
        val transaction = AutoTaskStackTransaction()
            .setTaskStackState(
                rootTask13.taskId,
                AutoTaskStackState(Rect(10, 10, 100, 100), true, 1)
            )
            .setTaskStackState(
                rootTask15.taskId,
                AutoTaskStackState(Rect(10, 20, 400, 400), true, 3)
            )
        controller.startTransition(transaction)!!
        waitForMainThread()

        // Assert
        verify(startTransaction).setLayer(leash13, 1)
        verify(startTransaction).setLayer(leash15, 3)

        verify(finishTransaction).setLayer(leash13, 1)
        verify(finishTransaction).setLayer(leash15, 3)
    }

    @Test
    fun startTransition_withTaskStackStates_restoresCornerRadii() {
        // Arrange
        val leash13 = mock(SurfaceControl::class.java)
        val leash15 = mock(SurfaceControl::class.java)
        val (rootTask13, _) = setupRootTask(taskId = 13, leash = leash13)
        val (rootTask15, _) = setupRootTask(taskId = 15, leash = leash15)

        val tdaLeash = mock(SurfaceControl::class.java)
        val startTransaction = mock(SurfaceControl.Transaction::class.java)
        val finishTransaction = mock(SurfaceControl.Transaction::class.java)
        val claim = Binder()
        val info = TransitionInfoBuilder(TRANSIT_OPEN)
            .addChange(TransitionInfo.Change(rootTask13.token, leash13).apply {
                taskInfo = rootTask13
            })
            .addChange(TransitionInfo.Change(rootTask15.token, leash15).apply {
                taskInfo = rootTask15
            })
            .build()

        whenever(
            transitions.startTransition(
                anyInt(),
                any(WindowContainerTransaction::class.java),
                any(Transitions.TransitionHandler::class.java)
            )
        ).thenAnswer {
            mMainThreadHandler!!.post({
                controller.startAnimation(
                    claim,
                    info,
                    startTransaction,
                    finishTransaction,
                    mock(TransitionFinishCallback::class.java)
                )
            })
            claim
        }
        whenever(rootTdaOrganizer.getDisplayAreaLeash(anyInt())).thenReturn(tdaLeash)

        // Mock repository to return corner radii
        whenever(
            mAutoTaskRepository.getTaskCornerRadii(13)
        ).thenReturn(floatArrayOf(10f, 10f, 10f, 10f))
        whenever(
            mAutoTaskRepository.getTaskCornerRadii(15)
        ).thenReturn(floatArrayOf(15f, 20f, 25f, 30f))

        // Act
        val transaction = AutoTaskStackTransaction()
            .setTaskStackState(
                rootTask13.taskId,
                AutoTaskStackState(Rect(10, 10, 100, 100), true, 1)
            )
            .setTaskStackState(
                rootTask15.taskId,
                AutoTaskStackState(Rect(10, 20, 400, 400), true, 3)
            )
        controller.startTransition(transaction)!!
        waitForMainThread()

        // Assert
        // Verify uniform corner radius restored for task 13
        verify(startTransaction).setCornerRadius(leash13, 10f)
        verify(finishTransaction).setCornerRadius(leash13, 10f)

        // Verify per-corner corner radius restored for task 15
        verify(startTransaction).setCornerRadius(leash15, 15f, 20f, 25f, 30f)
        verify(finishTransaction).setCornerRadius(leash15, 15f, 20f, 25f, 30f)
    }

    @Test
    fun transitionFromCore_delegateWithEmptyOperations_handledInternally() {
        // Arrange
        val transition = mock(IBinder::class.java)
        val request = mock(TransitionRequestInfo::class.java)
        delegate.handleRequestReturn = AutoTaskStackTransaction()

        // Act
        val result = controller.handleRequest(transition, request)

        // Assert
        assertThat(result).isNotNull()
    }

    @Test
    fun startTransition_withSetSafeRegionBounds_leadsToCorrectTranslationToWct() {
        // Arrange
        val (taskInfo, _) = setupRootTask(taskId = 101)
        val safeRegionBounds = Rect(10, 20, 30, 40)
        val transitionId = Binder()
        setupTransitionReply(transitionId)

        // Act
        val autoTransaction = AutoTaskStackTransaction()
            .setSafeRegionBounds(taskInfo.taskId, safeRegionBounds)
        controller.startTransition(autoTransaction)

        // Assert
        val wctCaptor = argumentCaptor<WindowContainerTransaction>()
        verify(transitions).startTransition(anyInt(), wctCaptor.capture(), anyOrNull())
        val wct = wctCaptor.firstValue
        val expectedWct = WindowContainerTransaction()
            .setSafeRegionBounds(taskInfo.token, safeRegionBounds)
        assertThat(wct.toString()).isEqualTo(expectedWct.toString())
    }

    @Test
    fun startTransition_withSetSafeRegionBounds_replacesExistingOpInTransaction() {
        // Arrange
        val (taskInfo, _) = setupRootTask(taskId = 102)
        val originalSafeRegionBounds = Rect(1, 2, 3, 4)
        val newSafeRegionBounds = Rect(10, 20, 30, 40)
        val transitionId = Binder()
        setupTransitionReply(transitionId)

        // Act
        val autoTransaction = AutoTaskStackTransaction()
            .setSafeRegionBounds(taskInfo.taskId, originalSafeRegionBounds)
            .setSafeRegionBounds(taskInfo.taskId, newSafeRegionBounds) // Replace for the same task
        controller.startTransition(autoTransaction)

        // Assert
        val wctCaptor = argumentCaptor<WindowContainerTransaction>()
        verify(transitions).startTransition(anyInt(), wctCaptor.capture(), anyOrNull())
        val wct = wctCaptor.firstValue
        val expectedWct = WindowContainerTransaction()
            .setSafeRegionBounds(taskInfo.token, newSafeRegionBounds)
        assertThat(wct.toString()).isEqualTo(expectedWct.toString())
    }

    @Test
    fun startTransition_withMultipleSetSafeRegionBounds_forDifferentTasks_preservesAll() {
        // Arrange
        val (taskInfo1, _) = setupRootTask(taskId = 103, name = "task1")
        val (taskInfo2, _) = setupRootTask(taskId = 104, name = "task2")
        val safeRegionBounds1 = Rect(1, 2, 3, 4)
        val safeRegionBounds2 = Rect(10, 20, 30, 40)
        val transitionId = Binder()
        setupTransitionReply(transitionId)

        // Act
        val autoTransaction = AutoTaskStackTransaction()
            .setSafeRegionBounds(taskInfo1.taskId, safeRegionBounds1)
            .setSafeRegionBounds(taskInfo2.taskId, safeRegionBounds2)
        controller.startTransition(autoTransaction)

        // Assert
        val wctCaptor = argumentCaptor<WindowContainerTransaction>()
        verify(transitions).startTransition(anyInt(), wctCaptor.capture(), anyOrNull())
        val wct = wctCaptor.firstValue
        val expectedWct = WindowContainerTransaction()
            .setSafeRegionBounds(taskInfo1.token, safeRegionBounds1)
            .setSafeRegionBounds(taskInfo2.token, safeRegionBounds2)
        assertThat(wct.toString()).isEqualTo(expectedWct.toString())
        assertThat(wct.hierarchyOps).hasSize(2)
    }

    @Test
    fun transitionFromCore_delegateWithSafeRegionBounds_handleRequestReturnsCorrect() {
        // Arrange
        val (taskInfo, _) = setupRootTask(taskId = 106)
        val safeRegionBounds = Rect(5, 15, 25, 35)
        val autoTransaction = AutoTaskStackTransaction()
            .setSafeRegionBounds(taskInfo.taskId, safeRegionBounds)
        delegate.handleRequestReturn = autoTransaction
        val transition = mock(IBinder::class.java)
        val requestInfo = mock(TransitionRequestInfo::class.java)

        // Act
        val resultWct = controller.handleRequest(transition, requestInfo)

        // Assert
        assertThat(resultWct).isNotNull()
        val expectedWct = WindowContainerTransaction()
            .setSafeRegionBounds(taskInfo.token, safeRegionBounds)
        assertThat(resultWct.toString()).isEqualTo(expectedWct.toString())
    }

    @Test
    fun transitionFromCore_notPlayedByDelegate_containsSafeRegionBoundsChange_shouldNotBePlayed() {
        // Arrange
        val taskLeash = mock(SurfaceControl::class.java)
        val (rootTaskInfo, _) = setupRootTask(taskId = 106)
        val safeRegionBounds = Rect(5, 15, 25, 35)
        val autoTransaction = AutoTaskStackTransaction()
            .setSafeRegionBounds(rootTaskInfo.taskId, safeRegionBounds)
        delegate.handleRequestReturn = autoTransaction
        delegate.play = false
        val transition = mock(IBinder::class.java)
        val requestInfo = mock(TransitionRequestInfo::class.java)
        val info = TransitionInfoBuilder(TRANSIT_OPEN)
            .addChange(TransitionInfo.Change(rootTaskInfo.token, taskLeash).apply {
                taskInfo = rootTaskInfo
            })
            .build()
        val resultWct = controller.handleRequest(transition, requestInfo)

        // Act
        val result = controller.startAnimation(
            transition,
            info,
            mock(SurfaceControl.Transaction::class.java),
            mock(SurfaceControl.Transaction::class.java),
            mock(TransitionFinishCallback::class.java)
        )

        // Assert
        assertThat(result).isFalse()
    }

    @Test
    fun transitionFromCore_delegateWithTaskStackStates_handleRequestReturnsCorrect() {
        val leash = mock(SurfaceControl::class.java)
        val (taskInfo, listener) = setupRootTask(taskId = 18)

        val transaction = AutoTaskStackTransaction().setTaskStackState(
            taskInfo.taskId,
            AutoTaskStackState(Rect(10, 10, 30, 30), true, 0)
        )
        delegate.handleRequestReturn = transaction

        // Act
        val transition = mock(IBinder::class.java)
        val requestInfo = mock(TransitionRequestInfo::class.java)
        val result = controller.handleRequest(transition, requestInfo)

        // Assert
        assertThat(result).isNotNull()
        val expected = WindowContainerTransaction()
            .setBounds(
                taskInfo.token,
                Rect(10, 10, 30, 30)
            )
            .reorder(taskInfo.token, true)
        assertThat(result.toString()).isEqualTo(expected.toString())
    }

    @Test
    fun transitionFromCore_notPlayedByDelegate_withoutTaskStackChange_NotPlayed() {
        // Arrange
        val (taskInfo, listener) = setupRootTask(taskId = 18)
        val transaction = AutoTaskStackTransaction().setTaskStackState(
            taskInfo.taskId,
            AutoTaskStackState(Rect(10, 10, 30, 30), true, 0)
        )
        delegate.handleRequestReturn = transaction
        delegate.play = false

        val transition = mock(IBinder::class.java)
        val requestInfo = mock(TransitionRequestInfo::class.java)
        controller.handleRequest(transition, requestInfo)

        // Act
        val result = controller.startAnimation(
            transition,
            TransitionInfo(1, 0),
            mock(SurfaceControl.Transaction::class.java),
            mock(SurfaceControl.Transaction::class.java),
            mock(TransitionFinishCallback::class.java)
        )

        // Assert
        assertThat(result).isFalse()
    }

    @Test
    fun transitionFromCore_notPlayedByDelegate_containsTaskStackChange_shouldNotBePlayed() {
        // Arrange
        val taskLeash = mock(SurfaceControl::class.java)
        val (rootTaskInfo, listener) = setupRootTask(taskId = 18, leash = taskLeash)
        val transaction = AutoTaskStackTransaction().setTaskStackState(
            rootTaskInfo.taskId,
            AutoTaskStackState(Rect(10, 10, 30, 30), true, 0)
        )
        delegate.handleRequestReturn = transaction
        delegate.play = false

        val transition = mock(IBinder::class.java)
        val requestInfo = mock(TransitionRequestInfo::class.java)
        controller.handleRequest(transition, requestInfo)
        val info = TransitionInfoBuilder(TRANSIT_OPEN)
            .addChange(TransitionInfo.Change(rootTaskInfo.token, taskLeash).apply {
                taskInfo = rootTaskInfo
            })
            .build()

        // Act
        val result = controller.startAnimation(
            transition,
            info,
            mock(SurfaceControl.Transaction::class.java),
            mock(SurfaceControl.Transaction::class.java),
            mock(TransitionFinishCallback::class.java)
        )

        // Assert
        assertThat(result).isFalse()
    }

    @Test
    fun transitionFromCore_withAdditionalChangeInStartAnimation_taskStacksReconciled() {
        // Arrange
        val taskLeash = mock(SurfaceControl::class.java)
        val (rootTaskInfo, taskListener1) = setupRootTask(taskId = 101, leash = taskLeash)
        val rootTask1Child =
            setupChildTask(taskId = 111, parentTaskId = 101, parentTaskListener = taskListener1)
        val (rootTaskInfo2, taskListener2) = setupRootTask(taskId = 102, leash = taskLeash)
        val rootTask2Child =
            setupChildTask(taskId = 112, parentTaskId = 102, parentTaskListener = taskListener2)
        val (rootTaskInfo3, taskListener3) = setupRootTask(taskId = 103, leash = taskLeash)
        val rootTask3Child =
            setupChildTask(taskId = 113, parentTaskId = 103, parentTaskListener = taskListener3)
        val transaction = AutoTaskStackTransaction().setTaskStackState(
            rootTaskInfo.taskId,
            AutoTaskStackState(Rect(10, 10, 30, 30), true, 0)
        ).setTaskStackState(
            rootTaskInfo2.taskId,
            AutoTaskStackState(Rect(10, 10, 40, 300), true, 0)
        )
        delegate.handleRequestReturn = transaction
        delegate.play = true

        val transition = mock(IBinder::class.java)
        val requestInfo = mock(TransitionRequestInfo::class.java)
        controller.handleRequest(transition, requestInfo)
        val info = TransitionInfoBuilder(TRANSIT_OPEN)
            .addChange(TransitionInfo.Change(rootTaskInfo.token, taskLeash).apply {
                taskInfo = rootTaskInfo
            })
            .addChange(TransitionInfo.Change(rootTaskInfo2.token, taskLeash).apply {
                taskInfo = rootTaskInfo2
            })
            // Send an additional change for the rootTask3 child
            .addChange(TransitionInfo.Change(rootTask3Child.token, taskLeash).apply {
                taskInfo = rootTask3Child
                mode = TRANSIT_OPEN
            })
            .build()

        val startTransaction = mock(SurfaceControl.Transaction::class.java)
        whenever(startTransaction.reparent(any(), any())).thenReturn(startTransaction)
        whenever(startTransaction.setPosition(any(), anyFloat(), anyFloat()))
            .thenReturn(startTransaction)
        whenever(startTransaction.setAlpha(any(), anyFloat())).thenReturn(startTransaction)

        // Act
        val result = controller.startAnimation(
            transition,
            info,
            startTransaction,
            mock(SurfaceControl.Transaction::class.java),
            mock(TransitionFinishCallback::class.java)
        )

        // Assert
        assertThat(result).isTrue()
        assertThat(delegate.lastTaskStackStates!!.find { it.taskId == rootTaskInfo3.taskId })
            .isNotNull()
        assertThat(delegate.lastTaskStackStates).contains(
            TaskStackStateChange(
                taskId = rootTaskInfo3.taskId,
                state = AutoTaskStackState(Rect(), true, AutoTaskStackController.UNKNOWN_Z_LAYER)
            )
        )
    }

    @Test
    fun transitionFromCore_missingInStartAnimation_visibilityMatchesRequest_taskStacksReconciled() {
        // Arrange
        val taskLeash = mock(SurfaceControl::class.java)
        val (rootTaskInfo, taskListener1) = setupRootTask(taskId = 101, leash = taskLeash)
        val rootTask1Child =
            setupChildTask(taskId = 111, parentTaskId = 101, parentTaskListener = taskListener1)
        val (rootTaskInfo2, taskListener2) = setupRootTask(taskId = 102, leash = taskLeash)
        val rootTask2Child =
            setupChildTask(taskId = 112, parentTaskId = 102, parentTaskListener = taskListener2)
        val transaction = AutoTaskStackTransaction().setTaskStackState(
            rootTaskInfo.taskId,
            AutoTaskStackState(Rect(10, 10, 30, 30), true, 0)
        ).setTaskStackState(
            rootTaskInfo2.taskId,
            AutoTaskStackState(Rect(10, 10, 40, 300), true, 0)
        )

        // Set current known state visibility to false
        controller.updateTaskStackStates(
            mapOf(
                rootTaskInfo2.taskId to AutoTaskStackState(Rect(10, 10, 40, 300), false, 0)
            )
        )

        delegate.handleRequestReturn = transaction
        delegate.play = true

        val transition = mock(IBinder::class.java)
        val requestInfo = mock(TransitionRequestInfo::class.java)
        controller.handleRequest(transition, requestInfo)
        val info = TransitionInfoBuilder(TRANSIT_OPEN)
            .addChange(TransitionInfo.Change(rootTaskInfo.token, taskLeash).apply {
                taskInfo = rootTaskInfo
            })
            .build()
        val visibleTaskInfo2 = TestRunningTaskInfoBuilder()
            .setTaskId(102)
            .setVisible(true)
            .build().apply {
                numActivities = 1
            }
        taskListener2.onTaskInfoChanged(visibleTaskInfo2)

        // Act
        val result = controller.startAnimation(
            transition,
            info,
            mock(SurfaceControl.Transaction::class.java),
            mock(SurfaceControl.Transaction::class.java),
            mock(TransitionFinishCallback::class.java)
        )

        // Assert
        assertThat(result).isTrue()
        assertThat(delegate.lastTaskStackStates!!.find { it.taskId == rootTaskInfo2.taskId })
            .isNotNull()
        assertThat(delegate.lastTaskStackStates).contains(
            TaskStackStateChange(
                taskId = rootTaskInfo2.taskId,
                state = AutoTaskStackState(Rect(10, 10, 40, 300), true, 0)
            )
        )
    }

    @Test
    fun transitionFromCore_missingInStartAnimation_visibilityMatchesCurrent_taskStacksReconciled() {
        // Arrange
        val taskLeash = mock(SurfaceControl::class.java)
        val (rootTaskInfo, taskListener1) = setupRootTask(taskId = 101, leash = taskLeash)
        val rootTask1Child =
            setupChildTask(taskId = 111, parentTaskId = 101, parentTaskListener = taskListener1)
        val (rootTaskInfo2, taskListener2) = setupRootTask(taskId = 102, leash = taskLeash)
        val rootTask2Child =
            setupChildTask(taskId = 112, parentTaskId = 102, parentTaskListener = taskListener2)
        val transaction = AutoTaskStackTransaction().setTaskStackState(
            rootTaskInfo.taskId,
            AutoTaskStackState(Rect(10, 10, 30, 30), true, 0)
        ).setTaskStackState(
            rootTaskInfo2.taskId,
            AutoTaskStackState(Rect(10, 10, 40, 300), true, 0)
        )

        val visibleTaskInfo2 = TestRunningTaskInfoBuilder()
            .setTaskId(102)
            .setVisible(false)
            .build().apply {
                numActivities = 1
            }
        taskListener2.onTaskInfoChanged(visibleTaskInfo2)

        // Set current known state visibility to false
        controller.updateTaskStackStates(
            mapOf(
                rootTaskInfo2.taskId to AutoTaskStackState(Rect(10, 10, 40, 300), false, 0)
            )
        )

        delegate.handleRequestReturn = transaction
        delegate.play = true

        val transition = mock(IBinder::class.java)
        val requestInfo = mock(TransitionRequestInfo::class.java)
        controller.handleRequest(transition, requestInfo)
        val info = TransitionInfoBuilder(TRANSIT_OPEN)
            .addChange(TransitionInfo.Change(rootTaskInfo.token, taskLeash).apply {
                taskInfo = rootTaskInfo
            })
            .build()

        // Act
        val result = controller.startAnimation(
            transition,
            info,
            mock(SurfaceControl.Transaction::class.java),
            mock(SurfaceControl.Transaction::class.java),
            mock(TransitionFinishCallback::class.java)
        )

        // Assert
        assertThat(result).isTrue()
        assertThat(delegate.lastTaskStackStates!!.find { it.taskId == rootTaskInfo2.taskId })
            .isNull()
    }

    @Test
    fun transitionFromCore_missingInStartAnimation_visibilityMatchesNeither_taskStacksReconciled() {
        // Arrange
        val taskLeash = mock(SurfaceControl::class.java)
        val (rootTaskInfo, taskListener1) = setupRootTask(taskId = 101, leash = taskLeash)
        val rootTask1Child =
            setupChildTask(taskId = 111, parentTaskId = 101, parentTaskListener = taskListener1)
        val (rootTaskInfo2, taskListener2) = setupRootTask(taskId = 102, leash = taskLeash)
        val rootTask2Child =
            setupChildTask(taskId = 112, parentTaskId = 102, parentTaskListener = taskListener2)
        val transaction = AutoTaskStackTransaction().setTaskStackState(
            rootTaskInfo.taskId,
            AutoTaskStackState(Rect(10, 10, 30, 30), true, 0)
        ).setTaskStackState(
            rootTaskInfo2.taskId,
            AutoTaskStackState(Rect(10, 10, 40, 300), true, 0)
        )

        val visibleTaskInfo2 = TestRunningTaskInfoBuilder()
            .setTaskId(102)
            .setVisible(false)
            .build().apply {
                numActivities = 1
            }
        taskListener2.onTaskInfoChanged(visibleTaskInfo2)

        // Set current known state visibility to true
        controller.updateTaskStackStates(
            mapOf(
                rootTaskInfo2.taskId to AutoTaskStackState(Rect(10, 10, 40, 300), true, 0)
            )
        )

        delegate.handleRequestReturn = transaction
        delegate.play = true

        val transition = mock(IBinder::class.java)
        val requestInfo = mock(TransitionRequestInfo::class.java)
        controller.handleRequest(transition, requestInfo)
        val info = TransitionInfoBuilder(TRANSIT_OPEN)
            .addChange(TransitionInfo.Change(rootTaskInfo.token, taskLeash).apply {
                taskInfo = rootTaskInfo
            })
            .build()

        // Act
        val result = controller.startAnimation(
            transition,
            info,
            mock(SurfaceControl.Transaction::class.java),
            mock(SurfaceControl.Transaction::class.java),
            mock(TransitionFinishCallback::class.java)
        )

        // Assert
        assertThat(result).isTrue()
        assertThat(delegate.lastTaskStackStates!!.find { it.taskId == rootTaskInfo2.taskId })
            .isNotNull()
        assertThat(delegate.lastTaskStackStates).contains(
            TaskStackStateChange(
                taskId = rootTaskInfo2.taskId,
                state = AutoTaskStackState(Rect(10, 10, 40, 300), false, 0)
            )
        )
    }

    @Test
    fun transition_fromCore_notDelegatedToClient_notPlayed_leashesOrdered() {
        val leash1 = mock(SurfaceControl::class.java)
        val leash2 = mock(SurfaceControl::class.java)
        val (rootTask1, _) = setupRootTask(taskId = 101, leash = leash1)
        setupRootTask(taskId = 102, leash = leash2)

        controller.updateTaskStackStates(mapOf(
            101 to AutoTaskStackState(Rect(), true, 1),
            102 to AutoTaskStackState(Rect(), true, 2)
        ))

        // When the delegate returns null, ATSC should take control and not delegate to client
        delegate.handleRequestReturn = null
        delegate.play = false // This shouldn't matter as startAnimation won't be called

        val transition = Binder()
        val requestInfo = mock(TransitionRequestInfo::class.java)
        val info = TransitionInfoBuilder(TRANSIT_OPEN)
            .addChange(
                TransitionInfo.Change(rootTask1.token, leash1).apply { taskInfo = rootTask1 }
            )
            .build()

        val startTransaction = mock(SurfaceControl.Transaction::class.java)
        val finishTransaction = mock(SurfaceControl.Transaction::class.java)
        val finishCallback = mock(TransitionFinishCallback::class.java)

        // Act
        controller.handleRequest(transition, requestInfo)
        controller.startAnimation(
            transition,
            info,
            startTransaction,
            finishTransaction,
            finishCallback
        )

        // Assert
        assertThat(delegate.startAnimationCalled).isFalse()
        // Leashes should still be reordered even if the animation is not delegated
        verify(startTransaction).setLayer(leash1, 1)
        verify(startTransaction).setLayer(leash2, 2)
        verify(finishTransaction).setLayer(leash1, 1)
        verify(finishTransaction).setLayer(leash2, 2)
    }

    @Test
    fun transition_fromCore_notDelegatedToClient_aborted_leashesOrdered() {
        val leash1 = mock(SurfaceControl::class.java)
        val leash2 = mock(SurfaceControl::class.java)
        setupRootTask(taskId = 101, leash = leash1)
        setupRootTask(taskId = 102, leash = leash2)

        controller.updateTaskStackStates(mapOf(
            101 to AutoTaskStackState(Rect(), true, 1),
            102 to AutoTaskStackState(Rect(), true, 2)
        ))

        delegate.handleRequestReturn = null

        val transition = Binder()
        val requestInfo = mock(TransitionRequestInfo::class.java)
        val finishTransaction = mock(SurfaceControl.Transaction::class.java)

        // Act
        controller.handleRequest(transition, requestInfo)
        controller.onTransitionConsumed(transition, aborted = true, finishTransaction)

        // Assert
        assertThat(delegate.onTransitionConsumedCalled).isFalse()
        verify(finishTransaction).setLayer(leash1, 1)
        verify(finishTransaction).setLayer(leash2, 2)
    }

    @Test
    fun mergeTargetNotDelegatedToClient_mergeSkipped() {
        val transitionToBeMerged = Binder()
        val mergeTargetTransition = Binder()
        val requestInfo = mock(TransitionRequestInfo::class.java)

        // Setup merge target to NOT be delegated to client
        delegate.handleRequestReturn = null
        controller.handleRequest(mergeTargetTransition, requestInfo)

        // Setup transition-to-be-merged to be delegated to client
        delegate.handleRequestReturn = AutoTaskStackTransaction()
        controller.handleRequest(transitionToBeMerged, requestInfo)

        // Act
        controller.mergeAnimation(
            transitionToBeMerged,
            mock(TransitionInfo::class.java),
            mock(SurfaceControl.Transaction::class.java),
            mergeTargetTransition,
            mock(TransitionFinishCallback::class.java)
        )

        // Assert
        assertThat(delegate.mergeAnimationCalled).isFalse()
    }

    @Test
    fun transitionToBeMerged_notDelegatedToClient_mergeSkipped() {
        val transitionToBeMerged = Binder()
        val mergeTargetTransition = Binder()
        val requestInfo = mock(TransitionRequestInfo::class.java)

        // Setup transition-to-be-merged to NOT be delegated
        delegate.handleRequestReturn = null
        controller.handleRequest(transitionToBeMerged, requestInfo)

        // Setup merge target to BE delegated
        delegate.handleRequestReturn = AutoTaskStackTransaction()
        controller.handleRequest(mergeTargetTransition, requestInfo)

        // Act
        controller.mergeAnimation(
            transitionToBeMerged,
            mock(TransitionInfo::class.java),
            mock(SurfaceControl.Transaction::class.java),
            mergeTargetTransition,
            mock(TransitionFinishCallback::class.java)
        )

        // Assert
        assertThat(delegate.mergeAnimationCalled).isFalse()
    }

    @Test
    fun transitionFromCore_withAdditionalChangeForExistingTaskStack_taskStacksReconciled() {
        // Arrange
        val taskLeash = mock(SurfaceControl::class.java)
        val (rootTaskInfo, taskListener1) = setupRootTask(taskId = 101, leash = taskLeash)
        val rootTask1Child =
            setupChildTask(taskId = 111, parentTaskId = 101, parentTaskListener = taskListener1)
        val (rootTaskInfo2, taskListener2) = setupRootTask(taskId = 102, leash = taskLeash)
        val rootTask2Child =
            setupChildTask(taskId = 112, parentTaskId = 102, parentTaskListener = taskListener2)
        val (rootTaskInfo3, taskListener3) = setupRootTask(taskId = 103, leash = taskLeash)
        val rootTask3Child =
            setupChildTask(taskId = 113, parentTaskId = 103, parentTaskListener = taskListener3)
        val transaction = AutoTaskStackTransaction().setTaskStackState(
            rootTaskInfo.taskId,
            AutoTaskStackState(Rect(10, 10, 30, 30), true, 0)
        ).setTaskStackState(
            rootTaskInfo2.taskId,
            AutoTaskStackState(Rect(10, 10, 40, 300), true, 0)
        ).setTaskStackState(
            rootTaskInfo3.taskId,
            AutoTaskStackState(Rect(10, 10, 40, 300), false, 900)
        )
        delegate.handleRequestReturn = transaction
        delegate.play = true

        val transition = mock(IBinder::class.java)
        val requestInfo = mock(TransitionRequestInfo::class.java)
        controller.handleRequest(transition, requestInfo)
        val info = TransitionInfoBuilder(TRANSIT_OPEN)
            .addChange(TransitionInfo.Change(rootTaskInfo.token, taskLeash).apply {
                taskInfo = rootTaskInfo
            })
            .addChange(TransitionInfo.Change(rootTaskInfo2.token, taskLeash).apply {
                taskInfo = rootTaskInfo2
                mode = TRANSIT_TO_BACK
            })
            // Send an additional change for the rootTask3 child
            .addChange(TransitionInfo.Change(rootTask3Child.token, taskLeash).apply {
                taskInfo = rootTask3Child
                mode = TRANSIT_OPEN
            })
            .build()

        val startTransaction = mock(SurfaceControl.Transaction::class.java)
        whenever(startTransaction.reparent(any(), any())).thenReturn(startTransaction)
        whenever(startTransaction.setPosition(any(), anyFloat(), anyFloat()))
            .thenReturn(startTransaction)
        whenever(startTransaction.setAlpha(any(), anyFloat())).thenReturn(startTransaction)

        // Act
        val result = controller.startAnimation(
            transition,
            info,
            startTransaction,
            mock(SurfaceControl.Transaction::class.java),
            mock(TransitionFinishCallback::class.java)
        )

        // Assert
        assertThat(result).isTrue()
        assertThat(delegate.lastTaskStackStates!!.find { it.taskId == rootTaskInfo3.taskId })
            .isNotNull()
        assertThat(delegate.lastTaskStackStates).contains(
            TaskStackStateChange(
                taskId = rootTaskInfo2.taskId,
                state = AutoTaskStackState(Rect(10, 10, 40, 300), false, 0)
            )
        )
        assertThat(delegate.lastTaskStackStates).contains(
            TaskStackStateChange(
                taskId = rootTaskInfo3.taskId,
                state = AutoTaskStackState(Rect(10, 10, 40, 300), true, 900)
            )
        )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    fun transitionFromCore_withMUMDVisibleMismatchInTransitChange_taskStacksReconciled() {
        ExtendedMockito.doReturn(true).`when` { AutoWmShellUtils.isMUMDScalableUIEnabled() }

        // Arrange
        val taskLeash = mock(SurfaceControl::class.java)
        val (rootTaskInfo3, taskListener3) = setupRootTask(taskId = 103, leash = taskLeash)
        val rootTask3Child = setupChildTask(
            taskId = 113,
            parentTaskId = 103,
            parentTaskListener = taskListener3
        )

        // Set isAboveBarrier of parent to false
        val transaction = AutoTaskStackTransaction().setTaskStackState(
            rootTaskInfo3.taskId,
            AutoTaskStackState(Rect(10, 10, 40, 300), false, 900)
        )
        delegate.handleRequestReturn = transaction
        delegate.play = true

        val transition = mock(IBinder::class.java)
        val requestInfo = mock(TransitionRequestInfo::class.java)
        controller.handleRequest(transition, requestInfo)

        // Set isVisible of child to true
        rootTask3Child.isVisible = true

        // Set mode of change to TRANSIT_CHANGE
        val info = TransitionInfoBuilder(TRANSIT_CHANGE)
            .addChange(TransitionInfo.Change(rootTask3Child.token, taskLeash).apply {
                taskInfo = rootTask3Child
                mode = TRANSIT_CHANGE
            })
            .build()

        // Act
        val result = controller.startAnimation(
            transition,
            info,
            mock(SurfaceControl.Transaction::class.java, RETURNS_SELF),
            mock(SurfaceControl.Transaction::class.java, RETURNS_SELF),
            mock(TransitionFinishCallback::class.java)
        )

        // Assert
        assertThat(result).isTrue()
        assertThat(delegate.lastTaskStackStates).contains(
            TaskStackStateChange(
                taskId = rootTaskInfo3.taskId,
                state = AutoTaskStackState(
                    Rect(10, 10, 40, 300),
                    true,
                    900
                )
            )
        )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MUMD_CAR_WM_SHELL)
    fun startAnimation_noPendingTransition_MUMDEnabled_reconcilesWithEmptyStates() {
        ExtendedMockito.doReturn(true).`when` { AutoWmShellUtils.isMUMDScalableUIEnabled() }

        // Arrange
        val taskLeash = mock(SurfaceControl::class.java)
        val (rootTaskInfo, _) = setupRootTask(taskId = 100, leash = taskLeash)

        // No set pending transition
        val transition = Binder()

        val info = TransitionInfoBuilder(TRANSIT_OPEN)
            .addChange(TransitionInfo.Change(rootTaskInfo.token, taskLeash).apply {
                taskInfo = rootTaskInfo
                mode = TRANSIT_OPEN
            })
            .build()

        // Act
        val result = controller.startAnimation(
            transition,
            info,
            mock(SurfaceControl.Transaction::class.java),
            mock(SurfaceControl.Transaction::class.java),
            mock(TransitionFinishCallback::class.java)
        )

        // Assert
        assertThat(result).isTrue()

        assertThat(delegate.lastTaskStackStates).isNotNull()
        val changeForTask100 = delegate.lastTaskStackStates!!.find { it.taskId == 100 }

        assertThat(changeForTask100).isNotNull()
        assertThat(changeForTask100!!.state.isAboveBarrier).isTrue()

        assertThat(controller.taskStackStateMap[100]).isNotNull()
    }

    @Test
    fun minLayerCheck_AutoTaskStackTransaction() {
        // Arrange
        val taskLeash = mock(SurfaceControl::class.java)
        val (rootTaskInfo, listener) = setupRootTask(taskId = 18, leash = taskLeash)
        assertThrows(IllegalArgumentException::class.java) {
            AutoTaskStackTransaction().setTaskStackState(
                rootTaskInfo.taskId,
                AutoTaskStackState(Rect(10, 10, 30, 30), true, -1)
            )
        }
    }

    @org.junit.Ignore("Transitions.startTransition is now @NonNull")
    @Test
    fun onBackPressedOnTaskRoot_nullTaskInfo_throwsException() {
        // Arrange
        val (_, taskListener) = setupRootTask(taskId = 1)

        // Act & Assert
        assertThrows(IllegalArgumentException::class.java) {
            taskListener.onBackOnTaskRoot(null, true, false, false)
        }
    }

    @Test
    fun onBackPressedOnTaskRoot_moveTaskToBackFalse_closesTask() {
        // Arrange
        val (rootTask, taskListener) = setupRootTask(taskId = 1)
        val childTask = TestRunningTaskInfoBuilder()
            .setTaskId(10)
            .setParentTaskId(rootTask.taskId)
            .setToken(mock(WindowContainerToken::class.java))
            .build()
        taskListener.onTaskAppeared(childTask, mock(SurfaceControl::class.java))

        // Act
        taskListener.onBackOnTaskRoot(childTask, true, false, false)

        // Assert
        verify(rootTaskStackListener).onBackOnTaskRoot(childTask, true, false, false)
        // The implementation calls ActivityManager.getService().removeTask(), which is a static
        // call and hard to mock. We verify that the move-to-back logic is not triggered.
        verify(taskOrganizer, never()).applyTransaction(any())
        verify(rootTaskStackListener, never()).moveRootTaskToBack(anyOrNull())
    }

    @Test
    fun onBackPressedOnTaskRoot_moveTaskToBack_parentNotFound_delegatesToListener() {
        // Arrange
        val (rootTask, taskListener) = setupRootTask(taskId = 1)
        val childTask = TestRunningTaskInfoBuilder().setTaskId(10).setParentTaskId(999).build()

        // Act
        taskListener.onBackOnTaskRoot(childTask, false, false, false)

        // Assert
        verify(rootTaskStackListener).onBackOnTaskRoot(childTask, false, false, false)
        verify(taskOrganizer, never()).applyTransaction(any())
        verify(rootTaskStackListener).moveRootTaskToBack(childTask)
    }

    @Test
    fun onBackPressedOnTaskRoot_moveTaskToBack_withOpaqueSibling_reordersTask() {
        // Arrange
        val rootTask = TestRunningTaskInfoBuilder()
            .setTaskId(1)
            .setToken(mock(WindowContainerToken::class.java))
            .build()
        val (_, taskListener) = setupRootTask(taskId = 1, task = rootTask)

        val childTaskToMove = TestRunningTaskInfoBuilder()
            .setTaskId(10)
            .setParentTaskId(1)
            .setToken(mock(WindowContainerToken::class.java))
            .build()

        // Act
        taskListener.onBackOnTaskRoot(childTaskToMove, false, false, true)

        // Assert
        verify(rootTaskStackListener).onBackOnTaskRoot(childTaskToMove, false, false, true)
        val wctCaptor = argumentCaptor<WindowContainerTransaction>()
        verify(taskOrganizer).applyTransaction(wctCaptor.capture())
        val wct = wctCaptor.firstValue

        val expectedWct = WindowContainerTransaction()
        expectedWct.reorder(childTaskToMove.token, false)
        assertThat(wct.toString()).isEqualTo(expectedWct.toString())

        verify(rootTaskStackListener, never()).moveRootTaskToBack(anyOrNull())
    }

    @Test
    fun onBackPressedOnTaskRoot_moveTaskToBack_noOpaqueSibling_delegatesToRootTaskStackListener() {
        // Arrange
        val (_, taskListener) = setupRootTask(taskId = 1)
        val childTaskToMove = TestRunningTaskInfoBuilder()
            .setTaskId(10)
            .setParentTaskId(1)
            .build()

        // Act
        taskListener.onBackOnTaskRoot(childTaskToMove, false, false, false)

        // Assert
        verify(rootTaskStackListener).onBackOnTaskRoot(childTaskToMove, false, false, false)
        verify(rootTaskStackListener).moveRootTaskToBack(childTaskToMove)
        verify(taskOrganizer, never()).applyTransaction(any())
    }

    @Test
    fun onBackPressedOnTaskRoot_moveTaskToBack_withTransparentSibling_movesRootTaskToBack() {
        // Arrange
        val (_, taskListener) = setupRootTask(taskId = 1)
        val childTaskToMove = TestRunningTaskInfoBuilder()
            .setTaskId(10)
            .setParentTaskId(1)
            .build()

        // Act
        taskListener.onBackOnTaskRoot(childTaskToMove, false, false, false)

        // Assert
        verify(rootTaskStackListener).onBackOnTaskRoot(childTaskToMove, false, false, false)
        verify(rootTaskStackListener).moveRootTaskToBack(childTaskToMove)
        verify(taskOrganizer, never()).applyTransaction(any())
    }

    @Test
    fun handleRequest_fullscreenTaskWithoutParent_reparentsToLaunchRoot() {
        // Setup an orphaned, fullscreen, non-home task
        val triggerTask = TestRunningTaskInfoBuilder()
            .setTaskId(100)
            .setParentTaskId(INVALID_TASK_ID) // -1
            .setWindowingMode(WINDOWING_MODE_FULLSCREEN)
            .setActivityType(ACTIVITY_TYPE_STANDARD)
            .setDisplayId(DEFAULT_DISPLAY)
            .build()

        // Configure a launch root task for this display in the controller
        val (launchRootTask, _) = setupRootTask(taskId = 200)
        controller.setDefaultRootTaskStackOnDisplay(DEFAULT_DISPLAY, 200)

        // Populate autoTaskStateMap with the root task
        val rootTaskState = AutoTaskStackState(
            bounds = Rect(0, 0, 1000, 1000),
            isAboveBarrier = true,
            layer = 1
        )
        controller.updateTaskStackStates(mapOf(200 to rootTaskState))

        // Create an opening transition request
        val request = TransitionRequestInfo(TRANSIT_OPEN, triggerTask, null)

        // Act
        val wct = controller.handleRequest(Binder(), request)

        // Assert
        assertThat(wct).isNotNull()
        // Ensure that the transaction contains a reparent operation
        assertWctHasReparent(wct!!, triggerTask.token, launchRootTask.token)
    }

    @Test
    fun startAnimation_fullscreenTaskWithoutParent_reparentsToLaunchRoot() {
        // Setup an orphaned, fullscreen, non-home task
        val culpritTask = TestRunningTaskInfoBuilder()
            .setTaskId(100)
            .setParentTaskId(INVALID_TASK_ID)
            .setWindowingMode(WINDOWING_MODE_FULLSCREEN)
            .setActivityType(ACTIVITY_TYPE_STANDARD)
            .setDisplayId(DEFAULT_DISPLAY)
            .build()

        // Configure a launch root task
        val (launchRootTask, _) = setupRootTask(taskId = 200)
        controller.setDefaultRootTaskStackOnDisplay(DEFAULT_DISPLAY, 200)

        // Populate state map
        val rootTaskState = AutoTaskStackState(Rect(0, 0, 1000, 1000), true, 1)
        controller.updateTaskStackStates(mapOf(200 to rootTaskState))

        // Create a transition info where the culprit task is opening but wasn't the trigger
        val info = TransitionInfoBuilder(TRANSIT_OPEN)
            .addChange(TransitionInfo.Change(
                culpritTask.token,
                mock(SurfaceControl::class.java)
            ).apply {
                taskInfo = culpritTask
                mode = TRANSIT_OPEN
            })
            .build()

        // Act
        controller.startAnimation(
            Binder(),
            info,
            mock(SurfaceControl.Transaction::class.java),
            mock(SurfaceControl.Transaction::class.java),
            mock(TransitionFinishCallback::class.java)
        )

        // Assert
        // Verify that a new transition is started for reparenting
        val wctCaptor = argumentCaptor<WindowContainerTransaction>()
        verify(transitions).startTransition(eq(TRANSIT_CHANGE), wctCaptor.capture(), anyOrNull())
        assertWctHasReparent(wctCaptor.firstValue, culpritTask.token, launchRootTask.token)
    }

    @Test
    fun startAnimation_multipleFullscreenTasksWithoutParent_reparentsAllToLaunchRoots() {
        val SECONDARY_DISPLAY_ID = DEFAULT_DISPLAY + 1
        // Setup orphaned, fullscreen, non-home tasks on default display
        val culpritTask1 = TestRunningTaskInfoBuilder()
            .setTaskId(101)
            .setParentTaskId(INVALID_TASK_ID)
            .setWindowingMode(WINDOWING_MODE_FULLSCREEN)
            .setActivityType(ACTIVITY_TYPE_STANDARD)
            .setDisplayId(DEFAULT_DISPLAY)
            .build()
        val culpritTask2 = TestRunningTaskInfoBuilder()
            .setTaskId(102)
            .setParentTaskId(INVALID_TASK_ID)
            .setWindowingMode(WINDOWING_MODE_FULLSCREEN)
            .setActivityType(ACTIVITY_TYPE_STANDARD)
            .setDisplayId(DEFAULT_DISPLAY)
            .build()
        // Setup an orphaned, fullscreen task on a different display
        val culpritTask3 = TestRunningTaskInfoBuilder()
            .setTaskId(103)
            .setParentTaskId(INVALID_TASK_ID)
            .setWindowingMode(WINDOWING_MODE_FULLSCREEN)
            .setActivityType(ACTIVITY_TYPE_STANDARD)
            .setDisplayId(SECONDARY_DISPLAY_ID)
            .build()

        // Configure launch root tasks for both displays
        val (launchRootTask1, _) = setupRootTask(taskId = 200)
        controller.setDefaultRootTaskStackOnDisplay(DEFAULT_DISPLAY, 200)

        val (launchRootTask2, _) = setupRootTask(
            taskId = 300,
            task = TestRunningTaskInfoBuilder().setTaskId(
                300
            ).setDisplayId(SECONDARY_DISPLAY_ID).build()
        )
        controller.setDefaultRootTaskStackOnDisplay(SECONDARY_DISPLAY_ID, 300)

        // Populate state map
        val rootTaskState = AutoTaskStackState(Rect(0, 0, 1000, 1000), true, 1)
        controller.updateTaskStackStates(mapOf(200 to rootTaskState, 300 to rootTaskState))

        // Create a transition info where all culprit tasks are opening
        val info = TransitionInfoBuilder(TRANSIT_OPEN)
            .addChange(TransitionInfo.Change(
                culpritTask1.token,
                mock(SurfaceControl::class.java)
            ).apply {
                taskInfo = culpritTask1
                mode = TRANSIT_OPEN
            })
            .addChange(TransitionInfo.Change(
                culpritTask2.token,
                mock(SurfaceControl::class.java)
            ).apply {
                taskInfo = culpritTask2
                mode = TRANSIT_OPEN
            })
            .addChange(TransitionInfo.Change(
                culpritTask3.token,
                mock(SurfaceControl::class.java)
            ).apply {
                taskInfo = culpritTask3
                mode = TRANSIT_OPEN
            })
            .build()

        // Act
        controller.startAnimation(
            Binder(),
            info,
            mock(SurfaceControl.Transaction::class.java),
            mock(SurfaceControl.Transaction::class.java),
            mock(TransitionFinishCallback::class.java)
        )

        // Assert
        // Verify that a new transition is started for reparenting
        val wctCaptor = argumentCaptor<WindowContainerTransaction>()
        verify(transitions).startTransition(eq(TRANSIT_CHANGE), wctCaptor.capture(), anyOrNull())
        val wct = wctCaptor.firstValue
        assertWctHasReparent(wct, culpritTask1.token, launchRootTask1.token)
        assertWctHasReparent(wct, culpritTask2.token, launchRootTask1.token)
        assertWctHasReparent(wct, culpritTask3.token, launchRootTask2.token)
    }

    @Test
    fun startAnimation_appTaskOpening_reparentsToRootTask() {
        // Arrange
        val rootTaskLeash = mock(SurfaceControl::class.java)
        val appTaskLeash = mock(SurfaceControl::class.java)
        val tdaLeash = mock(SurfaceControl::class.java)
        val (rootTask, taskListener) = setupRootTask(taskId = 13, leash = rootTaskLeash)
        val appTask =
            setupChildTask(
                taskId = 1001,
                parentTaskId = 13,
                parentTaskListener = taskListener
            )

        val startTransaction = mock(SurfaceControl.Transaction::class.java)
        whenever(startTransaction.reparent(any(), any())).thenReturn(startTransaction)
        whenever(startTransaction.setPosition(any(), anyFloat(), anyFloat()))
            .thenReturn(startTransaction)
        whenever(startTransaction.setAlpha(any(), anyFloat())).thenReturn(startTransaction)

        val info = TransitionInfoBuilder(TRANSIT_OPEN)
            .addChange(TransitionInfo.Change(appTask.token, appTaskLeash).apply {
                taskInfo = appTask
                mode = TRANSIT_OPEN
            })
            .build()

        whenever(rootTdaOrganizer.getDisplayAreaLeash(anyInt())).thenReturn(tdaLeash)
        rootTask.displayAreaFeatureId = 1
        whenever(rootTdaOrganizer.getDisplayAreaInfo(anyInt())).thenReturn(
            android.window.DisplayAreaInfo(
                WindowContainerToken.createProxy("test"),
                displayId,
                rootTask.displayAreaFeatureId
            )
        )

        // Act
        controller.startAnimation(
            Binder(),
            info,
            startTransaction,
            mock(SurfaceControl.Transaction::class.java),
            mock(TransitionFinishCallback::class.java)
        )

        // Assert
        // Verify App Task reparenting
        verify(startTransaction).reparent(appTaskLeash, rootTaskLeash)
        verify(startTransaction).setPosition(appTaskLeash, 0f, 0f)
        verify(startTransaction).setAlpha(appTaskLeash, 1f)
    }

    @Test
    fun startAnimation_withActivityTransitionInfo_whenTaskInfoIsNull_reparentsToRootTask() {
        // Arrange
        val displayId = DEFAULT_DISPLAY
        val tdaToken = android.window.WindowContainerToken.createProxy("test")
        val tdaLeash = mock(SurfaceControl::class.java)

        whenever(rootTdaOrganizer.displayIds).thenReturn(intArrayOf(displayId))
        whenever(rootTdaOrganizer.getDisplayAreaInfo(displayId)).thenReturn(
            android.window.DisplayAreaInfo(tdaToken, displayId, 1)
        )
        whenever(rootTdaOrganizer.getDisplayAreaLeash(displayId)).thenReturn(tdaLeash)

        val rootTaskLeash = mock(SurfaceControl::class.java)
        val appTaskLeash = mock(SurfaceControl::class.java)
        val (rootTask, taskListener) = setupRootTask(taskId = 100, leash = rootTaskLeash)

        val appTaskInfo = TestRunningTaskInfoBuilder()
            .setTaskId(200)
            .setParentTaskId(100)
            .build()
        taskListener.onTaskAppeared(appTaskInfo, appTaskLeash)

        val startTransaction = mock(SurfaceControl.Transaction::class.java, RETURNS_SELF)

        // The taskInfo is null but activityTransitionInfo is present
        val mockActivityInfo = mock(ActivityTransitionInfo::class.java)
        whenever(mockActivityInfo.taskId).thenReturn(appTaskInfo.taskId)

        val change = TransitionInfo.Change(appTaskInfo.token, appTaskLeash).apply {
            taskInfo = null // Explicitly null to simulate the problematic case
            setActivityTransitionInfo(mockActivityInfo)
            mode = TRANSIT_OPEN
        }

        val info = TransitionInfoBuilder(TRANSIT_OPEN)
            .addChange(change)
            .build()

        // Act
        controller.startAnimation(
            Binder(),
            info,
            startTransaction,
            mock(SurfaceControl.Transaction::class.java),
            mock(TransitionFinishCallback::class.java)
        )

        // Assert
        verify(startTransaction).reparent(appTaskLeash, rootTaskLeash)
        verify(startTransaction).setPosition(appTaskLeash, 0f, 0f)
        verify(startTransaction).setAlpha(appTaskLeash, 1f)
    }

    @Test
    fun handleRequest_barrierTask_doesNotReparent() {
        // Setup a fullscreen task that looks like it needs reparenting
        val barrierTask = TestRunningTaskInfoBuilder()
            .setTaskId(100)
            .setParentTaskId(INVALID_TASK_ID)
            .setWindowingMode(WINDOWING_MODE_FULLSCREEN)
            .setActivityType(ACTIVITY_TYPE_STANDARD)
            .setDisplayId(DEFAULT_DISPLAY)
            .build()

        // Configure this task as a barrier in the repository
        whenever(mAutoTaskRepository.getBarrierToken(DEFAULT_DISPLAY)).thenReturn(barrierTask.token)

        // Configure a launch root task
        setupRootTask(taskId = 200)
        controller.setDefaultRootTaskStackOnDisplay(DEFAULT_DISPLAY, 200)

        // Create an opening transition request
        val request = TransitionRequestInfo(TRANSIT_OPEN, barrierTask, null)

        // Act
        val wct = controller.handleRequest(Binder(), request)

        // Assert
        assertThat(wct).isNotNull()
        assertWctHasNoReparent(wct!!, barrierTask.token)
    }

    /**
     * Asserts that the given [WindowContainerTransaction] does NOT contain a reparent operation
     * for the [task].
     */
    private fun assertWctHasNoReparent(
        wct: WindowContainerTransaction,
        task: WindowContainerToken
    ) {
        val hierarchyOps = wct.hierarchyOps
        val hasReparent = hierarchyOps.any { op ->
            op.type == HIERARCHY_OP_TYPE_REPARENT &&
                    op.container == task.asBinder()
        }
        assertWithMessage(
            "WCT should NOT contain a reparent operation for task $task"
        ).that(hasReparent).isFalse()
    }

    /**
     * Asserts that the given [WindowContainerTransaction] contains a reparent operation
     * for the [task] to the [parent].
     */
    private fun assertWctHasReparent(
        wct: WindowContainerTransaction,
        task: WindowContainerToken,
        parent: WindowContainerToken?
    ) {
        val hierarchyOps = wct.hierarchyOps
        val hasReparent = hierarchyOps.any { op ->
            op.type == HIERARCHY_OP_TYPE_REPARENT &&
                    op.container == task.asBinder() &&
                    op.newParent == parent?.asBinder()
        }
        assertWithMessage(
            "WCT should contain a reparent operation for task $task to parent $parent"
        ).that(hasReparent).isTrue()
    }

    @Test
    fun handleRequest_homeTaskOpening_setsTaskStackStatesIfNotSet() {
        // Verifies that when a Home task opens, the controller restores the states
        // (including isAboveBarrier) of existing task stacks that are not explicitly updated.

        // Arrange
        val (rootTask1, _) = setupRootTask(taskId = 101)

        val state1 = AutoTaskStackState(Rect(0, 0, 100, 100), true, 1)
        controller.updateTaskStackStates(mapOf(
            101 to state1
        ))

        val homeTask = TestRunningTaskInfoBuilder()
            .setTaskId(100)
            .setWindowingMode(WINDOWING_MODE_FULLSCREEN)
            .setActivityType(ACTIVITY_TYPE_HOME)
            .build().apply {
                baseIntent = Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
            }

        val request = TransitionRequestInfo(TRANSIT_OPEN, homeTask, null)
        val transition = Binder()

        delegate.handleRequestReturn = null // Force CarWmShell to take control

        // Act
        val wct = controller.handleRequest(transition, request)

        // Assert
        assertThat(wct).isNotNull()
        val expectedWct = WindowContainerTransaction()
            .setBounds(rootTask1.token, state1.bounds)
            .reorder(rootTask1.token, state1.isAboveBarrier)

        assertThat(wct.toString()).isEqualTo(expectedWct.toString())
    }

    @Test
    fun startAnimation_openingTaskOnInvisibleTda_forcesTdaVisible() {
        // Arrange
        val displayId = DEFAULT_DISPLAY
        val tdaToken = android.window.WindowContainerToken.createProxy("test")
        val tdaLeash = mock(SurfaceControl::class.java)
        val taskLeash = mock(SurfaceControl::class.java)
        val taskInfo = TestRunningTaskInfoBuilder()
            .setTaskId(100)
            .setDisplayId(displayId)
            .build()

        whenever(rootTdaOrganizer.displayIds).thenReturn(intArrayOf(displayId))
        whenever(rootTdaOrganizer.getDisplayAreaInfo(displayId)).thenReturn(
            android.window.DisplayAreaInfo(tdaToken, displayId, 1)
        )
        whenever(rootTdaOrganizer.getDisplayAreaLeash(displayId)).thenReturn(tdaLeash)

        val startTransaction = mock(SurfaceControl.Transaction::class.java)
        val finishTransaction = mock(SurfaceControl.Transaction::class.java)

        // Transition 1: TDA becomes invisible
        val tdaCloseInfo = TransitionInfoBuilder(TRANSIT_TO_BACK)
            .addChange(TransitionInfo.Change(tdaToken, tdaLeash).apply {
                mode = TRANSIT_TO_BACK
            })
            .build()

        controller.startAnimation(
            Binder(),
            tdaCloseInfo,
            mock(SurfaceControl.Transaction::class.java),
            mock(SurfaceControl.Transaction::class.java),
            mock(TransitionFinishCallback::class.java)
        )

        // Transition 2: Task opens on that display
        val taskOpenInfo = TransitionInfoBuilder(TRANSIT_OPEN)
            .addChange(TransitionInfo.Change(taskInfo.token, taskLeash).apply {
                this.taskInfo = taskInfo
                mode = TRANSIT_OPEN
            })
            .build()

        // Act
        controller.startAnimation(
            Binder(),
            taskOpenInfo,
            startTransaction,
            finishTransaction,
            mock(TransitionFinishCallback::class.java)
        )

        // Assert
        verify(startTransaction).show(tdaLeash)
        verify(finishTransaction).show(tdaLeash)
    }

    @Test
    fun moveTaskToDisplay_taskNotFound_doesNothing() {
        whenever(taskOrganizer.getRunningTaskInfo(TASK_ID)).thenReturn(null)

        controller.moveTaskToDisplay(TASK_ID, TARGET_DISPLAY_ID)

        verify(rootTdaOrganizer, never()).getDisplayAreaInfo(anyInt())
        verify(rootTdaOrganizer, never()).registerListener(anyInt(), any())
        verify(transitions, never()).startTransition(anyInt(), any(), anyOrNull())
    }

    @Test
    @EnableFlags(com.android.wm.shell.Flags.FLAG_ENABLE_AUTO_TASK_STACK_CONTROLLER)
    fun moveTaskToDisplay_tdaAlreadyExists_reparentsImmediately() {
        val taskToken = WindowContainerToken.createProxy("taskToken")
        val taskInfo = TestRunningTaskInfoBuilder().setTaskId(TASK_ID).setToken(taskToken).build()
        val tdaToken = WindowContainerToken.createProxy("tdaToken")
        val daInfo = DisplayAreaInfo(tdaToken, TARGET_DISPLAY_ID, 1)

        whenever(taskOrganizer.getRunningTaskInfo(TASK_ID)).thenReturn(taskInfo)
        whenever(rootTdaOrganizer.getDisplayAreaInfo(TARGET_DISPLAY_ID)).thenReturn(daInfo)

        controller.moveTaskToDisplay(TASK_ID, TARGET_DISPLAY_ID)

        val wctCaptor = argumentCaptor<WindowContainerTransaction>()
        verify(transitions).startTransition(eq(TRANSIT_CHANGE), wctCaptor.capture(), eq(controller))
        verify(rootTdaOrganizer, never()).registerListener(anyInt(), any())
    }

    @Test
    @EnableFlags(com.android.wm.shell.Flags.FLAG_ENABLE_AUTO_TASK_STACK_CONTROLLER)
    fun moveTaskToDisplay_tdaNotReady_reparentsOnAppeared() {
        val customShellExecutor = mock(ShellExecutor::class.java)
        whenever(
            customShellExecutor.execute(any())
        ).thenAnswer { (it.arguments[0] as Runnable).run() }
        val controllerWithCustomExecutor =
            AutoTaskStackControllerImpl(
                taskOrganizer = taskOrganizer,
                shellMainThread = customShellExecutor,
                transitions = transitions,
                rootTdaOrganizer = rootTdaOrganizer,
                context = context,
                autoTaskRepository = mAutoTaskRepository,
                autoTransitionHandlerMediator = mAutoTransitionHandlerMediator,
                unused = mAutoWmShellCommandHandler,
            )
        val taskToken = WindowContainerToken.createProxy("taskToken")
        val taskInfo = TestRunningTaskInfoBuilder().setTaskId(TASK_ID).setToken(taskToken).build()
        val tdaToken = WindowContainerToken.createProxy("tdaToken")
        val daInfo = DisplayAreaInfo(tdaToken, TARGET_DISPLAY_ID, 1)

        whenever(taskOrganizer.getRunningTaskInfo(TASK_ID)).thenReturn(taskInfo)
        whenever(rootTdaOrganizer.getDisplayAreaInfo(TARGET_DISPLAY_ID)).thenReturn(null)

        controllerWithCustomExecutor.moveTaskToDisplay(TASK_ID, TARGET_DISPLAY_ID)

        val listenerCaptor =
            argumentCaptor<RootTaskDisplayAreaOrganizer.RootTaskDisplayAreaListener>()
        verify(rootTdaOrganizer).registerListener(eq(TARGET_DISPLAY_ID), listenerCaptor.capture())
        val timeoutCaptor = argumentCaptor<Runnable>()
        verify(customShellExecutor).executeDelayed(timeoutCaptor.capture(), eq(2000L))

        listenerCaptor.firstValue.onDisplayAreaAppeared(daInfo)

        verify(
            transitions
        ).startTransition(eq(TRANSIT_CHANGE), any(), eq(controllerWithCustomExecutor))
        verify(
            rootTdaOrganizer
        ).unregisterListener(eq(TARGET_DISPLAY_ID), eq(listenerCaptor.firstValue))
        verify(customShellExecutor).removeCallbacks(eq(timeoutCaptor.firstValue))
    }

    @Test
    @EnableFlags(com.android.wm.shell.Flags.FLAG_ENABLE_AUTO_TASK_STACK_CONTROLLER)
    fun moveTaskToDisplay_tdaNotReady_timesOut() {
        val customShellExecutor = mock(ShellExecutor::class.java)
        whenever(
            customShellExecutor.execute(any())
        ).thenAnswer { (it.arguments[0] as Runnable).run() }
        val controllerWithCustomExecutor =
            AutoTaskStackControllerImpl(
                taskOrganizer = taskOrganizer,
                shellMainThread = customShellExecutor,
                transitions = transitions,
                rootTdaOrganizer = rootTdaOrganizer,
                context = context,
                autoTaskRepository = mAutoTaskRepository,
                autoTransitionHandlerMediator = mAutoTransitionHandlerMediator,
                unused = mAutoWmShellCommandHandler,
            )
        val taskToken = WindowContainerToken.createProxy("taskToken")
        val taskInfo = TestRunningTaskInfoBuilder().setTaskId(TASK_ID).setToken(taskToken).build()

        whenever(taskOrganizer.getRunningTaskInfo(TASK_ID)).thenReturn(taskInfo)
        whenever(rootTdaOrganizer.getDisplayAreaInfo(TARGET_DISPLAY_ID)).thenReturn(null)

        controllerWithCustomExecutor.moveTaskToDisplay(TASK_ID, TARGET_DISPLAY_ID)

        val listenerCaptor =
            argumentCaptor<RootTaskDisplayAreaOrganizer.RootTaskDisplayAreaListener>()
        verify(rootTdaOrganizer).registerListener(eq(TARGET_DISPLAY_ID), listenerCaptor.capture())
        val timeoutCaptor = argumentCaptor<Runnable>()
        verify(customShellExecutor).executeDelayed(timeoutCaptor.capture(), eq(2000L))

        timeoutCaptor.firstValue.run()

        verify(
            rootTdaOrganizer
        ).unregisterListener(eq(TARGET_DISPLAY_ID), eq(listenerCaptor.firstValue))
        verify(transitions, never()).startTransition(anyInt(), any(), anyOrNull())
    }

    @Test
    @EnableFlags(com.android.wm.shell.Flags.FLAG_ENABLE_AUTO_TASK_STACK_CONTROLLER)
    fun moveTaskToDisplay_tdaNotReady_taskVanished_cancelsMove() {
        val customShellExecutor = mock(ShellExecutor::class.java)
        whenever(
            customShellExecutor.execute(any())
        ).thenAnswer { (it.arguments[0] as Runnable).run() }
        val controllerWithCustomExecutor =
            AutoTaskStackControllerImpl(
                taskOrganizer = taskOrganizer,
                shellMainThread = customShellExecutor,
                transitions = transitions,
                rootTdaOrganizer = rootTdaOrganizer,
                context = context,
                autoTaskRepository = mAutoTaskRepository,
                autoTransitionHandlerMediator = mAutoTransitionHandlerMediator,
                unused = mAutoWmShellCommandHandler,
            )
        val taskToken = WindowContainerToken.createProxy("taskToken")
        val taskInfo = TestRunningTaskInfoBuilder().setTaskId(TASK_ID).setToken(taskToken).build()
        val tdaToken = WindowContainerToken.createProxy("tdaToken")
        val daInfo = DisplayAreaInfo(tdaToken, TARGET_DISPLAY_ID, 1)

        whenever(taskOrganizer.getRunningTaskInfo(TASK_ID)).thenReturn(taskInfo)
        whenever(rootTdaOrganizer.getDisplayAreaInfo(TARGET_DISPLAY_ID)).thenReturn(null)

        controllerWithCustomExecutor.moveTaskToDisplay(TASK_ID, TARGET_DISPLAY_ID)

        val listenerCaptor =
            argumentCaptor<RootTaskDisplayAreaOrganizer.RootTaskDisplayAreaListener>()
        verify(rootTdaOrganizer).registerListener(eq(TARGET_DISPLAY_ID), listenerCaptor.capture())
        val timeoutCaptor = argumentCaptor<Runnable>()
        verify(customShellExecutor).executeDelayed(timeoutCaptor.capture(), eq(2000L))

        whenever(taskOrganizer.getRunningTaskInfo(TASK_ID)).thenReturn(null)

        listenerCaptor.firstValue.onDisplayAreaAppeared(daInfo)

        verify(transitions, never()).startTransition(anyInt(), any(), anyOrNull())
        verify(
            rootTdaOrganizer
        ).unregisterListener(eq(TARGET_DISPLAY_ID), eq(listenerCaptor.firstValue))
        verify(customShellExecutor).removeCallbacks(eq(timeoutCaptor.firstValue))
    }
}
