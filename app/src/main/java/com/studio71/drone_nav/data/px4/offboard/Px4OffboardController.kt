package com.studio71.drone_nav.data.px4.offboard

import com.divpundir.mavlink.api.MavBitmaskValue
import com.divpundir.mavlink.api.MavEnumValue
import com.divpundir.mavlink.definitions.common.MavFrame
import com.divpundir.mavlink.definitions.common.PositionTargetTypemask
import com.divpundir.mavlink.definitions.common.SetPositionTargetLocalNed
import com.studio71.drone_nav.data.px4.command.Px4Commander
import com.studio71.drone_nav.data.px4.transport.MavlinkTransport
import com.studio71.drone_nav.domain.model.CommandError
import com.studio71.drone_nav.domain.model.CommandResult
import com.studio71.drone_nav.domain.model.ConnectionState
import com.studio71.drone_nav.domain.model.StickCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * PX4 **offboard control** — the equivalent of DJI's virtual stick. Maps the app's [StickCommand] to
 * streamed `SET_POSITION_TARGET_LOCAL_NED` **velocity setpoints**.
 *
 * PX4's offboard protocol has hard rules this class obeys (see docs/MAVLINK-NOTES.md):
 *  1. **Stream first, then switch mode.** Setpoints must already be arriving (above ~2 Hz) *before*
 *     `DO_SET_MODE`→Offboard, or PX4 refuses / immediately drops out of offboard. We stream a warm-up
 *     burst first.
 *  2. **Keep streaming above the minimum rate.** We stream at ~20 Hz. **Stopping the stream triggers
 *     PX4's offboard failsafe** (hold / RTL) — which is exactly the desired behaviour on link loss.
 *  3. **Frame matters.** Setpoints use `MAV_FRAME_BODY_NED` (body FRD: x=forward, y=right, z=down),
 *     so the sticks are relative to the aircraft heading — matching DJI's BODY-frame virtual stick.
 *
 * Release ([disable]) zeroes the setpoints, hands control to Hold (AUTO.LOITER), and stops streaming.
 */
class Px4OffboardController(
    private val transport: MavlinkTransport,
    private val commander: Px4Commander,
    private val targetSystemProvider: () -> UByte?,
    private val scope: CoroutineScope,
    private val streamIntervalMs: Long = DEFAULT_STREAM_INTERVAL_MS,
    private val warmupSetpoints: Int = DEFAULT_WARMUP_SETPOINTS,
    private val maxHorizontalSpeed: Float = MAX_HORIZONTAL_SPEED,
    private val maxVerticalSpeed: Float = MAX_VERTICAL_SPEED,
    private val maxYawRate: Float = MAX_YAW_RATE,
) {
    @Volatile
    private var setpoint = VelocitySetpoint.HOVER

    @Volatile
    private var enabledFlag = false

    private var streamJob: Job? = null

    val isEnabled: Boolean get() = enabledFlag

    /** Start streaming zero setpoints, then request Offboard mode. Returns the mode-switch result. */
    suspend fun enable(): CommandResult {
        val system = targetSystemProvider()
            ?: return CommandResult.failure(CommandError.NotConnected, "Offboard: no PX4 system discovered yet")

        setpoint = VelocitySetpoint.HOVER
        startStreaming(system)
        // Rule 1: let setpoints flow before requesting the mode change.
        delay(streamIntervalMs * warmupSetpoints)

        val mode = commander.setMode(PX4_MAIN_MODE_OFFBOARD)
        if (!mode.isSuccess) {
            stopStreaming()
            return mode
        }
        enabledFlag = true
        return CommandResult.Success
    }

    /** Update the commanded velocity from a stick input. Cheap; the stream loop pushes it. */
    fun update(command: StickCommand) {
        setpoint = toSetpoint(command)
    }

    /** Zero the setpoints, switch to Hold (AUTO.LOITER), and stop streaming. */
    suspend fun disable(): CommandResult {
        setpoint = VelocitySetpoint.HOVER
        enabledFlag = false
        // Stream a few zero setpoints so PX4 sees a clean hover before we hand control back.
        delay(streamIntervalMs * ZERO_SETPOINTS_BEFORE_RELEASE)
        val hold = commander.setMode(PX4_MAIN_MODE_AUTO, PX4_SUB_MODE_AUTO_LOITER)
        stopStreaming()
        return if (hold.isSuccess) CommandResult.Success else hold
    }

    /** Map a normalised [-1,1] stick command to a body-frame velocity setpoint (m/s, rad/s). */
    fun toSetpoint(command: StickCommand): VelocitySetpoint = VelocitySetpoint(
        vx = command.pitch.toFloat() * maxHorizontalSpeed,      // body forward (+)
        vy = command.roll.toFloat() * maxHorizontalSpeed,       // body right (+)
        vz = -command.throttle.toFloat() * maxVerticalSpeed,    // up stick (+) -> Down is negative
        yawRate = command.yaw.toFloat() * maxYawRate,           // clockwise (+), rad/s
    )

    /** Build the `SET_POSITION_TARGET_LOCAL_NED` for a velocity+yaw-rate setpoint in BODY_NED. */
    fun buildSetpoint(system: UByte, s: VelocitySetpoint): SetPositionTargetLocalNed =
        SetPositionTargetLocalNed {
            targetSystem = system
            targetComponent = Px4Commander.AUTOPILOT_COMPONENT
            coordinateFrame = MavEnumValue.of(MavFrame.BODY_NED)
            typeMask = VELOCITY_YAWRATE_MASK
            vx = s.vx
            vy = s.vy
            vz = s.vz
            yawRate = s.yawRate
        }

    private fun startStreaming(system: UByte) {
        stopStreaming()
        streamJob = scope.launch {
            while (isActive) {
                // Rule 2: losing the link stops the stream, which makes PX4 offboard-failsafe.
                if (transport.connectionState.value != ConnectionState.Connected) {
                    enabledFlag = false
                    break
                }
                transport.send(buildSetpoint(system, setpoint))
                delay(streamIntervalMs)
            }
        }
    }

    private fun stopStreaming() {
        streamJob?.cancel()
        streamJob = null
    }

    /** A body-frame velocity + yaw-rate setpoint. */
    data class VelocitySetpoint(val vx: Float, val vy: Float, val vz: Float, val yawRate: Float) {
        companion object {
            val HOVER = VelocitySetpoint(0f, 0f, 0f, 0f)
        }
    }

    companion object {
        const val DEFAULT_STREAM_INTERVAL_MS = 50L      // 20 Hz — well above PX4's ~2 Hz minimum
        const val DEFAULT_WARMUP_SETPOINTS = 10         // ~0.5 s of setpoints before entering offboard
        const val ZERO_SETPOINTS_BEFORE_RELEASE = 3

        const val MAX_HORIZONTAL_SPEED = 5f             // m/s at full stick
        const val MAX_VERTICAL_SPEED = 3f               // m/s at full throttle
        const val MAX_YAW_RATE = 1.5f                   // rad/s at full yaw (~86 deg/s)

        // PX4 custom flight-mode encodings for DO_SET_MODE.
        const val PX4_MAIN_MODE_OFFBOARD = 6f
        const val PX4_MAIN_MODE_AUTO = 4f
        const val PX4_SUB_MODE_AUTO_LOITER = 3f

        /**
         * Ignore position, acceleration and absolute yaw — command **velocity + yaw-rate** only.
         */
        val VELOCITY_YAWRATE_MASK: MavBitmaskValue<PositionTargetTypemask> = MavBitmaskValue.of(
            PositionTargetTypemask.X_IGNORE,
            PositionTargetTypemask.Y_IGNORE,
            PositionTargetTypemask.Z_IGNORE,
            PositionTargetTypemask.AX_IGNORE,
            PositionTargetTypemask.AY_IGNORE,
            PositionTargetTypemask.AZ_IGNORE,
            PositionTargetTypemask.YAW_IGNORE,
        )
    }
}

