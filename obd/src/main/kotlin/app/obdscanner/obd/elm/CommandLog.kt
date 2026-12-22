package app.obdscanner.obd.elm

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

enum class LogKind { TX, RX, INFO, ERROR }

data class LogEntry(val timeMs: Long, val kind: LogKind, val text: String)

/** Bounded in-memory log of everything sent to and received from the adapter. */
class CommandLog(private val capacity: Int = 2000, private val clock: () -> Long = System::currentTimeMillis) {
    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries

    fun add(kind: LogKind, text: String) {
        val entry = LogEntry(clock(), kind, text)
        _entries.update { (it + entry).takeLast(capacity) }
    }

    private val _milestones = MutableStateFlow<List<LogEntry>>(emptyList())
    /** Connection drops and recoveries, kept separately so they never scroll out of the shared report. */
    val milestones: StateFlow<List<LogEntry>> = _milestones

    fun milestone(text: String) {
        add(LogKind.INFO, text)
        _milestones.update { (it + LogEntry(clock(), LogKind.INFO, text)).takeLast(300) }
    }

    fun clear() = _entries.update { emptyList() }

    /** Plain-text log. [lastN] limits it to the most recent entries (e.g. for the clipboard). */
    fun export(lastN: Int = Int.MAX_VALUE): String = buildString {
        val fmt = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US)
        val all = _entries.value
        if (all.size > lastN) append("(${all.size - lastN} older entries omitted; use Share for the full log)\n")
        for (e in all.takeLast(lastN)) {
            append(fmt.format(java.util.Date(e.timeMs))).append(' ')
            append(
                when (e.kind) {
                    LogKind.TX -> ">> "
                    LogKind.RX -> "<< "
                    LogKind.INFO -> "-- "
                    LogKind.ERROR -> "!! "
                },
            )
            append(e.text.replace("\r", "\\r").replace("\n", "\\n")).append('\n')
        }
    }
}
