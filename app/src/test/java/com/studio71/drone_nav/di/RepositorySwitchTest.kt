package com.studio71.drone_nav.di

import app.cash.turbine.test
import com.studio71.drone_nav.data.mock.MockDroneRepository
import com.studio71.drone_nav.data.mock.MockSimConfig
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class RepositorySwitchTest {

    private fun mock(scope: kotlinx.coroutines.CoroutineScope) =
        MockDroneRepository(scope, MockSimConfig(), 100.milliseconds) { 0L }

    @Test
    fun `switching to an available source rebuilds the active repository`() = runTest {
        val switch = RepositorySwitch(
            initial = DataSource.MOCK,
            isAvailable = { true },
            factory = { mock(backgroundScope) },
        )
        val first = switch.active.value

        // Switch to DJI (pretend available with a distinct instance).
        val result = switch.setSource(DataSource.DJI)
        assertTrue(result.isSuccess)
        assertEquals(DataSource.DJI, switch.source.value)
        assertNotSame(first, switch.active.value)

        // Switching back reuses the cached instance (state preserved).
        switch.setSource(DataSource.MOCK)
        assertSame(first, switch.active.value)
    }

    @Test
    fun `switching to an unavailable source fails and keeps the current source`() = runTest {
        val switch = RepositorySwitch(
            initial = DataSource.MOCK,
            isAvailable = { it == DataSource.MOCK },
            factory = { mock(backgroundScope) },
        )
        val before = switch.active.value

        val result = switch.setSource(DataSource.DJI)

        assertTrue(result.isFailure)
        assertEquals(DataSource.MOCK, switch.source.value)
        assertSame(before, switch.active.value)
    }

    @Test
    fun `unavailable initial source falls back to mock`() = runTest {
        val switch = RepositorySwitch(
            initial = DataSource.DJI,
            isAvailable = { it == DataSource.MOCK },
            factory = { mock(backgroundScope) },
        )
        assertEquals(DataSource.MOCK, switch.source.value)
    }

    @Test
    fun `a flatMapLatest collector rebinds to the new repository`() = runTest {
        val switch = RepositorySwitch(
            initial = DataSource.MOCK,
            isAvailable = { true },
            factory = { mock(backgroundScope) },
        )

        // Observe the identity of the active repository the way the ViewModel does.
        switch.active.flatMapLatest { repo -> kotlinx.coroutines.flow.flowOf(repo) }.test {
            val first = awaitItem()
            switch.setSource(DataSource.DJI)
            val second = awaitItem()
            assertNotSame(first, second)
            cancelAndConsumeRemainingEvents()
        }
    }

    @Test
    fun `a disposable repository is disposed when switched away`() = runTest {
        val disposable = DisposableFake(mock(backgroundScope))

        val switch = RepositorySwitch(
            initial = DataSource.DJI,
            isAvailable = { true },
            factory = { source -> if (source == DataSource.DJI) disposable else mock(backgroundScope) },
        )
        // Start on DJI (the disposable), then switch to MOCK -> DJI repo should be disposed.
        switch.setSource(DataSource.MOCK)
        assertTrue("expected DJI repository to be disposed on switch-away", disposable.disposed)
    }

    /** A DroneRepository that also tracks disposal, delegating data to a real mock. */
    private class DisposableFake(
        private val inner: MockDroneRepository,
    ) : com.studio71.drone_nav.domain.DroneRepository by inner, DisposableRepository {
        var disposed = false
            private set

        override fun dispose() {
            disposed = true
        }
    }
}

