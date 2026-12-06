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

package android.car.drivingstate;

import android.annotation.CallbackExecutor;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.annotation.SystemApi;
import android.annotation.UiContext;
import android.app.Activity;
import android.car.Car;
import android.car.CarManagerBase;
import android.car.builtin.content.ContextHelper;
import android.car.builtin.os.UserManagerHelper;
import android.car.feature.Flags;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Binder;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.UserManager;
import android.util.ArrayMap;
import android.util.Slog;
import android.view.Display;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.util.Preconditions;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * API to register and get the User Experience restrictions imposed based on the car's driving
 * state.
 */
public final class CarUxRestrictionsManager extends CarManagerBase {
    private static final String TAG = "CarUxRManager";
    private static final boolean DBG = false;
    private static final boolean VDBG = false;

    /**
     * Baseline restriction mode is the default UX restrictions used for driving state.
     */
    @SystemApi
    public static final String UX_RESTRICTION_MODE_BASELINE = "baseline";

    /**
     * Constant representing an invalid or unresolved root task ID.
     */
    @Hide
    @VisibleForTesting
    public static final int INVALID_TASK_ID = -1;

    private final Object mLock = new Object();

    private int mDisplayId = Display.INVALID_DISPLAY;
    private final ICarUxRestrictionsManager mUxRService;
    private final UserManager mUserManager;

    /**
     * The single listener registered via {@link #registerListener(OnUxRestrictionsChangedListener)}
     * or {@link #registerListener(OnUxRestrictionsChangedListener, int)}.
     */
    @GuardedBy("mLock")
    @Nullable
    private OnUxRestrictionsChangedListener mUxRDisplayListener;

    /**
     * The Binder callback stub corresponding to {@link #mUxRDisplayListener}.
     */
    @GuardedBy("mLock")
    @Nullable
    private CarUxRestrictionsChangeListenerToService mUxRDisplayServiceListener;

    /**
     * Map of listeners registered via {@link #registerListenerForUiContext} to their corresponding
     * Binder callback stubs ({@link CarUxRestrictionsChangeListenerToService}).
     *
     * <p>This map supports multiple simultaneous UI-context listeners. These listeners are managed
     * independently from the legacy single-listener API and must be unregistered via
     * {@link #unregisterListenerForUiContext}.
     */
    @GuardedBy("mLock")
    private final Map<OnUxRestrictionsChangedListener, CarUxRestrictionsChangeListenerToService>
            mUiContextListenerToServiceMap = new ArrayMap<>();

    @Hide
    public CarUxRestrictionsManager(@NonNull Car car, @NonNull IBinder service) {
        super(car);
        mUxRService = ICarUxRestrictionsManager.Stub.asInterface(service);
        mUserManager = getContext().getSystemService(UserManager.class);
    }

    @Override
    @SystemApi
    public void onCarDisconnected() {
        synchronized (mLock) {
            mUxRDisplayListener = null;
            mUxRDisplayServiceListener = null;
            mUiContextListenerToServiceMap.clear();
        }
    }

    /**
     * Listener Interface for clients to implement to get updated on driving state related
     * changes.
     */
    public interface OnUxRestrictionsChangedListener {
        /**
         * Called when the UX restrictions due to a car's driving state changes.
         *
         * @param restrictionInfo The new UX restriction information
         */
        void onUxRestrictionsChanged(@NonNull CarUxRestrictions restrictionInfo);
    }

    /**
     * Registers an {@link OnUxRestrictionsChangedListener} for listening to changes in the
     * UX restrictions to adhere to.
     *
     * @param listener {@link OnUxRestrictionsChangedListener}
     * @deprecated Use {@link #registerListenerForUiContext(Context, Executor,
     *             OnUxRestrictionsChangedListener)} instead.
     */
    @Deprecated
    public void registerListener(@NonNull OnUxRestrictionsChangedListener listener) {
        registerListener(listener, getDisplayId());
    }

    /**
     * @deprecated Use {@link #registerListenerForUiContext(Context,
     *             Executor, OnUxRestrictionsChangedListener)}
     *             instead.
     */
    @Hide
    @Deprecated
    public void registerListener(@NonNull OnUxRestrictionsChangedListener listener, int displayId) {
        setListener(displayId, listener);
    }

    /**
     * Registers an {@link OnUxRestrictionsChangedListener} for listening to changes in the UX
     * restrictions active for the {@link Context}'s task container.
     *
     * <p>If the provided context is an {@link android.app.Activity} context, this registers a
     * listener targeting that specific root task. If it is a non-Activity
     * {@link android.annotation.UiContext} lacking a task hierarchy, it seamlessly falls back to
     * registering for encompassing display-level restrictions.
     *
     * <p>Multiple listeners can be registered simultaneously. Each listener will be invoked on the
     * provided {@link Executor}.
     *
     * <p>Note that passing a non-UI context is invalid and will throw an
     * {@link IllegalArgumentException}.
     *
     * @param context the context to resolve the task container from.
     * @param executor the executor on which to invoke the callback.
     * @param listener {@link OnUxRestrictionsChangedListener}
     * @throws IllegalArgumentException if {@code context}, {@code executor}, or {@code listener}
     *         is null, or if {@code context} is not a UI context.
     */
    @FlaggedApi(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void registerListenerForUiContext(
            @UiContext @NonNull Context context,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OnUxRestrictionsChangedListener listener) {
        Preconditions.checkArgument(context != null, "context must not be null");
        Preconditions.checkArgument(executor != null, "executor must not be null");
        Preconditions.checkArgument(listener != null, "listener must not be null");
        if (!context.isUiContext()) {
            throw new IllegalArgumentException("Context must be a UI context");
        }
        int taskId = getTaskId(context);
        // For a UI context without an Activity, fall back to display restrictions.
        if (taskId != INVALID_TASK_ID) {
            setUiContextListenerForTask(taskId, executor, listener);
        } else {
            setUiContextListenerForDisplay(getDisplayId(context), executor, listener);
        }
    }

    /**
     * Registers a UI-context listener associated with a specific task ID.
     *
     * <p>The service will evaluate UX restrictions for this task ID (including any per-root-task
     * overrides if applicable, or falling back to display-level restrictions).
     */
    private void setUiContextListenerForTask(int taskId, @NonNull Executor executor,
            @NonNull OnUxRestrictionsChangedListener listener) {
        CarUxRestrictionsChangeListenerToService serviceListener;
        synchronized (mLock) {
            if (mUiContextListenerToServiceMap.containsKey(listener)) {
                if (DBG) {
                    Slog.d(TAG, "Listener already registered");
                }
                return;
            }
            serviceListener = new CarUxRestrictionsChangeListenerToService(executor, listener);
            mUiContextListenerToServiceMap.put(listener, serviceListener);
        }

        try {
            mUxRService.registerUxRestrictionsChangeListenerForTask(serviceListener, taskId);
        } catch (RemoteException e) {
            synchronized (mLock) {
                mUiContextListenerToServiceMap.remove(listener);
            }
            handleRemoteExceptionFromCarService(e);
        }
    }

    /**
     * Registers a UI-context listener directly scoped to a display ID.
     *
     * <p>This is used as a fallback when the UI context does not have an associated task ID
     * (e.g. a non-Activity UI context like a WindowContext).
     */
    private void setUiContextListenerForDisplay(int displayId, @NonNull Executor executor,
            @NonNull OnUxRestrictionsChangedListener listener) {
        CarUxRestrictionsChangeListenerToService serviceListener;
        synchronized (mLock) {
            if (mUiContextListenerToServiceMap.containsKey(listener)) {
                if (DBG) {
                    Slog.d(TAG, "Listener already registered");
                }
                return;
            }
            serviceListener = new CarUxRestrictionsChangeListenerToService(executor, listener);
            mUiContextListenerToServiceMap.put(listener, serviceListener);
        }

        try {
            mUxRService.registerUxRestrictionsChangeListener(serviceListener, displayId);
        } catch (RemoteException e) {
            synchronized (mLock) {
                mUiContextListenerToServiceMap.remove(listener);
            }
            handleRemoteExceptionFromCarService(e);
        }
    }

    /**
     * @deprecated Use {@link #registerListenerForUiContext(Context, Executor,
     *             OnUxRestrictionsChangedListener)} instead.
     */
    @SystemApi
    @Deprecated
    public void setListener(int displayId, @NonNull OnUxRestrictionsChangedListener listener) {
        CarUxRestrictionsChangeListenerToService serviceListener;
        synchronized (mLock) {
            if (mUxRDisplayListener != null) {
                if (DBG) {
                    Slog.d(TAG, "Listener already registered");
                }
                return;
            }
            mUxRDisplayListener = listener;
            if (mUxRDisplayServiceListener == null) {
                mUxRDisplayServiceListener = new CarUxRestrictionsChangeListenerToService(
                        getEventHandler()::post, listener);
            }
            serviceListener = mUxRDisplayServiceListener;
        }

        try {
            mUxRService.registerUxRestrictionsChangeListener(serviceListener, displayId);
        } catch (RemoteException e) {
            synchronized (mLock) {
                mUxRDisplayListener = null;
                mUxRDisplayServiceListener = null;
            }
            handleRemoteExceptionFromCarService(e);
        }
    }

    /**
     * Unregisters the {@link OnUxRestrictionsChangedListener} registered via
     * {@link #registerListener(OnUxRestrictionsChangedListener)}.
     *
     * <p>Listeners registered via {@link #registerListenerForUiContext} are not affected by this
     * method; use {@link #unregisterListenerForUiContext(OnUxRestrictionsChangedListener)}
     * to unregister those listeners.
     *
     * @deprecated Use {@link #unregisterListenerForUiContext(OnUxRestrictionsChangedListener)}
     *             to unregister a specific listener.
     */
    @Deprecated
    public void unregisterListener() {
        CarUxRestrictionsChangeListenerToService serviceListener;
        synchronized (mLock) {
            if (mUxRDisplayListener == null) {
                if (DBG) {
                    Slog.d(TAG, "Listener was not previously registered");
                }
                return;
            }
            mUxRDisplayListener = null;
            serviceListener = mUxRDisplayServiceListener;
            mUxRDisplayServiceListener = null;
        }
        try {
            if (serviceListener != null) {
                mUxRService.unregisterUxRestrictionsChangeListener(serviceListener);
            }
        } catch (RemoteException e) {
            handleRemoteExceptionFromCarService(e);
        }
    }

    /**
     * Unregisters a specific {@link OnUxRestrictionsChangedListener} previously registered with
     * {@link #registerListenerForUiContext(Context, Executor, OnUxRestrictionsChangedListener)}.
     *
     * @param listener the listener to unregister.
     * @throws IllegalArgumentException if {@code listener} is null.
     */
    @FlaggedApi(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void unregisterListenerForUiContext(@NonNull OnUxRestrictionsChangedListener listener) {
        Preconditions.checkArgument(listener != null, "listener must not be null");
        CarUxRestrictionsChangeListenerToService serviceListener;
        synchronized (mLock) {
            serviceListener = mUiContextListenerToServiceMap.remove(listener);
            if (serviceListener == null) {
                return;
            }
        }
        try {
            mUxRService.unregisterUxRestrictionsChangeListener(serviceListener);
        } catch (RemoteException e) {
            handleRemoteExceptionFromCarService(e);
        }
    }

    /**
     * Sets new {@link CarUxRestrictionsConfiguration}s for next trip.
     * <p>
     * Saving new configurations does not affect current configuration. The new configuration will
     * only be used after UX Restrictions service restarts when the vehicle is parked.
     * <p>
     * Input configurations must be one-to-one mapped to displays, namely each display must have
     * exactly one configuration.
     * See {@link CarUxRestrictionsConfiguration.Builder#setDisplayAddress(DisplayAddress)}.
     *
     * @param configs Map of display Id to UX restrictions configurations to be persisted.
     * @return {@code true} if input config was successfully saved; {@code false} otherwise.
     */
    @RequiresPermission(value = Car.PERMISSION_CAR_UX_RESTRICTIONS_CONFIGURATION)
    @SystemApi
    public boolean saveUxRestrictionsConfigurationForNextBoot(
            @NonNull List<CarUxRestrictionsConfiguration> configs) {
        try {
            return mUxRService.saveUxRestrictionsConfigurationForNextBoot(configs);
        } catch (RemoteException e) {
            return handleRemoteExceptionFromCarService(e, false);
        }
    }

    /**
     * Updates UX restrictions configurations for specific root tasks dynamically at runtime.
     *
     * <p>UX restrictions configs for root tasks are loaded externally from Scalable UI.
     *
     * <p>All configurations in {@code configs} must be root-task-scoped (i.e., contain a valid
     * root task name). Display-scoped configurations are not permitted and will be rejected.
     *
     * @param token caller's lifecycle binder token used to automatically evict configurations
     *              if the caller dies.
     * @param configs list of root-task-scoped UX restrictions configurations to apply.
     * @throws IllegalArgumentException if {@code configs} is null, empty, contains null entries,
     *                                  contains display-scoped configurations, or targets an
     *                                  unmapped display.
     * @throws IllegalStateException    if duplicate configurations target the same root task on
     *                                  a display.
     * @throws SecurityException        if the caller lacks required permissions or targets a
     *                                  different occupant zone.
     */
    @Hide
    @RequiresPermission(value = Car.PERMISSION_CAR_UX_RESTRICTIONS_CONFIGURATION)
    @FlaggedApi(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public void updateRootTaskUxRestrictionsConfigurations(
            @NonNull IBinder token, @NonNull List<CarUxRestrictionsConfiguration> configs) {
        Preconditions.checkArgument(token != null, "token must not be null");
        Preconditions.checkArgument(configs != null, "configs must not be null");

        try {
            mUxRService.updateRootTaskUxRestrictionsConfigurations(token, configs);
        } catch (RemoteException e) {
            handleRemoteExceptionFromCarService(e);
        }
    }

    /**
     * Gets the current UX restrictions ({@link CarUxRestrictions}) in place.
     *
     * @return current UX restrictions that is in effect.
     * @deprecated Use {@link #getCurrentCarUxRestrictions(Context)} instead.
     */
    @Nullable
    @Deprecated
    public CarUxRestrictions getCurrentCarUxRestrictions() {
        return getCurrentCarUxRestrictions(getDisplayId());
    }

    /**
     * @deprecated Use {@link #getCurrentCarUxRestrictions(Context)} instead.
     */
    @Nullable
    @SystemApi
    @Deprecated
    public CarUxRestrictions getCurrentCarUxRestrictions(int displayId) {
        try {
            return mUxRService.getCurrentUxRestrictions(displayId);
        } catch (RemoteException e) {
            return handleRemoteExceptionFromCarService(e, null);
        }
    }

    /**
     * Gets the current resolved UX restrictions active for the task container of the
     * provided {@link Context}.
     *
     * <p>If the provided context is an {@link android.app.Activity} context, this queries
     * restrictions targeting that specific root task. If it is a non-Activity
     * {@link android.annotation.UiContext} lacking a task hierarchy, it seamlessly falls back to
     * resolving the encompassing display-level restrictions.
     *
     * <p>Note that passing a non-UI context is invalid and will throw an
     * {@link IllegalArgumentException}.
     *
     * @param context the UI context to resolve the task container from.
     * @return the current UX restrictions in effect.
     * @throws IllegalArgumentException if {@code context} is null or not a UI context.
     */
    @Nullable
    @FlaggedApi(Flags.FLAG_ENABLE_CAR_UXRE_PER_ROOT_TASK)
    public CarUxRestrictions getCurrentCarUxRestrictions(@UiContext @NonNull Context context) {
        Preconditions.checkArgument(context != null, "context must not be null");
        if (!context.isUiContext()) {
            throw new IllegalArgumentException("Context must be a UI context");
        }
        int taskId = getTaskId(context);
        // For a UI context without an Activity, fall back to display restrictions.
        if (taskId != INVALID_TASK_ID) {
            try {
                return mUxRService.getCurrentUxRestrictionsForTask(taskId);
            } catch (RemoteException e) {
                return handleRemoteExceptionFromCarService(e, null);
            }
        }
        return getCurrentCarUxRestrictions();
    }

    /**
     * Sets restriction mode. Returns {@code true} if the operation succeeds.
     *
     * <p>The default mode is {@link #UX_RESTRICTION_MODE_BASELINE}.
     *
     * <p>If a new {@link CarUxRestrictions} is available upon mode transition, it'll
     * be immediately dispatched to listeners.
     *
     * <p>If the given mode is not configured for current driving state, it
     * will fall back to the default value.
     *
     * <p>If a configuration was set for a passenger mode before an upgrade to Android R, that
     * passenger configuration is now called "passenger".
     */
    @RequiresPermission(value = Car.PERMISSION_CAR_UX_RESTRICTIONS_CONFIGURATION)
    @SystemApi
    public boolean setRestrictionMode(@NonNull String mode) {
        Objects.requireNonNull(mode, "mode must not be null");
        try {
            return mUxRService.setRestrictionMode(mode);
        } catch (RemoteException e) {
            return handleRemoteExceptionFromCarService(e, false);
        }
    }

    /**
     * Returns the current restriction mode.
     *
     * <p>The default mode is {@link #UX_RESTRICTION_MODE_BASELINE}.
     *
     * <p>If a configuration was set for a passenger mode before an upgrade to Android R, that
     * passenger configuration is now called "passenger".
     */
    @RequiresPermission(value = Car.PERMISSION_CAR_UX_RESTRICTIONS_CONFIGURATION)
    @NonNull
    @SystemApi
    public String getRestrictionMode() {
        try {
            return mUxRService.getRestrictionMode();
        } catch (RemoteException e) {
            return handleRemoteExceptionFromCarService(e, null);
        }
    }

    /**
     * Sets a new {@link CarUxRestrictionsConfiguration} for next trip.
     * <p>
     * Saving a new configuration does not affect current configuration. The new configuration will
     * only be used after UX Restrictions service restarts when the vehicle is parked.
     *
     * @param config UX restrictions configuration to be persisted.
     * @return {@code true} if input config was successfully saved; {@code false} otherwise.
     */
    @RequiresPermission(value = Car.PERMISSION_CAR_UX_RESTRICTIONS_CONFIGURATION)
    @SystemApi
    public boolean saveUxRestrictionsConfigurationForNextBoot(
            @NonNull CarUxRestrictionsConfiguration config) {
        return saveUxRestrictionsConfigurationForNextBoot(Arrays.asList(config));
    }

    /**
     * Gets the staged configurations.
     * <p>
     * Configurations set by {@link #saveUxRestrictionsConfigurationForNextBoot(List)} do not
     * immediately affect current drive. Instead, they are staged to take effect when car service
     * boots up the next time.
     * <p>
     * This methods is only for test purpose, please do not use in production.
     *
     * @return current staged configuration, {@code null} if it's not available
     */
    @Nullable
    @RequiresPermission(value = Car.PERMISSION_CAR_UX_RESTRICTIONS_CONFIGURATION)
    @SystemApi
    public List<CarUxRestrictionsConfiguration> getStagedConfigs() {
        try {
            return mUxRService.getStagedConfigs();
        } catch (RemoteException e) {
            return handleRemoteExceptionFromCarService(e, null);
        }
    }

    /**
     * Gets the current configurations.
     *
     * @return current configurations that is in effect.
     */
    @Nullable
    @RequiresPermission(value = Car.PERMISSION_CAR_UX_RESTRICTIONS_CONFIGURATION)
    @SystemApi
    public List<CarUxRestrictionsConfiguration> getConfigs() {
        try {
            return mUxRService.getConfigs();
        } catch (RemoteException e) {
            return handleRemoteExceptionFromCarService(e, null);
        }
    }

    private int getDisplayId() {
        if (mDisplayId != Display.INVALID_DISPLAY) {
            return mDisplayId;
        }
        mDisplayId = getDisplayId(getContext());
        return mDisplayId;
    }

    private int getDisplayId(@NonNull Context context) {
        return getDisplayId(context, mUserManager);
    }

    private static int getDisplayId(@NonNull Context context, @Nullable UserManager userManager) {
        int displayId = ContextHelper.getAssociatedDisplayId(context);
        if (DBG) {
            Slog.d(TAG, "Context returns associated display ID " + displayId);
        }

        if (displayId == Display.INVALID_DISPLAY && userManager != null) {
            displayId = UserManagerHelper.getMainDisplayIdAssignedToUser(userManager);
            if (DBG) {
                Slog.d(TAG, "Display ID assigned to user is display " + displayId);
            }
        }

        if (displayId == Display.INVALID_DISPLAY) {
            displayId = Display.DEFAULT_DISPLAY;
            Slog.e(TAG, "Could not retrieve display id. Using default: " + displayId);
        }

        return displayId;
    }

    /**
     * Traverses the context wrapper chain to find the underlying {@link Activity} and returns its
     * task ID. Returns {@link #INVALID_TASK_ID} if the context is not a visual Activity.
     */
    private static int getTaskId(@NonNull Context context) {
        Context currentContext = context;
        while (currentContext instanceof ContextWrapper) {
            if (currentContext instanceof Activity) {
                return ((Activity) currentContext).getTaskId();
            }
            currentContext = ((ContextWrapper) currentContext).getBaseContext();
        }
        if (DBG) {
            Slog.d(TAG, "Context " + context.getClass().getName()
                    + " does not contain an Activity. "
                    + "Falling back to display-level UxRe registration.");
        }
        return INVALID_TASK_ID;
    }

    private static class CarUxRestrictionsChangeListenerToService extends
            ICarUxRestrictionsChangeListener.Stub {
        private final Executor mExecutor;
        private final OnUxRestrictionsChangedListener mListener;

        CarUxRestrictionsChangeListenerToService(@NonNull Executor executor,
                @NonNull OnUxRestrictionsChangedListener listener) {
            mExecutor = executor;
            mListener = listener;
        }

        @Override
        public void onUxRestrictionsChanged(@NonNull CarUxRestrictions restrictionInfo) {
            long identity = Binder.clearCallingIdentity();
            try {
                mExecutor.execute(() -> mListener.onUxRestrictionsChanged(restrictionInfo));
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }
    }
}
