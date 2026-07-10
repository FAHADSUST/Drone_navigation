package com.studio71.drone_nav.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.studio71.drone_nav.data.dji.DjiEnvironment
import com.studio71.drone_nav.data.dji.SdkState
import com.studio71.drone_nav.data.dji.SimulatorStatus
import com.studio71.drone_nav.di.AppContainer
import com.studio71.drone_nav.di.DataSource
import com.studio71.drone_nav.di.ServiceLocator
import com.studio71.drone_nav.domain.model.ConnectionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Debug settings: pick the data source at runtime. Reads/writes the single [AppContainer] switch
 * point, so a change here immediately rebinds every screen observing the active repository.
 */
class SettingsViewModel(private val container: AppContainer) : ViewModel() {

    val source: StateFlow<DataSource> = container.dataSource
    val sdkState: StateFlow<SdkState> = container.sdkState

    // On-aircraft simulator (Step 09).
    val simulatorStatus: StateFlow<SimulatorStatus> = container.simulatorStatus
    val simulatorAvailable: Boolean = container.isSimulatorControlAvailable

    private val messages = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = messages.asStateFlow()

    fun isAvailable(dataSource: DataSource): Boolean = container.isSourceAvailable(dataSource)

    /** Subtitle explaining why a source is (un)available. */
    fun subtitle(dataSource: DataSource): String = when (dataSource) {
        DataSource.MOCK -> "Simulated drone — no hardware, no API key. Safe for demos and tests."
        DataSource.DJI -> when {
            isAvailable(dataSource) -> "Real DJI aircraft via MSDK V5."
            else -> DjiEnvironment.unavailableReason() ?: "DJI data source is not available in this build."
        }
        DataSource.PX4 -> "PX4 flight stack over MAVLink/UDP. Hardware-free against SITL " +
            "(configure host/port below)."
    }

    fun select(dataSource: DataSource) {
        container.setDataSource(dataSource).onFailure { messages.value = it.message }
    }

    fun enableSimulator(latitude: Double, longitude: Double, satelliteCount: Int) {
        container.enableSimulator(latitude, longitude, satelliteCount)
    }

    fun disableSimulator() {
        container.disableSimulator()
    }

    // --- PX4/MAVLink connectivity test (Step P02) ---
    val px4ConnectionState: StateFlow<ConnectionState> = container.px4ConnectionState
    val px4Host: String = container.px4Host
    val px4Port: Int = container.px4Port

    fun startPx4Test(host: String, port: Int) = container.startPx4ConnectionTest(host, port)
    fun stopPx4Test() = container.stopPx4ConnectionTest()

    fun dismissMessage() {
        messages.value = null
    }

    object Factory : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            SettingsViewModel(ServiceLocator.container()) as T
    }
}

