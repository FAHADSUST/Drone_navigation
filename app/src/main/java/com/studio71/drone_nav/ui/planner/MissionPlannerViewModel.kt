package com.studio71.drone_nav.ui.planner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.studio71.drone_nav.data.mission.MissionStore
import com.studio71.drone_nav.di.ServiceLocator
import com.studio71.drone_nav.domain.MissionMath
import com.studio71.drone_nav.domain.model.Mission
import com.studio71.drone_nav.domain.model.Waypoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PlannerUiState(
    val waypoints: List<Waypoint> = emptyList(),
    val totalDistanceMeters: Double = 0.0,
    val estimatedDurationSeconds: Double = 0.0,
    val savedNames: List<String> = emptyList(),
    val message: String? = null,
)

/**
 * Holds the in-progress mission and the mission-math results. All geometry comes from the domain
 * [MissionMath]; persistence goes through [MissionStore]. UI is a thin renderer over this state.
 */
class MissionPlannerViewModel(
    private val store: MissionStore,
) : ViewModel() {

    private val _state = MutableStateFlow(PlannerUiState(savedNames = store.names()))
    val state: StateFlow<PlannerUiState> = _state.asStateFlow()

    private var waypoints = mutableListOf<Waypoint>()

    fun addWaypoint(latitude: Double, longitude: Double, altitude: Double = DEFAULT_ALTITUDE) {
        waypoints.add(Waypoint(latitude, longitude, altitude))
        recompute()
    }

    fun removeAt(index: Int) {
        if (index in waypoints.indices) {
            waypoints.removeAt(index)
            recompute()
        }
    }

    fun moveUp(index: Int) {
        if (index in 1 until waypoints.size) {
            waypoints.swap(index, index - 1); recompute()
        }
    }

    fun moveDown(index: Int) {
        if (index in 0 until waypoints.size - 1) {
            waypoints.swap(index, index + 1); recompute()
        }
    }

    /** Move one waypoint by [delta] slots (negative = up, positive = down). */
    fun moveBy(index: Int, delta: Int) {
        if (index !in waypoints.indices || delta == 0) return
        val target = (index + delta).coerceIn(0, waypoints.lastIndex)
        if (target == index) return
        val item = waypoints.removeAt(index)
        waypoints.add(target, item)
        recompute()
    }

    fun setAltitude(index: Int, altitude: Double) {
        if (index in waypoints.indices) {
            waypoints[index] = waypoints[index].copy(altitude = altitude)
            recompute()
        }
    }

    fun clear() {
        waypoints = mutableListOf()
        recompute()
    }

    fun save(name: String) {
        val trimmed = name.trim().ifBlank { "Untitled" }
        store.save(Mission(trimmed, waypoints.toList()))
        _state.value = _state.value.copy(savedNames = store.names(), message = "Saved \"$trimmed\"")
    }

    fun load(name: String) {
        val mission = store.load(name)
        if (mission == null) {
            _state.value = _state.value.copy(message = "No mission named \"$name\"")
            return
        }
        waypoints = mission.waypoints.toMutableList()
        recompute(message = "Loaded \"$name\"")
    }

    fun dismissMessage() {
        _state.value = _state.value.copy(message = null)
    }

    private fun recompute(message: String? = null) {
        val list = waypoints.toList()
        _state.value = PlannerUiState(
            waypoints = list,
            totalDistanceMeters = MissionMath.totalDistanceMeters(list),
            estimatedDurationSeconds = MissionMath.estimatedDurationSeconds(list, CRUISE_SPEED_MPS),
            savedNames = _state.value.savedNames,
            message = message,
        )
    }

    private fun <T> MutableList<T>.swap(i: Int, j: Int) {
        val tmp = this[i]; this[i] = this[j]; this[j] = tmp
    }

    object Factory : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            MissionPlannerViewModel(ServiceLocator.container().missionStore) as T
    }

    private companion object {
        const val DEFAULT_ALTITUDE = 30.0
        const val CRUISE_SPEED_MPS = 8.0
    }
}

