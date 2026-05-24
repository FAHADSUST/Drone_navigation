package com.studio71.drone_nav.data.dji

import android.app.Application
import android.util.Log
import dji.v5.common.error.IDJIError
import dji.v5.common.register.DJISDKInitEvent
import dji.v5.manager.SDKManager
import dji.v5.manager.interfaces.SDKManagerCallback
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Wraps MSDK V5 registration behind a Kotlin [StateFlow]. This is the **only** place `SDKManager` and
 * the DJI callbacks are touched; everything above the data layer sees the SDK-free [SdkState].
 *
 * Registration lifecycle (verified against the official sample, 5.15.0):
 *  1. `SDKManager.getInstance().init(context, callback)`
 *  2. callback `onInitProcess(INITIALIZE_COMPLETE, _)` → call `registerApp()`
 *  3. callback `onRegisterSuccess()` / `onRegisterFailure(error)`
 *  4. `onProductConnect/Disconnect(productId)` as an aircraft attaches/detaches
 *
 * Prerequisite: `com.cySdkyc.clx.Helper.install(application)` must have run in
 * `Application.attachBaseContext` before any `SDKManager` call — handled in `DroneNavApp`.
 */
class DjiSdkRegistrar(private val application: Application) {

    private val _state = MutableStateFlow<SdkState>(SdkState.NotStarted)
    val state: StateFlow<SdkState> = _state.asStateFlow()

    /** Mark the DJI path unavailable (e.g. no key / not arm64) so the UI can show a mock-mode notice. */
    fun markUnavailable(reason: String) {
        _state.value = SdkState.Unavailable(reason)
    }

    /** Begin SDK init + registration. Safe to call once; touching the SDK is wrapped in try/catch so a
     *  failure degrades to a visible "unavailable" state instead of crashing the app. */
    fun register() {
        if (_state.value != SdkState.NotStarted) return
        _state.value = SdkState.Initializing
        try {
            SDKManager.getInstance().init(application, object : SDKManagerCallback {
                override fun onRegisterSuccess() {
                    Log.i(TAG, "DJI SDK registered")
                    _state.value = SdkState.Registered()
                }

                override fun onRegisterFailure(error: IDJIError) {
                    val message = error.description().ifBlank { error.toString() }
                    Log.w(TAG, "DJI registration failed: $message")
                    _state.value = SdkState.RegistrationFailed(message)
                }

                override fun onProductConnect(productId: Int) = updateProduct(connected = true, id = productId)

                override fun onProductDisconnect(productId: Int) = updateProduct(connected = false, id = productId)

                override fun onProductChanged(productId: Int) {
                    val current = _state.value
                    if (current is SdkState.Registered && current.productConnected) {
                        _state.value = current.copy(productId = productId)
                    }
                }

                override fun onInitProcess(event: DJISDKInitEvent, totalProcess: Int) {
                    if (event == DJISDKInitEvent.INITIALIZE_COMPLETE) {
                        _state.value = SdkState.Registering
                        // Must be called once init completes (per the official sample).
                        SDKManager.getInstance().registerApp()
                    }
                }

                override fun onDatabaseDownloadProgress(current: Long, total: Long) {
                    // Fly-safe database download progress; not surfaced in this prototype.
                }
            })
        } catch (t: Throwable) {
            Log.e(TAG, "DJI SDK init failed", t)
            _state.value = SdkState.Unavailable("SDK init failed: ${t.message}")
        }
    }

    /** Release the SDK (call on teardown). No-op if the SDK was never initialised. */
    fun destroy() {
        runCatching { SDKManager.getInstance().destroy() }
    }

    private fun updateProduct(connected: Boolean, id: Int) {
        val current = _state.value
        if (current is SdkState.Registered) {
            _state.value = current.copy(productConnected = connected, productId = if (connected) id else null)
        }
    }

    private companion object {
        const val TAG = "DjiSdkRegistrar"
    }
}

