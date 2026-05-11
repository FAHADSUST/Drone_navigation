package com.studio71.drone_nav.domain.model

/**
 * Altitude reported in two reference frames.
 *
 * @param agl Above Ground Level, in metres — height above the takeoff point/terrain. This is what
 *            matters for "how high am I above the ground right now".
 * @param msl Mean Sea Level, in metres — height above the global sea-level reference. Useful for
 *            airspace/terrain reasoning and comparing points at different ground elevations.
 */
data class Altitude(
    val agl: Double,
    val msl: Double,
)

