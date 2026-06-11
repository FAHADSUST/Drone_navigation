package com.studio71.drone_nav

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import com.studio71.drone_nav.ui.control.ControlScreen
import com.studio71.drone_nav.ui.planner.MissionPlannerScreen
import com.studio71.drone_nav.ui.settings.SettingsScreen
import com.studio71.drone_nav.ui.telemetry.DashboardScreen
import com.studio71.drone_nav.ui.theme.DroneNavTheme

private enum class Screen { Dashboard, Settings, Control, Planner }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            DroneNavTheme {
                // Lightweight in-app navigation for the prototype (no nav library needed).
                var screen by rememberSaveable { mutableStateOf(Screen.Dashboard) }
                when (screen) {
                    Screen.Dashboard -> DashboardScreen(
                        onOpenSettings = { screen = Screen.Settings },
                        onOpenControls = { screen = Screen.Control },
                        onOpenPlanner = { screen = Screen.Planner },
                    )
                    Screen.Settings -> SettingsScreen(onBack = { screen = Screen.Dashboard })
                    Screen.Control -> ControlScreen(onBack = { screen = Screen.Dashboard })
                    Screen.Planner -> MissionPlannerScreen(onBack = { screen = Screen.Dashboard })
                }
            }
        }
    }
}

