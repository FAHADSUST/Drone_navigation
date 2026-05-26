package com.studio71.drone_nav.di

import android.app.Application
import com.studio71.drone_nav.data.dji.DjiEnvironment
import com.studio71.drone_nav.data.dji.DjiSdkRegistrar
import com.studio71.drone_nav.data.dji.SdkState
import com.studio71.drone_nav.data.mock.MockDroneRepository
import com.studio71.drone_nav.domain.DroneRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow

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

    /** THE switch point: builds the concrete repository for a source. */
    private fun createRepository(source: DataSource): DroneRepository = when (source) {
        DataSource.MOCK -> MockDroneRepository(appScope)
        // DjiDroneRepository is implemented in Step 08 (flip DJI_REPO_IMPLEMENTED then).
        DataSource.DJI -> error("DjiDroneRepository is added in Step 08")
    }

    /** Whether a source can actually be used on this run (guards the switch so it never crashes). */
    fun isSourceAvailable(source: DataSource): Boolean = when (source) {
        DataSource.MOCK -> true
        DataSource.DJI -> DJI_REPO_IMPLEMENTED && DjiEnvironment.isDjiPossible()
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
     * Attempt DJI registration only when it can actually work; otherwise record a visible
     * "unavailable" reason and stay in mock mode. Called from `DroneNavApp.onCreate`.
     */
    fun startDjiIfPossible() {
        val reason = DjiEnvironment.unavailableReason()
        if (reason != null) djiRegistrar.markUnavailable(reason) else djiRegistrar.register()
    }

    private companion object {
        /** Flip to true in Step 08 when DjiDroneRepository exists. */
        const val DJI_REPO_IMPLEMENTED = false
    }
}


