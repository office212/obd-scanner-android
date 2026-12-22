package app.obdscanner.obd

import app.obdscanner.obd.elm.ElmResponseClassifier
import app.obdscanner.obd.elm.ElmStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class ElmResponseClassifierTest {
    private fun c(cmd: String, raw: String, timedOut: Boolean = false) = ElmResponseClassifier.classify(cmd, raw, 10, timedOut)

    @Test fun okWithPrompt() {
        val r = c("010C", "41 0C 1A F8\r\r>")
        assertEquals(ElmStatus.OK, r.status)
        assertEquals(listOf("41 0C 1A F8"), r.lines)
    }

    @Test fun stripsEchoAndSearching() {
        val r = c("0100", "0100\rSEARCHING...\r41 00 BE 3E B8 11\r\r>")
        assertEquals(ElmStatus.OK, r.status)
        assertEquals(listOf("41 00 BE 3E B8 11"), r.lines)
    }

    @Test fun searchingOnSameLine() {
        val r = c("0100", "SEARCHING...41 00 BE 3E B8 11\r>")
        assertEquals(listOf("41 00 BE 3E B8 11"), r.lines)
    }

    @Test fun noData() = assertEquals(ElmStatus.NO_DATA, c("015E", "NO DATA\r\r>").status)

    @Test fun unableToConnect() = assertEquals(ElmStatus.UNABLE_TO_CONNECT, c("0100", "SEARCHING...\rUNABLE TO CONNECT\r\r>").status)

    @Test fun busInitError() = assertEquals(ElmStatus.BUS_INIT_ERROR, c("0100", "BUS INIT: ...ERROR\r\r>").status)

    @Test fun busInitOkIsDropped() {
        val r = c("0100", "BUS INIT: ...OK\r41 00 BE 1F B8 10\r>")
        assertEquals(ElmStatus.OK, r.status)
        assertEquals(listOf("41 00 BE 1F B8 10"), r.lines)
    }

    @Test fun unknownCommand() = assertEquals(ElmStatus.UNKNOWN_COMMAND, c("ATXX", "?\r\r>").status)

    @Test fun canError() = assertEquals(ElmStatus.CAN_ERROR, c("0100", "CAN ERROR\r\r>").status)

    @Test fun stopped() = assertEquals(ElmStatus.STOPPED, c("010C", "STOPPED\r\r>").status)

    @Test fun errCode() = assertEquals(ElmStatus.ADAPTER_ERROR, c("010C", "ERR94\r>").status)

    @Test fun timeout() = assertEquals(ElmStatus.TIMEOUT, c("010C", "41 0C", timedOut = true).status)

    @Test fun noDataFromOneEcuButDataFromAnother() {
        val r = c("0100", "41 00 BE 3E B8 11\rNO DATA\r>")
        assertEquals(ElmStatus.OK, r.status)
        assertEquals(1, r.lines.size)
    }

    @Test fun resetVersion() {
        val r = c("ATZ", "ATZ\r\r\rELM327 v2.1\r\r>")
        assertEquals(listOf("ELM327 v2.1"), r.lines)
    }

    @Test fun crlfLineEndings() {
        val r = c("ATI", "ELM327 v1.5\r\n\r\n>")
        assertEquals(listOf("ELM327 v1.5"), r.lines)
    }
}
