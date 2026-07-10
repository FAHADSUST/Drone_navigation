package com.studio71.drone_nav.di

/**
 * Which [com.studio71.drone_nav.domain.DroneRepository] implementation the app is using.
 * Switching between these at runtime is added in Step 07 (debug settings).
 */
enum class DataSource {
    /** Simulated drone — no hardware, no DJI SDK, no API key. Default. */
    MOCK,

    /** Real DJI MSDK V5 integration — arm64 device + connected aircraft. Added in Step 08. */
    DJI,

    /** PX4 flight stack over MAVLink/UDP — hardware-free against SITL. Added in Step P04. */
    PX4,
}

