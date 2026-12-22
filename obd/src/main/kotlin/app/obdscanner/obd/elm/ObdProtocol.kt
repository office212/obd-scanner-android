package app.obdscanner.obd.elm

/** ELM327 protocol numbers as reported by ATDPN. */
enum class ObdProtocol(val code: Char, val label: String, val isCan: Boolean, val canHeaderHexLength: Int) {
    AUTO('0', "Automatic", false, 0),
    J1850_PWM('1', "SAE J1850 PWM (41.6 kbaud)", false, 0),
    J1850_VPW('2', "SAE J1850 VPW (10.4 kbaud)", false, 0),
    ISO_9141_2('3', "ISO 9141-2 (5 baud init)", false, 0),
    ISO_14230_4_KWP_5BAUD('4', "ISO 14230-4 KWP (5 baud init)", false, 0),
    ISO_14230_4_KWP_FAST('5', "ISO 14230-4 KWP (fast init)", false, 0),
    ISO_15765_4_CAN_11_500('6', "ISO 15765-4 CAN (11 bit, 500 kbaud)", true, 3),
    ISO_15765_4_CAN_29_500('7', "ISO 15765-4 CAN (29 bit, 500 kbaud)", true, 8),
    ISO_15765_4_CAN_11_250('8', "ISO 15765-4 CAN (11 bit, 250 kbaud)", true, 3),
    ISO_15765_4_CAN_29_250('9', "ISO 15765-4 CAN (29 bit, 250 kbaud)", true, 8),
    SAE_J1939('A', "SAE J1939 CAN (29 bit, 250 kbaud)", true, 8),
    USER1_CAN('B', "User1 CAN (11 bit, 125 kbaud)", true, 3),
    USER2_CAN('C', "User2 CAN (11 bit, 50 kbaud)", true, 3),
    ;

    companion object {
        /** Parses ATDPN output such as "A6", "6" or "A7". Returns null when unknown. */
        fun fromDpn(text: String): ObdProtocol? {
            val t = text.trim().uppercase().removePrefix("A")
            if (t.isEmpty()) return null
            return entries.firstOrNull { it.code == t.last() && it != AUTO } ?: if (t.last() == '0') AUTO else null
        }
    }
}
