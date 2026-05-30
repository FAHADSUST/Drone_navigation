package com.studio71.drone_nav.data.dji

import android.util.Log
import dji.sdk.keyvalue.value.common.LocationCoordinate2D
import dji.v5.common.callback.CommonCallbacks
import dji.v5.common.error.IDJIError
import dji.v5.manager.aircraft.simulator.InitializationSettings
import dji.v5.manager.aircraft.simulator.SimulatorManager
import dji.v5.manager.aircraft.simulator.SimulatorStatusListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Controls the **on-aircraft simulator** via MSDK V5 `SimulatorManager`. The simulator runs on a
 * real, connected aircraft and simulates flight physics/GPS so the drone won't actually take off —
 * it is a crash-avoidance tool, not a hardware-avoidance tool (that's what mock mode is for).
 *
 * Exposes an SDK-free [SimulatorStatus] flow. Confined to `data/dji/`. Verified against 5.15.0.
 */
class DjiSimulatorController {

    private val _status = MutableStateFlow(SimulatorStatus())
    val status: StateFlow<SimulatorStatus> = _status.asStateFlow()

    private val listener = SimulatorStatusListener {
        // Continuous updates while the simulator runs; confirm the Enabled phase.
        if (_status.value.phase != SimulatorPhase.Enabled) {
            _status.value = SimulatorStatus(SimulatorPhase.Enabled)
        }
    }

    init {
        runCatching {
            SimulatorManager.getInstance().addSimulatorStateListener(listener)
            if (SimulatorManager.getInstance().isSimulatorEnabled) {
                _status.value = SimulatorStatus(SimulatorPhase.Enabled)
            }
        }.onFailure { Log.w(TAG, "simulator init failed", it) }
    }

    /** Turn on the simulator starting at [latitude]/[longitude] with [satelliteCount] satellites. */
    fun enable(latitude: Double, longitude: Double, satelliteCount: Int) {
        _status.value = SimulatorStatus(SimulatorPhase.Enabling)
        runCatching {
            val settings = InitializationSettings.createInstance(
                LocationCoordinate2D(latitude, longitude),
                satelliteCount,
            )
            SimulatorManager.getInstance().enableSimulator(settings, object : CommonCallbacks.CompletionCallback {
                override fun onSuccess() {
                    _status.value = SimulatorStatus(SimulatorPhase.Enabled)
                }

                override fun onFailure(error: IDJIError) {
                    _status.value = SimulatorStatus(SimulatorPhase.Disabled, error.description())
                }
            })
        }.onFailure { _status.value = SimulatorStatus(SimulatorPhase.Disabled, it.message) }
    }

    /** Turn off the simulator. */
    fun disable() {
        _status.value = SimulatorStatus(SimulatorPhase.Disabling)
        runCatching {
            SimulatorManager.getInstance().disableSimulator(object : CommonCallbacks.CompletionCallback {
                override fun onSuccess() {
                    _status.value = SimulatorStatus(SimulatorPhase.Disabled)
                }

                override fun onFailure(error: IDJIError) {
                    // Still enabled if the disable failed.
                    _status.value = SimulatorStatus(SimulatorPhase.Enabled, error.description())
                }
            })
        }.onFailure { _status.value = SimulatorStatus(SimulatorPhase.Enabled, it.message) }
    }

    fun dispose() {
        runCatching { SimulatorManager.getInstance().removeSimulatorStateListener(listener) }
    }

    private companion object {
        const val TAG = "DjiSimulatorController"
    }
}

