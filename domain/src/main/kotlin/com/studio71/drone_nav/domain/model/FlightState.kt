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

    /**
     * Connected, on the ground, **armed** — motors are live and the aircraft can take off at any
     * moment. PX4 exposes arming as an explicit, safety-critical step before flight; DJI hides it
     * inside its take-off action. Modelling it here keeps that difference visible (see ADR-0007 /
     * docs/MAVLINK-NOTES.md). Backends that hide arming (mock/DJI) simply never enter this state.
     */
    Armed,

    /** Auto take-off in progress (climbing to the initial hover altitude). */
    TakingOff,

    /** Airborne and controllable (hovering or moving). */
    Flying,

    /** Auto landing in progress (descending to touch down). */
    Landing,

    /** On the ground after a landing, motors stopping/stopped. */
    Landed,
}

