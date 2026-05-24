package com.studio71.drone_nav.ui.telemetry

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.studio71.drone_nav.data.dji.SdkState
import com.studio71.drone_nav.di.ServiceLocator
import com.studio71.drone_nav.domain.DroneRepository
import com.studio71.drone_nav.domain.model.CommandResult
import com.studio71.drone_nav.domain.model.ConnectionState
import com.studio71.drone_nav.domain.model.FlightState
import com.studio71.drone_nav.domain.model.Telemetry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Everything the dashboard needs, as one immutable snapshot. */
data class DashboardUiState(
    val telemetry: Telemetry,
    val flightState: FlightState,
    val connection: ConnectionState,
    val sdkState: SdkState,
    val message: String? = null,
)

/**
 * Bridges the domain [DroneRepository] to the Compose dashboard: it collects the repository's
 * `telemetry`/`flightState`/`connection` Flows plus the DJI `sdkState`, folds them into a single
 * [DashboardUiState] and exposes it as a lifecycle-friendly [StateFlow]. The UI knows nothing about
 * mock vs DJI.
 */
class TelemetryViewModel(
    private val repository: DroneRepository,
    private val sdkStateFlow: StateFlow<SdkState>,
) : ViewModel() {

    private val messages = MutableStateFlow<String?>(null)

    val uiState: StateFlow<DashboardUiState> =
        combine(
            repository.telemetry,
            repository.flightState,
            repository.connection,
            sdkStateFlow,
            messages,
        ) { telemetry, flightState, connection, sdkState, message ->
            DashboardUiState(telemetry, flightState, connection, sdkState, message)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = DashboardUiState(
                telemetry = Telemetry.EMPTY,
                flightState = FlightState.Disconnected,
                connection = ConnectionState.Disconnected,
                sdkState = sdkStateFlow.value,
            ),
        )

    fun takeOff() = runCommand { repository.takeOff() }

    fun land() = runCommand { repository.land() }

    fun dismissMessage() {
        messages.value = null
    }

    private fun runCommand(block: suspend () -> CommandResult) {
        viewModelScope.launch {
            val result = block()
            if (result is CommandResult.Failure) {
                messages.value = result.message
            }
        }
    }

    /** Pulls the app-wide repository from the single DI switch point. */
    object Factory : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val container = ServiceLocator.container()
            return TelemetryViewModel(container.droneRepository, container.sdkState) as T
        }
    }
}

