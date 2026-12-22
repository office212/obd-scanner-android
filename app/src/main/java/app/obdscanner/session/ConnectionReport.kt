package app.obdscanner.session

import android.content.Context
import android.os.Build
import app.obdscanner.data.settings.AppSettings
import app.obdscanner.obd.pid.Pid
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * The text behind "Share log" on the connection diagnostics screen: everything needed to debug a first
 * connection from a single file. Contains no GPS positions; the VIN serial part is masked.
 */
object ConnectionReport {

    /** Clipboard-sized: the same report, with only the most recent adapter log lines. */
    const val CLIPBOARD_LOG_LINES = 600

    fun build(context: Context, session: SessionController, settings: AppSettings?, maxLogLines: Int = Int.MAX_VALUE): String = buildString {
        val now = Date()
        appendLine("OBD Scanner connection report")
        appendLine("Created: " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(now) + " (" + TimeZone.getDefault().id + ")")
        val pkg = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        appendLine("App: ${context.packageName} ${pkg?.versionName ?: "?"}")
        appendLine("Phone: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}), Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}, build ${Build.DISPLAY}")
        appendLine()
        appendLine("== Settings")
        appendLine("Adapter: ${settings?.host}:${settings?.port}, try other known addresses=${settings?.tryKnownEndpoints}, simulator=${settings?.simulator}")
        appendLine()
        appendLine("== Network (as Android sees it now)")
        session.networkReport().forEach { appendLine(it) }
        appendLine()
        appendLine("== Connection state")
        val state = session.state.value
        appendLine(
            when (state) {
                ConnectionState.Idle -> "Not connected"
                is ConnectionState.Connecting -> "Connecting (attempt ${state.attempt}, simulator=${state.simulated})"
                is ConnectionState.Connected -> "Connected to ${state.endpoint}, simulator=${state.simulated}"
                is ConnectionState.Waiting -> "Waiting to retry (attempt ${state.attempt}): ${state.reason}" + if (state.vehicleAsleep) " [car not answering]" else ""
                is ConnectionState.AdapterAway -> "Adapter out of reach since ${java.util.Date(state.sinceMs)}: drive ended, waiting for V-LINK"
            },
        )
        (state as? ConnectionState.Connected)?.let { c ->
            appendLine("Adapter: ${c.info.version}")
            appendLine("Protocol: ${c.info.protocol.label}")
            appendLine("Adapter voltage at connect (ATRV, often reads low): ${c.info.batteryVoltage ?: "n/a"} V")
            appendLine("VIN: " + (c.info.vin?.let(::maskVin) ?: "not reported"))
            val supported = c.info.supportedPids.sorted()
            appendLine("Supported Mode 01 PIDs (${supported.size}): " + supported.joinToString(" ") { "%02X".format(it) })
            val used = supported.mapNotNull { Pid.fromCode(it) }
            appendLine("Known to the app (${used.size}): " + used.joinToString(" ") { it.name })
            val missing = listOf(Pid.SPEED, Pid.RPM, Pid.MAF, Pid.MAP, Pid.INTAKE_TEMP, Pid.COOLANT_TEMP, Pid.FUEL_LEVEL, Pid.FUEL_SYSTEM_STATUS, Pid.ENGINE_FUEL_RATE)
                .filter { it.code !in c.info.supportedPids }
            appendLine("Not supported by this car: " + missing.joinToString(" ") { it.name }.ifEmpty { "none of the key PIDs missing" })
        }
        session.live.value?.let { l ->
            appendLine("Live: responding=${l.vehicleResponding}, engineRunning=${l.engineRunning}, fuelMethod=${l.fuelMethod}, " +
                "values=" + l.values.entries.sortedBy { it.key.code }.joinToString(", ") { "${it.key.name}=${"%.1f".format(Locale.US, it.value)}" })
        }
        appendLine()
        appendLine("== Drops and recoveries (time, requests and request rate before each drop)")
        val milestones = session.log.milestones.value
        if (milestones.isEmpty()) appendLine("none") else {
            val fmt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
            milestones.forEach { appendLine(fmt.format(java.util.Date(it.timeMs)) + "  " + it.text) }
        }
        appendLine()
        appendLine("== Connection steps (latest attempt)")
        session.steps.value.forEach {
            appendLine("[${if (it.ok) "OK  " else "FAIL"}] ${it.title}${it.command?.let { c -> " ($c)" } ?: ""} -> ${maskVin(it.response)}" +
                (if (it.durationMs > 0) " [${it.durationMs} ms]" else "") + (it.hint?.let { h -> "  HINT: $h" } ?: ""))
        }
        appendLine()
        appendLine("== Adapter log (oldest first; >> sent, << received). Note: a 0902 answer contains the VIN as hex bytes.")
        append(maskVin(session.log.export(maxLogLines)))
    }

    private val vinRegex = Regex("\\b([A-HJ-NPR-Z0-9]{11})([A-HJ-NPR-Z0-9]{6})\\b")

    /** Keeps manufacturer, model and year positions; hides the 6-character serial. */
    fun maskVin(text: String): String = vinRegex.replace(text) { it.groupValues[1] + "******" }
}
