package com.studio71.drone_nav.ui.planner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.studio71.drone_nav.data.mission.MissionStore
import com.studio71.drone_nav.di.ServiceLocator
import com.studio71.drone_nav.domain.MissionMath
import com.studio71.drone_nav.domain.model.CommandResult
import com.studio71.drone_nav.domain.model.Mission
import com.studio71.drone_nav.domain.model.Waypoint
import com.studio71.drone_nav.mission.MissionExecutor
import com.studio71.drone_nav.mission.NativeMissionRunner
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

data class PlannerUiState(
    val waypoints: List<Waypoint> = emptyList(),
    val totalDistanceMeters: Double = 0.0,
    val estimatedDurationSeconds: Double = 0.0,
    val savedNames: List<String> = emptyList(),
    val isExecuting: Boolean = false,
    val currentLeg: Int = 0,
    val totalLegs: Int = 0,
    val distanceToTargetMeters: Double = 0.0,
    val remainingDistanceMeters: Double = 0.0,
    val message: String? = null,
)

/**
 * Holds the in-progress mission and mission-math results. Executes missions through the active
 * repository using a simplified virtual-stick waypoint follower.
 */
class MissionPlannerViewModel(
    private val store: MissionStore,
    private val activeRepository: StateFlow<com.studio71.drone_nav.domain.DroneRepository>,
) : ViewModel() {

    private val _state = MutableStateFlow(PlannerUiState(savedNames = store.names()))
    val state: StateFlow<PlannerUiState> = _state.asStateFlow()

    private var waypoints = mutableListOf<Waypoint>()
    private var executionJob: Job? = null
    @Volatile private var abortRequested = false

    fun addWaypoint(latitude: Double, longitude: Double, altitude: Double = DEFAULT_ALTITUDE) {
        waypoints.add(Waypoint(latitude, longitude, altitude))
        recompute()
    }

    fun removeAt(index: Int) {
        if (_state.value.isExecuting) return
        if (index in waypoints.indices) {
            waypoints.removeAt(index)
            recompute()
        }
    }

    fun moveUp(index: Int) {
        if (_state.value.isExecuting) return
        if (index in 1 until waypoints.size) {
            waypoints.swap(index, index - 1); recompute()
        }
    }

    fun moveDown(index: Int) {
        if (_state.value.isExecuting) return
        if (index in 0 until waypoints.size - 1) {
            waypoints.swap(index, index + 1); recompute()
        }
    }

    /** Move one waypoint by [delta] slots (negative = up, positive = down). */
    fun moveBy(index: Int, delta: Int) {
        if (_state.value.isExecuting) return
        if (index !in waypoints.indices || delta == 0) return
        val target = (index + delta).coerceIn(0, waypoints.lastIndex)
        if (target == index) return
        val item = waypoints.removeAt(index)
        waypoints.add(target, item)
        recompute()
    }

    fun setAltitude(index: Int, altitude: Double) {
        if (_state.value.isExecuting) return
        if (index in waypoints.indices) {
            waypoints[index] = waypoints[index].copy(altitude = altitude)
            recompute()
        }
    }

    fun clear() {
        if (_state.value.isExecuting) return
        waypoints = mutableListOf()
        recompute()
    }

    fun save(name: String) {
        val trimmed = name.trim().ifBlank { "Untitled" }
        store.save(Mission(trimmed, waypoints.toList()))
        _state.value = _state.value.copy(savedNames = store.names(), message = "Saved \"$trimmed\"")
    }

    fun load(name: String) {
        if (_state.value.isExecuting) return
        val mission = store.load(name)
        if (mission == null) {
            _state.value = _state.value.copy(message = "No mission named \"$name\"")
            return
        }
        waypoints = mission.waypoints.toMutableList()
        recompute(message = "Loaded \"$name\"")
    }

    fun startMission() {
        if (_state.value.isExecuting) return
        val mission = Mission(name = "planned", waypoints = waypoints.toList())
        if (mission.waypoints.size < 2) {
            _state.value = _state.value.copy(message = "Add at least 2 waypoints")
            return
        }

        abortRequested = false
        _state.value = _state.value.copy(
            isExecuting = true,
            currentLeg = 0,
            totalLegs = mission.waypoints.size,
            distanceToTargetMeters = 0.0,
            remainingDistanceMeters = MissionMath.totalDistanceMeters(mission.waypoints),
            message = "Mission started",
        )

        executionJob?.cancel()
        executionJob = viewModelScope.launch {
            val repository = activeRepository.value
            if (repository is NativeMissionRunner) {
                runNativeMission(repository, mission)
            } else {
                runLegacyMission(repository, mission)
            }
        }
    }

    private suspend fun runLegacyMission(
        repository: com.studio71.drone_nav.domain.DroneRepository,
        mission: Mission,
    ) {
        val executor = MissionExecutor(repository)
        when (
            val result = executor.execute(
                mission = mission,
                isAbortRequested = { abortRequested },
                onProgress = { p ->
                    _state.value = _state.value.copy(
                        currentLeg = p.currentLeg,
                        totalLegs = p.totalLegs,
                        distanceToTargetMeters = p.distanceToTargetMeters,
                        remainingDistanceMeters = p.remainingDistanceMeters,
                    )
                },
            )
        ) {
            MissionExecutor.Result.Completed -> {
                _state.value = _state.value.copy(isExecuting = false, message = "Mission complete")
            }
            MissionExecutor.Result.Aborted -> {
                _state.value = _state.value.copy(isExecuting = false, message = "Mission aborted — hover")
            }
            is MissionExecutor.Result.Failed -> {
                _state.value = _state.value.copy(isExecuting = false, message = result.message)
            }
        }
    }

    private suspend fun runNativeMission(runner: NativeMissionRunner, mission: Mission) {
        when (val start = runner.uploadAndStart(mission)) {
            is CommandResult.Failure -> {
                _state.value = _state.value.copy(isExecuting = false, message = start.message)
                return
            }
            CommandResult.Success -> Unit
        }

        // Mission progress now comes from the flight stack (MISSION_CURRENT / MISSION_ITEM_REACHED).
        runner.missionProgress.first { p ->
            val total = if (p.totalItems > 0) p.totalItems else mission.waypoints.size
            val current = (p.currentItem + 1).coerceIn(1, total.coerceAtLeast(1))
            _state.value = _state.value.copy(
                currentLeg = current,
                totalLegs = total,
                // MAVLink mission status doesn't include live distance-to-target; we keep this as 0 for
                // the native path and show remaining by waypoint index.
                distanceToTargetMeters = 0.0,
                remainingDistanceMeters = remainingDistanceFrom(current - 1, mission),
            )
            p.isComplete
        }
        _state.value = _state.value.copy(isExecuting = false, message = "Mission complete")
    }

    fun abortMission() {
        abortRequested = true
        val repository = activeRepository.value
        if (repository is NativeMissionRunner && _state.value.isExecuting) {
            viewModelScope.launch {
                when (val result = repository.abortMission()) {
                    is CommandResult.Failure -> {
                        _state.value = _state.value.copy(isExecuting = false, message = result.message)
                    }
                    CommandResult.Success -> {
                        _state.value = _state.value.copy(isExecuting = false, message = "Mission aborted — hold")
                    }
                }
                executionJob?.cancel()
            }
        }
    }

    fun dismissMessage() {
        _state.value = _state.value.copy(message = null)
    }

    private fun remainingDistanceFrom(index: Int, mission: Mission): Double {
        val from = index.coerceIn(0, mission.waypoints.lastIndex)
        var total = 0.0
        for (i in from until mission.waypoints.lastIndex) {
            total += MissionMath.distanceMeters(mission.waypoints[i], mission.waypoints[i + 1])
        }
        return total
    }

    private fun recompute(message: String? = null) {
        val list = waypoints.toList()
        _state.value = PlannerUiState(
            waypoints = list,
            totalDistanceMeters = MissionMath.totalDistanceMeters(list),
            estimatedDurationSeconds = MissionMath.estimatedDurationSeconds(list, CRUISE_SPEED_MPS),
            savedNames = _state.value.savedNames,
            isExecuting = _state.value.isExecuting,
            currentLeg = _state.value.currentLeg,
            totalLegs = _state.value.totalLegs,
            distanceToTargetMeters = _state.value.distanceToTargetMeters,
            remainingDistanceMeters = _state.value.remainingDistanceMeters,
            message = message,
        )
    }

    private fun <T> MutableList<T>.swap(i: Int, j: Int) {
        val tmp = this[i]; this[i] = this[j]; this[j] = tmp
    }

    override fun onCleared() {
        abortRequested = true
        executionJob?.cancel()
        super.onCleared()
    }

    object Factory : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val c = ServiceLocator.container()
            return MissionPlannerViewModel(c.missionStore, c.activeRepository) as T
        }
    }

    private companion object {
        const val DEFAULT_ALTITUDE = 30.0
        const val CRUISE_SPEED_MPS = 8.0
    }
}
