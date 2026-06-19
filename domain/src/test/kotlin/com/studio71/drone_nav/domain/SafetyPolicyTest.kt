package com.studio71.drone_nav.domain

import com.studio71.drone_nav.domain.model.Altitude
import com.studio71.drone_nav.domain.model.Attitude
import com.studio71.drone_nav.domain.model.CommandError
import com.studio71.drone_nav.domain.model.CommandResult
import com.studio71.drone_nav.domain.model.ConnectionState
import com.studio71.drone_nav.domain.model.GpsFix
import com.studio71.drone_nav.domain.model.HomePoint
import com.studio71.drone_nav.domain.model.StickCommand
import com.studio71.drone_nav.domain.model.Telemetry
import com.studio71.drone_nav.domain.model.Velocity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SafetyPolicyTest {

    private val limits = SafetyLimits(
        maxAltitudeAglMeters = 20.0,
        maxDistanceFromHomeMeters = 30.0,
        minSatellitesForTakeoff = 10,
        minBatteryPercentForTakeoff = 25,
        commandTimeoutMs = 100,
    )

    private fun telemetry(
        lat: Double = 37.0,
        lon: Double = -122.0,
        satellites: Int = 12,
        agl: Double = 5.0,
        battery: Int = 80,
    ): Telemetry = Telemetry(
        gps = GpsFix(lat, lon, satellites, isRtkFixed = false),
        altitude = Altitude(agl = agl, msl = 30.0 + agl),
        attitude = Attitude(0.0, 0.0, 0.0),
        velocity = Velocity(0.0, 0.0, 0.0),
        batteryPercent = battery,
        timestampMillis = 1L,
    )

    @Test
    fun `takeoff blocked when satellites below minimum`() {
        val violation = SafetyPolicy.takeOffViolation(telemetry(satellites = 7), limits)
        assertNotNull(violation)
        assertEquals(CommandError.SafetyBlocked, violation?.error)
    }

    @Test
    fun `takeoff blocked when battery below threshold`() {
        val violation = SafetyPolicy.takeOffViolation(telemetry(battery = 15), limits)
        assertNotNull(violation)
        assertEquals(CommandError.SafetyBlocked, violation?.error)
    }

    @Test
    fun `climb stick blocked above max altitude`() {
        val violation = SafetyPolicy.stickViolation(
            command = StickCommand(pitch = 0.0, roll = 0.0, yaw = 0.0, throttle = 0.3),
            telemetry = telemetry(agl = 25.0),
            homePoint = HomePoint(37.0, -122.0),
            limits = limits,
        )
        assertNotNull(violation)
        assertEquals(CommandError.SafetyBlocked, violation?.error)
    }

    @Test
    fun `horizontal stick blocked beyond max distance from home`() {
        val home = HomePoint(37.0, -122.0)
        // ~55 m north of home
        val t = telemetry(lat = 37.0005, lon = -122.0)
        val violation = SafetyPolicy.stickViolation(
            command = StickCommand(pitch = 0.4, roll = 0.0, yaw = 0.0, throttle = 0.0),
            telemetry = t,
            homePoint = home,
            limits = limits,
        )
        assertNotNull(violation)
        assertEquals(CommandError.SafetyBlocked, violation?.error)
    }

    @Test
    fun `neutral or safe commands pass`() {
        val allowedTakeoff = SafetyPolicy.takeOffViolation(telemetry(), limits)
        assertNull(allowedTakeoff)

        val allowedStick = SafetyPolicy.stickViolation(
            command = StickCommand.NEUTRAL,
            telemetry = telemetry(),
            homePoint = HomePoint(37.0, -122.0),
            limits = limits,
        )
        assertNull(allowedStick)
    }

    @Test
    fun `connection loss requires hover behavior`() {
        assertTrue(SafetyPolicy.shouldHoverOnConnectionLoss(ConnectionState.Disconnected))
        assertTrue(SafetyPolicy.shouldHoverOnConnectionLoss(ConnectionState.Connecting))
        assertTrue(!SafetyPolicy.shouldHoverOnConnectionLoss(ConnectionState.Connected))
    }

    @Test
    fun `command timeout returns null and maps to Timeout failure`() = runTest {
        val timed = SafetyPolicy.withCommandTimeout(limits) {
            delay(500)
            CommandResult.Success
        }
        assertNull(timed)

        val failure = SafetyPolicy.timeoutFailure("sendStick", limits)
        assertEquals(CommandError.Timeout, failure.error)
    }
}

