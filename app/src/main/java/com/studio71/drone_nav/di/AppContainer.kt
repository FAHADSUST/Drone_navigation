package com.studio71.drone_nav.di

import android.app.Application
import com.studio71.drone_nav.data.mock.MockDroneRepository
import com.studio71.drone_nav.domain.DroneRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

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
}

