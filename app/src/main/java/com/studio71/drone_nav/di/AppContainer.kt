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
 * implementation is chosen. Everything else in the app depends only on the `DroneRepository`
 * interface, so swapping mock ↔ DJI happens exactly here.
 *
 * Hand-rolled service locator (see ADR-0003) rather than Hilt: for a prototype on bleeding-edge
 * AGP 9 it avoids annotation-processor friction while still centralising construction.
 */
class AppContainer(private val application: Application) {

    /** Long-lived scope for repositories/background work; cancelled only when the process dies. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** DJI registration lifecycle (Step 06). Only ever touches the SDK when [startDjiIfPossible] runs. */
    private val djiRegistrar = DjiSdkRegistrar(application)

    /** SDK/registration state for the UI banner. SDK-free type, safe to observe in mock mode. */
    val sdkState: StateFlow<SdkState> get() = djiRegistrar.state

    /**
     * Build the repository for [source]. THE one switch point.
     * The DJI branch is implemented in Step 08; until then selecting it fails loudly rather than
     * silently pretending to be real hardware.
     */
    fun createRepository(source: DataSource): DroneRepository = when (source) {
        DataSource.MOCK -> MockDroneRepository(appScope)
        DataSource.DJI -> error("DjiDroneRepository is added in Step 08")
    }

    /** The repository currently in use. Runtime switching is added in Step 07. */
    val droneRepository: DroneRepository = createRepository(DataSource.MOCK)

    /**
     * Attempt DJI registration only when it can actually work (key present + arm64 + Helper installed).
     * Otherwise record a visible "unavailable" reason and stay in mock mode. Called from
     * `DroneNavApp.onCreate` after `Helper.install`.
     */
    fun startDjiIfPossible() {
        val reason = DjiEnvironment.unavailableReason()
        if (reason != null) {
            djiRegistrar.markUnavailable(reason)
        } else {
            djiRegistrar.register()
        }
    }
}


