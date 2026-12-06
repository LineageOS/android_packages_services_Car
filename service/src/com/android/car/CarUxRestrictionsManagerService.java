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

package com.android.car;

import static android.car.CarOccupantZoneManager.DISPLAY_TYPE_MAIN;
import static android.car.drivingstate.CarDrivingStateEvent.DRIVING_STATE_IDLING;
import static android.car.drivingstate.CarDrivingStateEvent.DRIVING_STATE_MOVING;
import static android.car.drivingstate.CarDrivingStateEvent.DRIVING_STATE_PARKED;
import static android.car.drivingstate.CarDrivingStateEvent.DRIVING_STATE_UNKNOWN;
import static android.car.drivingstate.CarUxRestrictionsConfiguration.Builder.SpeedRange.MAX_SPEED;
import static android.car.drivingstate.CarUxRestrictionsManager.UX_RESTRICTION_MODE_BASELINE;

import static com.android.car.internal.ExcludeFromCodeCoverageGeneratedReport.DUMP_INFO;

import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

import android.annotation.FloatRange;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.TaskInfo;
import android.car.Car;
import android.car.CarOccupantZoneManager;
import android.car.CarOccupantZoneManager.OccupantZoneInfo;
import android.car.ICarOccupantZoneCallback;
import android.car.VehicleAreaType;
import android.car.builtin.os.BinderHelper;
import android.car.builtin.os.BuildHelper;
import android.car.builtin.util.Slogf;
import android.car.drivingstate.CarDrivingStateEvent;
import android.car.drivingstate.CarDrivingStateEvent.CarDrivingState;
import android.car.drivingstate.CarUxRestrictions;
import android.car.drivingstate.CarUxRestrictionsConfiguration;
import android.car.drivingstate.CarUxRestrictionsManager;
import android.car.drivingstate.ICarDrivingStateChangeListener;
import android.car.drivingstate.ICarUxRestrictionsChangeListener;
import android.car.drivingstate.ICarUxRestrictionsManager;
import android.car.feature.Flags;
import android.car.hardware.CarPropertyValue;
import android.car.hardware.property.CarPropertyEvent;
import android.car.hardware.property.ICarPropertyEventListener;
import android.car.user.CarUserManager;
import android.car.user.CarUserManager.UserLifecycleListener;
import android.car.user.UserLifecycleEventFilter;
import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.automotive.vehicle.VehicleProperty;
import android.hardware.display.DisplayManager;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Process;
import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.UserHandle;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.AtomicFile;
import android.util.JsonReader;
import android.util.JsonToken;
import android.util.JsonWriter;
import android.util.Log;
import android.util.Pair;
import android.util.SparseArray;
import android.util.proto.ProtoOutputStream;
import android.view.Display;

import com.android.car.am.CarActivityService;
import com.android.car.internal.ExcludeFromCodeCoverageGeneratedReport;
import com.android.car.internal.util.DebugUtils;
import com.android.car.internal.util.IndentingPrintWriter;
import com.android.car.internal.util.IntArray;
import com.android.car.systeminterface.SystemInterface;
import com.android.car.user.CarUserService;
import com.android.car.util.TransitionLog;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.util.Preconditions;

import org.xmlpull.v1.XmlPullParserException;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

/**
 * A service that listens to current driving state of the vehicle and maps it to the
 * appropriate UX restrictions for that driving state.
 * <p>
 * <h1>UX Restrictions Configuration</h1>
 * When this service starts, it will first try reading the configuration set through
 * {@link #saveUxRestrictionsConfigurationForNextBoot(List)}.
 * If one is not available, it will try reading the configuration saved in
 * {@code R.xml.car_ux_restrictions_map}. If XML is somehow unavailable, it will
 * fall back to a hard-coded configuration.
 * <p>
 * <h1>Multi-Display</h1>
 * Only physical displays that are available at service initialization are recognized.
 * This service does not support pluggable displays.
 */
// TODO(b/546661195): Disintegrate CarUxRestrictionsManagerService into sub-classes/delegates
// to improve modularity and maintainability.
public class CarUxRestrictionsManagerService extends ICarUxRestrictionsManager.Stub implements
        CarServiceBase {
    private static final String TAG = CarLog.tagFor(CarUxRestrictionsManagerService.class);
    private static final boolean DBG = Slogf.isLoggable(TAG, Log.DEBUG);
    private static final int MAX_TRANSITION_LOG_SIZE = 20;
    private static final int PROPERTY_UPDATE_RATE = 5; // Update rate in Hz

    // Using 8 as the initial capacity for several data structures as the number of displays
    // will most likely be below 8.
    private static final int INITIAL_DISPLAYS_SIZE = 8;

    // Limit the config file size to prevent excessive memory usage from very large
    // configuration files.
    private static final long MAX_CONFIG_FILE_SIZE_BYTES = 1024 * 1024; // 1MB

    private static final int UNKNOWN_JSON_SCHEMA_VERSION = -1;
    private static final int JSON_SCHEMA_VERSION_V1 = 1;
    private static final int JSON_SCHEMA_VERSION_V2 = 2;

    @IntDef({UNKNOWN_JSON_SCHEMA_VERSION, JSON_SCHEMA_VERSION_V1, JSON_SCHEMA_VERSION_V2})
    @Retention(RetentionPolicy.SOURCE)
    private @interface JsonSchemaVersion {}

    private static final String JSON_NAME_SCHEMA_VERSION = "schema_version";
    private static final String JSON_NAME_RESTRICTIONS = "restrictions";

    @VisibleForTesting
    static final String CONFIG_FILENAME_PRODUCTION = "ux_restrictions_prod_config.json";
    @VisibleForTesting
    static final String CONFIG_FILENAME_STAGED = "ux_restrictions_staged_config.json";

    private final Context mContext;
    private final DisplayManager mDisplayManager;
    private final CarDrivingStateService mDrivingStateService;
    private final CarPropertyService mCarPropertyService;
    private final CarOccupantZoneService mCarOccupantZoneService;
    private final boolean mEnableCarUxrePerRootTask = Flags.enableCarUxrePerRootTask();
    private final String mClassName = getClass().getSimpleName();
    private final HandlerThread mClientDispatchThread  = CarServiceUtils.acquireHandlerThread(
            mClassName);

    private final Handler mClientDispatchHandler = new Handler(mClientDispatchThread.getLooper());

    private final RemoteCallbackList<ICarUxRestrictionsChangeListener> mUxRClients =
            new RemoteCallbackList<>();

    /**
     * Metadata associated with a binder callback.
     */
    private static class RemoteCallbackListCookie {
        final int mDisplayId;
        final int mTaskId;

        RemoteCallbackListCookie(int displayId) {
            mDisplayId = displayId;
            // A taskId of -1 indicates this listener is scoped to display-level restrictions.
            mTaskId = -1;
        }

        RemoteCallbackListCookie(int displayId, int taskId) {
            mDisplayId = displayId;
            mTaskId = taskId;
        }
    }

    private final Object mLock = new Object();

    // In memory representation of Ux Restrictions config, key'ed by DisplayIdentifier
    // (occupant zone id, display type).
    @GuardedBy("mLock")
    private Map<DisplayIdentifier, CarUxRestrictionsConfiguration>
            mCarUxRestrictionsConfigsForDisplay;

    /**
     * Maps active root-task slot identifiers to their configuration and registering caller token.
     * Needed to apply per-root-task UX restrictions and check slot ownership during process death.
     */
    @GuardedBy("mLock")
    private final ArrayMap<RootTaskSlotIdentifier, RootTaskConfigEntry>
            mCarUxRestrictionsConfigsForRootTask = new ArrayMap<>();

    /**
     * Maps active caller IBinder tokens to their root-task configuration owner registrations.
     * Tracks registered slots and manages death recipients to purge configs if a process
     * terminates.
     */
    @GuardedBy("mLock")
    private final ArrayMap<IBinder, UxRestrictionsConfigOwnerRegistration>
            mConfigOwnerRegistrations = new ArrayMap<>();

    /**
     * Buffers root-task configurations registered before their target displays map to zones.
     * Needed to defer configuration activation until boot displays receive occupant zone IDs.
     */
    @GuardedBy("mLock")
    private final List<RootTaskConfigEntry> mPendingRootTaskUxRestrictionsConfigs =
            new ArrayList<>();

    // Current Ux Restrictions, key'ed by logical display id.
    @GuardedBy("mLock")
    private SparseArray<CarUxRestrictions> mCurrentUxRestrictionsForDisplay;

    /**
     * Map of active task-scoped UX restrictions, keyed by taskId.
     */
    @GuardedBy("mLock")
    private final SparseArray<CarUxRestrictions>
            mCurrentUxRestrictionsForTask = new SparseArray<>();

    /**
     * Map of currently tracked active windowing tasks, keyed by integer task ID.
     *
     * TODO(b/508258690): Consolidate redundant task list tracking across CarActivityService,
     * CarPackageManagerService, and CarUxRestrictionsManagerService.
     */
    @GuardedBy("mLock")
    private final SparseArray<TaskInfo> mTasks = new SparseArray<>();

    @GuardedBy("mLock")
    private String mRestrictionMode = UX_RESTRICTION_MODE_BASELINE;

    @GuardedBy("mLock")
    private float mCurrentMovingSpeed;

    // DisplayIdentifier for the default display.
    @GuardedBy("mLock")
    private DisplayIdentifier mDefaultDisplayIdentifier;

    // Logical display ids for all displays.
    @GuardedBy("mLock")
    private IntArray mDisplayIds = new IntArray(INITIAL_DISPLAYS_SIZE);

    // Flag to disable broadcasting UXR changes - for development purposes
    @GuardedBy("mLock")
    private boolean mUxRChangeBroadcastEnabled = true;

    // For dumpsys logging
    @GuardedBy("mLock")
    private final LinkedList<TransitionLog> mTransitionLogs = new LinkedList<>();

    /**
     * Callback registered with {@link CarUserService} to detect when users become invisible in MUMD
     * scenarios so we can cleanly evict dead root task caches.
     */
    private final UserLifecycleListener mUserLifecycleListener =
            event -> {
                if (event.getEventType() == CarUserManager.USER_LIFECYCLE_EVENT_TYPE_INVISIBLE) {
                    int userId = event.getUserId();
                    if (DBG) {
                        Slogf.d(
                                TAG,
                                "User invisible: %d. Evicting root task configurations.",
                                userId);
                    }
                    synchronized (mLock) {
                        handleUserInvisibleLocked(userId);
                    }
                }
            };

    /**
     * Callback registered with {@link CarOccupantZoneService} for getting display change
     * notifications and updating UxRs on changed displays.
     */
    private final ICarOccupantZoneCallback mOccupantZoneCallback =
            new ICarOccupantZoneCallback.Stub() {
                @Override
                public void onOccupantZoneConfigChanged(int flags) throws RemoteException {
                    // Respond to display changes.
                    if ((flags & CarOccupantZoneManager.ZONE_CONFIG_CHANGE_FLAG_DISPLAY) == 0) {
                        return;
                    }

                    if (DBG) {
                        String flagString = DebugUtils.flagsToString(
                                CarOccupantZoneManager.class, "ZONE_CONFIG_CHANGE_FLAG_", flags);
                        Slogf.d(TAG, "onOccupantZoneConfigChanged: display zone change flag=%s",
                                flagString);
                    }
                    List<OccupantZoneInfo> occupantZoneInfos =
                            mCarOccupantZoneService.getAllOccupantZones();
                    IntArray updatedDisplayIds = new IntArray(8);
                    IntArray newlyAddedDisplayIds = new IntArray(8);
                    CarUxRestrictions unrestrictedRestrictions = createUnrestrictedRestrictions();
                    synchronized (mLock) {
                        for (int i = 0; i < occupantZoneInfos.size(); i++) {
                            OccupantZoneInfo occupantZoneInfo = occupantZoneInfos.get(i);
                            int zoneId = occupantZoneInfo.zoneId;
                            int[] displayIds =
                                    mCarOccupantZoneService.getAllDisplaysForOccupantZone(
                                            zoneId);
                            for (int j = 0; j < displayIds.length; j++) {
                                int displayId = displayIds[j];
                                updatedDisplayIds.add(displayId);
                                // Populate UxR only for newly added displays.
                                if (mDisplayIds.indexOf(displayId) != -1) {
                                    continue;
                                }
                                newlyAddedDisplayIds.add(displayId);
                                if (DBG) {
                                    Slogf.d(TAG, "Populating UxR for display %d", displayId);
                                }
                                // UxR will be updated in initializeUxRestrictions below.
                                mCurrentUxRestrictionsForDisplay.put(
                                        displayId, unrestrictedRestrictions);
                            }
                        }
                        // Remove UxR for removed displays from mCurrentUxRestrictionsForDisplay.
                        for (int i = 0; i < mDisplayIds.size(); i++) {
                            int displayId = mDisplayIds.get(i);
                            if (updatedDisplayIds.indexOf(displayId) == -1) {
                                if (DBG) {
                                    Slogf.d(TAG, "Removing UxR for display %d", displayId);
                                }
                                mCurrentUxRestrictionsForDisplay.remove(displayId);
                            }
                        }

                        mDisplayIds = updatedDisplayIds;
                        if (DBG) {
                            Slogf.d(TAG, "Display ids are updated to: %s", mDisplayIds);
                        }
                    }

                    if (newlyAddedDisplayIds.size() > 0) {
                        // Initialize UxR on newly added displays.
                        initializeUxRestrictions(newlyAddedDisplayIds);
                    }
                    if (mEnableCarUxrePerRootTask) {
                        synchronized (mLock) {
                            flushPendingRootTaskConfigurationsLocked();
                        }
                    }
                }
            };

    public CarUxRestrictionsManagerService(Context context, CarDrivingStateService drvService,
            CarPropertyService propertyService, CarOccupantZoneService carOccupantZoneService) {
        mContext = context;
        mDisplayManager = mContext.getSystemService(DisplayManager.class);
        mDrivingStateService = drvService;
        mCarPropertyService = propertyService;
        mCarOccupantZoneService = carOccupantZoneService;
    }

    /**
     * Ingests root task-specific UX restriction configurations and updates active task
     * restrictions on the targeted displays.
     *
     * <p>Validates that the configurations are non-empty, explicitly scoped to root tasks,
     * target valid mapped displays, and match the caller's occupant zone. If validation fails,
     * an exception is thrown and no configuration changes are applied.
     *
     * @param configOwner caller's lifecycle binder token used to automatically evict
     *                    configurations if the caller dies.
     * @param configs List of UX restrictions configurations containing root task mappings.
     * @throws IllegalArgumentException if {@code configs} is null, empty, contains
     *                                  display-scoped configurations, or targets an unmapped
     *                                  display.
     * @throws IllegalStateException    if duplicate configurations target the same root task on
     *                                  a display.
     * @throws SecurityException        if the caller lacks required permissions or attempts to
     *                                  configure a different occupant zone.
     */
    @Override
    public void updateRootTaskUxRestrictionsConfigurations(
            @NonNull IBinder configOwner, @NonNull List<CarUxRestrictionsConfiguration> configs) {
        CarServiceUtils.assertPermission(mContext,
                Car.PERMISSION_CAR_UX_RESTRICTIONS_CONFIGURATION);
        Preconditions.checkArgument(configOwner != null, "configOwner must not be null");
        Preconditions.checkArgument(configs != null, "configs must not be null");

        if (!mEnableCarUxrePerRootTask) {
            Slogf.w(TAG, "updateRootTaskUxRestrictionsConfigurations called while flag "
                    + "enable_car_uxre_per_root_task is disabled.");
            return;
        }
        validateConfigsForRootTask(configs);

        synchronized (mLock) {
            UxRestrictionsConfigOwnerRegistration callerRegistration =
                    mConfigOwnerRegistrations.get(configOwner);
            if (callerRegistration == null) {
                callerRegistration = new UxRestrictionsConfigOwnerRegistration(configOwner);
                try {
                    configOwner.linkToDeath(callerRegistration, /* flags= */ 0);
                    mConfigOwnerRegistrations.put(configOwner, callerRegistration);
                } catch (RemoteException e) {
                    Slogf.e(TAG, "Caller token already dead", e);
                    return;
                }
            }

            // Track the unique display IDs affected by this config dispatch so we can
            // selectively reevaluate active tasks on those displays later.
            ArraySet<Integer> targetedDisplayIds = new ArraySet<>();

            for (int i = 0; i < configs.size(); i++) {
                CarUxRestrictionsConfiguration config = configs.get(i);
                int displayId = config.getInferredDisplayId();
                DisplayIdentifier displayIdentifier = resolveDisplayIdentifier(config);
                RootTaskConfigEntry entry = new RootTaskConfigEntry(config, configOwner);

                if (displayIdentifier == null) {
                    // In MUMD / multi-display setups, secondary or virtual displays may not yet
                    // be mapped to an occupant zone by CarOccupantZoneService when SystemUI
                    // initializes panels during early boot. Buffer these configurations in the
                    // pending queue; they will be promoted automatically once mapped.
                    Slogf.i(TAG, "updateRootTaskUxRestrictionsConfigurations: display %d not yet"
                            + " mapped to occupant zone; buffering config for root task %s",
                            displayId, config.getRootTaskName());
                    addOrReplacePendingConfigurationLocked(entry);
                    continue;
                }

                RootTaskSlotIdentifier rootTaskSlotIdentifier =
                        new RootTaskSlotIdentifier(displayIdentifier, config.getRootTaskName());
                mCarUxRestrictionsConfigsForRootTask.put(rootTaskSlotIdentifier, entry);
                callerRegistration.mRegisteredSlots.add(rootTaskSlotIdentifier);
                if (displayId != Display.INVALID_DISPLAY) {
                    targetedDisplayIds.add(displayId);
                }
            }

            for (int i = 0; i < targetedDisplayIds.size(); i++) {
                reevaluateActiveTasksRestrictionsLocked(targetedDisplayIds.valueAt(i));
            }
        }
    }

    /**
     * Evicts all root-task configurations registered by a config owner when its hosting process
     * terminates (e.g. SystemUI crash or RRO swap), guarding against out-of-order race conditions
     * where a newer caller token has already taken ownership of a slot.
     *
     * <p>Must be called under {@link #mLock}.
     */
    @GuardedBy("mLock")
    private void handleConfigOwnerDiedLocked(IBinder configOwner) {
        UxRestrictionsConfigOwnerRegistration registration =
                mConfigOwnerRegistrations.remove(configOwner);
        if (registration == null) {
            return;
        }
        configOwner.unlinkToDeath(registration, /* flags= */ 0);

        ArraySet<Integer> affectedZones = new ArraySet<>();
        evictRootTaskConfigurationsAndReevaluateLocked(
                (slotId, entry) -> configOwner.equals(entry.mOwner),
                entry -> configOwner.equals(entry.mOwner),
                affectedZones);
    }

    /**
     * Adds or replaces a pending root-task configuration in-place.
     *
     * <p>Must be called under {@code mLock}.
     */
    @GuardedBy("mLock")
    private void addOrReplacePendingConfigurationLocked(RootTaskConfigEntry entry) {
        int displayId = entry.mConfig.getInferredDisplayId();
        String rootTaskName = entry.mConfig.getRootTaskName();
        for (int i = 0; i < mPendingRootTaskUxRestrictionsConfigs.size(); i++) {
            RootTaskConfigEntry existing = mPendingRootTaskUxRestrictionsConfigs.get(i);
            if (existing.mConfig.getInferredDisplayId() == displayId
                    && Objects.equals(existing.mConfig.getRootTaskName(), rootTaskName)) {
                mPendingRootTaskUxRestrictionsConfigs.set(i, entry);
                return;
            }
        }
        mPendingRootTaskUxRestrictionsConfigs.add(entry);
    }

    /**
     * Promotes buffered root task configurations whose target displays have become mapped
     * to occupant zones, moving them into the active configurations map and reevaluating
     * active tasks.
     *
     * <p>Must be called under {@code mLock}.
     */
    @GuardedBy("mLock")
    private void flushPendingRootTaskConfigurationsLocked() {
        if (mPendingRootTaskUxRestrictionsConfigs.isEmpty()) {
            return;
        }

        List<RootTaskConfigEntry> stillPending = new ArrayList<>();
        ArraySet<Integer> promotedDisplayIds = new ArraySet<>();

        for (int i = 0; i < mPendingRootTaskUxRestrictionsConfigs.size(); i++) {
            RootTaskConfigEntry entry = mPendingRootTaskUxRestrictionsConfigs.get(i);
            CarUxRestrictionsConfiguration config = entry.mConfig;
            int displayId = config.getInferredDisplayId();
            DisplayIdentifier displayIdentifier = resolveDisplayIdentifier(config);

            if (displayIdentifier == null) {
                // Target display is still not mapped to an occupant zone; retain in pending queue.
                stillPending.add(entry);
                continue;
            }

            RootTaskSlotIdentifier rootTaskSlotIdentifier =
                    new RootTaskSlotIdentifier(displayIdentifier, config.getRootTaskName());
            mCarUxRestrictionsConfigsForRootTask.put(rootTaskSlotIdentifier, entry);
            UxRestrictionsConfigOwnerRegistration callerRegistration =
                    mConfigOwnerRegistrations.get(entry.mOwner);
            if (callerRegistration != null) {
                callerRegistration.mRegisteredSlots.add(rootTaskSlotIdentifier);
            }
            if (displayId != Display.INVALID_DISPLAY) {
                promotedDisplayIds.add(displayId);
            }
            Slogf.i(TAG, "flushPendingRootTaskConfigurationsLocked: promoted pending config for"
                    + " root task %s on display %d",
                    config.getRootTaskName(), displayId);
        }

        mPendingRootTaskUxRestrictionsConfigs.clear();
        mPendingRootTaskUxRestrictionsConfigs.addAll(stillPending);

        // Reevaluate active tasks on all displays that received promoted configurations.
        for (int i = 0; i < promotedDisplayIds.size(); i++) {
            reevaluateActiveTasksRestrictionsLocked(promotedDisplayIds.valueAt(i));
        }
    }

    @Override
    public void destroy() {
        if (mEnableCarUxrePerRootTask) {
            CarActivityService carActivityService = getCarActivityService();
            if (carActivityService != null) {
                carActivityService.unregisterActivityListener(mActivityListener);
            }
            synchronized (mLock) {
                mTasks.clear();
                mCurrentUxRestrictionsForTask.clear();
            }
        }
        try {
            CarServiceUtils.releaseHandlerThread(mClassName);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void init() {
        synchronized (mLock) {
            initDisplayIdsLocked();

            // If getCurrentUxRestrictions() is called before init(), null will be returned.
            mCurrentUxRestrictionsForDisplay = new SparseArray<>(8);

            // Unrestricted until driving state information is received. During boot up, we don't
            // want everything to be blocked until data is available from CarPropertyManager.
            // If we start driving and still don't get speed or gear information,
            // we have bigger problems.
            CarUxRestrictions unrestrictedRestrictions = createUnrestrictedRestrictions();
            for (int i = 0; i < mDisplayIds.size(); i++) {
                int displayId = mDisplayIds.get(i);
                mCurrentUxRestrictionsForDisplay.put(displayId, unrestrictedRestrictions);
            }

            // Load the prod config, or if there is a staged one, promote that first only if the
            // current driving state, as provided by the driving state service, is parked.
            mCarUxRestrictionsConfigsForDisplay = convertToDisplayMapLocked(loadConfig());
        }

        // Subscribe to driving state changes.
        mDrivingStateService.registerDrivingStateChangeListener(
                mICarDrivingStateChangeEventListener);
        // Subscribe to property service for speed.
        mCarPropertyService.registerListenerSafe(VehicleProperty.PERF_VEHICLE_SPEED,
                PROPERTY_UPDATE_RATE, mICarPropertyEventListener);

        IntArray displayIds;
        synchronized (mLock) {
            displayIds = IntArray.fromArray(mDisplayIds.toArray(), mDisplayIds.size());
        }
        initializeUxRestrictions(displayIds);

        // Register callback to respond to display changes and update UxRs on changed displays.
        mCarOccupantZoneService.registerCallback(mOccupantZoneCallback);

        if (mEnableCarUxrePerRootTask) {
            UserLifecycleEventFilter userEventFilter =
                    new UserLifecycleEventFilter.Builder()
                            .addEventType(CarUserManager.USER_LIFECYCLE_EVENT_TYPE_INVISIBLE)
                            .build();
            CarUserService carUserService = CarLocalServices.getService(CarUserService.class);
            if (carUserService != null) {
                carUserService.addUserLifecycleListener(userEventFilter, mUserLifecycleListener);
            } else {
                Slogf.w(TAG, "CarUserService not available during init; cannot register listener.");
            }
            CarActivityService carActivityService = getCarActivityService();
            if (carActivityService != null) {
                // Register an ActivityListener to track root task transitions for
                // per-root-task UX restrictions
                carActivityService.registerActivityListener(mActivityListener);
            }
        }
    }

    @Override
    public List<CarUxRestrictionsConfiguration> getConfigs() {
        CarServiceUtils.assertPermission(mContext,
                Car.PERMISSION_CAR_UX_RESTRICTIONS_CONFIGURATION);
        synchronized (mLock) {
            return new ArrayList<>(mCarUxRestrictionsConfigsForDisplay.values());
        }
    }

    /**
     * Loads UX restrictions configurations and returns them.
     *
     * <p>Reads config from the following sources in order:
     * <ol>
     * <li>saved config set by {@link #saveUxRestrictionsConfigurationForNextBoot(List)};
     * <li>XML resource config from {@code R.xml.car_ux_restrictions_map};
     * <li>hardcoded default config.
     * </ol>
     *
     * This method attempts to promote staged config file, which requires getting the current
     * driving state.
     */
    @VisibleForTesting
    List<CarUxRestrictionsConfiguration> loadConfig() {
        promoteStagedConfig();
        List<CarUxRestrictionsConfiguration> configs;

        // Production config, if available, is the first choice.
        File prodConfig = getFile(CONFIG_FILENAME_PRODUCTION);
        if (prodConfig.exists()) {
            logd("Attempting to read production config");
            configs = readPersistedConfig(prodConfig);
            if (configs != null) {
                return configs;
            }
        }

        // XML config is the second choice.
        logd("Attempting to read config from XML resource");
        configs = readXmlConfig();
        if (configs != null) {
            return configs;
        }

        // This should rarely happen.
        Slogf.w(TAG, "Creating default config");

        configs = new ArrayList<>();
        synchronized (mLock) {
            for (int i = 0; i < mDisplayIds.size(); i++) {
                int displayId = mDisplayIds.get(i);
                DisplayIdentifier displayIdentifier = getDisplayIdentifier(displayId);
                if (displayIdentifier == null) {
                    Slogf.e(TAG, "loadConfig: cannot map display id %d to DisplayIdentifier",
                            displayId);
                    continue;
                }
                configs.add(createDefaultConfig(displayIdentifier));
            }
        }
        return configs;
    }

    private File getFile(String filename) {
        SystemInterface systemInterface = CarLocalServices.getService(SystemInterface.class);
        return new File(systemInterface.getSystemCarDir(), filename);
    }

    @Nullable
    private List<CarUxRestrictionsConfiguration> readXmlConfig() {
        try {
            return CarUxRestrictionsConfigurationXmlParser.parse(
                    mContext, R.xml.car_ux_restrictions_map);
        } catch (IOException | XmlPullParserException e) {
            Slogf.e(TAG, "Could not read config from XML resource", e);
        }
        return null;
    }

    /**
     * Promotes the staged config to prod, by replacing the prod file. Only do this if the car is
     * parked to avoid changing the restrictions during a drive.
     */
    private void promoteStagedConfig() {
        Path stagedConfig = getFile(CONFIG_FILENAME_STAGED).toPath();

        CarDrivingStateEvent currentDrivingStateEvent =
                mDrivingStateService.getCurrentDrivingState();
        // Only promote staged config when car is parked.
        if (currentDrivingStateEvent != null
                && currentDrivingStateEvent.eventValue == DRIVING_STATE_PARKED
                && Files.exists(stagedConfig)) {

            Path prod = getFile(CONFIG_FILENAME_PRODUCTION).toPath();
            try {
                logd("Attempting to promote stage config");
                Files.move(stagedConfig, prod, REPLACE_EXISTING);
            } catch (IOException e) {
                Slogf.e(TAG, "Could not promote state config", e);
            }
        }
    }

    // Update current restrictions on the given displays by getting the current driving state and
    // speed.
    private void initializeUxRestrictions(IntArray displayIds) {
        CarDrivingStateEvent currentDrivingStateEvent =
                mDrivingStateService.getCurrentDrivingState();
        // if we don't have enough information from the CarPropertyService to compute the UX
        // restrictions, then leave the UX restrictions unchanged from what it was initialized to.
        if (currentDrivingStateEvent == null
                || currentDrivingStateEvent.eventValue == DRIVING_STATE_UNKNOWN) {
            return;
        }

        // At this point the underlying CarPropertyService has provided us enough information to
        // compute the UX restrictions that could be potentially different from the initial UX
        // restrictions.
        synchronized (mLock) {
            handleDrivingStateEventOnDisplaysLocked(currentDrivingStateEvent, displayIds);
        }
    }

    private @FloatRange(from = 0f) Optional<Float> getCurrentSpeed() {
        CarPropertyValue value = mCarPropertyService.getPropertySafe(
                VehicleProperty.PERF_VEHICLE_SPEED, VehicleAreaType.VEHICLE_AREA_TYPE_GLOBAL);
        if (value != null && value.getStatus() == CarPropertyValue.STATUS_AVAILABLE) {
            return Optional.of(Math.abs((Float) value.getValue()));
        }
        return Optional.empty();
    }

    @Override
    public void release() {
        while (mUxRClients.getRegisteredCallbackCount() > 0) {
            for (int i = mUxRClients.getRegisteredCallbackCount() - 1; i >= 0; i--) {
                ICarUxRestrictionsChangeListener client = mUxRClients.getRegisteredCallbackItem(i);
                if (client == null) {
                    continue;
                }
                mUxRClients.unregister(client);
            }
        }
        mDrivingStateService.unregisterDrivingStateChangeListener(
                mICarDrivingStateChangeEventListener);
        if (mEnableCarUxrePerRootTask) {
            CarActivityService carActivityService = getCarActivityService();
            if (carActivityService != null) {
                carActivityService.unregisterActivityListener(mActivityListener);
            }
            synchronized (mLock) {
                mTasks.clear();
                for (int i = 0; i < mConfigOwnerRegistrations.size(); i++) {
                    UxRestrictionsConfigOwnerRegistration reg =
                            mConfigOwnerRegistrations.valueAt(i);
                    reg.mOwner.unlinkToDeath(reg, /* flags= */ 0);
                }
                mConfigOwnerRegistrations.clear();
                mCarUxRestrictionsConfigsForRootTask.clear();
                mPendingRootTaskUxRestrictionsConfigs.clear();
            }
            CarUserService carUserService = CarLocalServices.getService(CarUserService.class);
            if (carUserService != null) {
                carUserService.removeUserLifecycleListener(mUserLifecycleListener);
            }
        }
    }

    /**
     * Evicts root-task UX restriction configurations associated with an occupant zone when its
     * assigned user becomes invisible.
     *
     * <p>Must be called under {@link #mLock}.
     *
     * @param userId the user ID that transitioned to invisible.
     */
    @GuardedBy("mLock")
    private void handleUserInvisibleLocked(int userId) {
        OccupantZoneInfo zoneInfo =
                mCarOccupantZoneService.getOccupantZoneForUser(UserHandle.of(userId));

        if (zoneInfo == null) {
            Slogf.w(TAG, "Invisible user %d has no mapped OccupantZone.", userId);
            return;
        }

        int targetZoneId = zoneInfo.zoneId;
        ArraySet<Integer> affectedZones = new ArraySet<>(1);
        affectedZones.add(targetZoneId);
        evictRootTaskConfigurationsAndReevaluateLocked(
                (slotId, entry) -> slotId.displayIdentifier.occupantZoneId == targetZoneId,
                entry -> entry.mConfig.getOccupantZoneId() == targetZoneId,
                affectedZones);
    }

    /**
     * Evicts active and pending root-task configurations matching the given filters and
     * reevaluates active task restrictions across all affected occupant zones.
     *
     * <p>Must be called under {@link #mLock}.
     */
    @GuardedBy("mLock")
    private void evictRootTaskConfigurationsAndReevaluateLocked(
            @NonNull BiPredicate<RootTaskSlotIdentifier, RootTaskConfigEntry> activeSlotFilter,
            @NonNull Predicate<RootTaskConfigEntry> pendingEntryFilter,
            @NonNull ArraySet<Integer> affectedZones) {
        for (int i = mCarUxRestrictionsConfigsForRootTask.size() - 1; i >= 0; i--) {
            RootTaskSlotIdentifier slotId = mCarUxRestrictionsConfigsForRootTask.keyAt(i);
            RootTaskConfigEntry entry = mCarUxRestrictionsConfigsForRootTask.valueAt(i);
            if (activeSlotFilter.test(slotId, entry)) {
                mCarUxRestrictionsConfigsForRootTask.removeAt(i);
                affectedZones.add(slotId.displayIdentifier.occupantZoneId);
            }
        }

        for (int i = mPendingRootTaskUxRestrictionsConfigs.size() - 1; i >= 0; i--) {
            RootTaskConfigEntry entry = mPendingRootTaskUxRestrictionsConfigs.get(i);
            if (pendingEntryFilter.test(entry)) {
                mPendingRootTaskUxRestrictionsConfigs.remove(i);
            }
        }

        reevaluateDisplaysForOccupantZonesLocked(affectedZones);
    }

    /**
     * Reevaluates active task restrictions across all displays mapped to the specified occupant
     * zones.
     *
     * <p>Must be called under {@link #mLock}.
     */
    @GuardedBy("mLock")
    private void reevaluateDisplaysForOccupantZonesLocked(ArraySet<Integer> zoneIds) {
        for (int i = 0; i < zoneIds.size(); i++) {
            int[] displayIds =
                    mCarOccupantZoneService.getAllDisplaysForOccupantZone(zoneIds.valueAt(i));
            if (displayIds == null) {
                continue;
            }
            for (int d = 0; d < displayIds.length; d++) {
                reevaluateActiveTasksRestrictionsLocked(displayIds[d]);
            }
        }
    }

    // Binder methods

    /**
     * Registers a {@link ICarUxRestrictionsChangeListener} to be notified for changes to the UX
     * restrictions.
     *
     * @param listener  Listener to register
     * @param displayId UX restrictions on this display will be notified.
     */
    @Override
    public void registerUxRestrictionsChangeListener(
            ICarUxRestrictionsChangeListener listener, int displayId) {
        if (listener == null) {
            Slogf.e(TAG, "registerUxRestrictionsChangeListener(): listener null");
            throw new IllegalArgumentException("Listener is null");
        }
        mUxRClients.register(listener, new RemoteCallbackListCookie(displayId));
    }

    /**
     * Unregister the given UX Restrictions listener
     *
     * @param listener client to unregister
     */
    @Override
    public void unregisterUxRestrictionsChangeListener(ICarUxRestrictionsChangeListener listener) {
        if (listener == null) {
            Slogf.e(TAG, "unregisterUxRestrictionsChangeListener(): listener null");
            throw new IllegalArgumentException("Listener is null");
        }

        mUxRClients.unregister(listener);
    }

    /**
     * Gets the current UX restrictions for a display.
     *
     * @param displayId UX restrictions on this display will be returned.
     */
    @Nullable
    @Override
    public CarUxRestrictions getCurrentUxRestrictions(int displayId) {
        CarUxRestrictions restrictions = null;
        if (DBG) {
            Slogf.d(TAG, "getCurrentUxRestrictions: display id %d", displayId);
        }
        synchronized (mLock) {
            if (mCurrentUxRestrictionsForDisplay == null) {
                Slogf.wtf(TAG, "getCurrentUxRestrictions() called before init()");
                return null;
            }

            if (isDebugBuild() && !mUxRChangeBroadcastEnabled) {
                Slogf.d(TAG, "Returning unrestricted UX Restriction due to setting");
                return createUnrestrictedRestrictions();
            }
            restrictions = mCurrentUxRestrictionsForDisplay.get(displayId);
        }

        if (restrictions == null) {
            Slogf.e(TAG, "Cannot find restrictions for displayId: %d"
                    + ". Returning full restrictions.", displayId);
            restrictions = createFullyRestrictedRestrictions();
        }
        return restrictions;
    }

    /**
     * Convenience method to retrieve restrictions for default display.
     */
    @Nullable
    public CarUxRestrictions getCurrentUxRestrictions() {
        return getCurrentUxRestrictions(Display.DEFAULT_DISPLAY);
    }

    @Override
    public boolean saveUxRestrictionsConfigurationForNextBoot(
            List<CarUxRestrictionsConfiguration> configs) {
        CarServiceUtils.assertPermission(mContext,
                Car.PERMISSION_CAR_UX_RESTRICTIONS_CONFIGURATION);

        validateConfigsForDisplay(configs);

        return persistConfig(configs, CONFIG_FILENAME_STAGED);
    }

    @Override
    @Nullable
    public List<CarUxRestrictionsConfiguration> getStagedConfigs() {
        CarServiceUtils.assertPermission(mContext,
                Car.PERMISSION_CAR_UX_RESTRICTIONS_CONFIGURATION);

        File stagedConfig = getFile(CONFIG_FILENAME_STAGED);
        if (stagedConfig.exists()) {
            logd("Attempting to read staged config");
            return readPersistedConfig(stagedConfig);
        } else {
            return null;
        }
    }

    /**
     * Sets the restriction mode to use. Restriction mode allows a different set of restrictions to
     * be applied in the same driving state. Restrictions for each mode can be configured through
     * {@link CarUxRestrictionsConfiguration}.
     *
     * <p>Defaults to {@link CarUxRestrictionsManager#UX_RESTRICTION_MODE_BASELINE}.
     *
     * @param mode the restriction mode
     * @return {@code true} if mode was successfully changed; {@code false} otherwise.
     * @see CarUxRestrictionsConfiguration.DrivingStateRestrictions
     * @see CarUxRestrictionsConfiguration.Builder
     */
    @Override
    public boolean setRestrictionMode(@NonNull String mode) {
        CarServiceUtils.assertPermission(mContext,
                Car.PERMISSION_CAR_UX_RESTRICTIONS_CONFIGURATION);
        Objects.requireNonNull(mode, "mode must not be null");

        synchronized (mLock) {
            if (mRestrictionMode.equals(mode)) {
                return true;
            }

            addTransitionLogLocked(TAG, mRestrictionMode, mode, System.currentTimeMillis(),
                    "Restriction mode");
            mRestrictionMode = mode;
            logd("Set restriction mode to: " + mode);

            handleDrivingStateEventLocked(mDrivingStateService.getCurrentDrivingState());
        }
        return true;
    }

    @Override
    @NonNull
    public String getRestrictionMode() {
        CarServiceUtils.assertPermission(mContext,
                Car.PERMISSION_CAR_UX_RESTRICTIONS_CONFIGURATION);

        synchronized (mLock) {
            return mRestrictionMode;
        }
    }

    /**
     * Returns all supported restriction modes
     */
    @NonNull
    public List<String> getSupportedRestrictionModes() {
        Set<String> modes = new HashSet<>();
        Collection<CarUxRestrictionsConfiguration> configs;
        synchronized (mLock) {
            configs = mCarUxRestrictionsConfigsForDisplay.values();
        }

        for (CarUxRestrictionsConfiguration config : configs) {
            modes.addAll(config.getSupportedRestrictionModes());
        }

        return new ArrayList<>(modes);
    }

    /**
     * Writes configuration into the specified file.
     *
     * IO access on file is not thread safe. Caller should ensure threading protection. Note that
     * the configuration cannot exceed 1 MB.
     */
    private boolean persistConfig(List<CarUxRestrictionsConfiguration> configs, String filename) {
        File file = getFile(filename);
        AtomicFile stagedFile = new AtomicFile(file);

        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            try (JsonWriter jsonWriter = new JsonWriter(
                    new OutputStreamWriter(baos, StandardCharsets.UTF_8))) {
                writeJson(jsonWriter, configs);
                jsonWriter.flush();
            }

            byte[] data = baos.toByteArray();
            if (data.length > MAX_CONFIG_FILE_SIZE_BYTES) {
                Slogf.e(TAG, "Configuration size %d exceeds limit %d", data.length,
                        MAX_CONFIG_FILE_SIZE_BYTES);
                return false;
            }

            FileOutputStream fos = null;
            try {
                fos = stagedFile.startWrite();
                fos.write(data);
                stagedFile.finishWrite(fos);
            } catch (IOException e) {
                Slogf.e(TAG, "Could not write to file", e);
                if (fos != null) {
                    stagedFile.failWrite(fos);
                }
                return false;
            }
        } catch (IOException e) {
            Slogf.e(TAG, "Could not persist config", e);
            return false;
        }
        return true;
    }

    @VisibleForTesting
    void writeJson(JsonWriter jsonWriter, List<CarUxRestrictionsConfiguration> configs)
            throws IOException {
        jsonWriter.beginObject();
        jsonWriter.name(JSON_NAME_SCHEMA_VERSION).value(JSON_SCHEMA_VERSION_V2);
        jsonWriter.name(JSON_NAME_RESTRICTIONS);
        jsonWriter.beginArray();
        for (int i = 0; i < configs.size(); i++) {
            CarUxRestrictionsConfiguration config = configs.get(i);
            config.writeJson(jsonWriter);
        }
        jsonWriter.endArray();
        jsonWriter.endObject();
    }

    @Nullable
    private List<CarUxRestrictionsConfiguration> readPersistedConfig(File file) {
        if (!file.exists()) {
            Slogf.e(TAG, "Could not find config file: " + file.getName());
            return null;
        }

        // Take one pass at the file to check the version and then a second pass to read the
        // contents. We could assess the version and read in one pass, but we're preferring
        // clarity over complexity here.
        int schemaVersion = readFileSchemaVersion(file);

        AtomicFile configFile = new AtomicFile(file);
        try (JsonReader reader = new JsonReader(
                new InputStreamReader(configFile.openRead(), StandardCharsets.UTF_8))) {
            List<CarUxRestrictionsConfiguration> configs = new ArrayList<>();
            switch (schemaVersion) {
                case JSON_SCHEMA_VERSION_V1 -> readV1Json(reader, configs);
                case JSON_SCHEMA_VERSION_V2 -> readV2Json(reader, configs);
                default -> Slogf.e(TAG, "Unable to parse schema for version " + schemaVersion);
            }

            return configs;
        } catch (IOException e) {
            Slogf.e(TAG, "Could not read persisted config file " + file.getName(), e);
        }
        return null;
    }

    private void readV1Json(JsonReader reader,
            List<CarUxRestrictionsConfiguration> configs) throws IOException {
        readRestrictionsArray(reader, configs, JSON_SCHEMA_VERSION_V1);
    }

    private void readV2Json(JsonReader reader,
            List<CarUxRestrictionsConfiguration> configs) throws IOException {
        reader.beginObject();
        while (reader.hasNext()) {
            String name = reader.nextName();
            switch (name) {
                case JSON_NAME_RESTRICTIONS ->
                        readRestrictionsArray(reader, configs, JSON_SCHEMA_VERSION_V2);
                default -> reader.skipValue();
            }
        }
        reader.endObject();
    }

    private int readFileSchemaVersion(File file) {
        AtomicFile configFile = new AtomicFile(file);
        try (JsonReader reader = new JsonReader(
                new InputStreamReader(configFile.openRead(), StandardCharsets.UTF_8))) {
            if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                // only schema V1 beings with an array - no need to keep reading
                reader.close();
                return JSON_SCHEMA_VERSION_V1;
            } else {
                reader.beginObject();
                while (reader.hasNext()) {
                    String name = reader.nextName();
                    switch (name) {
                        case JSON_NAME_SCHEMA_VERSION -> {
                            int schemaVersion = reader.nextInt();
                            // got the version, no need to continue reading
                            reader.close();
                            return schemaVersion;
                        }
                        default -> reader.skipValue();
                    }
                }
                reader.endObject();
            }
        } catch (IOException e) {
            Slogf.e(TAG, "Could not read persisted config file " + file.getName(), e);
        }
        return UNKNOWN_JSON_SCHEMA_VERSION;
    }

    private void readRestrictionsArray(JsonReader reader,
            List<CarUxRestrictionsConfiguration> configs, @JsonSchemaVersion int schemaVersion)
            throws IOException {
        reader.beginArray();
        while (reader.hasNext()) {
            configs.add(CarUxRestrictionsConfiguration.readJson(reader, schemaVersion));
        }
        reader.endArray();
    }

    /**
     * Enable/disable UX restrictions change broadcast blocking.
     * Setting this to true will stop broadcasts of UX restriction change to listeners.
     * This method works only on debug builds and the caller of this method needs to have the same
     * signature of the car service.
     */
    public void setUxRChangeBroadcastEnabled(boolean enable) {
        if (!isDebugBuild()) {
            Slogf.e(TAG, "Cannot set UX restriction change broadcast.");
            return;
        }
        // Check if the caller has the same signature as that of the car service.
        if (mContext.getPackageManager().checkSignatures(Process.myUid(), Binder.getCallingUid())
                != PackageManager.SIGNATURE_MATCH) {
            throw new SecurityException(
                    "Caller " + mContext.getPackageManager().getNameForUid(Binder.getCallingUid())
                            + " does not have the right signature");
        }

        synchronized (mLock) {
            if (enable) {
                // if enabling it back, send the current restrictions
                mUxRChangeBroadcastEnabled = true;
                handleDrivingStateEventLocked(
                        mDrivingStateService.getCurrentDrivingState());
            } else {
                // fake parked state, so if the system is currently restricted, the restrictions are
                // relaxed.
                handleDispatchUxRestrictionsLocked(DRIVING_STATE_PARKED, /* speed= */ 0f,
                        mDisplayIds);
                mUxRChangeBroadcastEnabled = false;
            }
        }
    }

    private boolean isDebugBuild() {
        return BuildHelper.isUserDebugBuild() || BuildHelper.isEngBuild();
    }

    @Override
    @ExcludeFromCodeCoverageGeneratedReport(reason = DUMP_INFO)
    public void dump(IndentingPrintWriter writer) {
        synchronized (mLock) {
            writer.println("*CarUxRestrictionsManagerService*");

            writer.println("UX Restrictions Clients:");
            writer.increaseIndent();
            BinderHelper.dumpRemoteCallbackList(mUxRClients, writer);
            writer.decreaseIndent();
            for (int i = 0; i < mCurrentUxRestrictionsForDisplay.size(); i++) {
                writer.printf("Display id: %d UXR: %s\n",
                        mCurrentUxRestrictionsForDisplay.keyAt(i),
                        mCurrentUxRestrictionsForDisplay.valueAt(i));
            }
            if (mEnableCarUxrePerRootTask) {
                for (int i = 0; i < mCurrentUxRestrictionsForTask.size(); i++) {
                    writer.printf("Task id: %d UXR: %s\n", mCurrentUxRestrictionsForTask.keyAt(i),
                            mCurrentUxRestrictionsForTask.valueAt(i));
                }
            }
            if (isDebugBuild()) {
                writer.println("mUxRChangeBroadcastEnabled? " + mUxRChangeBroadcastEnabled);
            }
            writer.println("UX Restriction configurations:");
            for (CarUxRestrictionsConfiguration config :
                    mCarUxRestrictionsConfigsForDisplay.values()) {
                config.dump(writer);
            }
            if (mEnableCarUxrePerRootTask) {
                for (int i = 0; i < mCarUxRestrictionsConfigsForRootTask.size(); i++) {
                    writer.printf("Root task Ux restrictions configuration %s:\n",
                            mCarUxRestrictionsConfigsForRootTask.keyAt(i));
                    writer.increaseIndent();
                    mCarUxRestrictionsConfigsForRootTask.valueAt(i).mConfig.dump(writer);
                    writer.decreaseIndent();
                }
                writer.printf("Config owner registrations count: %d\n",
                        mConfigOwnerRegistrations.size());
                writer.increaseIndent();
                for (int i = 0; i < mConfigOwnerRegistrations.size(); i++) {
                    UxRestrictionsConfigOwnerRegistration reg =
                            mConfigOwnerRegistrations.valueAt(i);
                    writer.printf("Owner %s: registered slots %s\n", reg.mOwner,
                            reg.mRegisteredSlots);
                }
                writer.decreaseIndent();
                writer.printf("Pending root task configurations count: %d\n",
                        mPendingRootTaskUxRestrictionsConfigs.size());
                writer.increaseIndent();
                for (int i = 0; i < mPendingRootTaskUxRestrictionsConfigs.size(); i++) {
                    RootTaskConfigEntry entry = mPendingRootTaskUxRestrictionsConfigs.get(i);
                    writer.printf("Pending root task config (display %d, task %s, owner %s):\n",
                            entry.mConfig.getInferredDisplayId(),
                            entry.mConfig.getRootTaskName(), entry.mOwner);
                }
                writer.decreaseIndent();
            }
            writer.println("UX Restriction change log:");
            for (TransitionLog tlog : mTransitionLogs) {
                writer.println(tlog);
            }
        }
    }

    @Override
    @ExcludeFromCodeCoverageGeneratedReport(reason = DUMP_INFO)
    public void dumpProto(ProtoOutputStream proto) {}

    /**
     * {@link CarDrivingStateEvent} listener registered with the {@link CarDrivingStateService}
     * for getting driving state change notifications.
     */
    private final ICarDrivingStateChangeListener mICarDrivingStateChangeEventListener =
            new ICarDrivingStateChangeListener.Stub() {
                @Override
                public void onDrivingStateChanged(CarDrivingStateEvent event) {
                    logd("Driving State Changed:" + event.eventValue);
                    synchronized (mLock) {
                        handleDrivingStateEventLocked(event);
                    }
                }
            };

    /**
     * Handles the driving state change events coming from the {@link CarDrivingStateService} on
     * the given displays.
     * <p>Maps the driving state to the corresponding UX Restrictions and dispatch the
     * UX Restriction change to the registered clients.
     */
    @GuardedBy("mLock")
    void handleDrivingStateEventOnDisplaysLocked(CarDrivingStateEvent event,
            IntArray displayIds) {
        if (event == null) {
            return;
        }
        int drivingState = event.eventValue;
        Optional<Float> currentSpeed = getCurrentSpeed();

        if (currentSpeed.isPresent()) {
            mCurrentMovingSpeed = currentSpeed.get();
            handleDispatchUxRestrictionsLocked(drivingState, mCurrentMovingSpeed, displayIds);
        } else if (drivingState != DRIVING_STATE_MOVING) {
            // If speed is unavailable, but the driving state is parked or unknown, it can still be
            // handled.
            logd("Speed null when driving state is: " + drivingState);
            handleDispatchUxRestrictionsLocked(drivingState, /* speed= */ 0f, displayIds);
        } else {
            // If we get here, it means the car is moving while the speed is unavailable.
            // This only happens in the case of a fault. We should take the safest route by assuming
            // the car is moving at a speed in the highest speed range.
            Slogf.e(TAG, "Unexpected:  Speed null when driving state is: " + drivingState);
            logd("Treating speed null when driving state is: " + drivingState
                    + " as in highest speed range");
            handleDispatchUxRestrictionsLocked(DRIVING_STATE_MOVING, /* speed= */ MAX_SPEED,
                    displayIds);
        }
    }

    /**
     * Handles the driving state change events coming from the {@link CarDrivingStateService} on
     * all displays.
     *
     * <p>Maps the driving state to the corresponding UX Restrictions and dispatch the
     * UX Restriction change to the registered clients.
     */
    @VisibleForTesting
    @GuardedBy("mLock")
    void handleDrivingStateEventLocked(CarDrivingStateEvent event) {
        handleDrivingStateEventOnDisplaysLocked(event, mDisplayIds);
    }

    /**
     * {@link CarPropertyEvent} listener registered with the {@link CarPropertyService} for getting
     * speed change notifications.
     */
    private final ICarPropertyEventListener mICarPropertyEventListener =
            new ICarPropertyEventListener.Stub() {
                @Override
                public void onEvent(List<CarPropertyEvent> events) throws RemoteException {
                    synchronized (mLock) {
                        for (int i = 0; i < events.size(); i++) {
                            CarPropertyEvent event = events.get(i);
                            if ((event.getEventType()
                                    == CarPropertyEvent.PROPERTY_EVENT_PROPERTY_CHANGE)
                                    && (event.getCarPropertyValue().getPropertyId()
                                    == VehicleProperty.PERF_VEHICLE_SPEED)) {
                                handleSpeedChangeLocked(
                                        Math.abs((Float) event.getCarPropertyValue().getValue()));
                            }
                        }
                    }
                }
            };

    @GuardedBy("mLock")
    private void handleSpeedChangeLocked(@FloatRange(from = 0f) float newSpeed) {
        if (newSpeed == mCurrentMovingSpeed) {
            // Ignore if speed hasn't changed
            return;
        }
        mCurrentMovingSpeed = newSpeed;
        int currentDrivingState = mDrivingStateService.getCurrentDrivingState().eventValue;
        if (currentDrivingState != DRIVING_STATE_MOVING) {
            // Ignore speed changes if the vehicle is not moving
            return;
        }
        handleDispatchUxRestrictionsLocked(currentDrivingState, mCurrentMovingSpeed, mDisplayIds);
    }

    /**
     * Handles dispatching UX restrictions changes across all restriction scopes (displays and
     * active tasks) when a vehicle driving state transition occurs.
     *
     * <p>If either scope detects a restriction change, a broadcast is triggered to all
     * registered clients.
     *
     * <p>This method also handles the special case when the car is moving but its speed
     * is unavailable in which case highest speed will be assumed.
     *
     * @param currentDrivingState driving state of the vehicle
     * @param speed               speed of the vehicle
     * @param displayIds          Ids of displays on which to evaluate display-level rules
     */
    @GuardedBy("mLock")
    private void handleDispatchUxRestrictionsLocked(@CarDrivingState int currentDrivingState,
            @FloatRange(from = 0f) float speed, IntArray displayIds) {
        Objects.requireNonNull(mCarUxRestrictionsConfigsForDisplay,
                "mCarUxRestrictionsConfigsForDisplay must be initialized");
        Objects.requireNonNull(mCurrentUxRestrictionsForDisplay,
                "mCurrentUxRestrictionsForDisplay must be initialized");

        if (isDebugBuild() && !mUxRChangeBroadcastEnabled) {
            Slogf.d(TAG, "Not dispatching UX Restriction due to setting");
            return;
        }
        // updatedDisplayUxRestrictions will collect only displays whose restrictions changed.
        SparseArray<CarUxRestrictions> updatedDisplayUxRestrictions = new SparseArray<>(
                INITIAL_DISPLAYS_SIZE);
        boolean displayUxrChanged = updateDisplayRestrictionsLocked(
                currentDrivingState, speed, displayIds, updatedDisplayUxRestrictions);

        // updatedTaskRestrictions will collect only active tasks whose restrictions changed.
        SparseArray<CarUxRestrictions> updatedTaskRestrictions = new SparseArray<>();
        boolean taskUxrChanged = updateActiveTaskRestrictionsLocked(updatedTaskRestrictions);

        // Only broadcast if at least one display or task restriction changed.
        if (displayUxrChanged || taskUxrChanged) {
            dispatchRestrictionsToClientsLocked(
                    updatedDisplayUxRestrictions, updatedTaskRestrictions);
        }
    }

    /**
     * Re-evaluates display-level UX restrictions across all specified display IDs.
     *
     * @param currentDrivingState driving state of the vehicle
     * @param speed               speed of the vehicle
     * @param displayIds          Ids of displays to evaluate
     * @param updatedDisplayUxRestrictions output map to store updated display restrictions
     * @return {@code true} if at least one display's restrictions changed.
     */
    @GuardedBy("mLock")
    private boolean updateDisplayRestrictionsLocked(@CarDrivingState int currentDrivingState,
            @FloatRange(from = 0f) float speed, IntArray displayIds,
            SparseArray<CarUxRestrictions> updatedDisplayUxRestrictions) {
        boolean displayUxrChanged = false;

        for (int i = 0; i < displayIds.size(); i++) {
            int displayId = displayIds.get(i);
            if (DBG) {
                Slogf.d(TAG,
                        "handleDispatchUxRestrictionsLocked: Recalculating UxR for display %d...",
                        displayId);
            }

            CarUxRestrictions uxRestrictions;
            // Map logical display to DisplayIdentifier to get UxR from config based on
            // DisplayIdentifier.
            DisplayIdentifier displayIdentifier = getDisplayIdentifier(displayId);
            if (displayIdentifier == null) {
                Slogf.w(TAG,
                        "handleDispatchUxRestrictionsLocked: cannot map display id %d to"
                        + " DisplayIdentifier based on which to get UxR from config,"
                        + " defaulting to fully restricted restrictions",
                        displayId);
                uxRestrictions = createFullyRestrictedRestrictions();
            } else {
                if (DBG) {
                    Slogf.d(TAG,
                            "handleDispatchUxRestrictionsLocked: mapped display id %d to"
                            + " DisplayIdentifier %s", displayId, displayIdentifier);
                }
                CarUxRestrictionsConfiguration config = mCarUxRestrictionsConfigsForDisplay.get(
                        displayIdentifier);
                if (config == null) {
                    Slogf.w(TAG,
                            "handleDispatchUxRestrictionsLocked: cannot find UxR"
                            + " DisplayIdentifier %s from config, defaulting to fully restricted"
                            + " restrictions", displayIdentifier);
                    // If UxR config is not found for a physical port, assume it's fully restricted.
                    uxRestrictions = createFullyRestrictedRestrictions();
                } else {
                    uxRestrictions = config.getUxRestrictions(
                            currentDrivingState, speed, mRestrictionMode);
                }
            }

            if (!mCurrentUxRestrictionsForDisplay.contains(displayId)) {
                // This should never happen.
                Slogf.wtf(TAG, "handleDispatchUxRestrictionsLocked: Unrecognized display %d:"
                        + " in new UxR", displayId);
                continue;
            }
            CarUxRestrictions currentUxRestrictions =
                    mCurrentUxRestrictionsForDisplay.get(displayId);
            if (DBG) {
                Slogf.d(TAG, "Display id %d\tDO old->new: %b -> %b", displayId,
                        currentUxRestrictions.isRequiresDistractionOptimization(),
                        uxRestrictions.isRequiresDistractionOptimization());
                Slogf.d(TAG, "Display id %d\tUxR old->new: 0x%x -> 0x%x", displayId,
                        currentUxRestrictions.getActiveRestrictions(),
                        uxRestrictions.getActiveRestrictions());
            }
            if (!uxRestrictions.isSameRestrictions(currentUxRestrictions)) {
                if (DBG) {
                    Slogf.d(TAG, "Updating UxR on display %d", displayId);
                }
                mCurrentUxRestrictionsForDisplay.put(displayId, uxRestrictions);
                updatedDisplayUxRestrictions.put(displayId, uxRestrictions);
                displayUxrChanged = true;
                addTransitionLogLocked(currentUxRestrictions, uxRestrictions);
            }
        }
        return displayUxrChanged;
    }

    /**
     * Re-evaluates active task-level UX restrictions upon a vehicle driving state transition.
     *
     * @param updatedTaskRestrictions output map to store updated task restrictions
     * @return {@code true} if at least one active task's restrictions changed.
     */
    @GuardedBy("mLock")
    private boolean updateActiveTaskRestrictionsLocked(
            SparseArray<CarUxRestrictions> updatedTaskRestrictions) {
        if (!mEnableCarUxrePerRootTask) {
            return false;
        }
        boolean taskUxrChanged = false;
        for (int i = 0; i < mCurrentUxRestrictionsForTask.size(); i++) {
            int taskId = mCurrentUxRestrictionsForTask.keyAt(i);
            CarUxRestrictions oldRestrictions = mCurrentUxRestrictionsForTask.valueAt(i);
            CarUxRestrictions newRestrictions = calculateUxRestrictionsForTaskLocked(taskId);
            if (!newRestrictions.isSameRestrictions(oldRestrictions)) {
                updatedTaskRestrictions.put(taskId, newRestrictions);
                mCurrentUxRestrictionsForTask.put(taskId, newRestrictions);
                taskUxrChanged = true;
            }
        }
        return taskUxrChanged;
    }

    private void dispatchRestrictionsToClientsLocked(
            SparseArray<CarUxRestrictions> updatedDisplayUxRestrictions,
            SparseArray<CarUxRestrictions> updatedTaskRestrictions) {
        logd("dispatching to clients");
        mClientDispatchHandler.post(() -> {
            int numClients = mUxRClients.beginBroadcast();
            try {
                for (int i = 0; i < numClients; i++) {
                    ICarUxRestrictionsChangeListener callback = mUxRClients.getBroadcastItem(i);
                    RemoteCallbackListCookie cookie =
                            (RemoteCallbackListCookie) mUxRClients.getBroadcastCookie(i);

                    CarUxRestrictions restrictions;
                    if (cookie.mTaskId != -1) {
                        restrictions = updatedTaskRestrictions.get(cookie.mTaskId);
                    } else {
                        restrictions = updatedDisplayUxRestrictions.get(cookie.mDisplayId);
                    }
                    // If restrictions is null, this specific task or display had no change.
                    if (restrictions == null) {
                        // Don't dispatch to displays without configurations
                        if (cookie.mTaskId != -1) {
                            Slogf.w(TAG, "Can't find UxR for task %d on display %d for dispatching",
                                    cookie.mTaskId, cookie.mDisplayId);
                        } else {
                            Slogf.w(TAG, "Can't find UxR on display %d for dispatching",
                                    cookie.mDisplayId);
                        }
                        continue;
                    }

                    if (DBG) {
                        Slogf.d(TAG, "Dispatching UxR change %s to client: task=%d display=%d",
                                restrictions, cookie.mTaskId, cookie.mDisplayId);
                    }
                    try {
                        callback.onUxRestrictionsChanged(restrictions);
                    } catch (RemoteException e) {
                        Slogf.e(TAG, "Dispatch to listener %s failed for restrictions (%s)",
                                callback, restrictions);
                    }
                }
            } finally {
                mUxRClients.finishBroadcast();
            }
        });
    }

    @GuardedBy("mLock")
    private void initDisplayIdsLocked() {
        // Populate logical display ids of all displays in all occupant zones.
        List<CarOccupantZoneManager.OccupantZoneInfo> occupantZoneInfos =
                mCarOccupantZoneService.getAllOccupantZones();
        for (int i = 0; i < occupantZoneInfos.size(); i++) {
            CarOccupantZoneManager.OccupantZoneInfo occupantZoneInfo = occupantZoneInfos.get(i);
            int zoneId = occupantZoneInfo.zoneId;
            int[] displayIds = mCarOccupantZoneService.getAllDisplaysForOccupantZone(zoneId);
            for (int j = 0; j < displayIds.length; j++) {
                int displayId = displayIds[j];
                Slogf.i(TAG, "initDisplayIdsLocked: adding display: %d", displayId);
                mDisplayIds.add(displayId);
            }
        }

        // Find the default display id by zone from driver main display.
        // This will be used when UxR config does not specify display id.
        IntArray displayIds = mCarOccupantZoneService.getAllDisplayIdsForDriver(DISPLAY_TYPE_MAIN);
        if (DBG) {
            Slogf.d(TAG, "Driver displayIds: " + Arrays.toString(displayIds.toArray()));
        }
        if (displayIds.size() > 0) {
            int driverMainDisplayId = displayIds.get(0);
            DisplayIdentifier displayIdentifier = getDisplayIdentifier(driverMainDisplayId);
            if (displayIdentifier == null) {
                Slogf.w(TAG, "initDisplayIdsLocked: cannot map driver main display id %d"
                        + " to DisplayIdentifier", driverMainDisplayId);
                displayIdentifier = new DisplayIdentifier(
                        CarOccupantZoneManager.OccupantZoneInfo.INVALID_ZONE_ID,
                        CarOccupantZoneManager.DISPLAY_TYPE_UNKNOWN);
            }
            // The first display id from the driver displays will be the default display id.
            Slogf.i(TAG, "initDisplayIdsLocked: setting default display id by zone to %s",
                    displayIdentifier);
            mDefaultDisplayIdentifier = displayIdentifier;
        } else {
            Slogf.w(TAG, "initDisplayIdsLocked: driver main display not found");
            mDefaultDisplayIdentifier = new DisplayIdentifier(
                    CarOccupantZoneManager.OccupantZoneInfo.INVALID_ZONE_ID,
                    CarOccupantZoneManager.DISPLAY_TYPE_UNKNOWN);
        }
    }

    @Nullable
    private DisplayIdentifier getDisplayIdentifier(int displayId) {
        CarOccupantZoneService.DisplayConfig displayConfig =
                mCarOccupantZoneService.findDisplayConfigForDisplayId(displayId);
        if (displayConfig == null) return null;
        DisplayIdentifier displayIdentifier = new DisplayIdentifier(
                displayConfig.occupantZoneId, displayConfig.displayType);
        return displayIdentifier;
    }

    /**
     * Resolves the {@link DisplayIdentifier} for a root-task configuration, querying
     * {@link #getDisplayIdentifier(int)} with the inferred logical display ID and falling
     * back to explicit occupant zone ID and display type if present.
     */
    @Nullable
    private DisplayIdentifier resolveDisplayIdentifier(CarUxRestrictionsConfiguration config) {
        int displayId = config.getInferredDisplayId();
        DisplayIdentifier displayIdentifier = getDisplayIdentifier(displayId);
        if (displayIdentifier == null
                && config.getOccupantZoneId() != OccupantZoneInfo.INVALID_ZONE_ID) {
            displayIdentifier = new DisplayIdentifier(
                    config.getOccupantZoneId(), config.getDisplayType());
        }
        return displayIdentifier;
    }

    @Nullable
    private DisplayIdentifier getDisplayIdentifierFromPort(int port) {
        CarOccupantZoneService.DisplayConfig displayConfig =
                mCarOccupantZoneService.findDisplayConfigForPort(port);
        if (displayConfig == null) return null;
        DisplayIdentifier displayIdentifier = new DisplayIdentifier(
                displayConfig.occupantZoneId, displayConfig.displayType);
        return displayIdentifier;
    }

    /**
     * Converts display default UX restriction configurations from boot XML into
     * {@link DisplayIdentifier} mappings.
     *
     * @param configs The list of display configurations loaded from XML or boot storage.
     * @return A map of display identifiers to their corresponding baseline configurations.
     */
    @GuardedBy("mLock")
    private Map<DisplayIdentifier, CarUxRestrictionsConfiguration> convertToDisplayMapLocked(
            List<CarUxRestrictionsConfiguration> configs) {
        validateConfigsForDisplay(configs);

        Map<DisplayIdentifier, CarUxRestrictionsConfiguration> displayConfigs =
                new ArrayMap<>();

        if (configs.size() == 1) {
            CarUxRestrictionsConfiguration config = configs.get(0);
            if (config.getPhysicalPort() == null
                    && config.getOccupantZoneId() == OccupantZoneInfo.INVALID_ZONE_ID) {
                // If no display is specified, this configuration is mapped to the driver's main
                // display. Unconfigured displays do NOT inherit this; they evaluate to fully
                // restricted restrictions.
                displayConfigs.put(mDefaultDisplayIdentifier, config);
                return displayConfigs;
            }
        }

        for (int i = 0; i < configs.size(); i++) {
            CarUxRestrictionsConfiguration config = configs.get(i);
            DisplayIdentifier displayIdentifier;
            // A display is specified either by physical port or the combination of occupant zone id
            // and display type.
            // Note: physical port and the combination of occupant zone id and display type won't
            // coexist. This has been checked when parsing the UxR config.
            if (config.getPhysicalPort() != null) {
                displayIdentifier = getDisplayIdentifierFromPort(config.getPhysicalPort());
                if (displayIdentifier != null) {
                    if (DBG) {
                        Slogf.d(TAG,
                                "convertToDisplayMapLocked: port %d is mapped to"
                                + " DisplayIdentifier %s",
                                config.getPhysicalPort(), displayIdentifier);
                    }
                } else {
                    Slogf.w(TAG,
                            "convertToDisplayMapLocked: port %d can't be mapped to"
                            + " DisplayIdentifier",
                            config.getPhysicalPort());
                    continue;
                }
            } else {
                displayIdentifier = new DisplayIdentifier(
                    config.getOccupantZoneId(), config.getDisplayType());
            }

            displayConfigs.put(displayIdentifier, config);
        }
        return displayConfigs;
    }

    /**
     * Validates that all configurations in the dispatched list are explicitly scoped to
     * root tasks before performing standard configuration check.
     *
     * @param configs The list of root task-level UX restrictions configurations to validate.
     * @throws IllegalArgumentException if {@code configs} is null, empty, contains
     *                                  display-scoped configurations, or targets an unmapped
     *                                  display.
     * @throws IllegalStateException    if duplicate configurations target the same root task on
     *                                  a display.
     * @throws SecurityException        if the caller's occupant zone does not match the target
     *                                  display.
     */
    @VisibleForTesting
    void validateConfigsForRootTask(List<CarUxRestrictionsConfiguration> configs) {
        Preconditions.checkArgument(configs != null, "configs must not be null");
        Preconditions.checkArgument(!configs.isEmpty(), "Empty configurations");

        // Ensure all configurations are root-task-scoped with non-null root task names.
        for (int i = 0; i < configs.size(); i++) {
            CarUxRestrictionsConfiguration config = configs.get(i);
            if (config == null || !config.isRootTaskScoped()) {
                throw new IllegalArgumentException(
                        "Configuration must be root-task-scoped with non-null root task name");
            }
        }

        validateCallerOccupantZoneForRootTask(configs);

        Set<Pair<Integer, String>> seenDisplayRootTaskSlots = new HashSet<>();
        for (int i = 0; i < configs.size(); i++) {
            CarUxRestrictionsConfiguration config = configs.get(i);
            int displayId = config.getInferredDisplayId();
            Pair<Integer, String> slot = Pair.create(displayId, config.getRootTaskName());
            if (!seenDisplayRootTaskSlots.add(slot)) {
                throw new IllegalStateException(
                        "Multiple configurations for root task " + config.getRootTaskName()
                        + " on display " + displayId);
            }
        }
    }

    /**
     * Validates display-scoped UX restrictions configurations for multi-display setups:
     * <p><ol>
     * <li> The configuration list is non-empty;
     * <li> All configurations are display-scoped (root-task scoped configurations are rejected);
     * <li> Each sets either display port or (occupant zone id, display type);
     * <li> Display port is unique;
     * <li> The combination of (occupant zone id, display type) is unique;
     * <li> A passenger cannot change the config for another occupant zone.
     * </ol>
     *
     * @param configs The list of display-scoped UX restrictions configurations to validate.
     * @throws IllegalArgumentException if {@code configs} is empty, contains root-task scoped
     *                                  configurations, or has missing display identifiers.
     * @throws IllegalStateException    if duplicate configurations target the same display port
     *                                  or occupant zone/display type.
     * @throws SecurityException        if a passenger attempts to configure another occupant zone.
     */
    @VisibleForTesting
    void validateConfigsForDisplay(List<CarUxRestrictionsConfiguration> configs) {
        if (configs.size() == 0) {
            throw new IllegalArgumentException("Empty configuration.");
        }

        if (mEnableCarUxrePerRootTask) {
            for (int i = 0; i < configs.size(); i++) {
                CarUxRestrictionsConfiguration config = configs.get(i);
                if (config.isRootTaskScoped()) {
                    throw new IllegalArgumentException(
                            "Root-task UX restrictions cannot be configured here; "
                            + "use updateRootTaskUxRestrictionsConfigurations");
                }
            }
        }

        if (mCarOccupantZoneService.hasPassengerZones()) {
            OccupantZoneInfo callerZone = mCarOccupantZoneService.getOccupantZoneForUser(
                    Binder.getCallingUserHandle());
            if (callerZone != null
                    && callerZone.occupantType != CarOccupantZoneManager.OCCUPANT_TYPE_DRIVER) {
                for (int i = 0; i < configs.size(); i++) {
                    CarUxRestrictionsConfiguration config = configs.get(i);
                    int configZoneId = config.getOccupantZoneId();
                    if (configZoneId != callerZone.zoneId) {
                        throw new SecurityException("Passenger from zone " + callerZone.zoneId
                                + " is not allowed to set configuration for zone "
                                + configZoneId);
                    }
                }
            } else if (callerZone == null) {
                Slogf.w(TAG, "Caller's occupant zone is unknown; skipping passenger check.");
            }
        }

        if (configs.size() == 1) {
            return;
        }

        Set<Integer> existingPorts = new ArraySet<>(configs.size());
        Set<DisplayIdentifier> existingDisplayIdentifiers = new ArraySet<>(configs.size());
        for (int i = 0; i < configs.size(); i++) {
            CarUxRestrictionsConfiguration config = configs.get(i);
            Integer port = config.getPhysicalPort();
            int occupantZoneId = config.getOccupantZoneId();
            if (port == null && occupantZoneId == OccupantZoneInfo.INVALID_ZONE_ID) {
                // Size was checked above; safe to assume there are multiple configs.
                throw new IllegalArgumentException(
                        "Input contains multiple configurations; "
                        + "each must set physical port or the combination of occupant zone id "
                        + "and display type");
            }

            if (port != null) {
                if (!existingPorts.add(port)) {
                    throw new IllegalStateException("Multiple configurations for port " + port);
                }
            } else {
                // TODO(b/241589812): Validate occupant zone.
                DisplayIdentifier displayIdentifier = new DisplayIdentifier(
                        occupantZoneId, config.getDisplayType());
                if (!existingDisplayIdentifiers.add(displayIdentifier)) {
                    throw new IllegalStateException(
                            "Multiple configurations for " + displayIdentifier);
                }
            }
        }
    }

    /**
     * Validates that a non-driver passenger caller only configures root task UX restrictions
     * targeting displays within their assigned occupant zone.
     *
     * <p>Note: Validated separately from display-scoped configurations because root task
     * configurations target logical displays rather than declaring explicit occupant zone IDs.
     *
     * @param configs The list of root task configurations to validate.
     * @throws SecurityException if a passenger attempts to configure a root task on a display
     *                           assigned to another occupant zone.
     */
    private void validateCallerOccupantZoneForRootTask(
            List<CarUxRestrictionsConfiguration> configs) {
        if (!mCarOccupantZoneService.hasPassengerZones()) {
            return;
        }
        OccupantZoneInfo callerZone = mCarOccupantZoneService.getOccupantZoneForUser(
                Binder.getCallingUserHandle());
        if (callerZone == null
                || callerZone.occupantType == CarOccupantZoneManager.OCCUPANT_TYPE_DRIVER) {
            return;
        }
        for (int i = 0; i < configs.size(); i++) {
            CarUxRestrictionsConfiguration config = configs.get(i);
            int displayId = config.getInferredDisplayId();
            DisplayIdentifier displayIdentifier = resolveDisplayIdentifier(config);
            if (displayIdentifier == null) {
                throw new SecurityException("Passenger from zone " + callerZone.zoneId
                        + " cannot configure unmapped display " + displayId);
            }
            if (displayIdentifier.occupantZoneId != callerZone.zoneId) {
                throw new SecurityException("Passenger from zone " + callerZone.zoneId
                        + " is not allowed to set configuration for zone "
                        + displayIdentifier.occupantZoneId);
            }
        }
    }

    private CarUxRestrictions createUnrestrictedRestrictions() {
        return new CarUxRestrictions.Builder(/* reqOpt= */ false,
                CarUxRestrictions.UX_RESTRICTIONS_BASELINE, SystemClock.elapsedRealtimeNanos())
                .build();
    }

    private CarUxRestrictions createFullyRestrictedRestrictions() {
        return new CarUxRestrictions.Builder(
                /*reqOpt= */ true,
                CarUxRestrictions.UX_RESTRICTIONS_FULLY_RESTRICTED,
                SystemClock.elapsedRealtimeNanos()).build();
    }

    CarUxRestrictionsConfiguration createDefaultConfig(DisplayIdentifier displayIdentifier) {
        return new CarUxRestrictionsConfiguration.Builder()
                .setOccupantZoneId(displayIdentifier.occupantZoneId)
                .setDisplayType(displayIdentifier.displayType)
                .setUxRestrictions(DRIVING_STATE_PARKED,
                        false, CarUxRestrictions.UX_RESTRICTIONS_BASELINE)
                .setUxRestrictions(DRIVING_STATE_IDLING,
                        false, CarUxRestrictions.UX_RESTRICTIONS_BASELINE)
                .setUxRestrictions(DRIVING_STATE_MOVING,
                        true, CarUxRestrictions.UX_RESTRICTIONS_FULLY_RESTRICTED)
                .setUxRestrictions(DRIVING_STATE_UNKNOWN,
                        true, CarUxRestrictions.UX_RESTRICTIONS_FULLY_RESTRICTED)
                .build();
    }

    @GuardedBy("mLock")
    private void addTransitionLogLocked(String name, String from, String to, long timestamp,
            String extra) {
        if (mTransitionLogs.size() >= MAX_TRANSITION_LOG_SIZE) {
            mTransitionLogs.remove();
        }

        TransitionLog tLog = new TransitionLog(name, from, to, timestamp, extra);
        mTransitionLogs.add(tLog);
    }

    @GuardedBy("mLock")
    private void addTransitionLogLocked(
            CarUxRestrictions oldRestrictions, CarUxRestrictions newRestrictions) {
        if (mTransitionLogs.size() >= MAX_TRANSITION_LOG_SIZE) {
            mTransitionLogs.remove();
        }
        StringBuilder extra = new StringBuilder();
        extra.append(oldRestrictions.isRequiresDistractionOptimization() ? "DO -> " : "No DO -> ");
        extra.append(newRestrictions.isRequiresDistractionOptimization() ? "DO" : "No DO");

        TransitionLog tLog = new TransitionLog(TAG,
                oldRestrictions.getActiveRestrictions(), newRestrictions.getActiveRestrictions(),
                System.currentTimeMillis(), extra.toString());
        mTransitionLogs.add(tLog);
    }

    private static void logd(String msg) {
        if (DBG) {
            Slogf.d(TAG, msg);
        }
    }

    /**
     * Registers a listener to receive UX restriction updates scoped to a specific task.
     *
     * @param listener client callback to receive restriction updates.
     * @param taskId target task identifier.
     */
    @Override
    public void registerUxRestrictionsChangeListenerForTask(
            ICarUxRestrictionsChangeListener listener, int taskId) {
        if (!mEnableCarUxrePerRootTask) {
            return;
        }
        if (listener == null) {
            Slogf.e(TAG, "registerUxRestrictionsChangeListenerForTask(): listener null");
            throw new IllegalArgumentException("Listener is null");
        }

        int displayId = getDisplayIdForTask(taskId);
        RemoteCallbackListCookie cookie = new RemoteCallbackListCookie(displayId, taskId);

        mUxRClients.register(listener, cookie);
    }

    /**
     * Retrieves current UX restrictions applicable to the specified task ID.
     *
     * @param taskId target task identifier.
     * @return current UX restrictions resolved for the task.
     */
    @Override
    public CarUxRestrictions getCurrentUxRestrictionsForTask(int taskId) {
        if (!mEnableCarUxrePerRootTask) {
            return getCurrentUxRestrictions();
        }
        synchronized (mLock) {
            CarUxRestrictions restrictions = mCurrentUxRestrictionsForTask.get(taskId);
            if (restrictions != null) {
                return restrictions;
            }
            return calculateUxRestrictionsForTaskLocked(taskId);
        }
    }

    /**
     * Resolves the UX restrictions applicable to the specified task ID on-the-fly.
     *
     * <p>Attempts to resolve restrictions targeting the task's root task container, falling back
     * to the display-scoped UX restrictions or fully restricted restrictions if unmapped.
     *
     * <p>Must be called under {@link #mLock}.
     *
     * @param taskId target task identifier.
     * @return computed UX restrictions for the task.
     */
    @GuardedBy("mLock")
    private CarUxRestrictions calculateUxRestrictionsForTaskLocked(int taskId) {
        String rootTaskName = getRootTaskName(taskId);
        int displayId = getDisplayIdForTask(taskId);

        CarUxRestrictions restrictions = null;
        if (rootTaskName != null) {
            restrictions = getRootTaskUxRestrictionsLocked(
                    displayId, rootTaskName);
        }

        if (restrictions == null) {
            CarUxRestrictions displayRestrictions =
                    mCurrentUxRestrictionsForDisplay.get(displayId);
            restrictions = displayRestrictions != null
                    ? displayRestrictions
                    : createFullyRestrictedRestrictions();
        }
        return restrictions;
    }

    /**
     * Resolves the restrictions targeting a root task container on the specified display.
     *
     * <p>Must be called under {@code mLock}.
     *
     * @param rootTaskName the name of the root task container.
     * @param displayId the display the task is on.
     * @return the resolved task-level restrictions, or {@code null} if no configuration is defined
     *         for the target root task container.
     */
    @GuardedBy("mLock")
    @Nullable
    private CarUxRestrictions getRootTaskUxRestrictionsLocked(
            int displayId, @NonNull String rootTaskName) {

        DisplayIdentifier displayIdentifier = getDisplayIdentifier(displayId);
        if (displayIdentifier == null) {
            return null;
        }

        RootTaskSlotIdentifier rootTaskSlotIdentifier =
                new RootTaskSlotIdentifier(displayIdentifier, rootTaskName);
        RootTaskConfigEntry entry =
                mCarUxRestrictionsConfigsForRootTask.get(rootTaskSlotIdentifier);
        CarUxRestrictions restrictions = null;
        if (entry != null && entry.mConfig != null) {
            restrictions = calculateUxRestrictionsLocked(entry.mConfig);
        }

        if (restrictions == null) {
            // Return null if the root task config omits rules for the current
            // driving state, so the caller falls back to display restrictions.
            return null;
        }

        return restrictions;
    }

    /**
     * Reevaluates root task-level UX restrictions configurations based on the driving state and
     * publishes the restrictions to active tasks tracking configurations if they change.
     *
     * <p>Must be called under {@code mLock}.
     *
     * @param displayId the display ID to evaluate tasks for.
     */
    @GuardedBy("mLock")
    private void reevaluateActiveTasksRestrictionsLocked(int displayId) {
        if (mDrivingStateService == null) {
            return;
        }
        CarDrivingStateEvent currentDrivingStateEvent =
                mDrivingStateService.getCurrentDrivingState();
        if (currentDrivingStateEvent == null
                || currentDrivingStateEvent.eventValue == DRIVING_STATE_UNKNOWN) {
            return;
        }
        IntArray displays = new IntArray(1);
        displays.add(displayId);
        handleDrivingStateEventOnDisplaysLocked(currentDrivingStateEvent, displays);
    }

    /**
     * Calculates the active UX restrictions for a root task configuration.
     * Returns {@code null} if the configuration does not specify rules for the current
     * driving state, allowing fallback to the display-level baseline.
     */
    @GuardedBy("mLock")
    @Nullable
    private CarUxRestrictions calculateUxRestrictionsLocked(
            CarUxRestrictionsConfiguration config) {
        int currentDrivingState = mDrivingStateService.getCurrentDrivingState().eventValue;
        if (!config.hasUxRestrictions(currentDrivingState)) {
            return null;
        }
        return config.getUxRestrictions(currentDrivingState, mCurrentMovingSpeed,
                mRestrictionMode);
    }

    /**
     * Retrieves the {@link CarActivityService} from the local service registry.
     *
     * @return the {@link CarActivityService}, or {@code null} if not registered.
     */
    @Nullable
    private CarActivityService getCarActivityService() {
        return CarLocalServices.getService(CarActivityService.class);
    }

    /**
     * Retrieves the display ID associated with the specified task ID.
     *
     * @param taskId the task identifier.
     * @return the display ID, or `Display.INVALID_DISPLAY` if the task is not tracked
     *         or has no associated display.
     */
    private int getDisplayIdForTask(int taskId) {
        CarActivityService service = getCarActivityService();
        return service != null ? service.getDisplayIdForTask(taskId) : Display.INVALID_DISPLAY;
    }

    /**
     * Retrieves the name of the root task associated with the specified task ID.
     *
     * @param taskId the task identifier.
     * @return the root task name, or {@code null} if the task is not tracked
     *         or does not belong to a root task.
     */
    @Nullable
    private String getRootTaskName(int taskId) {
        CarActivityService service = getCarActivityService();
        if (service != null) {
            String name = service.getRootTaskName(taskId);
            return name != null ? name : service.getParentRootTaskName(taskId);
        }
        return null;
    }

    private final CarActivityService.ActivityListener mActivityListener =
            new CarActivityService.ActivityListener() {
                @Override
                public void onTaskAppeared(TaskInfo taskInfo) {
                    mClientDispatchHandler.post(() ->
                            handleTaskChanged(taskInfo));
                }

                @Override
                public void onTaskInfoChanged(TaskInfo taskInfo) {
                    // TODO(b/543940737): Consider debouncing rapid task changes to coalesce
                    // transient windowing updates and avoid redundant UX restriction
                    // re-evaluations.
                    mClientDispatchHandler.post(() ->
                            handleTaskChanged(taskInfo));
                }

                @Override
                public void onTaskVanished(TaskInfo taskInfo) {
                    mClientDispatchHandler.post(() ->
                            handleTaskVanished(taskInfo));
                }
            };

    /**
     * Handles the removal of a task when it vanishes from the system.
     * Cleans up tracking caches for the specified task.
     *
     * @param taskInfo the {@link TaskInfo} of the vanished task.
     */
    private void handleTaskVanished(TaskInfo taskInfo) {
        synchronized (mLock) {
            mCurrentUxRestrictionsForTask.remove(taskInfo.taskId);
            mTasks.remove(taskInfo.taskId);
        }

        List<ICarUxRestrictionsChangeListener> vanishedTaskListeners = new ArrayList<>();
        int count = mUxRClients.beginBroadcast();
        try {
            for (int i = 0; i < count; i++) {
                RemoteCallbackListCookie cookie =
                        (RemoteCallbackListCookie) mUxRClients.getBroadcastCookie(i);
                if (cookie != null && cookie.mTaskId == taskInfo.taskId) {
                    vanishedTaskListeners.add(mUxRClients.getBroadcastItem(i));
                }
            }
        } finally {
            mUxRClients.finishBroadcast();
        }
        for (ICarUxRestrictionsChangeListener listener : vanishedTaskListeners) {
            mUxRClients.unregister(listener);
        }
    }

    /**
     * Handles the appearance or modification of a task.
     *
     * <p>Updates the internal task cache and dispatches updated UX restrictions to
     * registered listeners if computed restrictions changed.
     *
     * @param taskInfo the {@link TaskInfo} of the appeared or modified task.
     */
    private void handleTaskChanged(TaskInfo taskInfo) {
        int taskId = taskInfo.taskId;
        CarUxRestrictions newRestrictions;
        boolean uxrChanged = false;
        synchronized (mLock) {
            mTasks.put(taskId, taskInfo);
            CarUxRestrictions oldRestrictions = mCurrentUxRestrictionsForTask.get(taskId);
            newRestrictions = calculateUxRestrictionsForTaskLocked(taskId);
            if (!newRestrictions.isSameRestrictions(oldRestrictions)) {
                mCurrentUxRestrictionsForTask.put(taskId, newRestrictions);
                uxrChanged = true;
            }
        }
        if (uxrChanged) {
            // Dispatches to registered task listeners if the computed restrictions
            // (from root task configuration or display fallback) changed.
            dispatchRestrictionsToClients(taskId, newRestrictions);
        }
    }

    /**
     * Dispatches restrictions update targeting a specific task ID.
     *
     * @param taskId the task identifier.
     * @param restrictions the new restrictions to dispatch.
     */
    private void dispatchRestrictionsToClients(int taskId, CarUxRestrictions restrictions) {
        int numClients = mUxRClients.beginBroadcast();
        try {
            for (int i = 0; i < numClients; i++) {
                ICarUxRestrictionsChangeListener callback = mUxRClients.getBroadcastItem(i);
                RemoteCallbackListCookie cookie =
                        (RemoteCallbackListCookie) mUxRClients.getBroadcastCookie(i);
                if (cookie.mTaskId == taskId) {
                    if (DBG) {
                        Slogf.d(TAG, "Dispatching task-specific UxR update: task=%d "
                                + "restrictions=%s", taskId, restrictions);
                    }
                    try {
                        callback.onUxRestrictionsChanged(restrictions);
                    } catch (RemoteException e) {
                        Slogf.e(TAG, "Failed to dispatch update to task listener %d", taskId);
                    }
                }
            }
        } finally {
            mUxRClients.finishBroadcast();
        }
    }

    /**
     * Implements IBinder.DeathRecipient to monitor an active client process hosting task panels.
     * Needed to trigger automatic cache eviction and task reevaluation when the client dies.
     */
    private final class UxRestrictionsConfigOwnerRegistration implements IBinder.DeathRecipient {
        final IBinder mOwner;
        final ArraySet<RootTaskSlotIdentifier> mRegisteredSlots = new ArraySet<>();

        UxRestrictionsConfigOwnerRegistration(@NonNull IBinder owner) {
            mOwner = owner;
        }

        @Override
        public void binderDied() {
            synchronized (mLock) {
                handleConfigOwnerDiedLocked(mOwner);
            }
        }
    }

    /**
     * Associates a root-task UX restriction configuration with its registering config owner.
     * Needed to enforce slot ownership and prevent out-of-order race conditions during RRO swaps.
     */
    private static final class RootTaskConfigEntry {
        final CarUxRestrictionsConfiguration mConfig;
        final IBinder mOwner;

        RootTaskConfigEntry(CarUxRestrictionsConfiguration config, IBinder owner) {
            mConfig = config;
            mOwner = owner;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof RootTaskConfigEntry)) {
                return false;
            }
            RootTaskConfigEntry that = (RootTaskConfigEntry) o;
            return Objects.equals(mConfig, that.mConfig) && Objects.equals(mOwner, that.mOwner);
        }

        @Override
        public int hashCode() {
            return Objects.hash(mConfig, mOwner);
        }
    }

}
