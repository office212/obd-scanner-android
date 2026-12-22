package app.obdscanner.ui.trips

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.obdscanner.R
import app.obdscanner.data.db.StopEntity
import app.obdscanner.data.db.TripPointEntity
import app.obdscanner.domain.fuel.FuelMethod
import app.obdscanner.ui.LocalFmt
import app.obdscanner.ui.components.EmptyState
import app.obdscanner.ui.components.InfoRow
import app.obdscanner.ui.components.LatLon
import app.obdscanner.ui.components.RouteCanvas
import app.obdscanner.ui.components.ScreenTopBar
import app.obdscanner.ui.components.SectionCard
import app.obdscanner.ui.containerFactory
import app.obdscanner.ui.dashboard.HonestFuelCard
import app.obdscanner.ui.dashboard.methodText
import kotlinx.coroutines.launch

@Composable
fun TripDetailScreen(tripId: Long, onBack: () -> Unit) {
    val vm: TripsViewModel = viewModel(factory = containerFactory { TripsViewModel(it) })
    val trip by remember(tripId) { vm.trip(tripId) }.collectAsState(null)
    var points by remember { mutableStateOf<List<TripPointEntity>>(emptyList()) }
    var around by remember { mutableStateOf<Pair<StopEntity?, StopEntity?>>(null to null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val fmt = LocalFmt.current
    LaunchedEffect(trip?.id) {
        trip?.let { points = vm.points(it.id); around = vm.stopsAround(it) }
    }
    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.trip_detail), onBack, actions = {
            IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, stringResource(R.string.delete_trip)) }
        })
        val t = trip ?: return@Column
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(fmt.date(t.startMs) + " · " + fmt.time(t.startMs) + " – " + fmt.time(t.endMs), style = MaterialTheme.typography.titleMedium)
            val idleL = (around.first?.fuelL ?: 0.0) + (around.second?.fuelL ?: 0.0)
            val idleCost = (around.first?.let { it.fuelL * it.fuelPricePerLiter } ?: 0.0) + (around.second?.let { it.fuelL * it.fuelPricePerLiter } ?: 0.0)
            HonestFuelCard(stringResource(R.string.trip), t.distanceKm, t.drivingFuelL, idleL, t.drivingFuelL * t.fuelPricePerLiter, idleCost, fmt, approximate = !t.calibrated)
            SectionCard(title = stringResource(R.string.route)) {
                if (points.size < 2) EmptyState(stringResource(R.string.no_route)) else {
                    RouteCanvas(points.map { LatLon(it.lat, it.lon) }, listOfNotNull(around.first, around.second).mapNotNull { s -> s.lat?.let { LatLon(it, s.lon ?: return@mapNotNull null) } })
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.route_legend), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            SectionCard {
                InfoRow(stringResource(R.string.distance), fmt.distance(t.distanceKm, 2))
                InfoRow(stringResource(R.string.duration), fmt.duration(t.endMs - t.startMs))
                val hours = (t.endMs - t.startMs) / 3_600_000.0
                InfoRow(stringResource(R.string.avg_speed), if (hours > 0) fmt.speed(t.distanceKm / hours) + " " + fmt.speedUnit else "–")
                InfoRow(stringResource(R.string.max_speed), fmt.speed(t.maxSpeedKmh) + " " + fmt.speedUnit)
                InfoRow(stringResource(R.string.driving_fuel), fmt.volume(t.drivingFuelL, 3))
                InfoRow(stringResource(R.string.short_stops), stringResource(R.string.short_stops_value, t.shortStopCount, fmt.duration(t.shortStopMs), fmt.volume(t.shortStopFuelL, 3)))
                InfoRow(stringResource(R.string.idle_before), around.first?.let { fmt.duration(it.endMs - it.startMs) + " · " + fmt.volume(it.fuelL, 3) } ?: stringResource(R.string.none))
                InfoRow(stringResource(R.string.idle_after), around.second?.let { fmt.duration(it.endMs - it.startMs) + " · " + fmt.volume(it.fuelL, 3) } ?: stringResource(R.string.none))
                if (t.gapCount > 0) {
                    InfoRow(stringResource(R.string.data_gaps), stringResource(R.string.data_gaps_value, t.gapCount, fmt.duration(t.gapMs)), valueColor = app.obdscanner.ui.theme.AppColors.Idle)
                }
                InfoRow(stringResource(R.string.cost), fmt.money(t.drivingFuelL * t.fuelPricePerLiter))
                InfoRow(stringResource(R.string.score), t.score.toString())
                InfoRow(stringResource(R.string.harsh_events), "${t.harshAccelerations} / ${t.harshBrakings}")
                InfoRow(
                    stringResource(R.string.trip_ended_by),
                    stringResource(
                        when (t.endReason) {
                            "LONG_STOP" -> R.string.end_long_stop
                            "ENGINE_OFF" -> R.string.end_engine_off
                            "DATA_GAP" -> R.string.end_data_gap
                            else -> R.string.end_session
                        },
                    ),
                )
            }
            Text(
                methodText(runCatching { FuelMethod.valueOf(t.fuelMethod) }.getOrDefault(FuelMethod.NONE), t.calibrated),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(R.string.delete_trip)) },
        confirmButton = { TextButton(onClick = { scope.launch { vm.delete(tripId); confirmDelete = false; onBack() } }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
    )
}
