package com.studio71.drone_nav.data.mock

import com.studio71.drone_nav.domain.DroneRepository
import com.studio71.drone_nav.domain.FlightRules
import com.studio71.drone_nav.domain.SafetyLimits
import com.studio71.drone_nav.domain.SafetyPolicy
import com.studio71.drone_nav.domain.model.Altitude
import com.studio71.drone_nav.domain.model.Attitude
import com.studio71.drone_nav.domain.model.CommandError
import com.studio71.drone_nav.domain.model.CommandResult
import com.studio71.drone_nav.domain.model.ConnectionState
import com.studio71.drone_nav.domain.model.FlightState
import com.studio71.drone_nav.domain.model.GpsFix
import com.studio71.drone_nav.domain.model.HomePoint
import com.studio71.drone_nav.domain.model.StickCommand
import com.studio71.drone_nav.domain.model.Telemetry
import com.studio71.drone_nav.domain.model.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * A fully simulated [DroneRepository] that needs **no hardware, no DJI SDK and no API key**. It runs
 * a tiny flight model in a coroutine and emits telemetry at a fixed cadence, letting the whole app be
 * developed, demoed and unit-tested off-device.
 *
 * ### Determinism
 * Everything time-related is injected so tests are deterministic:
 *  - [scope] — pass a test `backgroundScope` in unit tests (virtual time) or an app scope in prod.
 *  - [tickInterval] — the fixed simulation step; each step advances the model by exactly this `dt`,
 *    independent of wall-clock, so results are reproducible.
 *  - [timeProvider] — source of `timestampMillis`.
 *
 * ### Concurrency
 * Numeric physics state is mutated **only** inside the simulation loop. Commands communicate with the
 * loop through thread-safe handoffs (`StateFlow` for flight state, `@Volatile` for the latest stick
 * input and the virtual-stick flag), so there are no data races even on a multi-threaded dispatcher.
 */
class MockDroneRepository(
    private val scope: CoroutineScope,
    private val config: MockSimConfig = MockSimConfig(),
    private val tickInterval: Duration = 100.milliseconds, // ~10 Hz
    private val timeProvider: () -> Long = { System.currentTimeMillis() },
) : DroneRepository {

    private val safetyLimits = SafetyLimits()
    private val homePoint = HomePoint(config.homeLatitude, config.homeLongitude)

    // --- Observable state (exposed as the interface's Flows) ---
    private val _flightState = MutableStateFlow(FlightState.Ready)
    override val flightState: StateFlow<FlightState> = _flightState.asStateFlow()

    private val _connection = MutableStateFlow(ConnectionState.Connected)
    override val connection: StateFlow<ConnectionState> = _connection.asStateFlow()

    private val _telemetry = MutableStateFlow(initialTelemetry())
    override val telemetry: StateFlow<Telemetry> = _telemetry.asStateFlow()

    // --- Command handoffs (thread-safe) ---
    @Volatile private var virtualStickEnabled = false
    @Volatile private var lastStick: StickCommand = StickCommand.NEUTRAL

    // --- Physics state (mutated only in the loop) ---
    private var altitudeAgl = 0.0
    private var posNorth = 0.0 // metres from home
    private var posEast = 0.0
    private var yawDeg = 0.0
    private var velNorth = 0.0
    private var velEast = 0.0
    private var velUp = 0.0
    private var pitchDeg = 0.0
    private var rollDeg = 0.0
    private var battery = config.startBatteryPercent.toDouble()

    init {
        scope.launch { runSimulation() }
    }

    private suspend fun runSimulation() {
        val dt = tickInterval.inWholeMilliseconds / 1000.0
        while (scope.isActive) {
            delay(tickInterval)
            step(dt)
            _telemetry.value = buildTelemetry()
        }
    }

    /** Advance the flight model by [dt] seconds. */
    private fun step(dt: Double) {
        when (_flightState.value) {
            FlightState.TakingOff -> {
                velNorth = 0.0; velEast = 0.0; pitchDeg = 0.0; rollDeg = 0.0
                velUp = config.takeoffClimbRate
                altitudeAgl += velUp * dt
                if (altitudeAgl >= config.takeoffAltitude) {
                    altitudeAgl = config.takeoffAltitude
                    velUp = 0.0
                    _flightState.value = FlightState.Flying
                }
            }

            FlightState.Flying -> applyFlying(dt)

            FlightState.Landing -> {
                velNorth = 0.0; velEast = 0.0; pitchDeg = 0.0; rollDeg = 0.0
                velUp = -config.landingDescentRate
                altitudeAgl += velUp * dt
                if (altitudeAgl <= 0.0) {
                    altitudeAgl = 0.0
                    velUp = 0.0
                    _flightState.value = FlightState.Landed
                }
            }

            else -> { // Ready, Landed, Disconnected: sitting still
                velNorth = 0.0; velEast = 0.0; velUp = 0.0; pitchDeg = 0.0; rollDeg = 0.0
            }
        }

        // Integrate horizontal position and drain the battery every step.
        posNorth += velNorth * dt
        posEast += velEast * dt
        battery = (battery - config.batteryDrainPerSecond * dt).coerceIn(0.0, 100.0)
    }

    private fun applyFlying(dt: Double) {
        if (!virtualStickEnabled) {
            // Hover: hold position, level attitude.
            velNorth = 0.0; velEast = 0.0; velUp = 0.0; pitchDeg = 0.0; rollDeg = 0.0
            return
        }
        val stick = lastStick
        // Vertical + yaw.
        velUp = stick.throttle * config.maxVerticalSpeed
        yawDeg = (yawDeg + stick.yaw * config.maxYawRate * dt).mod(360.0)
        altitudeAgl = (altitudeAgl + velUp * dt).coerceAtLeast(0.0)

        // Body-frame stick -> world NE. Yaw is clockwise from North (0 = North).
        val forward = stick.pitch * config.maxHorizontalSpeed
        val right = stick.roll * config.maxHorizontalSpeed
        val yawRad = Math.toRadians(yawDeg)
        velNorth = forward * cos(yawRad) - right * sin(yawRad)
        velEast = forward * sin(yawRad) + right * cos(yawRad)

        // Visual tilt.
        pitchDeg = stick.pitch * config.maxTiltDegrees
        rollDeg = stick.roll * config.maxTiltDegrees
    }

    // --- Commands ---

    override suspend fun takeOff(): CommandResult {
        if (_connection.value != ConnectionState.Connected) {
            return CommandResult.failure(CommandError.NotConnected, "No aircraft connected")
        }
        FlightRules.takeOffViolation(_flightState.value)?.let { return it }
        SafetyPolicy.takeOffViolation(_telemetry.value, safetyLimits)?.let { return it }
        _flightState.value = FlightState.TakingOff
        return CommandResult.Success
    }

    override suspend fun land(): CommandResult {
        FlightRules.landViolation(_flightState.value)?.let { return it }
        _flightState.value = FlightState.Landing
        return CommandResult.Success
    }

    override suspend fun enableVirtualStick(): CommandResult {
        if (_connection.value != ConnectionState.Connected) {
            return CommandResult.failure(CommandError.NotConnected, "No aircraft connected")
        }
        virtualStickEnabled = true
        return CommandResult.Success
    }

    override suspend fun disableVirtualStick(): CommandResult {
        virtualStickEnabled = false
        lastStick = StickCommand.NEUTRAL
        return CommandResult.Success
    }

    override suspend fun sendStick(command: StickCommand): CommandResult {
        if (!virtualStickEnabled) {
            return CommandResult.failure(
                CommandError.VirtualStickNotEnabled,
                "Enable virtual stick before sending stick commands",
            )
        }
        if (_flightState.value != FlightState.Flying && _flightState.value != FlightState.TakingOff) {
            return CommandResult.failure(
                CommandError.InvalidState,
                "Cannot send stick commands while ${_flightState.value}",
            )
        }
        SafetyPolicy.stickViolation(command, _telemetry.value, homePoint, safetyLimits)?.let { return it }
        lastStick = command
        return CommandResult.Success
    }

    // --- Telemetry building ---

    private fun initialTelemetry(): Telemetry = Telemetry(
        gps = GpsFix(config.homeLatitude, config.homeLongitude, config.satellites, config.rtkFixed),
        altitude = Altitude(agl = 0.0, msl = config.homeElevationMsl),
        attitude = Attitude(pitch = 0.0, roll = 0.0, yaw = 0.0),
        velocity = Velocity(north = 0.0, east = 0.0, up = 0.0),
        batteryPercent = config.startBatteryPercent,
        timestampMillis = timeProvider(),
    )

    private fun buildTelemetry(): Telemetry {
        // Convert local NE offsets (metres) back to WGS84 lat/lon (equirectangular approximation —
        // good enough over the small distances a mock covers).
        val metresPerDegLat = 111_320.0
        val metresPerDegLon = 111_320.0 * cos(Math.toRadians(config.homeLatitude))
        val lat = config.homeLatitude + posNorth / metresPerDegLat
        val lon = config.homeLongitude + posEast / metresPerDegLon
        return Telemetry(
            gps = GpsFix(lat, lon, config.satellites, config.rtkFixed),
            altitude = Altitude(agl = altitudeAgl, msl = config.homeElevationMsl + altitudeAgl),
            attitude = Attitude(pitch = pitchDeg, roll = rollDeg, yaw = yawDeg),
            velocity = Velocity(north = velNorth, east = velEast, up = velUp),
            batteryPercent = battery.toInt(),
            timestampMillis = timeProvider(),
        )
    }

    /** Current ground speed, exposed for convenience/tests. */
    val groundSpeed: Double get() = hypot(velNorth, velEast)
}

