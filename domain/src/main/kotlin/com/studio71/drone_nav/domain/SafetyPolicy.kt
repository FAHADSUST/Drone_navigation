package com.studio71.drone_nav.domain

import com.studio71.drone_nav.domain.model.CommandError
import com.studio71.drone_nav.domain.model.CommandResult
import com.studio71.drone_nav.domain.model.ConnectionState
import com.studio71.drone_nav.domain.model.HomePoint
import com.studio71.drone_nav.domain.model.StickCommand
import com.studio71.drone_nav.domain.model.Telemetry
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/**
 * Centralized safety limits and checks (Step 14). Repositories and mission execution share this policy
 * so safety behavior is consistent in mock and DJI modes.
 */
data class SafetyLimits(
    val maxAltitudeAglMeters: Double = 120.0,
    val maxDistanceFromHomeMeters: Double = 250.0,
    val minSatellitesForTakeoff: Int = 10,
    val minBatteryPercentForTakeoff: Int = 20,
    val commandTimeoutMs: Long = 5_000L,
)

object SafetyPolicy {

    /** Blocks takeoff if GPS quality or battery is below the minimum safe threshold. */
    fun takeOffViolation(telemetry: Telemetry, limits: SafetyLimits): CommandResult.Failure? {
        if (telemetry.gps.satellites < limits.minSatellitesForTakeoff) {
            return failure(
                "Takeoff blocked: satellites ${telemetry.gps.satellites} < ${limits.minSatellitesForTakeoff}",
            )
        }
        if (telemetry.batteryPercent < limits.minBatteryPercentForTakeoff) {
            return failure(
                "Takeoff blocked: battery ${telemetry.batteryPercent}% < ${limits.minBatteryPercentForTakeoff}%",
            )
        }
        return null
    }

    /**
     * Blocks stick commands that would violate configured limits:
     *  - climb above max AGL
     *  - continue horizontal motion when already at/over max distance from home
     */
    fun stickViolation(
        command: StickCommand,
        telemetry: Telemetry,
        homePoint: HomePoint?,
        limits: SafetyLimits,
    ): CommandResult.Failure? {
        if (telemetry.altitude.agl >= limits.maxAltitudeAglMeters && command.throttle > 0.0) {
            return failure(
                "Stick blocked: altitude ${"%.1f".format(telemetry.altitude.agl)} m >= max ${limits.maxAltitudeAglMeters} m",
            )
        }

        if (homePoint != null) {
            val distance = MissionMath.haversineMeters(
                homePoint.latitude,
                homePoint.longitude,
                telemetry.gps.latitude,
                telemetry.gps.longitude,
            )
            val hasHorizontalInput = abs(command.pitch) > INPUT_EPS || abs(command.roll) > INPUT_EPS
            if (distance >= limits.maxDistanceFromHomeMeters && hasHorizontalInput) {
                return failure(
                    "Stick blocked: distance-from-home ${"%.1f".format(distance)} m >= max ${limits.maxDistanceFromHomeMeters} m",
                )
            }
        }

        return null
    }

    /** Connection loss behavior: stop sending sticks and hover. */
    fun shouldHoverOnConnectionLoss(connection: ConnectionState): Boolean =
        connection != ConnectionState.Connected

    /** Hard timeout for command operations. Returns null on timeout. */
    suspend fun <T> withCommandTimeout(limits: SafetyLimits, block: suspend () -> T): T? =
        withTimeoutOrNull(limits.commandTimeoutMs) { block() }

    fun timeoutFailure(action: String, limits: SafetyLimits): CommandResult.Failure =
        CommandResult.Failure(CommandError.Timeout, "$action timed out after ${limits.commandTimeoutMs} ms")

    private fun failure(message: String): CommandResult.Failure =
        CommandResult.Failure(CommandError.SafetyBlocked, message)

    private const val INPUT_EPS = 1e-6
}

