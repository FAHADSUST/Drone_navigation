package com.studio71.drone_nav.data.mock

/**
 * Tunable parameters for the simulated drone. Defaults are sensible for a small quad.
 * Kept as a value type so tests can inject deterministic values.
 */
data class MockSimConfig(
    /** Home / start position (WGS84). Default: San Francisco. */
    val homeLatitude: Double = 37.7749,
    val homeLongitude: Double = -122.4194,
    /** Ground elevation at home, metres MSL (used to derive MSL from AGL). */
    val homeElevationMsl: Double = 15.0,
    /** Altitude (m AGL) the auto take-off climbs to before switching to Flying. */
    val takeoffAltitude: Double = 1.2,
    /** Climb rate during auto take-off, m/s. */
    val takeoffClimbRate: Double = 1.0,
    /** Descent rate during auto landing, m/s. */
    val landingDescentRate: Double = 0.6,
    /** Max horizontal speed a full stick deflection produces, m/s. */
    val maxHorizontalSpeed: Double = 10.0,
    /** Max vertical speed a full throttle deflection produces, m/s. */
    val maxVerticalSpeed: Double = 3.0,
    /** Max yaw rate a full yaw deflection produces, deg/s. */
    val maxYawRate: Double = 60.0,
    /** Max pitch/roll tilt shown for a full stick deflection, degrees (visual only). */
    val maxTiltDegrees: Double = 25.0,
    /** Simulated satellite count. */
    val satellites: Int = 14,
    /** Whether the simulated GPS reports an RTK-fixed solution. */
    val rtkFixed: Boolean = false,
    /** Starting battery percentage. */
    val startBatteryPercent: Int = 100,
    /** Battery drain rate, percent per second. */
    val batteryDrainPerSecond: Double = 0.02,
)

