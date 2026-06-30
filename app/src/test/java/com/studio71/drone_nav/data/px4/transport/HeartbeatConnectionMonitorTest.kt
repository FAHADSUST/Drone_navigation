package com.studio71.drone_nav.data.px4.transport

import com.studio71.drone_nav.domain.model.ConnectionState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Verifies the heartbeat-timeout → [ConnectionState] logic deterministically with virtual time —
 * no socket, no live SITL. This is the piece of the PX4 transport that's worth unit-testing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HeartbeatConnectionMonitorTest {

    private fun TestMonitor(scheduler: () -> Long) = HeartbeatConnectionMonitor(
        timeoutMs = 3_000,
        checkIntervalMs = 500,
        now = scheduler,
    )

    @Test
    fun `starts Connecting before any heartbeat`() = runTest {
        val monitor = TestMonitor { testScheduler.currentTime }
        backgroundScope.launch { monitor.run() }
        runCurrent()

        assertEquals(ConnectionState.Connecting, monitor.state.value)

        // No heartbeat ever -> never promoted to Connected, so never times out to Disconnected.
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(ConnectionState.Connecting, monitor.state.value)
    }

    @Test
    fun `heartbeat connects, refresh keeps it, silence disconnects`() = runTest {
        val monitor = TestMonitor { testScheduler.currentTime }
        backgroundScope.launch { monitor.run() }
        runCurrent()

        // First heartbeat -> Connected.
        monitor.onHeartbeat()
        assertEquals(ConnectionState.Connected, monitor.state.value)

        // Within the timeout window, still Connected.
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(ConnectionState.Connected, monitor.state.value)

        // A refreshing heartbeat resets the clock; another 2 s stays Connected.
        monitor.onHeartbeat()
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(ConnectionState.Connected, monitor.state.value)

        // Now go silent past the timeout -> Disconnected.
        advanceTimeBy(3_500)
        runCurrent()
        assertEquals(ConnectionState.Disconnected, monitor.state.value)
    }

    @Test
    fun `reconnecting after a drop returns to Connected`() = runTest {
        val monitor = TestMonitor { testScheduler.currentTime }
        backgroundScope.launch { monitor.run() }
        runCurrent()

        monitor.onHeartbeat()
        advanceTimeBy(4_000)
        runCurrent()
        assertEquals(ConnectionState.Disconnected, monitor.state.value)

        // A fresh heartbeat brings it straight back.
        monitor.onHeartbeat()
        assertEquals(ConnectionState.Connected, monitor.state.value)
    }
}

