/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.car.oem;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.car.CarVersion;
import android.car.builtin.content.pm.PackageManagerHelper;
import android.car.oem.IOemCarAudioDuckingService;
import android.car.oem.IOemCarAudioFocusService;
import android.car.oem.IOemCarAudioVolumeService;
import android.car.oem.IOemCarService;
import android.car.oem.IOemCarServiceCallback;
import android.car.test.NoActiveHandlerThreadCheckerRule;
import android.car.test.mocks.AbstractExtendedMockitoTestCase;
import android.car.test.mocks.JavaMockitoHelper;
import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.RemoteException;

import com.android.car.R;
import com.android.internal.annotations.GuardedBy;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;

public final class CarOemProxyServiceTest extends AbstractExtendedMockitoTestCase {

    private static final String COMPONENT_NAME = "android.car.test/unittest";
    private static final long THREAD_JOIN_TIMEOUT_MS = 2000;

    @Rule
    public NoActiveHandlerThreadCheckerRule mNoActiveHandlerThreadCheckerRule =
            new NoActiveHandlerThreadCheckerRule();

    @Mock
    private Context mContext;
    @Mock
    private Resources mResources;
    @Mock
    private PackageManager mPackageManager;
    @Mock
    private CarOemProxyServiceHelper mCarOemProxyServiceHelper;
    @Captor
    ArgumentCaptor<String> mReasonCapture;
    @Captor
    ArgumentCaptor<ServiceConnection> mConnectionCapture;

    private CarOemProxyService mCarOemProxyService;

    private final TestOemCarService mTestOemCarService = new TestOemCarService();

    private HandlerThread mTestHandlerThread;
    private Handler mHandler;

    private void createCarOemProxyService() {
        mCarOemProxyService = new CarOemProxyService(mContext, mCarOemProxyServiceHelper, mHandler);
    }

    @Override
    protected void onSessionBuilder(CustomMockitoSessionBuilder session) {
        session.spyStatic(PackageManagerHelper.class);
    }

    @Before
    public void setUp() throws Exception {
        mTestHandlerThread = new HandlerThread("CarOemProxyServiceTestThread");
        mTestHandlerThread.start();
        mHandler = new Handler(mTestHandlerThread.getLooper());

        when(mContext.getResources()).thenReturn(mResources);
        when(mContext.getPackageManager()).thenReturn(mPackageManager);
        mockCallTimeout(/* timeoutMs= */ 5000);

        when(mCarOemProxyServiceHelper.doBinderTimedCallWithDefaultValue(
                any(), any(Callable.class), any()))
                .thenAnswer(invocation -> {
                    Callable<?> callable = invocation.getArgument(1);
                    return callable.call();
                });

        doAnswer(invocation -> {
            Runnable runnable = invocation.getArgument(1);
            runnable.run();
            return null;
        }).when(mCarOemProxyServiceHelper).doBinderOneWayCall(any(), any(Runnable.class));
    }

    @After
    public void tearDown() throws Exception {
        // Use a try-with-resources to ensure the service is destroyed even if an exception is
        // thrown by waitForHandlerThreadToFinish().
        try (AutoCloseable ignored = () -> {
            if (mCarOemProxyService != null) {
                mCarOemProxyService.destroy();
            }
        }) {
            waitForHandlerThreadToFinish();
        } finally {
            if (mTestHandlerThread != null) {
                mTestHandlerThread.quitSafely();
                try {
                    mTestHandlerThread.join(THREAD_JOIN_TIMEOUT_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }

    @Test
    public void testFeatureDisabled() throws Exception {
        createCarOemProxyService();
        mCarOemProxyService.init();

        assertThat(mCarOemProxyService.isOemServiceEnabled()).isFalse();
    }

    @Test
    public void testFeatureEnabled() throws Exception {
        mockOemCarServiceComponent();
        createCarOemProxyService();
        mCarOemProxyService.init();

        assertThat(mCarOemProxyService.isOemServiceEnabled()).isTrue();
        assertThat(mCarOemProxyService.getOemServiceName()).isEqualTo(COMPONENT_NAME);
    }

    @Test
    public void testOemServiceCalledPriorToInit() throws Exception {
        mockOemCarServiceComponent();
        createCarOemProxyService();
        mCarOemProxyService.init();
        mockServiceConnection();

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> mCarOemProxyService.getCarOemAudioFocusService());

        assertWithMessage("Oem audio focus service exception").that(thrown)
                .hasMessageThat().contains("should not be called before CarService initialization");
    }

    @Test
    public void getCarOemAudioVolumeService_priorToInit_fails() throws Exception {
        mockOemCarServiceComponent();
        createCarOemProxyService();
        mCarOemProxyService.init();
        mockServiceConnection();

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> mCarOemProxyService.getCarOemAudioVolumeService());

        assertWithMessage("Oem audio volume service exception").that(thrown)
                .hasMessageThat().contains("should not be called before CarService initialization");
    }

    @Test
    public void getCarOemAudioDuckingService_priorToInit_fails() throws Exception {
        mockOemCarServiceComponent();
        createCarOemProxyService();
        mCarOemProxyService.init();
        mockServiceConnection();

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> mCarOemProxyService.getCarOemAudioDuckingService());

        assertWithMessage("Oem audio ducking service exception").that(thrown)
                .hasMessageThat().contains("should not be called before CarService initialization");
    }

    @Test
    public void testCarServiceCrash_oemNotConnected() throws Exception {
        mockCallTimeout(/* timeoutMs= */ 100);
        mockOemCarServiceComponent();
        createCarOemProxyService();
        mCarOemProxyService.init();

        //call will wait for OEM service connected
        mCarOemProxyService.onInitComplete();
        waitForHandlerThreadToFinish();

        // First it will call crash with "OEM Service not connected", as it is mocked, it would
        // continue with other calls.
        verify(mCarOemProxyServiceHelper, times(1)).crashCarService(mReasonCapture.capture());
        assertThat(mReasonCapture.getAllValues()).containsExactly("OEM Service not connected");
    }

    @Test
    public void testCarServiceCrash_oemNotReady() throws Exception {
        mockCallTimeout(/* timeoutMs= */ 100);
        mockOemCarServiceComponent();
        createCarOemProxyService();
        mCarOemProxyService.init();
        mockServiceConnection();

        //call will wait for OEM service ready
        mCarOemProxyService.onInitComplete();
        waitForHandlerThreadToFinish();

        verify(mCarOemProxyServiceHelper).crashCarService("OEM Service not ready");
    }

    @Test
    public void testOemServiceIsReady() throws Exception {
        mockOemCarServiceComponent();
        createCarOemProxyService();
        mCarOemProxyService.init();
        mockServiceConnection();
        mockServiceReady();
        mCarOemProxyService.onInitComplete();
        waitForHandlerThreadToFinish();

        assertThat(mCarOemProxyService.isOemServiceReady()).isTrue();
        assertThat(mCarOemProxyService.getCarOemAudioFocusService()).isNull();
    }

    @Test
    public void getCarOemAudioVolumeService_withServiceReady() throws Exception {
        mockOemCarServiceComponent();
        createCarOemProxyService();
        mCarOemProxyService.init();
        mockServiceConnection();
        mockServiceReady();
        mCarOemProxyService.onInitComplete();
        waitForHandlerThreadToFinish();

        assertThat(mCarOemProxyService.isOemServiceReady()).isTrue();
        assertWithMessage("Oem audio volume service")
                .that(mCarOemProxyService.getCarOemAudioVolumeService()).isNull();
    }

    @Test
    public void getCarOemAudioDuckingService_withServiceReady() throws Exception {
        mockOemCarServiceComponent();
        createCarOemProxyService();
        mCarOemProxyService.init();
        mockServiceConnection();
        mockServiceReady();
        mCarOemProxyService.onInitComplete();
        waitForHandlerThreadToFinish();

        assertThat(mCarOemProxyService.isOemServiceReady()).isTrue();
        assertWithMessage("Oem audio ducking service")
                .that(mCarOemProxyService.getCarOemAudioDuckingService()).isNull();
    }

    @Test
    public void testCallbackWhenOemServiceIsReady() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        mockOemCarServiceComponent();
        createCarOemProxyService();
        mCarOemProxyService.init();
        mockServiceConnection();
        mockServiceReady();

        mCarOemProxyService.registerCallback(() -> latch.countDown());
        mCarOemProxyService.onInitComplete();

        JavaMockitoHelper.await(latch, 5000);
    }

    @Test
    public void testInit_withUnflattenableComponentName_featureDisabled() throws Exception {
        // Verifies that an invalid component name string gracefully disables the feature
        when(mResources.getString(R.string.config_oemCarService))
                .thenReturn("invalid_component_name");
        createCarOemProxyService();
        mCarOemProxyService.init();

        assertThat(mCarOemProxyService.isOemServiceEnabled()).isFalse();
    }

    @Test
    public void testRelease_unbindsService() throws Exception {
        // Verifies that releasing the service unbinds it and resets the feature state
        mockOemCarServiceComponent();
        createCarOemProxyService();
        mCarOemProxyService.init();

        mCarOemProxyService.release();

        verify(mContext).unbindService(any());
        assertThat(mCarOemProxyService.isOemServiceEnabled()).isFalse();
    }

    @Test
    public void testInitAfterRelease_bindsServiceAgain() throws Exception {
        // Verifies that the service can be successfully re-initialized after being released
        mockOemCarServiceComponent();
        createCarOemProxyService();
        mCarOemProxyService.init();
        mCarOemProxyService.release();

        mCarOemProxyService.init();

        verify(mContext, times(2)).bindServiceAsUser(any(), any(), anyInt(), any());
        assertThat(mCarOemProxyService.isOemServiceEnabled()).isTrue();
    }

    @Test
    public void getCarOemAudioFocusService_afterRelease_returnsNull() throws Exception {
        // Verifies that requesting the audio focus service after release returns null
        mockOemCarServiceComponent();
        createCarOemProxyService();
        mCarOemProxyService.init();
        mockServiceConnection();
        mockServiceReady();
        mCarOemProxyService.onInitComplete();
        waitForHandlerThreadToFinish();

        mCarOemProxyService.release();

        assertThat(mCarOemProxyService.getCarOemAudioFocusService()).isNull();
    }

    @Test
    public void getCarOemAudioVolumeService_afterRelease_returnsNull() throws Exception {
        // Verifies that requesting the audio volume service after release returns null
        mockOemCarServiceComponent();
        createCarOemProxyService();
        mCarOemProxyService.init();
        mockServiceConnection();
        mockServiceReady();
        mCarOemProxyService.onInitComplete();
        waitForHandlerThreadToFinish();

        mCarOemProxyService.release();

        assertThat(mCarOemProxyService.getCarOemAudioVolumeService()).isNull();
    }

    @Test
    public void getCarOemAudioDuckingService_afterRelease_returnsNull() throws Exception {
        // Verifies that requesting the audio ducking service after release returns null
        mockOemCarServiceComponent();
        createCarOemProxyService();
        mCarOemProxyService.init();
        mockServiceConnection();
        mockServiceReady();
        mCarOemProxyService.onInitComplete();
        waitForHandlerThreadToFinish();

        mCarOemProxyService.release();

        assertThat(mCarOemProxyService.getCarOemAudioDuckingService()).isNull();
    }

    @Test
    public void testRaceCondition_waitForOemServiceConnectedAfterRelease() throws Exception {
        mockOemCarServiceComponent();
        createCarOemProxyService();
        mCarOemProxyService.init();
        mockServiceConnection();

        // Simulate the race condition where release() is called right before
        // or during an in-flight initialization callback (such as onCarServiceReady
        // or initOemServiceComponents) entering waitForOemServiceConnected().
        mCarOemProxyService.release();

        // When waitForOemServiceConnected() is invoked after release() sets both
        // mIsFeatureEnabled and mInitComplete to false, it should return cleanly without
        // throwing IllegalStateException.
        java.lang.reflect.Method waitForOemServiceConnectedMethod =
                CarOemProxyService.class.getDeclaredMethod("waitForOemServiceConnected");
        waitForOemServiceConnectedMethod.setAccessible(true);
        try {
            waitForOemServiceConnectedMethod.invoke(mCarOemProxyService);
        } catch (java.lang.reflect.InvocationTargetException e) {
            if (e.getCause() instanceof Exception) {
                throw (Exception) e.getCause();
            }
            throw e;
        }
    }

    private void waitForHandlerThreadToFinish() {
        int timeoutMs = 2000;
        // Drain any currently executing or posted runnables on the handler thread.
        assertWithMessage("handler not idle in %sms", timeoutMs)
                .that(mHandler.runWithScissors(() -> {}, timeoutMs)).isTrue();
        // Drain any second-order runnables posted by the first runnable
        // (e.g. initOemServiceComponents posted during onCarServiceReady execution).
        assertWithMessage("handler not idle in %sms", timeoutMs)
                .that(mHandler.runWithScissors(() -> {}, timeoutMs)).isTrue();
    }

    private void mockServiceConnection() {
        verify(mContext).bindServiceAsUser(any(), mConnectionCapture.capture(), anyInt(), any());
        ServiceConnection connection = mConnectionCapture.getValue();
        connection.onServiceConnected(ComponentName.unflattenFromString(COMPONENT_NAME),
                mTestOemCarService);
    }

    private void mockOemCarServiceComponent() throws Exception {
        when(mResources.getString(R.string.config_oemCarService)).thenReturn(COMPONENT_NAME);
        // make it a valid component.
        String packageName = ComponentName.unflattenFromString(COMPONENT_NAME).getPackageName();
        PackageInfo packageInfo = new PackageInfo();
        packageInfo.applicationInfo = new ApplicationInfo();
        when(mPackageManager.getPackageInfo(packageName, 0)).thenReturn(packageInfo);
        doReturn(true).when(() -> PackageManagerHelper.isSystemApp(any()));
        when(mContext.bindServiceAsUser(any(), any(), anyInt(), any())).thenReturn(true);
    }

    private void mockCallTimeout(int timeoutMs) {
        when(mResources.getInteger(R.integer.config_oemCarService_connection_timeout_ms))
                .thenReturn(timeoutMs);
        when(mResources.getInteger(R.integer.config_oemCarService_serviceReady_timeout_ms))
                .thenReturn(timeoutMs);
    }

    private void mockServiceReady() throws Exception {
        mTestOemCarService.mockServiceReady();
    }

    private static final class TestOemCarService extends IOemCarService.Stub {

        private final Object mLock = new Object();

        @GuardedBy("mLock")
        private boolean mMockedServiceReady;

        public void mockServiceReady() {
            synchronized (mLock) {
                mMockedServiceReady = true;
            }
        }

        @Override
        public IOemCarAudioFocusService getOemAudioFocusService() {
            return null;
        }

        @Override
        public IOemCarAudioVolumeService getOemAudioVolumeService() {
            return null;
        }

        @Override
        public IOemCarAudioDuckingService getOemAudioDuckingService() {
            return null;
        }

        @Override
        public void dump(FileDescriptor fd, PrintWriter writer, String[] args) {
        }

        @Override
        public CarVersion getSupportedCarVersion() {
            return CarVersion.VERSION_CODES.TIRAMISU_2;
        }

        @Override
        public void onCarServiceReady(IOemCarServiceCallback callback) throws RemoteException {
            boolean mockedServiceReady;
            synchronized (mLock) {
                mockedServiceReady = mMockedServiceReady;
            }
            if (mockedServiceReady) {
                callback.sendOemCarServiceReady();
            }
        }

        @Override
        public String getAllStackTraces() {
            return "";
        }
    }
}
