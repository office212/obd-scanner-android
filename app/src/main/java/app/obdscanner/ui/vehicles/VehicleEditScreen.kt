package app.obdscanner.ui.vehicles

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.obdscanner.R
import app.obdscanner.data.db.MaintenanceEntity
import app.obdscanner.data.db.VehicleEntity
import app.obdscanner.data.export.Sharer
import app.obdscanner.domain.fuel.FuelType
import app.obdscanner.domain.odometer.Odometer
import app.obdscanner.domain.odometer.OdometerCalibration
import app.obdscanner.ui.LocalFmt
import app.obdscanner.ui.components.InfoRow
import app.obdscanner.ui.components.NumberField
import app.obdscanner.ui.components.ScreenTopBar
import app.obdscanner.ui.components.SectionCard
import app.obdscanner.ui.components.parseNumber
import app.obdscanner.ui.containerFactory
import app.obdscanner.ui.fuel.SingleNumberDialog
import app.obdscanner.ui.theme.AppColors
import kotlinx.coroutines.launch

private val PALETTE = listOf(0xFF4FD1A5, 0xFF6CB4FF, 0xFFFFB547, 0xFFFF6B6B, 0xFF9C8CFF, 0xFFE6EAEE, 0xFF8A96A3, 0xFFF48FB1).map { it.toInt() }

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun VehicleEditScreen(vehicleId: Long, onBack: () -> Unit) {
    val vm: VehiclesViewModel = viewModel(factory = containerFactory { VehiclesViewModel(it) })
    val existing by remember(vehicleId) { vm.observe(vehicleId) }.collectAsState(null)
    val maintenance by remember(vehicleId) { vm.maintenance(vehicleId) }.collectAsState(emptyList())
    val fmt = LocalFmt.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val res = androidx.compose.ui.platform.LocalResources.current

    var loaded by remember { mutableStateOf(vehicleId == 0L) }
    var name by remember { mutableStateOf("") }
    var make by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var year by remember { mutableStateOf("") }
    var fuelType by remember { mutableStateOf(FuelType.GASOLINE) }
    var tank by remember { mutableStateOf("") }
    var engine by remember { mutableStateOf("2.0") }
    var weight by remember { mutableStateOf("") }
    var color by remember { mutableStateOf(PALETTE[0]) }
    var photo by remember { mutableStateOf<String?>(null) }
    var threshold by remember { mutableStateOf("90") }
    var ve by remember { mutableStateOf("0.85") }
    var confirmDelete by remember { mutableStateOf(false) }
    var odoDialog by remember { mutableStateOf(false) }
    var maintDialog by remember { mutableStateOf(false) }

    LaunchedEffect(existing) {
        val v = existing ?: return@LaunchedEffect
        if (loaded) return@LaunchedEffect
        name = v.name; make = v.make; model = v.model; year = v.year?.toString() ?: ""
        fuelType = runCatching { FuelType.valueOf(v.fuelType) }.getOrDefault(FuelType.GASOLINE)
        tank = fmt.number(fmt.volumeValue(v.tankLiters), 1); engine = v.engineLiters.toString()
        weight = v.weightKg?.let { fmt.number(if (fmt.units == app.obdscanner.domain.units.UnitSystem.IMPERIAL) it * 2.20462 else it, 0) } ?: ""
        color = v.colorArgb; photo = v.photoPath; threshold = v.longStopThresholdSec.toString(); ve = v.volumetricEfficiency.toString()
        loaded = true
    }
    if (vehicleId == 0L && tank.isEmpty()) tank = fmt.number(fmt.volumeValue(50.0), 1)

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { vm.storePhoto(context, uri)?.let { photo = it } }
    }
    val imperialWeight = fmt.units == app.obdscanner.domain.units.UnitSystem.IMPERIAL
    val weightUnit = stringResource(if (imperialWeight) R.string.unit_lb else R.string.unit_kg)
    val valid = name.isNotBlank() && parseNumber(tank) != null && parseNumber(engine) != null && (parseNumber(threshold) ?: 0.0) >= 20

    fun build(): VehicleEntity {
        val base = existing ?: VehicleEntity(name = name)
        val w = parseNumber(weight)?.let { if (imperialWeight) it / 2.20462 else it }
        return base.copy(
            name = name.trim(), make = make.trim(), model = model.trim(), year = year.toIntOrNull(), fuelType = fuelType.name,
            tankLiters = fmt.volumeFromUser(parseNumber(tank)!!), engineLiters = parseNumber(engine)!!, weightKg = w,
            colorArgb = color, photoPath = photo, longStopThresholdSec = parseNumber(threshold)!!.toInt(),
            volumetricEfficiency = (parseNumber(ve) ?: 0.85).coerceIn(0.5, 1.1),
        )
    }

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(if (vehicleId == 0L) R.string.new_vehicle else R.string.edit_vehicle), onBack, actions = {
            existing?.let { v ->
                IconButton(onClick = { scope.launch { Sharer.shareText(context, "vehicle-${v.id}.json", "application/json", vm.export(v.id), res.getString(R.string.export_profile)) } }) {
                    Icon(Icons.Filled.IosShare, stringResource(R.string.export_profile))
                }
                IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, stringResource(R.string.delete_vehicle)) }
            }
        })
        if (!loaded) return@Column
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    VehicleAvatar(photo, color, 64.dp)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        TextButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text(stringResource(R.string.v_pick_photo)) }
                        if (photo != null) TextButton(onClick = { photo = null }) { Text(stringResource(R.string.v_remove_photo)) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.v_color), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PALETTE.forEach { c ->
                        Box(
                            Modifier.size(32.dp).clip(CircleShape).background(Color(c))
                                .border(if (c == color) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                .clickable { color = c },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.v_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth(), isError = name.isBlank())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(make, { make = it }, label = { Text(stringResource(R.string.v_make)) }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(model, { model = it }, label = { Text(stringResource(R.string.v_model)) }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(year, { year = it.filter(Char::isDigit).take(4) }, stringResource(R.string.v_year), Modifier.weight(1f))
                    NumberField(engine, { engine = it }, stringResource(R.string.v_engine), Modifier.weight(1f))
                }
                var expanded by remember { mutableStateOf(false) }
                ExposedDropdownMenuBox(expanded, { expanded = it }) {
                    OutlinedTextField(
                        fuelName(fuelType), {}, readOnly = true, label = { Text(stringResource(R.string.v_fuel_type)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                    )
                    ExposedDropdownMenu(expanded, { expanded = false }) {
                        FuelType.entries.forEach { t -> DropdownMenuItem(text = { Text(fuelName(t)) }, onClick = { fuelType = t; expanded = false }) }
                    }
                }
                if (fuelType == FuelType.DIESEL) Text(stringResource(R.string.diesel_note), style = MaterialTheme.typography.bodySmall, color = AppColors.Idle)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(tank, { tank = it }, stringResource(R.string.v_tank, fmt.volumeUnit), Modifier.weight(1f))
                    NumberField(weight, { weight = it }, stringResource(R.string.v_weight, weightUnit), Modifier.weight(1f))
                }
                NumberField(threshold, { threshold = it }, stringResource(R.string.v_long_stop), Modifier.fillMaxWidth(), supporting = stringResource(R.string.v_long_stop_hint))
                NumberField(ve, { ve = it }, stringResource(R.string.v_ve), Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Button(enabled = valid, onClick = { scope.launch { vm.save(build()); onBack() } }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.save)) }
                Text(stringResource(R.string.data_owned), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val v = existing ?: return@Column
            SectionCard(title = stringResource(R.string.v_vin)) {
                Text(v.vin ?: stringResource(R.string.v_vin_none), fontWeight = if (v.vin != null) FontWeight.Bold else FontWeight.Normal)
                if (v.vin != null) TextButton(onClick = { scope.launch { vm.save(v.copy(vin = null)) } }) { Text(stringResource(R.string.v_unlink_vin)) }
            }
            SectionCard(title = stringResource(R.string.odometer)) {
                val cal = if (v.odoDashKm != null && v.odoCounterAtCalibrationKm != null) OdometerCalibration(v.odoDashKm, v.odoCounterAtCalibrationKm, v.odoCalibratedAtMs ?: 0) else null
                val odo = Odometer.currentKm(cal, v.distanceCounterKm)
                Text(odo?.let { stringResource(R.string.odometer_value, fmt.distance(it, 0)) } ?: stringResource(R.string.odometer_not_set))
                OutlinedButton(onClick = { odoDialog = true }) { Text(stringResource(R.string.calibrate_odometer)) }
                if (odoDialog) SingleNumberDialog(
                    stringResource(R.string.calibrate_odometer), stringResource(R.string.odometer_dialog_label, fmt.distanceUnit),
                    odo?.let { fmt.number(fmt.distanceValue(it), 0) } ?: "", onDismiss = { odoDialog = false },
                ) { value ->
                    val km = fmt.distanceFromUser(value)
                    cal?.let { Odometer.accuracy(it, km, v.distanceCounterKm) }?.let { acc ->
                        android.widget.Toast.makeText(context, res.getString(R.string.odometer_accuracy, fmt.number(acc * 100, 1)), android.widget.Toast.LENGTH_LONG).show()
                    }
                    vm.calibrateOdometer(v, km); odoDialog = false
                }
            }
            SectionCard(title = stringResource(R.string.maintenance)) {
                if (maintenance.isEmpty()) Text(stringResource(R.string.maint_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
                maintenance.forEach { m ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(m.title, fontWeight = FontWeight.SemiBold)
                            Text(fmt.date(m.timeMs) + (m.odometerKm?.let { " · " + fmt.distance(it, 0) } ?: "") + if (m.cost > 0) " · " + fmt.money(m.cost) else "", style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { vm.deleteMaintenance(m.id) }) { Icon(Icons.Filled.Delete, stringResource(R.string.delete)) }
                    }
                }
                OutlinedButton(onClick = { maintDialog = true }) { Text(stringResource(R.string.add_maintenance)) }
                if (maintDialog) MaintenanceDialog(onDismiss = { maintDialog = false }) { title, cost ->
                    val cal = if (v.odoDashKm != null && v.odoCounterAtCalibrationKm != null) OdometerCalibration(v.odoDashKm, v.odoCounterAtCalibrationKm, 0) else null
                    vm.addMaintenance(MaintenanceEntity(vehicleId = v.id, timeMs = System.currentTimeMillis(), odometerKm = Odometer.currentKm(cal, v.distanceCounterKm), title = title, cost = cost))
                    maintDialog = false
                }
            }
        }
    }
    if (confirmDelete) existing?.let { v ->
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_vehicle)) },
            text = { Text(stringResource(R.string.delete_vehicle_body, v.name)) },
            confirmButton = { TextButton(onClick = { vm.delete(v); confirmDelete = false; onBack() }) { Text(stringResource(R.string.delete), color = AppColors.Bad) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
fun fuelName(t: FuelType): String = stringResource(
    when (t) {
        FuelType.GASOLINE -> R.string.fuel_GASOLINE
        FuelType.HYBRID_GASOLINE -> R.string.fuel_HYBRID_GASOLINE
        FuelType.E85 -> R.string.fuel_E85
        FuelType.DIESEL -> R.string.fuel_DIESEL
        FuelType.ELECTRIC -> R.string.fuel_ELECTRIC
    },
)

@Composable
private fun MaintenanceDialog(onDismiss: () -> Unit, onSave: (String, Double) -> Unit) {
    var title by remember { mutableStateOf("") }
    var cost by remember { mutableStateOf("") }
    val fmt = LocalFmt.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_maintenance)) },
        text = {
            Column {
                OutlinedTextField(title, { title = it }, label = { Text(stringResource(R.string.maint_title)) }, singleLine = true)
                NumberField(cost, { cost = it }, stringResource(R.string.maint_cost, fmt.currency))
            }
        },
        confirmButton = { TextButton(enabled = title.isNotBlank(), onClick = { onSave(title.trim(), parseNumber(cost) ?: 0.0) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
