package app.obdscanner.obd

import app.obdscanner.obd.elm.FrameParser
import app.obdscanner.obd.elm.ObdProtocol
import app.obdscanner.obd.elm.toHex
import org.junit.Assert.assertEquals
import org.junit.Test

class FrameParserTest {
    private val can = ObdProtocol.ISO_15765_4_CAN_11_500

    @Test fun canSingleFrameNoHeadersNoSpaces() {
        val m = FrameParser.parse(listOf("410C1AF8"), headersOn = false, protocol = can)
        assertEquals(1, m.size)
        assertEquals("41 0C 1A F8", m[0].payload.toHex())
    }

    @Test fun canMultiFrameNoHeaders() {
        val lines = listOf("014", "0: 49 02 01 31 44 34", "1: 47 50 30 30 52 35 35", "2: 42 31 32 33 34 35 36")
        val m = FrameParser.parse(lines, false, can)
        assertEquals(1, m.size)
        assertEquals(20, m[0].payload.size)
        assertEquals("49 02 01 31 44 34 47", m[0].payload.copyOf(7).toHex())
    }

    @Test fun canMultiFrameNoSpaces() {
        val lines = listOf("014", "0:490201314434", "1:47503030523535", "2:42313233343536")
        assertEquals(20, FrameParser.parse(lines, false, can)[0].payload.size)
    }

    @Test fun canHeadersSingleFrameTwoEcus() {
        val lines = listOf("7E8 06 41 00 BE 3E B8 11", "7E9 06 41 00 98 18 80 11")
        val m = FrameParser.parse(lines, true, can)
        assertEquals(listOf("7E8", "7E9"), m.map { it.ecu })
        assertEquals("41 00 BE 3E B8 11", m[0].payload.toHex())
    }

    @Test fun canHeadersMultiFrameReassembly() {
        val lines = listOf(
            "7E8 10 14 49 02 01 31 44 34",
            "7E8 21 47 50 30 30 52 35 35",
            "7E8 22 42 31 32 33 34 35 36",
        )
        val m = FrameParser.parse(lines, true, can)
        assertEquals(1, m.size)
        assertEquals(20, m[0].payload.size)
        assertEquals("1D4GP00R55B123456", String(m[0].payload.copyOfRange(3, 20).map { it.toInt().toChar() }.toCharArray()))
    }

    @Test fun canHeadersInterleavedEcus() {
        val lines = listOf(
            "7E8 10 0A 43 04 01 71 03 00",
            "7E9 04 43 01 07 00",
            "7E8 21 04 20 01 33 00 00 00",
        )
        val m = FrameParser.parse(lines, true, can)
        val ecm = m.first { it.ecu == "7E8" }
        assertEquals("43 04 01 71 03 00 04 20 01 33", ecm.payload.toHex())
        assertEquals("43 01 07 00", m.first { it.ecu == "7E9" }.payload.toHex())
    }

    @Test fun can29BitHeaders() {
        val m = FrameParser.parse(listOf("18DAF11003410D32"), true, ObdProtocol.ISO_15765_4_CAN_29_500)
        assertEquals("18DAF110", m[0].ecu)
        assertEquals("41 0D 32", m[0].payload.toHex())
    }

    @Test fun legacyWithHeadersStripsChecksum() {
        val m = FrameParser.parse(listOf("48 6B 10 41 0C 1A F8 C9"), true, ObdProtocol.ISO_9141_2)
        assertEquals("10", m[0].ecu)
        assertEquals("41 0C 1A F8", m[0].payload.toHex())
    }

    @Test fun legacyNoHeadersKeepsFrames() {
        val m = FrameParser.parse(listOf("43 01 33 00 00 00 00", "43 04 20 00 00 00 00"), false, ObdProtocol.J1850_VPW)
        assertEquals(2, m[0].frames.size)
    }

    @Test fun ignoresNonHexNoise() {
        val m = FrameParser.parse(listOf("410D32", "STOPPED"), false, can)
        assertEquals(1, m.size)
    }
}
