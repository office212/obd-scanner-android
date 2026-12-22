package app.obdscanner.obd.sim

import kotlin.math.roundToInt

/**
 * Emulates an ELM327 v2.1 on ISO 15765-4 CAN 11 bit / 500k, answering from a [SimulatedCar].
 * It produces the same text an adapter sends (echo, spaces, headers, multi-frame "0:" blocks,
 * SEARCHING..., NO DATA, '?'), so simulator mode exercises the real parser and session code.
 */
class ElmEmulator(private val car: SimulatedCar) {

    /** Adapter-side CAN failure, for testing recovery: every vehicle request answers CAN ERROR until cleared. */
    enum class CanFault { NONE, UNTIL_PROTOCOL_SEARCH, UNTIL_RESET, PERSISTENT }

    @Volatile var canFault: CanFault = CanFault.NONE

    /**
     * Like many real cars, a second module (7E9) also answers some requests,
     * and answers FIRST with almost nothing in it. This makes the simulator exercise multi-ECU merging.
     */
    @Volatile var secondEcu: Boolean = true

    private var echo = true
    private var spaces = true
    private var headers = false
    private var linefeeds = false
    private var protocolKnown = false

    /** Mode 01 PIDs the simulated car supports. 0x5E (fuel rate) is deliberately absent to exercise the MAF path. */
    val supported: Set<Int> = setOf(
        0x01, 0x03, 0x04, 0x05, 0x06, 0x07, 0x0B, 0x0C, 0x0D, 0x0E, 0x0F, 0x10, 0x11, 0x13, 0x14, 0x15,
        0x1C, 0x1F, 0x20, 0x21, 0x2E, 0x2F, 0x30, 0x31, 0x33, 0x3C, 0x40, 0x41, 0x42, 0x43, 0x44, 0x45, 0x46,
        0x49, 0x4C, 0x51,
    )

    /** Returns everything the adapter would print, including the trailing prompt. */
    @Synchronized
    fun handle(rawCommand: String): String {
        val cmd = rawCommand.trim().uppercase().replace(" ", "")
        val sb = StringBuilder()
        if (echo) sb.append(rawCommand.trim()).append(eol())
        val body = if (cmd.startsWith("AT")) at(cmd.substring(2)) else obd(cmd)
        sb.append(body)
        if (!body.endsWith(eol())) sb.append(eol())
        sb.append(eol()).append('>')
        return sb.toString()
    }

    private fun eol() = if (linefeeds) "\r\n" else "\r"

    private fun at(c: String): String = when {
        c == "Z" -> {
            if (canFault != CanFault.PERSISTENT) canFault = CanFault.NONE
            echo = true; spaces = true; headers = false; linefeeds = false; protocolKnown = false
            eol() + eol() + "ELM327 v2.1"
        }
        c == "WS" -> { echo = true; spaces = true; headers = false; "ELM327 v2.1" }
        c == "I" -> "ELM327 v2.1"
        c == "@1" -> "OBD SIMULATOR"
        c == "E0" -> { echo = false; "OK" }
        c == "E1" -> { echo = true; "OK" }
        c == "L0" -> { linefeeds = false; "OK" }
        c == "L1" -> { linefeeds = true; "OK" }
        c == "S0" -> { spaces = false; "OK" }
        c == "S1" -> { spaces = true; "OK" }
        c == "H0" -> { headers = false; "OK" }
        c == "H1" -> { headers = true; "OK" }
        c == "RV" -> { car.advance(); "%.1fV".format(java.util.Locale.US, car.batteryV) }
        c == "DPN" -> if (protocolKnown) "A6" else "A0"
        c == "DP" -> if (protocolKnown) "AUTO, ISO 15765-4 (CAN 11/500)" else "AUTO"
        c.startsWith("SP") || c.startsWith("TP") || c == "PC" -> {
            if (canFault == CanFault.UNTIL_PROTOCOL_SEARCH) canFault = CanFault.NONE
            protocolKnown = false; "OK"
        }
        c.startsWith("AT") || c.startsWith("ST") || c.startsWith("SH") || c.startsWith("CAF") ||
            c.startsWith("CRA") || c == "D" || c == "M0" || c == "M1" || c.startsWith("AL") || c.startsWith("CFC") -> "OK"
        else -> "?"
    }

    private fun obd(c: String): String {
        if (c.isEmpty() || c.length % 2 != 0 && !c.matches(Regex("^[0-9A-F]+$"))) return "?"
        if (!c.matches(Regex("^[0-9A-F]+$"))) return "?"
        car.advance()
        if (canFault != CanFault.NONE) return "CAN ERROR"
        val searching = if (!protocolKnown) "SEARCHING..." + eol() else ""
        if (!car.ignitionOn) {
            return if (!protocolKnown) searching + "UNABLE TO CONNECT" else "NO DATA"
        }
        protocolKnown = true
        val mode = c.substring(0, 2).toInt(16)
        val payload: List<Int>? = when (mode) {
            0x01 -> if (c.length >= 4) mode01(c.substring(2, 4).toInt(16)) else null
            0x02 -> if (c.length >= 4) mode02(c.substring(2, 4).toInt(16)) else null
            0x03 -> dtcPayload(0x43, car.storedDtcs)
            0x07 -> dtcPayload(0x47, car.pendingDtcs)
            0x0A -> dtcPayload(0x4A, car.permanentDtcs)
            0x04 -> { car.clearDiagnostics(); listOf(0x44) }
            0x09 -> if (c.length >= 4) mode09(c.substring(2, 4).toInt(16)) else null
            else -> null
        }
        if (payload == null) return searching + "NO DATA"
        // A trailing response-count digit ("010C1") makes the ELM return after the first answer.
        val onlyFirst = mode == 0x01 && c.length == 5
        val second = if (secondEcu && !onlyFirst) secondEcuAnswer(c) else null
        return searching + (if (second != null) format(second, "7E9") + eol() else "") + format(payload)
    }

    /** What the second module answers (before the engine ECU), or null if it stays silent. */
    private fun secondEcuAnswer(c: String): List<Int>? = when {
        c.startsWith("0100") -> listOf(0x41, 0x00, 0x80, 0x00, 0x00, 0x01)
        c.startsWith("0120") -> listOf(0x41, 0x20, 0x00, 0x00, 0x00, 0x00)
        c.startsWith("0101") -> listOf(0x41, 0x01, 0x00, 0x04, 0x00, 0x00)
        c == "03" -> listOf(0x43, 0x00)
        c == "07" -> listOf(0x47, 0x00)
        c == "0A" -> listOf(0x4A, 0x00)
        c.startsWith("020200") -> listOf(0x42, 0x02, 0x00, 0x00, 0x00)
        else -> null
    }

    private fun mode01(pid: Int): List<Int>? {
        if (pid % 0x20 == 0) return bitmap(0x41, pid, supported).takeIf { it.isNotEmpty() }
        if (pid !in supported) return null
        val d: List<Int> = when (pid) {
            0x01 -> readiness(false)
            0x41 -> readiness(true)
            0x03 -> listOf(car.fuelSystemStatus, 0)
            0x04 -> listOf(pct(car.loadPct))
            0x05 -> listOf(temp(car.coolantC))
            0x06 -> listOf(trim(car.stftPct))
            0x07 -> listOf(trim(car.ltftPct))
            0x0B -> listOf(car.mapKpa.roundToInt().coerceIn(0, 255))
            0x0C -> word((car.rpm * 4).roundToInt())
            0x0D -> listOf(car.speedKmh.roundToInt().coerceIn(0, 255))
            0x0E -> listOf(((car.timingAdv + 64) * 2).roundToInt().coerceIn(0, 255))
            0x0F -> listOf(temp(car.intakeC))
            0x10 -> word((car.mafGs * 100).roundToInt())
            0x11 -> listOf(pct(car.throttlePct))
            0x13 -> listOf(0x03)
            0x14 -> listOf((car.o2Volts * 200).roundToInt().coerceIn(0, 255), trim(car.stftPct))
            0x15 -> listOf(((if (car.engineOn) 0.68 else 0.0) * 200).roundToInt(), 0xFF)
            0x1C -> listOf(0x01) // OBD-II as defined by CARB
            0x1F -> word(car.runTimeS.roundToInt())
            0x21 -> word(if (car.milOn) 212 else 0)
            0x2E -> listOf(pct(if (car.coolantC > 70 && car.speedKmh > 30) 18.0 else 0.0))
            0x2F -> listOf(pct(car.fuelLevelPct))
            0x30 -> listOf(car.warmupsSinceClear.coerceAtMost(255))
            0x31 -> word(car.distanceSinceClearKm.roundToInt())
            0x33 -> listOf(101)
            0x3C -> word(((if (car.engineOn) 300 + car.loadPct * 4 else 120.0) + 40).times(10).roundToInt())
            0x42 -> word(((car.batteryV - 0.15) * 1000).roundToInt())
            0x43 -> word((car.loadPct * 0.9 * 255 / 100).roundToInt())
            0x44 -> word((if (car.fuelSystemStatus == 4) 1.0 else 1.0) .times(32768).roundToInt())
            0x45 -> listOf(pct(car.throttlePct * 0.9))
            0x46 -> listOf(temp(SimulatedCar.AMBIENT_C))
            0x49 -> listOf(pct(car.throttlePct * 0.85))
            0x4C -> listOf(pct(car.throttlePct))
            0x51 -> listOf(0x01) // gasoline
            else -> return null
        }
        return listOf(0x41, pid) + d
    }

    private fun mode02(pid: Int): List<Int>? {
        if (!car.freezeFrameValid) return null
        val ff = car.freezeFrame
        if (pid == 0x00) return bitmap(0x42, 0x00, ff.keys + 0x02).let { listOf(0x42, 0x00, 0x00) + it.drop(2) }
        if (pid == 0x02) return listOf(0x42, 0x02, 0x00, 0x01, 0x71)
        val v = ff[pid] ?: return null
        val d = when (pid) {
            0x03 -> listOf(v.toInt(), 0)
            0x04, 0x11 -> listOf(pct(v))
            0x05, 0x0F -> listOf(temp(v))
            0x06, 0x07 -> listOf(trim(v))
            0x0B, 0x0D -> listOf(v.roundToInt())
            0x0C -> word((v * 4).roundToInt())
            0x10 -> word((v * 100).roundToInt())
            else -> return null
        }
        return listOf(0x42, pid, 0x00) + d
    }

    private fun mode09(pid: Int): List<Int>? = when (pid) {
        0x00 -> listOf(0x49, 0x00, 0x54, 0x40, 0x00, 0x00)
        0x02 -> listOf(0x49, 0x02, 0x01) + car.vin.map { it.code }
        else -> null
    }

    private fun readiness(thisCycle: Boolean): List<Int> {
        val a = if (thisCycle) 0 else ((if (car.milOn) 0x80 else 0) or car.storedDtcs.size)
        // Misfire, fuel, components available + complete.
        val b = 0x07
        // Available: catalyst, EVAP, O2 sensor, O2 heater. (bits 0, 2, 5, 6)
        val c = 0b0110_0101
        // Incomplete: EVAP normally; after a clear, everything until drive cycles complete.
        val d = if (car.readinessCleared || thisCycle) 0b0110_0101 else 0b0000_0100
        return listOf(a, b, c, d)
    }

    private fun dtcPayload(responseMode: Int, codes: List<String>): List<Int> {
        val out = mutableListOf(responseMode, codes.size)
        for (code in codes) {
            val sys = "PCBU".indexOf(code[0])
            val a = (sys shl 6) or (code[1].digitToInt() shl 4) or code[2].digitToInt(16)
            out += a
            out += code.substring(3, 5).toInt(16)
        }
        return out
    }

    private fun bitmap(responseMode: Int, base: Int, set: Set<Int>): List<Int> {
        val bytes = IntArray(4)
        var any = false
        for (i in 1..32) {
            if ((base + i) in set) {
                bytes[(i - 1) / 8] = bytes[(i - 1) / 8] or (0x80 shr ((i - 1) % 8)); any = true
            }
        }
        return if (any || base == 0) listOf(responseMode, base) + bytes.toList() else emptyList()
    }

    /** Formats one ECU (7E8) answer as an ELM327 would, honoring ATH/ATS, splitting into ISO-TP frames. */
    private fun format(payload: List<Int>, header: String = "7E8"): String {
        val sep = if (spaces) " " else ""
        fun hex(list: List<Int>) = list.joinToString(sep) { "%02X".format(it and 0xFF) }
        val nl = eol()
        if (payload.size <= 7) {
            return if (headers) "$header$sep" + hex(listOf(payload.size) + payload) else hex(payload)
        }
        val sb = StringBuilder()
        if (headers) {
            sb.append(header).append(sep).append(hex(listOf(0x10 or (payload.size shr 8), payload.size and 0xFF) + payload.take(6))).append(nl)
            var idx = 6; var seq = 1
            while (idx < payload.size) {
                val chunk = payload.subList(idx, minOf(idx + 7, payload.size))
                val padded = chunk + List(7 - chunk.size) { 0x00 }
                sb.append(header).append(sep).append(hex(listOf(0x20 or (seq and 0x0F)) + padded)).append(nl)
                idx += 7; seq++
            }
        } else {
            sb.append("%03X".format(payload.size)).append(nl)
            sb.append("0:").append(sep).append(hex(payload.take(6))).append(nl)
            var idx = 6; var seq = 1
            while (idx < payload.size) {
                val chunk = payload.subList(idx, minOf(idx + 7, payload.size))
                sb.append("%X:".format(seq and 0x0F)).append(sep).append(hex(chunk)).append(nl)
                idx += 7; seq++
            }
        }
        return sb.toString().trimEnd('\r', '\n')
    }

    private fun pct(v: Double) = (v * 255 / 100).roundToInt().coerceIn(0, 255)
    private fun temp(c: Double) = (c + 40).roundToInt().coerceIn(0, 255)
    private fun trim(p: Double) = (p * 128 / 100 + 128).roundToInt().coerceIn(0, 255)
    private fun word(v: Int): List<Int> = listOf((v shr 8) and 0xFF, v and 0xFF)
}
