/*
 * Copyright (C) 2018 The Android Open Source Project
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

package com.android.car.garagemode;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.car.test.NoActiveHandlerThreadCheckerRule;
import android.content.ContentResolver;
import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;

import com.android.car.CarServiceUtils;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.car.internal.util.IndentingPrintWriter;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.util.List;

@RunWith(AndroidJUnit4.class)
@SmallTest
public class GarageModeServiceTest {
    private static final int HANDLER_THREAD_WAIT_TIMEOUT_SECONDS = 5;

    @Rule
    public final MockitoRule rule = MockitoJUnit.rule();
    @Rule
    public NoActiveHandlerThreadCheckerRule mNoActiveHandlerThreadCheckerRule =
            new NoActiveHandlerThreadCheckerRule();

    @Mock private Context mMockContext;
    @Mock private GarageModeController mMockController;
    @Mock private Handler mMockHandler;
    @Mock private ContentResolver mMockContentResolver;
    @Mock private IndentingPrintWriter mMockPrintWriter;
    @Captor private ArgumentCaptor<String> mCaptorString;

    private GarageModeService mService;

    @Before
    public void setUp() {
        when(mMockContext.getContentResolver()).thenReturn(mMockContentResolver);
        when(mMockController.getHandler()).thenReturn(mMockHandler);
        mService = new GarageModeService(mMockContext, mMockController);
        when(mMockHandler.getLooper()).thenReturn(mService.handlerThread().getLooper());
    }

    @After
    public void tearDown() {
        mService.destroy();
    }

    @Test
    public void testInitAndRelease() {
        mService.init();
        mService.release();

        verify(mMockController).init();
        verify(mMockController).release();
    }

    @Test
    public void testDump_shouldSucceed() {
        when(mMockController.isGarageModeActive()).thenReturn(true);

        mService.dump(mMockPrintWriter);
        verify(mMockPrintWriter, atLeastOnce()).println(mCaptorString.capture());
        List<String> strings = mCaptorString.getAllValues();
        assertThat(strings.get(0)).isEqualTo("GarageModeInProgress true");
    }

    @Test
    public void testIsGarageModeActive_true() {
        when(mMockController.isGarageModeActive()).thenReturn(true);

        assertThat(mService.isGarageModeActive()).isTrue();
    }

    @Test
    public void testIsGarageModeActive_false() {
        when(mMockController.isGarageModeActive()).thenReturn(false);

        assertThat(mService.isGarageModeActive()).isFalse();
    }

    @Test
    public void testForceStartGarageMode() {
        mService.forceStartGarageMode();

        verify(mMockController).initiateGarageMode(null);
    }

    @Test
    public void testForceStartGarageModeSync() {
        when(mMockHandler.post(any())).thenAnswer(invocation -> {
            invocation.<Runnable>getArgument(0).run();
            return true;
        });

        mService.forceStartGarageModeSync();

        verify(mMockController).initiateGarageMode(null);
        verify(mMockHandler).post(any(Runnable.class));
    }

    @Test
    public void testForceStartGarageModeSync_throwsWhenRunInHandlerThread() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        final Exception[] targetException = new Exception[1];

        Handler handler = new Handler(mService.handlerThread().getLooper());
        when(mMockController.getHandler()).thenReturn(handler);
        handler.post(() -> {
            try {
                mService.forceStartGarageModeSync();
            } catch (IllegalStateException e) {
                targetException[0] = e;
            } finally {
                latch.countDown();
            }
        });

        assertWithMessage("Timed out waiting for Handler task to run")
            .that(latch.await(HANDLER_THREAD_WAIT_TIMEOUT_SECONDS, TimeUnit.SECONDS))
            .isTrue();

        assertThat(targetException[0]).isInstanceOf(IllegalStateException.class);
        assertThat(targetException[0])
            .hasMessageThat()
            .contains("Cannot call forceStartGarageModeSync from the handler thread");
    }

    @Test
    public void testStopAndResetGarageMode() {
        mService.stopAndResetGarageMode();

        verify(mMockController).resetGarageMode(null);
    }

    @Test
    public void testStopAndResetGarageModeSync() {
        when(mMockHandler.post(any())).thenAnswer(invocation -> {
            invocation.<Runnable>getArgument(0).run();
            return true;
        });

        mService.stopAndResetGarageModeSync();

        verify(mMockController).resetGarageMode(null);
        verify(mMockHandler).post(any(Runnable.class));
    }

    @Test
    public void testStopAndResetGarageModeSync_throwsWhenRunInHandlerThread() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        final Exception[] targetException = new Exception[1];

        Handler handler = new Handler(mService.handlerThread().getLooper());
        when(mMockController.getHandler()).thenReturn(handler);
        handler.post(() -> {
            try {
                mService.stopAndResetGarageModeSync();
            } catch (IllegalStateException e) {
                targetException[0] = e;
            } finally {
                latch.countDown();
            }
        });

        assertWithMessage("Timed out waiting for Handler task to run")
            .that(latch.await(HANDLER_THREAD_WAIT_TIMEOUT_SECONDS, TimeUnit.SECONDS))
            .isTrue();

        assertThat(targetException[0]).isInstanceOf(IllegalStateException.class);
        assertThat(targetException[0])
            .hasMessageThat()
            .contains("Cannot call stopAndResetGarageModeSync from the handler thread");
    }
}
