package com.studio71.drone_nav.domain.model

/**
 * A GPS position fix reported by the drone.
 *
 * @param latitude  WGS84 latitude in decimal degrees.
 * @param longitude WGS84 longitude in decimal degrees.
 * @param satellites number of satellites currently used in the fix. More satellites generally means a
 *                   more reliable position; most flight controllers require a minimum before takeoff.
 * @param isRtkFixed true when an RTK (Real-Time Kinematic) fix is active, giving centimetre-level
 *                   accuracy instead of the usual metre-level GPS accuracy.
 */
data class GpsFix(
    val latitude: Double,
    val longitude: Double,
    val satellites: Int,
    val isRtkFixed: Boolean,
)

