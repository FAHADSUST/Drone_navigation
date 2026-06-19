package com.studio71.drone_nav.data.dji

import android.util.Log
import com.studio71.drone_nav.di.DisposableRepository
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
import dji.sdk.keyvalue.key.BatteryKey
import dji.sdk.keyvalue.key.DJIKey
import dji.sdk.keyvalue.key.FlightControllerKey
import dji.sdk.keyvalue.key.KeyTools
import dji.sdk.keyvalue.value.common.Attitude as DjiAttitude
import dji.sdk.keyvalue.value.common.EmptyMsg
import dji.sdk.keyvalue.value.common.LocationCoordinate2D
import dji.sdk.keyvalue.value.common.LocationCoordinate3D
import dji.sdk.keyvalue.value.common.Velocity3D
import dji.sdk.keyvalue.value.flightcontroller.FlightCoordinateSystem
import dji.sdk.keyvalue.value.flightcontroller.RollPitchControlMode
import dji.sdk.keyvalue.value.flightcontroller.VerticalControlMode
import dji.sdk.keyvalue.value.flightcontroller.VirtualStickFlightControlParam
import dji.sdk.keyvalue.value.flightcontroller.YawControlMode
import dji.v5.common.callback.CommonCallbacks
import dji.v5.common.error.IDJIError
import dji.v5.manager.KeyManager
import dji.v5.manager.aircraft.virtualstick.VirtualStickManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Real MSDK V5 [DroneRepository] backed by the **Keys API**. The defining V5 pattern is that drone
 * state is exposed as *observable keys*: you create a typed key and `listen` for value changes.
 *
 * Each telemetry field is one key subscription mapped into the domain model; a single holder object
 * lets us release every subscription with one `cancelListen(holder)` on [dispose] — leak-free.
 *
 * Confined to `data/dji/`: this is the only place (with the registrar) that imports `dji.v5.*`.
 *
 * @param scope long-lived scope used for the fixed-cadence virtual-stick sender (Step 11).
 */
class DjiDroneRepository(
    private val scope: CoroutineScope,
) : DroneRepository, DisposableRepository {

    private val holder = Any()
    private val safetyLimits = SafetyLimits()

    // --- Virtual-stick state (Step 11) ---
    @Volatile private var virtualStickEnabled: Boolean = false
    @Volatile private var latestStick: StickCommand = StickCommand.NEUTRAL
    private var cadenceJob: Job? = null

    // Latest raw values, combined into Telemetry on every change.
    @Volatile private var location: LocationCoordinate3D? = null
    @Volatile private var homeLocation: LocationCoordinate2D? = null
    @Volatile private var homePoint: HomePoint? = null
    @Volatile private var velocity: Velocity3D? = null
    @Volatile private var attitude: DjiAttitude? = null
    @Volatile private var satellites: Int = 0
    @Volatile private var altitudeAgl: Double = 0.0
    @Volatile private var battery: Int = 0
    @Volatile private var flying: Boolean = false
    @Volatile private var connected: Boolean = false
    @Volatile private var landing: Boolean = false

    private val _telemetry = MutableStateFlow(Telemetry.EMPTY)
    override val telemetry: StateFlow<Telemetry> = _telemetry.asStateFlow()

    private val _flightState = MutableStateFlow(FlightState.Disconnected)
    override val flightState: StateFlow<FlightState> = _flightState.asStateFlow()

    private val _connection = MutableStateFlow(ConnectionState.Disconnected)
    override val connection: StateFlow<ConnectionState> = _connection.asStateFlow()

    init {
        subscribeAll()
    }

    private fun subscribeAll() {
        listen(KeyTools.createKey(FlightControllerKey.KeyAircraftLocation3D)) { location = it; emit() }
        listen(KeyTools.createKey(FlightControllerKey.KeyHomeLocation)) { homeLocation = it; emit() }
        listen(KeyTools.createKey(FlightControllerKey.KeyAircraftVelocity)) { velocity = it; emit() }
        listen(KeyTools.createKey(FlightControllerKey.KeyAircraftAttitude)) { attitude = it; emit() }
        listen(KeyTools.createKey(FlightControllerKey.KeyGPSSatelliteCount)) { satellites = it ?: 0; emit() }
        listen(KeyTools.createKey(FlightControllerKey.KeyAltitude)) { altitudeAgl = it ?: 0.0; emit() }
        listen(KeyTools.createKey(BatteryKey.KeyChargeRemainingInPercent)) { battery = it ?: 0; emit() }
        listen(KeyTools.createKey(FlightControllerKey.KeyIsFlying)) { flying = it ?: false; updateStates() }
        listen(KeyTools.createKey(FlightControllerKey.KeyConnection)) { connected = it ?: false; updateStates() }
        listen(KeyTools.createKey(FlightControllerKey.KeyIsInLandingMode)) { landing = it ?: false; updateStates() }
    }

    /** Subscribe a key with the shared holder; the callback delivers the new value. */
    private fun <T> listen(key: DJIKey<T>, onChange: (T?) -> Unit) {
        KeyManager.getInstance().listen(key, holder) { _, newValue -> onChange(newValue) }
    }

    private fun emit() {
        val loc = location
        if (homePoint == null) {
            val h = homeLocation
            if (h != null) {
                homePoint = HomePoint(h.getLatitude() ?: 0.0, h.getLongitude() ?: 0.0)
            } else if (loc != null) {
                // Fallback for products that do not publish home immediately.
                homePoint = HomePoint(loc.getLatitude() ?: 0.0, loc.getLongitude() ?: 0.0)
            }
        }
        _telemetry.value = Telemetry(
            gps = GpsFix(
                latitude = loc?.getLatitude() ?: 0.0,
                longitude = loc?.getLongitude() ?: 0.0,
                satellites = satellites,
                // RTK-fusion detection is a follow-up; ordinary GPS reported for now.
                isRtkFixed = false,
            ),
            altitude = Altitude(
                agl = altitudeAgl,
                // location altitude is MSL/ellipsoidal; fall back to AGL if unavailable.
                msl = loc?.getAltitude() ?: altitudeAgl,
            ),
            attitude = attitude.let { a ->
                Attitude(pitch = a?.getPitch() ?: 0.0, roll = a?.getRoll() ?: 0.0, yaw = a?.getYaw() ?: 0.0)
            },
            velocity = velocity.let { v ->
                // DJI Velocity3D is NED (z is DOWN-positive); the domain uses up-positive.
                Velocity(north = v?.getX() ?: 0.0, east = v?.getY() ?: 0.0, up = -(v?.getZ() ?: 0.0))
            },
            batteryPercent = battery,
            timestampMillis = System.currentTimeMillis(),
        )
    }

    private fun updateStates() {
        _connection.value = if (connected) ConnectionState.Connected else ConnectionState.Disconnected
        _flightState.value = when {
            !connected -> FlightState.Disconnected
            landing -> FlightState.Landing
            flying -> FlightState.Flying
            else -> FlightState.Ready
        }
        emit()
    }

    override fun dispose() {
        // Release control and every subscription — no leaked listeners or runaway stick sender.
        stopCadence()
        virtualStickEnabled = false
        runCatching { KeyManager.getInstance().cancelListen(holder) }
            .onFailure { Log.w(TAG, "cancelListen failed", it) }
    }

    // --- Commands ---

    override suspend fun takeOff(): CommandResult {
        if (!connected) return CommandResult.failure(CommandError.NotConnected, "No aircraft connected")
        FlightRules.takeOffViolation(_flightState.value)?.let { return it }
        SafetyPolicy.takeOffViolation(_telemetry.value, safetyLimits)?.let { return it }
        return performEmptyAction(KeyTools.createKey(FlightControllerKey.KeyStartTakeoff), "Take off")
    }

    override suspend fun land(): CommandResult {
        FlightRules.landViolation(_flightState.value)?.let { return it }
        return performEmptyAction(KeyTools.createKey(FlightControllerKey.KeyStartAutoLanding), "Land")
    }

    /** Bridge a DJI one-shot action key to a suspend function returning a [CommandResult]. */
    private suspend fun performEmptyAction(
        actionKey: DJIKey.ActionKey<EmptyMsg, EmptyMsg>,
        label: String,
    ): CommandResult = SafetyPolicy.withCommandTimeout(safetyLimits) {
        suspendCancellableCoroutine { cont ->
            runCatching {
                KeyManager.getInstance().performAction(
                    actionKey,
                    object : CommonCallbacks.CompletionCallbackWithParam<EmptyMsg> {
                        override fun onSuccess(t: EmptyMsg?) {
                            if (cont.isActive) cont.resume(CommandResult.Success)
                        }

                        override fun onFailure(error: IDJIError) {
                            if (cont.isActive) {
                                cont.resume(CommandResult.failure(CommandError.SdkError, "$label failed: ${error.description()}"))
                            }
                        }
                    },
                )
            }.onFailure {
                if (cont.isActive) {
                    cont.resume(CommandResult.failure(CommandError.SdkError, "$label failed: ${it.message}"))
                }
            }
        }
    } ?: SafetyPolicy.timeoutFailure(label, safetyLimits)

    // --- Virtual stick (Step 11) ---
    //
    // Chosen control modes (advanced virtual stick):
    //   roll/pitch = VELOCITY (m/s), yaw = ANGULAR_VELOCITY (deg/s), vertical = VELOCITY (m/s),
    //   coordinate = BODY (pitch=forward, roll=right, relative to the aircraft heading).
    // Rationale: neutral sticks => zero velocity => the aircraft holds position (safe on release),
    // and velocity maps cleanly to the mission controller in Step 13.

    override suspend fun enableVirtualStick(): CommandResult {
        if (!connected) return CommandResult.failure(CommandError.NotConnected, "No aircraft connected")
        return SafetyPolicy.withCommandTimeout(safetyLimits) {
            suspendCancellableCoroutine { cont ->
                runCatching {
                    VirtualStickManager.getInstance().setVirtualStickAdvancedModeEnabled(true)
                    VirtualStickManager.getInstance().enableVirtualStick(object : CommonCallbacks.CompletionCallback {
                        override fun onSuccess() {
                            virtualStickEnabled = true
                            latestStick = StickCommand.NEUTRAL
                            startCadence()
                            if (cont.isActive) cont.resume(CommandResult.Success)
                        }

                        override fun onFailure(error: IDJIError) {
                            if (cont.isActive) {
                                cont.resume(CommandResult.failure(CommandError.SdkError, "Enable virtual stick failed: ${error.description()}"))
                            }
                        }
                    })
                }.onFailure {
                    if (cont.isActive) cont.resume(CommandResult.failure(CommandError.SdkError, "Enable virtual stick failed: ${it.message}"))
                }
            }
        } ?: SafetyPolicy.timeoutFailure("Enable virtual stick", safetyLimits)
    }

    override suspend fun disableVirtualStick(): CommandResult {
        stopCadence()
        latestStick = StickCommand.NEUTRAL
        runCatching { VirtualStickManager.getInstance().sendVirtualStickAdvancedParam(buildParam(StickCommand.NEUTRAL)) }
        return SafetyPolicy.withCommandTimeout(safetyLimits) {
            suspendCancellableCoroutine { cont ->
                runCatching {
                    VirtualStickManager.getInstance().disableVirtualStick(object : CommonCallbacks.CompletionCallback {
                        override fun onSuccess() {
                            virtualStickEnabled = false
                            runCatching { VirtualStickManager.getInstance().setVirtualStickAdvancedModeEnabled(false) }
                            if (cont.isActive) cont.resume(CommandResult.Success)
                        }

                        override fun onFailure(error: IDJIError) {
                            if (cont.isActive) {
                                cont.resume(CommandResult.failure(CommandError.SdkError, "Disable virtual stick failed: ${error.description()}"))
                            }
                        }
                    })
                }.onFailure {
                    if (cont.isActive) cont.resume(CommandResult.failure(CommandError.SdkError, "Disable virtual stick failed: ${it.message}"))
                }
            }
        } ?: SafetyPolicy.timeoutFailure("Disable virtual stick", safetyLimits)
    }

    override suspend fun sendStick(command: StickCommand): CommandResult {
        if (!virtualStickEnabled) {
            return CommandResult.failure(CommandError.VirtualStickNotEnabled, "Enable virtual stick first")
        }
        if (SafetyPolicy.shouldHoverOnConnectionLoss(_connection.value)) {
            return CommandResult.failure(CommandError.NotConnected, "Connection lost; virtual stick released")
        }
        SafetyPolicy.stickViolation(command, _telemetry.value, homePoint, safetyLimits)?.let { return it }
        latestStick = command // the cadence loop pushes it to the aircraft
        return CommandResult.Success
    }

    /** Push the latest stick command to the aircraft at a fixed ~15 Hz cadence from one coroutine. */
    private fun startCadence() {
        stopCadence()
        cadenceJob = scope.launch {
            while (isActive && virtualStickEnabled) {
                if (SafetyPolicy.shouldHoverOnConnectionLoss(_connection.value)) {
                    runCatching { VirtualStickManager.getInstance().sendVirtualStickAdvancedParam(buildParam(StickCommand.NEUTRAL)) }
                    virtualStickEnabled = false
                    break
                }
                runCatching { VirtualStickManager.getInstance().sendVirtualStickAdvancedParam(buildParam(latestStick)) }
                delay(CADENCE_MILLIS)
            }
        }
    }

    private fun stopCadence() {
        cadenceJob?.cancel()
        cadenceJob = null
    }

    private fun buildParam(stick: StickCommand): VirtualStickFlightControlParam =
        VirtualStickFlightControlParam().apply {
            rollPitchControlMode = RollPitchControlMode.VELOCITY
            yawControlMode = YawControlMode.ANGULAR_VELOCITY
            verticalControlMode = VerticalControlMode.VELOCITY
            rollPitchCoordinateSystem = FlightCoordinateSystem.BODY
            pitch = stick.pitch * MAX_HORIZONTAL_SPEED   // forward (+)
            roll = stick.roll * MAX_HORIZONTAL_SPEED     // right (+)
            yaw = stick.yaw * MAX_YAW_RATE               // clockwise (+), deg/s
            verticalThrottle = stick.throttle * MAX_VERTICAL_SPEED // up (+)
        }

    private companion object {
        const val TAG = "DjiDroneRepository"
        const val CADENCE_MILLIS = 66L            // ~15 Hz
        const val MAX_HORIZONTAL_SPEED = 10.0     // m/s at full stick
        const val MAX_VERTICAL_SPEED = 4.0        // m/s at full throttle
        const val MAX_YAW_RATE = 100.0            // deg/s at full yaw
    }
}

