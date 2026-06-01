package com.studio71.drone_nav.data.dji

import android.util.Log
import com.studio71.drone_nav.di.DisposableRepository
import com.studio71.drone_nav.domain.DroneRepository
import com.studio71.drone_nav.domain.FlightRules
import com.studio71.drone_nav.domain.model.Altitude
import com.studio71.drone_nav.domain.model.Attitude
import com.studio71.drone_nav.domain.model.CommandError
import com.studio71.drone_nav.domain.model.CommandResult
import com.studio71.drone_nav.domain.model.ConnectionState
import com.studio71.drone_nav.domain.model.FlightState
import com.studio71.drone_nav.domain.model.GpsFix
import com.studio71.drone_nav.domain.model.StickCommand
import com.studio71.drone_nav.domain.model.Telemetry
import com.studio71.drone_nav.domain.model.Velocity
import dji.sdk.keyvalue.key.BatteryKey
import dji.sdk.keyvalue.key.DJIKey
import dji.sdk.keyvalue.key.FlightControllerKey
import dji.sdk.keyvalue.key.KeyTools
import dji.sdk.keyvalue.value.common.Attitude as DjiAttitude
import dji.sdk.keyvalue.value.common.EmptyMsg
import dji.sdk.keyvalue.value.common.LocationCoordinate3D
import dji.sdk.keyvalue.value.common.Velocity3D
import dji.v5.common.callback.CommonCallbacks
import dji.v5.common.error.IDJIError
import dji.v5.manager.KeyManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
 * Commands (takeoff/land, virtual stick) are added in Steps 10–11; here they return a clear failure.
 */
class DjiDroneRepository : DroneRepository, DisposableRepository {

    private val holder = Any()

    // Latest raw values, combined into Telemetry on every change.
    @Volatile private var location: LocationCoordinate3D? = null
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
        // One call releases every subscription registered with this holder — no leaked listeners.
        runCatching { KeyManager.getInstance().cancelListen(holder) }
            .onFailure { Log.w(TAG, "cancelListen failed", it) }
    }

    // --- Commands ---

    override suspend fun takeOff(): CommandResult {
        if (!connected) return CommandResult.failure(CommandError.NotConnected, "No aircraft connected")
        FlightRules.takeOffViolation(_flightState.value)?.let { return it }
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
    ): CommandResult = suspendCancellableCoroutine { cont ->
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

    // --- Virtual stick: implemented in Step 11. ---

    override suspend fun enableVirtualStick(): CommandResult = notYet("enableVirtualStick")
    override suspend fun disableVirtualStick(): CommandResult = notYet("disableVirtualStick")
    override suspend fun sendStick(command: StickCommand): CommandResult = notYet("sendStick")

    private fun notYet(action: String): CommandResult =
        CommandResult.failure(CommandError.Unknown, "$action is not implemented for DJI yet")

    private companion object {
        const val TAG = "DjiDroneRepository"
    }
}

