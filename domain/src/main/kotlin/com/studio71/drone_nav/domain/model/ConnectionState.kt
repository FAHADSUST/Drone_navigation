package com.studio71.drone_nav.domain.model

/**
 * Connection state between the app and the aircraft link (remote controller + aircraft).
 * Kept separate from [FlightState]: you can be connected but not flying, etc.
 */
enum class ConnectionState {
    /** Nothing connected. */
    Disconnected,

    /** Link is coming up (SDK registering, product attaching). */
    Connecting,

    /** Aircraft is connected and telemetry is flowing. */
    Connected,
}

