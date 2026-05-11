package com.studio71.drone_nav.domain.model

/**
 * An ordered list of [Waypoint]s the drone should fly through.
 *
 * Mission math (leg distances, total distance, estimated duration) lives in the domain layer and is
 * added with unit tests in Step 12. Kept as a simple immutable value type here.
 *
 * @param name a human-friendly label for saving/loading.
 * @param waypoints ordered waypoints; order is the flight order.
 */
data class Mission(
    val name: String,
    val waypoints: List<Waypoint>,
) {
    val isEmpty: Boolean get() = waypoints.isEmpty()

    companion object {
        val EMPTY = Mission(name = "Untitled", waypoints = emptyList())
    }
}

