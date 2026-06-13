package com.studio71.drone_nav.domain

import com.studio71.drone_nav.domain.model.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Test

class MissionMathTest {

    private fun wp(lat: Double, lon: Double) = Waypoint(lat, lon, 30.0)

    @Test
    fun `one degree of longitude at the equator is about 111195 metres`() {
        val d = MissionMath.haversineMeters(0.0, 0.0, 0.0, 1.0)
        assertEquals(111_194.9, d, 1.0)
    }

    @Test
    fun `one degree of latitude is about 111195 metres`() {
        val d = MissionMath.haversineMeters(0.0, 0.0, 1.0, 0.0)
        assertEquals(111_194.9, d, 1.0)
    }

    @Test
    fun `known pair San Francisco to Los Angeles is about 544 km`() {
        // SFO (37.6213, -122.3790) to LAX (33.9416, -118.4085); great-circle ≈ 543.7 km.
        val d = MissionMath.haversineMeters(37.6213, -122.3790, 33.9416, -118.4085)
        assertEquals(543_662.5, d, 500.0)
    }

    @Test
    fun `identical points are zero distance`() {
        assertEquals(0.0, MissionMath.haversineMeters(51.5, -0.12, 51.5, -0.12), 1e-6)
    }

    @Test
    fun `total distance sums the legs`() {
        val path = listOf(wp(0.0, 0.0), wp(0.0, 1.0), wp(0.0, 2.0))
        val legs = MissionMath.legDistancesMeters(path)
        assertEquals(2, legs.size)
        assertEquals(legs.sum(), MissionMath.totalDistanceMeters(path), 1e-6)
        assertEquals(222_389.8, MissionMath.totalDistanceMeters(path), 2.0)
    }

    @Test
    fun `estimated duration is distance over speed`() {
        val path = listOf(wp(0.0, 0.0), wp(0.0, 1.0)) // ~111195 m
        val seconds = MissionMath.estimatedDurationSeconds(path, cruiseSpeedMps = 10.0)
        assertEquals(11_119.49, seconds, 1.0)
    }

    @Test
    fun `zero or negative speed yields zero duration`() {
        val path = listOf(wp(0.0, 0.0), wp(0.0, 1.0))
        assertEquals(0.0, MissionMath.estimatedDurationSeconds(path, 0.0), 0.0)
        assertEquals(0.0, MissionMath.estimatedDurationSeconds(path, -5.0), 0.0)
    }

    @Test
    fun `single or empty path has no distance`() {
        assertEquals(0.0, MissionMath.totalDistanceMeters(emptyList()), 0.0)
        assertEquals(0.0, MissionMath.totalDistanceMeters(listOf(wp(1.0, 1.0))), 0.0)
    }

    @Test
    fun `initial bearing cardinal directions`() {
        assertEquals(0.0, MissionMath.initialBearingDegrees(0.0, 0.0, 1.0, 0.0), 1e-6)     // north
        assertEquals(90.0, MissionMath.initialBearingDegrees(0.0, 0.0, 0.0, 1.0), 1e-6)    // east
        assertEquals(180.0, MissionMath.initialBearingDegrees(1.0, 0.0, 0.0, 0.0), 1e-6)   // south
        assertEquals(270.0, MissionMath.initialBearingDegrees(0.0, 1.0, 0.0, 0.0), 1e-6)   // west
    }
}

