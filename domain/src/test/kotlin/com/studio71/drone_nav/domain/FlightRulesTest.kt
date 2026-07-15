package com.studio71.drone_nav.domain

import com.studio71.drone_nav.domain.model.CommandError
import com.studio71.drone_nav.domain.model.FlightState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlightRulesTest {

    @Test
    fun `takeoff allowed only from ready or landed`() {
        assertTrue(FlightRules.canTakeOff(FlightState.Ready))
        assertTrue(FlightRules.canTakeOff(FlightState.Landed))
        assertTrue(FlightRules.canTakeOff(FlightState.Armed)) // PX4: already armed on the ground
        assertFalse(FlightRules.canTakeOff(FlightState.Flying))
        assertFalse(FlightRules.canTakeOff(FlightState.TakingOff))
        assertFalse(FlightRules.canTakeOff(FlightState.Landing))
        assertFalse(FlightRules.canTakeOff(FlightState.Disconnected))
    }

    @Test
    fun `landing allowed only while airborne`() {
        assertTrue(FlightRules.canLand(FlightState.Flying))
        assertTrue(FlightRules.canLand(FlightState.TakingOff))
        assertFalse(FlightRules.canLand(FlightState.Ready))
        assertFalse(FlightRules.canLand(FlightState.Armed)) // armed on the ground: disarm, don't "land"
        assertFalse(FlightRules.canLand(FlightState.Landed))
        assertFalse(FlightRules.canLand(FlightState.Disconnected))
    }

    @Test
    fun `violation helpers return failures with InvalidState`() {
        assertNull(FlightRules.takeOffViolation(FlightState.Ready))
        assertNull(FlightRules.landViolation(FlightState.Flying))

        val takeoff = FlightRules.takeOffViolation(FlightState.Flying)
        assertEquals(CommandError.InvalidState, takeoff?.error)

        val land = FlightRules.landViolation(FlightState.Ready)
        assertEquals(CommandError.InvalidState, land?.error)
    }
}

