package com.studio71.drone_nav.data.px4.mission

import com.divpundir.mavlink.api.MavEnumValue
import com.divpundir.mavlink.api.MavFrame
import com.divpundir.mavlink.api.MavMessage
import com.divpundir.mavlink.definitions.common.CommandAck
import com.divpundir.mavlink.definitions.common.CommandLong
import com.divpundir.mavlink.definitions.common.MavCmd
import com.divpundir.mavlink.definitions.common.MavMissionResult
import com.divpundir.mavlink.definitions.common.MavMissionType
import com.divpundir.mavlink.definitions.common.MavResult
import com.divpundir.mavlink.definitions.common.MissionAck
import com.divpundir.mavlink.definitions.common.MissionCurrent
import com.divpundir.mavlink.definitions.common.MissionItemInt
import com.divpundir.mavlink.definitions.common.MissionRequestInt
import com.divpundir.mavlink.definitions.common.MissionState
import com.studio71.drone_nav.data.px4.command.Px4Commander
import com.studio71.drone_nav.data.px4.transport.MavlinkMessage
import com.studio71.drone_nav.data.px4.transport.MavlinkTransport
import com.studio71.drone_nav.domain.model.CommandError
import com.studio71.drone_nav.domain.model.CommandResult
import com.studio71.drone_nav.domain.model.ConnectionState
import com.studio71.drone_nav.domain.model.Mission
import com.studio71.drone_nav.domain.model.Waypoint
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
class Px4MissionRunnerTest {

    private class FakeTransport : MavlinkTransport {
        val messagesFlow = MutableSharedFlow<MavlinkMessage>(extraBufferCapacity = 256)
        val sent = mutableListOf<MavMessage<*>>()
        override val messages: SharedFlow<MavlinkMessage> = messagesFlow
        override val connectionState: StateFlow<ConnectionState> = MutableStateFlow(ConnectionState.Connected)
        override val targetSystem: StateFlow<UByte?> = MutableStateFlow(1u)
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

    private fun mission() = Mission(
        name = "m",
        waypoints = listOf(
            Waypoint(47.397742, 8.545594, 30.0),
            Waypoint(47.397900, 8.545800, 35.0),
        ),
    )

    @Test
    fun `upload handshakes count request items ack then sends mission start`() = runTest {
        val transport = FakeTransport()
        val commander = Px4Commander(transport, { 1u }, timeoutMs = 10_000)
        val runner = Px4MissionRunner(transport, commander, targetSystem = { 1u }, scope = backgroundScope, timeoutMs = 10_000)

        val result = async { runner.uploadAndStart(mission()) }
        runCurrent()
        assertTrue(transport.sent.first() is com.divpundir.mavlink.definitions.common.MissionCount)

        transport.messagesFlow.emit(TestFrame(MissionRequestInt {
            seq = 0u
            missionType = MavEnumValue.of(MavMissionType.MISSION)
        }))
        runCurrent()
        transport.messagesFlow.emit(TestFrame(MissionRequestInt {
            seq = 1u
            missionType = MavEnumValue.of(MavMissionType.MISSION)
        }))
        runCurrent()

        transport.messagesFlow.emit(TestFrame(MissionAck {
            type = MavEnumValue.of(MavMissionResult.MAV_MISSION_ACCEPTED)
            missionType = MavEnumValue.of(MavMissionType.MISSION)
        }))
        runCurrent()

        transport.messagesFlow.emit(TestFrame(CommandAck {
            command = MavEnumValue.of(MavCmd.MISSION_START)
            this.result = MavEnumValue.of(com.divpundir.mavlink.definitions.common.MavResult.ACCEPTED)
        }))
        runCurrent()

        assertTrue(result.await().isSuccess)

        val items = transport.sent.filterIsInstance<MissionItemInt>()
        assertEquals(2, items.size)
        assertEquals(MavCmd.NAV_TAKEOFF, items[0].command.entry)
        assertEquals(MavCmd.NAV_WAYPOINT, items[1].command.entry)
        assertTrue(transport.sent.any { it is CommandLong && it.command.entry == MavCmd.MISSION_START })
    }

    @Test
    fun `mission ack denial is surfaced and mission start is not sent`() = runTest {
        val transport = FakeTransport()
        val commander = Px4Commander(transport, { 1u }, timeoutMs = 10_000)
        val runner = Px4MissionRunner(transport, commander, targetSystem = { 1u }, scope = backgroundScope, timeoutMs = 10_000)

        val result = async { runner.uploadAndStart(mission()) }
        runCurrent()

        transport.messagesFlow.emit(TestFrame(MissionRequestInt {
            seq = 0u
            missionType = MavEnumValue.of(MavMissionType.MISSION)
        }))
        runCurrent()
        transport.messagesFlow.emit(TestFrame(MissionRequestInt {
            seq = 1u
            missionType = MavEnumValue.of(MavMissionType.MISSION)
        }))
        runCurrent()

        transport.messagesFlow.emit(TestFrame(MissionAck {
            type = MavEnumValue.of(MavMissionResult.MAV_MISSION_DENIED)
            missionType = MavEnumValue.of(MavMissionType.MISSION)
        }))
        runCurrent()

        val failure = result.await() as CommandResult.Failure
        assertEquals(CommandError.SdkError, failure.error)
        assertFalse(transport.sent.any { it is CommandLong && it.command.entry == MavCmd.MISSION_START })
    }

    @Test
    fun `mission request timeout returns Timeout`() = runTest {
        val transport = FakeTransport()
        val commander = Px4Commander(transport, { 1u }, timeoutMs = 1_000)
        val runner = Px4MissionRunner(transport, commander, targetSystem = { 1u }, scope = backgroundScope, timeoutMs = 100)

        val result = async { runner.uploadAndStart(mission()) }
        runCurrent()
        advanceTimeBy(101)
        runCurrent()

        val failure = result.await() as CommandResult.Failure
        assertEquals(CommandError.Timeout, failure.error)
    }

    @Test
    fun `mission progress tracks current item and completion`() = runTest {
        val transport = FakeTransport()
        val commander = Px4Commander(transport, { 1u }, timeoutMs = 1_000)
        val runner = Px4MissionRunner(transport, commander, targetSystem = { 1u }, scope = backgroundScope, timeoutMs = 1_000)
        runCurrent() // start the progress collector

        transport.messagesFlow.emit(TestFrame(MissionCurrent {
            seq = 1u
            total = 3u
            missionState = MavEnumValue.of(MissionState.ACTIVE)
        }))
        runCurrent()
        assertEquals(1, runner.missionProgress.value.currentItem)
        assertEquals(3, runner.missionProgress.value.totalItems)
        assertTrue(runner.missionProgress.value.isActive)

        transport.messagesFlow.emit(TestFrame(MissionCurrent {
            seq = 2u
            total = 3u
            missionState = MavEnumValue.of(MissionState.COMPLETE)
        }))
        runCurrent()
        assertTrue(runner.missionProgress.value.isComplete)
    }

    @Test
    fun `abort mission switches to hold mode`() = runTest {
        val transport = FakeTransport()
        val commander = Px4Commander(transport, { 1u }, timeoutMs = 1_000)
        val runner = Px4MissionRunner(transport, commander, targetSystem = { 1u }, scope = backgroundScope, timeoutMs = 1_000)
        runCurrent()

        // Seed "active" progress first.
        transport.messagesFlow.emit(TestFrame(MissionCurrent {
            seq = 0u
            total = 2u
            missionState = MavEnumValue.of(MissionState.ACTIVE)
        }))
        runCurrent()
        assertTrue(runner.missionProgress.value.isActive)

        val result = async { runner.abortMission() }
        runCurrent()
        transport.messagesFlow.emit(TestFrame(CommandAck {
            command = MavEnumValue.of(MavCmd.DO_SET_MODE)
            this.result = MavEnumValue.of(MavResult.ACCEPTED)
        }))
        runCurrent()

        assertTrue(result.await().isSuccess)
        assertFalse(runner.missionProgress.value.isActive)
        assertTrue(transport.sent.any { it is CommandLong && it.command.entry == MavCmd.DO_SET_MODE })
    }
}
