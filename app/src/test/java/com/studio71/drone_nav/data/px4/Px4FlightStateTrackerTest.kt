package com.studio71.drone_nav.data.px4

import com.divpundir.mavlink.definitions.common.MavLandedState
import com.studio71.drone_nav.domain.model.FlightState
import org.junit.Assert.assertEquals
import org.junit.Test

class Px4FlightStateTrackerTest {

    @Test
    fun `full arming and flight progression`() {
        val t = Px4FlightStateTracker()

        assertEquals(FlightState.Disconnected, t.state())
        assertEquals(FlightState.Ready, t.onConnected(true))
        assertEquals(FlightState.Armed, t.onArmed(true))            // armed, still on ground
        assertEquals(FlightState.TakingOff, t.onLandedState(MavLandedState.TAKEOFF))
        assertEquals(FlightState.Flying, t.onLandedState(MavLandedState.IN_AIR))
        assertEquals(FlightState.Landing, t.onLandedState(MavLandedState.LANDING))
        // PX4 disarms on touchdown -> back to Ready.
        assertEquals(FlightState.Ready, t.onArmed(false))
    }

    @Test
    fun `armed on the ground reports Armed`() {
        val t = Px4FlightStateTracker()
        t.onConnected(true)
        assertEquals(FlightState.Armed, t.onArmed(true))            // landedState still null
        assertEquals(FlightState.Armed, t.onLandedState(MavLandedState.ON_GROUND))
    }

    @Test
    fun `disconnect clears stale flying state`() {
        val t = Px4FlightStateTracker()
        t.onConnected(true)
        t.onArmed(true)
        assertEquals(FlightState.Flying, t.onLandedState(MavLandedState.IN_AIR))

        assertEquals(FlightState.Disconnected, t.onConnected(false))
        // Reconnect: no longer armed/flying until fresh heartbeats say so.
        assertEquals(FlightState.Ready, t.onConnected(true))
    }
}

