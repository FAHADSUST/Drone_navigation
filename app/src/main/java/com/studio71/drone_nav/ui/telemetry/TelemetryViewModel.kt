package com.studio71.drone_nav.ui.telemetry

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.studio71.drone_nav.data.dji.SdkState
import com.studio71.drone_nav.data.dji.SimulatorStatus
import com.studio71.drone_nav.di.DataSource
import com.studio71.drone_nav.di.ServiceLocator
import com.studio71.drone_nav.domain.DroneRepository
import com.studio71.drone_nav.domain.model.CommandResult
import com.studio71.drone_nav.domain.model.ConnectionState
import com.studio71.drone_nav.domain.model.FlightState
import com.studio71.drone_nav.domain.model.Telemetry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Everything the dashboard needs, as one immutable snapshot. */
data class DashboardUiState(
    val telemetry: Telemetry,
    val flightState: FlightState,
    val connection: ConnectionState,
    val sdkState: SdkState,
    val activeSource: DataSource,
    val simulatorStatus: SimulatorStatus,
    val message: String? = null,
)

/**
 * Bridges the domain [DroneRepository] to the Compose dashboard. It observes the **active repository**
 * (which can change at runtime, Step 07) via `flatMapLatest`, so when the source is switched the
 * dashboard automatically rebinds to the new repository's Flows. The UI knows nothing about mock vs DJI.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TelemetryViewModel(
    private val activeRepository: StateFlow<DroneRepository>,
    private val sdkStateFlow: StateFlow<SdkState>,
    private val sourceFlow: StateFlow<DataSource>,
    private val simulatorStatusFlow: StateFlow<SimulatorStatus>,
) : ViewModel() {

    private val messages = MutableStateFlow<String?>(null)

    // Pre-combine the two DJI-status flows so the main combine stays within its 5-arg limit.
    private val statuses = combine(sdkStateFlow, simulatorStatusFlow) { sdk, sim -> sdk to sim }

    private val baseState =
        activeRepository.flatMapLatest { repository ->
            combine(
                repository.telemetry,
                repository.flightState,
                repository.connection,
                statuses,
                sourceFlow,
            ) { telemetry, flightState, connection, status, source ->
                val (sdkState, simulatorStatus) = status
                DashboardUiState(telemetry, flightState, connection, sdkState, source, simulatorStatus)
            }
        }

    val uiState: StateFlow<DashboardUiState> =
        combine(baseState, messages) { state, message -> state.copy(message = message) }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = DashboardUiState(
                    telemetry = Telemetry.EMPTY,
                    flightState = FlightState.Disconnected,
                    connection = ConnectionState.Disconnected,
                    sdkState = sdkStateFlow.value,
                    activeSource = sourceFlow.value,
                    simulatorStatus = simulatorStatusFlow.value,
                ),
            )

    fun takeOff() = runCommand { activeRepository.value.takeOff() }

    fun land() = runCommand { activeRepository.value.land() }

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

    /** Pulls the app-wide repository/state from the single DI switch point. */
    object Factory : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val container = ServiceLocator.container()
            return TelemetryViewModel(
                activeRepository = container.activeRepository,
                sdkStateFlow = container.sdkState,
                sourceFlow = container.dataSource,
                simulatorStatusFlow = container.simulatorStatus,
            ) as T
        }
    }
}

