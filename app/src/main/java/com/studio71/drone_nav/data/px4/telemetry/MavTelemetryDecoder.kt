package com.studio71.drone_nav.data.px4.telemetry

import com.divpundir.mavlink.definitions.common.Attitude as MavAttitude
import com.divpundir.mavlink.definitions.common.ExtendedSysState
import com.divpundir.mavlink.definitions.common.GpsFixType
import com.divpundir.mavlink.definitions.common.GpsRawInt
import com.divpundir.mavlink.definitions.common.MavLandedState
import com.divpundir.mavlink.definitions.common.SysStatus
import com.divpundir.mavlink.definitions.minimal.Heartbeat
import com.divpundir.mavlink.definitions.minimal.MavModeFlag
import com.divpundir.mavlink.definitions.standard.GlobalPositionInt
import com.studio71.drone_nav.domain.model.Altitude
import com.studio71.drone_nav.domain.model.Attitude
import com.studio71.drone_nav.domain.model.GpsFix
import com.studio71.drone_nav.domain.model.Velocity

/**
 * Pure, stateless mappers from decoded MAVLink messages to the **existing** domain models. No new
 * domain types are introduced — that's the whole point of P03. Every unit/frame conversion lives here
 * (and only here), and is documented in `docs/MAVLINK-NOTES.md`.
 *
 * These functions are what the fixture-based unit tests exercise: raw bytes → library `deserialize`
 * → these mappers → expected domain values, with no live connection.
 */
object MavTelemetryDecoder {

    // GLOBAL_POSITION_INT (id 33) — the fused position/velocity estimate.

    /** (latitude, longitude) in decimal degrees. Raw fields are int32 **degrees × 1e7**. */
    fun position(m: GlobalPositionInt): Pair<Double, Double> =
        m.lat / 1e7 to m.lon / 1e7

    /**
     * Altitude in both frames, metres. Raw fields are int32 **millimetres**:
     * `alt` = MSL, `relativeAlt` = height above the home position (our AGL).
     */
    fun altitude(m: GlobalPositionInt): Altitude =
        Altitude(agl = m.relativeAlt / 1000.0, msl = m.alt / 1000.0)

    /**
     * Velocity in the domain's up-positive frame, m/s. Raw fields are int16 **cm/s in NED**
     * (`vx`=North, `vy`=East, `vz`=Down), so `up = -vz`.
     */
    fun velocity(m: GlobalPositionInt): Velocity = Velocity(
        north = m.vx / 100.0,
        east = m.vy / 100.0,
        up = -m.vz / 100.0,
    )

    // ATTITUDE (id 30) — body orientation in radians; domain wants degrees.

    /**
     * Orientation in degrees. Raw fields are **radians** in the body NED (aeronautical) frame:
     * roll +right, pitch +nose-up, yaw about the down axis. Yaw is normalised to `[0, 360)` with
     * 0 = North to match the domain contract.
     */
    fun attitude(m: MavAttitude): Attitude = Attitude(
        pitch = Math.toDegrees(m.pitch.toDouble()),
        roll = Math.toDegrees(m.roll.toDouble()),
        yaw = normalizeDegrees(Math.toDegrees(m.yaw.toDouble())),
    )

    // GPS_RAW_INT (id 24) — raw GNSS receiver status (fix quality + satellites).

    /** Satellites used in the fix. Raw `satellitesVisible` is uint8; **255 = unknown → 0**. */
    fun satellites(m: GpsRawInt): Int {
        val raw = m.satellitesVisible.toInt()
        return if (raw == UNKNOWN_SATELLITES) 0 else raw
    }

    /** True only for a fixed-integer RTK solution (centimetre accuracy). */
    fun isRtkFixed(m: GpsRawInt): Boolean = m.fixType.entry == GpsFixType.RTK_FIXED

    // SYS_STATUS (id 1) — system-wide status incl. battery.

    /** Remaining battery, 0..100. Raw `batteryRemaining` is int8 percent; **-1 = unknown → 0**. */
    fun batteryPercent(m: SysStatus): Int =
        m.batteryRemaining.toInt().let { if (it < 0) 0 else it }.coerceIn(0, 100)

    // HEARTBEAT (id 0) — the armed bit lives in base_mode.

    /** True when the vehicle is **armed** (motors live). Reads `MAV_MODE_FLAG_SAFETY_ARMED` (0x80). */
    fun isArmed(m: Heartbeat): Boolean = MavModeFlag.SAFETY_ARMED in m.baseMode.flags

    // EXTENDED_SYS_STATE (id 245) — landed/takeoff/in-air/landing phase.

    /** The vehicle's landed state, or null if undefined/unknown. Drives take-off/flying/landing. */
    fun landedState(m: ExtendedSysState): MavLandedState? =
        m.landedState.entry?.takeUnless { it == MavLandedState.UNDEFINED }

    private fun normalizeDegrees(deg: Double): Double = ((deg % 360.0) + 360.0) % 360.0

    private const val UNKNOWN_SATELLITES = 255
}

