package com.studio71.drone_nav.data.px4.command

import com.divpundir.mavlink.api.MavEnumValue
import com.divpundir.mavlink.definitions.common.CommandAck
import com.divpundir.mavlink.definitions.common.CommandLong
import com.divpundir.mavlink.definitions.common.MavCmd
import com.divpundir.mavlink.definitions.common.MavResult
import com.studio71.drone_nav.data.px4.transport.MavlinkTransport
import com.studio71.drone_nav.domain.model.CommandError
import com.studio71.drone_nav.domain.model.CommandResult
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Sends MAVLink commands as `COMMAND_LONG` and waits for the matching `COMMAND_ACK`, turning the
 * autopilot's [MavResult] into a domain [CommandResult]. Every command therefore either succeeds,
 * reports a concrete rejection reason, or times out — never a silent no-op.
 *
 * The ack is subscribed to **before** the command is sent (via [onSubscription]) so the acknowledgement
 * can never be missed in the race between send and receive.
 *
 * @param targetSystem the discovered vehicle system id (null until the first heartbeat).
 */
class Px4Commander(
    private val transport: MavlinkTransport,
    private val targetSystem: () -> UByte?,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val targetComponent: UByte = AUTOPILOT_COMPONENT,
) {
    /** Arm the vehicle (motors live). PX4 requires this before flight. */
    suspend fun arm(): CommandResult =
        sendCommand(MavCmd.COMPONENT_ARM_DISARM, "Arm", param1 = 1f)

    /** Disarm the vehicle. */
    suspend fun disarm(): CommandResult =
        sendCommand(MavCmd.COMPONENT_ARM_DISARM, "Disarm", param1 = 0f)

    /** Auto take-off to the vehicle's default take-off altitude (`MIS_TAKEOFF_ALT`), via NaN altitude. */
    suspend fun takeoff(): CommandResult =
        sendCommand(MavCmd.NAV_TAKEOFF, "Take off", param7 = Float.NaN)

    /** Auto land at the current position (PX4 disarms on touchdown). */
    suspend fun land(): CommandResult =
        sendCommand(MavCmd.NAV_LAND, "Land")

    /** Start the uploaded mission from [firstItem] to [lastItem] (inclusive). */
    suspend fun startMission(firstItem: Float = 0f, lastItem: Float = 0f): CommandResult =
        sendCommand(
            MavCmd.MISSION_START,
            "Start mission",
            param1 = firstItem,
            param2 = lastItem,
        )

    /**
     * Switch PX4 flight mode via `DO_SET_MODE`. [mainMode] is a PX4 custom **main** mode
     * (e.g. Offboard=6, Auto=4); [subMode] a sub-mode (e.g. Auto.Loiter=3).
     */
    suspend fun setMode(mainMode: Float, subMode: Float = 0f): CommandResult =
        sendCommand(
            MavCmd.DO_SET_MODE, "Set flight mode",
            param1 = MAV_MODE_FLAG_CUSTOM_MODE_ENABLED,
            param2 = mainMode,
            param3 = subMode,
        )

    private suspend fun sendCommand(
        command: MavCmd,
        label: String,
        param1: Float = 0f,
        param2: Float = 0f,
        param3: Float = 0f,
        param7: Float = 0f,
    ): CommandResult {
        val system = targetSystem()
            ?: return CommandResult.failure(CommandError.NotConnected, "$label: no PX4 system discovered yet")

        val message = CommandLong {
            targetSystem = system
            targetComponent = this@Px4Commander.targetComponent
            this.command = MavEnumValue.of(command)
            confirmation = 0u
            this.param1 = param1
            this.param2 = param2
            this.param3 = param3
            this.param7 = param7
        }

        val ack: CommandAck? = withTimeoutOrNull(timeoutMs) {
            transport.messages
                .onSubscription { transport.send(message) } // send only after we're listening
                .mapNotNull { it.message as? CommandAck }
                .filter { it.command.entry == command }
                .first()
        }

        return interpret(ack, label)
    }

    private fun interpret(ack: CommandAck?, label: String): CommandResult = when (ack?.result?.entry) {
        MavResult.ACCEPTED, MavResult.IN_PROGRESS -> CommandResult.Success
        null -> CommandResult.failure(
            CommandError.Timeout,
            "$label: no acknowledgement from PX4 within ${timeoutMs} ms",
        )
        MavResult.TEMPORARILY_REJECTED -> CommandResult.failure(
            CommandError.SdkError, "$label temporarily rejected — try again",
        )
        MavResult.DENIED -> CommandResult.failure(
            CommandError.SdkError, "$label denied (pre-arm checks failed or not allowed in this mode)",
        )
        MavResult.UNSUPPORTED -> CommandResult.failure(
            CommandError.SdkError, "$label not supported by the vehicle",
        )
        MavResult.FAILED -> CommandResult.failure(
            CommandError.SdkError, "$label failed to execute",
        )
        else -> CommandResult.failure(
            CommandError.SdkError, "$label rejected (${ack.result.entry})",
        )
    }

    companion object {
        /** MAV_COMP_ID_AUTOPILOT1. */
        val AUTOPILOT_COMPONENT: UByte = 1u
        const val DEFAULT_TIMEOUT_MS = 3_000L

        /** MAV_MODE_FLAG_CUSTOM_MODE_ENABLED — tells the autopilot to read the custom mode fields. */
        private const val MAV_MODE_FLAG_CUSTOM_MODE_ENABLED = 1f
    }
}
