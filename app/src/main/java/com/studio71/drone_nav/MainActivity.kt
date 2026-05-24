package com.studio71.drone_nav

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.studio71.drone_nav.ui.telemetry.DashboardScreen
import com.studio71.drone_nav.ui.theme.DroneNavTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            DroneNavTheme {
                DashboardScreen()
            }
        }
    }
}

