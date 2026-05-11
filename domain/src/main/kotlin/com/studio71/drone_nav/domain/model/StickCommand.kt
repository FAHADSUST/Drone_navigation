package com.studio71.drone_nav.domain.model

/**
 * A single virtual-stick input, as the four axes a pilot would push on the sticks.
 * Each axis is normalised to [-1.0, 1.0]; the data layer scales these to the concrete units of the
 * chosen control mode (velocity vs angle etc. — decided and documented in Step 11).
 *
 * @param pitch    forward/back. +1 = full forward, -1 = full back.
 * @param roll     right/left. +1 = full right, -1 = full left.
 * @param yaw      rotate. +1 = full clockwise (nose right), -1 = full counter-clockwise.
 * @param throttle up/down. +1 = full climb, -1 = full descend.
 */
data class StickCommand(
    val pitch: Double,
    val roll: Double,
    val yaw: Double,
    val throttle: Double,
) {
    init {
        require(pitch in -1.0..1.0) { "pitch out of range: $pitch" }
        require(roll in -1.0..1.0) { "roll out of range: $roll" }
        require(yaw in -1.0..1.0) { "yaw out of range: $yaw" }
        require(throttle in -1.0..1.0) { "throttle out of range: $throttle" }
    }

    companion object {
        /** All axes centred — the drone should hold position. */
        val NEUTRAL = StickCommand(pitch = 0.0, roll = 0.0, yaw = 0.0, throttle = 0.0)
    }
}

