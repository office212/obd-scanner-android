package app.obdscanner.ui.connection

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material3.TextButton
import app.obdscanner.obd.InitStep
import app.obdscanner.data.settings.AppSettings
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.obdscanner.R
import app.obdscanner.data.export.Sharer
import app.obdscanner.obd.elm.LogKind
import app.obdscanner.session.ConnectionReport
import app.obdscanner.session.ConnectionState
import app.obdscanner.ui.AppViewModel
import app.obdscanner.ui.components.InfoRow
import app.obdscanner.ui.components.ScreenTopBar
import app.obdscanner.ui.components.SectionCard
import app.obdscanner.ui.components.SimulatedBanner
import app.obdscanner.ui.dashboard.ConnectionHeader
import app.obdscanner.ui.theme.AppColors

/** Makes the first real connection easy to debug: every step, the raw adapter answers, and a shareable log. */
@Composable
fun ConnectionScreen(app: AppViewModel, onBack: () -> Unit) {
    val conn by app.connection.collectAsState()
    val steps by app.session.steps.collectAsState()
    val log by app.session.log.entries.collectAsState()
    val settings by app.settings.collectAsState()
    val vehicle by app.activeVehicle.collectAsState()
    val context = LocalContext.current
    val shareTitle = stringResource(R.string.conn_share_log)
    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.connection_title), onBack, actions = {
            IconButton(onClick = { copyReport(context, ConnectionReport.build(context, app.session, settings, ConnectionReport.CLIPBOARD_LOG_LINES)) }) {
                Icon(Icons.Filled.ContentCopy, stringResource(R.string.conn_copy_report))
            }
            IconButton(onClick = {
                val report = ConnectionReport.build(context, app.session, settings)
                Sharer.shareText(context, "obd-connection-report.txt", "text/plain", report, shareTitle)
            }) { Icon(Icons.Filled.IosShare, stringResource(R.string.conn_share_log)) }
        })
        if ((conn as? ConnectionState.Connected)?.simulated == true) SimulatedBanner()
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { ConnectionHeader(conn, vehicle?.name, app::connect, app::disconnect, onDetails = {}) }
            item {
                FirstConnectionChecklist(
                    steps = steps, settings = settings, connected = conn is ConnectionState.Connected,
                    onCopy = { copyReport(context, ConnectionReport.build(context, app.session, settings, ConnectionReport.CLIPBOARD_LOG_LINES)) },
                )
            }
            (conn as? ConnectionState.Waiting)?.let { w ->
                item { Text(waitReason(w, steps), color = AppColors.Idle) }
                item { OutlinedButton(onClick = { app.disconnect(); app.connect() }) { Text(stringResource(R.string.conn_retry)) } }
            }
            (conn as? ConnectionState.Connected)?.let { c ->
                item {
                    SectionCard(title = stringResource(R.string.conn_adapter), accent = AppColors.Good) {
                        InfoRow(stringResource(R.string.conn_endpoint), c.endpoint)
                        InfoRow(stringResource(R.string.conn_adapter_reset), c.info.version)
                        InfoRow(stringResource(R.string.conn_protocol), protocolLabel(c.info.protocol))
                        InfoRow(stringResource(R.string.conn_supported_pids), c.info.supportedPids.size.toString())
                        InfoRow(stringResource(R.string.conn_battery), c.info.batteryVoltage?.let { "%.1f V".format(it) } ?: "–")
                        InfoRow(stringResource(R.string.v_vin), c.info.vin ?: stringResource(R.string.not_available))
                    }
                }
            }
            item {
                SectionCard(title = stringResource(R.string.conn_steps)) {
                    if (steps.isEmpty()) Text(stringResource(R.string.conn_no_steps), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    steps.forEach { s ->
                        Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
                            Icon(if (s.ok) Icons.Filled.CheckCircle else Icons.Filled.Cancel, null, tint = if (s.ok) AppColors.Good else AppColors.Bad, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(stepTitle(s) + (s.command?.let { "  ·  $it" } ?: ""), fontWeight = FontWeight.SemiBold)
                                // App-generated results are localized; raw adapter answers stay monospace as sent.
                                val raw = s.responseKey == null
                                Text(
                                    stepResponse(s),
                                    fontFamily = if (raw) FontFamily.Monospace else FontFamily.Default,
                                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    // Raw adapter text is left-to-right even in Hebrew ("14.3 V", not "V 14.3").
                                    style = if (raw) LocalTextStyle.current.copy(textDirection = TextDirection.Ltr) else LocalTextStyle.current,
                                )
                                if (s.durationMs > 0) Text(stringResource(R.string.step_duration_ms, s.durationMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                stepHint(s)?.let { Text(it, color = AppColors.Idle, style = MaterialTheme.typography.bodySmall) }
                            }
                        }
                    }
                }
            }
            item { SectionCard(title = stringResource(R.string.conn_tips_title)) { Text(stringResource(R.string.conn_tips), style = MaterialTheme.typography.bodyMedium) } }
            item { Text(stringResource(R.string.conn_log), style = MaterialTheme.typography.titleMedium) }
            if (log.isEmpty()) item { Text(stringResource(R.string.conn_log_empty), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(log.takeLast(300).reversed()) { e -> LogLine(e.kind, e.text) }
        }
    }
}

@Composable
fun LogLine(kind: LogKind, text: String) {
    val (prefix, color) = when (kind) {
        LogKind.TX -> ">> " to AppColors.Info
        LogKind.RX -> "<< " to MaterialTheme.colorScheme.onSurface
        LogKind.INFO -> "-- " to AppColors.Muted
        LogKind.ERROR -> "!! " to AppColors.Bad
    }
    Text(
        prefix + text, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = color,
        style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
        modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** Copies the report so it can be pasted into a chat. Android 13+ shows its own "copied" confirmation. */
private fun copyReport(context: android.content.Context, text: String) {
    val cm = context.getSystemService(android.content.ClipboardManager::class.java)
    cm.setPrimaryClip(android.content.ClipData.newPlainText("OBD Scanner connection report", text))
    if (android.os.Build.VERSION.SDK_INT < 33) {
        android.widget.Toast.makeText(context, context.getString(R.string.conn_copied), android.widget.Toast.LENGTH_SHORT).show()
    }
}

private enum class Check { DONE, FAILED, TODO, WARN }

/**
 * Short in-app version of docs/FIRST_DRIVE.md, for the moment you stand next to the car and something fails.
 * Items tick themselves from the real connection steps where the app can know; the rest are reminders.
 */
@Composable
private fun FirstConnectionChecklist(steps: List<InitStep>, settings: AppSettings?, connected: Boolean, onCopy: () -> Unit) {
    var expanded by rememberSaveable(connected) { mutableStateOf(!connected) }
    fun state(vararg ids: String): Check {
        val relevant = steps.filter { it.id in ids }
        return when {
            relevant.isEmpty() -> Check.TODO
            relevant.any { it.ok } -> Check.DONE
            else -> Check.FAILED
        }
    }
    val sim = settings?.simulator == true
    val items = listOf(
        stringResource(R.string.chk_ignition) to state("search"),
        stringResource(R.string.chk_wifi) to if (sim) Check.TODO else state("wifi"),
        stringResource(R.string.chk_samsung) to Check.TODO,
        stringResource(R.string.chk_other_apps) to if (sim) Check.TODO else state("tcp"),
        (if (sim) stringResource(R.string.chk_sim_on) else stringResource(R.string.chk_sim_off)) to (if (sim) Check.WARN else Check.DONE),
        stringResource(R.string.chk_connect) to if (connected) Check.DONE else if (steps.any { !it.ok }) Check.FAILED else Check.TODO,
    )
    SectionCard(title = stringResource(R.string.chk_title), accent = if (connected) AppColors.Good else AppColors.Info) {
        if (expanded) {
            items.forEach { (text, st) ->
                Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
                    val (icon, tint) = when (st) {
                        Check.DONE -> Icons.Filled.CheckCircle to AppColors.Good
                        Check.FAILED -> Icons.Filled.Cancel to AppColors.Bad
                        Check.WARN -> Icons.Filled.Warning to AppColors.Idle
                        Check.TODO -> Icons.Filled.RadioButtonUnchecked to AppColors.Muted
                    }
                    Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(text, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(Modifier.padding(top = 4.dp))
            Text(stringResource(R.string.chk_if_fails), style = MaterialTheme.typography.bodyMedium, color = AppColors.Idle)
            Row {
                OutlinedButton(onClick = onCopy) {
                    Icon(Icons.Filled.ContentCopy, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.conn_copy_report))
                }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { expanded = false }) { Text(stringResource(R.string.chk_hide)) }
            }
        } else {
            TextButton(onClick = { expanded = true }) { Text(stringResource(R.string.chk_show)) }
        }
    }
}
