package app.obdscanner.ui.fuel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.obdscanner.R
import app.obdscanner.data.db.FillUpEntity
import app.obdscanner.data.export.CsvExporter
import app.obdscanner.data.export.Sharer
import app.obdscanner.domain.fuel.FillUpAnalyzer
import app.obdscanner.ui.LocalFmt
import app.obdscanner.ui.components.EmptyState
import app.obdscanner.ui.components.InfoRow
import app.obdscanner.ui.components.NumberField
import app.obdscanner.ui.components.ScreenTopBar
import app.obdscanner.ui.components.SectionCard
import app.obdscanner.ui.components.parseNumber
import app.obdscanner.ui.containerFactory
import app.obdscanner.ui.format.Fmt
import app.obdscanner.ui.theme.AppColors
import kotlin.math.abs

@Composable
fun FuelScreen() {
    val vm: FuelViewModel = viewModel(factory = containerFactory { FuelViewModel(it) })
    val st by vm.state.collectAsState()
    val fmt = LocalFmt.current
    val context = LocalContext.current
    var editing by remember { mutableStateOf<FillUpEntity?>(null) }
    var priceDialog by remember { mutableStateOf(false) }
    var factorDialog by remember { mutableStateOf(false) }
    val exportTitle = stringResource(R.string.export_fillups_title)

    Scaffold(
        topBar = {
            ScreenTopBar(stringResource(R.string.fuel_title), actions = {
                st?.let { s -> IconButton(onClick = { Sharer.shareText(context, "fillups.csv", "text/csv", CsvExporter.fillUps(s.fillUps.reversed()), exportTitle) }) { Icon(Icons.Filled.IosShare, stringResource(R.string.export_csv)) } }
            })
        },
        floatingActionButton = {
            st?.let { s ->
                ExtendedFloatingActionButton(
                    onClick = { editing = FillUpEntity(vehicleId = s.vehicle.id, timeMs = System.currentTimeMillis(), liters = 0.0, totalCost = 0.0, odometerKm = s.odometerKm ?: 0.0) },
                    icon = { Icon(Icons.Filled.Add, null) }, text = { Text(stringResource(R.string.add_fillup)) },
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        val s = st
        if (s == null) { EmptyState(stringResource(R.string.no_vehicle), Modifier.padding(pad)); return@Scaffold }
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                SectionCard(title = stringResource(R.string.calibration), accent = if (s.vehicle.fuelCalibrated) AppColors.Good else AppColors.Idle) {
                    Text(stringResource(R.string.calibration_current, fmt.number(s.vehicle.fuelCalibrationFactor, 3), stringResource(if (s.vehicle.fuelCalibrated) R.string.calibrated else R.string.uncalibrated)))
                    s.lastMethod?.let { m ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.fuel_your_car, app.obdscanner.ui.dashboard.methodText(m, s.vehicle.fuelCalibrated)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (s.vehicle.fuelCalibrated) MaterialTheme.colorScheme.onSurface else AppColors.Idle,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    val sug = s.suggestion
                    if (sug != null && abs(sug.suggestedFactor - sug.currentFactor) > 0.005) {
                        val diffPct = abs(1 - sug.currentFactor / sug.suggestedFactor) * 100
                        val reads = stringResource(if (sug.suggestedFactor > sug.currentFactor) R.string.reads_low else R.string.reads_high, fmt.number(diffPct, 1))
                        Text(stringResource(R.string.calibration_suggest, reads, fmt.number(sug.suggestedFactor, 3), sug.basedOnIntervals, fmt.distance(sug.distanceKm, 0)))
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { vm.setFactor(s.vehicle, sug.suggestedFactor) }) { Text(stringResource(R.string.apply_calibration)) }
                    } else if (sug == null) {
                        Text(stringResource(R.string.calibration_none, fmt.distance(FillUpAnalyzer.MIN_INTERVAL_KM, 0)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { factorDialog = true }) { Text(stringResource(R.string.set_factor_manually)) }
                }
            }
            item {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.fuel_price), style = MaterialTheme.typography.labelMedium)
                            Text(stringResource(R.string.fuel_price_value, fmt.money(fmt.pricePerUserUnit(s.vehicle.fuelPricePerLiter)), fmt.volumeUnit), fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(onClick = { priceDialog = true }) { Text(stringResource(R.string.set_fuel_price)) }
                    }
                }
            }
            if (s.intervals.isNotEmpty()) item {
                SectionCard(title = stringResource(R.string.measured_vs_app)) {
                    s.intervals.take(6).forEach { iv ->
                        val measured = fmt.economyWithUnit(iv.distanceKm, iv.litersMeasured)
                        val est = iv.litersEstimated?.let { fmt.economyWithUnit(iv.distanceKm, it) } ?: stringResource(R.string.not_tracked)
                        InfoRow(fmt.date(iv.to.timeMs) + " · " + fmt.distance(iv.distanceKm, 0), stringResource(R.string.measured) + " " + measured + "\n" + stringResource(R.string.app_estimate) + " " + est)
                    }
                }
            }
            item { Text(stringResource(R.string.fillups), style = MaterialTheme.typography.titleMedium) }
            if (s.fillUps.isEmpty()) item { EmptyState(stringResource(R.string.no_fillups)) }
            items(s.fillUps, key = { it.id }) { f -> FillUpRow(f, fmt) { editing = f } }
            item {
                SectionCard(title = stringResource(R.string.how_fuel_is_estimated)) {
                    Text(stringResource(R.string.fuel_method_explainer), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        editing?.let { f -> FillUpDialog(f, fmt, onDismiss = { editing = null }, onSave = { vm.save(it); editing = null }, onDelete = { vm.delete(f.id); editing = null }) }
        if (priceDialog) SingleNumberDialog(
            stringResource(R.string.set_fuel_price), stringResource(R.string.price_per_unit, fmt.currency, fmt.volumeUnit),
            fmt.number(fmt.pricePerUserUnit(s.vehicle.fuelPricePerLiter), 3), onDismiss = { priceDialog = false },
        ) { vm.setPrice(s.vehicle, fmt.pricePerLiterFromUser(it)); priceDialog = false }
        if (factorDialog) SingleNumberDialog(
            stringResource(R.string.set_factor_manually), stringResource(R.string.calibration_factor), s.vehicle.fuelCalibrationFactor.toString(),
            onDismiss = { factorDialog = false },
        ) { vm.setFactor(s.vehicle, it); factorDialog = false }
    }
}

@Composable
private fun FillUpRow(f: FillUpEntity, fmt: Fmt, onClick: () -> Unit) {
    SectionCard(Modifier.clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(fmt.date(f.timeMs), fontWeight = FontWeight.SemiBold)
                Text(fmt.distance(f.odometerKm, 0) + if (!f.fullTank) " · " + stringResource(R.string.partial) else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(fmt.volume(f.liters), fontWeight = FontWeight.Bold)
                Text(fmt.money(f.totalCost), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun SingleNumberDialog(title: String, label: String, initial: String, onDismiss: () -> Unit, onOk: (Double) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val v = parseNumber(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { NumberField(text, { text = it }, label, isError = v == null) },
        confirmButton = { TextButton(enabled = v != null, onClick = { v?.let(onOk) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun FillUpDialog(f: FillUpEntity, fmt: Fmt, onDismiss: () -> Unit, onSave: (FillUpEntity) -> Unit, onDelete: () -> Unit) {
    var volume by remember { mutableStateOf(if (f.liters > 0) fmt.number(fmt.volumeValue(f.liters), 3) else "") }
    var cost by remember { mutableStateOf(if (f.totalCost > 0) fmt.number(f.totalCost, 2) else "") }
    var odo by remember { mutableStateOf(if (f.odometerKm > 0) fmt.number(fmt.distanceValue(f.odometerKm), 0) else "") }
    var full by remember { mutableStateOf(f.fullTank) }
    var note by remember { mutableStateOf(f.note) }
    val vol = parseNumber(volume)
    val c = parseNumber(cost)
    val o = parseNumber(odo)
    val valid = vol != null && vol > 0 && c != null && o != null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (f.id == 0L) R.string.add_fillup else R.string.edit_fillup) + " · " + fmt.date(f.timeMs)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                NumberField(volume, { volume = it }, stringResource(R.string.fillup_volume, fmt.volumeUnit), Modifier.fillMaxWidth())
                NumberField(cost, { cost = it }, stringResource(R.string.fillup_total_price, fmt.currency), Modifier.fillMaxWidth())
                NumberField(odo, { odo = it }, stringResource(R.string.fillup_odometer, fmt.distanceUnit), Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(full, { full = it })
                    Column {
                        Text(stringResource(R.string.fillup_full))
                        Text(stringResource(R.string.fillup_full_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                OutlinedTextField(note, { note = it }, label = { Text(stringResource(R.string.fillup_note)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                onSave(f.copy(liters = fmt.volumeFromUser(vol!!), totalCost = c!!, odometerKm = fmt.distanceFromUser(o!!), fullTank = full, note = note.trim()))
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            Row {
                if (f.id != 0L) TextButton(onClick = onDelete) { Text(stringResource(R.string.delete), color = AppColors.Bad) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}
