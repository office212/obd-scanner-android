package app.obdscanner.obd.elm

/** Outcome of one ELM327 command, classified from the raw text the adapter sent before its `>` prompt. */
enum class ElmStatus(val retryable: Boolean) {
    /** Data or text lines (e.g. "OK", "41 0C 1A F8", "ELM327 v2.1"). */
    OK(false),
    /** The vehicle answered nothing to an OBD request. Normal for unsupported PIDs. */
    NO_DATA(false),
    /** The adapter could not find a protocol / no ECU answered. Usually ignition is off. */
    UNABLE_TO_CONNECT(false),
    /** ISO 9141 / KWP slow init failed ("BUS INIT: ...ERROR"). */
    BUS_INIT_ERROR(true),
    CAN_ERROR(true),
    BUS_ERROR(true),
    BUFFER_FULL(true),
    /** The adapter stopped because it received a character while working. */
    STOPPED(true),
    /** "?" — the adapter did not understand the command. */
    UNKNOWN_COMMAND(false),
    /** Other adapter error strings (DATA ERROR, FB ERROR, LV RESET, ERRxx ...). */
    ADAPTER_ERROR(true),
    /** No `>` prompt before the deadline. */
    TIMEOUT(true),
}

data class ElmResponse(
    val command: String,
    val raw: String,
    val status: ElmStatus,
    /** Cleaned non-empty lines with echo / SEARCHING... / BUS INIT noise removed. */
    val lines: List<String>,
    val durationMs: Long,
) {
    val isOk: Boolean get() = status == ElmStatus.OK
    val text: String get() = lines.joinToString(" ")
}

/** Turns raw adapter text into an [ElmResponse]. Pure and unit tested. */
object ElmResponseClassifier {

    private val errorPatterns: List<Pair<String, ElmStatus>> = listOf(
        "NO DATA" to ElmStatus.NO_DATA,
        "UNABLE TO CONNECT" to ElmStatus.UNABLE_TO_CONNECT,
        "CAN ERROR" to ElmStatus.CAN_ERROR,
        "BUS ERROR" to ElmStatus.BUS_ERROR,
        "BUS BUSY" to ElmStatus.BUS_ERROR,
        "FB ERROR" to ElmStatus.BUS_ERROR,
        "BUFFER FULL" to ElmStatus.BUFFER_FULL,
        "STOPPED" to ElmStatus.STOPPED,
        "DATA ERROR" to ElmStatus.ADAPTER_ERROR,
        "LV RESET" to ElmStatus.ADAPTER_ERROR,
        "ACT ALERT" to ElmStatus.ADAPTER_ERROR,
        "LP ALERT" to ElmStatus.ADAPTER_ERROR,
    )

    private val errCode = Regex("^ERR\\d{2}$")

    fun classify(command: String, raw: String, durationMs: Long, timedOut: Boolean): ElmResponse {
        val cleanedCmd = command.trim().uppercase().replace(" ", "")
        val lines = raw.replace('>', '\n')
            .split('\r', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            // Echo, in case ATE0 was not accepted.
            .filterNot { it.uppercase().replace(" ", "") == cleanedCmd && cleanedCmd.isNotEmpty() }
            .map { stripSearching(it) }
            .filter { it.isNotEmpty() }

        if (timedOut) return ElmResponse(command, raw, ElmStatus.TIMEOUT, lines, durationMs)

        var busInitFailed = false
        val content = mutableListOf<String>()
        for (line in lines) {
            val up = line.uppercase()
            if (up.startsWith("BUS INIT")) {
                if (up.contains("ERROR")) busInitFailed = true
                // "BUS INIT: ...OK" may be followed by data on the same line in rare clones.
                val after = up.substringAfter("OK", "").trim()
                if (after.isNotEmpty()) content += after
                continue
            }
            content += line
        }
        if (busInitFailed) return ElmResponse(command, raw, ElmStatus.BUS_INIT_ERROR, content, durationMs)

        val upperContent = content.map { it.uppercase() }
        if (upperContent.size == 1 && upperContent[0] == "?") {
            return ElmResponse(command, raw, ElmStatus.UNKNOWN_COMMAND, content, durationMs)
        }
        for ((pattern, status) in errorPatterns) {
            if (upperContent.any { it.contains(pattern) }) {
                // NO DATA can come from one ECU while another answered; keep the data lines.
                val dataLines = content.filterNot { l -> errorPatterns.any { l.uppercase().contains(it.first) } }
                if (status == ElmStatus.NO_DATA && dataLines.isNotEmpty()) {
                    return ElmResponse(command, raw, ElmStatus.OK, dataLines, durationMs)
                }
                return ElmResponse(command, raw, status, content, durationMs)
            }
        }
        if (upperContent.any { errCode.matches(it) }) {
            return ElmResponse(command, raw, ElmStatus.ADAPTER_ERROR, content, durationMs)
        }
        return ElmResponse(command, raw, ElmStatus.OK, content, durationMs)
    }

    private fun stripSearching(line: String): String {
        val up = line.uppercase()
        return if (up.startsWith("SEARCHING")) line.substring(line.indexOf("...").let { if (it < 0) line.length else it + 3 }).trim() else line
    }
}
