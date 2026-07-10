package com.studio71.drone_nav.data.px4

import com.studio71.drone_nav.data.px4.telemetry.Px4TelemetryAssembler
import com.studio71.drone_nav.data.px4.transport.MavlinkTransport
import com.studio71.drone_nav.data.px4.transport.Px4MavlinkTransport
import com.studio71.drone_nav.data.px4.transport.Px4TransportConfig
import com.studio71.drone_nav.di.DisposableRepository
import com.studio71.drone_nav.domain.DroneRepository
import com.studio71.drone_nav.domain.model.CommandError
import com.studio71.drone_nav.domain.model.CommandResult
import com.studio71.drone_nav.domain.model.ConnectionState
import com.studio71.drone_nav.domain.model.FlightState
import com.studio71.drone_nav.domain.model.StickCommand
import com.studio71.drone_nav.domain.model.Telemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

/**
 * PX4/MAVLink implementation of the **same** [DroneRepository] the mock and DJI backends implement.
 *
 * It wires the MAVLink [transport] to the telemetry decoder: inbound frames are folded by
 * [Px4TelemetryAssembler] into the existing domain [Telemetry], and connection state is passed
 * straight through from the heartbeat-driven transport. That's the whole P04 story — the unchanged
 * dashboard lights up with live SITL data purely because this class satisfies the interface.
 *
 * Flight commands (arming/takeoff/land in P05, offboard sticks in P06) return an honest "not yet"
 * failure for now — never a silent no-op.
 */
class Px4DroneRepository(
    private val transport: MavlinkTransport,
    scope: CoroutineScope,
    private val assembler: Px4TelemetryAssembler = Px4TelemetryAssembler(),
) : DroneRepository, DisposableRepository {

    // Own child job so dispose() cancels our collectors deterministically.
    private val job = SupervisorJob()
    private val repoScope = CoroutineScope(scope.coroutineContext + job)

    private val _telemetry = MutableStateFlow(Telemetry.EMPTY)
    override val telemetry: StateFlow<Telemetry> = _telemetry.asStateFlow()

    private val _flightState = MutableStateFlow(FlightState.Disconnected)
    override val flightState: StateFlow<FlightState> = _flightState.asStateFlow()

    override val connection: StateFlow<ConnectionState> = transport.connectionState

    init {
        // Fold every inbound MAVLink message into the running Telemetry snapshot.
        transport.messages
            .onEach { frame -> _telemetry.value = assembler.accept(frame.message) }
            .launchIn(repoScope)

        // Derive a minimal flight state from the link. Arming / in-air detection arrives in P05;
        // until then, "connected" maps to Ready (on the ground) which is honest for a fresh SITL.
        transport.connectionState
            .onEach { state ->
                _flightState.value =
                    if (state == ConnectionState.Connected) FlightState.Ready else FlightState.Disconnected
            }
            .launchIn(repoScope)

        transport.start()
    }

    override fun dispose() {
        transport.stop()
        job.cancel()
    }

    // --- Commands: implemented in later steps (P05 arming/takeoff/land, P06 offboard sticks) ---

    override suspend fun takeOff(): CommandResult = notYet("Take off")

    override suspend fun land(): CommandResult = notYet("Land")

    override suspend fun enableVirtualStick(): CommandResult = notYet("Offboard control")

    override suspend fun disableVirtualStick(): CommandResult = notYet("Offboard control")

    override suspend fun sendStick(command: StickCommand): CommandResult = notYet("Offboard control")

    private fun notYet(label: String): CommandResult = CommandResult.failure(
        CommandError.Unknown,
        "$label is not available on the PX4 backend yet (arrives in step P05/P06).",
    )

    companion object {
        /** Build a repository backed by a real UDP MAVLink transport. */
        fun create(config: Px4TransportConfig, scope: CoroutineScope): Px4DroneRepository =
            Px4DroneRepository(Px4MavlinkTransport(config, scope), scope)
    }
}

