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

package android.car.drivingstate;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Activity;
import android.car.Car;
import android.car.feature.Flags;
import android.car.testapi.CarUxRestrictionsController;
import android.car.testapi.FakeCar;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.RemoteException;
import android.os.UserManager;
import android.platform.test.annotations.EnableFlags;
import android.view.Display;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoJUnitRunner;
import org.mockito.junit.MockitoRule;

import java.lang.reflect.Field;
import java.util.concurrent.Executor;

@RunWith(MockitoJUnitRunner.class)
public class CarUxRestrictionsManagerUnitTest {
    @Rule public final MockitoRule rule = MockitoJUnit.rule();

    @Spy private final Context mContext = ApplicationProvider.getApplicationContext();

    @Mock private UserManager mUserManager;
    @Mock private CarUxRestrictionsManager.OnUxRestrictionsChangedListener mListener;

    private static final int TEST_TASK_ID = 42;

    private CarUxRestrictionsManager mCarUxRestrictionsManager;
    private CarUxRestrictionsController mCarUxRestrictionsController;

    @Before
    public void setUp() {
        FakeCar fakeCar = FakeCar.createFakeCar(mContext);
        Car carApi = fakeCar.getCar();

        mCarUxRestrictionsManager =
                (CarUxRestrictionsManager) carApi.getCarManager(Car.CAR_UX_RESTRICTION_SERVICE);
        mCarUxRestrictionsController = fakeCar.getCarUxRestrictionController();

        when(mContext.getSystemService(UserManager.class)).thenReturn(mUserManager);
        when(mUserManager.getMainDisplayIdAssignedToUser()).thenReturn(Display.DEFAULT_DISPLAY);
    }

    /**
     * Verifies that when no UX restrictions have been set, querying active restrictions
     * returns the default baseline restrictions.
     */
    @Test
    public void getRestrictions_noRestrictionsSet_noRestrictionsPresent() {
        assertActiveRestrictions(CarUxRestrictions.UX_RESTRICTIONS_BASELINE);
    }

    /**
     * Verifies that setting UX restrictions via the test controller updates the active restrictions
     * returned by the manager.
     */
    @Test
    public void setUxRestrictions_restrictionsRegistered() throws RemoteException {
        mCarUxRestrictionsController.setUxRestrictions(CarUxRestrictions.UX_RESTRICTIONS_NO_VIDEO);

        assertActiveRestrictions(CarUxRestrictions.UX_RESTRICTIONS_NO_VIDEO);
    }

    @Test
    public void clearUxRestrictions_restrictionsCleared() throws RemoteException {
        mCarUxRestrictionsController.setUxRestrictions(
                CarUxRestrictions.UX_RESTRICTIONS_FULLY_RESTRICTED);

        mCarUxRestrictionsController.clearUxRestrictions();

        assertActiveRestrictions(CarUxRestrictions.UX_RESTRICTIONS_BASELINE);
    }

    /**
     * Verifies that when no listener is registered with the manager, the test controller reports
     * false for isListenerRegistered.
     */
    @Test
    public void isListenerRegistered_noListenerSet_returnsFalse() {
        assertThat(mCarUxRestrictionsController.isListenerRegistered()).isFalse();
    }

    /**
     * Verifies that registering a listener with the manager causes the test controller to report
     * true for isListenerRegistered.
     */
    @Test
    public void isListenerRegistered_listenerSet_returnsTrue() {
        mCarUxRestrictionsManager.registerListener(mListener);

        assertThat(mCarUxRestrictionsController.isListenerRegistered()).isTrue();
    }

    /**
     * Verifies that when a listener is registered and UX restrictions change, the callback is
     * invoked with the updated restrictions.
     */
    @Test
    public void setUxRestrictions_listenerRegistered_listenerTriggered() throws Exception {
        mCarUxRestrictionsManager.registerListener(mListener);
        mCarUxRestrictionsController.setUxRestrictions(
                CarUxRestrictions.UX_RESTRICTIONS_NO_TEXT_MESSAGE);

        verify(mListener, timeout(2000)).onUxRestrictionsChanged(any());
    }

    /**
     * Verifies that registering a listener with a non-UI context throws an
     * {@link IllegalArgumentException}.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void registerListenerForUiContext_withNonUiContext_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException.class,
                () -> mCarUxRestrictionsManager.registerListenerForUiContext(
                        mContext, Runnable::run, mListener));
    }

    /**
     * Verifies that querying restrictions with a non-UI context throws an
     * {@link IllegalArgumentException}.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void getCurrentCarUxRestrictions_withNonUiContext_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException.class,
                () -> mCarUxRestrictionsManager.getCurrentCarUxRestrictions(mContext));
    }

    /**
     * Verifies that registering a listener with a null {@link Executor} throws an
     * {@link IllegalArgumentException}.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void registerListenerForUiContext_withNullExecutor_throwsIllegalArgumentException() {
        Context mockUiContext = mock(Context.class);
        when(mockUiContext.isUiContext()).thenReturn(true);
        assertThrows(IllegalArgumentException.class,
                () -> mCarUxRestrictionsManager.registerListenerForUiContext(
                        mockUiContext, null, mListener));
    }

    /**
     * Verifies that registering a listener with a UI context that does not contain an
     * {@link Activity} (such as a WindowContext) falls back to tracking display restrictions.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void registerListenerForUiContext_withNonActivityUiContext_fallsBackToDisplayId()
            throws Exception {
        ICarUxRestrictionsManager mockService = injectMockService();
        Context mockContext = mock(Context.class);
        when(mockContext.isUiContext()).thenReturn(true);
        when(mockContext.getSystemService(UserManager.class)).thenReturn(mUserManager);

        mCarUxRestrictionsManager.registerListenerForUiContext(
                mockContext, Runnable::run, mListener);

        verify(mockService)
                .registerUxRestrictionsChangeListener(any(), eq(Display.DEFAULT_DISPLAY));
        verify(mockService, never()).registerUxRestrictionsChangeListenerForTask(any(), anyInt());
    }
    /**
     * Verifies that calling {@link CarUxRestrictionsManager#unregisterListener()} only removes
     * the single listener registered via non-context APIs and does not affect listeners
     * registered via {@link CarUxRestrictionsManager#registerListenerForUiContext}.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void unregisterListener_nonContextApiCall_doesNotRemoveUiContextListener()
            throws Exception {
        ICarUxRestrictionsManager mockService = injectMockService();
        Context mockContext = mock(Context.class);
        when(mockContext.isUiContext()).thenReturn(true);
        when(mockContext.getSystemService(UserManager.class)).thenReturn(mUserManager);
        CarUxRestrictionsManager.OnUxRestrictionsChangedListener uiContextListener =
                mock(CarUxRestrictionsManager.OnUxRestrictionsChangedListener.class);
        CarUxRestrictionsManager.OnUxRestrictionsChangedListener displayListener =
                mock(CarUxRestrictionsManager.OnUxRestrictionsChangedListener.class);

        mCarUxRestrictionsManager.registerListenerForUiContext(
                mockContext, Runnable::run, uiContextListener);
        mCarUxRestrictionsManager.registerListener(displayListener);

        // Non-context unregister should only unregister the displayListener.
        mCarUxRestrictionsManager.unregisterListener();

        verify(mockService, times(2)).registerUxRestrictionsChangeListener(any(), anyInt());
        verify(mockService, times(1)).unregisterUxRestrictionsChangeListener(any());

        // UI-context unregister should cleanly remove the remaining uiContextListener.
        mCarUxRestrictionsManager.unregisterListenerForUiContext(uiContextListener);
        verify(mockService, times(2)).unregisterUxRestrictionsChangeListener(any());
    }


    /**
     * Verifies that querying restrictions with a UI context that does not contain an
     * {@link Activity} falls back to the display configuration.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void getCurrentCarUxRestrictions_withNonActivityUiContext_fallsBackToDisplayId()
            throws Exception {
        ICarUxRestrictionsManager mockService = injectMockService();
        Context mockContext = mock(Context.class);
        when(mockContext.isUiContext()).thenReturn(true);
        when(mockContext.getSystemService(UserManager.class)).thenReturn(mUserManager);

        mCarUxRestrictionsManager.getCurrentCarUxRestrictions(mockContext);

        verify(mockService).getCurrentUxRestrictions(eq(Display.DEFAULT_DISPLAY));
        verify(mockService, never()).getCurrentUxRestrictionsForTask(anyInt());
    }

    /**
     * Verifies that an Activity context successfully resolves its task ID to register for
     * task-scoped restrictions.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void registerListenerForUiContext_withActivityContext_registersWithTaskId()
            throws Exception {
        ICarUxRestrictionsManager mockService = injectMockService();
        Activity mockActivity = mock(Activity.class);
        when(mockActivity.getTaskId()).thenReturn(TEST_TASK_ID);
        ContextWrapper mockContext = mock(ContextWrapper.class);
        when(mockContext.isUiContext()).thenReturn(true);
        when(mockContext.getBaseContext()).thenReturn(mockActivity);

        mCarUxRestrictionsManager.registerListenerForUiContext(
                mockContext, Runnable::run, mListener);

        verify(mockService).registerUxRestrictionsChangeListenerForTask(any(), eq(TEST_TASK_ID));
        verify(mockService, never()).registerUxRestrictionsChangeListener(any(), anyInt());
    }

    /**
     * Verifies that if an Activity context resolves to an invalid task ID, registration safely
     * falls back to the display level.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void registerListenerForUiContext_withInvalidTaskId_fallsBackToDisplayId()
            throws Exception {
        ICarUxRestrictionsManager mockService = injectMockService();
        Activity mockActivity = mock(Activity.class);
        when(mockActivity.getTaskId()).thenReturn(CarUxRestrictionsManager.INVALID_TASK_ID);
        when(mockActivity.getSystemService(UserManager.class)).thenReturn(mUserManager);
        ContextWrapper mockContext = mock(ContextWrapper.class);
        when(mockContext.isUiContext()).thenReturn(true);
        when(mockContext.getBaseContext()).thenReturn(mockActivity);

        mCarUxRestrictionsManager.registerListenerForUiContext(
                mockContext, Runnable::run, mListener);

        verify(mockService)
                .registerUxRestrictionsChangeListener(any(), eq(Display.DEFAULT_DISPLAY));
        verify(mockService, never()).registerUxRestrictionsChangeListenerForTask(any(), anyInt());
    }

    /**
     * Verifies that unregistering a specific listener removes its callback from the underlying
     * service.
     */
    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void unregisterListenerForUiContext_singleListener_unregistersFromService()
            throws Exception {
        ICarUxRestrictionsManager mockService = injectMockService();
        Context mockContext = mock(Context.class);
        when(mockContext.isUiContext()).thenReturn(true);
        when(mockContext.getSystemService(UserManager.class)).thenReturn(mUserManager);

        mCarUxRestrictionsManager.registerListenerForUiContext(
                mockContext, Runnable::run, mListener);
        mCarUxRestrictionsManager.unregisterListenerForUiContext(mListener);

        verify(mockService).unregisterUxRestrictionsChangeListener(any());
    }

    private ICarUxRestrictionsManager injectMockService() throws Exception {
        ICarUxRestrictionsManager mockService = mock(ICarUxRestrictionsManager.class);
        Field field = CarUxRestrictionsManager.class.getDeclaredField("mUxRService");
        field.setAccessible(true);
        field.set(mCarUxRestrictionsManager, mockService);
        return mockService;
    }

    private void assertActiveRestrictions(int expectedRestrictions) {
        assertThat(mCarUxRestrictionsManager.getCurrentCarUxRestrictions().getActiveRestrictions())
                .isEqualTo(expectedRestrictions);
    }
}
