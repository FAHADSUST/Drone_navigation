package com.studio71.drone_nav.di

import android.app.Application

/**
 * Global access point to the [AppContainer], initialised once from [Application.onCreate].
 * Keeps DI wiring to a single, easily-explained place for this prototype.
 */
object ServiceLocator {
    @Volatile
    private var container: AppContainer? = null

    fun init(application: Application) {
        if (container == null) {
            container = AppContainer(application)
        }
    }

    fun container(): AppContainer =
        container ?: error("ServiceLocator not initialised. Call ServiceLocator.init() in Application.onCreate().")
}

