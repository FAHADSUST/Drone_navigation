package com.studio71.drone_nav.ui.telemetry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.studio71.drone_nav.data.dji.SdkState
import com.studio71.drone_nav.di.DataSource
import com.studio71.drone_nav.domain.model.ConnectionState
import com.studio71.drone_nav.domain.model.FlightState
import com.studio71.drone_nav.domain.model.Telemetry
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    onOpenSettings: () -> Unit,
    onOpenControls: () -> Unit,
    onOpenPlanner: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TelemetryViewModel = viewModel(factory = TelemetryViewModel.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissMessage()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Drone Nav") },
                actions = {
                    TextButton(onClick = onOpenPlanner) { Text("Planner") }
                    TextButton(onClick = onOpenControls) { Text("Controls") }
                    TextButton(onClick = onOpenSettings) { Text("Settings") }
                },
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.activeSource == DataSource.MOCK) {
                MockModeBanner()
            }
            if (state.simulatorStatus.isActive) {
                SimulatorActiveBanner()
            }
            SdkNotice(state.sdkState)
            StatusBanner(state.connection, state.flightState)
            InstrumentsRow(state.telemetry)
            GpsCard(state.telemetry)
            MotionCard(state.telemetry)
            ActionButtons(
                flightState = state.flightState,
                onTakeOff = viewModel::takeOff,
                onLand = viewModel::land,
            )
        }
    }
}

@Composable
private fun MockModeBanner() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFB71C1C)),
    ) {
        Text(
            "MOCK MODE — SIMULATED FLIGHT, NOT A REAL AIRCRAFT",
            color = Color.White,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
        )
    }
}

@Composable
private fun SimulatorActiveBanner() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF00695C)),
    ) {
        Text(
            "SIMULATOR ACTIVE — real aircraft, simulated flight",
            color = Color.White,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
        )
    }
}

@Composable
private fun SdkNotice(sdkState: SdkState) {
    val (bg, text) = when (sdkState) {
        is SdkState.Unavailable -> Color(0xFF6A4C00) to "MOCK MODE — ${sdkState.reason}"
        SdkState.NotStarted -> Color(0xFF37474F) to "DJI: not started"
        SdkState.Initializing -> Color(0xFF37474F) to "DJI: initializing…"
        SdkState.Registering -> Color(0xFF37474F) to "DJI: registering…"
        is SdkState.Registered -> Color(0xFF1B5E20) to
            if (sdkState.productConnected) "DJI REGISTERED — aircraft connected" else "DJI REGISTERED — no aircraft"
        is SdkState.RegistrationFailed -> Color(0xFF7F0000) to "DJI registration failed: ${sdkState.message}"
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = bg),
    ) {
        Text(
            text,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
        )
    }
}

@Composable
private fun StatusBanner(connection: ConnectionState, flightState: FlightState) {
    val (bg, label) = when (connection) {
        ConnectionState.Connected -> Color(0xFF2E7D32) to "CONNECTED"
        ConnectionState.Connecting -> Color(0xFFF9A825) to "CONNECTING…"
        ConnectionState.Disconnected -> Color(0xFFC62828) to "DISCONNECTED"
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = bg),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, color = Color.White, fontWeight = FontWeight.Bold)
            Text(flightState.name, color = Color.White, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun InstrumentsRow(telemetry: Telemetry) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                ArtificialHorizon(
                    pitchDegrees = telemetry.attitude.pitch,
                    rollDegrees = telemetry.attitude.roll,
                )
                Text("Attitude", style = MaterialTheme.typography.labelMedium)
                Text(
                    "P ${fmt(telemetry.attitude.pitch)}°  R ${fmt(telemetry.attitude.roll)}°",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Compass(headingDegrees = telemetry.attitude.yaw)
                Text("Heading", style = MaterialTheme.typography.labelMedium)
                Text("${fmt(telemetry.attitude.yaw)}°", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun GpsCard(telemetry: Telemetry) {
    InfoCard("GPS") {
        InfoRow("Latitude", String.format(Locale.US, "%.6f", telemetry.gps.latitude))
        InfoRow("Longitude", String.format(Locale.US, "%.6f", telemetry.gps.longitude))
        InfoRow("Satellites", telemetry.gps.satellites.toString())
        InfoRow("RTK fixed", if (telemetry.gps.isRtkFixed) "YES" else "no")
        InfoRow("Battery", "${telemetry.batteryPercent}%")
    }
}

@Composable
private fun MotionCard(telemetry: Telemetry) {
    InfoCard("Altitude & Speed") {
        InfoRow("Altitude AGL", "${fmt(telemetry.altitude.agl)} m")
        InfoRow("Altitude MSL", "${fmt(telemetry.altitude.msl)} m")
        InfoRow("Horizontal speed", "${fmt(telemetry.velocity.horizontalSpeed)} m/s")
        InfoRow("Vertical speed", "${fmt(telemetry.velocity.verticalSpeed)} m/s")
    }
}

@Composable
private fun ActionButtons(
    flightState: FlightState,
    onTakeOff: () -> Unit,
    onLand: () -> Unit,
) {
    val canTakeOff = flightState == FlightState.Ready || flightState == FlightState.Landed
    val canLand = flightState == FlightState.Flying || flightState == FlightState.TakingOff
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Button(onClick = onTakeOff, enabled = canTakeOff, modifier = Modifier.weight(1f)) {
            Text("Take off")
        }
        OutlinedButton(onClick = onLand, enabled = canLand, modifier = Modifier.weight(1f)) {
            Text("Land")
        }
    }
}

@Composable
private fun InfoCard(title: String, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.width(4.dp))
            content()
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
        )
    }
}

private fun fmt(value: Double): String = String.format(Locale.US, "%.1f", value)


