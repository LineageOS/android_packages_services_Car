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

package com.android.wm.shell.automotive

import android.car.Car
import android.car.app.CarActivityManager
import android.car.content.pm.CarPackageManager
import android.content.Context
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.automotive.CarWmShellProtoLogGroups.CAR_WM_SHELL
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.dagger.WMSingleton
import com.android.wm.shell.shared.annotations.ShellMainThread
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Represents the connection state of the Car Service.
 */
sealed class CarServiceState {
    object Disconnected : CarServiceState()
    object Connecting : CarServiceState()
    data class Connected(
        val car: Car,
        val carPackageManager: CarPackageManager,
        val carActivityManager: CarActivityManager
    ) : CarServiceState()
}

/**
 * A centralized provider for the Car Service connection in the WM Shell.
 *
 * This class manages a single, shared connection to the [Car] service and exposes
 * key managers ([CarPackageManager], [CarActivityManager]) once they are ready.
 *
 * By centralizing the connection, it:
 * 1. Eliminates redundant [Car.createCar] calls across different shell components.
 * 2. Ensures thread safety by executing connection lifecycle events on the Shell Main Thread.
 */
@WMSingleton
class CarServiceProvider @Inject constructor(
    private val context: Context,
    @ShellMainThread private val mainExecutor: ShellExecutor
) : AutoShellInitializable {

    private val _connectionState = MutableStateFlow<CarServiceState>(CarServiceState.Disconnected)
    val connectionState: StateFlow<CarServiceState> = _connectionState.asStateFlow()

    /**
     * Returns whether the Car Service is currently connected and ready.
     */
    val isCarReady: Boolean
        get() = connectionState.value is CarServiceState.Connected

    /**
     * The [CarPackageManager] instance, available only when [isCarReady] is true.
     */
    val carPackageManager: CarPackageManager?
        get() = (connectionState.value as? CarServiceState.Connected)?.carPackageManager

    /**
     * The [CarActivityManager] instance, available only when [isCarReady] is true.
     */
    val carActivityManager: CarActivityManager?
        get() = (connectionState.value as? CarServiceState.Connected)?.carActivityManager

    private val listeners = mutableListOf<CarServiceListener>()

    override fun initialize() {
        ProtoLog.i(CAR_WM_SHELL, "Initializing CarServiceProvider")
        _connectionState.value = CarServiceState.Connecting
        Car.createCar(context, null, Car.CAR_WAIT_TIMEOUT_DO_NOT_WAIT) { car, ready ->
            // Ensure connection state updates and listener notifications happen on the
            // Shell Main Thread
            mainExecutor.execute {
                if (isCarReady == ready) {
                    ProtoLog.v(CAR_WM_SHELL, "Car service connection ready: %b", ready)
                    return@execute
                }
                if (ready) {
                    val packageManager = car.getCarManager(Car.PACKAGE_SERVICE) as CarPackageManager
                    val activityManager = car.getCarManager(
                        Car.CAR_ACTIVITY_SERVICE
                    ) as CarActivityManager
                    _connectionState.value = CarServiceState.Connected(
                        car,
                        packageManager,
                        activityManager
                    )
                } else {
                    _connectionState.value = CarServiceState.Disconnected
                }
                notifyListeners(ready)
            }
        }
    }

    /**
     * Registers a [CarServiceListener] to receive connection updates.
     *
     * Upon registration, the listener will immediately receive a callback with the current
     * connection state.
     *
     * Note: Callbacks are guaranteed to be executed on the Shell Main Thread.
     */
    fun addListener(listener: CarServiceListener) {
        listeners.add(listener)
        // Immediately notify about current state
        listener.onCarServiceConnectionChanged(isCarReady)
    }

    /**
     * Unregisters a [CarServiceListener].
     */
    fun removeListener(listener: CarServiceListener) {
        listeners.remove(listener)
    }

    private fun notifyListeners(isConnected: Boolean) {
        listeners.forEach { it.onCarServiceConnectionChanged(isConnected) }
    }

    /**
     * Listener interface to observe Car Service connection changes.
     */
    interface CarServiceListener {
        /**
         * Called when the Car Service connection status changes.
         *
         * This callback is guaranteed to be executed on the Shell Main Thread.
         *
         * @param isConnected true if the Car Service is connected and managers are ready, false otherwise.
         */
        fun onCarServiceConnectionChanged(isConnected: Boolean)
    }
}
