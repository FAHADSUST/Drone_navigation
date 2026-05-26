package com.studio71.drone_nav

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import com.studio71.drone_nav.ui.settings.SettingsScreen
import com.studio71.drone_nav.ui.telemetry.DashboardScreen
import com.studio71.drone_nav.ui.theme.DroneNavTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            DroneNavTheme {
                // Lightweight in-app navigation for the prototype (no nav library needed).
                var showSettings by rememberSaveable { mutableStateOf(false) }
                if (showSettings) {
                    SettingsScreen(onBack = { showSettings = false })
                } else {
                    DashboardScreen(onOpenSettings = { showSettings = true })
                }
            }
        }
    }
}

