package app.obdscanner.ui.performance

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.obdscanner.R
import app.obdscanner.domain.perf.AccelerationTimer
import app.obdscanner.domain.perf.PowerEstimator
import app.obdscanner.domain.units.UnitSystem
import app.obdscanner.domain.units.Units
import app.obdscanner.obd.pid.Pid
import app.obdscanner.ui.AppViewModel
import app.obdscanner.ui.LocalFmt
import app.obdscanner.ui.components.ScreenTopBar
import app.obdscanner.ui.components.SectionCard
import app.obdscanner.ui.components.SimulatedBanner
import app.obdscanner.ui.theme.AppColors
import kotlin.math.sqrt

@Composable
fun PerformanceScreen(app: AppViewModel, onBack: () -> Unit) {
    val live by app.live.collectAsState()
    val vehicle by app.activeVehicle.collectAsState()
    val settings by app.settings.collectAsState()
    val fmt = LocalFmt.current
    val imperial = fmt.units == UnitSystem.IMPERIAL
    val timer = remember(imperial) { AccelerationTimer(if (imperial) Units.MPH_60_IN_KMH else 100.0) }
    val power = remember(vehicle?.weightKg) { vehicle?.weightKg?.let { PowerEstimator(it) } }
    var tick by remember { mutableIntStateOf(0) }
    var peakHp by remember { mutableDoubleStateOf(0.0) }

    LaunchedEffect(live?.timeMs) {
        val l = live ?: return@LaunchedEffect
        l.v(Pid.SPEED)?.let { s ->
            timer.onSpeed(l.timeMs, s)
            power?.onSpeed(l.timeMs, s)
            peakHp = power?.peakHp ?: 0.0
        }
        tick++
    }

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.performance_title), onBack)
        if (live?.simulated == true) SimulatedBanner()
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.perf_disclaimer), style = MaterialTheme.typography.bodySmall, color = AppColors.Idle)

            SectionCard(title = stringResource(if (imperial) R.string.zero_sixty else R.string.zero_hundred)) {
                val now = live?.timeMs ?: 0L
                @Suppress("UNUSED_EXPRESSION") tick
                val text = when (timer.state) {
                    AccelerationTimer.State.WAITING_FOR_STOP -> stringResource(R.string.timer_wait_stop)
                    AccelerationTimer.State.READY -> stringResource(R.string.timer_ready)
                    AccelerationTimer.State.RUNNING -> stringResource(R.string.timer_running)
                    AccelerationTimer.State.DONE -> stringResource(R.string.timer_done)
                }
                Text(text)
                Text(
                    timer.elapsedS(now)?.let { fmt.number(it, 2) + " " + stringResource(R.string.unit_s) } ?: "–",
                    fontSize = 56.sp, fontWeight = FontWeight.Bold,
                    color = if (timer.state == AccelerationTimer.State.DONE) AppColors.Good else MaterialTheme.colorScheme.onSurface,
                )
                OutlinedButton(onClick = { timer.reset(); tick++ }) { Text(stringResource(R.string.reset)) }
            }

            ShiftLightCard(live?.v(Pid.RPM), settings?.shiftLightRpm ?: 5500)

            SectionCard(title = stringResource(R.string.horsepower)) {
                if (power == null) Text(stringResource(R.string.horsepower_need_weight))
                else {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(fmt.number(peakHp, 0), fontSize = 44.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.unit_hp) + " · " + stringResource(R.string.peak), Modifier.padding(bottom = 8.dp))
                    }
                    OutlinedButton(onClick = { power.reset(); peakHp = 0.0 }) { Text(stringResource(R.string.reset)) }
                    Text(stringResource(R.string.horsepower_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            GMeter()
        }
    }
}

@Composable
private fun ShiftLightCard(rpm: Double?, shiftRpm: Int) {
    val frac = ((rpm ?: 0.0) / shiftRpm).toFloat().coerceIn(0f, 1f)
    val shift = (rpm ?: 0.0) >= shiftRpm
    SectionCard(title = stringResource(R.string.shift_light)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(10) { i ->
                val on = frac >= (i + 1) / 10f
                val c = when { i < 6 -> AppColors.Good; i < 8 -> AppColors.Idle; else -> AppColors.Bad }
                Box(Modifier.weight(1f).height(28.dp).clip(RoundedCornerShape(6.dp)).background(if (on || shift) c else c.copy(alpha = 0.15f)))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            if (shift) stringResource(R.string.shift_now) else "${rpm?.toInt() ?: "–"} / $shiftRpm " + stringResource(R.string.unit_rpm),
            fontSize = if (shift) 32.sp else 18.sp, fontWeight = FontWeight.Bold, color = if (shift) AppColors.Bad else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun GMeter() {
    val context = LocalContext.current
    var gx by remember { mutableFloatStateOf(0f) }
    var gy by remember { mutableFloatStateOf(0f) }
    var zeroX by remember { mutableFloatStateOf(0f) }
    var zeroY by remember { mutableFloatStateOf(0f) }
    var peak by remember { mutableFloatStateOf(0f) }
    DisposableEffect(Unit) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        var fx = 0f; var fy = 0f
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                // Phone upright facing the driver: x = lateral, z = longitudinal (toward the screen = braking).
                fx += (e.values[0] / 9.81f - fx) * 0.2f
                fy += (-e.values[2] / 9.81f - fy) * 0.2f
                gx = fx; gy = fy
                val mag = sqrt((fx - zeroX) * (fx - zeroX) + (fy - zeroY) * (fy - zeroY))
                if (mag > peak) peak = mag
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        sensor?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
        onDispose { sm.unregisterListener(listener) }
    }
    SectionCard(title = stringResource(R.string.g_meter)) {
        Text(stringResource(R.string.g_meter_hint), style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        val outline = MaterialTheme.colorScheme.outline
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(180.dp)) {
                val r = size.minDimension / 2
                val c = Offset(size.width / 2, size.height / 2)
                listOf(0.25f, 0.5f, 0.75f, 1f).forEach { drawCircle(outline, r * it, c, style = Stroke(1.5f)) }
                drawLine(outline, Offset(c.x - r, c.y), Offset(c.x + r, c.y))
                drawLine(outline, Offset(c.x, c.y - r), Offset(c.x, c.y + r))
                val dx = ((gx - zeroX).coerceIn(-1f, 1f)) * r
                val dy = ((gy - zeroY).coerceIn(-1f, 1f)) * r
                drawCircle(AppColors.Good, 10.dp.toPx(), Offset(c.x + dx, c.y - dy))
            }
            Spacer(Modifier.width(16.dp))
            Column {
                val mag = sqrt((gx - zeroX) * (gx - zeroX) + (gy - zeroY) * (gy - zeroY))
                Text("%.2f g".format(mag), fontSize = 32.sp, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.peak) + " %.2f g".format(peak))
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { zeroX = gx; zeroY = gy; peak = 0f }) { Text(stringResource(R.string.zero)) }
            }
        }
    }
}
