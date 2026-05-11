package com.studio71.drone_nav.domain

import com.studio71.drone_nav.domain.model.CommandResult
import com.studio71.drone_nav.domain.model.ConnectionState
import com.studio71.drone_nav.domain.model.FlightState
import com.studio71.drone_nav.domain.model.StickCommand
import com.studio71.drone_nav.domain.model.Telemetry
import kotlinx.coroutines.flow.Flow

/**
 * The single abstraction all drone state and commands flow through — the heart of this project.
 *
 * There are two implementations behind this one interface:
 *  - `MockDroneRepository` (data/mock): a simulated drone that runs on any device with no hardware,
 *    no DJI SDK and no API key. Used for development, demos and unit tests.
 *  - `DjiDroneRepository` (data/dji): the real MSDK V5 integration, used on an arm64 device with a
 *    connected DJI aircraft (and its on-aircraft simulator).
 *
 * Because everything goes through this interface, the app is fully runnable/testable without a drone,
 * and this `domain` module never imports `android.*` or `dji.v5.*` (enforced by it being a pure
 * Kotlin/JVM module with neither on its classpath).
 *
 * ### Streams (hot state)
 * [telemetry], [flightState] and [connection] are observable streams the UI collects via a ViewModel.
 *
 * ### Commands
 * Commands are `suspend` and return a [CommandResult] instead of throwing for expected failures, so
 * invalid transitions and safety blocks surface as user-visible messages, never silent failures.
 */
interface DroneRepository {

    /** Live telemetry snapshots (typically ~10 Hz). */
    val telemetry: Flow<Telemetry>

    /** High-level flight state machine (Disconnected → Ready → TakingOff → Flying → Landing → Landed). */
    val flightState: Flow<FlightState>

    /** Connection state of the app ↔ aircraft link. */
    val connection: Flow<ConnectionState>

    /** Auto take-off to the initial hover altitude. Rejected unless the aircraft is Ready. */
    suspend fun takeOff(): CommandResult

    /** Auto land at the current position. Rejected unless the aircraft is airborne. */
    suspend fun land(): CommandResult

    /** Enter virtual-stick mode so the app can drive the aircraft with [sendStick]. */
    suspend fun enableVirtualStick(): CommandResult

    /** Leave virtual-stick mode and return control to the remote controller. */
    suspend fun disableVirtualStick(): CommandResult

    /**
     * Send one virtual-stick input. Must be called on a fixed cadence (~10–20 Hz) while in virtual
     * stick mode; sending [StickCommand.NEUTRAL] holds position.
     */
    suspend fun sendStick(command: StickCommand): CommandResult
}

