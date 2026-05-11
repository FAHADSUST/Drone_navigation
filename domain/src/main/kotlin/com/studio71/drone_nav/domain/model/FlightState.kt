package com.studio71.drone_nav.domain.model

/**
 * The aircraft's high-level flight state. Used as a state machine to reject invalid transitions
 * (e.g. you cannot land something that is not flying). Commands in [com.studio71.drone_nav.domain.DroneRepository]
 * are guarded against this.
 */
enum class FlightState {
    /** No aircraft connected (or connection lost). */
    Disconnected,

    /** Connected, on the ground, ready to take off. */
    Ready,

    /** Auto take-off in progress (climbing to the initial hover altitude). */
    TakingOff,

    /** Airborne and controllable (hovering or moving). */
    Flying,

    /** Auto landing in progress (descending to touch down). */
    Landing,

    /** On the ground after a landing, motors stopping/stopped. */
    Landed,
}

