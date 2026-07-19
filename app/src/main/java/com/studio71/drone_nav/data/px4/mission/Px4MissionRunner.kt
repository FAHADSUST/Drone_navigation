package com.studio71.drone_nav.data.px4.mission

import com.divpundir.mavlink.api.MavEnumValue
import com.divpundir.mavlink.definitions.common.MavCmd
import com.divpundir.mavlink.definitions.common.MavFrame
import com.divpundir.mavlink.definitions.common.MavMissionResult
import com.divpundir.mavlink.definitions.common.MavMissionType
import com.divpundir.mavlink.definitions.common.MissionAck
import com.divpundir.mavlink.definitions.common.MissionCurrent
import com.divpundir.mavlink.definitions.common.MissionItemInt
import com.divpundir.mavlink.definitions.common.MissionItemReached
import com.divpundir.mavlink.definitions.common.MissionRequest
import com.divpundir.mavlink.definitions.common.MissionRequestInt
import com.divpundir.mavlink.definitions.common.MissionState
import com.divpundir.mavlink.definitions.common.MissionCount
import com.studio71.drone_nav.data.px4.command.Px4Commander
import com.studio71.drone_nav.data.px4.offboard.Px4OffboardController
import com.studio71.drone_nav.data.px4.transport.MavlinkTransport
import com.studio71.drone_nav.domain.model.CommandError
import com.studio71.drone_nav.domain.model.CommandResult
import com.studio71.drone_nav.domain.model.Mission
import com.studio71.drone_nav.mission.MissionProgress
import com.studio71.drone_nav.mission.NativeMissionRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/**
 * MAVLink mission-protocol implementation for PX4:
 *
 * 1) send `MISSION_COUNT`
 * 2) respond to `MISSION_REQUEST_INT` / `MISSION_REQUEST` with `MISSION_ITEM_INT`
 * 3) wait for final `MISSION_ACK`
 * 4) start execution via `MAV_CMD_MISSION_START`
 * 5) track progress from `MISSION_CURRENT` / `MISSION_ITEM_REACHED`
 */
class Px4MissionRunner(
    private val transport: MavlinkTransport,
    private val commander: Px4Commander,
    private val targetSystem: () -> UByte?,
    scope: CoroutineScope,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
) : NativeMissionRunner {

    private val _missionProgress = MutableStateFlow(MissionProgress())
    override val missionProgress: StateFlow<MissionProgress> = _missionProgress.asStateFlow()

    init {
        // Keep a live view of mission execution state as reported by the flight stack.
        transport.messages
            .onEach { frame ->
                when (val m = frame.message) {
                    is MissionCurrent -> {
                        val total = m.total.toInt().takeIf { it > 0 } ?: _missionProgress.value.totalItems
                        val active = m.missionState.entry == MissionState.ACTIVE
                        val complete = m.missionState.entry == MissionState.COMPLETE
                        _missionProgress.value = _missionProgress.value.copy(
                            currentItem = m.seq.toInt(),
                            totalItems = total,
                            isActive = active,
                            isComplete = complete,
                        )
                    }
                    is MissionItemReached -> {
                        _missionProgress.value = _missionProgress.value.copy(currentItem = m.seq.toInt())
                    }
                }
            }
            .launchIn(scope)
    }

    override suspend fun uploadAndStart(mission: Mission): CommandResult {
        if (mission.waypoints.isEmpty()) {
            return CommandResult.failure(CommandError.InvalidState, "Mission has no waypoints")
        }
        val system = targetSystem()
            ?: return CommandResult.failure(CommandError.NotConnected, "No PX4 system discovered yet")

        val items = buildMissionItems(mission, system)
        val upload = upload(items, system)
        if (!upload.isSuccess) return upload

        _missionProgress.value = MissionProgress(
            currentItem = 0,
            totalItems = items.size,
            isActive = false,
            isComplete = false,
        )

        return commander.startMission(firstItem = 0f, lastItem = (items.lastIndex).toFloat())
    }

    override suspend fun abortMission(): CommandResult {
        // Always-available abort -> hold position.
        val hold = commander.setMode(
            Px4OffboardController.PX4_MAIN_MODE_AUTO,
            Px4OffboardController.PX4_SUB_MODE_AUTO_LOITER,
        )
        if (hold.isSuccess) {
            _missionProgress.value = _missionProgress.value.copy(isActive = false)
        }
        return hold
    }

    private suspend fun upload(items: List<MissionItemInt>, system: UByte): CommandResult {
        val count = MissionCount {
            targetSystem = system
            targetComponent = Px4Commander.AUTOPILOT_COMPONENT
            this.count = items.size.toUShort()
            missionType = MISSION_TYPE
        }

        if (!transport.send(count)) {
            return CommandResult.failure(CommandError.NotConnected, "Mission upload failed: no open MAVLink link")
        }

        // PX4 may request items out of order and may retry the same seq; both are valid.
        val sent = mutableSetOf<Int>()
        while (sent.size < items.size) {
            val req = awaitMissionRequest()
                ?: return CommandResult.failure(CommandError.Timeout, "Mission upload timed out waiting for MISSION_REQUEST")
            if (req.seq !in items.indices) {
                return CommandResult.failure(CommandError.SdkError, "Mission upload requested invalid seq ${req.seq}")
            }
            if (!transport.send(items[req.seq])) {
                return CommandResult.failure(CommandError.NotConnected, "Mission upload failed while sending seq ${req.seq}")
            }
            sent += req.seq
        }

        val ack = awaitMissionAck()
        val result = ack?.type?.entry
        return when (result) {
            MavMissionResult.MAV_MISSION_ACCEPTED -> CommandResult.Success
            null -> CommandResult.failure(CommandError.Timeout, "Mission upload timed out waiting for MISSION_ACK")
            else -> CommandResult.failure(CommandError.SdkError, "Mission upload rejected: $result")
        }
    }

    private suspend fun awaitMissionRequest(): MissionRequestLike? = withTimeoutOrNull(timeoutMs) {
        transport.messages
            .mapNotNull { frame ->
                when (val m = frame.message) {
                    is MissionRequestInt -> MissionRequestLike(seq = m.seq.toInt(), missionType = m.missionType)
                    is MissionRequest -> MissionRequestLike(seq = m.seq.toInt(), missionType = m.missionType)
                    else -> null
                }
            }
            .first { it.missionType.entry == MavMissionType.MISSION }
    }

    private suspend fun awaitMissionAck(): MissionAck? = withTimeoutOrNull(timeoutMs) {
        transport.messages
            .mapNotNull { it.message as? MissionAck }
            .first { it.missionType.entry == MavMissionType.MISSION }
    }

    private fun buildMissionItems(mission: Mission, system: UByte): List<MissionItemInt> =
        mission.waypoints.mapIndexed { index, wp ->
            MissionItemInt {
                targetSystem = system
                targetComponent = Px4Commander.AUTOPILOT_COMPONENT
                seq = index.toUShort()
                frame = FRAME_GLOBAL_RELATIVE_ALT_INT
                // If mission starts on ground, first item as TAKEOFF lets PX4 own the full mission flow.
                command = MavEnumValue.of(if (index == 0) MavCmd.NAV_TAKEOFF else MavCmd.NAV_WAYPOINT)
                current = 0u
                autocontinue = 1u
                x = (wp.latitude * 1e7).roundToInt()
                y = (wp.longitude * 1e7).roundToInt()
                z = wp.altitude.toFloat()
                missionType = MISSION_TYPE
            }
        }

    private data class MissionRequestLike(
        val seq: Int,
        val missionType: MavEnumValue<MavMissionType>,
    )

    companion object {
        const val DEFAULT_TIMEOUT_MS = 5_000L
        private val MISSION_TYPE = MavEnumValue.of(MavMissionType.MISSION)
        private val FRAME_GLOBAL_RELATIVE_ALT_INT = MavEnumValue.of(MavFrame.GLOBAL_RELATIVE_ALT_INT)
    }
}
