package com.studio71.drone_nav.domain.model

/**
 * A single target point in a mission.
 *
 * @param latitude  WGS84 latitude in decimal degrees.
 * @param longitude WGS84 longitude in decimal degrees.
 * @param altitude  target altitude in metres AGL (above the takeoff point).
 */
data class Waypoint(
    val latitude: Double,
    val longitude: Double,
    val altitude: Double,
)

