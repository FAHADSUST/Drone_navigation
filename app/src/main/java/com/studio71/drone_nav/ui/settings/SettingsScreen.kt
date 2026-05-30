package com.studio71.drone_nav.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.studio71.drone_nav.di.DataSource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory),
) {
    val source by viewModel.source.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(message) {
        message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissMessage()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (source == DataSource.MOCK) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFB71C1C)),
                ) {
                    Text(
                        "MOCK MODE ACTIVE",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                    )
                }
            }

            Text("Data source", style = MaterialTheme.typography.titleLarge)

            DataSource.entries.forEach { candidate ->
                SourceRow(
                    title = if (candidate == DataSource.MOCK) "Mock (simulated)" else "DJI aircraft",
                    subtitle = viewModel.subtitle(candidate),
                    selected = source == candidate,
                    enabled = viewModel.isAvailable(candidate),
                    onClick = { viewModel.select(candidate) },
                )
            }

            SimulatorSection(viewModel)
        }
    }
}

@Composable
private fun SimulatorSection(viewModel: SettingsViewModel) {
    val simStatus by viewModel.simulatorStatus.collectAsStateWithLifecycle()
    Text("Aircraft simulator", style = MaterialTheme.typography.titleLarge)
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "Runs on a real, connected aircraft — it simulates flight physics/GPS so the drone " +
                    "won't take off. Different from mock mode (which needs no hardware).",
                style = MaterialTheme.typography.bodySmall,
            )

            if (!viewModel.simulatorAvailable) {
                Text(
                    "Unavailable: requires the DJI SDK on an arm64 device with a connected aircraft.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                var lat by rememberSaveable { mutableStateOf("37.7749") }
                var lon by rememberSaveable { mutableStateOf("-122.4194") }
                var sats by rememberSaveable { mutableStateOf("12") }

                OutlinedTextField(
                    value = lat, onValueChange = { lat = it }, label = { Text("Start latitude") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = lon, onValueChange = { lon = it }, label = { Text("Start longitude") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = sats, onValueChange = { sats = it }, label = { Text("Satellite count") },
                    modifier = Modifier.fillMaxWidth(),
                )

                val status = simStatus.phase.name + (simStatus.message?.let { " — $it" } ?: "")
                Text("Status: $status", style = MaterialTheme.typography.bodyMedium)

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = {
                            val la = lat.toDoubleOrNull()
                            val lo = lon.toDoubleOrNull()
                            val sa = sats.toIntOrNull()
                            if (la != null && lo != null && sa != null) {
                                viewModel.enableSimulator(la, lo, sa)
                            }
                        },
                        enabled = !simStatus.isActive && !simStatus.isBusy,
                        modifier = Modifier.weight(1f),
                    ) { Text("Enable") }
                    OutlinedButton(
                        onClick = { viewModel.disableSimulator() },
                        enabled = simStatus.isActive && !simStatus.isBusy,
                        modifier = Modifier.weight(1f),
                    ) { Text("Disable") }
                }
            }
        }
    }
}

@Composable
private fun SourceRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RadioButton(selected = selected, onClick = onClick, enabled = enabled)
            Column {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (enabled) Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(subtitle, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

