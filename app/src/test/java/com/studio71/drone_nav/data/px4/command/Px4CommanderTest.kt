package com.studio71.drone_nav.data.px4.command

import com.divpundir.mavlink.api.MavEnumValue
import com.divpundir.mavlink.api.MavFrame
import com.divpundir.mavlink.api.MavMessage
import com.divpundir.mavlink.definitions.common.CommandAck
import com.divpundir.mavlink.definitions.common.MavCmd
import com.divpundir.mavlink.definitions.common.MavResult
import com.studio71.drone_nav.data.px4.transport.MavlinkMessage
import com.studio71.drone_nav.data.px4.transport.MavlinkTransport
import com.studio71.drone_nav.domain.model.CommandError
import com.studio71.drone_nav.domain.model.CommandResult
import com.studio71.drone_nav.domain.model.ConnectionState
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
class Px4CommanderTest {

    private class FakeTransport(system: UByte? = 1u) : MavlinkTransport {
        val messagesFlow = MutableSharedFlow<MavlinkMessage>(extraBufferCapacity = 64)
        val targetSystemFlow = MutableStateFlow(system)
        val sent = mutableListOf<MavMessage<*>>()
        override val messages: SharedFlow<MavlinkMessage> = messagesFlow
        override val connectionState = MutableStateFlow(ConnectionState.Connected)
        override val targetSystem: StateFlow<UByte?> = targetSystemFlow
        override fun start() {}
        override fun stop() {}
        override suspend fun <T : MavMessage<T>> send(message: T): Boolean {
            sent.add(message)
            return true
        }
    }

    private class TestFrame(private val msg: MavMessage<*>) : MavFrame<MavMessage<*>> {
        override val sequence: UByte = 0u
        override val systemId: UByte = 1u
        override val componentId: UByte = 1u
        override val message: MavMessage<*> = msg
        override val checksum: UShort = 0u
    }

    private fun ackFrame(command: MavCmd, result: MavResult) = TestFrame(
        CommandAck {
            this.command = MavEnumValue.of(command)
            this.result = MavEnumValue.of(result)
        },
    )

    @Test
    fun `arm succeeds on ACCEPTED ack and sends a COMMAND_LONG`() = runTest {
        val transport = FakeTransport()
        val commander = Px4Commander(transport, { transport.targetSystem.value }, timeoutMs = 5_000)

        val result = async { commander.arm() }
        runCurrent() // onSubscription sends before we reply
        assertEquals(1, transport.sent.size)

        transport.messagesFlow.emit(ackFrame(MavCmd.COMPONENT_ARM_DISARM, MavResult.ACCEPTED))
        runCurrent()
        assertTrue(result.await().isSuccess)
    }

    @Test
    fun `takeoff times out when no ack arrives`() = runTest {
        val transport = FakeTransport()
        val commander = Px4Commander(transport, { transport.targetSystem.value }, timeoutMs = 3_000)

        val result = async { commander.takeoff() }
        runCurrent()
        advanceTimeBy(3_001)
        runCurrent()

        val r = result.await()
        assertFalse(r.isSuccess)
        assertEquals(CommandError.Timeout, (r as CommandResult.Failure).error)
    }

    @Test
    fun `denied ack maps to a failure`() = runTest {
        val transport = FakeTransport()
        val commander = Px4Commander(transport, { transport.targetSystem.value }, timeoutMs = 5_000)

        val result = async { commander.arm() }
        runCurrent()
        transport.messagesFlow.emit(ackFrame(MavCmd.COMPONENT_ARM_DISARM, MavResult.DENIED))
        runCurrent()

        val r = result.await()
        assertFalse(r.isSuccess)
        assertEquals(CommandError.SdkError, (r as CommandResult.Failure).error)
    }

    @Test
    fun `an ack for a different command is ignored`() = runTest {
        val transport = FakeTransport()
        val commander = Px4Commander(transport, { transport.targetSystem.value }, timeoutMs = 5_000)

        val result = async { commander.land() }
        runCurrent()
        // Wrong command ack first — must be ignored.
        transport.messagesFlow.emit(ackFrame(MavCmd.COMPONENT_ARM_DISARM, MavResult.ACCEPTED))
        runCurrent()
        // Correct ack.
        transport.messagesFlow.emit(ackFrame(MavCmd.NAV_LAND, MavResult.ACCEPTED))
        runCurrent()

        assertTrue(result.await().isSuccess)
    }

    @Test
    fun `no discovered system fails as NotConnected without sending`() = runTest {
        val transport = FakeTransport(system = null)
        val commander = Px4Commander(transport, { transport.targetSystem.value })

        val r = commander.arm()
        assertFalse(r.isSuccess)
        assertEquals(CommandError.NotConnected, (r as CommandResult.Failure).error)
        assertTrue(transport.sent.isEmpty())
    }
}

