package app.obdscanner.ui.terminal

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.obdscanner.R
import app.obdscanner.data.db.WriteLogEntity
import app.obdscanner.session.ConnectionState
import app.obdscanner.ui.AppViewModel
import app.obdscanner.ui.components.ScreenTopBar
import app.obdscanner.ui.components.SectionCard
import app.obdscanner.ui.connection.LogLine
import app.obdscanner.ui.theme.AppColors
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch

/** OBD/UDS service IDs that can change vehicle state. Sending one requires a second confirmation and is logged. */
private val WRITE_SERVICES = setOf("04", "08", "10", "11", "14", "27", "28", "2E", "2F", "31", "34", "35", "36", "3B", "3D", "85")

fun isVehicleWrite(cmd: String): Boolean {
    val c = cmd.trim().uppercase().replace(" ", "")
    if (c.startsWith("AT") || c.startsWith("ST") || c.length < 2) return false
    return c.substring(0, 2) in WRITE_SERVICES
}

@Composable
fun TerminalScreen(app: AppViewModel, onBack: () -> Unit) {
    val settings by app.settings.collectAsState()
    val conn by app.connection.collectAsState()
    val log by app.session.log.entries.collectAsState()
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var pendingWrite by remember { mutableStateOf<String?>(null) }
    val accepted = settings?.terminalWarningAccepted == true

    DisposableEffect(Unit) {
        onDispose {
            // Put the adapter back the way the parser expects it. Runs after the screen is gone.
            @Suppress("OPT_IN_USAGE")
            GlobalScope.launch { runCatching { app.session.restoreAdapterSettings() } }
        }
    }

    fun send(cmd: String, confirmedWrite: Boolean = false) {
        val c = cmd.trim()
        if (c.isEmpty()) return
        if (isVehicleWrite(c) && !confirmedWrite) { pendingWrite = c; return }
        scope.launch {
            val r = runCatching { app.session.terminal(c) }.getOrNull()
            if (isVehicleWrite(c)) {
                val vehicleId = (conn as? ConnectionState.Connected)?.vehicleId
                if (vehicleId != null) app.container.db.diagnostics().insertWrite(
                    WriteLogEntity(vehicleId = vehicleId, timeMs = System.currentTimeMillis(), command = c, description = "Expert terminal command (user confirmed)",
                        response = r?.raw?.replace("\r", " ")?.replace(">", "")?.trim() ?: "error", success = r?.isOk == true),
                )
            }
        }
        input = ""
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        ScreenTopBar(stringResource(R.string.terminal_title), onBack)
        if (!accepted) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                SectionCard(title = stringResource(R.string.terminal_warning_title), accent = AppColors.Idle) {
                    Text(stringResource(R.string.terminal_warning))
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { app.updateSettings { it.copy(terminalWarningAccepted = true) } }) { Text(stringResource(R.string.terminal_accept)) }
                }
            }
            return@Column
        }
        val connected = conn is ConnectionState.Connected
        if (!connected) Text(stringResource(R.string.not_connected_action), Modifier.padding(16.dp), color = AppColors.Idle)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("ATI", "ATRV", "ATDPN", "ATDP", "0100", "010C", "0105", "03", "07", "0902").forEach { q ->
                AssistChip(onClick = { send(q) }, label = { Text(q, fontFamily = FontFamily.Monospace) }, enabled = connected)
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(12.dp), reverseLayout = true) {
            items(log.takeLast(400).reversed()) { LogLine(it.kind, it.text) }
        }
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                input, { input = it.uppercase() }, Modifier.weight(1f), singleLine = true,
                placeholder = { Text(stringResource(R.string.terminal_hint)) },
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Send, autoCorrectEnabled = false),
                keyboardActions = KeyboardActions(onSend = { send(input) }),
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { send(input) }, enabled = connected && input.isNotBlank()) { Text(stringResource(R.string.send)) }
        }
    }
    pendingWrite?.let { cmd ->
        AlertDialog(
            onDismissRequest = { pendingWrite = null },
            title = { Text(stringResource(R.string.terminal_write_title)) },
            text = { Text(stringResource(R.string.terminal_write_body, cmd)) },
            confirmButton = { TextButton(onClick = { pendingWrite = null; send(cmd, confirmedWrite = true) }) { Text(stringResource(R.string.terminal_send_anyway), color = AppColors.Bad) } },
            dismissButton = { TextButton(onClick = { pendingWrite = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
