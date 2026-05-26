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

    private companion object {
        const val KEY_SOURCE = "data_source"
    }
}

