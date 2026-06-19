package com.studio71.drone_nav.domain.model

/**
 * The reference position used by distance-from-home safety rules.
 */
data class HomePoint(
    val latitude: Double,
    val longitude: Double,
)

