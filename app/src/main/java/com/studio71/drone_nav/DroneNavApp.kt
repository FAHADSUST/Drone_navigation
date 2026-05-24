package com.studio71.drone_nav

import android.app.Application
import android.content.Context
import android.util.Log
import com.studio71.drone_nav.data.dji.DjiEnvironment
import com.studio71.drone_nav.di.ServiceLocator

/**
 * Application entry point.
 *
 * MSDK V5 requires `com.cySdkyc.clx.Helper.install(this)` to run in [attachBaseContext] before any
 * SDK call — it unpacks/decrypts the SDK's native code. We only do this when the DJI path can
 * actually work (API key present AND arm64 device), and wrap it in try/catch, so mock mode keeps
 * running on any device (including the emulator) with no key.
 */
class DroneNavApp : Application() {

    override fun attachBaseContext(base: Context?) {
        super.attachBaseContext(base)
        if (DjiEnvironment.isDjiPossible()) {
            runCatching { com.cySdkyc.clx.Helper.install(this) }
                .onFailure { Log.e(TAG, "DJI Helper.install failed; staying in mock mode", it) }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ServiceLocator.init(this)
        // Attempt DJI registration if possible; otherwise this records a visible mock-mode notice.
        ServiceLocator.container().startDjiIfPossible()
    }

    private companion object {
        const val TAG = "DroneNavApp"
    }
}

