package app.obdscanner.obd.dtc

import app.obdscanner.obd.elm.EcuMessage
import app.obdscanner.obd.elm.u

/** Mode 09 PID 02 (VIN). */
object VinDecoder {
    private val vinChars = Regex("^[A-HJ-NPR-Z0-9]{17}$")

    fun decode(messages: List<EcuMessage>, isCan: Boolean): String? {
        for (m in messages) {
            val bytes = mutableListOf<Int>()
            if (isCan) {
                val p = m.payload
                if (p.size < 3 || p.u(0) != 0x49 || p.u(1) != 0x02) continue
                // CAN: 49 02 <count=01> then 17 ASCII bytes.
                for (i in 3 until p.size) bytes += p.u(i)
            } else {
                // Legacy: 5 frames "49 02 <seq> b1 b2 b3 b4", first frame padded with zeros.
                val frames = m.frames.filter { it.size >= 3 && it.u(0) == 0x49 && it.u(1) == 0x02 }.sortedBy { it.u(2) }
                for (f in frames) for (i in 3 until f.size) bytes += f.u(i)
            }
            val text = bytes.filter { it in 0x20..0x7E }.map { it.toChar() }.joinToString("").trim()
            val candidate = text.takeLast(17).uppercase()
            if (vinChars.matches(candidate)) return candidate
        }
        return null
    }

    /** Standard VIN check digit (position 9). North American VINs must pass; others may not use it. */
    fun checkDigitValid(vin: String): Boolean {
        if (vin.length != 17) return false
        val weights = intArrayOf(8, 7, 6, 5, 4, 3, 2, 10, 0, 9, 8, 7, 6, 5, 4, 3, 2)
        fun value(c: Char): Int = when (c) {
            in '0'..'9' -> c - '0'
            'A', 'J' -> 1; 'B', 'K', 'S' -> 2; 'C', 'L', 'T' -> 3; 'D', 'M', 'U' -> 4
            'E', 'N', 'V' -> 5; 'F', 'W' -> 6; 'G', 'P', 'X' -> 7; 'H', 'Y' -> 8; 'R', 'Z' -> 9
            else -> -1
        }
        var sum = 0
        for (i in 0 until 17) {
            val v = value(vin[i]); if (v < 0) return false
            sum += v * weights[i]
        }
        val check = sum % 11
        val expected = if (check == 10) 'X' else '0' + check
        return vin[8] == expected
    }

    /** Model year from VIN position 10 (30-year cycle; assumes the most recent cycle not in the future). */
    fun modelYear(vin: String, currentYear: Int): Int? {
        if (vin.length != 17) return null
        val codes = "ABCDEFGHJKLMNPRSTVWXY123456789"
        val idx = codes.indexOf(vin[9])
        if (idx < 0) return null
        var year = 1980 + idx
        while (year + 30 <= currentYear + 1) year += 30
        return year
    }
}
