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

import android.graphics.Rect;
import android.os.Build;
import android.util.ArraySet;
import android.util.Slog;
import android.view.Display;
import android.view.InsetsFrameProvider;

import com.android.wm.shell.dagger.WMSingleton;
import com.android.wm.shell.sysui.ShellCommandHandler;

import dagger.Lazy;

import java.io.PrintWriter;
import java.util.List;

import javax.inject.Inject;

/**
 * Handles the shell commands for the Car Wm Shell.
 *
 * <p> Use with {@code adb shell wm shell car-wm-shell &lt;command&gt;}.
 */
@WMSingleton
public final class AutoWmShellCommandHandler implements
        ShellCommandHandler.ShellCommandActionHandler {

    private static final String COMMAND_HELP = "help";
    private static final String COMMAND_DUMP = "dump";
    private static final String COMMAND_GET_ROOT_TASKS = "get-root-tasks";
    private static final String COMMAND_SET_FOCUS_ROOT_TASK = "set-focus-root-task";
    private static final String COMMAND_GET_INSETS = "get-insets";
    private static final String COMMAND_UPDATE_INSET = "update-inset";
    private static final String COMMAND_REMOVE_INSET = "remove-inset";
    private static final String COMMAND_CREATE_ROOT_TASK = "create-root-task";
    private static final String COMMAND_DELETE_ROOT_TASK = "delete-root-task";
    private static final String COMMAND_UPDATE_ROOT_TASK = "update-root-task";

    private final AutoLayoutManager mAutoLayoutManager;
    private final AutoCaptionController mAutoCaptionController;
    private final Lazy<AutoTaskStackController> mAutoTaskStackController;
    private final AutoDecorManager mAutoDecorManager;
    private final AutoTaskRepository mTaskRepository;
    private final ArraySet<Integer> mShellCreatedDebugRootTaskIds = new ArraySet<>();

    @Inject
    AutoWmShellCommandHandler(ShellCommandHandler shellCommandHandler,
            Lazy<AutoTaskStackController> autoTaskStackController,
            AutoTaskRepository taskRepository,
            AutoDecorManager autoDecorManager,
            AutoLayoutManager autoLayoutManager,
            AutoCaptionController autoCaptionController) {
        shellCommandHandler.addCommandCallback("car-wm-shell", this, this);
        shellCommandHandler.addDumpCallback(this::dump, this);
        mAutoTaskStackController = autoTaskStackController;
        mAutoDecorManager = autoDecorManager;
        mTaskRepository = taskRepository;
        mAutoLayoutManager = autoLayoutManager;
        mAutoCaptionController = autoCaptionController;
    }

    private void setFocusedRootTask(String[] args, PrintWriter pw) {
        if (args.length > 1) {
            int rootTaskId = Integer.parseInt(args[1]);
            AutoTaskStackTransaction ast = new AutoTaskStackTransaction().setFocusedTaskStack(
                    rootTaskId);
            AutoTaskStackControllerImpl impl =
                    (AutoTaskStackControllerImpl) mAutoTaskStackController.get();
            impl.startTransition(ast);
            pw.println("Focus set to root task " + rootTaskId);
            return;
        }

        pw.println("Invalid argument. Usage set-focus-root-task <Root-task-id>");
    }

    private void printRootTasks(String[] args, PrintWriter pw) {
        AutoTaskStackControllerImpl impl =
                (AutoTaskStackControllerImpl) mAutoTaskStackController.get();
        List<AutoTaskStack> tasks = impl.getRootTasks();
        pw.println("Root tasks: " + tasks.size());
        for (AutoTaskStack task : tasks) {
            RootTaskStack rootTaskStack = (RootTaskStack) task;
            if (rootTaskStack != null) {
                pw.println("ID: " + task.getId() + " Name: " + task.getName() + " Top Activity: "
                        + rootTaskStack.getRootTaskInfo().topActivity);
            }
        }
    }

    @Override
    public boolean onShellCommand(String[] args, PrintWriter pw) {
        if (Build.IS_USER) {
            // User builds are not supported.
            pw.println("User builds are not supported.");
            return false;
        }
        // More commands can be added here.
        switch (args[0]) {
            case COMMAND_HELP:
                pw.println("USAGE: adb shell wm shell car-wm-shell <supported-commands>");
                pw.println("supported-commands:");
                printShellCommandHelp(pw, "\t");
                return true;
            case COMMAND_DUMP:
                dump(args, pw, "");
                return true;
            case COMMAND_GET_ROOT_TASKS:
                printRootTasks(args, pw);
                return true;
            case COMMAND_SET_FOCUS_ROOT_TASK:
                setFocusedRootTask(args, pw);
                return true;
            case COMMAND_GET_INSETS:
                getInsets(args, pw);
                return true;
            case COMMAND_UPDATE_INSET:
                updateInset(args, pw);
                return true;
            case COMMAND_REMOVE_INSET:
                removeInset(args, pw);
                return true;
            case COMMAND_CREATE_ROOT_TASK: {
                TaskArgs parsed = parseTaskArgs(args, pw, /* isUpdate= */ false);
                if (parsed != null) {
                    createRootTask(parsed, pw);
                }
                return true;
            }
            case COMMAND_DELETE_ROOT_TASK: {
                TaskArgs parsed = parseTaskArgs(args, pw, /* isUpdate= */ true);
                if (parsed != null) {
                    deleteRootTask(parsed, pw);
                }
                return true;
            }
            case COMMAND_UPDATE_ROOT_TASK: {
                TaskArgs parsed = parseTaskArgs(args, pw, /* isUpdate= */ true);
                if (parsed != null) {
                    updateRootTask(parsed, pw);
                }
                return true;
            }
            default:
                pw.println("Invalid command: " + args[0]);
                return false;
        }
    }

    private void removeInset(String[] args, PrintWriter pw) {
        if (args.length < 4) {
            pw.println(
                    "Invalid argument. Usage:remove-inset <Root-task-id> <index-id> <inset-type>");
            return;
        }
        int rootTaskId = Integer.parseInt(args[1]);
        int index = Integer.parseInt(args[2]);
        int insetType = Integer.parseInt(args[3]);
        mAutoLayoutManager.removeInsets(mTaskRepository.getRootTaskStack(rootTaskId), index,
                insetType);
        pw.println("Inset removed. Index: " + index + " type: " + insetType);
    }

    private void updateInset(String[] args, PrintWriter pw) {
        if (args.length < 7) {
            pw.println(
                    "Invalid argument. Usage:remove-inset <Root-task-id> <index-id> <inset-type> "
                            + "<frame-rect>");
            return;
        }

        int rootTaskId = Integer.parseInt(args[1]);
        int index = Integer.parseInt(args[2]);
        int insetType = Integer.parseInt(args[3]);
        Rect rect = new Rect(Integer.parseInt(args[4]), Integer.parseInt(args[5]),
                Integer.parseInt(args[6]), Integer.parseInt(args[7]));
        mAutoLayoutManager.addOrUpdateInsets(mTaskRepository.getRootTaskStack(rootTaskId), index,
                insetType, rect);
        pw.println("Inset updated. Index: " + index + " type: " + insetType + " frame: " + rect);
    }

    private void getInsets(String[] args, PrintWriter pw) {
        int rootTaskId = Integer.parseInt(args[1]);
        ArraySet<InsetsFrameProvider> insets = mAutoLayoutManager.getInsets(rootTaskId);

        if (insets != null) {
            pw.println("RootTaskId: " + rootTaskId + " has " + insets.size() + " insets.");
            for (InsetsFrameProvider inset: insets) {
                pw.println("Index: " + inset.getIndex() + " Type: "
                        + inset.getType() + " Bounds: " + inset.getArbitraryRectangle());
            }
        } else {
            pw.println("RootTaskId: " + rootTaskId + " has no insets.");
        }
    }

    void dump(String[] args, PrintWriter pw, String prefix) {
        if (args.length > 1) {
            switch (args[1]) {
                case "AutoTaskRepository":
                    mTaskRepository.dump(pw, prefix);
                    return;
                case "AutoDecorManager":
                    mAutoDecorManager.dump(pw, prefix);
                    return;
                case "AutoTaskStackController":
                    ((AutoTaskStackControllerImpl) mAutoTaskStackController.get()).dump(pw, prefix);
                    return;
                case "AutoLayoutManager":
                    mAutoLayoutManager.dump(pw, prefix);
                    return;
                case "AutoCaptionController":
                    mAutoCaptionController.dump(pw, prefix);
                    return;
            }
        }
        // dump everything
        dump(pw, prefix);
    }

    void dump(PrintWriter pw, String prefix) {
        ((AutoTaskStackControllerImpl) mAutoTaskStackController.get()).dump(pw, prefix);
        mAutoDecorManager.dump(pw, prefix);
        mTaskRepository.dump(pw, prefix);
        mAutoLayoutManager.dump(pw, prefix);
        mAutoCaptionController.dump(pw, prefix);
    }

    private static class TaskArgs {
        Integer mId = null;
        String mName = null;
        Integer mDisplayId = null;
        Rect mBounds = null;
        Boolean mIsAboveBarrier = null;
        Integer mLayer = null;
    }

    private TaskArgs parseTaskArgs(String[] args, PrintWriter pw, boolean isUpdate) {
        TaskArgs parsed = new TaskArgs();
        for (int i = 1; i < args.length; i++) {
            String arg = args[i];
            switch (arg) {
                case "--id":
                    if (isUpdate) {
                        if (i + 1 < args.length) {
                            try {
                                parsed.mId = Integer.parseInt(args[++i]);
                            } catch (NumberFormatException e) {
                                pw.println("Error: Invalid task ID: " + args[i]);
                                return null;
                            }
                        } else {
                            pw.println("Error: Missing value for --id");
                            return null;
                        }
                    } else {
                        pw.println("Error: Unknown argument: " + arg);
                        return null;
                    }
                    break;
                case "--name":
                    if (i + 1 < args.length) {
                        parsed.mName = args[++i];
                        if (parsed.mName.trim().isEmpty()) {
                            pw.println("Error: --name cannot be empty.");
                            return null;
                        }
                    } else {
                        pw.println("Error: Missing value for --name");
                        return null;
                    }
                    break;
                case "-d":
                case "--display":
                    if (!isUpdate) {
                        if (i + 1 < args.length) {
                            try {
                                parsed.mDisplayId = Integer.parseInt(args[++i]);
                            } catch (NumberFormatException e) {
                                pw.println("Error: Invalid display ID: " + args[i]);
                                return null;
                            }
                        } else {
                            pw.println("Error: Missing value for --display");
                            return null;
                        }
                    } else {
                        pw.println("Error: Unknown argument: " + arg);
                        return null;
                    }
                    break;
                case "-b":
                case "--bounds":
                    if (i + 1 < args.length) {
                        String boundsStr = args[++i];
                        String[] coords = boundsStr.split(",");
                        if (coords.length == 4) {
                            try {
                                int left = Integer.parseInt(coords[0]);
                                int top = Integer.parseInt(coords[1]);
                                int right = Integer.parseInt(coords[2]);
                                int bottom = Integer.parseInt(coords[3]);
                                parsed.mBounds = new Rect(left, top, right, bottom);
                            } catch (NumberFormatException e) {
                                pw.println("Error: Invalid bounds format: " + boundsStr);
                                return null;
                            }
                        } else {
                            pw.println("Error: Bounds must be left,top,right,bottom");
                            return null;
                        }
                    } else {
                        pw.println("Error: Missing value for --bounds");
                        return null;
                    }
                    break;
                case "-a":
                case "--above-barrier":
                    if (i + 1 < args.length) {
                        parsed.mIsAboveBarrier = Boolean.parseBoolean(args[++i]);
                    } else {
                        pw.println("Error: Missing value for --above-barrier");
                        return null;
                    }
                    break;
                case "-l":
                case "--layer":
                    if (i + 1 < args.length) {
                        try {
                            parsed.mLayer = Integer.parseInt(args[++i]);
                        } catch (NumberFormatException e) {
                            pw.println("Error: Invalid layer: " + args[i]);
                            return null;
                        }
                    } else {
                        pw.println("Error: Missing value for --layer");
                        return null;
                    }
                    break;
                default:
                    pw.println("Error: Unknown argument: " + arg);
                    return null;
            }
        }

        if (isUpdate) {
            if (parsed.mId == null && parsed.mName == null) {
                pw.println("Error: Either --id or --name must be specified.");
                return null;
            }
            if (parsed.mId != null && parsed.mName != null) {
                pw.println("Error: Specify either --id or --name, not both.");
                return null;
            }
        } else {
            if (parsed.mName == null) {
                pw.println("Error: --name is mandatory.");
                return null;
            }
        }

        return parsed;
    }

    /**
     * Spawns a new root task stack.
     *
     * <p>Example:
     * {@code adb shell wm shell car-wm-shell create-root-task --name left-task -b 0,0,300,800}
     */
    private void createRootTask(TaskArgs parsed, PrintWriter pw) {
        AutoTaskStackControllerImpl impl =
                (AutoTaskStackControllerImpl) mAutoTaskStackController.get();

        RootTaskStackListener debugListener = new RootTaskStackListener() {
            @Override
            public void onRootTaskStackAppeared(RootTaskStack stack) {
                Slog.d("AutoWmShellCommandHandler", "onRootTaskStackAppeared ID: "
                        + stack.getId() + " Name: " + stack.getName());
            }

            @Override
            public void onRootTaskStackInfoChanged(RootTaskStack stack) {
                Slog.d("AutoWmShellCommandHandler", "onRootTaskStackInfoChanged ID: "
                        + stack.getId() + " Name: " + stack.getName());
            }

            @Override
            public void onRootTaskStackDestroyed(RootTaskStack stack) {
                Slog.d("AutoWmShellCommandHandler", "onRootTaskStackDestroyed ID: "
                        + stack.getId() + " Name: " + stack.getName());
                mShellCreatedDebugRootTaskIds.remove(stack.getId());
            }
        };

        int displayId = parsed.mDisplayId != null ? parsed.mDisplayId : Display.DEFAULT_DISPLAY;
        String name = parsed.mName;
        if (!name.startsWith("debug-")) {
            name = "debug-" + name;
        }
        RootTaskStack rootTaskStack;
        try {
            rootTaskStack = impl.createRootTaskStack(displayId, name, debugListener);
        } catch (IllegalArgumentException e) {
            pw.println("Error: " + e.getMessage());
            return;
        }

        if (rootTaskStack == null) {
            pw.println("Error: Failed to create root task stack.");
            return;
        }

        int taskId = rootTaskStack.getId();
        mShellCreatedDebugRootTaskIds.add(taskId);

        boolean isAboveBarrier = parsed.mIsAboveBarrier != null ? parsed.mIsAboveBarrier : true;
        int layer = parsed.mLayer != null ? parsed.mLayer : 0;

        if (parsed.mBounds != null || !isAboveBarrier || layer != 0) {
            AutoTaskStackState state = new AutoTaskStackState(
                    parsed.mBounds != null ? parsed.mBounds : new Rect(),
                    isAboveBarrier,
                    layer
            );
            AutoTaskStackTransaction transaction = new AutoTaskStackTransaction()
                    .setTaskStackState(taskId, state);
            impl.startTransition(transaction);
        }

        pw.println("Created root task with ID: " + taskId);
    }

    private AutoTaskStack findRootTask(Integer id, String name, List<AutoTaskStack> tasks) {
        if (id != null) {
            for (AutoTaskStack task : tasks) {
                if (task.getId() == id) {
                    return task;
                }
            }
        } else if (name != null) {
            String targetName = name.startsWith("debug-") ? name : "debug-" + name;
            for (AutoTaskStack task : tasks) {
                if (targetName.equals(task.getName())) {
                    return task;
                }
            }
        }
        return null;
    }

    /**
     * Deletes a shell-created root task stack.
     *
     * <p>Example:
     * {@code adb shell wm shell car-wm-shell delete-root-task --name left-task}
     */
    private void deleteRootTask(TaskArgs parsed, PrintWriter pw) {
        AutoTaskStackControllerImpl impl =
                (AutoTaskStackControllerImpl) mAutoTaskStackController.get();
        List<AutoTaskStack> tasks = impl.getRootTasks();
        AutoTaskStack targetTask = findRootTask(parsed.mId, parsed.mName, tasks);

        if (targetTask == null) {
            pw.println("Error: Root task not found.");
            return;
        }

        int taskId = targetTask.getId();
        if (!mShellCreatedDebugRootTaskIds.contains(taskId)) {
            pw.println("Error: Cannot delete task: Root task " + taskId
                    + " was not created via ADB.");
            return;
        }

        impl.destroyTaskStack(taskId);
        mShellCreatedDebugRootTaskIds.remove(taskId);
        pw.println("Deleted root task " + taskId);
    }

    /**
     * Updates an existing shell-created root task stack's state (bounds, barrier, z-layer).
     *
     * <p>Example:
     * {@code adb shell wm shell car-wm-shell update-root-task \
     *     --name left-task -b 0,0,500,800 -l 3}
     */
    private void updateRootTask(TaskArgs parsed, PrintWriter pw) {
        AutoTaskStackControllerImpl impl =
                (AutoTaskStackControllerImpl) mAutoTaskStackController.get();
        List<AutoTaskStack> tasks = impl.getRootTasks();
        AutoTaskStack targetTask = findRootTask(parsed.mId, parsed.mName, tasks);

        if (targetTask == null) {
            pw.println("Error: Root task not found.");
            return;
        }

        int taskId = targetTask.getId();
        if (!mShellCreatedDebugRootTaskIds.contains(taskId)) {
            pw.println("Error: Cannot update task: Root task " + taskId
                    + " was not created via ADB.");
            return;
        }

        AutoTaskStackState currentState = impl.getTaskStackStateMap().get(taskId);
        Rect bounds = parsed.mBounds != null ? parsed.mBounds
                : (currentState != null ? currentState.getBounds() : new Rect());
        boolean aboveBarrier = parsed.mIsAboveBarrier != null ? parsed.mIsAboveBarrier
                : (currentState != null ? currentState.isAboveBarrier() : true);
        int layer = parsed.mLayer != null ? parsed.mLayer
                : (currentState != null ? currentState.getLayer() : 0);

        AutoTaskStackState newState = new AutoTaskStackState(bounds, aboveBarrier, layer);
        AutoTaskStackTransaction transaction = new AutoTaskStackTransaction()
                .setTaskStackState(taskId, newState);
        impl.startTransition(transaction);

        pw.println("Updated root task " + taskId);
    }

    @Override
    public void printShellCommandHelp(PrintWriter pw, String prefix) {
        pw.printf(prefix + "%s\n", COMMAND_HELP);
        pw.println(prefix + "\tPrints car-wm-shell help");
        pw.printf(prefix + "%s [className]\n", COMMAND_DUMP);
        pw.println(prefix + "\tDumps the Car window manager shell. Supported className: ");
        pw.println(prefix + "\t\tAutoTaskRepository");
        pw.println(prefix + "\t\tAutoDecorManager");
        pw.println(prefix + "\t\tAutoTaskStackController ");
        pw.println(prefix + "\t\tAutoLayoutManager");
        pw.println(prefix + "\t\tAutoCaptionController ");
        pw.println(prefix + "\tif no className is provided, then it dumps everything.");
        pw.printf(prefix + "%s\n", COMMAND_GET_ROOT_TASKS);
        pw.println(prefix + "\tProvides the existing root tasks");
        pw.printf(prefix + "%s <root-task-id>\n", COMMAND_SET_FOCUS_ROOT_TASK);
        pw.println(prefix + "\tSets the provided root task as focused");
        pw.printf(prefix + "%s <root-task-id>\n", COMMAND_GET_INSETS);
        pw.println(prefix + "\tProvides the existing inset of a root task");
        pw.printf(prefix + "%s <Root-task-id> <index-id> <inset-type> <inset-frame>\n",
                COMMAND_UPDATE_INSET);
        pw.println(prefix + "\tupdate inset to the given root task. inset-id and inset-type");
        pw.println(prefix + "\tshould be integers. inset-frame should be 4 integer values");
        pw.println(prefix + "\tdefining the rectangle");
        pw.printf(prefix + "%s <Root-task-id> <index-id> <inset-type>\n", COMMAND_REMOVE_INSET);
        pw.println(prefix + "\tremove inset to the given root task. inset-id and inset-type");
        pw.println(prefix + "\tshould be integers. Inset matching with the inset-type and index");
        pw.println(prefix + "\twill be removed");
        pw.printf(prefix + "%s --name <name> [-d <display-id>] [-b <left,top,right,bottom>] "
                + "[-a <is-above-barrier>] [-l <layer>]\n", COMMAND_CREATE_ROOT_TASK);
        pw.println(prefix + "\tCreates a new root task stack. Options:");
        pw.println(prefix + "\t\t--name <name>: (Mandatory) Unique name for the root task.");
        pw.println(prefix + "\t\t-d, --display <display-id>: "
                + "Display to host the task (default: 0).");
        pw.println(prefix + "\t\t-b, --bounds <l,t,r,b>: Rect bounds "
                + "(default: fullscreen/parent).");
        pw.println(prefix + "\t\t-a, --above-barrier <bool>: Positioning above barrier "
                + "(default: true).");
        pw.println(prefix + "\t\t-l, --layer <layer>: Z-layer order above 0 (default: 0).");
        pw.printf(prefix + "%s [--id <root-task-id> | --name <name>]\n", COMMAND_DELETE_ROOT_TASK);
        pw.println(prefix + "\tDeletes an ADB-created root task stack by ID or unique name.");
        pw.printf(prefix + "%s [--id <root-task-id> | --name <name>] "
                + "[-b <left,top,right,bottom>] [-a <is-above-barrier>] [-l <layer>]\n",
                COMMAND_UPDATE_ROOT_TASK);
        pw.println(prefix + "\tUpdates an ADB-created root task stack. Options:");
        pw.println(prefix + "\t\t--id <root-task-id> or --name <name>: "
                + "(Mandatory) Target debug task.");
        pw.println(prefix + "\t\t-b, --bounds <l,t,r,b>: Rect bounds.");
        pw.println(prefix + "\t\t-a, --above-barrier <bool>: Positioning relative to barrier.");
        pw.println(prefix + "\t\t-l, --layer <layer>: Z-layer order.");
    }
}
