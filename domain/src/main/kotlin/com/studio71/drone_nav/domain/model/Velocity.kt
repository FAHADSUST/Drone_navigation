package com.studio71.drone_nav.domain.model

/**
 * Velocity in the local NED-style frame, in metres per second.
 *
 * @param north speed towards geographic North (negative = South).
 * @param east  speed towards geographic East (negative = West).
 * @param up    vertical speed, positive = climbing (note: DJI's raw frame is "down"-positive; the
 *              data layer converts so the domain always treats up as positive).
 */
data class Velocity(
    val north: Double,
    val east: Double,
    val up: Double,
) {
    /** Ground speed: magnitude of the horizontal (north/east) component, in m/s. */
    val horizontalSpeed: Double
        get() = kotlin.math.hypot(north, east)

    /** Vertical speed, in m/s (positive = climbing). */
    val verticalSpeed: Double
        get() = up
}

