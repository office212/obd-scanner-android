package app.obdscanner.obd.dtc

import app.obdscanner.obd.elm.EcuMessage
import app.obdscanner.obd.elm.u

/** Mode 03 = stored (confirmed), 07 = pending, 0A = permanent (cannot be cleared by a scan tool). */
enum class DtcKind(val mode: Int) { STORED(0x03), PENDING(0x07), PERMANENT(0x0A) }

data class Dtc(val code: String, val kind: DtcKind, val ecu: String) {
    /** P, C, B or U. */
    val system: Char get() = code[0]

    /** Second character '0' / '2' (and P3400-P3999 style ranges) are SAE-defined; '1' / '3' manufacturer. */
    val isGeneric: Boolean
        get() {
            val d1 = code[1]
            return when (system) {
                'P' -> d1 == '0' || d1 == '2' || (d1 == '3' && code[2] >= '4')
                'U' -> d1 == '0' || (d1 == '3' && code[2] >= '4')
                else -> d1 == '0' || (d1 == '3' && code[2] >= '4')
            }
        }
}

object DtcDecoder {

    private val systems = charArrayOf('P', 'C', 'B', 'U')

    /** Two raw bytes → "P0133". Returns null for the 00 00 padding. */
    fun decode(a: Int, b: Int): String? {
        if (a == 0 && b == 0) return null
        val system = systems[(a shr 6) and 0x03]
        val d1 = (a shr 4) and 0x03
        val d2 = a and 0x0F
        return "%c%d%X%02X".format(system, d1, d2, b)
    }

    /**
     * Decodes Mode 03/07/0A answers.
     *
     * CAN (ISO 15765-4): payload = [0x43, count, A1, B1, A2, B2, ...] already re-assembled.
     * Legacy protocols: each frame = [0x43, A1, B1, A2, B2, A3, B3], padded with 00 00, no count byte.
     */
    fun decode(messages: List<EcuMessage>, kind: DtcKind, isCan: Boolean): List<Dtc> {
        val responseMode = 0x40 + kind.mode
        val out = linkedSetOf<Dtc>()
        for (m in messages) {
            if (isCan) {
                val p = m.payload
                if (p.isEmpty() || p.u(0) != responseMode) continue
                // Count byte is present on CAN; trust actual length if they disagree.
                var i = 2
                while (i + 1 < p.size) {
                    decode(p.u(i), p.u(i + 1))?.let { out += Dtc(it, kind, m.ecu) }
                    i += 2
                }
            } else {
                for (f in m.frames) {
                    if (f.isEmpty() || f.u(0) != responseMode) continue
                    var i = 1
                    while (i + 1 < f.size) {
                        decode(f.u(i), f.u(i + 1))?.let { out += Dtc(it, kind, m.ecu) }
                        i += 2
                    }
                }
            }
        }
        return out.toList()
    }
}
