package com.studio71.drone_nav.di

import com.studio71.drone_nav.domain.DroneRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Holds the currently-active [DroneRepository] and lets it be swapped at runtime. Exposing the active
 * repository as a [StateFlow] is what lets the UI **rebind** live: a ViewModel `flatMapLatest`es over
 * [active], so when the instance changes the dashboard re-collects from the new source automatically.
 *
 * Pure Kotlin (no Android) so the switching behaviour is unit-testable. Instances are cached per
 * source, so switching back and forth keeps each repository's state.
 *
 * @param initial the source to start on.
 * @param isAvailable guard: a source that isn't available (e.g. DJI with no hardware) is never built.
 * @param factory builds the repository for a source; only called for available sources.
 */
class RepositorySwitch(
    initial: DataSource,
    private val isAvailable: (DataSource) -> Boolean,
    private val factory: (DataSource) -> DroneRepository,
) {
    private val cache = mutableMapOf<DataSource, DroneRepository>()

    private val startSource = if (isAvailable(initial)) initial else DataSource.MOCK

    private val _source = MutableStateFlow(startSource)
    val source: StateFlow<DataSource> = _source.asStateFlow()

    private val _active = MutableStateFlow(getOrCreate(startSource))
    val active: StateFlow<DroneRepository> = _active.asStateFlow()

    /**
     * Switch to [target]. Returns success once the active repository is rebound, or failure (with a
     * reason) if the target isn't available — the current source is left untouched on failure.
     *
     * When switching away, a [DisposableRepository] (e.g. the DJI one) is disposed and evicted so its
     * listeners are released — no leaks. It is rebuilt fresh if selected again.
     */
    fun setSource(target: DataSource): Result<Unit> {
        if (_source.value == target) return Result.success(Unit)
        if (!isAvailable(target)) {
            return Result.failure(IllegalStateException("$target is not available on this device"))
        }
        val previousSource = _source.value
        val next = getOrCreate(target)
        _active.value = next
        _source.value = target
        disposeAndEvict(previousSource)
        return Result.success(Unit)
    }

    private fun disposeAndEvict(source: DataSource) {
        val repo = cache[source] ?: return
        if (repo is DisposableRepository) {
            repo.dispose()
            cache.remove(source)
        }
    }

    private fun getOrCreate(source: DataSource): DroneRepository =
        cache.getOrPut(source) { factory(source) }
}

