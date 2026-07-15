package com.studio71.drone_nav.data.px4.offboard

import com.divpundir.mavlink.api.MavEnumValue
import com.divpundir.mavlink.api.MavFrame
import com.divpundir.mavlink.api.MavMessage
import com.divpundir.mavlink.definitions.common.CommandAck
import com.divpundir.mavlink.definitions.common.CommandLong
import com.divpundir.mavlink.definitions.common.MavCmd
import com.divpundir.mavlink.definitions.common.MavResult
import com.divpundir.mavlink.definitions.common.PositionTargetTypemask
import com.divpundir.mavlink.definitions.common.SetPositionTargetLocalNed
import com.divpundir.mavlink.definitions.common.MavFrame as MavlinkFrameEnum
import com.studio71.drone_nav.data.px4.command.Px4Commander
import com.studio71.drone_nav.data.px4.transport.MavlinkMessage
import com.studio71.drone_nav.data.px4.transport.MavlinkTransport
import com.studio71.drone_nav.domain.model.ConnectionState
import com.studio71.drone_nav.domain.model.StickCommand
import kotlinx.coroutines.CoroutineScope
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
import kotlin.coroutines.EmptyCoroutineContext

@OptIn(ExperimentalCoroutinesApi::class)
class Px4OffboardControllerTest {

    private class FakeTransport : MavlinkTransport {
        val messagesFlow = MutableSharedFlow<MavlinkMessage>(extraBufferCapacity = 128)
        val connectionFlow = MutableStateFlow(ConnectionState.Connected)
        val sent = mutableListOf<MavMessage<*>>()
        override val messages: SharedFlow<MavlinkMessage> = messagesFlow
        override val connectionState: StateFlow<ConnectionState> = connectionFlow
        override val targetSystem = MutableStateFlow<UByte?>(1u)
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

    private fun setModeAck(result: MavResult) = TestFrame(
        CommandAck {
            command = MavEnumValue.of(MavCmd.DO_SET_MODE)
            this.result = MavEnumValue.of(result)
        },
    )

    private fun controller(transport: FakeTransport, scope: CoroutineScope) =
        Px4OffboardController(
            transport = transport,
            commander = Px4Commander(transport, { transport.targetSystem.value }, timeoutMs = 10_000),
            targetSystemProvider = { transport.targetSystem.value },
            scope = scope,
            streamIntervalMs = 10,
            warmupSetpoints = 2,
        )

    @Test
    fun `toSetpoint maps stick axes to body-frame velocities`() {
        val c = controller(FakeTransport(), CoroutineScope(EmptyCoroutineContext))
        val s = c.toSetpoint(StickCommand(pitch = 1.0, roll = 0.5, yaw = -1.0, throttle = 1.0))

        assertEquals(Px4OffboardController.MAX_HORIZONTAL_SPEED, s.vx, 1e-4f)   // full forward
        assertEquals(Px4OffboardController.MAX_HORIZONTAL_SPEED * 0.5f, s.vy, 1e-4f) // half right
        assertEquals(-Px4OffboardController.MAX_VERTICAL_SPEED, s.vz, 1e-4f)    // full climb -> Down negative
        assertEquals(-Px4OffboardController.MAX_YAW_RATE, s.yawRate, 1e-4f)     // full CCW
    }

    @Test
    fun `buildSetpoint uses BODY_NED and a velocity plus yaw-rate mask`() {
        val c = controller(FakeTransport(), CoroutineScope(EmptyCoroutineContext))
        val msg = c.buildSetpoint(1u, Px4OffboardController.VelocitySetpoint(5f, 2.5f, -3f, -1.5f))

        assertEquals(MavlinkFrameEnum.BODY_NED, msg.coordinateFrame.entry)
        assertEquals(5f, msg.vx, 1e-4f)
        assertEquals(2.5f, msg.vy, 1e-4f)
        assertEquals(-3f, msg.vz, 1e-4f)
        assertEquals(-1.5f, msg.yawRate, 1e-4f)

        val ignored = msg.typeMask.flags
        // Position, acceleration and absolute yaw are ignored...
        assertTrue(PositionTargetTypemask.X_IGNORE in ignored)
        assertTrue(PositionTargetTypemask.AZ_IGNORE in ignored)
        assertTrue(PositionTargetTypemask.YAW_IGNORE in ignored)
        // ...velocity and yaw-rate are used (not ignored).
        assertFalse(PositionTargetTypemask.VX_IGNORE in ignored)
        assertFalse(PositionTargetTypemask.YAW_RATE_IGNORE in ignored)
    }

    @Test
    fun `enable streams setpoints then enters offboard on accepted mode`() = runTest {
        val transport = FakeTransport()
        val c = controller(transport, backgroundScope)

        val result = async { c.enable() }
        advanceTimeBy(25) // warm-up (2 x 10 ms) plus a couple of stream ticks
        runCurrent()

        // Setpoints must already be streaming before the mode switch.
        assertTrue(transport.sent.any { it is SetPositionTargetLocalNed })

        transport.messagesFlow.emit(setModeAck(MavResult.ACCEPTED))
        runCurrent()

        assertTrue(result.await().isSuccess)
        assertTrue(c.isEnabled)
        assertTrue(transport.sent.any { it is CommandLong }) // the DO_SET_MODE
    }

    @Test
    fun `enable rejected leaves offboard disabled`() = runTest {
        val transport = FakeTransport()
        val c = controller(transport, backgroundScope)

        val result = async { c.enable() }
        advanceTimeBy(25)
        runCurrent()
        transport.messagesFlow.emit(setModeAck(MavResult.DENIED))
        runCurrent()

        assertFalse(result.await().isSuccess)
        assertFalse(c.isEnabled)
    }

    @Test
    fun `losing the connection disables offboard`() = runTest {
        val transport = FakeTransport()
        val c = controller(transport, backgroundScope)

        val result = async { c.enable() }
        advanceTimeBy(25)
        runCurrent()
        transport.messagesFlow.emit(setModeAck(MavResult.ACCEPTED))
        runCurrent()
        assertTrue(result.await().isSuccess)
        assertTrue(c.isEnabled)

        // Link drops -> the stream loop stops and offboard is marked disabled.
        transport.connectionFlow.value = ConnectionState.Disconnected
        advanceTimeBy(30)
        runCurrent()
        assertFalse(c.isEnabled)
    }
}


