/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.car;

import static android.car.CarOccupantZoneManager.INVALID_USER_ID;
import static android.car.CarOccupantZoneManager.OccupantZoneInfo.INVALID_ZONE_ID;
import static android.car.feature.Flags.FLAG_BACKGROUND_AUDIO_WHILE_DRIVING_REFACTOR;
import static android.car.feature.Flags.FLAG_INIT_USERS_PENDING_UNLOCK;
import static android.car.media.CarMediaManager.MEDIA_SOURCE_MODE_BROWSE;
import static android.car.media.CarMediaManager.MEDIA_SOURCE_MODE_PLAYBACK;
import static android.car.user.CarUserManager.USER_LIFECYCLE_EVENT_TYPE_STOPPED;
import static android.car.user.CarUserManager.USER_LIFECYCLE_EVENT_TYPE_UNLOCKED;
import static android.car.user.CarUserManager.USER_LIFECYCLE_EVENT_TYPE_VISIBLE;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doNothing;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.internal.util.Preconditions.checkState;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.notNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.app.usage.UsageStatsManager;
import android.car.Car;
import android.car.builtin.app.NotificationHelper;
import android.car.hardware.power.CarPowerPolicy;
import android.car.hardware.power.ICarPowerPolicyListener;
import android.car.hardware.power.PowerComponent;
import android.car.media.ICarMediaSourceListener;
import android.car.test.NoActiveHandlerThreadCheckerRule;
import android.car.test.mocks.AbstractExtendedMockitoTestCase;
import android.car.test.mocks.AndroidMockitoHelper;
import android.car.user.CarUserManager.UserLifecycleEvent;
import android.car.user.CarUserManager.UserLifecycleListener;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.res.Resources;
import android.media.session.MediaController;
import android.media.session.MediaController.TransportControls;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.KeyEvent;

import com.android.car.CarInputService.KeyEventListener;
import com.android.car.power.CarPowerManagementService;
import com.android.car.user.CarUserService;
import com.android.car.user.UserHandleHelper;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;

import java.util.ArrayList;
import java.util.List;

public final class CarMediaServiceTest extends AbstractExtendedMockitoTestCase {

    private static final String MEDIA_PACKAGE = "test.package";
    private static final String MEDIA_PACKAGE2 = "test.package2";
    private static final String MEDIA_CLASS = "test_class";
    private static final String MEDIA_CLASS2 = "test_class2";

    private static final int TEST_USER_ID = 100;
    private static final int ANOTHER_TEST_USER_ID = 333;
    private static final int DISPLAY_TYPE_IGNORED = 314;
    private static final int SEAT_NUMBER = 23;
    private static final int OCCUPANT_ZONE_ID = 41;
    private static final KeyEvent MEDIA_KEY_EVENT =
            new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY);

    private static final CarPowerPolicy POWER_POLICY_MEDIA_ENABLED =
            new CarPowerPolicy("media", new int[]{PowerComponent.MEDIA}, new int[0]);
    private static final CarPowerPolicy POWER_POLICY_MEDIA_DISABLED =
            new CarPowerPolicy("media", new int[0], new int[0]);
    private static final ComponentName MEDIA_COMPONENT =
            new ComponentName(MEDIA_PACKAGE, MEDIA_CLASS);
    private static final ComponentName MEDIA_COMPONENT2 =
            new ComponentName(MEDIA_PACKAGE2, MEDIA_CLASS2);
    private static final ComponentName BACKUP_COMPONENT =
            new ComponentName("backup.package", "backup.class");

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Rule
    public final CheckFlagsRule mCheckFlagsRule =
            DeviceFlagsValueProvider.createCheckFlagsRule();


    @Rule
    public NoActiveHandlerThreadCheckerRule mNoActiveHandlerThreadCheckerRule =
            new NoActiveHandlerThreadCheckerRule();

    @Mock private Context mContext;
    @Mock private Resources mResources;
    @Mock private CarInputService mMockInputService;
    @Mock private CarOccupantZoneService mMockOccupantZoneService;
    @Mock private CarUserService mUserService;
    @Mock private UserManager mUserManager;
    @Mock private PackageManager mPackageManager;
    @Mock private MediaSessionManager mMediaSessionManager;
    @Mock private CarPowerManagementService mMockCarPowerManagementService;
    @Mock private UserHandleHelper mUserHandleHelper;
    @Mock private SharedPreferences mMockSharedPreferences;
    @Mock private SharedPreferences.Editor mMockSharedPreferencesEditor;
    @Mock private UsageStatsManager mMockUsageStatsManager;

    private CarMediaService mCarMediaService;

    private ICarPowerPolicyListener mPowerPolicyListener;
    private KeyEventListener mKeyEventListener;
    private UserLifecycleListener mUserLifecycleListener;
    private BroadcastReceiver mPackageUpdateReceiver;

    public CarMediaServiceTest() {
        super(CarLog.TAG_MEDIA);
    }

    @Override
    protected void onSessionBuilder(CustomMockitoSessionBuilder builder) {
        builder.spyStatic(ActivityManager.class)
                .spyStatic(Binder.class)
                .spyStatic(NotificationHelper.class);
    }

    @Before
    public void setUp() {
        when(mContext.checkCallingOrSelfPermission(anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        doNothing().when(() -> NotificationHelper.registerAsSystemService(
                any(), any(), any(), anyInt()));
        doNothing().when(() -> NotificationHelper.unregisterAsSystemService(any()));
        when(mContext.getPackageManager()).thenReturn(mPackageManager);
        when(mContext.createContextAsUser(any(), anyInt())).thenReturn(mContext);
        doAnswer(invocation -> {
            mPackageUpdateReceiver = invocation.getArgument(0);
            return null;
        }).when(mContext).registerReceiver(any(BroadcastReceiver.class), any(), anyInt());
        when(mContext.getSharedPreferences(anyString(), anyInt()))
                .thenReturn(mMockSharedPreferences);
        when(mMockSharedPreferences.getString(anyString(), anyString())).thenReturn(
                MEDIA_COMPONENT.flattenToString() + "," + MEDIA_COMPONENT2.flattenToString());
        when(mMockSharedPreferences.edit()).thenReturn(mMockSharedPreferencesEditor);
        when(mMockSharedPreferencesEditor.putInt(anyString(), anyInt()))
                .thenReturn(mMockSharedPreferencesEditor);
        when(mMockSharedPreferencesEditor.putLong(anyString(), anyLong()))
                .thenReturn(mMockSharedPreferencesEditor);
        when(mMockSharedPreferencesEditor.putString(anyString(), anyString()))
                .thenReturn(mMockSharedPreferencesEditor);
        when(mMockOccupantZoneService.getOccupantZoneIdForSeat(SEAT_NUMBER))
                .thenReturn(OCCUPANT_ZONE_ID);
        when(mMockOccupantZoneService.getUserForOccupant(OCCUPANT_ZONE_ID))
                .thenReturn(TEST_USER_ID);
        when(mMockCarPowerManagementService.getCurrentPowerPolicy())
                .thenReturn(POWER_POLICY_MEDIA_ENABLED);

        doReturn(mResources).when(mContext).getResources();
        when(mResources.getBoolean(R.bool.car_media_service_background_audio_while_driving))
                .thenReturn(false);
        // config_mediaBootAutoplay = AUTOPLAY_CONFIG_RETAIN_PER_SOURCE
        when(mResources.getInteger(R.integer.config_mediaBootAutoplay)).thenReturn(2);
        doReturn(mUserManager).when(mContext).getSystemService(UserManager.class);
        AndroidMockitoHelper.mockAmGetCurrentUser(TEST_USER_ID);
        mockGetCallingUserHandle(TEST_USER_ID);
        when(mUserHandleHelper.isEphemeralUser(UserHandle.of(TEST_USER_ID))).thenReturn(false);
        doReturn(mMediaSessionManager).when(mContext).getSystemService(MediaSessionManager.class);
        doReturn(mMockUsageStatsManager).when(mContext).getSystemService(UsageStatsManager.class);
        mCarMediaService = new CarMediaService(mContext, mMockOccupantZoneService, mUserService,
                mMockCarPowerManagementService, mUserHandleHelper);
        CarLocalServices.removeServiceForTest(CarInputService.class);
        CarLocalServices.addService(CarInputService.class, mMockInputService);
        mockUserLifecycleEvents();
    }

    @After
    public void tearDown() {
        CarLocalServices.removeServiceForTest(CarInputService.class);
        mCarMediaService.destroy();
    }

    @Test
    public void testInit_startsMediaConnectorService() {
        initMediaService(MEDIA_CLASS);

        verify(mContext).startForegroundService(any());
    }

    @Test
    public void testInit_powerDisabled_doesNotStartMediaConnectorService() {
        when(mMockCarPowerManagementService.getCurrentPowerPolicy())
                .thenReturn(POWER_POLICY_MEDIA_DISABLED);

        initMediaService(MEDIA_CLASS);

        verify(mContext, never()).startForegroundService(any());
    }

    @Test
    public void testPowerPolicyListener_startsMediaConnectorService()
            throws Exception {
        when(mMockCarPowerManagementService.getCurrentPowerPolicy())
                .thenReturn(POWER_POLICY_MEDIA_DISABLED);
        when(mMockSharedPreferences.getInt(anyString(), anyInt()))
                .thenReturn(PlaybackState.STATE_PLAYING);
        initMediaService(MEDIA_CLASS);
        mockPowerPolicyEvents();
        verify(mContext, never()).startForegroundService(any());

        sendPowerPolicyEvent(POWER_POLICY_MEDIA_ENABLED);

        verify(mContext).startForegroundService(any());
    }

    @Test
    public void testPowerPolicyListener_mediaDisabled_whenPauseSupported_pausesPlayback()
            throws Exception {
        MediaController mockController = mock(MediaController.class);
        TransportControls mockTransportControls = mock(TransportControls.class);
        when(mockController.getTransportControls()).thenReturn(mockTransportControls);
        when(mockController.getPackageName()).thenReturn(MEDIA_PACKAGE);
        when(mockController.getPlaybackState()).thenReturn(
                createPlaybackState(PlaybackState.STATE_PLAYING, PlaybackState.ACTION_PAUSE));
        when(mMediaSessionManager.getActiveSessionsForUser(any(), eq(UserHandle.of(TEST_USER_ID))))
                .thenReturn(List.of(mockController));
        initMediaService();
        // Set an active media source to establish the mockController as active
        mCarMediaService.setMediaSource(MEDIA_COMPONENT, MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID);
        mockPowerPolicyEvents();

        sendPowerPolicyEvent(POWER_POLICY_MEDIA_DISABLED);

        verify(mockTransportControls).pause();
        verify(mockTransportControls, never()).stop();
    }

    @Test
    public void testPowerPolicyListener_mediaDisabled_whenPauseNotSupported_stopsPlayback()
            throws Exception {
        MediaController mockController = mock(MediaController.class);
        TransportControls mockTransportControls = mock(TransportControls.class);
        when(mockController.getTransportControls()).thenReturn(mockTransportControls);
        when(mockController.getPackageName()).thenReturn(MEDIA_PACKAGE);
        // Create a playback state that does NOT support pause
        when(mockController.getPlaybackState()).thenReturn(
                createPlaybackState(PlaybackState.STATE_PLAYING, /* actions= */ 0));
        when(mMediaSessionManager.getActiveSessionsForUser(any(), eq(UserHandle.of(TEST_USER_ID))))
                .thenReturn(List.of(mockController));
        initMediaService();
        // Set an active media source to establish the mockController as active
        mCarMediaService.setMediaSource(MEDIA_COMPONENT, MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID);
        mockPowerPolicyEvents();

        sendPowerPolicyEvent(POWER_POLICY_MEDIA_DISABLED);

        verify(mockTransportControls, never()).pause();
        verify(mockTransportControls).stop();
    }

    @Test
    public void testSetMediaSource_ModePlaybackIndependent() {
        mCarMediaService.setIndependentPlaybackConfig(true, TEST_USER_ID);
        initMediaService();

        mCarMediaService.setMediaSource(MEDIA_COMPONENT, MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID);

        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT);
        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_BROWSE, TEST_USER_ID))
                .isNotEqualTo(MEDIA_COMPONENT);
    }

    @Test
    public void testSetMediaSource_ModeBrowseIndependent() {
        mCarMediaService.setIndependentPlaybackConfig(true, TEST_USER_ID);
        initMediaService();

        mCarMediaService.setMediaSource(MEDIA_COMPONENT, MEDIA_SOURCE_MODE_BROWSE, TEST_USER_ID);

        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_BROWSE, TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT);
        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID))
                .isNotEqualTo(MEDIA_COMPONENT);
    }

    @Test
    public void testSetMediaSource_ModePlaybackAndBrowseIndependent() {
        mCarMediaService.setIndependentPlaybackConfig(true, TEST_USER_ID);
        initMediaService();

        mCarMediaService.setMediaSource(MEDIA_COMPONENT, MEDIA_SOURCE_MODE_BROWSE, TEST_USER_ID);
        mCarMediaService.setMediaSource(MEDIA_COMPONENT2, MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID);

        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_BROWSE, TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT);
        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT2);
    }

    @Test
    public void testSetMediaSource_Dependent() {
        mCarMediaService.setIndependentPlaybackConfig(false, TEST_USER_ID);
        initMediaService();

        mCarMediaService.setMediaSource(MEDIA_COMPONENT, MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID);

        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_BROWSE, TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT);
        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT);

        mCarMediaService.setMediaSource(MEDIA_COMPONENT2, MEDIA_SOURCE_MODE_BROWSE, TEST_USER_ID);

        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_BROWSE, TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT2);
        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT2);
    }

    @Test
    public void testSetMediaSource_settingPlaybackSourcePausesAndStopsPreviousMedia() {
        MediaController mockController = mock(MediaController.class);
        TransportControls mockTransportControls = mock(TransportControls.class);
        when(mockController.getTransportControls()).thenReturn(mockTransportControls);
        when(mockController.getPackageName()).thenReturn(MEDIA_PACKAGE);
        when(mockController.getPlaybackState()).thenReturn(
                createPlaybackState(PlaybackState.STATE_PLAYING, PlaybackState.ACTION_PAUSE));
        when(mMediaSessionManager.getActiveSessionsForUser(any(), eq(UserHandle.of(TEST_USER_ID))))
                .thenReturn(List.of(mockController));
        initMediaService();

        // Set the playback media source to MEDIA_COMPONENT, and then to MEDIA_COMPONENT2
        mCarMediaService.setMediaSource(MEDIA_COMPONENT, MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID);
        mCarMediaService.setMediaSource(MEDIA_COMPONENT2, MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID);

        verify(mockController).unregisterCallback(any());
        verify(mockTransportControls).pause();
        verify(mockTransportControls).stop();
    }

    @Test
    public void testSetMediaSource_whenPauseNotSupported_stopsPreviousMediaWithoutPausing() {
        MediaController mockController = mock(MediaController.class);
        TransportControls mockTransportControls = mock(TransportControls.class);
        when(mockController.getTransportControls()).thenReturn(mockTransportControls);
        when(mockController.getPackageName()).thenReturn(MEDIA_PACKAGE);
        // Create a playback state that does NOT support pause
        when(mockController.getPlaybackState()).thenReturn(
                createPlaybackState(PlaybackState.STATE_PLAYING, /* actions= */ 0));
        when(mMediaSessionManager.getActiveSessionsForUser(any(), eq(UserHandle.of(TEST_USER_ID))))
                .thenReturn(List.of(mockController));
        initMediaService();

        // Set the playback media source to MEDIA_COMPONENT, and then to MEDIA_COMPONENT2
        mCarMediaService.setMediaSource(MEDIA_COMPONENT, MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID);
        mCarMediaService.setMediaSource(MEDIA_COMPONENT2, MEDIA_SOURCE_MODE_PLAYBACK,
                TEST_USER_ID);

        verify(mockController).unregisterCallback(any());
        verify(mockTransportControls, never()).pause();
        verify(mockTransportControls).stop();
    }

    @Test
    public void testSetMediaSource_multiUsers() {
        // Set a media source for one user.
        mockGetCallingUserHandle(TEST_USER_ID);
        initMediaService();
        mCarMediaService.setMediaSource(MEDIA_COMPONENT, MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID);
        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT);

        // Set a different media source for another user.
        mockGetCallingUserHandle(ANOTHER_TEST_USER_ID);
        sendUserLifecycleEvent(new UserLifecycleEvent(USER_LIFECYCLE_EVENT_TYPE_VISIBLE,
                ANOTHER_TEST_USER_ID));
        mCarMediaService.setMediaSource(MEDIA_COMPONENT2, MEDIA_SOURCE_MODE_PLAYBACK,
                ANOTHER_TEST_USER_ID);
        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_PLAYBACK,
                        ANOTHER_TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT2);

        // Setting a media source for a user should not affect other users.
        mockGetCallingUserHandle(TEST_USER_ID);
        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT);
    }

    @Test
    public void testSetMediaSource_throwsSecurityExceptionWhenUserDoesNotMatch() {
        mockGetCallingUserHandle(TEST_USER_ID);

        assertThrows(SecurityException.class,
                () -> mCarMediaService.setMediaSource(MEDIA_COMPONENT, MEDIA_SOURCE_MODE_BROWSE,
                        ANOTHER_TEST_USER_ID));
    }

    @Test
    public void testGetMediaSource_throwsSecurityExceptionWhenUserDoesNotMatch() {
        mockGetCallingUserHandle(TEST_USER_ID);

        assertThrows(SecurityException.class,
                () -> mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_BROWSE,
                        ANOTHER_TEST_USER_ID));
    }

    @Test
    public void testGetMediaSource_returnsDefaultSourceForUninitializedUser() {
        mockUserUnlocked(false);
        initializeMockPackageManager(MEDIA_CLASS);
        mCarMediaService.init();
        mockGetCallingUserHandle(TEST_USER_ID);

        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_BROWSE, TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT);
    }

    @Test
    public void testSetAndGetMediaSource_systemUserCanCallForOtherUser() {
        initMediaService();

        // Calling user is the SYSTEM user, and can call for TEST_USER_ID.
        mockGetCallingUserHandle(UserHandle.USER_SYSTEM);
        mCarMediaService.setMediaSource(MEDIA_COMPONENT, MEDIA_SOURCE_MODE_BROWSE, TEST_USER_ID);

        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_BROWSE, TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT);
    }

    @Test
    public void testDefaultMediaSource_currentUserInitialized() {
        mockGetCallingUserHandle(TEST_USER_ID);
        initMediaService(MEDIA_CLASS);

        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_BROWSE, TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT);
        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT);
    }

    @Test
    public void testDefaultMediaSource_backgroundUserInitialized() {
        mockGetCallingUserHandle(TEST_USER_ID);
        initMediaService(MEDIA_CLASS);

        mockGetCallingUserHandle(ANOTHER_TEST_USER_ID);
        sendUserLifecycleEvent(new UserLifecycleEvent(USER_LIFECYCLE_EVENT_TYPE_VISIBLE,
                ANOTHER_TEST_USER_ID));

        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_BROWSE, ANOTHER_TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT);
        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_PLAYBACK,
                        ANOTHER_TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT);
    }

    @Test
    public void testUserDataRemoved_onUserStopped() {
        mockGetCallingUserHandle(TEST_USER_ID);
        initMediaService(MEDIA_CLASS);

        // Set a different media source for another user.
        mockGetCallingUserHandle(ANOTHER_TEST_USER_ID);
        sendUserLifecycleEvent(new UserLifecycleEvent(USER_LIFECYCLE_EVENT_TYPE_VISIBLE,
                ANOTHER_TEST_USER_ID));
        mCarMediaService.setMediaSource(MEDIA_COMPONENT2, MEDIA_SOURCE_MODE_PLAYBACK,
                ANOTHER_TEST_USER_ID);
        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_PLAYBACK,
                ANOTHER_TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT2);

        // Background user stopped. Clear the user data.
        sendUserLifecycleEvent(new UserLifecycleEvent(USER_LIFECYCLE_EVENT_TYPE_STOPPED,
                ANOTHER_TEST_USER_ID));

        // Now returns the default media source.
        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_BROWSE, ANOTHER_TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT);
        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_PLAYBACK,
                ANOTHER_TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT);
    }

    @Test
    public void testMediaSourceListener_Independent() throws Exception {
        mCarMediaService.setIndependentPlaybackConfig(true, TEST_USER_ID);
        initMediaService();
        ICarMediaSourceListener listenerPlayback = mockMediaSourceListener();
        ICarMediaSourceListener listenerBrowse = mockMediaSourceListener();

        mCarMediaService.registerMediaSourceListener(listenerPlayback, MEDIA_SOURCE_MODE_PLAYBACK,
                TEST_USER_ID);
        mCarMediaService.registerMediaSourceListener(listenerBrowse, MEDIA_SOURCE_MODE_BROWSE,
                TEST_USER_ID);
        mCarMediaService.setMediaSource(MEDIA_COMPONENT, MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID);

        verify(listenerPlayback).onMediaSourceChanged(MEDIA_COMPONENT);
        verify(listenerBrowse, never()).onMediaSourceChanged(any());
    }

    @Test
    public void testMediaSourceListener_IndependentBrowse() throws Exception {
        mCarMediaService.setIndependentPlaybackConfig(true, TEST_USER_ID);
        initMediaService();
        ICarMediaSourceListener listenerPlayback = mockMediaSourceListener();
        ICarMediaSourceListener listenerBrowse = mockMediaSourceListener();

        mCarMediaService.registerMediaSourceListener(listenerPlayback, MEDIA_SOURCE_MODE_PLAYBACK,
                TEST_USER_ID);
        mCarMediaService.registerMediaSourceListener(listenerBrowse, MEDIA_SOURCE_MODE_BROWSE,
                TEST_USER_ID);
        mCarMediaService.setMediaSource(MEDIA_COMPONENT, MEDIA_SOURCE_MODE_BROWSE, TEST_USER_ID);

        verify(listenerBrowse).onMediaSourceChanged(MEDIA_COMPONENT);
        verify(listenerPlayback, never()).onMediaSourceChanged(any());
    }

    @Test
    public void testMediaSourceListener_Dependent() throws Exception {
        mCarMediaService.setIndependentPlaybackConfig(false, TEST_USER_ID);
        initMediaService();
        ICarMediaSourceListener listenerPlayback = mockMediaSourceListener();
        ICarMediaSourceListener listenerBrowse = mockMediaSourceListener();

        mCarMediaService.registerMediaSourceListener(listenerPlayback, MEDIA_SOURCE_MODE_PLAYBACK,
                TEST_USER_ID);
        mCarMediaService.registerMediaSourceListener(listenerBrowse, MEDIA_SOURCE_MODE_BROWSE,
                TEST_USER_ID);
        mCarMediaService.setMediaSource(MEDIA_COMPONENT, MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID);

        verify(listenerPlayback).onMediaSourceChanged(MEDIA_COMPONENT);
        verify(listenerBrowse).onMediaSourceChanged(MEDIA_COMPONENT);

        mCarMediaService.setMediaSource(MEDIA_COMPONENT, MEDIA_SOURCE_MODE_BROWSE, TEST_USER_ID);

        verify(listenerPlayback).onMediaSourceChanged(MEDIA_COMPONENT);
        verify(listenerBrowse).onMediaSourceChanged(MEDIA_COMPONENT);
    }

    @Test
    public void testMediaSourceListener_Unregister() throws Exception {
        initMediaService();
        ICarMediaSourceListener listener = mockMediaSourceListener();

        mCarMediaService.registerMediaSourceListener(listener, MEDIA_SOURCE_MODE_PLAYBACK,
                TEST_USER_ID);
        mCarMediaService.unregisterMediaSourceListener(listener, MEDIA_SOURCE_MODE_PLAYBACK,
                TEST_USER_ID);
        mCarMediaService.setMediaSource(MEDIA_COMPONENT, MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID);

        verify(listener, never()).onMediaSourceChanged(MEDIA_COMPONENT);
    }

    @Test
    public void testMediaSourceListener_multiUsers() throws Exception {
        mockGetCallingUserHandle(TEST_USER_ID);
        initMediaService();
        ICarMediaSourceListener user1Listener = mockMediaSourceListener();
        mCarMediaService.registerMediaSourceListener(user1Listener, MEDIA_SOURCE_MODE_PLAYBACK,
                TEST_USER_ID);

        mockGetCallingUserHandle(ANOTHER_TEST_USER_ID);
        sendUserLifecycleEvent(new UserLifecycleEvent(USER_LIFECYCLE_EVENT_TYPE_VISIBLE,
                ANOTHER_TEST_USER_ID));
        ICarMediaSourceListener user2Listener = mockMediaSourceListener();
        mCarMediaService.registerMediaSourceListener(user2Listener, MEDIA_SOURCE_MODE_PLAYBACK,
                ANOTHER_TEST_USER_ID);

        // Set a media source for user2. Only the user2 callback is invoked.
        mCarMediaService.setMediaSource(MEDIA_COMPONENT2, MEDIA_SOURCE_MODE_PLAYBACK,
                ANOTHER_TEST_USER_ID);
        verify(user1Listener, never()).onMediaSourceChanged(any());
        verify(user2Listener).onMediaSourceChanged(MEDIA_COMPONENT2);

        // Set a media source for user1. Only the user1 callback is invoked.
        mockGetCallingUserHandle(TEST_USER_ID);
        mCarMediaService.setMediaSource(MEDIA_COMPONENT, MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID);
        verify(user1Listener).onMediaSourceChanged(MEDIA_COMPONENT);
        verify(user2Listener).onMediaSourceChanged(MEDIA_COMPONENT2);
    }

    @Test
    public void testRegisterMediaSourceLister_throwsSecurityExceptionWhenUserDoesNotMatch()
            throws Exception {
        mockGetCallingUserHandle(TEST_USER_ID);

        assertThrows(SecurityException.class,
                () -> mCarMediaService.registerMediaSourceListener(mockMediaSourceListener(),
                        MEDIA_SOURCE_MODE_BROWSE, ANOTHER_TEST_USER_ID));
    }

    @Test
    public void testUnregisterMediaSourceLister_throwsSecurityExceptionWhenUserDoesNotMatch()
            throws Exception {
        mockGetCallingUserHandle(TEST_USER_ID);

        assertThrows(SecurityException.class,
                () -> mCarMediaService.unregisterMediaSourceListener(mockMediaSourceListener(),
                        MEDIA_SOURCE_MODE_BROWSE, ANOTHER_TEST_USER_ID));
    }

    @Test
    public void testMediaSourceListener_systemUserCanCallForOtherUser() throws Exception {
        mockGetCallingUserHandle(TEST_USER_ID);
        mCarMediaService.setIndependentPlaybackConfig(true, TEST_USER_ID);
        initMediaService();
        ICarMediaSourceListener listener = mockMediaSourceListener();

        // Calling user is the SYSTEM user, and can call for TEST_USER_ID.
        mockGetCallingUserHandle(UserHandle.USER_SYSTEM);
        mCarMediaService.registerMediaSourceListener(listener, MEDIA_SOURCE_MODE_PLAYBACK,
                TEST_USER_ID);
        mCarMediaService.setMediaSource(MEDIA_COMPONENT, MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID);

        verify(listener).onMediaSourceChanged(MEDIA_COMPONENT);
    }

    @Test
    public void testUnregisterMediaSourceListener_systemUserCanCallForOtherUser() throws Exception {
        mockGetCallingUserHandle(TEST_USER_ID);
        initMediaService();
        ICarMediaSourceListener listener = mockMediaSourceListener();
        mCarMediaService.registerMediaSourceListener(listener, MEDIA_SOURCE_MODE_PLAYBACK,
                TEST_USER_ID);

        // Calling user is the SYSTEM user, and can call for TEST_USER_ID.
        mockGetCallingUserHandle(UserHandle.USER_SYSTEM);
        mCarMediaService.unregisterMediaSourceListener(listener, MEDIA_SOURCE_MODE_PLAYBACK,
                TEST_USER_ID);
        mCarMediaService.setMediaSource(MEDIA_COMPONENT, MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID);

        verify(listener, never()).onMediaSourceChanged(MEDIA_COMPONENT);
    }

    @Test
    public void testGetLastMediaSources() {
        initMediaService();

        assertThat(mCarMediaService.getLastMediaSources(MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID))
                .containsExactly(MEDIA_COMPONENT, MEDIA_COMPONENT2);
    }

    @Test
    public void testGetLastMediaSources_returnsDefaultWhenNothingIsStored() {
        initMediaService(MEDIA_CLASS);
        when(mMockSharedPreferences.getString(anyString(), anyString())).thenReturn("");

        assertThat(mCarMediaService.getLastMediaSources(MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID))
                .containsExactly(MEDIA_COMPONENT);
        assertThat(mCarMediaService.getLastMediaSources(MEDIA_SOURCE_MODE_BROWSE, TEST_USER_ID))
                .containsExactly(MEDIA_COMPONENT);
    }

    @Test
    public void testGetLastMediaSources_returnsDefaultWhenSharedPrefNotInitialized() {
        when(mContext.getSharedPreferences(anyString(), anyInt())).thenReturn(null);
        initializeMockPackageManager(MEDIA_CLASS);
        mCarMediaService.init();
        mockGetCallingUserHandle(TEST_USER_ID);

        assertThat(mCarMediaService.getLastMediaSources(MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID))
                .containsExactly(MEDIA_COMPONENT);
        assertThat(mCarMediaService.getLastMediaSources(MEDIA_SOURCE_MODE_BROWSE, TEST_USER_ID))
                .containsExactly(MEDIA_COMPONENT);
    }

    @Test
    public void testGetLastMediaSources_throwsSecurityExceptionWhenUserDoesNotMatch() {
        mockGetCallingUserHandle(TEST_USER_ID);

        assertThrows(SecurityException.class,
                () -> mCarMediaService.getLastMediaSources(MEDIA_SOURCE_MODE_BROWSE,
                        ANOTHER_TEST_USER_ID));
    }

    @Test
    public void testGetLastMediaSources_systemUserCanCallForOtherUser() {
        initMediaService();

        // Calling user is the SYSTEM user, and can call for TEST_USER_ID.
        mockGetCallingUserHandle(UserHandle.USER_SYSTEM);
        assertThat(mCarMediaService.getLastMediaSources(MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID))
                .containsExactly(MEDIA_COMPONENT, MEDIA_COMPONENT2);
    }

    @Test
    public void testIsIndependentPlaybackConfig_true() {
        mCarMediaService.setIndependentPlaybackConfig(true, TEST_USER_ID);

        assertThat(mCarMediaService.isIndependentPlaybackConfig(TEST_USER_ID)).isTrue();
    }

    @Test
    public void testIsIndependentPlaybackConfig_false() {
        mCarMediaService.setIndependentPlaybackConfig(false, TEST_USER_ID);

        assertThat(mCarMediaService.isIndependentPlaybackConfig(TEST_USER_ID)).isFalse();
    }

    @Test
    public void testIsIndependentPlaybackConfig_multiUsers() {
        // Set a value for one user.
        mockGetCallingUserHandle(TEST_USER_ID);
        mCarMediaService.setIndependentPlaybackConfig(false, TEST_USER_ID);
        assertThat(mCarMediaService.isIndependentPlaybackConfig(TEST_USER_ID)).isFalse();

        // Set a different value for another user.
        mockGetCallingUserHandle(ANOTHER_TEST_USER_ID);
        mCarMediaService.setIndependentPlaybackConfig(true, ANOTHER_TEST_USER_ID);
        assertThat(mCarMediaService.isIndependentPlaybackConfig(ANOTHER_TEST_USER_ID)).isTrue();

        // Setting a value for a user should not affect other users.
        mockGetCallingUserHandle(TEST_USER_ID);
        assertThat(mCarMediaService.isIndependentPlaybackConfig(TEST_USER_ID)).isFalse();
    }

    @Test
    public void testSetIndependentPlaybackConfig_throwsSecurityExceptionWhenUserDoesNotMatch() {
        mockGetCallingUserHandle(TEST_USER_ID);

        assertThrows(SecurityException.class,
                () -> mCarMediaService.setIndependentPlaybackConfig(true, ANOTHER_TEST_USER_ID));
    }

    @Test
    public void testIsIndependentPlaybackConfig_throwsSecurityExceptionWhenUserDoesNotMatch() {
        mockGetCallingUserHandle(TEST_USER_ID);

        assertThrows(SecurityException.class,
                () -> mCarMediaService.isIndependentPlaybackConfig(ANOTHER_TEST_USER_ID));
    }

    @Test
    public void testSetAndIsIndependentPlaybackConfig_systemUserCanCallForOtherUser() {
        // Calling user is the SYSTEM user, and can call for TEST_USER_ID.
        mockGetCallingUserHandle(UserHandle.USER_SYSTEM);

        mCarMediaService.setIndependentPlaybackConfig(true, TEST_USER_ID);
        assertThat(mCarMediaService.isIndependentPlaybackConfig(TEST_USER_ID)).isTrue();
    }

    @Test
    public void testDefaultMediaSource() {
        initMediaService(MEDIA_CLASS);

        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT);
    }

    @Test
    public void testUnresolvedMediaPackage() {
        initializeMockPackageManager();

        assertThat(mCarMediaService.isMediaService(MEDIA_COMPONENT, TEST_USER_ID)).isFalse();
    }

    /**
     * Tests that PlaybackState changing to PlaybackState#isActive
     * will result the media source changing
     */
    @Test
    public void testActiveSessionListener_StateActiveChangesSource() {
        mockPlaybackStateChange(
                createPlaybackState(PlaybackState.STATE_BUFFERING, /* actions= */ 0));

        initMediaService(MEDIA_CLASS, MEDIA_CLASS2);

        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT2);
        verify(mContext, times(2)).startForegroundService(any());
    }

    // Tests that PlaybackState changing to STATE_PLAYING will result the media source changing
    @Test
    public void testActiveSessionListener_StatePlayingChangesSource() {
        mockPlaybackStateChange(createPlaybackState(PlaybackState.STATE_PLAYING, /* actions= */ 0));

        initMediaService(MEDIA_CLASS, MEDIA_CLASS2);

        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT2);
        verify(mContext, times(2)).startForegroundService(any());
    }

    @Test
    public void testActiveSessionListener_StatePlayingNonMediaAppDoesntChangesSource() {
        mockPlaybackStateChange(createPlaybackState(PlaybackState.STATE_PLAYING, /* actions= */ 0));

        // setup media source info only for MEDIA Component
        // second one will stay null
        initMediaService(MEDIA_CLASS);

        // New Media source should be the default source.
        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT);
        // service start should happen on init but not on media source change
        verify(mContext).startForegroundService(any());
    }

    @Test
    public void testActiveSessionListener_IndependentBrowseUnchanged() {
        mCarMediaService.setIndependentPlaybackConfig(true, TEST_USER_ID);
        mockPlaybackStateChange(createPlaybackState(PlaybackState.STATE_PLAYING, /* actions= */ 0));

        initMediaService(MEDIA_CLASS, MEDIA_CLASS2);

        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT2);
        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_BROWSE, TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT);
        verify(mContext, times(2)).startForegroundService(any());
    }

    @Test
    public void testActiveSessionListener_DependentBrowseChanged() {
        mCarMediaService.setIndependentPlaybackConfig(false, TEST_USER_ID);
        mockPlaybackStateChange(createPlaybackState(PlaybackState.STATE_PLAYING, /* actions= */ 0));

        initMediaService(MEDIA_CLASS, MEDIA_CLASS2);

        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT2);
        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_BROWSE, TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT2);
        verify(mContext, times(2)).startForegroundService(any());
    }

    @Test
    public void testActiveSessionListener_StatePaused() {
        mockPlaybackStateChange(createPlaybackState(PlaybackState.STATE_PAUSED, /* actions= */ 0));

        initMediaService(MEDIA_CLASS, MEDIA_CLASS2);

        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID))
                .isEqualTo(MEDIA_COMPONENT);
        verify(mContext).startForegroundService(any());
    }

    @Test
    public void testMediaKeyEventListenerOnKeyEvent_ignoresInvalidOccupantZone() {
        when(mMockOccupantZoneService.getOccupantZoneIdForSeat(SEAT_NUMBER))
                .thenReturn(INVALID_ZONE_ID);
        mCarMediaService.init();
        mockInputServiceKeyEvents();

        sendKeyEvent(MEDIA_KEY_EVENT, DISPLAY_TYPE_IGNORED, SEAT_NUMBER);

        verifyNoMoreInteractions(mMediaSessionManager);
    }

    @Test
    public void testMediaKeyEventListenerOnKeyEvent_ignoresInvalidUser() {
        when(mMockOccupantZoneService.getUserForOccupant(OCCUPANT_ZONE_ID))
                .thenReturn(INVALID_USER_ID);
        mCarMediaService.init();
        mockInputServiceKeyEvents();

        sendKeyEvent(MEDIA_KEY_EVENT, DISPLAY_TYPE_IGNORED, SEAT_NUMBER);

        verifyNoMoreInteractions(mMediaSessionManager);
    }

    @Test
    public void testMediaKeyEventListenerOnKeyEvent_stopsAfterFirstDelivery() {
        MediaController mockController1 = createMockMediaController(/* dispatchResult== */ false);
        MediaController mockController2 = createMockMediaController(/* dispatchResult== */ true);
        MediaController mockController3 = createMockMediaController(/* dispatchResult== */ true);
        when(mMediaSessionManager.getActiveSessionsForUser(any(), eq(UserHandle.of(TEST_USER_ID))))
                .thenReturn(List.of(mockController1, mockController2, mockController3));
        mCarMediaService.init();
        mockInputServiceKeyEvents();

        sendKeyEvent(MEDIA_KEY_EVENT, DISPLAY_TYPE_IGNORED, SEAT_NUMBER);

        verify(mockController1).dispatchMediaButtonEvent(MEDIA_KEY_EVENT);
        verify(mockController2).dispatchMediaButtonEvent(MEDIA_KEY_EVENT);
        verify(mockController3, never()).dispatchMediaButtonEvent(any());
    }

    @Test
    public void onPackageReplacing_withNullBackupComponent_doesNotCrash() {
        // Arrange
        initMediaService(MEDIA_CLASS);
        mCarMediaService.setMediaSource(MEDIA_COMPONENT, MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID);
        // This serialized string will result in getLastMediaSourcesInternal returning a list
        // containing a null component, simulating the crash condition.
        String serializedSourcesWithNull = MEDIA_COMPONENT.flattenToString()
                + ",," + BACKUP_COMPONENT.flattenToString();
        when(mMockSharedPreferences.getString(
                eq("media_source_component" + MEDIA_SOURCE_MODE_PLAYBACK + "_" + TEST_USER_ID),
                anyString()))
                .thenReturn(serializedSourcesWithNull);

        // Mock package manager for the backup component to be valid
        ResolveInfo backupResolveInfo = new ResolveInfo();
        ServiceInfo backupServiceInfo = new ServiceInfo();
        backupServiceInfo.name = BACKUP_COMPONENT.getClassName();
        backupResolveInfo.serviceInfo = backupServiceInfo;
        when(mPackageManager.queryIntentServicesAsUser(
                argThat(intent -> intent.getPackage() != null && intent.getPackage().equals(
                        BACKUP_COMPONENT.getPackageName())),
                anyInt(), eq(UserHandle.of(TEST_USER_ID))))
                .thenReturn(List.of(backupResolveInfo));

        Intent intent = new Intent(Intent.ACTION_PACKAGE_REMOVED);
        intent.setData(Uri.parse("package:" + MEDIA_PACKAGE));
        intent.putExtra(Intent.EXTRA_REPLACING, true);

        // Act: This should not throw a NullPointerException
        mPackageUpdateReceiver.onReceive(mContext, intent);

        // Assert
        // The media source should be switched to the valid backup component.
        assertThat(mCarMediaService.getMediaSource(MEDIA_SOURCE_MODE_PLAYBACK, TEST_USER_ID))
                .isEqualTo(BACKUP_COMPONENT);
    }

    private void initMediaService(String... classesToResolve) {
        initializeMockPackageManager(classesToResolve);
        mockUserUnlocked(true);

        mCarMediaService.init();
    }

    private void mockUserUnlocked(boolean unlocked) {
        when(mUserManager.isUserUnlocked(any())).thenReturn(unlocked);
    }

    /** Sets {@code mPowerPolicyListener} to the power policy listener that is being registered. */
    private void mockPowerPolicyEvents() {
        ArgumentCaptor<ICarPowerPolicyListener> powerPolicyEventListenerCaptor =
                ArgumentCaptor.forClass(ICarPowerPolicyListener.class);
        verify(mMockCarPowerManagementService)
                .addPowerPolicyListener(notNull(), powerPolicyEventListenerCaptor.capture());
        mPowerPolicyListener = powerPolicyEventListenerCaptor.getValue();
    }

    /**
     * Sends the given {@code powerPolicy} to the listener stored in {@code mPowerPolicyListener}.
     */
    private void sendPowerPolicyEvent(CarPowerPolicy powerPolicy) throws Exception {
        checkState(mPowerPolicyListener != null,
                "ICarPowerPolicyListener has not been registered to CarPowerManagementService.");
        mPowerPolicyListener.onPolicyChanged(powerPolicy, powerPolicy);
    }

    /** Sets {@code mKeyEventListener} to the key event listener that is being registered. */
    private void mockInputServiceKeyEvents() {
        ArgumentCaptor<KeyEventListener> keyEventListenerCaptor =
                ArgumentCaptor.forClass(KeyEventListener.class);
        verify(mMockInputService).registerKeyEventListener(keyEventListenerCaptor.capture(),
                notNull());
        mKeyEventListener = keyEventListenerCaptor.getValue();
    }

    /** Sends the given {@code keyEvent} to the listener stored in {@code mKeyEventListener}. */
    private void sendKeyEvent(KeyEvent keyEvent, int displayType, int seat) {
        checkState(mKeyEventListener != null,
                "KeyEventListener has not been registered to CarInputService.");
        mKeyEventListener.onKeyEvent(keyEvent, displayType, seat);
    }

    /** Sets {@code mUserLifecycleListener} to the listener that is being registered. */
    private void mockUserLifecycleEvents() {
        ArgumentCaptor<UserLifecycleListener> userLifecycleListenerCaptor =
                ArgumentCaptor.forClass(UserLifecycleListener.class);
        verify(mUserService).addUserLifecycleListener(notNull(),
                userLifecycleListenerCaptor.capture());
        mUserLifecycleListener = userLifecycleListenerCaptor.getValue();
    }

    /** Sends the given {@code event} to the listener stored in {@code mUserLifecycleListener}. */
    private void sendUserLifecycleEvent(UserLifecycleEvent event) {
        checkState(mUserLifecycleListener != null,
                "UserLifeCycleListener has not been registered to CarUserService.");
        mUserLifecycleListener.onEvent(event);
    }

    private MediaController createMockMediaController(boolean dispatchResult) {
        MediaController mockController = mock(MediaController.class);
        when(mockController.dispatchMediaButtonEvent(any())).thenReturn(dispatchResult);

        return mockController;
    }

    private ICarMediaSourceListener mockMediaSourceListener() {
        ICarMediaSourceListener listener = mock(ICarMediaSourceListener.class);
        when(listener.asBinder()).thenReturn(mock(IBinder.class));
        return listener;
    }

    // This method invokes a playback state changed callback on a mock MediaController
    private void mockPlaybackStateChange(PlaybackState newState) {
        List<MediaController> controllers = new ArrayList<>();
        MediaController mockController = mock(MediaController.class);
        when(mockController.getPackageName()).thenReturn(MEDIA_PACKAGE2);
        MediaSession.Token mockSessionToken = mock(MediaSession.Token.class);
        when(mockController.getSessionToken()).thenReturn(mockSessionToken);
        when(mockSessionToken.getUid()).thenReturn(TEST_USER_ID * UserHandle.PER_USER_RANGE);
        Bundle sessionExtras = new Bundle();
        sessionExtras.putString(Car.CAR_EXTRA_BROWSE_SERVICE_FOR_SESSION, MEDIA_CLASS2);
        when(mockController.getExtras()).thenReturn(sessionExtras);

        doAnswer(invocation -> {
            MediaController.Callback callback = invocation.getArgument(0);
            callback.onPlaybackStateChanged(newState);
            return null;
        }).when(mockController).registerCallback(notNull());
        controllers.add(mockController);

        doAnswer(invocation -> {
            MediaSessionManager.OnActiveSessionsChangedListener callback =
                    invocation.getArgument(3);
            callback.onActiveSessionsChanged(controllers);
            return null;
        }).when(mMediaSessionManager).addOnActiveSessionsChangedListener(any(), any(), any(),
                any(MediaSessionManager.OnActiveSessionsChangedListener.class));
    }

    // This method sets up PackageManager queries to return mocked media components if specified
    private void initializeMockPackageManager(String... classesToResolve) {
        when(mContext.getString(R.string.config_defaultMediaSource))
                .thenReturn(MEDIA_COMPONENT.flattenToShortString());
        List<ResolveInfo> packageList = new ArrayList();
        for (String className : classesToResolve) {
            ResolveInfo info = new ResolveInfo();
            ServiceInfo serviceInfo = new ServiceInfo();
            serviceInfo.name = className;
            info.serviceInfo = serviceInfo;
            packageList.add(info);
        }
        when(mPackageManager.queryIntentServicesAsUser(any(), anyInt(), any()))
                .thenReturn(packageList);
    }

    private PlaybackState createPlaybackState(
            @PlaybackState.State int state, @PlaybackState.Actions long actions) {
        return new PlaybackState.Builder().setState(state, 0, 0).setActions(actions).build();
    }

    private void enableBackgroundAudioFeature() {
        when(mResources.getBoolean(R.bool.car_media_service_background_audio_while_driving))
                .thenReturn(true);
        when(mResources.getString(R.string.config_metadata_launchable))
                .thenReturn("androidx.car.app.launchable");
    }

    private void setupCustomMediaPackages(String... packages) throws Exception {
        Context mockPackageContext = mock(Context.class);
        Resources mockPackageResources = mock(Resources.class);
        when(mContext.createPackageContext(anyString(), anyInt())).thenReturn(mockPackageContext);
        when(mockPackageContext.getResources()).thenReturn(mockPackageResources);

        when(mResources.getString(R.string.serviceMediaConnection))
                .thenReturn("com.android.car.media");
        when(mockPackageResources.getIdentifier(
                "custom_media_packages", "array", "com.android.car.media"))
                .thenReturn(999);
        when(mockPackageResources.getStringArray(999)).thenReturn(packages);
    }

    private void mockMbsMetadata(ComponentName componentName, Bundle metadata) {
        ResolveInfo resolveInfo = new ResolveInfo();
        ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.name = componentName.getClassName();
        serviceInfo.metaData = metadata;
        resolveInfo.serviceInfo = serviceInfo;

        when(mPackageManager.queryIntentServicesAsUser(
                argThat(intent -> intent != null && componentName.equals(intent.getComponent())),
                anyInt(), any()))
                .thenReturn(List.of(resolveInfo));
    }

    private void mockLauncherActivities(String packageName, List<ResolveInfo> activities) {
        when(mPackageManager.queryIntentActivitiesAsUser(
                argThat(intent -> intent != null && packageName.equals(intent.getPackage())
                        && Intent.ACTION_MAIN.equals(intent.getAction())
                        && intent.getCategories() != null
                        && intent.getCategories().contains(Intent.CATEGORY_LAUNCHER)),
                anyInt(), any()))
                .thenReturn(activities);
    }

    @EnableFlags(FLAG_BACKGROUND_AUDIO_WHILE_DRIVING_REFACTOR)
    @Test
    public void testIsAudioMediaSource_customMediaPackage_returnsTrue() throws Exception {
        enableBackgroundAudioFeature();
        setupCustomMediaPackages("com.allowed.app/com.allowed.app.Service");
        initMediaService();

        ComponentName allowedComponent = new ComponentName(
                "com.allowed.app", "com.allowed.app.Service");
        boolean result = mCarMediaService.isAudioMediaSource(allowedComponent, TEST_USER_ID);
        assertThat(result).isTrue();
    }

    @EnableFlags(FLAG_BACKGROUND_AUDIO_WHILE_DRIVING_REFACTOR)
    @Test
    public void testIsAudioMediaSource_launchableTemplate_returnsTrue() throws Exception {
        enableBackgroundAudioFeature();
        setupCustomMediaPackages();
        initMediaService();

        ComponentName templateComponent = new ComponentName(
                "com.template.app", "com.template.app.Service");

        Bundle metadata = new Bundle();
        metadata.putBoolean("androidx.car.app.launchable", true);
        mockMbsMetadata(templateComponent, metadata);

        boolean result = mCarMediaService.isAudioMediaSource(templateComponent, TEST_USER_ID);
        assertThat(result).isTrue();
    }

    @EnableFlags(FLAG_BACKGROUND_AUDIO_WHILE_DRIVING_REFACTOR)
    @Test
    public void testIsAudioMediaSource_nonLaunchableTemplate_noLauncherActivity_returnsTrue()
            throws Exception {
        enableBackgroundAudioFeature();
        setupCustomMediaPackages();
        initMediaService();

        ComponentName noLauncherComponent = new ComponentName(
                "com.nolauncher.app", "com.nolauncher.app.Service");

        mockMbsMetadata(noLauncherComponent, null);
        mockLauncherActivities("com.nolauncher.app", List.of());

        boolean result = mCarMediaService.isAudioMediaSource(noLauncherComponent, TEST_USER_ID);
        assertThat(result).isTrue();
    }

    @EnableFlags(FLAG_BACKGROUND_AUDIO_WHILE_DRIVING_REFACTOR)
    @Test
    public void testIsAudioMediaSource_videoApp_hasLauncherActivity_returnsFalse()
            throws Exception {
        enableBackgroundAudioFeature();
        setupCustomMediaPackages();
        initMediaService();

        ComponentName videoComponent = new ComponentName(
                "com.video.app", "com.video.app.Service");

        Bundle metadata = new Bundle();
        metadata.putBoolean("androidx.car.app.launchable", false);
        mockMbsMetadata(videoComponent, metadata);

        boolean result = mCarMediaService.isAudioMediaSource(videoComponent, TEST_USER_ID);
        assertThat(result).isFalse();
    }

    @EnableFlags(FLAG_BACKGROUND_AUDIO_WHILE_DRIVING_REFACTOR)
    @Test
    public void testIsAudioMediaSource_hasLauncherActivityFallback_returnsFalse() throws Exception {
        enableBackgroundAudioFeature();
        setupCustomMediaPackages();
        initMediaService();

        ComponentName regularComponent = new ComponentName(
                "com.regular.app", "com.regular.app.Service");

        mockMbsMetadata(regularComponent, null);
        mockLauncherActivities("com.regular.app", List.of(new ResolveInfo()));

        boolean result = mCarMediaService.isAudioMediaSource(regularComponent, TEST_USER_ID);
        assertThat(result).isFalse();
    }

    @EnableFlags(FLAG_BACKGROUND_AUDIO_WHILE_DRIVING_REFACTOR)
    @Test
    public void testIsAudioMediaSource_cachesPerUser() throws Exception {
        enableBackgroundAudioFeature();
        setupCustomMediaPackages();
        initMediaService();

        ComponentName component = new ComponentName("com.user.app", "com.user.app.Service");

        Bundle metadataUser1 = new Bundle();
        metadataUser1.putBoolean("androidx.car.app.launchable", true);

        ResolveInfo resolveInfo1 = new ResolveInfo();
        ServiceInfo serviceInfo1 = new ServiceInfo();
        serviceInfo1.name = component.getClassName();
        serviceInfo1.metaData = metadataUser1;
        resolveInfo1.serviceInfo = serviceInfo1;

        when(mPackageManager.queryIntentServicesAsUser(
                argThat(intent -> intent != null && component.equals(intent.getComponent())),
                anyInt(), eq(UserHandle.of(TEST_USER_ID))))
                .thenReturn(List.of(resolveInfo1));

        Bundle metadataUser2 = new Bundle();
        metadataUser2.putBoolean("androidx.car.app.launchable", false);

        ResolveInfo resolveInfo2 = new ResolveInfo();
        ServiceInfo serviceInfo2 = new ServiceInfo();
        serviceInfo2.name = component.getClassName();
        serviceInfo2.metaData = metadataUser2;
        resolveInfo2.serviceInfo = serviceInfo2;

        when(mPackageManager.queryIntentServicesAsUser(
                argThat(intent -> intent != null && component.equals(intent.getComponent())),
                anyInt(), eq(UserHandle.of(ANOTHER_TEST_USER_ID))))
                .thenReturn(List.of(resolveInfo2));

        sendUserLifecycleEvent(new UserLifecycleEvent(
                USER_LIFECYCLE_EVENT_TYPE_VISIBLE, ANOTHER_TEST_USER_ID));

        assertThat(mCarMediaService.isAudioMediaSource(component, TEST_USER_ID)).isTrue();
        assertThat(mCarMediaService.isAudioMediaSource(component, ANOTHER_TEST_USER_ID)).isFalse();
    }

    @EnableFlags(FLAG_BACKGROUND_AUDIO_WHILE_DRIVING_REFACTOR)
    @Test
    public void testPackageUpdateReceiver_evictsAudioSourceCache() throws Exception {
        enableBackgroundAudioFeature();
        setupCustomMediaPackages();
        initMediaService();

        ComponentName component = new ComponentName("com.evict.app", "com.evict.app.Service");

        Bundle metadata = new Bundle();
        metadata.putBoolean("androidx.car.app.launchable", true);
        mockMbsMetadata(component, metadata);

        assertThat(mCarMediaService.isAudioMediaSource(component, TEST_USER_ID)).isTrue();

        metadata.putBoolean("androidx.car.app.launchable", false);
        assertThat(mCarMediaService.isAudioMediaSource(component, TEST_USER_ID)).isTrue();

        Intent intent = new Intent(Intent.ACTION_PACKAGE_REPLACED);
        intent.setData(Uri.parse("package:com.evict.app"));
        mPackageUpdateReceiver.onReceive(mContext, intent);

        assertThat(mCarMediaService.isAudioMediaSource(component, TEST_USER_ID)).isFalse();
    }

    @Test
    @EnableFlags(FLAG_INIT_USERS_PENDING_UNLOCK)
    public void testInit_systemUserLocked_doesNotInitUserUntilSystemUserUnlocked() {
        initializeMockPackageManager(MEDIA_CLASS);
        when(mUserManager.isUserUnlocked(UserHandle.SYSTEM)).thenReturn(false);
        when(mUserManager.isUserUnlocked(UserHandle.of(TEST_USER_ID))).thenReturn(true);

        mCarMediaService.init();

        // User should not be initialized yet because user 0 is locked
        verify(mContext, never()).startForegroundService(any());

        // Now user 0 is unlocked
        when(mUserManager.isUserUnlocked(UserHandle.SYSTEM)).thenReturn(true);
        sendUserLifecycleEvent(new UserLifecycleEvent(
                USER_LIFECYCLE_EVENT_TYPE_UNLOCKED, UserHandle.SYSTEM.getIdentifier()));
        flushCommonHandlerThread();

        // Now the user should be initialized
        verify(mContext).startForegroundService(any());
    }

    @Test
    @DisableFlags(FLAG_INIT_USERS_PENDING_UNLOCK)
    public void testInit_flagDisabled_initsUserWhenTargetUserUnlocked() {
        initializeMockPackageManager(MEDIA_CLASS);
        when(mUserManager.isUserUnlocked(UserHandle.SYSTEM)).thenReturn(false);
        when(mUserManager.isUserUnlocked(UserHandle.of(TEST_USER_ID))).thenReturn(true);

        mCarMediaService.init();

        // When flag is disabled, target user is initialized immediately when unlocked
        verify(mContext).startForegroundService(any());
    }

    @Test
    @EnableFlags(FLAG_INIT_USERS_PENDING_UNLOCK)
    public void testUserUnlocked_systemUserLocked_doesNotInitUserUntilSystemUserUnlocked() {
        initializeMockPackageManager(MEDIA_CLASS);
        when(mUserManager.isUserUnlocked(UserHandle.SYSTEM)).thenReturn(false);
        when(mUserManager.isUserUnlocked(UserHandle.of(ANOTHER_TEST_USER_ID))).thenReturn(false);

        mCarMediaService.init();
        sendUserLifecycleEvent(new UserLifecycleEvent(
                USER_LIFECYCLE_EVENT_TYPE_VISIBLE, ANOTHER_TEST_USER_ID));

        // Unlock ANOTHER_TEST_USER_ID while user 0 is still locked
        when(mUserManager.isUserUnlocked(UserHandle.of(ANOTHER_TEST_USER_ID))).thenReturn(true);
        sendUserLifecycleEvent(new UserLifecycleEvent(
                USER_LIFECYCLE_EVENT_TYPE_UNLOCKED, ANOTHER_TEST_USER_ID));
        flushCommonHandlerThread();

        // Should not be initialized because user 0 is still locked
        verify(mContext, never()).createContextAsUser(
                eq(UserHandle.of(ANOTHER_TEST_USER_ID)), anyInt());

        // Now user 0 is unlocked
        when(mUserManager.isUserUnlocked(UserHandle.SYSTEM)).thenReturn(true);
        sendUserLifecycleEvent(new UserLifecycleEvent(
                USER_LIFECYCLE_EVENT_TYPE_UNLOCKED, UserHandle.SYSTEM.getIdentifier()));
        flushCommonHandlerThread();

        // Now ANOTHER_TEST_USER_ID should be initialized
        verify(mContext).createContextAsUser(
                eq(UserHandle.of(ANOTHER_TEST_USER_ID)), anyInt());
    }

    @Test
    @EnableFlags(FLAG_INIT_USERS_PENDING_UNLOCK)
    public void testSystemUserUnlocked_userNotUnlocked_doesNotInitUser() {
        initializeMockPackageManager(MEDIA_CLASS);
        when(mUserManager.isUserUnlocked(UserHandle.SYSTEM)).thenReturn(false);
        when(mUserManager.isUserUnlocked(UserHandle.of(ANOTHER_TEST_USER_ID))).thenReturn(false);

        mCarMediaService.init();
        sendUserLifecycleEvent(new UserLifecycleEvent(
                USER_LIFECYCLE_EVENT_TYPE_VISIBLE, ANOTHER_TEST_USER_ID));

        // User 0 unlocks, but ANOTHER_TEST_USER_ID is still locked
        when(mUserManager.isUserUnlocked(UserHandle.SYSTEM)).thenReturn(true);
        sendUserLifecycleEvent(new UserLifecycleEvent(
                USER_LIFECYCLE_EVENT_TYPE_UNLOCKED, UserHandle.SYSTEM.getIdentifier()));
        flushCommonHandlerThread();

        // ANOTHER_TEST_USER_ID should still not be initialized
        verify(mContext, never()).createContextAsUser(
                eq(UserHandle.of(ANOTHER_TEST_USER_ID)), anyInt());

        // Now ANOTHER_TEST_USER_ID unlocks
        when(mUserManager.isUserUnlocked(UserHandle.of(ANOTHER_TEST_USER_ID))).thenReturn(true);
        sendUserLifecycleEvent(new UserLifecycleEvent(
                USER_LIFECYCLE_EVENT_TYPE_UNLOCKED, ANOTHER_TEST_USER_ID));
        flushCommonHandlerThread();

        // Now ANOTHER_TEST_USER_ID should be initialized
        verify(mContext).createContextAsUser(
                eq(UserHandle.of(ANOTHER_TEST_USER_ID)), anyInt());
    }

    private void flushCommonHandlerThread() {
        HandlerThread thread = CarServiceUtils.getCommonHandlerThread();
        try {
            CarServiceUtils.runOnLooperSync(thread.getLooper(), () -> {});
        } finally {
            try {
                CarServiceUtils.releaseCommonHandlerThread();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
