package com.studio71.drone_nav.ui.control

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ControlScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ControlViewModel = viewModel(factory = ControlViewModel.Factory),
) {
    val enabled by viewModel.enabled.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(message) {
        message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissMessage()
        }
    }
    // Release control (neutral + disable) when leaving the screen.
    DisposableEffect(Unit) { onDispose { viewModel.release() } }

    // Latest per-joystick values so both are sent together.
    val left = remember { doubleArrayOf(0.0, 0.0) }  // x = yaw, y = throttle
    val right = remember { doubleArrayOf(0.0, 0.0) } // x = roll, y = pitch
    fun sendCombined() = viewModel.send(pitch = right[1], roll = right[0], yaw = left[0], throttle = left[1])

    fun pulse(pitch: Double = 0.0, roll: Double = 0.0, yaw: Double = 0.0, throttle: Double = 0.0) {
        scope.launch {
            viewModel.send(pitch, roll, yaw, throttle)
            delay(600)
            viewModel.send(0.0, 0.0, 0.0, 0.0)
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Manual control") },
                navigationIcon = { TextButton(onClick = onBack) { Text("Back") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Button(
                onClick = { viewModel.toggle() },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (enabled) Color(0xFFB71C1C) else MaterialTheme.colorScheme.primary,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (enabled) "Release virtual stick" else "Enable virtual stick") }

            Text(
                "Roll/pitch = velocity (m/s), yaw = angular velocity (deg/s), vertical = velocity, " +
                    "body frame. Release the sticks to hover.",
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Joystick(onMove = { x, y -> left[0] = x; left[1] = y; sendCombined() })
                    Text("Yaw / Throttle", style = MaterialTheme.typography.labelMedium)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Joystick(onMove = { x, y -> right[0] = x; right[1] = y; sendCombined() })
                    Text("Roll / Pitch", style = MaterialTheme.typography.labelMedium)
                }
            }

            DiscreteControls(enabled = enabled, onPulse = ::pulse)
        }
    }
}

@Composable
private fun DiscreteControls(enabled: Boolean, onPulse: (Double, Double, Double, Double) -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Discrete moves (0.6 s pulses)", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onPulse(0.5, 0.0, 0.0, 0.0) }, enabled = enabled) { Text("Forward") }
                OutlinedButton(onClick = { onPulse(-0.5, 0.0, 0.0, 0.0) }, enabled = enabled) { Text("Back") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onPulse(0.0, -0.5, 0.0, 0.0) }, enabled = enabled) { Text("Left") }
                OutlinedButton(onClick = { onPulse(0.0, 0.5, 0.0, 0.0) }, enabled = enabled) { Text("Right") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onPulse(0.0, 0.0, -0.5, 0.0) }, enabled = enabled) { Text("Rotate ⟲") }
                OutlinedButton(onClick = { onPulse(0.0, 0.0, 0.5, 0.0) }, enabled = enabled) { Text("Rotate ⟳") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onPulse(0.0, 0.0, 0.0, 0.5) }, enabled = enabled) { Text("Up") }
                OutlinedButton(onClick = { onPulse(0.0, 0.0, 0.0, -0.5) }, enabled = enabled) { Text("Down") }
            }
        }
    }
}

