package com.studio71.drone_nav.domain

import com.studio71.drone_nav.domain.model.CommandError
import com.studio71.drone_nav.domain.model.CommandResult
import com.studio71.drone_nav.domain.model.StickCommand
import com.studio71.drone_nav.domain.model.Telemetry
import com.studio71.drone_nav.domain.model.Velocity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainModelsTest {

    @Test
    fun `horizontal speed is the hypotenuse of north and east`() {
        val v = Velocity(north = 3.0, east = 4.0, up = -2.0)
        assertEquals(5.0, v.horizontalSpeed, 1e-9)
        assertEquals(-2.0, v.verticalSpeed, 1e-9)
    }

    @Test
    fun `neutral stick command is all zeros`() {
        assertEquals(StickCommand(0.0, 0.0, 0.0, 0.0), StickCommand.NEUTRAL)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `stick command rejects out-of-range axis`() {
        StickCommand(pitch = 1.5, roll = 0.0, yaw = 0.0, throttle = 0.0)
    }

    @Test
    fun `command result success and failure report correctly`() {
        assertTrue(CommandResult.Success.isSuccess)
        val f = CommandResult.failure(CommandError.InvalidState, "cannot land while landed")
        assertFalse(f.isSuccess)
        f as CommandResult.Failure
        assertEquals(CommandError.InvalidState, f.error)
    }

    @Test
    fun `empty telemetry is fully zeroed`() {
        val t = Telemetry.EMPTY
        assertEquals(0, t.gps.satellites)
        assertEquals(0.0, t.altitude.agl, 0.0)
        assertEquals(0, t.batteryPercent)
    }
}

