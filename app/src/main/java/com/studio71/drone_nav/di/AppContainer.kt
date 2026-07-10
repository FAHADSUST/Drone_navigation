package com.studio71.drone_nav.di

import android.app.Application
import com.studio71.drone_nav.data.dji.DjiDroneRepository
import com.studio71.drone_nav.data.dji.DjiEnvironment
import com.studio71.drone_nav.data.dji.DjiSdkRegistrar
import com.studio71.drone_nav.data.dji.DjiSimulatorController
import com.studio71.drone_nav.data.dji.SdkState
import com.studio71.drone_nav.data.dji.SimulatorStatus
import com.studio71.drone_nav.data.mock.MockDroneRepository
import com.studio71.drone_nav.data.mission.MissionStore
import com.studio71.drone_nav.data.px4.Px4DroneRepository
import com.studio71.drone_nav.data.px4.transport.Px4MavlinkTransport
import com.studio71.drone_nav.data.px4.transport.Px4TransportConfig
import com.studio71.drone_nav.domain.DroneRepository
import com.studio71.drone_nav.domain.model.ConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

/**
 * The app's dependency container and the **single place** where a concrete [DroneRepository]
 * implementation is chosen. Everything else depends only on the `DroneRepository` interface, so
 * swapping mock ↔ DJI happens exactly here — and now at runtime via [RepositorySwitch].
 *
 * Hand-rolled service locator (ADR-0003) rather than Hilt.
 */
class AppContainer(private val application: Application) {

    /** Long-lived scope for repositories/background work; cancelled only when the process dies. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** DJI registration lifecycle (Step 06). Only touches the SDK when [startDjiIfPossible] runs. */
    private val djiRegistrar = DjiSdkRegistrar(application)

    /** SDK/registration state for the UI banner. SDK-free type, safe to observe in mock mode. */
    val sdkState: StateFlow<SdkState> get() = djiRegistrar.state

    private val settingsStore = SettingsStore(application)

    /** Local JSON persistence for missions (Step 12). */
    val missionStore = MissionStore(application)

    /** THE switch point: builds the concrete repository for a source. */
    private fun createRepository(source: DataSource): DroneRepository = when (source) {
        DataSource.MOCK -> MockDroneRepository(appScope)
        DataSource.DJI -> DjiDroneRepository(appScope)
        DataSource.PX4 -> Px4DroneRepository.create(Px4TransportConfig(settingsStore.px4Host, settingsStore.px4Port), appScope)
    }

    /** Whether a source can actually be used on this run (guards the switch so it never crashes). */
    fun isSourceAvailable(source: DataSource): Boolean = when (source) {
        DataSource.MOCK -> true
        DataSource.DJI -> DJI_REPO_IMPLEMENTED && DjiEnvironment.isDjiPossible()
        // PX4 is always available: it needs no hardware/SDK — just a reachable SITL/router.
        DataSource.PX4 -> true
    }

    private val repositorySwitch = RepositorySwitch(
        initial = settingsStore.dataSource,
        isAvailable = ::isSourceAvailable,
        factory = ::createRepository,
    )

    /** The active repository, as a StateFlow so the UI can rebind when it changes. */
    val activeRepository: StateFlow<DroneRepository> = repositorySwitch.active

    /** The currently-selected data source. */
    val dataSource: StateFlow<DataSource> = repositorySwitch.source

    /** Switch the active data source at runtime; persists on success. */
    fun setDataSource(source: DataSource): Result<Unit> =
        repositorySwitch.setSource(source).onSuccess { settingsStore.dataSource = source }

    /**
     * On-aircraft simulator control (Step 09). Only created when the DJI path is possible; null in
     * mock-only runs. Wrapped in try/catch so it never crashes a keyless/emulator run.
     */
    private val simulatorController: DjiSimulatorController? =
        if (DjiEnvironment.isDjiPossible()) runCatching { DjiSimulatorController() }.getOrNull() else null

    /** Whether simulator control can be offered on this run. */
    val isSimulatorControlAvailable: Boolean get() = simulatorController != null

    /** Simulator status for the UI (constant Disabled when unavailable). */
    val simulatorStatus: StateFlow<SimulatorStatus> =
        simulatorController?.status ?: MutableStateFlow(SimulatorStatus())

    fun enableSimulator(latitude: Double, longitude: Double, satelliteCount: Int) {
        simulatorController?.enable(latitude, longitude, satelliteCount)
    }

    fun disableSimulator() {
        simulatorController?.disable()
    }

    /**
     * Attempt DJI registration only when it can actually work; otherwise record a visible
     * "unavailable" reason and stay in mock mode. Called from `DroneNavApp.onCreate`.
     */
    fun startDjiIfPossible() {
        val reason = DjiEnvironment.unavailableReason()
        if (reason != null) djiRegistrar.markUnavailable(reason) else djiRegistrar.register()
    }

    // --- PX4/MAVLink connectivity test (Step P02) --------------------------------------------
    // A debug-only probe that opens the MAVLink UDP transport and surfaces its ConnectionState, so
    // connectivity to a running SITL can be verified before the full Px4DroneRepository (P04).

    /** Last-saved PX4 SITL host. */
    val px4Host: String get() = settingsStore.px4Host

    /** Last-saved PX4 SITL UDP port. */
    val px4Port: Int get() = settingsStore.px4Port

    private var px4Transport: Px4MavlinkTransport? = null
    private var px4StateJob: Job? = null
    private val _px4ConnectionState = MutableStateFlow(ConnectionState.Disconnected)

    /** Live connection state of the PX4 connectivity test (Disconnected when the test isn't running). */
    val px4ConnectionState: StateFlow<ConnectionState> = _px4ConnectionState.asStateFlow()

    /** Persist [host]/[port] and open a MAVLink link to prove connectivity to SITL. */
    fun startPx4ConnectionTest(host: String, port: Int) {
        settingsStore.px4Host = host
        settingsStore.px4Port = port
        stopPx4ConnectionTest()
        val transport = Px4MavlinkTransport(Px4TransportConfig(host, port), appScope)
        px4Transport = transport
        px4StateJob = transport.connectionState
            .onEach { _px4ConnectionState.value = it }
            .launchIn(appScope)
        transport.start()
    }

    /** Close the connectivity-test link. */
    fun stopPx4ConnectionTest() {
        px4Transport?.stop()
        px4Transport = null
        px4StateJob?.cancel()
        px4StateJob = null
        _px4ConnectionState.value = ConnectionState.Disconnected
    }

    private companion object {
        /** DjiDroneRepository exists from Step 08; it's still gated by DjiEnvironment.isDjiPossible(). */
        const val DJI_REPO_IMPLEMENTED = true
    }
}


