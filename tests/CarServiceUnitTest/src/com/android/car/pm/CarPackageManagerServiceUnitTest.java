/*
 * Copyright (C) 2021 The Android Open Source Project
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

package com.android.car.pm;

import static android.Manifest.permission.QUERY_ALL_PACKAGES;
import static android.car.Car.PERMISSION_REGISTER_CAR_SYSTEM_UI_PROXY;
import static android.car.content.pm.CarPackageManager.ERROR_CODE_NO_PACKAGE;
import static android.car.content.pm.CarPackageManager.MANIFEST_METADATA_TARGET_CAR_VERSION;
import static android.content.pm.PackageManager.MATCH_DEFAULT_ONLY;
import static android.os.Process.INVALID_UID;
import static android.view.Display.DEFAULT_DISPLAY;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doThrow;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.app.PendingIntent;
import android.app.TaskInfo;
import android.car.Car;
import android.car.CarOccupantZoneManager;
import android.car.CarOccupantZoneManager.OccupantZoneInfo;
import android.car.CarVersion;
import android.car.builtin.app.ActivityManagerHelper;
import android.car.builtin.os.UserManagerHelper;
import android.car.content.pm.ICarBlockingUiCommandListener;
import android.car.drivingstate.CarUxRestrictions;
import android.car.feature.Flags;
import android.car.test.NoActiveHandlerThreadCheckerRule;
import android.car.test.mocks.AbstractExtendedMockitoTestCase;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.NameNotFoundException;
import android.hardware.display.DisplayManager;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Process;
import android.os.RemoteException;
import android.os.ServiceSpecificException;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.Display;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.car.CarLocalServices;
import com.android.car.CarOccupantZoneService;
import com.android.car.CarServiceHelperWrapper;
import com.android.car.CarUxRestrictionsManagerService;
import com.android.car.am.CarActivityService;
import com.android.car.user.CarUserService;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Unit tests for {@link CarPackageManagerService}.
 */
@RunWith(AndroidJUnit4.class)
public class CarPackageManagerServiceUnitTest extends AbstractExtendedMockitoTestCase {
    private static final String TEST_PKG_NAME = "com.test.pkg";
    private static final int DISPLAY_ID_20 = 20;
    private static final int USER_ID_99 = 99;
    private static final UserHandle USER_HANDLE_99 = UserHandle.of(USER_ID_99);
    private static final long WAIT_FOR_HANDLER_TIMEOUT_MS = 5000;

    private CarPackageManagerService mService;
    private Context mSpiedContext;
    private PackageManager mSpiedPackageManager;

    @Rule
    public NoActiveHandlerThreadCheckerRule mNoActiveHandlerThreadCheckerRule =
            new NoActiveHandlerThreadCheckerRule();

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private Context mUserContext;
    @Mock
    private PendingIntent mMockPendingIntent;
    @Mock
    private CarUxRestrictionsManagerService mCarUxRestrictionsManagerService;
    @Mock
    private CarActivityService mCarActivityService;
    @Mock
    private CarOccupantZoneService mCarOccupantZoneService;
    @Mock
    private CarServiceHelperWrapper mCarServiceHelperWrapper;
    @Mock
    private CarUserService mCarUserService;
    @Mock
    private PackageManager mPassengerPackageManager;
    @Mock
    private PackageInstaller mPassengerPackageInstaller;
    @Mock
    private ActivityManager mActivityManager;
    @Mock
    private UserManager mUserManager;
    @Mock
    private DisplayManager mDisplayManager;
    @Mock
    private Display mDisplay20;

    public CarPackageManagerServiceUnitTest() {
        super(CarPackageManagerService.TAG);
    }

    @Override
    protected void onSessionBuilder(CustomMockitoSessionBuilder builder) {
        builder
                .spyStatic(ActivityManagerHelper.class)
                .spyStatic(UserManagerHelper.class)
                .spyStatic(Binder.class)
                .spyStatic(CarLocalServices.class)
                // Need to mock service itself because of getTargetCarVersion() - it doesn't make
                // sense to test all variations of the methods that call it
                .spyStatic(CarPackageManagerService.class);
    }

    @SuppressLint({"VisibleForTests", "MissingPermission"})
    @Before
    public void setUp() throws NameNotFoundException {
        mSpiedContext = spy(InstrumentationRegistry.getInstrumentation().getContext());
        mSpiedPackageManager = spy(mSpiedContext.getPackageManager());
        doReturn(mSpiedPackageManager).when(mSpiedContext).getPackageManager();
        doReturn(PackageManager.PERMISSION_GRANTED).when(
                () -> ActivityManagerHelper.checkComponentPermission(
                        eq(Car.PERMISSION_MANAGE_DISPLAY_COMPATIBILITY), anyInt(), anyInt(),
                        anyBoolean()));
        doReturn(PackageManager.PERMISSION_GRANTED).when(
                () -> ActivityManagerHelper.checkComponentPermission(
                        eq(QUERY_ALL_PACKAGES), anyInt(), anyInt(), anyBoolean()));
        doReturn(new PackageInfo()).when(mSpiedPackageManager)
                .getPackageInfoAsUser(eq(TEST_PKG_NAME), anyInt(), eq(USER_ID_99));
        doReturn(mUserContext).when(mSpiedContext)
                .createContextAsUser(USER_HANDLE_99, /* flags= */ 0);
        doReturn(List.of(USER_HANDLE_99)).when(
                () -> UserManagerHelper.getUserHandles(any(UserManager.class), anyBoolean()));
        when(mDisplayManager.getDisplay(eq(DISPLAY_ID_20))).thenReturn(mDisplay20);
        doReturn(mCarUserService).when(() -> CarLocalServices.getService(CarUserService.class));
        when(mUserContext.getPackageManager()).thenReturn(mPassengerPackageManager);
        when(mPassengerPackageManager.getPackageInstaller()).thenReturn(mPassengerPackageInstaller);

        mService = new CarPackageManagerService(mSpiedContext,
                mCarUxRestrictionsManagerService, mCarActivityService, mCarOccupantZoneService,
                mCarServiceHelperWrapper, mSpiedPackageManager, mActivityManager, mUserManager,
                mDisplayManager);
        mService.setCarUserService(mCarUserService);
    }

    @After
    public void tearDown() {
        if (mService != null) {
            mService.destroy();
        }
    }

    @Test
    public void testParseConfigList_SingleActivity() {
        String config = "com.android.test/.TestActivity";
        Map<String, Set<String>> map = new HashMap<>();

        mService.parseConfigList(config, map);

        assertThat(map.get("com.android.test")).containsExactly(".TestActivity");
    }

    @Test
    public void testParseConfigList_Package() {
        String config = "com.android.test";
        Map<String, Set<String>> map = new HashMap<>();

        mService.parseConfigList(config, map);

        assertThat(map.get("com.android.test")).isEmpty();
    }

    @Test
    public void testParseConfigList_MultipleActivities() {
        String config = "com.android.test/.TestActivity0,com.android.test/.TestActivity1";
        Map<String, Set<String>> map = new HashMap<>();

        mService.parseConfigList(config, map);

        assertThat(map.get("com.android.test")).containsExactly(".TestActivity0", ".TestActivity1");
    }

    @Test
    public void testParseConfigList_PackageAndActivity() {
        String config = "com.android.test/.TestActivity0,com.android.test";
        Map<String, Set<String>> map = new HashMap<>();

        mService.parseConfigList(config, map);

        assertThat(map.get("com.android.test")).isEmpty();
    }

    @Test
    public void test_checkQueryPermission_noPermission() {
        mockQueryPermission(false);

        assertThat(mService.callerCanQueryPackage("blah")).isFalse();
    }

    @Test
    public void test_checkQueryPermission_correctPermission() {
        mockQueryPermission(true);

        assertThat(mService.callerCanQueryPackage("blah")).isTrue();
    }

    @Test
    public void test_checkQueryPermission_samePackage() {
        mockQueryPermission(false);

        assertThat(mService.callerCanQueryPackage(
                "com.android.car.carservice_unittest")).isTrue();
    }

    @Test
    public void testIsPendingIntentDistractionOptimised_withoutActivity() {
        when(mMockPendingIntent.isActivity()).thenReturn(false);

        assertThat(mService.isPendingIntentDistractionOptimized(mMockPendingIntent)).isFalse();
    }

    @Test
    public void testIsPendingIntentDistractionOptimised_noIntentComponents() {
        when(mMockPendingIntent.isActivity()).thenReturn(true);
        when(mMockPendingIntent.queryIntentComponents(MATCH_DEFAULT_ONLY)).thenReturn(
                new ArrayList<>());

        assertThat(mService.isPendingIntentDistractionOptimized(mMockPendingIntent)).isFalse();
    }

    @Test
    public void testGetTargetCarVersion_ok() {
        CarVersion Version = CarVersion.forMajorAndMinorVersions(66, 6);

        doReturn(Version)
                .when(() -> CarPackageManagerService.getTargetCarVersion(
                        mUserContext, TEST_PKG_NAME));

        mockCallingUser();

        assertWithMessage("getTargetCarVersion(%s)", TEST_PKG_NAME)
                .that(mService.getTargetCarVersion(TEST_PKG_NAME)).isSameInstanceAs(Version);
    }

    @Test
    public void testGetTargetCarVersion_byUser() {
        CarVersion Version = CarVersion.forMajorAndMinorVersions(66, 6);

        doReturn(Version)
                .when(() -> CarPackageManagerService.getTargetCarVersion(
                        mUserContext, TEST_PKG_NAME));

        mockCallingUser();

        assertWithMessage("getTargetCarVersion(%s)", TEST_PKG_NAME)
                .that(mService.getTargetCarVersion(USER_HANDLE_99, TEST_PKG_NAME))
                .isSameInstanceAs(Version);
    }

    @Test
    public void testGetTargetCarVersion_self_ok() throws Exception {
        int myUid = Process.myUid();
        doReturn(myUid).when(mSpiedPackageManager).getPackageUidAsUser(eq(TEST_PKG_NAME), anyInt());
        CarVersion Version = CarVersion.forMajorAndMinorVersions(66, 6);

        doReturn(Version)
                .when(() -> CarPackageManagerService.getTargetCarVersion(
                        mUserContext, TEST_PKG_NAME));

        mockCallingUser();

        assertWithMessage("getTargetCarVersion(%s)", TEST_PKG_NAME)
                .that(mService.getSelfTargetCarVersion(TEST_PKG_NAME)).isSameInstanceAs(Version);
    }

    @Test
    public void testGetTargetCarVersion_self_wrongUid() throws Exception {
        int myUid = Process.myUid();
        doReturn(INVALID_UID).when(mSpiedPackageManager).getPackageUidAsUser(
                eq(TEST_PKG_NAME), anyInt());
        CarVersion Version = CarVersion.forMajorAndMinorVersions(66, 6);

        doReturn(Version)
                .when(() -> CarPackageManagerService.getTargetCarVersion(
                        mUserContext, TEST_PKG_NAME));

        mockCallingUser();

        SecurityException e = assertThrows(SecurityException.class,
                () -> mService.getSelfTargetCarVersion(TEST_PKG_NAME));

        String msg = e.getMessage();
        assertWithMessage("exception message (pkg)").that(msg).contains(TEST_PKG_NAME);
        assertWithMessage("exception message (uid)").that(msg).contains(String.valueOf(myUid));
    }

    @Test
    public void testGetTargetCarVersion_static_null() {
        assertThrows(NullPointerException.class,
                () -> CarPackageManagerService.getTargetCarVersion(mUserContext, null));
    }

    @Test
    public void testGetTargetCarVersion_static_noPermission() {
        mockQueryPermission(/* granted= */ false);

        assertThrows(SecurityException.class,
                () -> CarPackageManagerService.getTargetCarVersion(mUserContext, "d.oh"));
    }


    @Test
    public void testGetTargetCarVersion_static_noApp() throws Exception {
        mockQueryPermission(/* granted= */ true);
        String causeMsg = mockGetApplicationInfoThrowsNotFound(mUserContext, "meaning.of.life");

        ServiceSpecificException e = assertThrows(ServiceSpecificException.class,
                () -> CarPackageManagerService.getTargetCarVersion(mUserContext,
                        "meaning.of.life"));
        assertWithMessage("exception code").that(e.errorCode).isEqualTo(ERROR_CODE_NO_PACKAGE);
        assertWithMessage("exception msg").that(e.getMessage()).isEqualTo(causeMsg);
    }

    // No need to test all scenarios, as they're tested by CarVersionParserParseMethodTest
    @Test
    public void testGetTargetCarVersion_static_ok() throws Exception {
        mockQueryPermission(/* granted= */ true);
        ApplicationInfo info = mockGetApplicationInfo(mUserContext, "meaning.of.life");
        info.targetSdkVersion = 666; // Set to make sure it's not used
        info.metaData = new Bundle();
        info.metaData.putString(MANIFEST_METADATA_TARGET_CAR_VERSION, "42:108");

        CarVersion actualVersion = CarPackageManagerService.getTargetCarVersion(
                mUserContext, "meaning.of.life");

        assertWithMessage("static getTargetCarVersion()").that(actualVersion).isNotNull();
        assertWithMessage("major version").that(actualVersion.getMajorVersion()).isEqualTo(42);
        assertWithMessage("minor version").that(actualVersion.getMinorVersion()).isEqualTo(108);
    }

    private void mockQueryPermission(boolean granted) {
        int result = android.content.pm.PackageManager.PERMISSION_DENIED;
        if (granted) {
            result = android.content.pm.PackageManager.PERMISSION_GRANTED;
        }
        doReturn(result).when(() -> ActivityManagerHelper.checkComponentPermission(
                eq(QUERY_ALL_PACKAGES), anyInt(), anyInt(), anyBoolean()));
        when(mUserContext.checkCallingOrSelfPermission(QUERY_ALL_PACKAGES)).thenReturn(result);
    }

    private void mockCallingUser() {
        doReturn(USER_HANDLE_99).when(() -> Binder.getCallingUserHandle());
    }

    private static String mockGetApplicationInfoThrowsNotFound(Context context, String packageName)
            throws NameNotFoundException {
        String msg = "D'OH!";
        PackageManager pm = mock(PackageManager.class);
        when(context.getPackageManager()).thenReturn(pm);
        when(pm.getApplicationInfo(eq(packageName), any()))
                .thenThrow(new NameNotFoundException(msg));
        return msg;
    }

    private static ApplicationInfo mockGetApplicationInfo(Context context, String packageName)
            throws NameNotFoundException {
        ApplicationInfo info = new ApplicationInfo();
        PackageManager pm = mock(PackageManager.class);
        when(context.getPackageManager()).thenReturn(pm);
        when(pm.getApplicationInfo(eq(packageName), any())).thenReturn(info);
        return info;
    }

    @Test
    public void registerBlockingUiCommandListenerThrowsException_withoutPermission() {
        applyPermission(PackageManager.PERMISSION_DENIED);
        ICarBlockingUiCommandListener carBlockingUiCommandListener =
                setupBlockingUiCommandListener();

        assertThrows(SecurityException.class,
                () -> mService.registerBlockingUiCommandListener(
                        carBlockingUiCommandListener, DEFAULT_DISPLAY));
    }

    @Test
    public void unregisterBlockingUiCommandListenerThrowsException_withoutPermission() {
        applyPermission(PackageManager.PERMISSION_DENIED);
        ICarBlockingUiCommandListener carBlockingUiCommandListener =
                setupBlockingUiCommandListener();

        assertThrows(SecurityException.class,
                () -> mService.unregisterBlockingUiCommandListener(carBlockingUiCommandListener));
    }

    @Test
    public void registerBlockingUiCommandListener() {
        applyPermission(PackageManager.PERMISSION_GRANTED);
        ICarBlockingUiCommandListener carBlockingUiCommandListener =
                setupBlockingUiCommandListener();

        mService.registerBlockingUiCommandListener(carBlockingUiCommandListener, DEFAULT_DISPLAY);

        assertThat(mService.getCarBlockingUiCommandListenerRegisteredCallbacksForDisplay(
                DEFAULT_DISPLAY)).isEqualTo(1);
    }

    @Test
    public void unregisterBlockingUiCommandListener() {
        applyPermission(PackageManager.PERMISSION_GRANTED);
        ICarBlockingUiCommandListener carBlockingUiCommandListener =
                setupBlockingUiCommandListener();

        mService.registerBlockingUiCommandListener(carBlockingUiCommandListener, DEFAULT_DISPLAY);
        mService.unregisterBlockingUiCommandListener(carBlockingUiCommandListener);

        assertThat(mService.getCarBlockingUiCommandListenerRegisteredCallbacksForDisplay(
                DEFAULT_DISPLAY)).isEqualTo(0);
    }

    @Test
    public void registerBlockingUiCommandListener_sameListenerNotRegisteredAgain() {
        applyPermission(PackageManager.PERMISSION_GRANTED);
        ICarBlockingUiCommandListener carBlockingUiCommandListener =
                setupBlockingUiCommandListener();

        mService.registerBlockingUiCommandListener(carBlockingUiCommandListener, DEFAULT_DISPLAY);
        mService.registerBlockingUiCommandListener(carBlockingUiCommandListener, DEFAULT_DISPLAY);

        assertThat(mService.getCarBlockingUiCommandListenerRegisteredCallbacksForDisplay(
                DEFAULT_DISPLAY)).isEqualTo(1);
    }

    @Test
    public void registerBlockingUiCommandListener_registerMultipleListeners() {
        applyPermission(PackageManager.PERMISSION_GRANTED);
        ICarBlockingUiCommandListener carBlockingUiCommandListener1 =
                setupBlockingUiCommandListener();
        ICarBlockingUiCommandListener carBlockingUiCommandListener2 =
                setupBlockingUiCommandListener();

        mService.registerBlockingUiCommandListener(carBlockingUiCommandListener1, DEFAULT_DISPLAY);
        mService.registerBlockingUiCommandListener(carBlockingUiCommandListener2, DEFAULT_DISPLAY);

        assertThat(mService.getCarBlockingUiCommandListenerRegisteredCallbacksForDisplay(
                DEFAULT_DISPLAY)).isEqualTo(2);
    }

    @Test
    public void registerMultipleListeners_finishBlockingUiInvoked()
            throws RemoteException {
        applyPermission(PackageManager.PERMISSION_GRANTED);
        ICarBlockingUiCommandListener carBlockingUiCommandListener1 =
                setupBlockingUiCommandListener();
        ICarBlockingUiCommandListener carBlockingUiCommandListener2 =
                setupBlockingUiCommandListener();
        ActivityManager.RunningTaskInfo taskInfo = createTask();

        mService.registerBlockingUiCommandListener(carBlockingUiCommandListener1, DEFAULT_DISPLAY);
        mService.registerBlockingUiCommandListener(carBlockingUiCommandListener2, DEFAULT_DISPLAY);
        mService.finishBlockingUi(taskInfo);

        verify(carBlockingUiCommandListener1).finishBlockingUi();
        verify(carBlockingUiCommandListener2).finishBlockingUi();
    }

    @Test
    public void registerListenerForOtherDisplay_finishBlockingUiNotInvoked()
            throws RemoteException {
        applyPermission(PackageManager.PERMISSION_GRANTED);
        ICarBlockingUiCommandListener carBlockingUiCommandListener =
                setupBlockingUiCommandListener();
        ActivityManager.RunningTaskInfo taskInfo = createTask();
        int tempDisplayId = 1;

        mService.registerBlockingUiCommandListener(carBlockingUiCommandListener, tempDisplayId);
        mService.finishBlockingUi(taskInfo);

        verify(carBlockingUiCommandListener, times(0)).finishBlockingUi();
    }

    @Test
    public void registerMultipleListenersForDifferentDisplay_finishBlockingUiInvokedForSomeDisplay()
            throws RemoteException {
        applyPermission(PackageManager.PERMISSION_GRANTED);
        ICarBlockingUiCommandListener carBlockingUiCommandListener1 =
                setupBlockingUiCommandListener();
        ICarBlockingUiCommandListener carBlockingUiCommandListener2 =
                setupBlockingUiCommandListener();
        ICarBlockingUiCommandListener carBlockingUiCommandListener3 =
                setupBlockingUiCommandListener();
        ActivityManager.RunningTaskInfo taskInfo = createTask();
        int tempDisplayId = 1;

        mService.registerBlockingUiCommandListener(carBlockingUiCommandListener1, DEFAULT_DISPLAY);
        mService.registerBlockingUiCommandListener(carBlockingUiCommandListener2, DEFAULT_DISPLAY);
        mService.registerBlockingUiCommandListener(carBlockingUiCommandListener3, tempDisplayId);
        mService.finishBlockingUi(taskInfo);

        verify(carBlockingUiCommandListener1).finishBlockingUi();
        verify(carBlockingUiCommandListener2).finishBlockingUi();
        verify(carBlockingUiCommandListener3, times(0)).finishBlockingUi();
    }

    @Test
    public void setDensityScaleFactor_withPermission_validInput_doesNotThrowSecurityException() {
        float densityScaleFactor = 0.7f;

        mService.setDensityScaleFactor(TEST_PKG_NAME, USER_ID_99, DISPLAY_ID_20,
                densityScaleFactor);

        // No exception expected
    }

    @Test
    public void setDensityScaleFactor_noDisplayCompatibilityPermission_throwsSecurityException() {
        float densityScaleFactor = 0.7f;
        doReturn(PackageManager.PERMISSION_DENIED).when(
                () -> ActivityManagerHelper.checkComponentPermission(
                        eq(Car.PERMISSION_MANAGE_DISPLAY_COMPATIBILITY), anyInt(), anyInt(),
                        anyBoolean()));

        assertThrows(SecurityException.class, () -> {
            mService.setDensityScaleFactor(TEST_PKG_NAME, USER_ID_99, DISPLAY_ID_20,
                    densityScaleFactor);
        });
    }

    @Test
    public void setDensityScaleFactor_cannotQueryPackage_throwsSecurityException() {
        float densityScaleFactor = 0.7f;
        doReturn(PackageManager.PERMISSION_DENIED).when(
                () -> ActivityManagerHelper.checkComponentPermission(
                        eq(QUERY_ALL_PACKAGES), anyInt(), anyInt(), anyBoolean()));

        assertThrows(SecurityException.class, () -> {
            mService.setDensityScaleFactor(TEST_PKG_NAME, USER_ID_99, DISPLAY_ID_20,
                    densityScaleFactor);
        });
    }

    @Test
    public void setDensityScaleFactor_negativeDensityScaleFactor_throwsIllegalArgumentException() {
        float densityScaleFactor = -1.0f;

        assertThrows(IllegalArgumentException.class, () -> {
            mService.setDensityScaleFactor(TEST_PKG_NAME, USER_ID_99, DISPLAY_ID_20,
                    densityScaleFactor);
        });
    }

    @Test
    public void setDensityScaleFactor_zeroDensityScaleFactor_throwsIllegalArgumentException() {
        float densityScaleFactor = 0f;

        assertThrows(IllegalArgumentException.class, () -> {
            mService.setDensityScaleFactor(TEST_PKG_NAME, USER_ID_99, DISPLAY_ID_20,
                    densityScaleFactor);
        });
    }

    @SuppressLint("MissingPermission")
    @Test
    public void setDensityScaleFactor_notValidPackageName_throwsIllegalArgumentException()
            throws PackageManager.NameNotFoundException {
        float densityScaleFactor = 0.7f;
        doThrow(new PackageManager.NameNotFoundException()).when(mSpiedPackageManager)
                .getPackageInfoAsUser(eq(TEST_PKG_NAME), anyInt(), eq(USER_ID_99));

        assertThrows(IllegalArgumentException.class, () -> {
            mService.setDensityScaleFactor(TEST_PKG_NAME, USER_ID_99, DISPLAY_ID_20,
                    densityScaleFactor);
        });
    }

    @Test
    public void setDensityScaleFactor_invalidUserId_throwsIllegalArgumentException() {
        float densityScaleFactor = 0.7f;
        doReturn(List.of()).when(
                () -> UserManagerHelper.getUserHandles(any(UserManager.class), anyBoolean()));

        assertThrows(IllegalArgumentException.class, () -> {
            mService.setDensityScaleFactor(TEST_PKG_NAME, USER_ID_99, DISPLAY_ID_20,
                    densityScaleFactor);
        });
    }

    @Test
    public void setDensityScaleFactor_invalidDisplayId_throwsIllegalArgumentException() {
        float densityScaleFactor = 0.7f;
        when(mDisplayManager.getDisplay(eq(DISPLAY_ID_20))).thenReturn(null);

        assertThrows(IllegalArgumentException.class, () -> {
            mService.setDensityScaleFactor(TEST_PKG_NAME, USER_ID_99, DISPLAY_ID_20,
                    densityScaleFactor);
        });
    }

    @Test
    public void getDensityScaleFactor_withPermission_validInput_doesNotThrowSecurityException() {

        mService.getDensityScaleFactor(TEST_PKG_NAME, USER_ID_99, DISPLAY_ID_20);

        // No exception expected
    }

    @Test
    public void getDensityScaleFactor_noDisplayCompatibilityPermission_throwsSecurityException() {
        doReturn(PackageManager.PERMISSION_DENIED).when(
                () -> ActivityManagerHelper.checkComponentPermission(
                        eq(Car.PERMISSION_MANAGE_DISPLAY_COMPATIBILITY), anyInt(), anyInt(),
                        anyBoolean()));

        assertThrows(SecurityException.class, () -> {
            mService.getDensityScaleFactor(TEST_PKG_NAME, USER_ID_99, DISPLAY_ID_20);
        });
    }

    @Test
    public void getDensityScaleFactor_cannotQueryPackage_throwsSecurityException() {
        doReturn(PackageManager.PERMISSION_DENIED).when(
                () -> ActivityManagerHelper.checkComponentPermission(
                        eq(QUERY_ALL_PACKAGES), anyInt(), anyInt(), anyBoolean()));

        assertThrows(SecurityException.class, () -> {
            mService.getDensityScaleFactor(TEST_PKG_NAME, USER_ID_99, DISPLAY_ID_20);
        });
    }

    @SuppressLint("MissingPermission")
    @Test
    public void getDensityScaleFactor_notValidPackageName_throwsIllegalArgumentException()
            throws PackageManager.NameNotFoundException {
        doThrow(new PackageManager.NameNotFoundException()).when(mSpiedPackageManager)
                .getPackageInfoAsUser(eq(TEST_PKG_NAME), anyInt(), eq(USER_ID_99));

        assertThrows(IllegalArgumentException.class, () -> {
            mService.getDensityScaleFactor(TEST_PKG_NAME, USER_ID_99, DISPLAY_ID_20);
        });
    }

    @Test
    public void getDensityScaleFactor_invalidUserId_throwsIllegalArgumentException() {
        doReturn(List.of()).when(
                () -> UserManagerHelper.getUserHandles(any(UserManager.class), anyBoolean()));

        assertThrows(IllegalArgumentException.class, () -> {
            mService.getDensityScaleFactor(TEST_PKG_NAME, USER_ID_99, DISPLAY_ID_20);
        });
    }

    @Test
    public void getDensityScaleFactor_invalidDisplayId_throwsIllegalArgumentException() {
        when(mDisplayManager.getDisplay(eq(DISPLAY_ID_20))).thenReturn(null);

        assertThrows(IllegalArgumentException.class, () -> {
            mService.getDensityScaleFactor(TEST_PKG_NAME, USER_ID_99, DISPLAY_ID_20);
        });
    }

    @Test
    public void testGetVisibleTasksForActiveUsers_MaintainsZOrder() {
        ActivityManager.RunningTaskInfo task1 = createTask(1);
        ActivityManager.RunningTaskInfo task2 = createTask(2);

        mService.handleTaskAppeared(task1);
        mService.handleTaskAppeared(task2);

        // Map should have task1, task2 (ordered by insertion)
        assertThat(mService.mTasks.keySet()).containsExactly(1, 2).inOrder();

        // Update task1 info - should move to the end
        mService.handleTaskInfoChanged(task1);
        assertThat(mService.mTasks.keySet()).containsExactly(2, 1).inOrder();

    }

    @Test
    public void testGetVisibleTasksForActiveUsers_HandlesTaskVanished() {
        ActivityManager.RunningTaskInfo task1 = createTask(1);
        mService.handleTaskAppeared(task1);

        mService.handleTaskVanished(task1);
        assertThat(mService.mTasks.containsKey(1)).isFalse();

    }

    @Test
    public void testGetVisibleTasksForActiveUsers_FiltersByActiveUser() {
        ActivityManager.RunningTaskInfo task1 = createTask(1);
        task1.userId = USER_ID_99;
        ActivityManager.RunningTaskInfo task2 = createTask(2);
        task2.userId = 100; // Inactive user
        // Ensure only USER_ID_99 is active
        applyActiveUsers(Set.of(USER_ID_99));

        mService.handleTaskAppeared(task1);
        mService.handleTaskAppeared(task2);

        List<TaskInfo> visibleTasks = mService.getVisibleTasksForActiveUsers(DEFAULT_DISPLAY);
        assertThat(visibleTasks).hasSize(1);
        assertThat(visibleTasks.get(0).taskId).isEqualTo(1);
    }

    @Test
    public void testHandleTaskAppeared_InactiveUser_AbortsEvaluation() {
        // Prepare task for an inactive user
        ActivityManager.RunningTaskInfo task1 = createTask(1);
        task1.userId = 101; // Inactive user
        // Ensure USER_ID_99 is the only active user
        applyActiveUsers(Set.of(USER_ID_99));

        mService.handleTaskAppeared(task1);

        // Verify that the blocking check was NOT scheduled.
        assertThat(mService.getHandler().hasCallbacks(mService.mActivityBlockingControlRunnable))
                .isFalse();
    }

    @Test
    public void testHandleTaskInfoChanged_TriggersBlockCheck() {
        // Mocking isActivityDistractionOptimized to return false for our test activity
        ComponentName ndoActivity = new ComponentName("ndo.pkg", "NdoActivity");
        ActivityManager.RunningTaskInfo task1 = createTask(1);
        task1.topActivity = ndoActivity;
        task1.userId = USER_ID_99;
        applyActiveUsers(Set.of(USER_ID_99));

        // Initial appearance
        mService.handleTaskAppeared(task1);

        // Verify a re-evaluation was scheduled in the map
        assertThat(mService.mActivityBlockingControlRunnable).isNotNull();
    }

    /**
     * Verifies that if a task-level UX restriction explicitly opts out of DO requirements, it takes
     * precedence over the restricted display state, preventing activity blocking.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testTaskLevelRestrictionPreventsBlockingWhenDisplayRestricted() throws Exception {
        int testTaskId = 42;
        ActivityManager.RunningTaskInfo taskInfo = createNdoTask(testTaskId, USER_ID_99);
        applyActiveUsers(Set.of(USER_ID_99));
        when(mCarActivityService.getVisibleTasks(USER_ID_99)).thenReturn(List.of(taskInfo));
        CarUxRestrictions mockTaskUxRestrictions =
                new CarUxRestrictions.Builder(
                                /* reqOpt= */ false, CarUxRestrictions.UX_RESTRICTIONS_BASELINE, 0)
                        .build();
        when(mCarUxRestrictionsManagerService.getCurrentUxRestrictionsForTask(testTaskId))
                .thenReturn(mockTaskUxRestrictions);
        mockFullyRestrictedDisplay(DEFAULT_DISPLAY);
        mService.handleTaskAppeared(taskInfo);

        mService.mActivityBlockingControlRunnable.run();

        verify(mCarActivityService, never())
                .blockActivity(any(ActivityManager.RunningTaskInfo.class), any(Intent.class));
    }

    /**
     * Verifies that when a task provides no explicit specialized restriction config, the system
     * correctly falls back to evaluate the overarching display-level state.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testFallbackToDisplayRestrictionWhenTaskRestrictionNull() throws Exception {
        int testTaskId = 43;
        ActivityManager.RunningTaskInfo taskInfo = createNdoTask(testTaskId, USER_ID_99);
        applyActiveUsers(Set.of(USER_ID_99));
        when(mCarActivityService.getVisibleTasks(USER_ID_99)).thenReturn(List.of(taskInfo));
        when(mCarUxRestrictionsManagerService.getCurrentUxRestrictionsForTask(testTaskId))
                .thenReturn(null);
        mockFullyRestrictedDisplay(DEFAULT_DISPLAY);
        mService.handleTaskAppeared(taskInfo);

        mService.mActivityBlockingControlRunnable.run();

        verify(mCarActivityService)
                .blockActivity(any(ActivityManager.RunningTaskInfo.class), any(Intent.class));
    }

    /**
     * Verifies that when Per-Root Task UX Restrictions are disabled, the system evaluates
     * display-scoped UX restrictions to determine whether top activities should be blocked.
     */
    @Test
    @DisableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testDisplayScopedBlocking_whenPerRootTaskFlagDisabled() throws Exception {
        int testTaskId = 44;
        ActivityManager.RunningTaskInfo taskInfo = createNdoTask(testTaskId, USER_ID_99);
        applyActiveUsers(Set.of(USER_ID_99));
        when(mCarActivityService.getVisibleTasks(USER_ID_99)).thenReturn(List.of(taskInfo));
        mockFullyRestrictedDisplay(DEFAULT_DISPLAY);
        mService.registerUxRestrictionsListenerForDisplay(DEFAULT_DISPLAY);
        mService.handleTaskAppeared(taskInfo);

        mService.mActivityBlockingControlRunnable.run();

        verify(mCarActivityService)
                .blockActivity(any(ActivityManager.RunningTaskInfo.class), any(Intent.class));
    }

    /**
     * Verifies that when a task appears and Per-Root Task UX Restrictions are enabled,
     * a corresponding task-level UX restrictions listener is registered with
     * {@link CarUxRestrictionsManagerService}.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testHandleTaskAppeared_registersTaskUxRestrictionsListener() throws Exception {
        int testTaskId = 42;
        ActivityManager.RunningTaskInfo taskInfo = createTask(testTaskId);

        mService.handleTaskAppeared(taskInfo);

        verify(mCarUxRestrictionsManagerService)
                .registerUxRestrictionsChangeListenerForTask(any(), eq(testTaskId));
        assertThat(mService.hasUxRestrictionsListenerForTasks(testTaskId)).isTrue();
    }

    /**
     * Verifies that when a task vanishes without having previously registered a task-level
     * UX restrictions listener, the system gracefully handles the unregistration without errors
     * or interactions with {@link CarUxRestrictionsManagerService}.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testHandleTaskVanished_whenNotRegistered_doesNotUnregister() throws Exception {
        int testTaskId = 99;
        ActivityManager.RunningTaskInfo taskInfo = createTask(testTaskId);

        mService.handleTaskVanished(taskInfo);

        verify(mCarUxRestrictionsManagerService, never())
                .unregisterUxRestrictionsChangeListener(any());
        assertThat(mService.hasUxRestrictionsListenerForTasks(testTaskId)).isFalse();
    }

    /**
     * Verifies that when a task vanishes, its corresponding task-level UX restrictions listener
     * is unregistered and removed from memory.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void testHandleTaskVanished_unregistersTaskUxRestrictionsListener() throws Exception {
        int testTaskId = 42;
        ActivityManager.RunningTaskInfo taskInfo = createTask(testTaskId);
        mService.handleTaskAppeared(taskInfo);

        mService.handleTaskVanished(taskInfo);

        verify(mCarUxRestrictionsManagerService)
                .unregisterUxRestrictionsChangeListener(any());
        assertThat(mService.hasUxRestrictionsListenerForTasks(testTaskId)).isFalse();
    }

    private ActivityManager.RunningTaskInfo createNdoTask(int taskId, int userId) {
        ActivityManager.RunningTaskInfo taskInfo = createTask(taskId);
        taskInfo.topActivity = new ComponentName("ndo.pkg", "NdoActivity");
        taskInfo.baseActivity = taskInfo.topActivity;
        taskInfo.userId = userId;
        return taskInfo;
    }

    private void mockFullyRestrictedDisplay(int displayId) {
        when(mCarUxRestrictionsManagerService.getCurrentUxRestrictions(displayId))
                .thenReturn(
                        new CarUxRestrictions.Builder(
                                        /* reqOpt= */ true,
                                        CarUxRestrictions.UX_RESTRICTIONS_FULLY_RESTRICTED,
                                        0)
                                .build());
    }

    private ActivityManager.RunningTaskInfo createTask(int taskId) {
        ActivityManager.RunningTaskInfo taskInfo = new ActivityManager.RunningTaskInfo();
        taskInfo.taskId = taskId;
        taskInfo.displayId = DEFAULT_DISPLAY;
        taskInfo.isVisible = true;
        taskInfo.isRunning = true;
        taskInfo.topActivity = new ComponentName("test.pkg", "Activity" + taskId);
        return taskInfo;
    }

    private void applyActiveUsers(Set<Integer> userIds) {
        mService.mActiveUsers.clear();
        mService.mActiveUsers.addAll(userIds);
    }

    private ActivityManager.RunningTaskInfo createTask() {
        ActivityManager.RunningTaskInfo taskInfo =
                new ActivityManager.RunningTaskInfo();
        taskInfo.taskId = 1;
        taskInfo.displayId = DEFAULT_DISPLAY;
        return taskInfo;
    }

    private ICarBlockingUiCommandListener setupBlockingUiCommandListener() {
        ICarBlockingUiCommandListener carBlockingUiCommandListener =
                mock(ICarBlockingUiCommandListener.class);
        IBinder tempToken = new Binder();
        when(carBlockingUiCommandListener.asBinder()).thenReturn(tempToken);
        return carBlockingUiCommandListener;
    }

    private void applyPermission(int permissionValue) {
        doReturn(permissionValue).when(mSpiedContext).checkCallingOrSelfPermission(
                PERMISSION_REGISTER_CAR_SYSTEM_UI_PROXY);
    }

    @Test
    @EnableFlags(Flags.FLAG_MANAGE_SLIM_PROFILE)
    public void testDriverPackageRemoved_syncsToSlimProfile() throws Exception {
        int driverUserId = 10;
        int passengerUserId = USER_ID_99; // 99
        String packageName = TEST_PKG_NAME;

        // Mock occupant zones
        OccupantZoneInfo driverZone = new OccupantZoneInfo(0,
                CarOccupantZoneManager.OCCUPANT_TYPE_DRIVER, 0);
        OccupantZoneInfo passengerZone = new OccupantZoneInfo(1,
                CarOccupantZoneManager.OCCUPANT_TYPE_FRONT_PASSENGER, 0);
        when(mCarOccupantZoneService.getAllOccupantZones()).thenReturn(
                List.of(driverZone, passengerZone));

        // Mock user mappings in zones
        when(mCarOccupantZoneService.getDriverUserId()).thenReturn(driverUserId);
        when(mCarOccupantZoneService.getUserForOccupant(driverZone.zoneId))
                .thenReturn(driverUserId);
        when(mCarOccupantZoneService.getUserForOccupant(passengerZone.zoneId)).thenReturn(
                passengerUserId);

        // Mock passenger user is slim profile
        when(mCarUserService.isSlimProfile(passengerUserId)).thenReturn(true);

        // Access receiver directly (package-private)
        BroadcastReceiver receiver = mService.mPackageParsingEventReceiver;

        // Trigger ACTION_PACKAGE_REMOVED
        Intent intent = new Intent(Intent.ACTION_PACKAGE_REMOVED);
        intent.setData(android.net.Uri.parse("package:" + packageName));
        intent.putExtra(Intent.EXTRA_USER_HANDLE, driverUserId);
        intent.putExtra(Intent.EXTRA_REPLACING, false);

        receiver.onReceive(mSpiedContext, intent);

        // Wait for handler to process the posted runnable
        waitForHandler(mService.getHandler());

        // Verify uninstall was triggered for passenger
        verify(mPassengerPackageInstaller).uninstall(eq(packageName), any());
    }

    @Test
    @DisableFlags(Flags.FLAG_MANAGE_SLIM_PROFILE)
    public void testDriverPackageRemoved_noSyncIfFeatureDisabled() throws Exception {
        int driverUserId = 10;
        int passengerUserId = USER_ID_99;
        String packageName = TEST_PKG_NAME;

        // Access receiver directly (package-private)
        BroadcastReceiver receiver = mService.mPackageParsingEventReceiver;

        // Trigger ACTION_PACKAGE_REMOVED
        Intent intent = new Intent(Intent.ACTION_PACKAGE_REMOVED);
        intent.setData(android.net.Uri.parse("package:" + packageName));
        intent.putExtra(Intent.EXTRA_USER_HANDLE, driverUserId);
        intent.putExtra(Intent.EXTRA_REPLACING, false);

        receiver.onReceive(mSpiedContext, intent);

        // Wait for handler
        waitForHandler(mService.getHandler());

        // Verify uninstall was NOT triggered
        verify(mPassengerPackageInstaller, never()).uninstall(any(String.class), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_MANAGE_SLIM_PROFILE)
    public void testDriverPackageRemoved_noSyncForNonSlimProfile() throws Exception {
        int driverUserId = 10;
        int passengerUserId = USER_ID_99;
        String packageName = TEST_PKG_NAME;

        // Mock occupant zones
        OccupantZoneInfo driverZone = new OccupantZoneInfo(0,
                CarOccupantZoneManager.OCCUPANT_TYPE_DRIVER, 0);
        OccupantZoneInfo passengerZone = new OccupantZoneInfo(1,
                CarOccupantZoneManager.OCCUPANT_TYPE_FRONT_PASSENGER, 0);
        when(mCarOccupantZoneService.getAllOccupantZones()).thenReturn(
                List.of(driverZone, passengerZone));

        // Mock user mappings in zones
        when(mCarOccupantZoneService.getDriverUserId()).thenReturn(driverUserId);
        when(mCarOccupantZoneService.getUserForOccupant(driverZone.zoneId))
                .thenReturn(driverUserId);
        when(mCarOccupantZoneService.getUserForOccupant(passengerZone.zoneId)).thenReturn(
                passengerUserId);

        // Mock passenger user is NOT slim profile
        when(mCarUserService.isSlimProfile(passengerUserId)).thenReturn(false);

        // Access receiver directly (package-private)
        BroadcastReceiver receiver = mService.mPackageParsingEventReceiver;

        // Trigger ACTION_PACKAGE_REMOVED
        Intent intent = new Intent(Intent.ACTION_PACKAGE_REMOVED);
        intent.setData(android.net.Uri.parse("package:" + packageName));
        intent.putExtra(Intent.EXTRA_USER_HANDLE, driverUserId);
        intent.putExtra(Intent.EXTRA_REPLACING, false);

        receiver.onReceive(mSpiedContext, intent);

        waitForHandler(mService.getHandler());

        // Verify uninstall was NOT triggered
        verify(mPassengerPackageInstaller, never()).uninstall(any(String.class), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_MANAGE_SLIM_PROFILE)
    public void testNonDriverPackageRemoved_noSyncToSlimProfile() throws Exception {
        int driverUserId = 10;
        int nonDriverUserId = 11;
        int passengerUserId = USER_ID_99;
        String packageName = TEST_PKG_NAME;

        // Mock occupant zones
        OccupantZoneInfo driverZone = new OccupantZoneInfo(0,
                CarOccupantZoneManager.OCCUPANT_TYPE_DRIVER, 0);
        OccupantZoneInfo passengerZone = new OccupantZoneInfo(1,
                CarOccupantZoneManager.OCCUPANT_TYPE_FRONT_PASSENGER, 0);
        when(mCarOccupantZoneService.getAllOccupantZones()).thenReturn(
                List.of(driverZone, passengerZone));

        // Mock user mappings in zones
        when(mCarOccupantZoneService.getDriverUserId()).thenReturn(driverUserId);
        when(mCarOccupantZoneService.getUserForOccupant(driverZone.zoneId))
                .thenReturn(driverUserId);
        when(mCarOccupantZoneService.getUserForOccupant(passengerZone.zoneId)).thenReturn(
                passengerUserId);

        // Mock passenger user is slim profile
        when(mCarUserService.isSlimProfile(passengerUserId)).thenReturn(true);

        // Access receiver directly (package-private)
        BroadcastReceiver receiver = mService.mPackageParsingEventReceiver;

        // Trigger ACTION_PACKAGE_REMOVED from nonDriverUserId
        Intent intent = new Intent(Intent.ACTION_PACKAGE_REMOVED);
        intent.setData(android.net.Uri.parse("package:" + packageName));
        intent.putExtra(Intent.EXTRA_USER_HANDLE, nonDriverUserId);
        intent.putExtra(Intent.EXTRA_REPLACING, false);

        receiver.onReceive(mSpiedContext, intent);

        waitForHandler(mService.getHandler());

        // Verify uninstall was NOT triggered
        verify(mPassengerPackageInstaller, never()).uninstall(any(String.class), any());
    }

    private void waitForHandler(Handler handler) {
        assertThat(handler.runWithScissors(() -> {}, WAIT_FOR_HANDLER_TIMEOUT_MS)).isTrue();
    }
}
