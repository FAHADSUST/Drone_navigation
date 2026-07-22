package com.studio71.drone_nav.data.px4

import com.divpundir.mavlink.api.MavEnumValue
import com.divpundir.mavlink.api.MavFrame
import com.divpundir.mavlink.api.MavMessage
import com.divpundir.mavlink.definitions.common.CommandAck
import com.divpundir.mavlink.definitions.common.GpsFixType
import com.divpundir.mavlink.definitions.common.GpsRawInt
import com.divpundir.mavlink.definitions.common.MavCmd
import com.divpundir.mavlink.definitions.common.MavResult
import com.divpundir.mavlink.definitions.common.SysStatus
import com.divpundir.mavlink.definitions.standard.GlobalPositionInt
import com.studio71.drone_nav.data.px4.telemetry.Px4TelemetryAssembler
import com.studio71.drone_nav.data.px4.transport.MavlinkMessage
import com.studio71.drone_nav.data.px4.transport.MavlinkTransport
import com.studio71.drone_nav.domain.model.CommandError
import com.studio71.drone_nav.domain.model.CommandResult
import com.studio71.drone_nav.domain.model.ConnectionState
import com.studio71.drone_nav.domain.model.FlightState
import com.studio71.drone_nav.domain.model.StickCommand
import com.studio71.drone_nav.domain.model.Telemetry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class Px4DroneRepositoryTest {

    /** Minimal MavFrame wrapper so tests can hand the repository a decoded message. */
    private class TestFrame(private val msg: MavMessage<*>) : MavFrame<MavMessage<*>> {
        override val sequence: UByte = 0u
        override val systemId: UByte = 1u
        override val componentId: UByte = 1u
        override val message: MavMessage<*> = msg
        override val checksum: UShort = 0u
    }

    /** In-memory transport double — no socket, with configurable command ACK behaviour. */
    private class FakeTransport(
        private val modeResult: MavResult = MavResult.ACCEPTED,
        private val armResult: MavResult = MavResult.ACCEPTED,
        private val takeoffResult: MavResult = MavResult.ACCEPTED,
        private val landResult: MavResult = MavResult.ACCEPTED,
    ) : MavlinkTransport {
        val messagesFlow = MutableSharedFlow<MavlinkMessage>(extraBufferCapacity = 128)
        val connectionFlow = MutableStateFlow(ConnectionState.Disconnected)
        override val messages: SharedFlow<MavlinkMessage> = messagesFlow
        override val connectionState: StateFlow<ConnectionState> = connectionFlow
        override val targetSystem = MutableStateFlow<UByte?>(1u)
        var started = false
        var stopped = false

        override fun start() { started = true }
        override fun stop() { stopped = true }

        override suspend fun <T : MavMessage<T>> send(message: T): Boolean {
            if (message is com.divpundir.mavlink.definitions.common.CommandLong) {
                val result = when (message.command.entry) {
                    MavCmd.DO_SET_MODE -> modeResult
                    MavCmd.COMPONENT_ARM_DISARM -> armResult
                    MavCmd.NAV_TAKEOFF -> takeoffResult
                    MavCmd.NAV_LAND -> landResult
                    else -> null
                }
                if (result != null) {
                    messagesFlow.tryEmit(
                        TestFrame(
                            CommandAck {
                                command = MavEnumValue.of(message.command.entry!!)
                                this.result = MavEnumValue.of(result)
                            },
                        ),
                    )
                }
            }
            return true
        }
    }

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

        transport.messagesFlow.emit(
            TestFrame(
                GlobalPositionInt {
                    lat = 473_977_420
                    lon = 85_455_940
                    alt = 488_000
                    relativeAlt = 30_000
                    vx = 100
                },
            ),
        )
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
    fun `takeoff is blocked by low battery safety rule`() = runTest {
        val transport = FakeTransport()
        val repo = Px4DroneRepository(transport, backgroundScope)
        transport.connectionFlow.value = ConnectionState.Connected
        runCurrent()

        // Enough satellites, but battery below safety threshold.
        transport.messagesFlow.emit(TestFrame(GpsRawInt {
            fixType = MavEnumValue.of(GpsFixType._3D_FIX)
            satellitesVisible = 12u
        }))
        transport.messagesFlow.emit(TestFrame(SysStatus { batteryRemaining = 10 }))
        runCurrent()

        val result = repo.takeOff() as CommandResult.Failure
        assertEquals(CommandError.SafetyBlocked, result.error)
        assertTrue(result.message.contains("battery"))
    }

    @Test
    fun `takeoff is blocked by low satellites safety rule`() = runTest {
        val transport = FakeTransport()
        val repo = Px4DroneRepository(transport, backgroundScope)
        transport.connectionFlow.value = ConnectionState.Connected
        runCurrent()

        // Enough battery, but satellites below safety threshold.
        transport.messagesFlow.emit(TestFrame(SysStatus { batteryRemaining = 95 }))
        transport.messagesFlow.emit(TestFrame(GpsRawInt {
            fixType = MavEnumValue.of(GpsFixType._3D_FIX)
            satellitesVisible = 5u
        }))
        runCurrent()

        val result = repo.takeOff() as CommandResult.Failure
        assertEquals(CommandError.SafetyBlocked, result.error)
        assertTrue(result.message.contains("satellites"))
    }

    @Test
    fun `pre-arm denial from PX4 is surfaced`() = runTest {
        val transport = FakeTransport(armResult = MavResult.DENIED)
        val repo = Px4DroneRepository(transport, backgroundScope)
        transport.connectionFlow.value = ConnectionState.Connected
        runCurrent()

        // Satisfy domain safety checks so the failure comes from arming ACK.
        transport.messagesFlow.emit(TestFrame(SysStatus { batteryRemaining = 95 }))
        transport.messagesFlow.emit(TestFrame(GpsRawInt {
            fixType = MavEnumValue.of(GpsFixType._3D_FIX)
            satellitesVisible = 12u
        }))
        runCurrent()

        val result = repo.takeOff() as CommandResult.Failure
        assertEquals(CommandError.SdkError, result.error)
    }

    @Test
    fun `stick climb is blocked above max altitude`() = runTest {
        val transport = FakeTransport()
        val repo = Px4DroneRepository(transport, backgroundScope)
        transport.connectionFlow.value = ConnectionState.Connected
        runCurrent()

        // Enable offboard first.
        val enable = async { repo.enableVirtualStick() }
        advanceTimeBy(600)
        runCurrent()
        assertTrue(enable.await().isSuccess)

        // Simulate already above altitude ceiling (130 m AGL).
        transport.messagesFlow.emit(TestFrame(GlobalPositionInt {
            lat = 473_977_420
            lon = 85_455_940
            relativeAlt = 130_000
        }))
        runCurrent()

        val result = repo.sendStick(StickCommand(pitch = 0.0, roll = 0.0, yaw = 0.0, throttle = 0.5))
        val failure = result as CommandResult.Failure
        assertEquals(CommandError.SafetyBlocked, failure.error)
        assertTrue(failure.message.contains("altitude"))
    }

    @Test
    fun `connection loss during offboard returns NotConnected`() = runTest {
        val transport = FakeTransport()
        val repo = Px4DroneRepository(transport, backgroundScope)
        transport.connectionFlow.value = ConnectionState.Connected
        runCurrent()

        val enable = async { repo.enableVirtualStick() }
        advanceTimeBy(600)
        runCurrent()
        assertTrue(enable.await().isSuccess)

        transport.connectionFlow.value = ConnectionState.Disconnected
        runCurrent()

        val result = repo.sendStick(StickCommand.NEUTRAL) as CommandResult.Failure
        assertEquals(CommandError.NotConnected, result.error)
    }

    @Test
    fun `commands are rejected while disconnected`() = runTest {
        val transport = FakeTransport()
        val repo = Px4DroneRepository(transport, backgroundScope)

        assertFalse(repo.takeOff().isSuccess)
        assertFalse(repo.land().isSuccess)
        assertFalse(repo.enableVirtualStick().isSuccess)
        assertFalse(repo.sendStick(StickCommand.NEUTRAL).isSuccess)
    }

    @Test
    fun `dispose stops the transport`() = runTest {
        val transport = FakeTransport()
        val repo = Px4DroneRepository(transport, backgroundScope)

        repo.dispose()
        assertTrue(transport.stopped)
    }
}

