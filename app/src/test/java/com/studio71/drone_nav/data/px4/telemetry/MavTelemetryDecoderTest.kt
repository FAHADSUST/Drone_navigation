package com.studio71.drone_nav.data.px4.telemetry

import com.divpundir.mavlink.definitions.common.Attitude as MavAttitude
import com.divpundir.mavlink.definitions.common.GpsRawInt
import com.divpundir.mavlink.definitions.common.SysStatus
import com.divpundir.mavlink.definitions.standard.GlobalPositionInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Decodes **recorded MAVLink payload fixtures** (captured with `tools/mavlink-spike` `Fixtures.kt`)
 * into domain values. These tests only ever *decode* the bytes — never re-encode — so they prove the
 * byte-level decode + unit/frame conversions against fixed inputs, with no live SITL.
 *
 * Fixtures use Zurich home (47.3977420°, 8.5455940°), 30 m AGL / 488 m MSL, v = (1.0 N, -0.5 E, +2.0 up).
 */
class MavTelemetryDecoderTest {

    private fun hex(s: String): ByteArray =
        s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    // Recorded payloads (see tools/mavlink-spike/src/main/kotlin/com/studio71/mavspike/Fixtures.kt).
    private val globalPositionIntBytes = "40E201004C52401C44F4170540720700307500006400CEFF38FF2823"
    private val attitudeBytes = "40E2010000000000C3B8323EDB0FC93F"
    private val gpsRawIntRtkBytes = "15CD5B07000000004C52401C44F41705407207000000000000000000060E"
    private val gpsRawInt3dBytes = "15CD5B07000000004C52401C44F417054072070000000000000000000309"
    private val sysStatusBytes = "00000000000000000000000000007030F40100000000000000000000000057"
    private val heartbeatArmedBytes = "00000000020C810403"
    private val heartbeatDisarmedBytes = "00000000020C010303"

    @Test
    fun `GLOBAL_POSITION_INT decodes position, altitude and velocity with correct units`() {
        val m = GlobalPositionInt.deserialize(hex(globalPositionIntBytes))

        val (lat, lon) = MavTelemetryDecoder.position(m)
        assertEquals(47.3977420, lat, 1e-7)
        assertEquals(8.5455940, lon, 1e-7)

        val altitude = MavTelemetryDecoder.altitude(m)
        assertEquals(30.0, altitude.agl, 1e-9)   // relative_alt mm -> m
        assertEquals(488.0, altitude.msl, 1e-9)  // alt mm -> m

        val velocity = MavTelemetryDecoder.velocity(m)
        assertEquals(1.0, velocity.north, 1e-9)  // vx cm/s -> m/s
        assertEquals(-0.5, velocity.east, 1e-9)  // vy cm/s -> m/s
        assertEquals(2.0, velocity.up, 1e-9)     // vz is Down; up = -vz
    }

    @Test
    fun `ATTITUDE decodes radians to degrees with yaw normalised to 0-360`() {
        val m = MavAttitude.deserialize(hex(attitudeBytes))

        val attitude = MavTelemetryDecoder.attitude(m)
        assertEquals(0.0, attitude.roll, 1e-4)
        assertEquals(10.0, attitude.pitch, 1e-4)
        assertEquals(90.0, attitude.yaw, 1e-4)
    }

    @Test
    fun `negative yaw normalises into 0-360`() {
        // -90° (radians) should read as 270°.
        val m = MavAttitude { yaw = (-1.5707964).toFloat() }
        assertEquals(270.0, MavTelemetryDecoder.attitude(m).yaw, 1e-4)
    }

    @Test
    fun `GPS_RAW_INT reports satellites and RTK-fixed status`() {
        val rtk = GpsRawInt.deserialize(hex(gpsRawIntRtkBytes))
        assertEquals(14, MavTelemetryDecoder.satellites(rtk))
        assertTrue(MavTelemetryDecoder.isRtkFixed(rtk))

        val threeD = GpsRawInt.deserialize(hex(gpsRawInt3dBytes))
        assertEquals(9, MavTelemetryDecoder.satellites(threeD))
        assertFalse(MavTelemetryDecoder.isRtkFixed(threeD))
    }

    @Test
    fun `SYS_STATUS reports remaining battery percent`() {
        val m = SysStatus.deserialize(hex(sysStatusBytes))
        assertEquals(87, MavTelemetryDecoder.batteryPercent(m))
    }

    @Test
    fun `HEARTBEAT armed bit decodes from base_mode`() {
        val armed = com.divpundir.mavlink.definitions.minimal.Heartbeat.deserialize(hex(heartbeatArmedBytes))
        val disarmed = com.divpundir.mavlink.definitions.minimal.Heartbeat.deserialize(hex(heartbeatDisarmedBytes))
        assertTrue(MavTelemetryDecoder.isArmed(armed))
        assertFalse(MavTelemetryDecoder.isArmed(disarmed))
    }

    @Test
    fun `assembler folds a message stream into one Telemetry snapshot`() {
        val assembler = Px4TelemetryAssembler(now = { 42L })

        assembler.accept(GlobalPositionInt.deserialize(hex(globalPositionIntBytes)))
        assembler.accept(GpsRawInt.deserialize(hex(gpsRawIntRtkBytes)))
        assembler.accept(MavAttitude.deserialize(hex(attitudeBytes)))
        val telemetry = assembler.accept(SysStatus.deserialize(hex(sysStatusBytes)))

        // Position/altitude/velocity from GLOBAL_POSITION_INT.
        assertEquals(47.3977420, telemetry.gps.latitude, 1e-7)
        assertEquals(8.5455940, telemetry.gps.longitude, 1e-7)
        assertEquals(30.0, telemetry.altitude.agl, 1e-9)
        assertEquals(488.0, telemetry.altitude.msl, 1e-9)
        assertEquals(1.0, telemetry.velocity.north, 1e-9)
        // Satellites/RTK from GPS_RAW_INT (not GLOBAL_POSITION_INT).
        assertEquals(14, telemetry.gps.satellites)
        assertTrue(telemetry.gps.isRtkFixed)
        // Attitude from ATTITUDE.
        assertEquals(10.0, telemetry.attitude.pitch, 1e-4)
        assertEquals(90.0, telemetry.attitude.yaw, 1e-4)
        // Battery from SYS_STATUS.
        assertEquals(87, telemetry.batteryPercent)
        // Timestamp from the injected clock.
        assertEquals(42L, telemetry.timestampMillis)
    }
}

