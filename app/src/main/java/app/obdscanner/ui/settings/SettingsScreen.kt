package app.obdscanner.ui.settings

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import app.obdscanner.R
import app.obdscanner.data.settings.Gauge
import app.obdscanner.domain.units.UnitSystem
import app.obdscanner.ui.AppViewModel
import app.obdscanner.ui.components.NumberField
import app.obdscanner.ui.components.ScreenTopBar
import app.obdscanner.ui.components.SectionCard
import app.obdscanner.ui.components.parseNumber

@Composable
fun gaugeName(g: Gauge): String = stringResource(
    when (g) {
        Gauge.SPEED -> R.string.gauge_speed
        Gauge.RPM -> R.string.gauge_rpm
        Gauge.COOLANT -> R.string.gauge_coolant
        Gauge.INSTANT_ECONOMY -> R.string.gauge_instant
        Gauge.TRIP_ECONOMY -> R.string.gauge_trip_economy
        Gauge.FUEL_LEVEL -> R.string.gauge_fuel_level
        Gauge.VOLTAGE -> R.string.gauge_voltage
        Gauge.THROTTLE -> R.string.gauge_throttle
        Gauge.LOAD -> R.string.gauge_load
        Gauge.INTAKE_TEMP -> R.string.gauge_intake
        Gauge.FUEL_RATE -> R.string.gauge_fuel_rate
        Gauge.BOOST_MAP -> R.string.gauge_map
    },
)

@Composable
fun SettingsScreen(app: AppViewModel, onBack: () -> Unit) {
    val s by app.settings.collectAsState()
    val settings = s ?: return
    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.settings_title), onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionCard(title = stringResource(R.string.set_language)) {
                val current = AppCompatDelegate.getApplicationLocales().toLanguageTags()
                listOf("" to R.string.lang_system, "en" to R.string.lang_en, "iw" to R.string.lang_he).forEach { (tag, label) ->
                    val selected = if (tag.isEmpty()) current.isEmpty() else current.startsWith(tag) || (tag == "iw" && current.startsWith("he"))
                    RadioRow(stringResource(label), selected) {
                        AppCompatDelegate.setApplicationLocales(if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag))
                    }
                }
            }
            SectionCard(title = stringResource(R.string.set_units)) {
                RadioRow(stringResource(R.string.units_imperial), settings.units == UnitSystem.IMPERIAL) { app.updateSettings { it.copy(units = UnitSystem.IMPERIAL) } }
                RadioRow(stringResource(R.string.units_metric), settings.units == UnitSystem.METRIC) { app.updateSettings { it.copy(units = UnitSystem.METRIC) } }
                var cur by remember { mutableStateOf(settings.currencySymbol) }
                OutlinedTextField(cur, { cur = it.take(4); if (cur.isNotBlank()) app.updateSettings { st -> st.copy(currencySymbol = cur) } }, label = { Text(stringResource(R.string.set_currency)) }, singleLine = true)
            }
            SectionCard(title = stringResource(R.string.set_adapter)) {
                var host by remember(settings.host) { mutableStateOf(settings.host) }
                var port by remember(settings.port) { mutableStateOf(settings.port.toString()) }
                OutlinedTextField(host, { host = it.trim() }, label = { Text(stringResource(R.string.set_host)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                NumberField(port, { port = it.filter(Char::isDigit).take(5) }, stringResource(R.string.set_port), Modifier.fillMaxWidth())
                Row {
                    TextButton(onClick = {
                        val p = port.toIntOrNull()
                        if (host.isNotBlank() && p != null && p in 1..65535) app.updateSettings { it.copy(host = host, port = p) }
                    }) { Text(stringResource(R.string.save)) }
                    TextButton(onClick = { app.updateSettings { it.copy(host = "192.168.0.10", port = 35000) } }) { Text(stringResource(R.string.set_reset_adapter)) }
                }
                SwitchRow(stringResource(R.string.set_try_known), settings.tryKnownEndpoints) { v -> app.updateSettings { it.copy(tryKnownEndpoints = v) } }
                SwitchRow(stringResource(R.string.set_auto_connect), settings.autoConnect) { v -> app.updateSettings { it.copy(autoConnect = v) } }
                SwitchRow(stringResource(R.string.set_screen_on), settings.keepScreenOn) { v -> app.updateSettings { it.copy(keepScreenOn = v) } }
            }
            SectionCard(title = stringResource(R.string.set_simulator)) {
                SwitchRow(stringResource(R.string.set_simulator_sub), settings.simulator) { v -> app.updateSettings { it.copy(simulator = v) } }
                if (settings.simulator) {
                    Text(stringResource(R.string.set_sim_speed) + ": ×" + settings.simulatorSpeed.toInt())
                    val steps = listOf(1.0, 2.0, 4.0, 10.0)
                    Slider(
                        value = steps.indexOf(settings.simulatorSpeed).coerceAtLeast(0).toFloat(),
                        onValueChange = { i -> app.updateSettings { it.copy(simulatorSpeed = steps[i.toInt()]) } },
                        valueRange = 0f..3f, steps = 2,
                    )
                }
            }
            SectionCard {
                var idle by remember { mutableStateOf(settings.idleAlertSec.toString()) }
                NumberField(idle, { idle = it; parseNumber(it)?.toInt()?.takeIf { v -> v >= 10 }?.let { v -> app.updateSettings { st -> st.copy(idleAlertSec = v) } } }, stringResource(R.string.set_idle_alert), Modifier.fillMaxWidth())
                var shift by remember { mutableStateOf(settings.shiftLightRpm.toString()) }
                NumberField(shift, { shift = it; parseNumber(it)?.toInt()?.takeIf { v -> v >= 1500 }?.let { v -> app.updateSettings { st -> st.copy(shiftLightRpm = v) } } }, stringResource(R.string.set_shift_rpm), Modifier.fillMaxWidth())
            }
            GaugeEditor(settings.gauges) { list -> app.updateSettings { it.copy(gauges = list) } }
            SectionCard(title = stringResource(R.string.set_privacy)) { Text(stringResource(R.string.privacy_text), style = MaterialTheme.typography.bodyMedium) }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun GaugeEditor(gauges: List<Gauge>, onChange: (List<Gauge>) -> Unit) {
    SectionCard(title = stringResource(R.string.set_gauges)) {
        Text(stringResource(R.string.set_gauges_sub), style = MaterialTheme.typography.bodySmall)
        val ordered = gauges + Gauge.entries.filter { it !in gauges }
        ordered.forEach { g ->
            val shown = g in gauges
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Checkbox(shown, { on -> onChange(if (on) gauges + g else gauges - g) })
                Text(gaugeName(g), Modifier.weight(1f))
                if (shown) {
                    val i = gauges.indexOf(g)
                    IconButton(enabled = i > 0, onClick = { onChange(gauges.toMutableList().apply { add(i - 1, removeAt(i)) }) }) { Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.move_up)) }
                    IconButton(enabled = i < gauges.size - 1, onClick = { onChange(gauges.toMutableList().apply { add(i + 1, removeAt(i)) }) }) { Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.move_down)) }
                }
            }
        }
    }
}

@Composable
private fun RadioRow(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick)
        Text(text)
    }
}

@Composable
private fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked, onChange)
    }
}
