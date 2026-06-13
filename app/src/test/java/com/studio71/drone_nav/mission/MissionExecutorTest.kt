package com.studio71.drone_nav.mission

import com.studio71.drone_nav.data.mock.MockDroneRepository
import com.studio71.drone_nav.data.mock.MockSimConfig
import com.studio71.drone_nav.domain.MissionMath
import com.studio71.drone_nav.domain.model.Mission
import com.studio71.drone_nav.domain.model.Waypoint
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MissionExecutorTest {

    @Test
    fun `multi-waypoint mission runs end-to-end against mock`() = runTest {
        val repo = MockDroneRepository(
            scope = backgroundScope,
            config = MockSimConfig(
                takeoffAltitude = 1.2,
                takeoffClimbRate = 1.2,
                maxHorizontalSpeed = 6.0,
                maxVerticalSpeed = 2.0,
            ),
            timeProvider = { testScheduler.currentTime },
        )

        val homeLat = 37.7749
        val homeLon = -122.4194

        // Small ~5-8 m legs around home.
        fun northMetersToLat(m: Double) = m / 111_320.0
        fun eastMetersToLon(m: Double, lat: Double) = m / (111_320.0 * kotlin.math.cos(Math.toRadians(lat)))

        val wp1 = Waypoint(homeLat + northMetersToLat(6.0), homeLon, 2.0)
        val wp2 = Waypoint(homeLat + northMetersToLat(6.0), homeLon + eastMetersToLon(6.0, homeLat), 2.0)
        val wp3 = Waypoint(homeLat, homeLon + eastMetersToLon(6.0, homeLat), 2.0)
        val mission = Mission("square", listOf(wp1, wp2, wp3))

        val executor = MissionExecutor(
            repository = repo,
            config = MissionExecutor.Config(
                arrivalThresholdMeters = 2.2,
                cadenceMs = 100,
                maxHorizontalSpeedMps = 4.0,
                maxVerticalSpeedMps = 1.2,
            ),
        )

        var lastLeg = 0
        val result = executor.execute(
            mission = mission,
            isAbortRequested = { false },
            onProgress = { p -> lastLeg = p.currentLeg },
        )

        assertTrue(result is MissionExecutor.Result.Completed)
        assertTrue("expected to reach final leg", lastLeg >= mission.waypoints.size)

        val current = repo.telemetry.value
        val distToLast = MissionMath.haversineMeters(
            current.gps.latitude,
            current.gps.longitude,
            wp3.latitude,
            wp3.longitude,
        )
        assertTrue("expected final distance <= 4 m, was $distToLast", distToLast <= 4.0)
    }
}

