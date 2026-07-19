package com.studio71.drone_nav.mission

import com.studio71.drone_nav.domain.model.CommandResult
import com.studio71.drone_nav.domain.model.Mission
import kotlinx.coroutines.flow.StateFlow

/**
 * Live progress of a **flight-stack-executed** mission (as opposed to the app's hand-rolled
 * [MissionExecutor]). Derived from the backend's own mission-status reports.
 *
 * @param currentItem the item the vehicle is currently flying to (0-based).
 * @param totalItems  total items in the running mission.
 * @param isActive    the mission is executing.
 * @param isComplete  the mission finished.
 */
data class MissionProgress(
    val currentItem: Int = 0,
    val totalItems: Int = 0,
    val isActive: Boolean = false,
    val isComplete: Boolean = false,
)

/**
 * Optional capability for backends whose **flight stack runs the mission natively** (PX4 via the
 * MAVLink mission protocol), rather than the app hand-flying waypoints with [MissionExecutor].
 *
 * This is deliberately **not** part of the core `DroneRepository` interface: mock and DJI don't
 * implement it, so the mission planner detects it and prefers the native path only when present.
 * See ADR-0009 / docs/DJI-VS-PX4.md for the two autonomy models.
 */
interface NativeMissionRunner {
    /** Live progress reported by the flight stack. */
    val missionProgress: StateFlow<MissionProgress>

    /** Upload [mission] to the vehicle and start it. Returns the first failure encountered. */
    suspend fun uploadAndStart(mission: Mission): CommandResult

    /** Abort the running mission and hold position. */
    suspend fun abortMission(): CommandResult
}

