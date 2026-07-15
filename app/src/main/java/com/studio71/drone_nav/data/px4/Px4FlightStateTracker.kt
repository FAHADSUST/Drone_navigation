package com.studio71.drone_nav.data.px4

import com.divpundir.mavlink.definitions.common.MavLandedState
import com.studio71.drone_nav.domain.model.FlightState

/**
 * Derives the domain [FlightState] from PX4's two independent signals:
 *  - **armed** (from `HEARTBEAT` base_mode) — the safety-critical step DJI hides, modelled here as
 *    the [FlightState.Armed] ground state, and
 *  - **landed state** (from `EXTENDED_SYS_STATE`) — on-ground / take-off / in-air / landing.
 *
 * State machine (only meaningful while connected):
 * ```
 * disconnected                          -> Disconnected
 * connected, disarmed                   -> Ready
 * armed, on-ground/unknown              -> Armed
 * armed, taking off                     -> TakingOff
 * armed, in air                         -> Flying
 * armed, landing                        -> Landing
 * ```
 * (PX4 disarms automatically on touchdown, so post-landing naturally falls back to `Ready`.)
 *
 * Thread-safe: the repository updates it from two collectors that may run on different threads.
 */
class Px4FlightStateTracker {

    private var connected = false
    private var armed = false
    private var landedState: MavLandedState? = null

    @Synchronized
    fun onConnected(value: Boolean): FlightState {
        connected = value
        if (!value) {
            // Link lost: don't report a stale armed/flying state.
            armed = false
            landedState = null
        }
        return state()
    }

    @Synchronized
    fun onArmed(value: Boolean): FlightState {
        armed = value
        return state()
    }

    @Synchronized
    fun onLandedState(value: MavLandedState?): FlightState {
        landedState = value
        return state()
    }

    @Synchronized
    fun state(): FlightState = when {
        !connected -> FlightState.Disconnected
        !armed -> FlightState.Ready
        landedState == MavLandedState.TAKEOFF -> FlightState.TakingOff
        landedState == MavLandedState.LANDING -> FlightState.Landing
        landedState == MavLandedState.IN_AIR -> FlightState.Flying
        else -> FlightState.Armed // ON_GROUND / null / undefined while armed
    }
}

