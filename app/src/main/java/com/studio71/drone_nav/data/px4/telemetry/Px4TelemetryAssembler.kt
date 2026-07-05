package com.studio71.drone_nav.data.px4.telemetry

import com.divpundir.mavlink.api.MavMessage
import com.divpundir.mavlink.definitions.common.Attitude as MavAttitude
import com.divpundir.mavlink.definitions.common.GpsRawInt
import com.divpundir.mavlink.definitions.common.SysStatus
import com.divpundir.mavlink.definitions.standard.GlobalPositionInt
import com.studio71.drone_nav.domain.model.Altitude
import com.studio71.drone_nav.domain.model.Attitude
import com.studio71.drone_nav.domain.model.GpsFix
import com.studio71.drone_nav.domain.model.Telemetry
import com.studio71.drone_nav.domain.model.Velocity

/**
 * Folds the **stream** of MAVLink messages into a single [Telemetry] snapshot.
 *
 * MAVLink spreads one logical "telemetry" state across several messages arriving at different rates
 * (position, attitude, GPS, battery), so this holds the latest of each field and reassembles the
 * domain [Telemetry] whenever anything changes. Unknown fields keep their last value (starting from
 * [Telemetry.EMPTY]'s zeros), exactly how a ground station's HUD behaves.
 *
 * Not thread-safe by design: the transport feeds it from a single receive coroutine (P04).
 */
class Px4TelemetryAssembler(private val now: () -> Long = System::currentTimeMillis) {

    private var latitude = 0.0
    private var longitude = 0.0
    private var satellites = 0
    private var isRtkFixed = false
    private var agl = 0.0
    private var msl = 0.0
    private var pitch = 0.0
    private var roll = 0.0
    private var yaw = 0.0
    private var north = 0.0
    private var east = 0.0
    private var up = 0.0
    private var batteryPercent = 0

    /** Update internal state from one message and return the current assembled snapshot. */
    fun accept(message: MavMessage<*>): Telemetry {
        when (message) {
            is GlobalPositionInt -> {
                val (lat, lon) = MavTelemetryDecoder.position(message)
                latitude = lat
                longitude = lon
                val altitude = MavTelemetryDecoder.altitude(message)
                agl = altitude.agl
                msl = altitude.msl
                val velocity = MavTelemetryDecoder.velocity(message)
                north = velocity.north
                east = velocity.east
                up = velocity.up
            }

            is MavAttitude -> {
                val attitude = MavTelemetryDecoder.attitude(message)
                pitch = attitude.pitch
                roll = attitude.roll
                yaw = attitude.yaw
            }

            is GpsRawInt -> {
                satellites = MavTelemetryDecoder.satellites(message)
                isRtkFixed = MavTelemetryDecoder.isRtkFixed(message)
            }

            is SysStatus -> {
                batteryPercent = MavTelemetryDecoder.batteryPercent(message)
            }
        }
        return snapshot()
    }

    /** The current assembled telemetry (with a fresh timestamp). */
    fun snapshot(): Telemetry = Telemetry(
        gps = GpsFix(latitude = latitude, longitude = longitude, satellites = satellites, isRtkFixed = isRtkFixed),
        altitude = Altitude(agl = agl, msl = msl),
        attitude = Attitude(pitch = pitch, roll = roll, yaw = yaw),
        velocity = Velocity(north = north, east = east, up = up),
        batteryPercent = batteryPercent,
        timestampMillis = now(),
    )
}

