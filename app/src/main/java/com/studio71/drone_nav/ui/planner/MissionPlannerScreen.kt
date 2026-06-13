package com.studio71.drone_nav.ui.planner

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberCameraPositionState
import com.studio71.drone_nav.BuildConfig
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MissionPlannerScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MissionPlannerViewModel = viewModel(factory = MissionPlannerViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var missionName by rememberSaveable { mutableStateOf("Mission 1") }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissMessage()
        }
    }

    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(LatLng(37.7749, -122.4194), 12f)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Mission planner") },
                navigationIcon = { TextButton(onClick = onBack) { Text("Back") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (BuildConfig.GMAP_API_KEY.isBlank()) {
                Text(
                    "No Google Maps key — tiles are blank, but tapping still adds waypoints.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }

            GoogleMap(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp),
                cameraPositionState = cameraPositionState,
                onMapClick = { latLng -> viewModel.addWaypoint(latLng.latitude, latLng.longitude) },
            ) {
                state.waypoints.forEachIndexed { i, wp ->
                    Marker(
                        state = MarkerState(position = LatLng(wp.latitude, wp.longitude)),
                        title = "WP ${i + 1}",
                        snippet = "${wp.altitude.roundToInt()} m",
                    )
                }
                if (state.waypoints.size >= 2) {
                    Polyline(points = state.waypoints.map { LatLng(it.latitude, it.longitude) }, color = Color(0xFF00B0FF))
                }
            }

            StatsCard(state)

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val progress = if (state.totalLegs > 0) {
                        "Leg ${state.currentLeg.coerceAtLeast(1)} / ${state.totalLegs}"
                    } else {
                        "Idle"
                    }
                    Text(progress, style = MaterialTheme.typography.titleSmall)
                    Text(
                        String.format(
                            Locale.US,
                            "Distance to target: %.1f m   Remaining: %.1f m",
                            state.distanceToTargetMeters,
                            state.remainingDistanceMeters,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { viewModel.startMission() },
                            enabled = !state.isExecuting,
                            modifier = Modifier.fillMaxWidth(0.48f),
                        ) { Text("Start mission") }
                        OutlinedButton(
                            onClick = { viewModel.abortMission() },
                            enabled = state.isExecuting,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Abort → hover") }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = missionName,
                    onValueChange = { missionName = it },
                    label = { Text("Name") },
                    modifier = Modifier.fillMaxWidth(0.58f),
                    singleLine = true,
                )
                Button(onClick = { viewModel.save(missionName) }) { Text("Save") }
                OutlinedButton(onClick = { viewModel.load(missionName) }) { Text("Load") }
            }

            if (state.savedNames.isNotEmpty()) {
                Text(
                    "Saved: ${state.savedNames.joinToString()}",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }

            Row(
                modifier = Modifier.padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "Waypoints",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text("Drag rows to reorder", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { viewModel.clear() }, enabled = !state.isExecuting) { Text("Clear all") }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(state.waypoints, key = { i, _ -> "row$i" }) { i, wp ->
                    WaypointRow(
                        index = i,
                        latitude = wp.latitude,
                        longitude = wp.longitude,
                        altitude = wp.altitude,
                        onAltitude = { viewModel.setAltitude(i, it) },
                        onMoveBy = { delta -> viewModel.moveBy(i, delta) },
                        onDelete = { viewModel.removeAt(i) },
                        enabled = !state.isExecuting,
                    )
                }
            }
        }
    }
}

@Composable
private fun StatsCard(state: PlannerUiState) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        colors = CardDefaults.cardColors(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text("Total distance", style = MaterialTheme.typography.labelMedium)
                Text(
                    String.format(Locale.US, "%.1f m", state.totalDistanceMeters),
                    fontWeight = FontWeight.Bold,
                )
            }
            Column {
                Text("Est. duration", style = MaterialTheme.typography.labelMedium)
                Text(formatDuration(state.estimatedDurationSeconds), fontWeight = FontWeight.Bold)
            }
            Column {
                Text("Waypoints", style = MaterialTheme.typography.labelMedium)
                Text("${state.waypoints.size}", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun WaypointRow(
    index: Int,
    latitude: Double,
    longitude: Double,
    altitude: Double,
    onAltitude: (Double) -> Unit,
    onMoveBy: (Int) -> Unit,
    onDelete: () -> Unit,
    enabled: Boolean,
) {
    var altText by rememberSaveable(index) { mutableStateOf(altitude.roundToInt().toString()) }
    var dragDeltaPx by rememberSaveable(index) { mutableStateOf(0f) }
    val dragStepPx = with(LocalDensity.current) { 72.dp.toPx() }

    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(index) {
                    if (!enabled) return@pointerInput
                    detectDragGestures(
                        onDragCancel = { dragDeltaPx = 0f },
                        onDragEnd = {
                            val steps = (dragDeltaPx / dragStepPx).roundToInt()
                            if (steps != 0) onMoveBy(steps)
                            dragDeltaPx = 0f
                        },
                    ) { change, dragAmount ->
                        change.consume()
                        dragDeltaPx += dragAmount.y
                    }
                }
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth(0.5f)) {
                Text("WP ${index + 1}", fontWeight = FontWeight.Bold)
                Text(
                    String.format(Locale.US, "%.5f, %.5f", latitude, longitude),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            OutlinedTextField(
                value = altText,
                onValueChange = {
                    altText = it
                    it.toDoubleOrNull()?.let(onAltitude)
                },
                label = { Text("Alt m") },
                singleLine = true,
                enabled = enabled,
                modifier = Modifier.height(56.dp).padding(top = 0.dp),
            )
            Text(
                "⇅",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            TextButton(onClick = onDelete, enabled = enabled) { Text("✕") }
        }
    }
}

private fun formatDuration(seconds: Double): String {
    val s = seconds.roundToInt()
    val m = s / 60
    val rem = s % 60
    return if (m > 0) "${m}m ${rem}s" else "${rem}s"
}


