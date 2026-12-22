package app.obdscanner.ui.diagnostics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.obdscanner.R
import app.obdscanner.domain.insight.Confidence
import app.obdscanner.domain.insight.ObservationType
import app.obdscanner.domain.readiness.EmissionsAdvisor
import app.obdscanner.domain.readiness.InspectionOutlook
import app.obdscanner.obd.dtc.Dtc
import app.obdscanner.obd.dtc.DtcKind
import app.obdscanner.obd.dtc.VinDecoder
import app.obdscanner.obd.pid.Pid
import app.obdscanner.obd.readiness.Monitor
import app.obdscanner.obd.readiness.MonitorState
import app.obdscanner.obd.readiness.ReadinessStatus
import app.obdscanner.session.ConnectionState
import app.obdscanner.ui.AppViewModel
import app.obdscanner.ui.LocalFmt
import app.obdscanner.ui.components.Banner
import app.obdscanner.ui.components.Chip
import app.obdscanner.ui.components.EmptyState
import app.obdscanner.ui.components.InfoRow
import app.obdscanner.ui.components.ScreenTopBar
import app.obdscanner.ui.components.SectionCard
import app.obdscanner.ui.components.SimulatedBanner
import app.obdscanner.ui.containerFactory
import app.obdscanner.ui.dashboard.alertText
import app.obdscanner.ui.format.Fmt
import app.obdscanner.ui.theme.AppColors
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Calendar
import java.util.Locale

@Composable
fun DiagnosticsScreen(app: AppViewModel) {
    val vm: DiagnosticsViewModel = viewModel(factory = containerFactory { DiagnosticsViewModel(it) })
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val conn by app.connection.collectAsState()
    val connected = conn is ConnectionState.Connected
    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.diag_title))
        if ((conn as? ConnectionState.Connected)?.simulated == true) SimulatedBanner()
        PrimaryTabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.background) {
            listOf(R.string.tab_codes, R.string.tab_readiness, R.string.tab_health, R.string.tab_history).forEachIndexed { i, r ->
                Tab(tab == i, { tab = i }, text = { Text(stringResource(r), maxLines = 1) })
            }
        }
        when (tab) {
            0 -> CodesTab(vm, connected)
            1 -> ReadinessTab(vm, app, connected)
            2 -> HealthTab(vm, app)
            else -> HistoryTab(vm)
        }
    }
}

@Composable
private fun ScanButton(text: String, busy: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled && !busy, modifier = Modifier.fillMaxWidth()) {
        if (busy) { CircularProgressIndicator(Modifier.height(18.dp).width(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.scanning)) }
        else Text(text)
    }
}

@Composable
private fun CodesTab(vm: DiagnosticsViewModel, connected: Boolean) {
    val result by vm.result.collectAsState()
    val busy by vm.busy.collectAsState()
    val error by vm.error.collectAsState()
    val clear by vm.clear.collectAsState()
    val fmt = LocalFmt.current
    val lang = Locale.getDefault().language
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScanButton(stringResource(R.string.scan_codes), busy, connected, vm::scan) }
        if (!connected) item { Text(stringResource(R.string.not_connected_action), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        error?.let { e ->
            item { Banner(if (e.isEmpty()) stringResource(R.string.not_connected_action) else stringResource(R.string.diag_error, e), AppColors.Bad) }
        }
        val r = result
        if (r == null) {
            item { EmptyState(stringResource(R.string.scan_first)) }
            return@LazyColumn
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.last_scan, fmt.dateTime(r.timeMs)), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                r.readiness?.let { Chip(stringResource(if (it.milOn) R.string.mil_on else R.string.mil_off), if (it.milOn) AppColors.Bad else AppColors.Good) }
            }
        }
        val d = r.dtcs
        if (d.stored.isEmpty() && d.pending.isEmpty() && d.permanent.isEmpty() && d.failedKinds.isEmpty()) {
            item { EmptyState(stringResource(R.string.no_codes)) }
        }
        codeSection(R.string.codes_stored, d.stored, DtcKind.STORED in d.failedKinds, vm, lang)
        codeSection(R.string.codes_pending, d.pending, DtcKind.PENDING in d.failedKinds, vm, lang)
        codeSection(R.string.codes_permanent, d.permanent, DtcKind.PERMANENT in d.failedKinds, vm, lang)
        r.freezeFrame?.let { ff ->
            item {
                SectionCard(title = stringResource(R.string.freeze_frame)) {
                    ff.triggerDtc?.let { Text(stringResource(R.string.freeze_frame_hint, it), style = MaterialTheme.typography.bodySmall); Spacer(Modifier.height(6.dp)) }
                    ff.values.forEach { v -> InfoRow(pidLabel(v.pid), pidValue(v.pid, v.value, fmt)) }
                }
            }
        }
        if (d.stored.isNotEmpty() || d.pending.isNotEmpty() || r.readiness?.milOn == true) item {
            OutlinedButton(
                onClick = vm::askClear, enabled = connected, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.Bad),
            ) { Text(stringResource(R.string.clear_codes)) }
        }
    }
    ClearDialog(clear, vm)
}

private fun LazyListScope.codeSection(title: Int, codes: List<Dtc>, failed: Boolean, vm: DiagnosticsViewModel, lang: String) {
    if (codes.isEmpty() && !failed) return
    item { Text(stringResource(title), style = MaterialTheme.typography.titleMedium) }
    if (failed) item { Text(stringResource(R.string.codes_read_failed), color = AppColors.Idle, style = MaterialTheme.typography.bodySmall) }
    items(codes, key = { "${it.kind}-${it.ecu}-${it.code}" }) { DtcCard(vm.kb.lookup(it.code, lang), it.ecu) }
}

@Composable
private fun ClearDialog(state: ClearState, vm: DiagnosticsViewModel) {
    when (state) {
        ClearState.Idle -> Unit
        ClearState.Confirming -> {
            var understood by remember { mutableStateOf(false) }
            AlertDialog(
                onDismissRequest = vm::cancelClear,
                title = { Text(stringResource(R.string.clear_title)) },
                text = {
                    Column {
                        Text(stringResource(R.string.clear_body))
                        Spacer(Modifier.height(8.dp))
                        Text(stringResource(R.string.clear_ignition_hint), style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(understood, { understood = it })
                            Text(stringResource(R.string.clear_confirm_check), fontWeight = FontWeight.SemiBold)
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = vm::confirmClear, enabled = understood) { Text(stringResource(R.string.clear_now), color = if (understood) AppColors.Bad else AppColors.Muted) }
                },
                dismissButton = { TextButton(onClick = vm::cancelClear) { Text(stringResource(R.string.cancel)) } },
            )
        }
        ClearState.Working -> AlertDialog(
            onDismissRequest = {}, confirmButton = {},
            text = { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(); Spacer(Modifier.width(16.dp)); Text(stringResource(R.string.clearing)) } },
        )
        is ClearState.Done -> AlertDialog(
            onDismissRequest = vm::cancelClear,
            text = { Text(if (state.ok) stringResource(R.string.clear_done) else androidx.compose.ui.res.stringResource(R.string.clear_failed, state.message)) },
            confirmButton = { TextButton(onClick = vm::cancelClear) { Text(stringResource(R.string.ok)) } },
        )
    }
}

@Composable
fun pidLabel(p: Pid): String = when (p) {
    Pid.RPM -> stringResource(R.string.gauge_rpm)
    Pid.SPEED -> stringResource(R.string.gauge_speed)
    Pid.COOLANT_TEMP -> stringResource(R.string.gauge_coolant)
    Pid.ENGINE_LOAD -> stringResource(R.string.gauge_load)
    Pid.THROTTLE -> stringResource(R.string.gauge_throttle)
    Pid.INTAKE_TEMP -> stringResource(R.string.gauge_intake)
    Pid.MAP -> stringResource(R.string.gauge_map)
    Pid.FUEL_SYSTEM_STATUS -> stringResource(R.string.ff_fuel_status)
    Pid.STFT_B1 -> stringResource(R.string.pid_stft_b1)
    Pid.LTFT_B1 -> stringResource(R.string.pid_ltft_b1)
    Pid.STFT_B2 -> stringResource(R.string.pid_stft_b2)
    Pid.LTFT_B2 -> stringResource(R.string.pid_ltft_b2)
    Pid.MAF -> stringResource(R.string.pid_maf)
    else -> p.name.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
}

@Composable
fun pidValue(p: Pid, v: Double, fmt: Fmt): String = when (p.unit) {
    "°C" -> fmt.tempWithUnit(v)
    "km/h" -> fmt.speed(v) + " " + fmt.speedUnit
    "rpm" -> fmt.number(v, 0) + " " + stringResource(R.string.unit_rpm)
    "" -> fmt.number(v, 0)
    else -> fmt.number(v, if (p.unit == "kPa") 0 else 1) + " " + p.unit
}

// Explicit maps (not getIdentifier) so release resource shrinking keeps every string.
@Composable
fun monitorName(m: Monitor): String = stringResource(
    when (m) {
        Monitor.MISFIRE -> R.string.mon_MISFIRE
        Monitor.FUEL_SYSTEM -> R.string.mon_FUEL_SYSTEM
        Monitor.COMPONENTS -> R.string.mon_COMPONENTS
        Monitor.CATALYST -> R.string.mon_CATALYST
        Monitor.HEATED_CATALYST -> R.string.mon_HEATED_CATALYST
        Monitor.EVAP -> R.string.mon_EVAP
        Monitor.SECONDARY_AIR -> R.string.mon_SECONDARY_AIR
        Monitor.GPF_OR_AC -> R.string.mon_GPF_OR_AC
        Monitor.O2_SENSOR -> R.string.mon_O2_SENSOR
        Monitor.O2_HEATER -> R.string.mon_O2_HEATER
        Monitor.EGR_VVT -> R.string.mon_EGR_VVT
        Monitor.NMHC_CATALYST -> R.string.mon_NMHC_CATALYST
        Monitor.NOX_SCR -> R.string.mon_NOX_SCR
        Monitor.BOOST_PRESSURE -> R.string.mon_BOOST_PRESSURE
        Monitor.EXHAUST_GAS_SENSOR -> R.string.mon_EXHAUST_GAS_SENSOR
        Monitor.PM_FILTER -> R.string.mon_PM_FILTER
    },
)

@Composable
private fun monitorTip(m: Monitor): String = stringResource(
    when (m) {
        Monitor.CATALYST -> R.string.tip_CATALYST
        Monitor.EVAP -> R.string.tip_EVAP
        Monitor.O2_SENSOR -> R.string.tip_O2_SENSOR
        Monitor.O2_HEATER -> R.string.tip_O2_HEATER
        Monitor.EGR_VVT -> R.string.tip_EGR_VVT
        Monitor.SECONDARY_AIR -> R.string.tip_SECONDARY_AIR
        Monitor.HEATED_CATALYST -> R.string.tip_HEATED_CATALYST
        else -> R.string.tip_generic
    },
)

@Composable
private fun ReadinessTab(vm: DiagnosticsViewModel, app: AppViewModel, connected: Boolean) {
    val pair by vm.readiness.collectAsState()
    val busy by vm.busy.collectAsState()
    val vehicle by app.activeVehicle.collectAsState()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScanButton(stringResource(R.string.read_readiness), busy, connected, vm::readReadiness) }
        val status = pair?.first
        if (status == null) { item { EmptyState(stringResource(R.string.scan_first)) }; return@LazyColumn }
        val year = vehicle?.year ?: vehicle?.vin?.let { VinDecoder.modelYear(it, Calendar.getInstance().get(Calendar.YEAR)) }
        val verdict = EmissionsAdvisor.newYork(status, year)
        item {
            val color = when (verdict.outlook) { InspectionOutlook.LIKELY_READY -> AppColors.Good; InspectionOutlook.NOT_READY -> AppColors.Idle; InspectionOutlook.MIL_ON -> AppColors.Bad }
            SectionCard(title = stringResource(R.string.ny_outlook), accent = color) {
                Text(
                    when (verdict.outlook) {
                        InspectionOutlook.LIKELY_READY -> androidx.compose.ui.res.stringResource(R.string.ny_ready, verdict.incomplete.size, verdict.allowedIncomplete)
                        InspectionOutlook.NOT_READY -> androidx.compose.ui.res.stringResource(R.string.ny_not_ready, verdict.incomplete.size, verdict.allowedIncomplete)
                        InspectionOutlook.MIL_ON -> stringResource(R.string.ny_mil)
                    },
                    fontWeight = FontWeight.SemiBold,
                )
                if (verdict.modelYearAssumed) { Spacer(Modifier.height(6.dp)); Text(stringResource(R.string.ny_year_assumed), style = MaterialTheme.typography.bodySmall) }
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.ny_disclaimer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            SectionCard(title = stringResource(R.string.readiness_title)) {
                status.monitors.forEach { MonitorRow(it, pair?.second) }
            }
        }
        if (verdict.incomplete.isNotEmpty()) item {
            SectionCard(title = stringResource(R.string.how_to_complete)) {
                Text(stringResource(R.string.drive_cycle_general), style = MaterialTheme.typography.bodyMedium)
                verdict.incomplete.forEach { m ->
                    Spacer(Modifier.height(10.dp))
                    Text(monitorName(m.monitor), fontWeight = FontWeight.Bold)
                    Text(monitorTip(m.monitor), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun MonitorRow(m: MonitorState, thisCycle: ReadinessStatus?) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        val (icon, color, label) = when {
            !m.available -> Triple(Icons.Filled.Remove, AppColors.Muted, stringResource(R.string.monitor_not_supported))
            m.complete -> Triple(Icons.Filled.CheckCircle, AppColors.Good, stringResource(if (m.monitor.continuous) R.string.monitor_continuous else R.string.monitor_complete))
            else -> Triple(Icons.Filled.RadioButtonUnchecked, AppColors.Idle, stringResource(R.string.monitor_incomplete))
        }
        Icon(icon, null, tint = color)
        Spacer(Modifier.width(10.dp))
        Text(monitorName(m.monitor), Modifier.weight(1f), color = if (m.available) MaterialTheme.colorScheme.onSurface else AppColors.Muted)
        val cycle = thisCycle?.monitors?.firstOrNull { it.monitor == m.monitor && it.available }
        if (cycle != null && m.available && !m.monitor.continuous) {
            Chip(stringResource(R.string.this_drive_cycle) + ": " + stringResource(if (cycle.complete) R.string.monitor_complete else R.string.monitor_incomplete), if (cycle.complete) AppColors.Good else AppColors.Muted)
            Spacer(Modifier.width(6.dp))
        }
        Text(label, color = color, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun observationTexts(type: ObservationType, evidence: Map<String, Double>, fmt: Fmt, confidence: Confidence = Confidence.MEDIUM): Pair<String, String> {
    fun pct(k: String) = evidence[k]?.let { (if (it >= 0) "+" else "") + fmt.number(it, 1) + "%" } ?: "–"
    return when (type) {
        ObservationType.THERMOSTAT_MAY_STAY_OPEN -> stringResource(R.string.obs_THERMOSTAT_MAY_STAY_OPEN) to
            stringResource(R.string.obs_THERMOSTAT_MAY_STAY_OPEN_body, fmt.tempWithUnit(evidence["max_coolant_c"]), fmt.tempWithUnit(evidence["cruise_min_coolant_c"]))
        ObservationType.NOT_REACHING_OPERATING_TEMP -> stringResource(R.string.obs_NOT_REACHING_OPERATING_TEMP) to
            stringResource(R.string.obs_NOT_REACHING_OPERATING_TEMP_body, fmt.number(evidence["run_min"], 0), fmt.tempWithUnit(evidence["max_coolant_c"]))
        ObservationType.LAZY_O2_SENSOR -> stringResource(R.string.obs_LAZY_O2_SENSOR) to
            stringResource(R.string.obs_LAZY_O2_SENSOR_body, fmt.number(evidence["switch_hz"], 1), fmt.number(evidence["range_v"], 2))
        ObservationType.FUEL_TRIM_LEAN -> stringResource(R.string.obs_FUEL_TRIM_LEAN) to stringResource(
            if (confidence == Confidence.LOW) R.string.obs_FUEL_TRIM_LEAN_mild_body else R.string.obs_FUEL_TRIM_LEAN_body,
            pct("idle_trim_pct"), pct("cruise_trim_pct"),
        )
        ObservationType.FUEL_TRIM_LEAN_AT_IDLE -> stringResource(R.string.obs_FUEL_TRIM_LEAN_AT_IDLE) to
            stringResource(R.string.obs_FUEL_TRIM_LEAN_AT_IDLE_body, pct("idle_trim_pct"), pct("cruise_trim_pct"))
        ObservationType.FUEL_TRIM_RICH -> stringResource(R.string.obs_FUEL_TRIM_RICH) to stringResource(
            if (confidence == Confidence.LOW) R.string.obs_FUEL_TRIM_RICH_mild_body else R.string.obs_FUEL_TRIM_RICH_body,
            pct("idle_trim_pct"), pct("cruise_trim_pct"),
        )
    }
}

@Composable
private fun ObservationCard(type: ObservationType, confidence: Confidence, evidence: Map<String, Double>, timeMs: Long?, fmt: Fmt) {
    val (title, body) = observationTexts(type, evidence, fmt, confidence)
    SectionCard(title = title, accent = if (confidence == Confidence.MEDIUM) AppColors.Idle else AppColors.Info) {
        Chip(stringResource(if (confidence == Confidence.MEDIUM) R.string.confidence_medium else R.string.confidence_low), if (confidence == Confidence.MEDIUM) AppColors.Idle else AppColors.Info)
        Spacer(Modifier.height(6.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium)
        if (timeMs != null) Text(fmt.dateTime(timeMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun HealthTab(vm: DiagnosticsViewModel, app: AppViewModel) {
    val live by app.live.collectAsState()
    val saved by vm.observations.collectAsState()
    val fmt = LocalFmt.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            SectionCard(title = stringResource(R.string.guardian_now)) {
                val alerts = live?.alerts.orEmpty()
                if (alerts.isEmpty()) Text(stringResource(R.string.guardian_all_good))
                alerts.forEach { Text("• " + alertText(it, fmt)) }
            }
        }
        item { Text(stringResource(R.string.health_title), style = MaterialTheme.typography.titleMedium) }
        item { Text(stringResource(R.string.health_disclaimer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        val l = live
        if (l == null) item { Text(stringResource(R.string.health_not_connected), style = MaterialTheme.typography.bodyMedium) }
        else if (l.observations.isEmpty()) item { Text(stringResource(R.string.health_none_live), style = MaterialTheme.typography.bodyMedium) }
        l?.observations?.forEach { o -> item { ObservationCard(o.type, o.confidence, o.evidence, null, fmt) } }
        if (saved.isNotEmpty()) item { Text(stringResource(R.string.health_history), style = MaterialTheme.typography.titleMedium) }
        items(saved, key = { it.id }) { o ->
            val type = runCatching { ObservationType.valueOf(o.type) }.getOrNull() ?: return@items
            val ev = runCatching { Json.parseToJsonElement(o.evidenceJson).jsonObject.mapValues { it.value.jsonPrimitive.doubleOrNull ?: 0.0 } }.getOrDefault(emptyMap())
            ObservationCard(type, runCatching { Confidence.valueOf(o.confidence) }.getOrDefault(Confidence.LOW), ev, o.timeMs, fmt)
        }
    }
}

@Composable
private fun HistoryTab(vm: DiagnosticsViewModel) {
    val snaps by vm.snapshots.collectAsState()
    val writes by vm.writes.collectAsState()
    val fmt = LocalFmt.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text(stringResource(R.string.history_writes), style = MaterialTheme.typography.titleMedium) }
        if (writes.isEmpty()) item { Text(stringResource(R.string.history_none), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(writes, key = { "w${it.id}" }) { w ->
            SectionCard(title = fmt.dateTime(w.timeMs), accent = if (w.success) AppColors.Good else AppColors.Bad) {
                Text(writeDescription(w.command, w.description), style = MaterialTheme.typography.bodyMedium)
                Text(">> ${w.command}   << ${w.response}  (" + stringResource(if (w.success) R.string.write_ok else R.string.write_failed) + ")", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item { Text(stringResource(R.string.history_scans), style = MaterialTheme.typography.titleMedium) }
        if (snaps.isEmpty()) item { Text(stringResource(R.string.history_none), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(snaps, key = { "s${it.id}" }) { s ->
            SectionCard(title = fmt.dateTime(s.timeMs) + " · " + stringResource(if (s.reason == "before_clear") R.string.snapshot_before_clear else R.string.snapshot_scan)) {
                InfoRow(stringResource(R.string.codes_stored), s.stored.ifEmpty { "–" })
                InfoRow(stringResource(R.string.codes_pending), s.pending.ifEmpty { "–" })
                InfoRow(stringResource(R.string.codes_permanent), s.permanent.ifEmpty { "–" })
                s.freezeFrameJson?.let { FreezeFrameSummary(it, fmt) }
            }
        }
    }
}

/** The stored description is English (it is exported as-is); show it in the user's language. */
@Composable
private fun writeDescription(command: String, stored: String): String =
    if (command.trim() == "04") {
        val codes = stored.substringAfter("Codes before: ", "").trim().ifEmpty { "–" }
        stringResource(R.string.write_desc_clear, if (codes == "none") "–" else codes)
    } else {
        stringResource(R.string.write_desc_terminal)
    }

/** Saved freeze frame as labelled values, not raw JSON. */
@Composable
private fun FreezeFrameSummary(json: String, fmt: Fmt) {
    val parsed = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return
    val trigger = parsed["trigger"]?.jsonPrimitive?.content
    val values = runCatching { parsed["values"]!!.jsonObject }.getOrNull()
    Text(stringResource(R.string.freeze_frame) + (trigger?.let { " ($it)" } ?: ""), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    values?.forEach { (name, v) ->
        val pid = runCatching { Pid.valueOf(name) }.getOrNull() ?: return@forEach
        val d = v.jsonPrimitive.doubleOrNull ?: return@forEach
        InfoRow(pidLabel(pid), pidValue(pid, d, fmt))
    }
}
