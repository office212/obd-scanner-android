package app.obdscanner.obd.pid

import app.obdscanner.obd.elm.EcuMessage
import app.obdscanner.obd.elm.u

/** Decodes Mode 01 / Mode 02 responses and supported-PID bitmaps. */
object PidDecoder {

    /**
     * Extracts the data bytes for [pid] from mode 01 (`41 PP ...`) or mode 02 (`42 PP FF ...`) messages.
     * When several ECUs answer, the first well-formed answer wins (ECM normally answers first).
     */
    fun dataBytes(messages: List<EcuMessage>, pid: Int, length: Int, mode: Int = 0x01): IntArray? {
        val responseMode = 0x40 + mode
        val headerLen = if (mode == 0x02) 3 else 2
        for (m in messages) {
            for (frame in m.frames + listOf(m.payload)) {
                if (frame.size >= headerLen + length && frame.u(0) == responseMode && frame.u(1) == pid) {
                    return IntArray(length) { frame.u(headerLen + it) }
                }
            }
        }
        return null
    }

    /** Every well-formed answer for [pid], one per ECU message (for PIDs that must be merged across ECUs). */
    fun allDataBytes(messages: List<EcuMessage>, pid: Int, length: Int, mode: Int = 0x01): List<IntArray> =
        messages.mapNotNull { dataBytes(listOf(it), pid, length, mode) }

    /** True if the messages contain a Mode [mode] answer for some OTHER PID: a stale or mismatched answer. */
    fun hasAnswerForOtherPid(messages: List<EcuMessage>, pid: Int, mode: Int = 0x01): Boolean {
        val responseMode = 0x40 + mode
        return messages.any { m -> (m.frames + listOf(m.payload)).any { it.size >= 2 && it.u(0) == responseMode && it.u(1) != pid } } &&
            dataBytes(messages, pid, 0, mode) == null
    }

    fun decode(messages: List<EcuMessage>, pid: Pid, timeMs: Long, mode: Int = 0x01): PidValue? {
        val data = dataBytes(messages, pid.code, pid.bytes, mode) ?: return null
        return PidValue(pid, pid.decode(data), data, timeMs)
    }

    /**
     * Decodes a "supported PIDs" bitmap response (PID 0x00, 0x20, ...). Bit 7 of byte A is PID base+1.
     * All ECUs' bitmaps are OR-ed together. Returns the set of supported PID numbers.
     */
    fun supportedFromBitmap(messages: List<EcuMessage>, basePid: Int, mode: Int = 0x01): Set<Int> {
        val result = mutableSetOf<Int>()
        val responseMode = 0x40 + mode
        val headerLen = if (mode == 0x02) 3 else 2
        for (m in messages) {
            for (frame in m.frames + listOf(m.payload)) {
                if (frame.size >= headerLen + 4 && frame.u(0) == responseMode && frame.u(1) == basePid) {
                    for (byteIdx in 0 until 4) {
                        val b = frame.u(headerLen + byteIdx)
                        for (bit in 0 until 8) {
                            if (b and (0x80 shr bit) != 0) result += basePid + byteIdx * 8 + bit + 1
                        }
                    }
                }
            }
        }
        return result
    }
}
