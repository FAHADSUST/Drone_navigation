package com.studio71.drone_nav.domain

import com.studio71.drone_nav.domain.model.Waypoint
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Mission geometry, in the domain so it's pure and unit-testable (no Android/Maps).
 *
 * Distances use the **haversine** formula on a spherical Earth — accurate to well within a metre over
 * the short legs a small drone flies. Coordinates are WGS84 lat/lon in decimal degrees; distances are
 * metres. (See docs/GLOSSARY.md for WGS84 vs projected metres.)
 */
object MissionMath {

    /** Mean Earth radius in metres. */
    const val EARTH_RADIUS_METERS = 6_371_000.0

    /** Great-circle distance between two WGS84 points, in metres. */
    fun haversineMeters(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double,
    ): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        // clamp guards against tiny FP overshoot > 1.0
        return 2 * EARTH_RADIUS_METERS * asin(min(1.0, sqrt(a)))
    }

    fun distanceMeters(a: Waypoint, b: Waypoint): Double =
        haversineMeters(a.latitude, a.longitude, b.latitude, b.longitude)

    /**
     * Initial great-circle bearing from point A to B, in degrees [0, 360), where 0=North and
     * 90=East. Useful for steering to a waypoint.
     */
    fun initialBearingDegrees(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double,
    ): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLon = Math.toRadians(lon2 - lon1)
        val y = sin(dLon) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLon)
        var bearing = Math.toDegrees(atan2(y, x))
        if (bearing < 0.0) bearing += 360.0
        return bearing
    }

    /** Distance of each leg (between consecutive waypoints), in metres. Empty if < 2 waypoints. */
    fun legDistancesMeters(waypoints: List<Waypoint>): List<Double> =
        waypoints.zipWithNext { a, b -> distanceMeters(a, b) }

    /** Total horizontal path length, in metres. */
    fun totalDistanceMeters(waypoints: List<Waypoint>): Double =
        legDistancesMeters(waypoints).sum()

    /**
     * Rough flight-time estimate at a constant [cruiseSpeedMps], in seconds (horizontal only).
     * Returns 0 for non-positive speed or an empty path.
     */
    fun estimatedDurationSeconds(waypoints: List<Waypoint>, cruiseSpeedMps: Double): Double {
        if (cruiseSpeedMps <= 0.0) return 0.0
        return totalDistanceMeters(waypoints) / cruiseSpeedMps
    }
}

