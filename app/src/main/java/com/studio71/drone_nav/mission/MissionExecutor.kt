package com.studio71.drone_nav.mission

import com.studio71.drone_nav.domain.DroneRepository
import com.studio71.drone_nav.domain.MissionMath
import com.studio71.drone_nav.domain.SafetyLimits
import com.studio71.drone_nav.domain.SafetyPolicy
import com.studio71.drone_nav.domain.model.CommandError
import com.studio71.drone_nav.domain.model.CommandResult
import com.studio71.drone_nav.domain.model.FlightState
import com.studio71.drone_nav.domain.model.Mission
import com.studio71.drone_nav.domain.model.StickCommand
import com.studio71.drone_nav.domain.model.Telemetry
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Simplified waypoint follower used in Step 13.
 *
 * It intentionally does NOT use DJI's native waypoint-mission engine: this is a prototype controller
 * that repeatedly computes bearing+distance to the next waypoint and sends velocity-oriented
 * virtual-stick commands until within threshold, then advances.
 */
class MissionExecutor(
    private val repository: DroneRepository,
    private val config: Config = Config(),
) {

    data class Config(
        val arrivalThresholdMeters: Double = 2.5,
        val cadenceMs: Long = 100L,
        val maxHorizontalSpeedMps: Double = 4.0,
        val maxVerticalSpeedMps: Double = 1.5,
        val verticalKp: Double = 0.15,
        val safetyLimits: SafetyLimits = SafetyLimits(),
    )

    data class Progress(
        val currentLeg: Int,
        val totalLegs: Int,
        val distanceToTargetMeters: Double,
        val remainingDistanceMeters: Double,
    )

    sealed interface Result {
        data object Completed : Result
        data object Aborted : Result
        data class Failed(val message: String) : Result
    }

    suspend fun execute(
        mission: Mission,
        isAbortRequested: () -> Boolean,
        onProgress: (Progress) -> Unit,
    ): Result {
        if (mission.waypoints.isEmpty()) return Result.Failed("Mission has no waypoints")

        val ensureAirborne = ensureAirborne()
        if (ensureAirborne is CommandResult.Failure) return Result.Failed(ensureAirborne.message)

        val enable = withTimeout("Enable virtual stick") { repository.enableVirtualStick() }
        if (enable is CommandResult.Failure) return Result.Failed(enable.message)

        val suffix = buildSuffixDistances(mission)

        for (index in mission.waypoints.indices) {
            val target = mission.waypoints[index]
            while (true) {
                if (isAbortRequested()) {
                    hoverAndRelease()
                    return Result.Aborted
                }

                val connection = repository.connection.first()
                if (SafetyPolicy.shouldHoverOnConnectionLoss(connection)) {
                    hoverAndRelease()
                    return Result.Failed("Connection lost during mission; hovering")
                }

                val telemetry = repository.telemetry.first()
                val distanceToTarget = MissionMath.haversineMeters(
                    telemetry.gps.latitude,
                    telemetry.gps.longitude,
                    target.latitude,
                    target.longitude,
                )
                val remaining = distanceToTarget + suffix[index]
                onProgress(
                    Progress(
                        currentLeg = index + 1,
                        totalLegs = mission.waypoints.size,
                        distanceToTargetMeters = distanceToTarget,
                        remainingDistanceMeters = remaining,
                    ),
                )

                if (distanceToTarget <= config.arrivalThresholdMeters) break

                val command = computeStickCommand(telemetry, target.latitude, target.longitude, target.altitude, distanceToTarget)
                when (val send = withTimeout("sendStick") { repository.sendStick(command) }) {
                    is CommandResult.Success -> Unit
                    is CommandResult.Failure -> {
                        hoverAndRelease()
                        return Result.Failed(send.message)
                    }
                }

                delay(config.cadenceMs)
            }
        }

        hoverAndRelease()
        return Result.Completed
    }

    private suspend fun ensureAirborne(): CommandResult {
        // If already airborne, proceed. Otherwise request takeoff.
        val state = repository.flightState.first()
        if (state == FlightState.Flying || state == FlightState.TakingOff) return CommandResult.Success

        when (val takeoff = withTimeout("Takeoff") { repository.takeOff() }) {
            is CommandResult.Success -> Unit
            is CommandResult.Failure -> return takeoff
        }

        // Wait until flight starts (or we lose connection / timeout in caller cadence loops).
        repeat(120) { // ~12 s at 100 ms
            if (SafetyPolicy.shouldHoverOnConnectionLoss(repository.connection.first())) {
                return CommandResult.failure(CommandError.NotConnected, "Connection lost during takeoff")
            }
            val current = repository.flightState.first()
            if (current == FlightState.Flying || current == FlightState.TakingOff) return CommandResult.Success
            delay(config.cadenceMs)
        }
        return SafetyPolicy.timeoutFailure("Takeoff", config.safetyLimits)
    }

    private suspend fun hoverAndRelease() {
        withTimeout("sendStick") { repository.sendStick(StickCommand.NEUTRAL) }
        withTimeout("Disable virtual stick") { repository.disableVirtualStick() }
    }

    private suspend fun withTimeout(action: String, block: suspend () -> CommandResult): CommandResult =
        SafetyPolicy.withCommandTimeout(config.safetyLimits) { block() }
            ?: SafetyPolicy.timeoutFailure(action, config.safetyLimits)

    private fun buildSuffixDistances(mission: Mission): DoubleArray {
        val n = mission.waypoints.size
        val suffix = DoubleArray(n)
        for (i in n - 2 downTo 0) {
            suffix[i] = suffix[i + 1] + MissionMath.distanceMeters(mission.waypoints[i], mission.waypoints[i + 1])
        }
        return suffix
    }

    private fun computeStickCommand(
        telemetry: Telemetry,
        targetLat: Double,
        targetLon: Double,
        targetAltitudeAgl: Double,
        distanceToTarget: Double,
    ): StickCommand {
        val bearing = MissionMath.initialBearingDegrees(
            telemetry.gps.latitude,
            telemetry.gps.longitude,
            targetLat,
            targetLon,
        )

        // Slow down near target to avoid overshoot.
        val desiredSpeed = min(config.maxHorizontalSpeedMps, max(0.6, distanceToTarget * 0.35))
        val bearingRad = Math.toRadians(bearing)
        val north = desiredSpeed * cos(bearingRad)
        val east = desiredSpeed * sin(bearingRad)

        // Convert world-frame desired velocity (N/E) into body-frame forward/right commands.
        val yawRad = Math.toRadians(telemetry.attitude.yaw)
        val forwardBody = north * cos(yawRad) + east * sin(yawRad)
        val rightBody = -north * sin(yawRad) + east * cos(yawRad)

        val pitch = (forwardBody / config.maxHorizontalSpeedMps).coerceIn(-1.0, 1.0)
        val roll = (rightBody / config.maxHorizontalSpeedMps).coerceIn(-1.0, 1.0)

        // Keep yaw aligned to path direction using angular-velocity mode.
        val yawError = shortestSignedAngleDeg(telemetry.attitude.yaw, bearing)
        val yawCmd = (yawError / 45.0).coerceIn(-1.0, 1.0)

        // Altitude hold around target waypoint altitude.
        val altitudeError = targetAltitudeAgl - telemetry.altitude.agl
        val throttle = (altitudeError * config.verticalKp / config.maxVerticalSpeedMps).coerceIn(-1.0, 1.0)

        return StickCommand(pitch = pitch, roll = roll, yaw = yawCmd, throttle = throttle)
    }

    private fun shortestSignedAngleDeg(fromDeg: Double, toDeg: Double): Double {
        val from = normalizeDeg(fromDeg)
        val to = normalizeDeg(toDeg)
        var diff = to - from
        if (diff > 180.0) diff -= 360.0
        if (diff < -180.0) diff += 360.0
        return diff
    }

    private fun normalizeDeg(value: Double): Double {
        var v = value % 360.0
        if (v < 0) v += 360.0
        return v
    }
}

