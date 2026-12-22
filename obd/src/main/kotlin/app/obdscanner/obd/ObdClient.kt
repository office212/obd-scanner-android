package app.obdscanner.obd

import app.obdscanner.obd.dtc.Dtc
import app.obdscanner.obd.dtc.DtcDecoder
import app.obdscanner.obd.dtc.DtcKind
import app.obdscanner.obd.dtc.VinDecoder
import app.obdscanner.obd.elm.EcuMessage
import app.obdscanner.obd.elm.Elm327Session
import app.obdscanner.obd.elm.ElmResponse
import app.obdscanner.obd.elm.ElmStatus
import app.obdscanner.obd.elm.FrameParser
import app.obdscanner.obd.elm.LogKind
import app.obdscanner.obd.elm.ObdProtocol
import app.obdscanner.obd.pid.Pid
import app.obdscanner.obd.pid.PidDecoder
import app.obdscanner.obd.pid.PidValue
import app.obdscanner.obd.readiness.ReadinessDecoder
import app.obdscanner.obd.readiness.ReadinessStatus

/** One step of the connection sequence, shown on the connection diagnostics screen. */
data class InitStep(
    val title: String,
    val command: String?,
    val response: String,
    val ok: Boolean,
    val durationMs: Long,
    val hint: String? = null,
    /** Stable identifier ("wifi", "tcp", "atz", "search", ...) so the UI can track steps without parsing titles. */
    val id: String = "",
    /**
     * Keys for the UI to show this step in the user's language. [title], [response] and [hint] stay English for the
     * shareable debug report. [responseKey] null = show the raw adapter response; [args] fill the localized texts.
     */
    val responseKey: String? = null,
    val hintKey: String? = null,
    val args: List<String> = emptyList(),
)

class InitException(message: String, val steps: List<InitStep>) : Exception(message)

data class AdapterInfo(
    val version: String,
    val protocol: ObdProtocol,
    val supportedPids: Set<Int>,
    val batteryVoltage: Double?,
    val vin: String?,
)

data class FreezeFrame(val triggerDtc: String?, val values: List<PidValue>)

data class DtcReport(
    val stored: List<Dtc>,
    val pending: List<Dtc>,
    val permanent: List<Dtc>,
    /** Modes that answered with an error other than NO DATA (so "no codes" would be a lie). */
    val failedKinds: Set<DtcKind>,
)

/**
 * High-level, read-only-by-default OBD API on top of an [Elm327Session].
 * The only write is [clearDtcs] (Mode 04), which callers must only invoke after explicit user confirmation.
 */
class ObdClient(val session: Elm327Session, private val clock: () -> Long = System::currentTimeMillis) {

    var protocol: ObdProtocol = ObdProtocol.AUTO
        private set
    var adapterVersion: String = ""
        private set
    var supportedPids: Set<Int> = emptySet()
        private set

    /** ELM327 v1.3+ accepts a trailing response-count digit ("010C1") and returns after the first answer. */
    private var useResponseCount = false
    private var headersOn = false

    val isCan: Boolean get() = protocol.isCan

    /**
     * Runs the full init sequence. [onStep] receives every step as it completes, for the diagnostics screen.
     * Throws [InitException] with all steps when the vehicle cannot be reached.
     */
    suspend fun initialize(onStep: (InitStep) -> Unit = {}): AdapterInfo {
        val steps = mutableListOf<InitStep>()
        fun record(step: InitStep) { steps += step; onStep(step) }

        // 1. Reset. Some adapters need a second try right after the socket opens.
        var reset = session.execute("ATZ", Elm327Session.RESET_TIMEOUT_MS)
        if (!reset.isOk) reset = session.execute("ATZ", Elm327Session.RESET_TIMEOUT_MS)
        val versionLine = reset.lines.firstOrNull { it.uppercase().contains("ELM") || it.uppercase().startsWith("V") }
        adapterVersion = versionLine ?: reset.text
        record(
            InitStep(
                "Reset adapter", "ATZ", reset.raw.cleanForDisplay(), reset.isOk, reset.durationMs,
                if (!reset.isOk) "The adapter did not answer. Check that the phone is on the adapter WiFi and the adapter LED is on." else null,
                id = "atz", hintKey = if (!reset.isOk) "atz_no_answer" else null,
            ),
        )
        if (!reset.isOk) throw InitException("Adapter did not respond to reset", steps)

        for ((cmd, title) in listOf(
            "ATE0" to "Echo off",
            "ATL0" to "Linefeeds off",
            "ATS0" to "Spaces off",
            "ATH0" to "Headers off",
            "ATAT1" to "Adaptive timing",
            "ATSP0" to "Automatic protocol",
        )) {
            val r = session.execute(cmd)
            record(InitStep(title, cmd, r.raw.cleanForDisplay(), r.isOk, r.durationMs, id = cmd.lowercase()))
            if (cmd == "ATE0" && !r.isOk) throw InitException("Adapter rejected basic setup", steps)
        }
        headersOn = false
        useResponseCount = parseVersion(adapterVersion) >= 1.3

        val voltage = readBatteryVoltage()
        val lowVoltage = voltage != null && voltage < 12.0
        record(InitStep("Battery voltage", "ATRV", voltage?.let { "%.1f V".format(java.util.Locale.US, it) } ?: "n/a", voltage != null, 0,
            if (lowVoltage) "Adapter reading. Adapters often read lower than the battery; with the engine off this is normal." else null, id = "atrv",
            responseKey = if (voltage == null) "na" else null, hintKey = if (lowVoltage) "atrv_low" else null))

        // 2. First OBD request triggers the protocol search.
        val search = session.execute("0100", Elm327Session.SEARCH_TIMEOUT_MS)
        val searchOk = search.isOk
        record(
            InitStep(
                "Connect to vehicle (protocol search)", "0100", search.raw.cleanForDisplay(), searchOk, search.durationMs,
                when (search.status) {
                    ElmStatus.OK -> null
                    ElmStatus.UNABLE_TO_CONNECT, ElmStatus.NO_DATA -> "The car did not answer. Turn the ignition ON (or start the engine) and retry."
                    ElmStatus.BUS_INIT_ERROR -> "Bus init failed. Turn ignition off and on, wait 10 s, retry."
                    else -> "Unexpected adapter answer: ${search.status}."
                },
                id = "search",
                hintKey = when (search.status) {
                    ElmStatus.OK -> null
                    ElmStatus.UNABLE_TO_CONNECT, ElmStatus.NO_DATA -> "search_no_answer"
                    ElmStatus.BUS_INIT_ERROR -> "search_bus_init"
                    else -> "search_unexpected"
                },
                args = listOf(search.status.name),
            ),
        )
        if (!searchOk) throw InitException("Vehicle not responding (${search.status})", steps)

        val dpn = session.execute("ATDPN")
        protocol = ObdProtocol.fromDpn(dpn.text) ?: ObdProtocol.AUTO
        record(InitStep("Protocol found", "ATDPN", "${dpn.text} = ${protocol.label}", protocol != ObdProtocol.AUTO, dpn.durationMs, id = "protocol",
            responseKey = "protocol", args = listOf(dpn.text, protocol.name)))

        // 3. Supported PIDs (chained bitmaps).
        val supported = mutableSetOf<Int>()
        supported += PidDecoder.supportedFromBitmap(parse(search), 0x00)
        for (base in Pid.SUPPORT_PIDS.drop(1)) {
            if (base !in supported) break
            val r = session.execute("01%02X".format(base))
            if (!r.isOk) break
            supported += PidDecoder.supportedFromBitmap(parse(r), base)
        }
        supportedPids = supported
        val known = supported.count { Pid.fromCode(it) != null }
        record(InitStep("Supported PIDs", "0100…", "${supported.size} supported ($known used by this app)", supported.isNotEmpty(), 0, id = "pids",
            responseKey = "pids", args = listOf(supported.size.toString(), known.toString())))

        // 4. Probe the response-count optimization once.
        if (useResponseCount) {
            val probe = session.execute("010C1")
            if (probe.status == ElmStatus.UNKNOWN_COMMAND || (!probe.isOk && probe.status != ElmStatus.NO_DATA)) {
                useResponseCount = false
                session.log.add(LogKind.INFO, "Response-count suffix not supported; disabled")
            }
        }

        val vin = runCatching { readVin() }.getOrNull()
        record(InitStep("Vehicle VIN (Mode 09)", "0902", vin ?: "Not available (normal for many cars before 2005)", true, 0, id = "vin",
            responseKey = if (vin == null) "vin_none" else null))

        return AdapterInfo(adapterVersion, protocol, supportedPids, voltage, vin)
    }

    fun isSupported(pid: Pid): Boolean = pid.code in supportedPids

    /** Answers whose PID did not match the request (stale frames), discarded since connecting. */
    var staleAnswers: Int = 0
        private set

    /**
     * Live read. [retries] = 0 for polling: a failed live read is simply asked again on its next turn, never hammered
     * with immediate retries (cheap adapters fall over under bursts).
     */
    suspend fun readPid(pid: Pid, retries: Int = 0): PidValue? {
        val cmd = "01" + pid.hex + if (useResponseCount) "1" else ""
        repeat(2) {
            val r = executeWithRetry(cmd, retries = retries)
            if (!r.isOk) return null
            val messages = parse(r)
            PidDecoder.decode(messages, pid, clock())?.let { return it }
            // An answer for a different PID is a late reply to an earlier request: never use it, ask once more.
            if (!PidDecoder.hasAnswerForOtherPid(messages, pid.code)) return null
            staleAnswers++
            session.log.add(LogKind.INFO, "Discarded stale answer \"${r.text}\" to $cmd")
        }
        return null
    }

    /** Raw 4 data bytes of PID 01 / 41, decoded. */
    suspend fun readReadiness(thisCycle: Boolean = false): ReadinessStatus? {
        val pid = if (thisCycle) Pid.MONITOR_STATUS_THIS_CYCLE else Pid.MONITOR_STATUS
        val r = executeWithRetry("01" + pid.hex)
        if (!r.isOk) return null
        // Several ECUs may answer (e.g. a module with no monitors answers first): merge them, never take the first.
        return ReadinessDecoder.merge(PidDecoder.allDataBytes(parse(r), pid.code, 4))
    }

    suspend fun readDtcs(kind: DtcKind): Pair<List<Dtc>, Boolean> {
        // Headers on so multi-ECU, multi-frame answers can be told apart.
        val (r, messages) = withHeaders {
            val resp = executeWithRetry("%02X".format(kind.mode), timeoutMs = 5_000)
            resp to parse(resp)
        }
        return when (r.status) {
            ElmStatus.OK -> DtcDecoder.decode(messages, kind, isCan) to true
            ElmStatus.NO_DATA -> emptyList<Dtc>() to true
            else -> emptyList<Dtc>() to false
        }
    }

    suspend fun readAllDtcs(): DtcReport {
        val failed = mutableSetOf<DtcKind>()
        val (stored, okS) = readDtcs(DtcKind.STORED); if (!okS) failed += DtcKind.STORED
        val (pending, okP) = readDtcs(DtcKind.PENDING); if (!okP) failed += DtcKind.PENDING
        val (permanent, okPm) = readDtcs(DtcKind.PERMANENT); if (!okPm) failed += DtcKind.PERMANENT
        return DtcReport(stored, pending, permanent, failed)
    }

    /**
     * Reads freeze frame #0: the DTC that stored it (PID 02) and the supported values. Read with headers on, so when
     * several ECUs answer, the values come from the ECU that actually stored a trigger code, not whichever answered first.
     */
    suspend fun readFreezeFrame(): FreezeFrame? = withHeaders { readFreezeFrameFromOwner() }

    private suspend fun readFreezeFrameFromOwner(): FreezeFrame? {
        val trig = executeWithRetry("020200")
        val triggers = if (trig.isOk) parse(trig).mapNotNull { m ->
            PidDecoder.dataBytes(listOf(m), 0x02, 2, mode = 0x02)?.let { m.ecu to DtcDecoder.decode(it[0], it[1]) }
        } else emptyList()
        val owner = triggers.firstOrNull { it.second != null }
        val triggerDtc = owner?.second
        fun fromOwner(messages: List<EcuMessage>) = if (owner != null) messages.filter { it.ecu == owner.first } else messages
        val ffSupported = mutableSetOf<Int>()
        val bitmap = executeWithRetry("020000")
        if (bitmap.isOk) ffSupported += PidDecoder.supportedFromBitmap(fromOwner(parse(bitmap)), 0x00, mode = 0x02)
        val candidates = listOf(
            Pid.FUEL_SYSTEM_STATUS, Pid.ENGINE_LOAD, Pid.COOLANT_TEMP, Pid.STFT_B1, Pid.LTFT_B1, Pid.STFT_B2, Pid.LTFT_B2,
            Pid.MAP, Pid.RPM, Pid.SPEED, Pid.INTAKE_TEMP, Pid.MAF, Pid.THROTTLE,
        ).filter { if (ffSupported.isNotEmpty()) it.code in ffSupported else isSupported(it) }
        if (triggerDtc == null && candidates.isEmpty()) return null
        val values = mutableListOf<PidValue>()
        for (pid in candidates) {
            val r = executeWithRetry("02" + pid.hex + "00")
            if (r.isOk) PidDecoder.decode(fromOwner(parse(r)), pid, clock(), mode = 0x02)?.let { values += it }
        }
        if (triggerDtc == null && values.isEmpty()) return null
        return FreezeFrame(triggerDtc, values)
    }

    suspend fun readVin(): String? {
        return withHeaders {
            val r = session.execute("0902", 5_000)
            if (r.isOk) VinDecoder.decode(parse(r), isCan) else null
        }
    }

    /** Adapter-measured supply voltage (OBD pin 16), works on every car. */
    suspend fun readBatteryVoltage(): Double? {
        val r = session.execute("ATRV")
        if (!r.isOk) return null
        return r.text.uppercase().removeSuffix("V").trim().toDoubleOrNull()
    }

    /**
     * Mode 04: clears DTCs, freeze frame, and resets all readiness monitors. The ONLY generic write.
     * Must only be called after the user explicitly confirmed, and after codes were saved to history.
     */
    suspend fun clearDtcs(): ElmResponse {
        session.log.add(LogKind.INFO, "WRITE: Mode 04 clear diagnostic information (user confirmed)")
        return session.execute("04", 5_000)
    }

    /** Expert terminal passthrough. */
    suspend fun raw(command: String, timeoutMs: Long = 5_000): ElmResponse = session.execute(command.trim(), timeoutMs)

    fun parse(r: ElmResponse): List<EcuMessage> = FrameParser.parse(r.lines, headersOn, protocol)

    /**
     * Vehicle-bus failures in a row (CAN ERROR, BUS ERROR, BUS INIT error, UNABLE TO CONNECT, timeouts), reset by any
     * good answer. A long run of these with a live adapter means the adapter lost the car, not that the app lost the adapter.
     */
    var busErrorsInRow: Int = 0
        private set

    /** Status of the most recent vehicle request. */
    var lastStatus: ElmStatus = ElmStatus.OK
        private set

    private fun track(r: ElmResponse) {
        lastStatus = r.status
        when (r.status) {
            ElmStatus.OK -> busErrorsInRow = 0
            ElmStatus.CAN_ERROR, ElmStatus.BUS_ERROR, ElmStatus.BUS_INIT_ERROR, ElmStatus.UNABLE_TO_CONNECT,
            ElmStatus.TIMEOUT, ElmStatus.BUFFER_FULL, ElmStatus.ADAPTER_ERROR,
            -> busErrorsInRow++
            else -> Unit
        }
    }

    /** Retries only retryable failures, with a growing pause (300 ms, 600 ms, ...) instead of hammering the adapter. */
    private suspend fun executeWithRetry(cmd: String, retries: Int = 1, timeoutMs: Long = Elm327Session.DEFAULT_TIMEOUT_MS): ElmResponse {
        var last: ElmResponse? = null
        for (attempt in 0..retries) {
            if (attempt > 0) kotlinx.coroutines.delay(300L * attempt)
            val r = session.execute(cmd, timeoutMs)
            track(r)
            if (!r.status.retryable) return r
            last = r
        }
        return last!!
    }

    enum class Recovery { PROTOCOL_SEARCH, ADAPTER_RESET, FAILED }

    /**
     * Brings the car back after the adapter lost it (e.g. CAN ERROR on every request after a cranking voltage dip),
     * on the same TCP connection: first a fresh protocol search, and if that fails a full adapter reset (ATZ) with the
     * whole init sequence. Read-only: nothing here writes to the vehicle.
     */
    suspend fun recover(): Recovery {
        session.log.add(LogKind.INFO, "Recovery: closing the protocol and searching again")
        session.execute("ATPC")
        session.execute("ATSP0")
        val search = session.execute("0100", Elm327Session.SEARCH_TIMEOUT_MS)
        track(search)
        if (search.isOk && PidDecoder.supportedFromBitmap(parse(search), 0x00).isNotEmpty()) {
            ObdProtocol.fromDpn(session.execute("ATDPN").text)?.let { protocol = it }
            session.log.add(LogKind.INFO, "Recovery: car answers again after protocol search")
            return Recovery.PROTOCOL_SEARCH
        }
        session.log.add(LogKind.INFO, "Recovery: resetting the adapter (ATZ) and repeating the init sequence")
        return try {
            initialize()
            busErrorsInRow = 0
            session.log.add(LogKind.INFO, "Recovery: car answers again after adapter reset")
            Recovery.ADAPTER_RESET
        } catch (e: InitException) {
            session.log.add(LogKind.ERROR, "Recovery failed: ${e.message}")
            Recovery.FAILED
        }
    }

    private suspend fun <T> withHeaders(block: suspend () -> T): T {
        val on = session.execute("ATH1")
        headersOn = on.isOk
        try {
            return block()
        } finally {
            session.execute("ATH0")
            headersOn = false
        }
    }

    companion object {
        fun parseVersion(text: String): Double =
            Regex("v?(\\d+)\\.(\\d+)", RegexOption.IGNORE_CASE).find(text)?.let {
                "${it.groupValues[1]}.${it.groupValues[2]}".toDoubleOrNull()
            } ?: 0.0
    }
}

private fun String.cleanForDisplay(): String =
    replace(">", "").split('\r', '\n').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" | ").ifEmpty { "(no answer)" }
