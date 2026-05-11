package com.studio71.drone_nav.domain.model

/**
 * A single snapshot of live drone measurements ("telemetry" = remotely-measured data).
 * Emitted as a stream by [com.studio71.drone_nav.domain.DroneRepository.telemetry].
 *
 * @param gps current GPS fix.
 * @param altitude altitude in AGL and MSL.
 * @param attitude orientation (pitch/roll/yaw).
 * @param velocity 3D velocity.
 * @param batteryPercent remaining battery, 0..100.
 * @param timestampMillis when this snapshot was produced (epoch millis); used for freshness checks.
 */
data class Telemetry(
    val gps: GpsFix,
    val altitude: Altitude,
    val attitude: Attitude,
    val velocity: Velocity,
    val batteryPercent: Int,
    val timestampMillis: Long,
) {
    companion object {
        /** A zeroed telemetry snapshot, useful as an initial UI value before any data arrives. */
        val EMPTY = Telemetry(
            gps = GpsFix(latitude = 0.0, longitude = 0.0, satellites = 0, isRtkFixed = false),
            altitude = Altitude(agl = 0.0, msl = 0.0),
            attitude = Attitude(pitch = 0.0, roll = 0.0, yaw = 0.0),
            velocity = Velocity(north = 0.0, east = 0.0, up = 0.0),
            batteryPercent = 0,
            timestampMillis = 0L,
        )
    }
}

