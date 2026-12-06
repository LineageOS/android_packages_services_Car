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
package com.android.wm.shell.automotive.mumd.common;

import static com.android.wm.shell.automotive.mumd.remote.internal.IStartTransitionResult.KEY_CALLBACK_RESULT;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.RemoteException;
import android.util.Log;

import com.android.wm.shell.automotive.mumd.remote.internal.IStartTransitionResult;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Nested-loop ShellSyncRunner that unwinds correctly within any depth even when replies arrive
 * OUT of LIFO order — and returns the correct result for every call.
 *
 * <p>Root fix: a nested loop may exit ONLY for its own reply, and only when it is the innermost
 * loop. We keep a per-thread stack of frames; the break message ({@code sharedBreak}) inspects the
 * CURRENT innermost frame and throws only if THAT frame's reply is in ({@code done}). So:
 * <ul>
 *   <li>a reply for an OUTER call (not innermost yet) just sets its {@code done} flag — no break,
 *       no premature exit, no wrong result;</li>
 *   <li>when the innermost frame's reply is in, it breaks; on unwind we re-post a break so the new
 *       innermost frame is re-checked, chaining the LIFO unwind through all already-done frames.</li>
 * </ul>
 * Because a loop only breaks when its own frame is {@code done}, its {@link ResultWrapper} is
 * always set first — the return value is always correct. Full synchronous semantics, real returns.
 */
public final class ShellSyncRunner {
    private static final String TAG = "ShellSyncRunner";
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);
    private static final long DEFAULT_TIMEOUT_MS = 3000;

    public static class ResultWrapper<T> {
        private volatile T value;
        public void set(T value) { this.value = value; }
        public T get() { return value; }
    }

    public interface BinderAction<T> {
        void execute(ResultWrapper<T> result, Runnable onComplete);
    }

    private static final class BreakNestedLoop extends RuntimeException {
        BreakNestedLoop() { super(null, null, false, false); }
    }

    /** One active executeSync = one frame on the per-thread stack. */
    private static final class Frame {
        // This call's reply is in
        final AtomicBoolean done = new AtomicBoolean(false);

        // This call is currently pumping msg.
        volatile boolean inLoop = false;
    }

    private static final ThreadLocal<Deque<Frame>> STACK = ThreadLocal.withInitial(ArrayDeque::new);

    public static <T> T executeSync(Handler mainHandler, BinderAction<T> action, String callsite) {
        return executeSync(mainHandler, action, DEFAULT_TIMEOUT_MS, callsite);
    }

    public static <T> T executeSync(Handler mainHandler, BinderAction<T> action, long timeoutMs,
            String callsite) {
        Objects.requireNonNull(action, "action");
        final Looper looper = mainHandler.getLooper();
        if (looper == null)
            throw new IllegalStateException("The current thread does not have a Looper.");

        final Handler handler = new Handler(looper);
        final Deque<Frame> stack = STACK.get();
        final Frame frame = new Frame();
        final ResultWrapper<T> result = new ResultWrapper<>();

        // Break the CURRENT innermost frame — but ONLY if that frame's reply is already in.
        // Runs on the shell thread (delivered by loop()), so touching the stack here is safe.
        final Runnable sharedBreak = () -> {
            Frame top = stack.peek();
            if (top != null && top.inLoop && top.done.get()) throw new BreakNestedLoop();
        };
        final Runnable onComplete = () -> {
            // may run on a binder/worker thread
            if (frame.done.compareAndSet(false, true))
                handler.post(sharedBreak);
        };
        final Runnable timeoutMessage = () -> {
            if (frame.done.compareAndSet(false, true)) {
                Log.w(TAG, "IPC timed out after " + timeoutMs + "ms. callsite=" + callsite);
                handler.post(sharedBreak);
            }
        };

        stack.push(frame);
        handler.postDelayed(timeoutMessage, timeoutMs);
        try {
            if (DEBUG) {
                Log.d(TAG, "action.execute");
            }
            // action.execute() MUST fire async and return
            action.execute(result, onComplete);
            if (!frame.done.get()) {
                frame.inLoop = true;
                try {
                    if (DEBUG) {
                        Log.d(TAG, "Nested loop started");
                    }
                    // nested pump
                    Looper.loop();
                } catch (BreakNestedLoop ignore) {
                    if (DEBUG) {
                        Log.d(TAG, "Break nested loop");
                    }
                } finally {
                    frame.inLoop = false;
                }
            }
        } finally {
            handler.removeCallbacks(timeoutMessage);
            stack.pop();
            // Chain the LIFO unwind: if the frame that just became innermost is already done,
            // poke it so its loop breaks next.
            Frame top = stack.peek();
            if (top != null && top.done.get()) handler.post(sharedBreak);
        }
        return result.get();
    }

    public interface RemoteCall<T> {
        void invoke(IStartTransitionResult reply) throws RemoteException;
    }

    public static <T> T sync(Handler mainHandler, RemoteCall<T> call, String name) {
        return ShellSyncRunner.executeSync(mainHandler, (result, onComplete) -> {
            try {
                call.invoke(new IStartTransitionResult.Stub() {
                    public void onResult(Bundle data) {
                        if (DEBUG) {
                            Log.d(TAG, "onResult=" + data);
                        }
                        result.set((T) data.get(KEY_CALLBACK_RESULT));
                        onComplete.run();
                    }
                });
            } catch (RemoteException re) {
                Log.e(TAG, "Failed to call " + name, re);
                onComplete.run();
            }
        }, name);
    }

    private ShellSyncRunner() {}
}
