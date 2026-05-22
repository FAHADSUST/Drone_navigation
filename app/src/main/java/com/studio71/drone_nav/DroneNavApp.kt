package com.studio71.drone_nav

import android.app.Application
import com.studio71.drone_nav.di.ServiceLocator

/**
 * Application entry point. Initialises the DI container. DJI SDK registration is added here in Step 06.
 */
class DroneNavApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ServiceLocator.init(this)
    }
}

