package com.studio71.mavspike

import com.divpundir.mavlink.api.MavBitmaskValue
import com.divpundir.mavlink.api.MavEnumValue
import com.divpundir.mavlink.api.MavMessage
import com.divpundir.mavlink.definitions.common.Attitude
import com.divpundir.mavlink.definitions.common.GpsFixType
import com.divpundir.mavlink.definitions.common.GpsRawInt
import com.divpundir.mavlink.definitions.common.SysStatus
import com.divpundir.mavlink.definitions.minimal.Heartbeat
import com.divpundir.mavlink.definitions.minimal.MavAutopilot
import com.divpundir.mavlink.definitions.minimal.MavModeFlag
import com.divpundir.mavlink.definitions.minimal.MavState
import com.divpundir.mavlink.definitions.minimal.MavType
import com.divpundir.mavlink.definitions.standard.GlobalPositionInt

/**
 * Fixture generator for the app's telemetry-decode tests (step P03).
 *
 * Builds a handful of MAVLink messages with known field values and prints the **serialized v2
 * payload bytes** as hex. Those hex strings are pasted as literal "recorded fixtures" into
 * `MavTelemetryDecoderTest`, which only ever *decodes* them (never re-encodes) — so the test proves
 * byte-level decoding + unit conversions against fixed inputs, with no live SITL.
 *
 * Run with:
 *   ./gradlew installDist
 *   java -cp "build/install/mavlink-spike/lib/[all-jars]" com.studio71.mavspike.FixturesKt
 */
private fun hex(message: MavMessage<*>): String =
    message.serializeV2().joinToString("") { "%02X".format(it) }

fun main() {
    // GLOBAL_POSITION_INT (33): Zurich home, 30 m AGL / 488 m MSL, v=(1.0 N, -0.5 E, +2.0 up).
    val globalPosition = GlobalPositionInt {
        timeBootMs = 123_456u
        lat = 473_977_420       // 47.3977420°
        lon = 85_455_940        //  8.5455940°
        alt = 488_000           // 488.000 m MSL
        relativeAlt = 30_000    //  30.000 m AGL
        vx = 100                //  1.00 m/s North  (int16 cm/s)
        vy = -50                // -0.50 m/s East
        vz = -200               // -2.00 m/s Down -> +2.00 m/s up
        hdg = 9_000u            // 90.00°           (uint16 cdeg)
    }

    // ATTITUDE (30): level roll, ~10° pitch up, 90° yaw (East).
    val attitude = Attitude {
        timeBootMs = 123_456u
        roll = 0f
        pitch = 0.17453293f     // 10°
        yaw = 1.5707964f        // 90°
    }

    // GPS_RAW_INT (24): RTK-fixed, 14 satellites.
    val gpsRtk = GpsRawInt {
        timeUsec = 123_456_789uL
        fixType = MavEnumValue.of(GpsFixType.RTK_FIXED)
        lat = 473_977_420
        lon = 85_455_940
        alt = 488_000
        satellitesVisible = 14u
    }

    // GPS_RAW_INT (24): plain 3D fix, 9 satellites (not RTK).
    val gps3d = GpsRawInt {
        timeUsec = 123_456_789uL
        fixType = MavEnumValue.of(GpsFixType._3D_FIX)
        lat = 473_977_420
        lon = 85_455_940
        alt = 488_000
        satellitesVisible = 9u
    }

    // SYS_STATUS (1): 87% battery.
    val sysStatus = SysStatus {
        batteryRemaining = 87              // int8 percent
        voltageBattery = 12_400u           // 12.4 V (not mapped, just realistic)
        currentBattery = 500               // 5.0 A
    }

    // HEARTBEAT (0): armed vehicle (SAFETY_ARMED set).
    val heartbeatArmed = Heartbeat {
        type = MavEnumValue.of(MavType.QUADROTOR)
        autopilot = MavEnumValue.of(MavAutopilot.PX4)
        baseMode = MavBitmaskValue.of(MavModeFlag.SAFETY_ARMED, MavModeFlag.CUSTOM_MODE_ENABLED)
        systemStatus = MavEnumValue.of(MavState.ACTIVE)
        mavlinkVersion = 3u
    }

    // HEARTBEAT (0): disarmed vehicle (SAFETY_ARMED clear).
    val heartbeatDisarmed = Heartbeat {
        type = MavEnumValue.of(MavType.QUADROTOR)
        autopilot = MavEnumValue.of(MavAutopilot.PX4)
        baseMode = MavBitmaskValue.of(MavModeFlag.CUSTOM_MODE_ENABLED)
        systemStatus = MavEnumValue.of(MavState.STANDBY)
        mavlinkVersion = 3u
    }

    println("GLOBAL_POSITION_INT = ${hex(globalPosition)}")
    println("ATTITUDE            = ${hex(attitude)}")
    println("GPS_RAW_INT_RTK     = ${hex(gpsRtk)}")
    println("GPS_RAW_INT_3D      = ${hex(gps3d)}")
    println("SYS_STATUS          = ${hex(sysStatus)}")
    println("HEARTBEAT_ARMED     = ${hex(heartbeatArmed)}")
    println("HEARTBEAT_DISARMED  = ${hex(heartbeatDisarmed)}")
}

