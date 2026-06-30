package com.studio71.drone_nav.di

import android.content.Context

/**
 * Tiny persistence for debug settings (the chosen [DataSource]) using SharedPreferences, so the
 * selection survives app restarts.
 */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("drone_nav_settings", Context.MODE_PRIVATE)

    var dataSource: DataSource
        get() = runCatching { DataSource.valueOf(prefs.getString(KEY_SOURCE, DataSource.MOCK.name)!!) }
            .getOrDefault(DataSource.MOCK)
        set(value) {
            prefs.edit().putString(KEY_SOURCE, value.name).apply()
        }

    /** PX4/MAVLink SITL host (P02). Defaults to the Android-emulator → host loopback. */
    var px4Host: String
        get() = prefs.getString(KEY_PX4_HOST, com.studio71.drone_nav.data.px4.transport.Px4TransportConfig.DEFAULT_HOST)!!
        set(value) {
            prefs.edit().putString(KEY_PX4_HOST, value).apply()
        }

    /** PX4/MAVLink SITL UDP port (P02). Default 14550 (GCS link). */
    var px4Port: Int
        get() = prefs.getInt(KEY_PX4_PORT, com.studio71.drone_nav.data.px4.transport.Px4TransportConfig.DEFAULT_PORT)
        set(value) {
            prefs.edit().putInt(KEY_PX4_PORT, value).apply()
        }

    private companion object {
        const val KEY_SOURCE = "data_source"
        const val KEY_PX4_HOST = "px4_host"
        const val KEY_PX4_PORT = "px4_port"
    }
}

