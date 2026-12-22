package app.obdscanner.ui.dashboard

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.obdscanner.R
import app.obdscanner.data.settings.Gauge
import app.obdscanner.domain.eco.ColdEngineAdvice
import app.obdscanner.domain.eco.ConsumptionLevel
import app.obdscanner.domain.eco.HarshKind
import app.obdscanner.domain.fuel.FuelMethod
import app.obdscanner.domain.guardian.AlertSeverity
import app.obdscanner.domain.guardian.AlertType
import app.obdscanner.domain.guardian.GuardianAlert
import app.obdscanner.obd.pid.Pid
import app.obdscanner.session.ConnectionState
import app.obdscanner.session.LinkHealth
import app.obdscanner.session.LiveSnapshot
import app.obdscanner.ui.AppViewModel
import app.obdscanner.ui.LocalFmt
import app.obdscanner.ui.components.ArcGauge
import app.obdscanner.ui.components.Banner
import app.obdscanner.ui.components.Bar
import app.obdscanner.ui.components.SectionCard
import app.obdscanner.ui.components.SimulatedBanner
import app.obdscanner.ui.components.StatTile
import app.obdscanner.ui.containerFactory
import app.obdscanner.ui.format.Fmt
import app.obdscanner.ui.theme.AppColors
import app.obdscanner.ui.trips.FuelTotals

@Composable
fun DashboardScreen(app: AppViewModel, onOpenConnection: () -> Unit, onCustomize: () -> Unit) {
    val vm: DashboardViewModel = viewModel(factory = containerFactory { DashboardViewModel(it) })
    val conn by app.connection.collectAsState()
    val live by app.live.collectAsState()
    val settings by app.settings.collectAsState()
    val vehicle by app.activeVehicle.collectAsState()
    val today by vm.today.collectAsState()
    val unmatched by app.unmatchedVin.collectAsState()
    val fmt = LocalFmt.current
    val s = settings ?: return

    Column(Modifier.fillMaxSize()) {
        if (live?.simulated == true || (conn as? ConnectionState.Connected)?.simulated == true) SimulatedBanner()
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ConnectionHeader(conn, vehicle?.name, onConnect = app::connect, onDisconnect = app::disconnect, onDetails = onOpenConnection, onCustomize = onCustomize)

            unmatched?.let { u ->
                SectionCard(title = stringResource(R.string.vin_found_title), accent = AppColors.Info) {
                    Text(stringResource(R.string.vin_found_body, u.vin))
                    Spacer(Modifier.height(8.dp))
                    FlowRow2 {
                        vehicle?.let { v -> Button(onClick = { app.linkVin(v.id) }) { Text(stringResource(R.string.vin_link_to, v.name)) } }
                        OutlinedButton(onClick = { app.createVehicleForVin(u.modelYear) }) { Text(stringResource(R.string.vin_create_profile)) }
                        TextButton(onClick = app::dismissVin) { Text(stringResource(R.string.not_now)) }
                    }
                }
            }

            val l = live
            if (l == null) {
                if (conn is ConnectionState.AdapterAway) Banner(stringResource(R.string.conn_away_body), AppColors.Info)
                if (conn is ConnectionState.Idle || conn is ConnectionState.AdapterAway) NotConnectedCard(onConnect = app::connect, onSimulator = {
                    app.updateSettings { it.copy(simulator = true) }
                    app.connect()
                }, onDetails = onOpenConnection)
            } else {
                LinkHealthBanner(l)
                l.alerts.forEach { AlertBanner(it, fmt) }
                IdleBanner(l, fmt, s.idleAlertSec)
                ColdAdvice(l.coldAdvice)
                AnimatedVisibility(l.lastHarsh != null) {
                    val h = l.lastHarsh
                    if (h != null) Banner(
                        stringResource(if (h.kind == HarshKind.ACCELERATION) R.string.harsh_accel else R.string.harsh_brake) +
                            " · " + fmt.number(kotlin.math.abs(h.accelMs2) / 9.81, 2) + " g",
                        AppColors.Idle,
                    )
                }
                MainGauges(l, fmt, s.shiftLightRpm)
                EconomyStrip(l, fmt)
                GaugeGrid(l, fmt, s.gauges, (conn as? ConnectionState.Connected)?.info?.supportedPids)
            }
            TodayCard(today, l, fmt, calibrated = l?.fuelCalibrated ?: vehicle?.fuelCalibrated ?: false)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowRow2(content: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }

@Composable
fun ConnectionHeader(
    conn: ConnectionState,
    vehicleName: String?,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onDetails: () -> Unit,
    onCustomize: (() -> Unit)? = null,
) {
    val (text, color) = when (conn) {
        ConnectionState.Idle -> stringResource(R.string.conn_idle) to AppColors.Muted
        is ConnectionState.Connecting -> stringResource(R.string.conn_connecting) to AppColors.Info
        is ConnectionState.Connected -> stringResource(R.string.conn_connected) to AppColors.Good
        is ConnectionState.Waiting -> stringResource(if (conn.vehicleAsleep) R.string.conn_waiting_vehicle else R.string.conn_reconnecting) to AppColors.Idle
        is ConnectionState.AdapterAway -> stringResource(R.string.conn_away) to AppColors.Muted
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(vehicleName ?: stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = onDetails, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                Text("● $text", color = color, style = MaterialTheme.typography.labelLarge)
            }
        }
        if (onCustomize != null) IconButton(onClick = onCustomize) { Icon(Icons.Filled.Tune, stringResource(R.string.customize_gauges)) }
        if (conn is ConnectionState.Idle || conn is ConnectionState.AdapterAway) Button(onClick = onConnect) { Text(stringResource(R.string.connect)) }
        else OutlinedButton(onClick = onDisconnect) { Text(stringResource(R.string.disconnect)) }
    }
}

@Composable
fun NotConnectedCard(onConnect: () -> Unit, onSimulator: () -> Unit, onDetails: () -> Unit) {
    val context = LocalContext.current
    SectionCard(title = stringResource(R.string.connect_adapter_title), accent = AppColors.Info) {
        Text(stringResource(R.string.connect_adapter_body), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(12.dp))
        FlowRow2 {
            Button(onClick = onConnect) { Text(stringResource(R.string.connect)) }
            OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) {
                Text(stringResource(R.string.open_wifi_settings))
            }
            OutlinedButton(onClick = onSimulator) { Text(stringResource(R.string.use_simulator)) }
            TextButton(onClick = onDetails) { Text(stringResource(R.string.connection_details)) }
        }
    }
}

@Composable
fun alertText(a: GuardianAlert, fmt: Fmt): String = when (a.type) {
    AlertType.COOLANT_HOT -> stringResource(R.string.alert_coolant_hot, fmt.tempWithUnit(a.value))
    AlertType.COOLANT_CRITICAL -> stringResource(R.string.alert_coolant_critical, fmt.tempWithUnit(a.value))
    AlertType.NOT_CHARGING -> stringResource(R.string.alert_not_charging, fmt.number(a.value, 1) + " V")
    AlertType.OVERCHARGING -> stringResource(R.string.alert_overcharging, fmt.number(a.value, 1) + " V")
    AlertType.BATTERY_LOW -> stringResource(R.string.alert_battery_low, fmt.number(a.value, 1) + " V")
    AlertType.FUEL_LOW -> a.rangeKm?.let { stringResource(R.string.alert_fuel_low_range, fmt.number(a.value, 0) + "%", fmt.distance(it, 0)) }
        ?: stringResource(R.string.alert_fuel_low, fmt.number(a.value, 0) + "%")
}

@Composable
private fun AlertBanner(a: GuardianAlert, fmt: Fmt) {
    val color = if (a.severity == AlertSeverity.CRITICAL) AppColors.Bad else AppColors.Idle
    Banner(alertText(a, fmt), color, icon = { Icon(Icons.Filled.Warning, null, tint = color) })
}

@Composable
private fun IdleBanner(l: LiveSnapshot, fmt: Fmt, alertAfterSec: Int) {
    val seg = l.segment
    if (seg.stopStartMs == null || !l.engineRunning || seg.stopDurationMs < alertAfterSec * 1000L) return
    val price = 0.0
    Banner(
        title = stringResource(R.string.idle_alert_title, fmt.duration(seg.stopDurationMs)),
        text = stringResource(R.string.idle_alert_body, fmt.volume(seg.stopFuelL, 3), fmt.money(seg.stopFuelL * (l.pricePerLiter ?: price))) +
            if (seg.stopIsLong) "\n" + stringResource(R.string.long_stop_counted) else "",
        color = AppColors.Idle,
    )
}

/** What happens when the car stops answering: reconnecting, lost while running, or switched off. */
@Composable
private fun LinkHealthBanner(l: LiveSnapshot) {
    when (l.linkHealth) {
        LinkHealth.OK -> Unit
        LinkHealth.RECOVERING -> Banner(stringResource(R.string.link_recovering), AppColors.Info)
        LinkHealth.LOST_WHILE_RUNNING -> Banner(
            stringResource(R.string.link_lost_running, l.recoveryAttempts) +
                if (l.recoveryAttempts >= 3) "\n" + stringResource(R.string.link_unplug_hint) else "",
            AppColors.Idle,
            title = stringResource(R.string.link_lost_running_title),
        )
        LinkHealth.ENGINE_OFF -> Banner(stringResource(R.string.link_engine_off), AppColors.Info)
    }
}

@Composable
private fun ColdAdvice(a: ColdEngineAdvice?) {
    a ?: return
    val text = stringResource(
        when (a) {
            ColdEngineAdvice.READY_FOR_GENTLE_DRIVING -> R.string.cold_ready
            ColdEngineAdvice.GO_EASY_STILL_COLD -> R.string.cold_go_easy
            ColdEngineAdvice.NOW_WARM -> R.string.cold_now_warm
        },
    )
    val color = if (a == ColdEngineAdvice.NOW_WARM) AppColors.Good else AppColors.Info
    Banner(text, color, icon = { Icon(Icons.Filled.AcUnit, null, tint = color) })
}

@Composable
private fun MainGauges(l: LiveSnapshot, fmt: Fmt, shiftRpm: Int) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        val speed = l.v(Pid.SPEED)
        ArcGauge(speed?.let { fmt.speedValue(it) }, if (fmt.units == app.obdscanner.domain.units.UnitSystem.IMPERIAL) 120.0 else 200.0, stringResource(R.string.gauge_speed), fmt.speed(speed), fmt.speedUnit)
        val rpm = l.v(Pid.RPM)
        ArcGauge(rpm, 7000.0, stringResource(R.string.gauge_rpm), rpm?.let { it.toInt().toString() } ?: Fmt.DASH, stringResource(R.string.unit_rpm), redFrom = shiftRpm.toDouble())
    }
}

private fun levelColor(level: ConsumptionLevel?): Color = when (level) {
    ConsumptionLevel.COASTING_FUEL_CUT, ConsumptionLevel.ECO -> AppColors.Good
    ConsumptionLevel.NORMAL -> AppColors.Info
    ConsumptionLevel.HEAVY -> AppColors.Bad
    ConsumptionLevel.IDLING -> AppColors.Idle
    null -> AppColors.Muted
}

@Composable
private fun EconomyStrip(l: LiveSnapshot, fmt: Fmt) {
    val seg = l.segment
    val levelText = when (l.level) {
        ConsumptionLevel.COASTING_FUEL_CUT -> stringResource(R.string.level_coasting)
        ConsumptionLevel.ECO -> stringResource(R.string.level_eco)
        ConsumptionLevel.NORMAL -> stringResource(R.string.level_normal)
        ConsumptionLevel.HEAVY -> stringResource(R.string.level_heavy)
        ConsumptionLevel.IDLING -> stringResource(R.string.level_idle)
        null -> ""
    }
    SectionCard {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val instant = if (l.instantLper100 != null) fmt.economyFromL100(l.instantLper100) else fmt.flow(l.fuelLph)
            val instantUnit = if (l.instantLper100 != null) fmt.economyUnit else fmt.flowUnit
            StatTile(stringResource(R.string.gauge_instant), approx(instant, !l.fuelCalibrated), instantUnit, Modifier.weight(1f), color = levelColor(l.level), sub = levelText, big = true)
            StatTile(
                stringResource(R.string.gauge_trip_economy),
                approx(fmt.economy(seg.tripDistanceKm, seg.tripDrivingFuelL), !l.fuelCalibrated), fmt.economyUnit, Modifier.weight(1f), big = true,
                sub = if (seg.tripActive) fmt.distance(seg.tripDistanceKm) + " · " + fmt.duration(seg.tripDrivingMs) else stringResource(R.string.no_trip_yet),
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.trip_score), style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(90.dp))
            Bar(l.tripScore.score / 100f, if (l.tripScore.score >= 80) AppColors.Good else if (l.tripScore.score >= 60) AppColors.Idle else AppColors.Bad, Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text(l.tripScore.score.toString(), fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(6.dp))
        Text(methodText(l.fuelMethod, l.fuelCalibrated), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One plain sentence saying where fuel numbers come from and how far to trust them. */
@Composable
fun methodText(method: FuelMethod, calibrated: Boolean): String = stringResource(
    when (method) {
        FuelMethod.MAF -> if (calibrated) R.string.method_maf_cal else R.string.method_maf_uncal
        FuelMethod.SPEED_DENSITY -> if (calibrated) R.string.method_sd_cal else R.string.method_sd_uncal
        FuelMethod.FUEL_RATE_PID -> R.string.method_fuel_rate
        FuelMethod.NONE -> R.string.method_none
    },
)

/** Prefixes "≈" to an estimated, uncalibrated value so it doesn't look more certain than it is. */
fun approx(value: String, approximate: Boolean): String = if (approximate && value != Fmt.DASH) "≈$value" else value

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GaugeGrid(l: LiveSnapshot, fmt: Fmt, gauges: List<Gauge>, supported: Set<Int>?) {
    val tiles = gauges.filter { it != Gauge.SPEED && it != Gauge.RPM && it != Gauge.INSTANT_ECONOMY && it != Gauge.TRIP_ECONOMY }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 2) {
        for (g in tiles) {
            if (g == Gauge.FUEL_LEVEL && supported != null && Pid.FUEL_LEVEL.code !in supported) {
                // Say it plainly instead of silently hiding the tile.
                StatTile(stringResource(R.string.gauge_fuel_level), Fmt.DASH, null, Modifier.weight(1f), sub = stringResource(R.string.fuel_level_not_reported))
                continue
            }
            val (label, value, unit) = gaugeValue(g, l, fmt) ?: continue
            val sub = if (g == Gauge.VOLTAGE && l.voltageFromAdapter) stringResource(R.string.voltage_adapter_reading) else null
            StatTile(label, value, unit, Modifier.weight(1f), color = gaugeColor(g, l), sub = sub)
        }
    }
}

private fun gaugeColor(g: Gauge, l: LiveSnapshot): Color = when (g) {
    Gauge.COOLANT -> l.v(Pid.COOLANT_TEMP)?.let { if (it >= 108) AppColors.Bad else if (it < 60) AppColors.Info else Color.Unspecified } ?: Color.Unspecified
    // Only the car's own voltage (PID 42) gets a warning colour; adapter readings are often low.
    Gauge.VOLTAGE -> l.v(Pid.CONTROL_MODULE_VOLTAGE)?.let { if (l.engineRunning && it < 12.9 || !l.engineRunning && it < 12.0) AppColors.Idle else Color.Unspecified } ?: Color.Unspecified
    Gauge.FUEL_LEVEL -> l.v(Pid.FUEL_LEVEL)?.let { if (it < 12) AppColors.Idle else Color.Unspecified } ?: Color.Unspecified
    else -> Color.Unspecified
}.let { if (it == Color.Unspecified) Color(0xFFE6EAEE) else it }

@Composable
private fun gaugeValue(g: Gauge, l: LiveSnapshot, fmt: Fmt): Triple<String, String, String>? = when (g) {
    Gauge.COOLANT -> Triple(stringResource(R.string.gauge_coolant), fmt.temp(l.v(Pid.COOLANT_TEMP)), fmt.tempUnit)
    Gauge.FUEL_LEVEL -> Triple(stringResource(R.string.gauge_fuel_level), fmt.number(l.v(Pid.FUEL_LEVEL), 0), "%")
    Gauge.VOLTAGE -> Triple(stringResource(R.string.gauge_voltage), fmt.number(l.voltage, 1), "V")
    Gauge.THROTTLE -> Triple(stringResource(R.string.gauge_throttle), fmt.number(l.v(Pid.THROTTLE), 0), "%")
    Gauge.LOAD -> Triple(stringResource(R.string.gauge_load), fmt.number(l.v(Pid.ENGINE_LOAD), 0), "%")
    Gauge.INTAKE_TEMP -> Triple(stringResource(R.string.gauge_intake), fmt.temp(l.v(Pid.INTAKE_TEMP)), fmt.tempUnit)
    Gauge.FUEL_RATE -> Triple(stringResource(R.string.gauge_fuel_rate), fmt.flow(l.fuelLph), fmt.flowUnit)
    Gauge.BOOST_MAP -> l.v(Pid.MAP)?.let { Triple(stringResource(R.string.gauge_map), fmt.number(it, 0), "kPa") }
    else -> null
}

@Composable
private fun TodayCard(today: FuelTotals, live: LiveSnapshot?, fmt: Fmt, calibrated: Boolean) {
    // Saved trips + the trip in progress. A short stop in progress is still driving.
    val seg = live?.segment
    val km = today.distanceKm + (seg?.tripDistanceKm ?: 0.0)
    val driving = today.drivingFuelL + (seg?.tripDrivingFuelL ?: 0.0)
    val idle = today.idleFuelL + if (seg?.stopIsLong == true) seg.stopFuelL else 0.0
    val price = live?.pricePerLiter ?: 0.0
    val drivingCost = today.drivingCost + (seg?.tripDrivingFuelL ?: 0.0) * price
    val idleCost = today.idleCost + if (seg?.stopIsLong == true) seg.stopFuelL * price else 0.0
    HonestFuelCard(stringResource(R.string.today), km, driving, idle, drivingCost, idleCost, fmt, approximate = !calibrated)
}

/** The three numbers, everywhere: driving only (headline), idling, and the true total. */
@Composable
fun HonestFuelCard(
    title: String,
    km: Double,
    drivingL: Double,
    idleL: Double,
    drivingCost: Double,
    idleCost: Double,
    fmt: Fmt,
    approximate: Boolean = false,
) {
    SectionCard(title = title) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(
                stringResource(R.string.driving_economy), approx(fmt.economy(km, drivingL), approximate), fmt.economyUnit, Modifier.weight(1.2f),
                color = AppColors.Good, big = true, sub = fmt.distance(km),
            )
            StatTile(
                stringResource(R.string.idling), approx(fmt.volume(idleL), approximate), null, Modifier.weight(1f),
                color = AppColors.Idle, sub = approx(fmt.money(idleCost), approximate),
            )
        }
        Spacer(Modifier.height(8.dp))
        StatTile(
            stringResource(R.string.true_total),
            approx(fmt.volume(drivingL + idleL), approximate) + " · " + approx(fmt.money(drivingCost + idleCost), approximate),
            null, Modifier.fillMaxWidth(),
            sub = approx(fmt.economyWithUnit(km, drivingL + idleL), approximate),
        )
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.driving_only_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (approximate) Text(stringResource(R.string.approx_note), style = MaterialTheme.typography.bodySmall, color = AppColors.Idle)
    }
}
