package com.studio71.drone_nav.data.dji

import android.os.Build
import com.studio71.drone_nav.BuildConfig

/**
 * Decides whether the real DJI path can even be attempted on this run. Keeps the "degrade to mock"
 * rules in one place so the app never crashes trying to load the SDK where it can't run.
 */
object DjiEnvironment {

    /** A DJI app key was provided at build time via local.properties. */
    fun hasApiKey(): Boolean = BuildConfig.DJI_API_KEY.isNotBlank()

    /** MSDK V5 only runs on arm64-v8a devices (never the x86 emulator). */
    fun isArm64(): Boolean = Build.SUPPORTED_ABIS.any { it == "arm64-v8a" }

    /** True only when both conditions hold; otherwise the app stays in mock mode. */
    fun isDjiPossible(): Boolean = hasApiKey() && isArm64()

    /** Human-readable reason the DJI path is unavailable, or null if it is available. */
    fun unavailableReason(): String? = when {
        !isArm64() -> "Requires an arm64-v8a device — running in mock mode"
        !hasApiKey() -> "No DJI API key — running in mock mode"
        else -> null
    }
}

