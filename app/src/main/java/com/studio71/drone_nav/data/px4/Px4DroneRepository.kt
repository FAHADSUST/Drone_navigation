package com.studio71.drone_nav.data.px4

import com.divpundir.mavlink.definitions.common.ExtendedSysState
import com.divpundir.mavlink.definitions.minimal.Heartbeat
import com.studio71.drone_nav.data.px4.command.Px4Commander
import com.studio71.drone_nav.data.px4.mission.Px4MissionRunner
import com.studio71.drone_nav.data.px4.offboard.Px4OffboardController
import com.studio71.drone_nav.data.px4.telemetry.MavTelemetryDecoder
import com.studio71.drone_nav.data.px4.telemetry.Px4TelemetryAssembler
import com.studio71.drone_nav.data.px4.transport.MavlinkTransport
import com.studio71.drone_nav.data.px4.transport.Px4MavlinkTransport
import com.studio71.drone_nav.data.px4.transport.Px4TransportConfig
import com.studio71.drone_nav.di.DisposableRepository
import com.studio71.drone_nav.domain.DroneRepository
import com.studio71.drone_nav.domain.FlightRules
import com.studio71.drone_nav.domain.SafetyLimits
import com.studio71.drone_nav.domain.SafetyPolicy
import com.studio71.drone_nav.domain.model.CommandError
import com.studio71.drone_nav.domain.model.CommandResult
import com.studio71.drone_nav.domain.model.ConnectionState
import com.studio71.drone_nav.domain.model.FlightState
import com.studio71.drone_nav.domain.model.HomePoint
import com.studio71.drone_nav.domain.model.Mission
import com.studio71.drone_nav.domain.model.StickCommand
import com.studio71.drone_nav.domain.model.Telemetry
import com.studio71.drone_nav.mission.MissionProgress
import com.studio71.drone_nav.mission.NativeMissionRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

/**
 * PX4/MAVLink implementation of the **same** [DroneRepository] the mock and DJI backends implement.
 *
 * It wires the MAVLink [transport] to the telemetry decoder: inbound frames are folded by
 * [Px4TelemetryAssembler] into the existing domain [Telemetry], HEARTBEAT/EXTENDED_SYS_STATE drive
 * the [Px4FlightStateTracker], and connection state is passed straight through.
 *
 * [takeOff]/[land] are implemented via [Px4Commander] (arm → take-off, and land).
 * Offboard stick control (P06) is handled by [Px4OffboardController].
 * Native mission upload/execution (P07) is handled by [Px4MissionRunner].
 */
class Px4DroneRepository(
    private val transport: MavlinkTransport,
    scope: CoroutineScope,
    private val assembler: Px4TelemetryAssembler = Px4TelemetryAssembler(),
) : DroneRepository, NativeMissionRunner, DisposableRepository {

    // Own child job so dispose() cancels our collectors deterministically, while staying a *child* of
    // the injected scope so cancelling the parent also tears down our background work (e.g. the
    // offboard setpoint-streaming loop) instead of leaking it.
    private val job = SupervisorJob(scope.coroutineContext[Job])
    private val repoScope = CoroutineScope(scope.coroutineContext + job)

    private val _telemetry = MutableStateFlow(Telemetry.EMPTY)
    override val telemetry: StateFlow<Telemetry> = _telemetry.asStateFlow()

    private val _flightState = MutableStateFlow(FlightState.Disconnected)
    override val flightState: StateFlow<FlightState> = _flightState.asStateFlow()

    override val connection: StateFlow<ConnectionState> = transport.connectionState

    private val tracker = Px4FlightStateTracker()
    private val commander = Px4Commander(transport, targetSystem = { transport.targetSystem.value })
    private val safetyLimits = SafetyLimits()
    @Volatile private var homePoint: HomePoint? = null
    private val offboard = Px4OffboardController(
        transport = transport,
        commander = commander,
        targetSystemProvider = { transport.targetSystem.value },
        scope = repoScope,
    )
    private val missions = Px4MissionRunner(
        transport = transport,
        commander = commander,
        targetSystem = { transport.targetSystem.value },
        scope = repoScope,
    )

    override val missionProgress: StateFlow<MissionProgress> = missions.missionProgress

    init {
        // Fold every inbound MAVLink message into telemetry, and use HEARTBEAT (armed) +
        // EXTENDED_SYS_STATE (landed state) to drive the flight-state machine.
        transport.messages
            .onEach { frame ->
                val message = frame.message
                _telemetry.value = assembler.accept(message)
                if (homePoint == null) {
                    val gps = _telemetry.value.gps
                    if (gps.latitude != 0.0 || gps.longitude != 0.0) {
                        homePoint = HomePoint(gps.latitude, gps.longitude)
                    }
                }
                when (message) {
                    is Heartbeat -> _flightState.value = tracker.onArmed(MavTelemetryDecoder.isArmed(message))
                    is ExtendedSysState -> _flightState.value = tracker.onLandedState(MavTelemetryDecoder.landedState(message))
                }
            }
            .launchIn(repoScope)

        // Connection changes reset/refresh the flight state (disconnect clears stale armed/flying).
        transport.connectionState
            .onEach { state -> _flightState.value = tracker.onConnected(state == ConnectionState.Connected) }
            .launchIn(repoScope)

        transport.start()
    }

    override fun dispose() {
        transport.stop()
        job.cancel()
    }

    // --- Commands ---

    /**
     * Arm, then command an auto take-off. PX4 requires **arming before flight** (unlike DJI, which
     * hides it), so this is two MAVLink commands; an arm rejection (e.g. failed pre-arm checks) is
     * surfaced immediately instead of silently proceeding.
     */
    override suspend fun takeOff(): CommandResult {
        FlightRules.takeOffViolation(_flightState.value)?.let { return it }
        SafetyPolicy.takeOffViolation(_telemetry.value, safetyLimits)?.let { return it }
        val armed = commander.arm()
        if (!armed.isSuccess) return armed
        return commander.takeoff()
    }

    /** Command an auto land at the current position (PX4 disarms on touchdown). */
    override suspend fun land(): CommandResult {
        FlightRules.landViolation(_flightState.value)?.let { return it }
        return commander.land()
    }

    /**
     * Enter **offboard** control (PX4's virtual-stick equivalent). Streaming starts first, then the
     * mode switch is requested — a rejection (e.g. no setpoints yet, wrong state) surfaces to the user.
     */
    override suspend fun enableVirtualStick(): CommandResult {
        if (connection.value != ConnectionState.Connected) {
            return CommandResult.failure(CommandError.NotConnected, "No PX4 connection")
        }
        return offboard.enable()
    }

    /** Leave offboard cleanly: zero setpoints, switch to Hold, stop streaming. */
    override suspend fun disableVirtualStick(): CommandResult = offboard.disable()

    /** Update the streamed velocity setpoint from a stick input. */
    override suspend fun sendStick(command: StickCommand): CommandResult {
        if (SafetyPolicy.shouldHoverOnConnectionLoss(connection.value)) {
            return CommandResult.failure(CommandError.NotConnected, "Connection lost; offboard released")
        }
        if (!offboard.isEnabled) {
            return CommandResult.failure(CommandError.VirtualStickNotEnabled, "Enable offboard control first")
        }
        SafetyPolicy.stickViolation(command, _telemetry.value, homePoint, safetyLimits)?.let { return it }
        offboard.update(command)
        return CommandResult.Success
    }

    // --- Native mission execution (P07) ---

    override suspend fun uploadAndStart(mission: Mission): CommandResult = missions.uploadAndStart(mission)

    override suspend fun abortMission(): CommandResult = missions.abortMission()

    companion object {
        /** Build a repository backed by a real UDP MAVLink transport. */
        fun create(config: Px4TransportConfig, scope: CoroutineScope): Px4DroneRepository =
            Px4DroneRepository(Px4MavlinkTransport(config, scope), scope)
    }
}
