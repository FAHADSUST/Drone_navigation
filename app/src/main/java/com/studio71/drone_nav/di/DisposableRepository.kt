package com.studio71.drone_nav.di

/**
 * A repository that holds resources (e.g. DJI key subscriptions) which must be released when it's no
 * longer the active source. [RepositorySwitch] disposes such a repository when switching away, so
 * there are no leaked listeners.
 */
interface DisposableRepository {
    fun dispose()
}

