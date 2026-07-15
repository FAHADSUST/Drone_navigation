package com.studio71.drone_nav.data.px4

import com.divpundir.mavlink.api.MavFrame
import com.divpundir.mavlink.api.MavMessage
import com.divpundir.mavlink.definitions.standard.GlobalPositionInt
import com.studio71.drone_nav.data.px4.telemetry.Px4TelemetryAssembler
import com.studio71.drone_nav.data.px4.transport.MavlinkMessage
import com.studio71.drone_nav.data.px4.transport.MavlinkTransport
import com.studio71.drone_nav.domain.model.ConnectionState
import com.studio71.drone_nav.domain.model.FlightState
import com.studio71.drone_nav.domain.model.Telemetry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class Px4DroneRepositoryTest {

    /** In-memory transport double — no socket, we push messages/connection states directly. */
    private class FakeTransport : MavlinkTransport {
        val messagesFlow = MutableSharedFlow<MavlinkMessage>(extraBufferCapacity = 64)
        val connectionFlow = MutableStateFlow(ConnectionState.Disconnected)
        override val messages: SharedFlow<MavlinkMessage> = messagesFlow
        override val connectionState: StateFlow<ConnectionState> = connectionFlow
        override val targetSystem = MutableStateFlow<UByte?>(null)
        var started = false
        var stopped = false
        override fun start() { started = true }
        override fun stop() { stopped = true }
        override suspend fun <T : com.divpundir.mavlink.api.MavMessage<T>> send(message: T): Boolean = true
    }

    /** Minimal MavFrame wrapper so tests can hand the repository a decoded message. */
    private class TestFrame(private val msg: MavMessage<*>) : MavFrame<MavMessage<*>> {
        override val sequence: UByte = 0u
        override val systemId: UByte = 1u
        override val componentId: UByte = 1u
        override val message: MavMessage<*> = msg
        override val checksum: UShort = 0u
    }

    private fun hex(s: String): ByteArray =
        s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private val globalPositionIntBytes = "40E201004C52401C44F4170540720700307500006400CEFF38FF2823"

    @Test
    fun `starts the transport and begins empty`() = runTest {
        val transport = FakeTransport()
        val repo = Px4DroneRepository(transport, backgroundScope)

        assertTrue(transport.started)
        assertEquals(Telemetry.EMPTY, repo.telemetry.value)
        assertEquals(FlightState.Disconnected, repo.flightState.value)
    }

    @Test
    fun `folds inbound messages into telemetry`() = runTest {
        val transport = FakeTransport()
        val repo = Px4DroneRepository(transport, backgroundScope, Px4TelemetryAssembler(now = { 7L }))
        runCurrent() // let the collector subscribe before we emit

        transport.messagesFlow.emit(TestFrame(GlobalPositionInt.deserialize(hex(globalPositionIntBytes))))
        runCurrent()

        val t = repo.telemetry.value
        assertEquals(47.3977420, t.gps.latitude, 1e-6)
        assertEquals(30.0, t.altitude.agl, 1e-9)
        assertEquals(1.0, t.velocity.north, 1e-9)
        assertEquals(7L, t.timestampMillis)
    }

    @Test
    fun `mirrors connection state into flight state`() = runTest {
        val transport = FakeTransport()
        val repo = Px4DroneRepository(transport, backgroundScope)
        runCurrent()

        transport.connectionFlow.value = ConnectionState.Connected
        runCurrent()
        assertEquals(FlightState.Ready, repo.flightState.value)
        assertEquals(ConnectionState.Connected, repo.connection.value)

        transport.connectionFlow.value = ConnectionState.Disconnected
        runCurrent()
        assertEquals(FlightState.Disconnected, repo.flightState.value)
    }

    @Test
    fun `commands are rejected while disconnected and offboard is not yet implemented`() = runTest {
        val transport = FakeTransport()
        val repo = Px4DroneRepository(transport, backgroundScope)

        // Disconnected: take-off/land blocked by the flight-state machine.
        assertFalse(repo.takeOff().isSuccess)
        assertFalse(repo.land().isSuccess)
        // Offboard control arrives in P06.
        assertFalse(repo.enableVirtualStick().isSuccess)
        assertFalse(repo.sendStick(com.studio71.drone_nav.domain.model.StickCommand.NEUTRAL).isSuccess)
    }

    @Test
    fun `dispose stops the transport`() = runTest {
        val transport = FakeTransport()
        val repo = Px4DroneRepository(transport, backgroundScope)

        repo.dispose()
        assertTrue(transport.stopped)
    }
}

