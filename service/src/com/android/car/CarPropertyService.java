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

import static android.car.hardware.CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_CONTINUOUS;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;

import static com.android.car.internal.ExcludeFromCodeCoverageGeneratedReport.DUMP_INFO;
import static com.android.car.internal.common.CommonConstants.EMPTY_INT_ARRAY;
import static com.android.car.internal.property.CarPropertyHelper.SYNC_OP_LIMIT_TRY_AGAIN;
import static com.android.car.internal.property.CarPropertyHelper.getPropIdAreaIdsFromCarSubscriptions;
import static com.android.car.internal.property.CarPropertyHelper.propertyIdsToString;
import static com.android.car.internal.util.DebugUtils.toAreaIdString;

import static java.util.Objects.requireNonNull;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.car.Car;
import android.car.VehiclePropertyIds;
import android.car.builtin.os.TraceHelper;
import android.car.builtin.util.Slogf;
import android.car.feature.FeatureFlags;
import android.car.feature.FeatureFlagsImpl;
import android.car.hardware.CarHvacFanDirection;
import android.car.hardware.CarPropertyConfig;
import android.car.hardware.CarPropertyValue;
import android.car.hardware.property.AreaIdConfig;
import android.car.hardware.property.CarPropertyEvent;
import android.car.hardware.property.CruiseControlType;
import android.car.hardware.property.ErrorState;
import android.car.hardware.property.EvStoppingMode;
import android.car.hardware.property.ICarProperty;
import android.car.hardware.property.ICarPropertyEventListener;
import android.car.hardware.property.WindshieldWipersSwitch;
import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.ServiceSpecificException;
import android.os.SystemClock;
import android.os.Trace;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Log;
import android.util.SparseArray;
import android.util.proto.ProtoOutputStream;

import com.android.car.hal.PropertyHalService;
import com.android.car.internal.ExcludeFromCodeCoverageGeneratedReport;
import com.android.car.internal.property.AsyncPropertyServiceRequest;
import com.android.car.internal.property.AsyncPropertyServiceRequestList;
import com.android.car.internal.property.CarPropertyConfigList;
import com.android.car.internal.property.CarPropertyErrorCodes;
import com.android.car.internal.property.CarPropertyHelper;
import com.android.car.internal.property.CarSubscription;
import com.android.car.internal.property.GetPropertyConfigListResult;
import com.android.car.internal.property.IAsyncPropertyResultCallback;
import com.android.car.internal.property.ICancellationSignal;
import com.android.car.internal.property.ISupportedValuesChangeCallback;
import com.android.car.internal.property.InputSanitizationUtils;
import com.android.car.internal.property.MinMaxSupportedPropertyValue;
import com.android.car.internal.property.PropIdAreaId;
import com.android.car.internal.property.PropertyStatusUtils;
import com.android.car.internal.property.RawPropertyValue;
import com.android.car.internal.property.SubscriptionManager;
import com.android.car.internal.util.ArrayUtils;
import com.android.car.internal.util.ImmutableSparseArray;
import com.android.car.internal.util.IndentingPrintWriter;
import com.android.car.internal.util.IntArray;
import com.android.car.internal.util.Lists;
import com.android.car.logging.HistogramFactoryInterface;
import com.android.car.logging.SystemHistogramFactory;
import com.android.car.property.CarPropertyServiceClient;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.util.Preconditions;
import com.android.modules.expresslog.Histogram;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * This class implements the binder interface for ICarProperty.aidl to make it easier to create
 * multiple managers that deal with Vehicle Properties. The property Ids in this class are IDs in
 * manager level.
 */
public class CarPropertyService extends ICarProperty.Stub
        implements CarServiceBase, PropertyHalService.PropertyHalListener {
    // The tolerance we allow for float property value comparison. This is set to a relatively
    // large value so that we avoid false negative, but may cause false positive, which is okay
    // since VHAL is supposed to check again.
    private static final float EPSILON = 0.001f;
    private static final String TAG = CarLog.tagFor(CarPropertyService.class);
    private static final boolean DBG = Slogf.isLoggable(TAG, Log.DEBUG);
    // Maximum count of sync get/set property operation allowed at once. The reason we limit this
    // is because each sync get/set property operation takes up one binder thread. If they take
    // all the binder thread, we do not have thread left for the result callback from VHAL. This
    // will cause all the pending sync operation to timeout because result cannot be delivered.
    private static final int SYNC_GET_SET_PROPERTY_OP_LIMIT = 16;
    private static final long TRACE_TAG = TraceHelper.TRACE_TAG_CAR_SERVICE;
    // A list of properties that must not set waitForPropertyUpdate to {@code true} for set async.
    private static final int[] NOT_ALLOWED_WAIT_FOR_UPDATE_PROPERTIES =
            new int[] {VehiclePropertyIds.HVAC_TEMPERATURE_VALUE_SUGGESTION};

    private static final ImmutableSparseArray<int[]> PROPERTY_ID_TO_UNWRITABLE_STATES;

    static {
        SparseArray<int[]> propertyIdToUnwritableStates = new SparseArray<>(4);
        propertyIdToUnwritableStates.put(
                VehiclePropertyIds.CRUISE_CONTROL_TYPE,
                new int[] {
                    CruiseControlType.OTHER,
                    ErrorState.OTHER_ERROR_STATE,
                    ErrorState.NOT_AVAILABLE_DISABLED,
                    ErrorState.NOT_AVAILABLE_SPEED_LOW,
                    ErrorState.NOT_AVAILABLE_SPEED_HIGH,
                    ErrorState.NOT_AVAILABLE_SAFETY
                });
        propertyIdToUnwritableStates.put(
                VehiclePropertyIds.EV_STOPPING_MODE, new int[] {EvStoppingMode.STATE_OTHER});
        propertyIdToUnwritableStates.put(
                VehiclePropertyIds.HVAC_FAN_DIRECTION, new int[] {CarHvacFanDirection.UNKNOWN});
        propertyIdToUnwritableStates.put(
                VehiclePropertyIds.WINDSHIELD_WIPERS_SWITCH,
                new int[] {WindshieldWipersSwitch.OTHER});
        PROPERTY_ID_TO_UNWRITABLE_STATES = new ImmutableSparseArray<>(propertyIdToUnwritableStates);
    }

    private final FeatureFlags mFeatureFlags;
    private final HistogramFactoryInterface mHistogramFactory;
    private final MinMaxSupportedPropertyValueHelper mMinMaxSupportedPropertyValueHelper;

    private Histogram mConcurrentSyncOperationHistogram;
    private Histogram mGetPropertySyncLatencyHistogram;
    private Histogram mSetPropertySyncLatencyHistogram;
    private Histogram mSubscriptionUpdateRateHistogram;
    private Histogram mGetAsyncLatencyHistogram;
    private Histogram mSetAsyncLatencyHistogram;

    private final Context mContext;
    private final PropertyHalService mPropertyHalService;
    private final Object mLock = new Object();
    @GuardedBy("mLock")
    private final Map<IBinder, CarPropertyServiceClient> mClientMap = new ArrayMap<>();
    @GuardedBy("mLock")
    private final SubscriptionManager<CarPropertyServiceClient> mSubscriptionManager =
            new SubscriptionManager<>();
    @GuardedBy("mLock")
    private final SparseArray<SparseArray<CarPropertyServiceClient>> mSetOpClientByAreaIdByPropId =
            new SparseArray<>();
    private final String mClassName = getClass().getSimpleName();
    private final HandlerThread mHandlerThread = CarServiceUtils.acquireHandlerThread(mClassName);
    private final Handler mHandler = new Handler(mHandlerThread.getLooper());
    // Use SparseArray instead of map to save memory.
    // Use AtomicReference instead of lock since this is set once in `init()`.
    private final AtomicReference<ImmutableSparseArray<CarPropertyConfig<?>>>
            mPropertyIdToCarPropertyConfig =
                    new AtomicReference<>(new ImmutableSparseArray<>(new SparseArray<>()));
    private final AtomicInteger mSyncGetSetPropertyOpCount = new AtomicInteger(0);

    /**
     * An interface to get RawPropertyValue min/max value from MinMaxSupportedPropertyValue.
     *
     * This interface is designed so that unit test could fake the implementation.
     */
    public interface MinMaxSupportedPropertyValueHelper {
        /** Gets the min raw property value. */
        @Nullable RawPropertyValue getMinValue(
                MinMaxSupportedPropertyValue minMaxSupportedPropertyValue);
         /** Gets the max raw property value. */
        @Nullable RawPropertyValue getMaxValue(
                MinMaxSupportedPropertyValue minMaxSupportedPropertyValue);
    }

    private static final class SystemMinMaxSupportedPropertyValueHelper implements
            MinMaxSupportedPropertyValueHelper {
        public @Nullable RawPropertyValue getMinValue(
                MinMaxSupportedPropertyValue minMaxSupportedPropertyValue) {
            if (minMaxSupportedPropertyValue.minValue == null) {
                return null;
            }
            return minMaxSupportedPropertyValue.minValue.getParcelable(RawPropertyValue.class);
        }

        public @Nullable RawPropertyValue getMaxValue(
                MinMaxSupportedPropertyValue minMaxSupportedPropertyValue) {
            if (minMaxSupportedPropertyValue.maxValue == null) {
                return null;
            }
            return minMaxSupportedPropertyValue.maxValue.getParcelable(RawPropertyValue.class);
        }
    }

    /**
     * The builder for {@link com.android.car.CarPropertyService}.
     */
    public static final class Builder {
        private Context mContext;
        private PropertyHalService mPropertyHalService;
        private @Nullable FeatureFlags mFeatureFlags;
        private @Nullable HistogramFactoryInterface mHistogramFactory;
        private boolean mBuilt;
        private @Nullable MinMaxSupportedPropertyValueHelper mMinMaxSupportedPropertyValueHelper;

        /** Sets the context. */
        public Builder setContext(Context context) {
            mContext = context;
            return this;
        }

        /** Sets the {@link PropertyHalService}. */
        public Builder setPropertyHalService(PropertyHalService propertyHalService) {
            mPropertyHalService = propertyHalService;
            return this;
        }

        /**
         * Builds the {@link com.android.car.CarPropertyService}.
         */
        public CarPropertyService build() {
            if (mBuilt) {
                throw new IllegalStateException("Only allowed to be built once");
            }
            mBuilt = true;
            return new CarPropertyService(this);
        }

        /** Sets fake feature flag for unit testing. */
        @VisibleForTesting
        Builder setFeatureFlags(FeatureFlags fakeFeatureFlags) {
            mFeatureFlags = fakeFeatureFlags;
            return this;
        }

        /** Sets fake histogram builder for unit testing. */
        @VisibleForTesting
        Builder setHistogramFactory(HistogramFactoryInterface histogramFactory) {
            mHistogramFactory = histogramFactory;
            return this;
        }

        /** Sets fake MinMaxSupportedPropertyValueHelper for unit testing. */
        @VisibleForTesting
        Builder setMinMaxSupportedPropertyValueHelper(MinMaxSupportedPropertyValueHelper helper) {
            mMinMaxSupportedPropertyValueHelper = helper;
            return this;
        }
    }

    private CarPropertyService(Builder builder) {
        if (DBG) {
            Slogf.d(TAG, "CarPropertyService started!");
        }
        mPropertyHalService = Objects.requireNonNull(builder.mPropertyHalService);
        mContext = Objects.requireNonNull(builder.mContext);
        mFeatureFlags = Objects.requireNonNullElseGet(builder.mFeatureFlags,
                () -> new FeatureFlagsImpl());
        mHistogramFactory = Objects.requireNonNullElseGet(builder.mHistogramFactory,
                () -> new SystemHistogramFactory());
        mMinMaxSupportedPropertyValueHelper = Objects.requireNonNullElseGet(
                builder.mMinMaxSupportedPropertyValueHelper,
                () -> new SystemMinMaxSupportedPropertyValueHelper());
        initializeHistogram();
    }

    @Override
    public void destroy() {
        try {
            CarServiceUtils.releaseHandlerThread(mClassName);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @VisibleForTesting
    void finishHandlerTasks(int timeoutInMs) throws InterruptedException {
        CountDownLatch cdLatch = new CountDownLatch(1);
        mHandler.post(() -> {
            cdLatch.countDown();
        });
        cdLatch.await(timeoutInMs, TimeUnit.MILLISECONDS);
    }

    @Override
    public void init() {
        // Cache the configs list to avoid subsequent binder calls
        mPropertyIdToCarPropertyConfig.set(
                new ImmutableSparseArray<>(mPropertyHalService.getPropertyList()));
        if (DBG) {
            Slogf.d(TAG, "cache CarPropertyConfigs " + mPropertyIdToCarPropertyConfig.get().size());
        }
        mPropertyHalService.setPropertyHalListener(this);
    }

    @Override
    public void release() {
        synchronized (mLock) {
            mClientMap.clear();
            mSubscriptionManager.clear();
            mPropertyHalService.setPropertyHalListener(null);
            mSetOpClientByAreaIdByPropId.clear();
        }
    }

    @Override
    @ExcludeFromCodeCoverageGeneratedReport(reason = DUMP_INFO)
    public void dump(IndentingPrintWriter writer) {
        writer.println("*CarPropertyService*");
        writer.increaseIndent();
        synchronized (mLock) {
            writer.println("There are " + mClientMap.size() + " clients that have registered"
                    + " listeners in CarPropertyService.");
            writer.println("Current sync operation count: " + mSyncGetSetPropertyOpCount);
            writer.println("Properties registered: ");
            writer.increaseIndent();
            mSubscriptionManager.dump(writer);
            writer.decreaseIndent();
            writer.println("Properties that have a listener registered for setProperty:");
            writer.increaseIndent();
            for (int i = 0; i < mSetOpClientByAreaIdByPropId.size(); i++) {
                int propId = mSetOpClientByAreaIdByPropId.keyAt(i);
                SparseArray areaIdToClient = mSetOpClientByAreaIdByPropId.valueAt(i);
                for (int j = 0; j < areaIdToClient.size(); j++) {
                    int areaId = areaIdToClient.keyAt(j);
                    writer.println("Client: " + areaIdToClient.valueAt(j).hashCode() + " propId: "
                            + VehiclePropertyIds.toString(propId)  + " areaId: "
                            + toAreaIdString(propId, areaId));
                }
            }
            writer.decreaseIndent();
        }
        writer.decreaseIndent();
    }

    @Override
    @ExcludeFromCodeCoverageGeneratedReport(reason = DUMP_INFO)
    public void dumpProto(ProtoOutputStream proto) {}

    /**
     * Subscribes to the property update events for the property ID.
     *
     * Used internally in car service.
     */
    public void registerListener(int propertyId, float updateRateHz,
            boolean enableVariableUpdateRate, float resolution,
            ICarPropertyEventListener carPropertyEventListener) {
        CarSubscription option = new CarSubscription();
        int[] areaIds = EMPTY_INT_ARRAY;
        CarPropertyConfig<?> carPropertyConfig = getCarPropertyConfig(propertyId);
        // carPropertyConfig nullity check will be done in registerListener
        if (carPropertyConfig != null) {
            areaIds = carPropertyConfig.getAreaIds();
        }
        option.propertyId = propertyId;
        option.updateRateHz = updateRateHz;
        option.areaIds = areaIds;
        option.enableVariableUpdateRate = enableVariableUpdateRate;
        option.resolution = resolution;
        registerListener(List.of(option), carPropertyEventListener);
    }

    /**
     * Subscribes to the property update events for the property ID at a resolution of 0.
     *
     * Used internally in car service.
     */
    public void registerListener(int propertyId, float updateRateHz,
            boolean enableVariableUpdateRate,
            ICarPropertyEventListener carPropertyEventListener) {
        registerListener(propertyId, updateRateHz, enableVariableUpdateRate, /* resolution */ 0.0f,
                carPropertyEventListener);
    }

    /**
     * Subscribes to the property update events for the property ID with VUR enabled for continuous
     * property and a resolution of 0.
     *
     * Used internally in car service.
     */
    public void registerListener(int propertyId, float updateRateHz,
            ICarPropertyEventListener carPropertyEventListener)
            throws IllegalArgumentException, ServiceSpecificException {
        CarPropertyConfig<?> carPropertyConfig = getCarPropertyConfig(propertyId);
        boolean enableVariableUpdateRate = false;
        // carPropertyConfig nullity check will be done in registerListener
        if (carPropertyConfig != null
                && carPropertyConfig.getChangeMode() == VEHICLE_PROPERTY_CHANGE_MODE_CONTINUOUS) {
            enableVariableUpdateRate = true;
        }
        registerListener(propertyId, updateRateHz, enableVariableUpdateRate, /* resolution */ 0.0f,
                carPropertyEventListener);
    }

    /**
     * Validates the subscribe options and sanitize the update rate inside it.
     *
     * The update rate will be fit within the {@code minSampleRate} and {@code maxSampleRate}.
     *
     * @throws IllegalArgumentException if one of the options is not valid.
     */
    private List<CarSubscription> validateAndSanitizeSubscriptions(
                List<CarSubscription> carSubscriptions)
            throws IllegalArgumentException {
        List<CarSubscription> sanitizedSubscriptions = new ArrayList<>();
        for (int i = 0; i < carSubscriptions.size(); i++) {
            CarSubscription subscription = carSubscriptions.get(i);
            CarPropertyConfig<?> carPropertyConfig = validateRegisterParameterAndGetConfig(
                    subscription.propertyId, subscription.areaIds);
            subscription.updateRateHz = InputSanitizationUtils.sanitizeUpdateRateHz(
                    carPropertyConfig, subscription.updateRateHz);
            subscription.resolution = InputSanitizationUtils.sanitizeResolution(
                    mFeatureFlags, carPropertyConfig, subscription.resolution);
            sanitizedSubscriptions.addAll(InputSanitizationUtils.sanitizeEnableVariableUpdateRate(
                    mFeatureFlags, carPropertyConfig, subscription));
        }
        return sanitizedSubscriptions;
    }

    /**
     * Gets the {@code CarPropertyServiceClient} for the binder, create a new one if not exists.
     *
     * @param carPropertyEventListener The client callback.
     * @return the client for the binder, or null if the client is already dead.
     */
    @GuardedBy("mLock")
    private @Nullable CarPropertyServiceClient getOrCreateClientForBinderLocked(
            ICarPropertyEventListener carPropertyEventListener) {
        IBinder listenerBinder = carPropertyEventListener.asBinder();
        CarPropertyServiceClient client = mClientMap.get(listenerBinder);
        if (client != null) {
            return client;
        }
        client = new CarPropertyServiceClient(carPropertyEventListener,
                this::unregisterListenerBinderForProps,
                canReadVendorStatus());
        if (client.isDead()) {
            Slogf.w(TAG, "the ICarPropertyEventListener is already dead");
            return null;
        }
        mClientMap.put(listenerBinder, client);
        return client;
    }

    /**
     * Gets whether the current context can read vendor property status.
     *
     * This must be called within a binder call context.
     */
    private boolean canReadVendorStatus() {
        return mFeatureFlags.carPropertyStatusDetailedNotAvailable()
                && mContext.checkCallingOrSelfPermission(Car.PERMISSION_READ_PROPERTY_VENDOR_STATUS)
                == PERMISSION_GRANTED;
    }

    /**
     * Gets whether the current context can read the vendor error code.
     *
     * <p>This must be called within a binder call context.
     */
    private boolean canReadVendorErrorCode() {
        return !mFeatureFlags.carPropertyVendorErrorCodePermission()
                || mContext.checkCallingOrSelfPermission(
                                Car.PERMISSION_READ_PROPERTY_VENDOR_ERROR_CODE)
                        == PERMISSION_GRANTED;
    }

    @Override
    public void registerListener(List<CarSubscription> carSubscriptions,
            ICarPropertyEventListener carPropertyEventListener)
            throws IllegalArgumentException, ServiceSpecificException {
        requireNonNull(carSubscriptions);
        requireNonNull(carPropertyEventListener);

        List<CarSubscription> sanitizedOptions =
                validateAndSanitizeSubscriptions(carSubscriptions);

        CarPropertyServiceClient finalClient;
        synchronized (mLock) {
            // We create the client first so that we will not subscribe if the binder is already
            // dead.
            CarPropertyServiceClient client = getOrCreateClientForBinderLocked(
                    carPropertyEventListener);
            if (client == null) {
                // The client is already dead.
                return;
            }

            for (int i = 0; i < sanitizedOptions.size(); i++) {
                CarSubscription option = sanitizedOptions.get(i);
                mSubscriptionUpdateRateHistogram.logSample(option.updateRateHz);
                if (DBG) {
                    Slogf.d(TAG, "registerListener after update rate sanitization, options: "
                            + sanitizedOptions.get(i));
                }
            }

            // Store the new subscritpion state in the staging area. This does not affect the
            // current state.
            mSubscriptionManager.stageNewOptions(client, sanitizedOptions);

            // Try to apply the staged changes.
            try {
                applyStagedChangesLocked();
            } catch (Exception e) {
                mSubscriptionManager.dropCommit();
                throw e;
            }

            // After subscribeProperty succeeded, adds the client to the
            // [propertyId -> subscribed clients list] map. Adds the property to the client's
            // [areaId -> update rate] map.
            mSubscriptionManager.commit();
            for (int i = 0; i < sanitizedOptions.size(); i++) {
                CarSubscription option = sanitizedOptions.get(i);
                // After {@code validateAndSanitizeSubscriptions}, update rate must be 0 for
                // on-change property and non-0 for continuous property.
                if (option.updateRateHz != 0) {
                    client.addContinuousProperty(
                            option.propertyId, option.areaIds, option.updateRateHz,
                            option.enableVariableUpdateRate, option.resolution);
                } else {
                    client.addOnChangeProperty(option.propertyId, option.areaIds);
                }
            }
            finalClient = client;
        }

        var propIdAreaIds = getPropIdAreaIdsFromCarSubscriptions(sanitizedOptions);
        boolean canReadVendorStatus = canReadVendorStatus();
        mHandler.post(
                () ->
                        getAndDispatchPropertyInitValue(
                                propIdAreaIds, finalClient, canReadVendorStatus));
    }

    /**
     * Register property listener for car service's internal usage.
     *
     * This function catches all exceptions and return {@code true} if succeed.
     */
    public boolean registerListenerSafe(int propertyId, float updateRateHz,
            boolean enableVariableUpdateRate,
            ICarPropertyEventListener iCarPropertyEventListener) {
        try {
            registerListener(propertyId, updateRateHz, enableVariableUpdateRate,
                    iCarPropertyEventListener);
            return true;
        } catch (Exception e) {
            Slogf.e(TAG, e, "registerListenerSafe() failed for property ID: %s updateRateHz: %f",
                    VehiclePropertyIds.toString(propertyId), updateRateHz);
            return false;
        }
    }

    /**
     * Register property listener for car service's internal usage with VUR enabled for continuous
     * property.
     *
     * This function catches all exceptions and return {@code true} if succeed.
     */
    public boolean registerListenerSafe(int propertyId, float updateRateHz,
            ICarPropertyEventListener iCarPropertyEventListener) {
        try {
            registerListener(propertyId, updateRateHz, iCarPropertyEventListener);
            return true;
        } catch (Exception e) {
            Slogf.e(TAG, e, "registerListenerSafe() failed for property ID: %s updateRateHz: %f",
                    VehiclePropertyIds.toString(propertyId), updateRateHz);
            return false;
        }
    }

    @GuardedBy("mLock")
    void applyStagedChangesLocked() throws ServiceSpecificException {
        List<CarSubscription> filteredSubscriptions = new ArrayList<>();
        List<Integer> propertyIdsToUnsubscribe = new ArrayList<>();
        mSubscriptionManager.diffBetweenCurrentAndStage(/* out */ filteredSubscriptions,
                /* out */ propertyIdsToUnsubscribe);

        if (DBG) {
            Slogf.d(TAG, "Subscriptions after filtering out options that are already"
                    + " subscribed at the same or a higher rate: " + filteredSubscriptions);
        }

        if (!filteredSubscriptions.isEmpty()) {
            try {
                mPropertyHalService.subscribeProperty(filteredSubscriptions);
            } catch (ServiceSpecificException e) {
                Slogf.e(TAG, "PropertyHalService.subscribeProperty failed", e);
                throw e;
            }
        }

        for (int i = 0; i < propertyIdsToUnsubscribe.size(); i++) {
            Slogf.d(TAG, "Property: %s is no longer subscribed",
                    propertyIdsToUnsubscribe.get(i));
            try {
                mPropertyHalService.unsubscribeProperty(propertyIdsToUnsubscribe.get(i));
            } catch (ServiceSpecificException e) {
                Slogf.e(TAG, "failed to call PropertyHalService.unsubscribeProperty", e);
                throw e;
            }
        }
    }

    @Override
    public void getAndDispatchInitialValue(List<PropIdAreaId> propIdAreaIds,
            ICarPropertyEventListener carPropertyEventListener) {
        requireNonNull(propIdAreaIds);
        requireNonNull(carPropertyEventListener);
        for (int i = 0; i < propIdAreaIds.size(); i++) {
            PropIdAreaId propIdAreaId = propIdAreaIds.get(i);
            validateGetParameters(propIdAreaId.propId, propIdAreaId.areaId);
        }
        CarPropertyServiceClient client;
        synchronized (mLock) {
            // We create the client first so that we will not subscribe if the binder is already
            // dead.
            client = getOrCreateClientForBinderLocked(carPropertyEventListener);
            if (client == null) {
                // The client is already dead.
                return;
            }
        }
        boolean canReadVendorStatus = canReadVendorStatus();
        mHandler.post(
                () ->
                        getAndDispatchPropertyInitValue(
                                new ArraySet<PropIdAreaId>(propIdAreaIds),
                                client,
                                canReadVendorStatus));
    }

    private void getAndDispatchPropertyInitValue(
            Set<PropIdAreaId> propIdAreaIds,
            CarPropertyServiceClient client,
            boolean canReadVendorStatus) {
        List<CarPropertyEvent> events = new ArrayList<>();
        for (var propIdAreaId : propIdAreaIds) {
            int propertyId = propIdAreaId.propId;
            int areaId = propIdAreaId.areaId;
            CarPropertyValue carPropertyValue = null;
            try {
                carPropertyValue = getProperty(propertyId, areaId, canReadVendorStatus);
            } catch (ServiceSpecificException e) {
                Slogf.w(TAG, "Get initial carPropertyValue for registerCallback failed -"
                                + " property ID: %s, area ID %s, exception: %s",
                        VehiclePropertyIds.toString(propertyId), toAreaIdString(propertyId, areaId),
                        e);
                int systemErrorCode = CarPropertyErrorCodes.getVhalSystemErrorCode(e.errorCode);
                CarPropertyConfig<?> carPropertyConfig = getCarPropertyConfig(propertyId);
                Object defaultValue = CarPropertyHelper.getDefaultValue(
                        carPropertyConfig.getPropertyType());
                CarPropertyValue.Builder<?> builder =
                        new CarPropertyValue.Builder(propertyId, areaId)
                                .setTimestampNanos(SystemClock.elapsedRealtimeNanos())
                                .setValue(defaultValue);
                if (CarPropertyErrorCodes.isNotAvailableVehicleHalStatusCode(systemErrorCode)) {
                    if (mFeatureFlags.carPropertyStatusDetailedNotAvailable()) {
                        builder.setSystemStatus(
                                PropertyStatusUtils.getNotAvailablePropertyStatusFromStatusCode(
                                        systemErrorCode));
                    } else {
                        builder.setSystemStatus(CarPropertyValue.STATUS_UNAVAILABLE);
                    }
                } else {
                    builder.setSystemStatus(CarPropertyValue.STATUS_ERROR);
                }
                if (mFeatureFlags.carPropertyStatusDetailedNotAvailable()) {
                    // Vendor StatusCode and VehiclePropertyStatus values map one-to-one as defined
                    // in VHAL interface.
                    // CarPropertyServiceClient has logic to filter out the vendor status if the
                    // client does not have permission to read the vendor status.
                    builder.setVendorStatus(
                            CarPropertyErrorCodes.getVhalVendorErrorCode(e.errorCode));
                }
                carPropertyValue = builder.build();
            } catch (Exception e) {
                // Do nothing.
                Slogf.e(TAG, "Get initial carPropertyValue for registerCallback failed -"
                                + " property ID: %s, area ID %s, exception: %s",
                        VehiclePropertyIds.toString(propertyId), toAreaIdString(propertyId, areaId),
                        e);
            }
            if (carPropertyValue != null) {
                CarPropertyEvent event = new CarPropertyEvent(
                        CarPropertyEvent.PROPERTY_EVENT_PROPERTY_CHANGE, carPropertyValue);
                events.add(event);
            }
        }

        if (events.isEmpty()) {
            return;
        }
        try {
            if (mFeatureFlags.alwaysSendInitialValueEvent()) {
                // Do not filter the initial value events. We always want the initial value events
                // to reach the clients.
                client.onFilteredEvents(events);
            } else {
                client.onEvent(events);
            }
        } catch (RemoteException ex) {
            // If we cannot send a record, it's likely the connection snapped. Let the binder
            // death handle the situation.
            Slogf.e(TAG, "onEvent calling failed", ex);
        }
    }

    @Override
    public void unregisterListener(int propertyId,
            ICarPropertyEventListener iCarPropertyEventListener)
            throws IllegalArgumentException, ServiceSpecificException {
        requireNonNull(iCarPropertyEventListener);

        // We do not have to call validateRegisterParameterAndGetConfig since if the property was
        // previously subscribed, then the client already had the read permssion. If not, then we
        // would do nothing.
        // We also need to consider the case where the client has write-only permission and uses
        // setProperty before, we must remove the listener associated with property set error.
        assertConfigNotNullAndGetConfig(propertyId);

        if (DBG) {
            Slogf.d(TAG,
                    "unregisterListener property ID=" + VehiclePropertyIds.toString(propertyId));
        }

        IBinder listenerBinder = iCarPropertyEventListener.asBinder();
        unregisterListenerBinderForProps(List.of(propertyId), listenerBinder);
    }

    /**
     * Unregister property listener for car service's internal usage.
     */
    public boolean unregisterListenerSafe(int propertyId,
            ICarPropertyEventListener iCarPropertyEventListener) {
        try {
            unregisterListener(propertyId, iCarPropertyEventListener);
            return true;
        } catch (Exception e) {
            Slogf.e(TAG, e, "unregisterListenerSafe() failed for property ID: %s",
                    VehiclePropertyIds.toString(propertyId));
            return false;
        }
    }

    private void unregisterListenerBinderForProps(List<Integer> propertyIds, IBinder listenerBinder)
            throws ServiceSpecificException {
        synchronized (mLock) {
            CarPropertyServiceClient client = mClientMap.get(listenerBinder);
            if (client == null) {
                Slogf.e(TAG, "unregisterListener: Listener was not previously "
                        + "registered for any property");
                return;
            }

            ImmutableSparseArray<CarPropertyConfig<?>> configs =
                    mPropertyIdToCarPropertyConfig.get();
            ArraySet<Integer> validPropertyIds = new ArraySet<>();
            for (int i = 0; i < propertyIds.size(); i++) {
                int propertyId = propertyIds.get(i);
                if (configs.get(propertyId) == null) {
                    // Do not attempt to unregister an invalid propertyId
                    Slogf.e(TAG, "unregisterListener: propertyId is not in config list: %s",
                            VehiclePropertyIds.toString(propertyId));
                    continue;
                }
                validPropertyIds.add(propertyId);
            }

            if (validPropertyIds.isEmpty()) {
                Slogf.e(TAG, "All properties are invalid: " + propertyIdsToString(propertyIds));
                return;
            }

            // Clear the onPropertySetError callback associated with this property.
            clearSetOperationRecorderLocked(validPropertyIds, client);

            mSubscriptionManager.stageUnregister(client, validPropertyIds);

            try {
                applyStagedChangesLocked();
            } catch (Exception e) {
                mSubscriptionManager.dropCommit();
                throw e;
            }

            mSubscriptionManager.commit();
            boolean allPropertiesRemoved = client.remove(validPropertyIds);
            if (allPropertiesRemoved) {
                mClientMap.remove(listenerBinder);
            }
        }
    }

    /**
     * Return the list of properties' configs that the caller may access.
     */
    @NonNull
    @Override
    public CarPropertyConfigList getPropertyList() {
        ImmutableSparseArray<CarPropertyConfig<?>> configs = mPropertyIdToCarPropertyConfig.get();
        int[] allPropIds = new int[configs.size()];
        for (int i = 0; i < configs.size(); i++) {
            allPropIds[i] = configs.keyAt(i);
        }
        return getPropertyConfigList(allPropIds).carPropertyConfigList;
    }

    /**
     * @param propIds Array of property Ids
     * @return the list of properties' configs that the caller may access.
     */
    @NonNull
    @Override
    public GetPropertyConfigListResult getPropertyConfigList(int[] propIds) {
        GetPropertyConfigListResult result = new GetPropertyConfigListResult();
        List<CarPropertyConfig> availableProp = new ArrayList<>();
        IntArray missingPermissionPropIds = new IntArray(availableProp.size());
        IntArray unsupportedPropIds = new IntArray(availableProp.size());
        ImmutableSparseArray<CarPropertyConfig<?>> configs = mPropertyIdToCarPropertyConfig.get();

        for (int propId : propIds) {
            if (!configs.contains(propId)) {
                unsupportedPropIds.add(propId);
                continue;
            }

            if (!mPropertyHalService.isReadable(mContext, propId)
                    && !mPropertyHalService.isWritable(mContext, propId)) {
                missingPermissionPropIds.add(propId);
                continue;
            }

            availableProp.add(configs.get(propId));
        }
        if (DBG) {
            Slogf.d(TAG, "getPropertyList returns " + availableProp.size() + " configs");
        }
        result.carPropertyConfigList = new CarPropertyConfigList(availableProp);
        result.missingPermissionPropIds = missingPermissionPropIds.toArray();
        result.unsupportedPropIds = unsupportedPropIds.toArray();
        return result;
    }

    @Nullable
    private <V> V runSyncOperationCheckLimit(Callable<V> c) {
        boolean isHandlerThread = Thread.currentThread() == mHandlerThread;
        if (!isHandlerThread) {
            tryIncrementSyncOpCount();
        }
        try {
            Trace.traceBegin(TRACE_TAG, "call sync operation");
            return c.call();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            Slogf.e(TAG, e, "catching unexpected exception for getProperty/setProperty");
            return null;
        } finally {
            Trace.traceEnd(TRACE_TAG);
            if (!isHandlerThread) {
                decrementSyncOpCount();
            }
        }
    }

    private void tryIncrementSyncOpCount() throws ServiceSpecificException {
        int currentCount;
        do {
            currentCount = mSyncGetSetPropertyOpCount.get();
            if (currentCount >= SYNC_GET_SET_PROPERTY_OP_LIMIT) {
                mConcurrentSyncOperationHistogram.logSample(currentCount);
                throw new ServiceSpecificException(SYNC_OP_LIMIT_TRY_AGAIN);
            }
        } while (!mSyncGetSetPropertyOpCount.compareAndSet(currentCount, currentCount + 1));

        int newCount = currentCount + 1;
        mConcurrentSyncOperationHistogram.logSample(newCount);
        if (DBG) {
            Slogf.d(TAG, "Increment mSyncGetSetPropertyOpCount: %d", newCount);
        }
    }

    private void decrementSyncOpCount() {
        int newCount = mSyncGetSetPropertyOpCount.decrementAndGet();
        if (DBG) {
            Slogf.d(TAG, "Decrement mSyncGetSetPropertyOpCount: %d", newCount);
        }
    }

    @Override
    public CarPropertyValue getProperty(int propertyId, int areaId)
            throws IllegalArgumentException, ServiceSpecificException {
        return getProperty(propertyId, areaId, canReadVendorErrorCode());
    }

    private CarPropertyValue getProperty(int propertyId, int areaId, boolean canReadVendorErrorCode)
            throws IllegalArgumentException, ServiceSpecificException {
        validateGetParameters(propertyId, areaId);
        Trace.traceBegin(TRACE_TAG, "CarPropertyValue#getProperty");
        long currentTimeMs = System.currentTimeMillis();
        try {
            return runSyncOperationCheckLimit(() -> {
                return mPropertyHalService.getProperty(propertyId, areaId);
            });
        } catch (ServiceSpecificException e) {
            if (!canReadVendorErrorCode) {
                throwWithFilteredVendorErrorCode(e);
            }
            throw e;
        } finally {
            if (DBG) {
                Slogf.d(TAG, "Latency of getPropertySync is: %f", (float) (System
                        .currentTimeMillis() - currentTimeMs));
            }
            mGetPropertySyncLatencyHistogram.logSample((float) (System.currentTimeMillis()
                    - currentTimeMs));
            Trace.traceEnd(TRACE_TAG);
        }
    }

    /**
     * Get property value for car service's internal usage.
     *
     * @return null if property is not implemented or there is an exception in the vehicle.
     */
    @Nullable
    public CarPropertyValue getPropertySafe(int propertyId, int areaId) {
        try {
            return getProperty(propertyId, areaId);
        } catch (Exception e) {
            Slogf.w(TAG, e, "getPropertySafe() failed for property ID: %s area ID: %s",
                    VehiclePropertyIds.toString(propertyId), toAreaIdString(propertyId, areaId));
            return null;
        }
    }

    /**
     * Return read permission string for given property ID. The format of the return value of this
     * function has changed over time and thus should not be relied on.
     *
     * @param propId the property ID to query
     * @return the permission needed to read this property, {@code null} if the property ID is not
     * available
     */
    @Nullable
    @Override
    public String getReadPermission(int propId) {
        return mPropertyHalService.getReadPermission(propId);
    }

    /**
     * Return write permission string for given property ID. The format of the return value of this
     * function has changed over time and thus should not be relied on.
     *
     * @param propId the property ID to query
     * @return the permission needed to write this property, {@code null} if the property ID is not
     * available
     */
    @Nullable
    @Override
    public String getWritePermission(int propId) {
        return mPropertyHalService.getWritePermission(propId);
    }

    @Override
    public void setProperty(CarPropertyValue carPropertyValue,
            ICarPropertyEventListener iCarPropertyEventListener)
            throws IllegalArgumentException, ServiceSpecificException {
        requireNonNull(iCarPropertyEventListener);
        validateSetParameters(carPropertyValue);
        long currentTimeMs = System.currentTimeMillis();

        try {
            runSyncOperationCheckLimit(
                    () -> {
                        mPropertyHalService.setProperty(carPropertyValue);
                        return null;
                    });
        } catch (ServiceSpecificException e) {
            if (!canReadVendorErrorCode()) {
                throwWithFilteredVendorErrorCode(e);
            }
            throw e;
        }

        IBinder listenerBinder = iCarPropertyEventListener.asBinder();
        synchronized (mLock) {
            CarPropertyServiceClient client = mClientMap.get(listenerBinder);
            if (client == null) {
                // For the subscription client to listen to property update events, we do not
                // care about vendor property status.
                client = new CarPropertyServiceClient(iCarPropertyEventListener,
                        this::unregisterListenerBinderForProps,
                        /* canReadVendorStatus= */ false);
            }
            if (client.isDead()) {
                Slogf.w(TAG, "the ICarPropertyEventListener is already dead");
                return;
            }
            // Note that here we are not calling addContinuousProperty or addOnChangeProperty
            // for this client because we will not enable filtering in this client, so no need to
            // record these filtering information.
            mClientMap.put(listenerBinder, client);
            updateSetOperationRecorderLocked(carPropertyValue.getPropertyId(),
                    carPropertyValue.getAreaId(), client);
            if (DBG) {
                Slogf.d(TAG, "Latency of setPropertySync is: %f", (float) (System
                        .currentTimeMillis() - currentTimeMs));
            }
            mSetPropertySyncLatencyHistogram.logSample((float) (System.currentTimeMillis()
                    - currentTimeMs));
        }
    }

    // Updates recorder for set operation.
    @GuardedBy("mLock")
    private void updateSetOperationRecorderLocked(int propertyId, int areaId,
            CarPropertyServiceClient client) {
        SparseArray<CarPropertyServiceClient> areaIdToClient =
                mSetOpClientByAreaIdByPropId.get(propertyId);
        if (areaIdToClient == null) {
            areaIdToClient = new SparseArray<>();
            mSetOpClientByAreaIdByPropId.put(propertyId, areaIdToClient);
        }
        areaIdToClient.put(areaId, client);
    }

    // Clears map when client unregister for property.
    @GuardedBy("mLock")
    private void clearSetOperationRecorderLocked(ArraySet<Integer> propertyIds,
            CarPropertyServiceClient client) {
        for (int i = 0; i < propertyIds.size(); i++) {
            int propertyId = propertyIds.valueAt(i);
            SparseArray<CarPropertyServiceClient> areaIdToClient = mSetOpClientByAreaIdByPropId.get(
                    propertyId);
            if (areaIdToClient == null) {
                continue;
            }
            IntArray areaIdsToRemove = new IntArray();
            for (int j = 0; j < areaIdToClient.size(); j++) {
                if (client.equals(areaIdToClient.valueAt(j))) {
                    areaIdsToRemove.add(areaIdToClient.keyAt(j));
                }
            }
            for (int j = 0; j < areaIdsToRemove.size(); j++) {
                if (DBG) {
                    Slogf.d(TAG, "clear set operation client for property: %s, area ID: %s",
                            VehiclePropertyIds.toString(propertyId),
                            toAreaIdString(propertyId, areaIdsToRemove.get(j)));
                }
                areaIdToClient.remove(areaIdsToRemove.get(j));
            }
            if (areaIdToClient.size() == 0) {
                mSetOpClientByAreaIdByPropId.remove(propertyId);
            }
        }
    }

    // Implement PropertyHalListener interface
    @Override
    public void onPropertyChange(List<CarPropertyEvent> events) {
        ArrayMap<CarPropertyServiceClient, List<CarPropertyEvent>> eventsToDispatch =
                new ArrayMap<>();
        synchronized (mLock) {
            for (int i = 0; i < events.size(); i++) {
                CarPropertyEvent event = events.get(i);
                int propId = event.getCarPropertyValue().getPropertyId();
                int areaId = event.getCarPropertyValue().getAreaId();
                Set<CarPropertyServiceClient> clients = mSubscriptionManager.getClients(
                        propId, areaId);
                if (clients == null) {
                    Slogf.e(TAG,
                            "onPropertyChange: no listener registered for propId=%s, areaId=%s",
                            VehiclePropertyIds.toString(propId), toAreaIdString(propId, areaId));
                    continue;
                }

                for (CarPropertyServiceClient client : clients) {
                    List<CarPropertyEvent> eventsForClient = eventsToDispatch.get(client);
                    if (eventsForClient == null) {
                        eventsForClient = new ArrayList<>();
                        eventsToDispatch.put(client, eventsForClient);
                    }
                    eventsForClient.add(event);
                }
            }
        }

        // Parse the dispatch list to send events. We must call the callback outside the
        // scoped lock since the callback might call some function in CarPropertyService
        // which might cause deadlock.
        // In rare cases, if this specific client is unregistered after the lock but before
        // the callback, we would call callback on an unregistered client which should be ok because
        // 'onEvent' is an async oneway callback that might be delivered after unregistration
        // anyway.
        for (int i = 0; i < eventsToDispatch.size(); i++) {
            CarPropertyServiceClient client = eventsToDispatch.keyAt(i);
            List<CarPropertyEvent> eventsForClient = eventsToDispatch.valueAt(i);
            try {
                client.onEvent(eventsForClient);
            } catch (RemoteException ex) {
                // If we cannot send a record, it's likely the connection snapped. Let binder
                // death handle the situation.
                Slogf.e(TAG, "onEvent calling failed: " + ex);
            }
        }
    }

    @Override
    public void onPropertySetError(int property, int areaId, int errorCode) {
        CarPropertyServiceClient lastOperatedClient = null;
        synchronized (mLock) {
            SparseArray<CarPropertyServiceClient> areaIdToClient =
                    mSetOpClientByAreaIdByPropId.get(property);
            if (areaIdToClient != null) {
                lastOperatedClient = areaIdToClient.get(areaId);
            }
            if (lastOperatedClient == null) {
                Slogf.e(TAG, "Can not find the client changed property ID: "
                        + VehiclePropertyIds.toString(property) + " in areaId: " + toAreaIdString(
                        property, areaId));
            }
        }
        if (lastOperatedClient != null) {
            try {
                List<CarPropertyEvent> eventList = new ArrayList<>();
                eventList.add(
                        CarPropertyEvent.createErrorEventWithErrorCode(property, areaId,
                                errorCode));
                // We want all the error events to be delivered to this client with no filtering.
                lastOperatedClient.onFilteredEvents(eventList);
            } catch (RemoteException ex) {
                Slogf.e(TAG, "onFilteredEvents calling failed: " + ex);
            }
        }
    }

    private static void validateGetSetAsyncParameters(AsyncPropertyServiceRequestList requests,
            IAsyncPropertyResultCallback asyncPropertyResultCallback,
            long timeoutInMs) throws IllegalArgumentException {
        requireNonNull(requests);
        requireNonNull(asyncPropertyResultCallback);
        Preconditions.checkArgument(timeoutInMs > 0, "timeoutInMs must be a positive number");
    }

    /** Gets CarPropertyValues asynchronously. */
    @Override
    public ICancellationSignal getPropertiesAsync(
            AsyncPropertyServiceRequestList getPropertyServiceRequestsParcelable,
            IAsyncPropertyResultCallback asyncPropertyResultCallback,
            long timeoutInMs) {
        validateGetSetAsyncParameters(getPropertyServiceRequestsParcelable,
                asyncPropertyResultCallback, timeoutInMs);
        long currentTime = System.currentTimeMillis();
        List<AsyncPropertyServiceRequest> getPropertyServiceRequests =
                getPropertyServiceRequestsParcelable.getList();
        for (int i = 0; i < getPropertyServiceRequests.size(); i++) {
            validateGetAsyncParameters(getPropertyServiceRequests.get(i));
        }
        ICancellationSignal cancellationSignal =
                mPropertyHalService.getCarPropertyValuesAsync(
                        getPropertyServiceRequests,
                        asyncPropertyResultCallback,
                        timeoutInMs,
                        currentTime,
                        canReadVendorErrorCode());
        if (DBG) {
            Slogf.d(TAG, "Latency of getPropertyAsync is: %f", (float) (System
                    .currentTimeMillis() - currentTime));
        }
        mGetAsyncLatencyHistogram.logSample((float) (System.currentTimeMillis() - currentTime));
        return cancellationSignal;
    }

    /** Sets CarPropertyValues asynchronously. */
    @SuppressWarnings("FormatString")
    @Override
    public ICancellationSignal setPropertiesAsync(
            AsyncPropertyServiceRequestList setPropertyServiceRequests,
            IAsyncPropertyResultCallback asyncPropertyResultCallback,
            long timeoutInMs) {
        validateGetSetAsyncParameters(setPropertyServiceRequests, asyncPropertyResultCallback,
                timeoutInMs);
        long currentTime = System.currentTimeMillis();
        List<AsyncPropertyServiceRequest> setPropertyServiceRequestList =
                setPropertyServiceRequests.getList();
        for (int i = 0; i < setPropertyServiceRequestList.size(); i++) {
            AsyncPropertyServiceRequest request = setPropertyServiceRequestList.get(i);
            CarPropertyValue carPropertyValueToSet = request.getCarPropertyValue();
            int propertyId = request.getPropertyId();
            int valuePropertyId = carPropertyValueToSet.getPropertyId();
            int areaId = request.getAreaId();
            int valueAreaId = carPropertyValueToSet.getAreaId();
            String propertyName = VehiclePropertyIds.toString(propertyId);
            if (valuePropertyId != propertyId) {
                throw new IllegalArgumentException(String.format(
                        "Property ID in request and CarPropertyValue mismatch: %s vs %s",
                        VehiclePropertyIds.toString(valuePropertyId), propertyName));
            }
            if (valueAreaId != areaId) {
                throw new IllegalArgumentException(String.format(
                        "For property: %s, area ID in request and CarPropertyValue mismatch: %s vs"
                                + " %s", propertyName, toAreaIdString(propertyId, valueAreaId),
                        toAreaIdString(propertyId, areaId)));
            }
            validateSetParameters(carPropertyValueToSet);
            if (request.isWaitForPropertyUpdate()) {
                if (ArrayUtils.contains(NOT_ALLOWED_WAIT_FOR_UPDATE_PROPERTIES, propertyId)) {
                    throw new IllegalArgumentException("Property: "
                            + propertyName + " must set waitForPropertyUpdate to false");
                }
                validateGetParameters(propertyId, areaId);
            }
        }
        ICancellationSignal cancellationSignal =
                mPropertyHalService.setCarPropertyValuesAsync(
                        setPropertyServiceRequestList,
                        asyncPropertyResultCallback,
                        timeoutInMs,
                        currentTime,
                        canReadVendorErrorCode());
        if (DBG) {
            Slogf.d(TAG, "Latency of setPropertyAsync is: %f", (float) (System
                    .currentTimeMillis() - currentTime));
        }
        mSetAsyncLatencyHistogram.logSample((float) (System.currentTimeMillis() - currentTime));
        return cancellationSignal;
    }

    @Override
    public int[] getSupportedNoReadPermPropIds(int[] propertyIds) {
        IntArray noReadPermPropertyIds = new IntArray(propertyIds.length);
        for (int propertyId : propertyIds) {
            if (getCarPropertyConfig(propertyId) == null) {
                // Not supported
                continue;
            }
            if (!mPropertyHalService.isReadable(mContext, propertyId)) {
                noReadPermPropertyIds.add(propertyId);
            }
        }
        return noReadPermPropertyIds.toArray();
    }

    @Override
    public boolean isSupportedAndHasWritePermissionOnly(int propertyId) {
        return getCarPropertyConfig(propertyId) != null
                && mPropertyHalService.isWritable(mContext, propertyId)
                && !mPropertyHalService.isReadable(mContext, propertyId);
    }

    /**
     * Gets the currently min/max supported value.
     *
     * @return The currently supported min/max value.
     * @throws IllegalArgumentException if [propertyId, areaId] is not supported.
     * @throws SecurityException if the caller does not have read and does not have write access
     *      for the property.
     * @throws ServiceSpecificException If VHAL returns error.
     */
    @Override
    public MinMaxSupportedPropertyValue getMinMaxSupportedValue(int propertyId, int areaId) {
        var areaIdConfig = verifyGetSupportedValueRequestAndGetAreaIdConfig(propertyId, areaId);
        return mPropertyHalService.getMinMaxSupportedValue(propertyId, areaId, areaIdConfig);
    }

    /**
     * Gets the currently supported values list.
     *
     * <p>The returned supported value list is in sorted ascending order if the property is of
     * type int32, int64 or float.
     *
     * @return The currently supported values list.
     * @throws IllegalArgumentException if [propertyId, areaId] is not supported.
     * @throws SecurityException if the caller does not have read and does not have write access
     *      for the property.
     * @throws ServiceSpecificException If VHAL returns error.
     */
    @Override
    public @Nullable List<RawPropertyValue> getSupportedValuesList(int propertyId, int areaId) {
        var areaIdConfig = verifyGetSupportedValueRequestAndGetAreaIdConfig(propertyId, areaId);
        return mPropertyHalService.getSupportedValuesList(propertyId, areaId, areaIdConfig);
    }

    /**
     * Registers the callback to be called when the min/max supported value or supported values
     * list change.
     *
     * @throws IllegalArgumentException if one of the [propertyId, areaId]s are not supported.
     * @throws SecurityException if the caller does not have read and does not have write access
     *      for any of the requested property.
     * @throws ServiceSpecificException If VHAL returns error.
     */
    @Override
    public void registerSupportedValuesChangeCallback(List<PropIdAreaId> propIdAreaIds,
            ISupportedValuesChangeCallback callback) {
        for (int i = 0; i < propIdAreaIds.size(); i++) {
            var propIdAreaId = propIdAreaIds.get(i);
            // Verify [propId, areaId] is supported and the caller has read or write permission.
            // This may throw IllegalArgumentException or SecurityException.
            verifyGetSupportedValueRequestAndGetAreaIdConfig(propIdAreaId.propId,
                    propIdAreaId.areaId);
        }
        mPropertyHalService.registerSupportedValuesChangeCallback(propIdAreaIds, callback);
    }

    /**
     * Unregisters the callback previously registered with registerSupportedValuesChangeCallback.
     *
     * Do nothing if the [propertyId, areaId]s were not previously registered.
     */
    @Override
    public void unregisterSupportedValuesChangeCallback(List<PropIdAreaId> propIdAreaIds,
            ISupportedValuesChangeCallback callback) {
        mPropertyHalService.unregisterSupportedValuesChangeCallback(propIdAreaIds, callback);
    }

    /**
     * @throws IllegalArgumentException If the propertyId or areaId is not supported.
     * @throws SecurityException If caller does not have read and does not have write permission.
     */
    private AreaIdConfig<?> verifyGetSupportedValueRequestAndGetAreaIdConfig(
            int propertyId, int areaId) {
        var config = getCarPropertyConfig(propertyId);
        var propertyIdStr = VehiclePropertyIds.toString(propertyId);
        if (config == null) {
            throw new IllegalArgumentException("The property: " + propertyIdStr
                    + " is not supported");
        }
        // This will throw IllegalArgumentException if areaId is not supported.
        AreaIdConfig<?> areaIdConfig = config.getAreaIdConfig(areaId);

        if (!mPropertyHalService.isReadable(mContext, propertyId)
                && !mPropertyHalService.isWritable(mContext, propertyId)) {
            throw new SecurityException("Caller missing read or write permission to access"
                    + " property: " + propertyIdStr);
        }
        return areaIdConfig;
    }

    @Override
    public CarPropertyConfigList registerRecordingListener(ICarPropertyEventListener callback) {
        CarServiceUtils.assertPermission(mContext, Car.PERMISSION_RECORD_VEHICLE_PROPERTIES);
        CarServiceUtils.assertBuildIsDebuggable();
        List<CarPropertyConfig> carPropertyConfigList = mPropertyHalService
                .registerRecordingListener(callback);
        return new CarPropertyConfigList(carPropertyConfigList);
    }

    @Override
    public boolean isRecordingVehicleProperties() {
        CarServiceUtils.assertPermission(mContext, Car.PERMISSION_RECORD_VEHICLE_PROPERTIES);
        CarServiceUtils.assertBuildIsDebuggable();
        return mPropertyHalService.isRecordingVehicleProperties();
    }

    @Override
    public void stopRecordingVehicleProperties(ICarPropertyEventListener callback) {
        CarServiceUtils.assertBuildIsDebuggable();
        CarServiceUtils.assertPermission(mContext, Car.PERMISSION_RECORD_VEHICLE_PROPERTIES);
        if (callback == null) {
            Slogf.w(TAG, "Callback is null, unable to unregister null callback");
            return;
        }
        mPropertyHalService.stopRecordingVehicleProperties(callback);
    }

    @Override
    public long enableInjectionMode(int[] propertyIdsFromRealHardware) {
        CarServiceUtils.assertPermission(mContext, Car.PERMISSION_INJECT_VEHICLE_PROPERTIES);
        CarServiceUtils.assertBuildIsDebuggable();
        return mPropertyHalService.enableInjectionMode(Lists.asImmutableList(
                propertyIdsFromRealHardware));
    }

    @Override
    public void disableInjectionMode() {
        CarServiceUtils.assertPermission(mContext, Car.PERMISSION_INJECT_VEHICLE_PROPERTIES);
        CarServiceUtils.assertBuildIsDebuggable();
        mPropertyHalService.disableInjectionMode();
    }

    @Override
    public boolean isVehiclePropertyInjectionModeEnabled() {
        CarServiceUtils.assertPermission(mContext, Car.PERMISSION_INJECT_VEHICLE_PROPERTIES);
        CarServiceUtils.assertBuildIsDebuggable();
        return mPropertyHalService.isVehiclePropertyInjectionModeEnabled();
    }

    @Override
    @Nullable
    public CarPropertyValue getLastInjectedVehicleProperty(int propertyId) {
        CarServiceUtils.assertPermission(mContext, Car.PERMISSION_INJECT_VEHICLE_PROPERTIES);
        CarServiceUtils.assertBuildIsDebuggable();
        return mPropertyHalService.getLastInjectedVehicleProperty(propertyId);
    }

    @Override
    public void injectVehicleProperties(List<CarPropertyValue> carPropertyValues) {
        CarServiceUtils.assertPermission(mContext, Car.PERMISSION_INJECT_VEHICLE_PROPERTIES);
        CarServiceUtils.assertBuildIsDebuggable();
        mPropertyHalService.injectVehicleProperties(carPropertyValues);
    }

    private void assertPropertyIsReadable(CarPropertyConfig<?> carPropertyConfig,
            int areaId) {
        int accessLevel = carPropertyConfig.getAreaIdConfig(areaId).getAccess();
        Preconditions.checkArgument(
                accessLevel == CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ
                        || accessLevel == CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ_WRITE,
                "Property: %s is not readable at areaId: %d",
                VehiclePropertyIds.toString(carPropertyConfig.getPropertyId()), areaId);
    }

    private static void assertAreaIdIsSupported(CarPropertyConfig<?> carPropertyConfig,
            int areaId) {
        Preconditions.checkArgument(ArrayUtils.contains(carPropertyConfig.getAreaIds(), areaId),
                "area ID: " + toAreaIdString(carPropertyConfig.getPropertyId(), areaId)
                        + " not supported for property ID: "
                        + VehiclePropertyIds.toString(carPropertyConfig.getPropertyId()));
    }

    private void initializeHistogram() {
        mConcurrentSyncOperationHistogram = mHistogramFactory.newUniformHistogram(
                "automotive_os.value_concurrent_sync_operations",
                /* binCount= */ 17, /* minValue= */ 0, /* exclusiveMaxValue= */ 17);
        mGetPropertySyncLatencyHistogram = mHistogramFactory.newScaledRangeHistogram(
                "automotive_os.value_sync_get_property_latency",
                /* binCount= */ 20, /* minValue= */ 0,
                /* firstBinWidth= */ 2, /* scaleFactor= */ 1.5f);
        mSetPropertySyncLatencyHistogram = mHistogramFactory.newScaledRangeHistogram(
                "automotive_os.value_sync_set_property_latency",
                /* binCount= */ 20, /* minValue= */ 0,
                /* firstBinWidth= */ 2, /* scaleFactor= */ 1.5f);
        mSubscriptionUpdateRateHistogram = mHistogramFactory.newUniformHistogram(
                "automotive_os.value_subscription_update_rate",
                /* binCount= */ 101, /* minValue= */ 0, /* exclusiveMaxValue= */ 101);
        mGetAsyncLatencyHistogram = mHistogramFactory.newUniformHistogram(
                "automotive_os.value_get_async_latency",
                /* binCount= */ 20, /* minValue= */ 0, /* exclusiveMaxValue= */ 1000);
        mSetAsyncLatencyHistogram = mHistogramFactory.newUniformHistogram(
                "automotive_os.value_set_async_latency",
                /* binCount= */ 20, /* minValue= */ 0, /* exclusiveMaxValue= */ 1000);
    }

    @Nullable
    private CarPropertyConfig<?> getCarPropertyConfig(int propertyId) {
        return mPropertyIdToCarPropertyConfig.get().get(propertyId);
    }

    private void assertReadPermissionGranted(int propertyId) {
        if (!mPropertyHalService.isReadable(mContext, propertyId)) {
            throw new SecurityException(
                    "Platform does not have permission to read value for property ID: "
                            + VehiclePropertyIds.toString(propertyId));
        }
    }

    private CarPropertyConfig assertConfigNotNullAndGetConfig(int propertyId) {
        CarPropertyConfig<?> carPropertyConfig = getCarPropertyConfig(propertyId);
        Preconditions.checkArgument(carPropertyConfig != null,
                "property ID is not in carPropertyConfig list, and so it is not supported: %s",
                VehiclePropertyIds.toString(propertyId));
        return carPropertyConfig;
    }

    private void assertIfReadableAtAreaIds(CarPropertyConfig<?> carPropertyConfig, int[] areaIds) {
        for (int i = 0; i < areaIds.length; i++) {
            assertAreaIdIsSupported(carPropertyConfig, areaIds[i]);
            assertPropertyIsReadable(carPropertyConfig, areaIds[i]);
        }
        assertReadPermissionGranted(carPropertyConfig.getPropertyId());
    }

    private CarPropertyConfig validateRegisterParameterAndGetConfig(int propertyId,
            int[] areaIds) {
        CarPropertyConfig<?> carPropertyConfig = assertConfigNotNullAndGetConfig(propertyId);
        Preconditions.checkArgument(areaIds != null, "AreaIds must not be null");
        Preconditions.checkArgument(areaIds.length != 0, "AreaIds must not be empty");
        assertIfReadableAtAreaIds(carPropertyConfig, areaIds);
        return carPropertyConfig;
    }

    private void validateGetParameters(int propertyId, int areaId) {
        CarPropertyConfig<?> carPropertyConfig = assertConfigNotNullAndGetConfig(propertyId);
        assertAreaIdIsSupported(carPropertyConfig, areaId);
        assertPropertyIsReadable(carPropertyConfig, areaId);
        assertReadPermissionGranted(propertyId);
    }

    private void validateGetAsyncParameters(AsyncPropertyServiceRequest request) {
        requireNonNull(request, "AsyncPropertyServiceRequest must not be null");
        Preconditions.checkArgument(
                request.getCarPropertyValue() == null,
                "CarPropertyValue must be null for GET request");
        validateGetParameters(request.getPropertyId(), request.getAreaId());
    }

    private void validateSetParameters(CarPropertyValue<?> carPropertyValue) {
        requireNonNull(carPropertyValue);
        int propertyId = carPropertyValue.getPropertyId();
        int areaId = carPropertyValue.getAreaId();
        Object valueToSet = carPropertyValue.getValue();
        CarPropertyConfig<?> carPropertyConfig = assertConfigNotNullAndGetConfig(propertyId);
        assertAreaIdIsSupported(carPropertyConfig, areaId);

        // Assert property is writable.
        int accessLevel = carPropertyConfig.getAreaIdConfig(areaId).getAccess();
        Preconditions.checkArgument(
                accessLevel == CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_WRITE
                        || accessLevel == CarPropertyConfig.VEHICLE_PROPERTY_ACCESS_READ_WRITE,
                "Property: %s is not writable at areaId: %d",
                VehiclePropertyIds.toString(carPropertyConfig.getPropertyId()), areaId);

        // Assert write permission is granted.
        if (!mPropertyHalService.isWritable(mContext, propertyId)) {
            throw new SecurityException(
                    "Platform does not have permission to write value for property ID: "
                            + VehiclePropertyIds.toString(propertyId));
        }

        // Assert set value is valid for property.
        Preconditions.checkArgument(valueToSet != null,
                "setProperty: CarPropertyValue's must not be null - property ID: %s area ID: %s",
                VehiclePropertyIds.toString(carPropertyConfig.getPropertyId()),
                toAreaIdString(carPropertyConfig.getPropertyId(), areaId));
        Preconditions.checkArgument(
                valueToSet.getClass().equals(carPropertyConfig.getPropertyType()),
                "setProperty: CarPropertyValue's value's type does not match property's type. - "
                        + "property ID: %s area ID: %s",
                VehiclePropertyIds.toString(carPropertyConfig.getPropertyId()),
                toAreaIdString(carPropertyConfig.getPropertyId(), areaId));

        validateValueRange(carPropertyValue, carPropertyConfig);

        int[] unwritableStates =
                PROPERTY_ID_TO_UNWRITABLE_STATES.get(carPropertyConfig.getPropertyId());
        if (unwritableStates != null && valueToSet instanceof Integer) {
            if (ArrayUtils.contains(unwritableStates, (int) valueToSet)) {
                throw new IllegalArgumentException(
                        "setProperty: value to set: "
                                + valueToSet
                                + " must not be an unwritable state value. - property ID: "
                                + VehiclePropertyIds.toString(carPropertyConfig.getPropertyId())
                                + " area ID: "
                                + toAreaIdString(carPropertyConfig.getPropertyId(), areaId)
                                + " unwritable states: "
                                + Arrays.toString(unwritableStates));
            }
        }
    }

    private void validateValueRange(CarPropertyValue<?> carPropertyValue,
            CarPropertyConfig<?> carPropertyConfig) {
        int propertyId = carPropertyValue.getPropertyId();
        int areaId = carPropertyValue.getAreaId();
        AreaIdConfig<?> areaIdConfig = carPropertyConfig.getAreaIdConfig(areaId);
        Object valueToSet = carPropertyValue.getValue();

        if (!mFeatureFlags.carPropertySupportedValue()) {
            validateValueRangeBasedOnConfig(carPropertyConfig, areaIdConfig, valueToSet);
            return;
        }

        if (areaIdConfig.hasMinSupportedValue() || areaIdConfig.hasMaxSupportedValue()) {
            MinMaxSupportedPropertyValue minMaxSupportedPropertyValue =
                    getMinMaxSupportedValue(propertyId, areaId);
            RawPropertyValue minRawPropertyValue = mMinMaxSupportedPropertyValueHelper
                    .getMinValue(minMaxSupportedPropertyValue);
            RawPropertyValue maxRawPropertyValue = mMinMaxSupportedPropertyValueHelper
                    .getMaxValue(minMaxSupportedPropertyValue);
            if (areaIdConfig.hasMinSupportedValue() && minRawPropertyValue != null) {
                Object minValue = minRawPropertyValue.getTypedValue();
                Preconditions.checkArgument(isGreaterThanOrEqualTo(
                        carPropertyConfig.getPropertyType(), valueToSet, minValue),
                        "setProperty: value to set must be greater than or equal to the area ID min"
                                + " value. - " + "property ID: %s, area ID: %s, valueToSet: %s, "
                                + "min value: %s",
                        VehiclePropertyIds.toString(carPropertyConfig.getPropertyId()),
                        toAreaIdString(carPropertyConfig.getPropertyId(), areaId),
                        valueToSet, minValue);
            }
            if (areaIdConfig.hasMaxSupportedValue() && maxRawPropertyValue != null) {
                Object maxValue = maxRawPropertyValue.getTypedValue();
                Preconditions.checkArgument(isLessThanOrEqualTo(
                        carPropertyConfig.getPropertyType(), valueToSet, maxValue),
                        "setProperty: value to set must be less than or equal to the area ID max "
                                + "value. - " + "property ID: %s area ID: %s, valueToSet: %s, "
                                + "max value: %s",
                        VehiclePropertyIds.toString(carPropertyConfig.getPropertyId()),
                        toAreaIdString(carPropertyConfig.getPropertyId(), areaId),
                        valueToSet, maxValue);
            }
        }

        if (areaIdConfig.hasSupportedValuesList()) {
            List<RawPropertyValue> supportedValues = getSupportedValuesList(propertyId, areaId);
            if (supportedValues != null) {
                boolean found = false;
                for (int i = 0; i < supportedValues.size(); i++) {
                    if (isEqualTo(carPropertyConfig.getPropertyType(), valueToSet,
                            supportedValues.get(i).getTypedValue())) {
                        found = true;
                        break;
                    }
                }
                Preconditions.checkArgument(found,
                        "setProperty: value to set must exist in set of supported values. - "
                                + "value. - " + "property ID: %s area ID: %s, valueToSet: %s, "
                                + "supported values: %s",
                        VehiclePropertyIds.toString(carPropertyConfig.getPropertyId()),
                        toAreaIdString(carPropertyConfig.getPropertyId(), areaId),
                        valueToSet, Arrays.toString(supportedValues.toArray()));
            }
        }
    }

    private void validateValueRangeBasedOnConfig(CarPropertyConfig<?> carPropertyConfig,
            AreaIdConfig<?> areaIdConfig, Object valueToSet) {
        int areaId = areaIdConfig.getAreaId();
        if (areaIdConfig.getMinValue() != null) {
            Preconditions.checkArgument(isGreaterThanOrEqualTo(carPropertyConfig.getPropertyType(),
                    valueToSet, areaIdConfig.getMinValue()),
                    "setProperty: value to set must be greater than or equal to the area ID min "
                            + "value. - " + "property ID: %s area ID: %s min value: %s",
                    VehiclePropertyIds.toString(carPropertyConfig.getPropertyId()),
                    toAreaIdString(carPropertyConfig.getPropertyId(), areaId),
                    areaIdConfig.getMinValue());

        }

        if (areaIdConfig.getMaxValue() != null) {
            Preconditions.checkArgument(isLessThanOrEqualTo(carPropertyConfig.getPropertyType(),
                    valueToSet, areaIdConfig.getMaxValue()),
                    "setProperty: value to set must be less than or equal to the area ID max "
                            + "value. - " + "property ID: %s area ID: %s min value: %s",
                    VehiclePropertyIds.toString(carPropertyConfig.getPropertyId()),
                    toAreaIdString(carPropertyConfig.getPropertyId(), areaId),
                    areaIdConfig.getMaxValue());

        }

        if (!areaIdConfig.getSupportedEnumValues().isEmpty()) {
            Preconditions.checkArgument(areaIdConfig.getSupportedEnumValues().contains(valueToSet),
                    "setProperty: value to set must exist in set of supported enum values. - "
                            + "property ID: %s area ID: %s supported enum values: %s",
                    VehiclePropertyIds.toString(carPropertyConfig.getPropertyId()),
                    toAreaIdString(carPropertyConfig.getPropertyId(), areaId),
                    areaIdConfig.getSupportedEnumValues());
        }
    }

    private static boolean isGreaterThanOrEqualTo(Class<?> clazz, Object left, Object right) {
        if (clazz.equals(Integer.class)) {
            return (Integer) left >= (Integer) right;
        } else if (clazz.equals(Long.class)) {
            return (Long) left >= (Long) right;
        } else if (clazz.equals(Float.class)) {
            return (Float) left >= (Float) right - EPSILON;
        }
        // We don't check for other type of properties.
        return true;
    }

    private static boolean isLessThanOrEqualTo(Class<?> clazz, Object left, Object right) {
        if (clazz.equals(Integer.class)) {
            return (Integer) left <= (Integer) right;
        } else if (clazz.equals(Long.class)) {
            return (Long) left <= (Long) right;
        } else if (clazz.equals(Float.class)) {
            return (Float) left <= (Float) right + EPSILON;
        }
        // We don't check for other type of properties.
        return true;
    }

    private static boolean isEqualTo(Class<?> clazz, Object left, Object right) {
        if (clazz.equals(Integer.class)) {
            return ((Integer) left).equals((Integer) right);
        } else if (clazz.equals(Long.class)) {
            return ((Long) left).equals((Long) right);
        } else if (clazz.equals(Float.class)) {
            return Math.abs((Float) left - (Float) right) < EPSILON;
        }
        // We don't check for other type of properties.
        return true;
    }

    private static void throwWithFilteredVendorErrorCode(ServiceSpecificException e)
            throws ServiceSpecificException {
        // ErrorCode SYNC_OP_LIMIT_TRY_AGAIN is CarService specific and does not exist in VHAL.
        if (e.errorCode == SYNC_OP_LIMIT_TRY_AGAIN) {
            throw e;
        }
        int vhalErrorCode = CarPropertyErrorCodes.getVhalSystemErrorCode(e.errorCode);
        ServiceSpecificException filteredException =
                new ServiceSpecificException(vhalErrorCode, e.getMessage());
        filteredException.setStackTrace(e.getStackTrace());
        throw filteredException;
    }
}
