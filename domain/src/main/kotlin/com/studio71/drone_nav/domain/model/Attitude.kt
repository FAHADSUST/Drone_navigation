package com.studio71.drone_nav.domain.model

/**
 * The drone's orientation in space ("attitude"), in degrees.
 *
 * @param pitch nose up/down. Positive = nose up.
 * @param roll  bank left/right. Positive = roll right.
 * @param yaw   heading around the vertical axis, typically 0..360 (0 = North).
 */
data class Attitude(
    val pitch: Double,
    val roll: Double,
    val yaw: Double,
)

