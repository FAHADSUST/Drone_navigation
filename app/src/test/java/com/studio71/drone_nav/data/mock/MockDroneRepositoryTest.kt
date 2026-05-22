package com.studio71.drone_nav.data.mock

import app.cash.turbine.test
import com.studio71.drone_nav.domain.model.CommandError
import com.studio71.drone_nav.domain.model.CommandResult
import com.studio71.drone_nav.domain.model.FlightState
import com.studio71.drone_nav.domain.model.StickCommand
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class MockDroneRepositoryTest {

    private fun config() = MockSimConfig(
        takeoffAltitude = 1.2,
        takeoffClimbRate = 1.0,
        landingDescentRate = 1.0,
        maxHorizontalSpeed = 10.0,
    )

    @Test
    fun `full takeoff move and land cycle`() = runTest {
        val repo = MockDroneRepository(
            scope = backgroundScope,
            config = config(),
            tickInterval = 100.milliseconds,
            timeProvider = { testScheduler.currentTime },
        )

        // Starts connected and ready on the ground.
        assertEquals(FlightState.Ready, repo.flightState.value)
        assertEquals(0.0, repo.telemetry.value.altitude.agl, 1e-9)

        // Take off -> climbs to target altitude -> Flying.
        assertTrue(repo.takeOff().isSuccess)
        advanceTimeBy(2_000); runCurrent()
        assertEquals(FlightState.Flying, repo.flightState.value)
        assertEquals(1.2, repo.telemetry.value.altitude.agl, 0.05)

        // Enable virtual stick and push full forward pitch (yaw = 0 => moves North).
        assertTrue(repo.enableVirtualStick().isSuccess)
        assertTrue(repo.sendStick(StickCommand(pitch = 1.0, roll = 0.0, yaw = 0.0, throttle = 0.0)).isSuccess)
        advanceTimeBy(1_000); runCurrent()

        val moved = repo.telemetry.value
        assertTrue("expected to move North", moved.gps.latitude > config().homeLatitude)
        assertTrue("expected positive north velocity", moved.velocity.north > 0.0)
        // ~10 m/s for ~1 s.
        assertEquals(10.0, moved.velocity.north, 0.5)

        // Neutralise, then land -> descends to ground -> Landed.
        assertTrue(repo.sendStick(StickCommand.NEUTRAL).isSuccess)
        assertTrue(repo.land().isSuccess)
        advanceTimeBy(3_000); runCurrent()
        assertEquals(FlightState.Landed, repo.flightState.value)
        assertEquals(0.0, repo.telemetry.value.altitude.agl, 1e-6)
    }

    @Test
    fun `telemetry emits flight-state transitions in order`() = runTest {
        val repo = MockDroneRepository(
            scope = backgroundScope,
            config = config(),
            tickInterval = 100.milliseconds,
            timeProvider = { testScheduler.currentTime },
        )

        repo.flightState.test {
            assertEquals(FlightState.Ready, awaitItem())
            assertTrue(repo.takeOff().isSuccess)
            assertEquals(FlightState.TakingOff, awaitItem())
            advanceTimeBy(3_000); runCurrent()
            assertEquals(FlightState.Flying, awaitItem())
            cancelAndConsumeRemainingEvents()
        }
    }

    @Test
    fun `land is rejected while on the ground`() = runTest {
        val repo = MockDroneRepository(backgroundScope, config(), 100.milliseconds) { testScheduler.currentTime }
        val result = repo.land()
        assertTrue(result is CommandResult.Failure)
        assertEquals(CommandError.InvalidState, (result as CommandResult.Failure).error)
    }

    @Test
    fun `sendStick is rejected before virtual stick is enabled`() = runTest {
        val repo = MockDroneRepository(backgroundScope, config(), 100.milliseconds) { testScheduler.currentTime }
        repo.takeOff()
        advanceTimeBy(2_000); runCurrent()
        val result = repo.sendStick(StickCommand(pitch = 0.5, roll = 0.0, yaw = 0.0, throttle = 0.0))
        assertTrue(result is CommandResult.Failure)
        assertEquals(CommandError.VirtualStickNotEnabled, (result as CommandResult.Failure).error)
    }

    @Test
    fun `takeoff is rejected while already airborne`() = runTest {
        val repo = MockDroneRepository(backgroundScope, config(), 100.milliseconds) { testScheduler.currentTime }
        assertTrue(repo.takeOff().isSuccess)
        advanceTimeBy(2_000); runCurrent()
        val second = repo.takeOff()
        assertTrue(second is CommandResult.Failure)
        assertEquals(CommandError.InvalidState, (second as CommandResult.Failure).error)
    }
}


