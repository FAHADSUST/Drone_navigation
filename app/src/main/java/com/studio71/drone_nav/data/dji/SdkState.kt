package com.studio71.drone_nav.data.dji

/**
 * App-facing view of the DJI SDK registration + product-connection lifecycle. Deliberately contains
 * **no** `dji.v5.*` types, so the UI can render it without depending on the SDK.
 *
 * Registration flow (MSDK V5): init → INITIALIZE_COMPLETE → registerApp() → onRegisterSuccess/Failure,
 * after which the aircraft can connect/disconnect independently.
 */
sealed interface SdkState {
    /** Registration not attempted yet. */
    data object NotStarted : SdkState

    /** SDKManager.init() called, waiting for INITIALIZE_COMPLETE. */
    data object Initializing : SdkState

    /** registerApp() called, waiting for the register result. */
    data object Registering : SdkState

    /** Registered with DJI. [productConnected] tracks whether an aircraft is currently attached. */
    data class Registered(
        val productConnected: Boolean = false,
        val productId: Int? = null,
    ) : SdkState

    /** Registration failed (e.g. bad key, no network). Message is user-visible. */
    data class RegistrationFailed(val message: String) : SdkState

    /** The DJI path is not available on this run (no API key, not arm64, or native install failed). */
    data class Unavailable(val reason: String) : SdkState
}

