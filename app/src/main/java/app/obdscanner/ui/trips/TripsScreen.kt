package app.obdscanner.ui.trips

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.obdscanner.R
import app.obdscanner.data.db.StopEntity
import app.obdscanner.data.db.TripEntity
import app.obdscanner.data.export.Sharer
import app.obdscanner.domain.trip.StopKind
import app.obdscanner.ui.LocalFmt
import app.obdscanner.ui.components.EmptyState
import app.obdscanner.ui.components.ScreenTopBar
import app.obdscanner.ui.containerFactory
import app.obdscanner.ui.dashboard.HonestFuelCard
import app.obdscanner.ui.dashboard.approx
import app.obdscanner.ui.format.Fmt
import app.obdscanner.ui.theme.AppColors
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TripsScreen(onOpenTrip: (Long) -> Unit) {
    val vm: TripsViewModel = viewModel(factory = containerFactory { TripsViewModel(it) })
    val week by vm.weekMode.collectAsState()
    val period by vm.period.collectAsState()
    val fmt = LocalFmt.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val exportTitle = stringResource(R.string.export_trips_title)

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.trips_title), actions = {
            IconButton(onClick = {
                scope.launch { vm.csvAll()?.let { Sharer.shareText(context, "trips.csv", "text/csv", it, exportTitle) } }
            }) { Icon(Icons.Filled.IosShare, stringResource(R.string.export_csv)) }
        })
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            SegmentedButton(!week, { vm.weekMode.value = false }, SegmentedButtonDefaults.itemShape(0, 2)) { Text(stringResource(R.string.day)) }
            SegmentedButton(week, { vm.weekMode.value = true }, SegmentedButtonDefaults.itemShape(1, 2)) { Text(stringResource(R.string.week)) }
        }
        val p = period
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.shift(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.previous)) }
            TextButton(onClick = vm::today, modifier = Modifier.weight(1f)) {
                Text(
                    if (p == null) "" else if (week) fmt.date(p.from) + " – " + fmt.date(p.to - 1) else fmt.date(p.from),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            IconButton(onClick = { vm.shift(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.next)) }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (p == null) return@LazyColumn
            val t = p.totals
            item { HonestFuelCard(stringResource(if (week) R.string.week else R.string.day), t.distanceKm, t.drivingFuelL, t.idleFuelL, t.drivingCost, t.idleCost, fmt, approximate = p.trips.any { !it.calibrated }) }
            if (week) {
                item { WeekChart(p, fmt) }
            }
            if (p.trips.isEmpty() && p.stops.isEmpty()) {
                item { EmptyState(stringResource(if (week) R.string.no_trips_week else R.string.no_trips_day)) }
            }
            val rows: List<Any> = (p.trips + p.stops).sortedByDescending { if (it is TripEntity) it.startMs else (it as StopEntity).startMs }
            items(rows, key = { if (it is TripEntity) "t${it.id}" else "s${(it as StopEntity).id}" }) { row ->
                when (row) {
                    is TripEntity -> TripRow(row, fmt, week) { onOpenTrip(row.id) }
                    is StopEntity -> StopRow(row, fmt, week)
                }
            }
        }
    }
}

@Composable
private fun TripRow(t: TripEntity, fmt: Fmt, showDate: Boolean, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).let { it }) { Canvas(Modifier.fillMaxSize()) { drawCircle(AppColors.Good) } }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text((if (showDate) fmt.date(t.startMs) + " · " else "") + fmt.time(t.startMs) + " – " + fmt.time(t.endMs), fontWeight = FontWeight.SemiBold)
                Text(
                    fmt.distance(t.distanceKm) + " · " + fmt.duration(t.endMs - t.startMs) +
                        (if (t.shortStopCount > 0) " · " + stringResource(R.string.short_stops_count, t.shortStopCount) else "") +
                        if (t.gapCount > 0) " · " + stringResource(R.string.data_gap_short, fmt.duration(t.gapMs)) else "",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(approx(fmt.economy(t.distanceKm, t.drivingFuelL), !t.calibrated) + " " + fmt.economyUnit, fontWeight = FontWeight.Bold, color = AppColors.Good)
                Text(fmt.money(t.drivingFuelL * t.fuelPricePerLiter) + " · " + t.score, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun StopRow(s: StopEntity, fmt: Fmt, showDate: Boolean) {
    val stationary = s.kind == StopKind.STATIONARY_RUN.name
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = AppColors.Idle.copy(alpha = 0.10f))) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp)) { Canvas(Modifier.fillMaxSize()) { drawCircle(AppColors.Idle) } }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(if (stationary) R.string.stationary_run else R.string.idle_stop), fontWeight = FontWeight.SemiBold, color = AppColors.Idle)
                Text(
                    (if (showDate) fmt.date(s.startMs) + " · " else "") + fmt.time(s.startMs) + " · " + fmt.duration(s.endMs - s.startMs) +
                        if (s.endedByEngineOff) " · " + stringResource(R.string.engine_off_after) else "",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(fmt.volume(s.fuelL, 3), fontWeight = FontWeight.Bold, color = AppColors.Idle)
                Text(fmt.money(s.fuelL * s.fuelPricePerLiter), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun WeekChart(p: PeriodData, fmt: Fmt) {
    val days = (0 until 7).map { i ->
        val from = Days.addDays(p.from, i)
        val to = Days.addDays(from, 1)
        val drive = p.trips.filter { it.startMs in from until to }.sumOf { it.drivingFuelL }
        val idle = p.stops.filter { it.startMs in from until to }.sumOf { it.fuelL }
        Triple(from, drive, idle)
    }
    val max = days.maxOf { it.second + it.third }.coerceAtLeast(0.01)
    val dayFmt = SimpleDateFormat("EEE", Locale.getDefault())
    app.obdscanner.ui.components.SectionCard(title = stringResource(R.string.week_driving_vs_idle)) {
        Row(Modifier.fillMaxWidth().height(140.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Bottom) {
            days.forEach { (from, drive, idle) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Canvas(Modifier.width(18.dp).height(110.dp)) {
                        val hDrive = (drive / max * size.height).toFloat()
                        val hIdle = (idle / max * size.height).toFloat()
                        drawRect(AppColors.Good, Offset(0f, size.height - hDrive), Size(size.width, hDrive))
                        drawRect(AppColors.Idle, Offset(0f, size.height - hDrive - hIdle), Size(size.width, hIdle))
                    }
                    Text(dayFmt.format(Date(from)), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text("■ " + stringResource(R.string.driving_economy) + "   ■ " + stringResource(R.string.idling) + " (" + fmt.volumeUnit + ")", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
