package app.obdscanner.obd.elm

/**
 * One logical response from one ECU.
 *
 * @property ecu header/source address when headers were on (e.g. "7E8", "18DAF110", "10"), or "?" otherwise.
 * @property frames raw data bytes per frame after header/PCI/checksum removal (legacy protocols send one
 *   frame per line, each repeating the mode byte; CAN multi-frame segments are already joined into one).
 * @property payload all data bytes, re-assembled. For CAN this is the ISO-TP message.
 */
data class EcuMessage(val ecu: String, val frames: List<ByteArray>, val payload: ByteArray) {
    override fun equals(other: Any?): Boolean =
        other is EcuMessage && other.ecu == ecu && other.payload.contentEquals(payload) &&
            other.frames.size == frames.size && other.frames.indices.all { other.frames[it].contentEquals(frames[it]) }

    override fun hashCode(): Int = ecu.hashCode() * 31 + payload.contentHashCode()
}

/**
 * Converts the cleaned text lines of an ELM327 response into per-ECU byte messages.
 *
 * Handles:
 * - CAN with headers off: single-frame lines, and multi-frame blocks ("014" length line + "0:" "1:" segments)
 * - CAN with headers on (ATH1): 11-bit "7E8" or 29-bit "18DAF110" headers, ISO-TP PCI bytes, re-assembly per ECU
 * - Legacy J1850 / ISO 9141 / KWP with headers on: 3-byte header + data + checksum
 * - Legacy with headers off: one data frame per line
 * Lines that are not hex (stray text) are ignored. Works with spaces on or off (ATS0/ATS1).
 */
object FrameParser {

    private val lengthLine = Regex("^[0-9A-F]{3}$")
    private val segmentLine = Regex("^([0-9A-F]):([0-9A-F]*)$")
    private val hexOnly = Regex("^[0-9A-F]+$")

    fun parse(lines: List<String>, headersOn: Boolean, protocol: ObdProtocol): List<EcuMessage> {
        val normalized = lines.map { it.replace(" ", "").uppercase() }.filter { it.isNotEmpty() }
        val isCan = protocol.isCan || protocol == ObdProtocol.AUTO && looksLikeCan(normalized, headersOn)
        return when {
            isCan && headersOn -> parseCanWithHeaders(normalized, protocol.canHeaderHexLength.takeIf { it > 0 } ?: guessCanHeaderLength(normalized))
            isCan -> parseCanNoHeaders(normalized)
            headersOn -> parseLegacyWithHeaders(normalized)
            else -> parseLegacyNoHeaders(normalized)
        }
    }

    private fun looksLikeCan(lines: List<String>, headersOn: Boolean): Boolean =
        if (headersOn) lines.any { it.startsWith("7E") || it.startsWith("18DA") } else lines.any { segmentLine.matches(it) }

    private fun guessCanHeaderLength(lines: List<String>): Int = if (lines.any { it.startsWith("18DA") }) 8 else 3

    private fun parseCanNoHeaders(lines: List<String>): List<EcuMessage> {
        val out = mutableListOf<EcuMessage>()
        var expected = -1
        val multi = StringBuilder()
        fun flushMulti() {
            if (expected >= 0) {
                val bytes = hexToBytes(multi.toString()).let { if (it.size > expected) it.copyOf(expected) else it }
                if (bytes.isNotEmpty()) out += EcuMessage("?", listOf(bytes), bytes)
            }
            expected = -1
            multi.clear()
        }
        for (line in lines) {
            val seg = segmentLine.matchEntire(line)
            when {
                lengthLine.matches(line) -> {
                    flushMulti()
                    expected = line.toInt(16)
                }
                seg != null && expected >= 0 -> multi.append(seg.groupValues[2])
                seg != null -> Unit // segment without length line: corrupted, ignore
                hexOnly.matches(line) && line.length % 2 == 0 -> {
                    flushMulti()
                    val bytes = hexToBytes(line)
                    out += EcuMessage("?", listOf(bytes), bytes)
                }
            }
        }
        flushMulti()
        return out
    }

    private class IsoTpBuffer(var expected: Int, val data: MutableList<Byte> = mutableListOf())

    private fun parseCanWithHeaders(lines: List<String>, headerLen: Int): List<EcuMessage> {
        val order = mutableListOf<String>()
        val singles = mutableMapOf<String, MutableList<ByteArray>>()
        val multis = mutableMapOf<String, IsoTpBuffer>()
        for (line in lines) {
            if (!hexOnly.matches(line) || line.length < headerLen + 2) continue
            if ((line.length - headerLen) % 2 != 0) continue
            val header = line.substring(0, headerLen)
            val body = hexToBytes(line.substring(headerLen))
            if (body.isEmpty()) continue
            if (header !in order) order += header
            val pci = body[0].toInt() and 0xFF
            when (pci shr 4) {
                0x0 -> {
                    val len = (pci and 0x0F).coerceAtMost(body.size - 1)
                    singles.getOrPut(header) { mutableListOf() } += body.copyOfRange(1, 1 + len)
                }
                0x1 -> {
                    if (body.size < 2) continue
                    val len = ((pci and 0x0F) shl 8) or (body[1].toInt() and 0xFF)
                    val buf = IsoTpBuffer(len)
                    buf.data += body.copyOfRange(2, body.size).toList()
                    multis[header] = buf
                }
                0x2 -> multis[header]?.data?.addAll(body.copyOfRange(1, body.size).toList())
                else -> Unit // flow control or unknown
            }
        }
        val out = mutableListOf<EcuMessage>()
        for (header in order) {
            singles[header]?.forEach { out += EcuMessage(header, listOf(it), it) }
            multis[header]?.let { buf ->
                val bytes = buf.data.toByteArray().let { if (it.size > buf.expected) it.copyOf(buf.expected) else it }
                out += EcuMessage(header, listOf(bytes), bytes)
            }
        }
        return out
    }

    private fun parseLegacyWithHeaders(lines: List<String>): List<EcuMessage> {
        val grouped = linkedMapOf<String, MutableList<ByteArray>>()
        for (line in lines) {
            if (!hexOnly.matches(line) || line.length % 2 != 0) continue
            val bytes = hexToBytes(line)
            if (bytes.size < 5) continue // 3 header + >=1 data + checksum
            val source = "%02X".format(bytes[2].toInt() and 0xFF)
            grouped.getOrPut(source) { mutableListOf() } += bytes.copyOfRange(3, bytes.size - 1)
        }
        return grouped.map { (ecu, frames) -> EcuMessage(ecu, frames, frames.fold(ByteArray(0)) { a, b -> a + b }) }
    }

    private fun parseLegacyNoHeaders(lines: List<String>): List<EcuMessage> {
        val frames = lines.filter { hexOnly.matches(it) && it.length % 2 == 0 }.map { hexToBytes(it) }
        if (frames.isEmpty()) return emptyList()
        return listOf(EcuMessage("?", frames, frames.fold(ByteArray(0)) { a, b -> a + b }))
    }

    fun hexToBytes(hex: String): ByteArray {
        val clean = hex.replace(" ", "")
        val out = ByteArray(clean.length / 2)
        for (i in out.indices) {
            out[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }
}

fun ByteArray.toHex(separator: String = " "): String = joinToString(separator) { "%02X".format(it.toInt() and 0xFF) }
fun ByteArray.u(i: Int): Int = this[i].toInt() and 0xFF
