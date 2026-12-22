package app.obdscanner.obd

import app.obdscanner.obd.dtc.DtcDecoder
import app.obdscanner.obd.dtc.DtcKind
import app.obdscanner.obd.elm.CommandLog
import app.obdscanner.obd.elm.Elm327Session
import app.obdscanner.obd.elm.FrameParser
import app.obdscanner.obd.elm.ObdProtocol
import app.obdscanner.obd.link.ElmLink
import app.obdscanner.obd.pid.Pid
import app.obdscanner.obd.pid.PidDecoder
import app.obdscanner.obd.readiness.Monitor
import app.obdscanner.obd.readiness.ReadinessDecoder
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Answers from a car where two ECUs reply to the same request (CAN 11-bit 500k, headers off). */
class MultiEcuTest {
    private val can = ObdProtocol.ISO_15765_4_CAN_11_500

    // >> 0101   << 410100040000\r41010007E500
    private val readinessLines = listOf("410100040000", "41010007E500")

    @Test fun readinessFromTwoEcusIsMergedNotFirstFrame() {
        val messages = FrameParser.parse(readinessLines, headersOn = false, protocol = can)
        assertEquals(2, messages.size)

        // The bug: taking the first answer shows almost no monitors.
        val firstOnly = ReadinessDecoder.decode(PidDecoder.dataBytes(messages, 0x01, 4)!!)
        assertEquals(1, firstOnly.supported.size)

        val merged = ReadinessDecoder.merge(PidDecoder.allDataBytes(messages, 0x01, 4))!!
        assertFalse(merged.milOn)
        assertEquals(0, merged.storedDtcCount)
        assertFalse(merged.compressionIgnition)
        val supported = merged.supported.map { it.monitor }.toSet()
        assertEquals(
            setOf(
                Monitor.MISFIRE, Monitor.FUEL_SYSTEM, Monitor.COMPONENTS,
                Monitor.CATALYST, Monitor.EVAP, Monitor.O2_SENSOR, Monitor.O2_HEATER, Monitor.EGR_VVT,
            ),
            supported,
        )
        assertTrue("D=00: everything complete", merged.incomplete.isEmpty())
    }

    @Test fun mergeKeepsAMonitorIncompleteIfAnyEcuSaysSo() {
        // Same as above but the engine ECU reports EVAP incomplete (D=04).
        val merged = ReadinessDecoder.merge(listOf(intArrayOf(0x00, 0x04, 0x00, 0x00), intArrayOf(0x00, 0x07, 0xE5, 0x04)))!!
        assertEquals(listOf(Monitor.EVAP), merged.incomplete.map { it.monitor })
        val mil = ReadinessDecoder.merge(listOf(intArrayOf(0x81, 0x04, 0x00, 0x00), intArrayOf(0x02, 0x07, 0xE5, 0x00)))!!
        assertTrue(mil.milOn)
        assertEquals(3, mil.storedDtcCount)
    }

    @Test fun thisDriveCycle0141() {
        // << 41410027E5E5
        val messages = FrameParser.parse(listOf("41410027E5E5"), false, can)
        val r = ReadinessDecoder.merge(PidDecoder.allDataBytes(messages, 0x41, 4))!!
        assertEquals(
            setOf(Monitor.CATALYST, Monitor.EVAP, Monitor.O2_SENSOR, Monitor.O2_HEATER, Monitor.EGR_VVT),
            r.supported.filterNot { it.monitor.continuous }.map { it.monitor }.toSet(),
        )
        assertTrue(r.supported.filterNot { it.monitor.continuous }.all { !it.complete })
    }

    @Test fun supportedPidsFromTwoEcusAreOred() {
        // 0100 returned 4100BE3EA813 and 410080000001
        val messages = FrameParser.parse(listOf("4100BE3EA813", "410080000001"), false, can)
        val s = PidDecoder.supportedFromBitmap(messages, 0x00)
        val expected = listOf(0x01, 0x03, 0x04, 0x05, 0x06, 0x07, 0x0B, 0x0C, 0x0D, 0x0E, 0x0F, 0x11, 0x13, 0x15, 0x1C, 0x1F, 0x20)
        assertEquals(expected.toSet(), s)
        assertFalse("no MAF on this car", Pid.MAF.code in s)
    }

    @Test fun troubleCodesFromTwoEcus() {
        val messages = FrameParser.parse(listOf("7E9 02 43 00", "7E8 04 43 01 01 71"), headersOn = true, protocol = can)
        val codes = DtcDecoder.decode(messages, DtcKind.STORED, isCan = true)
        assertEquals(listOf("P0171"), codes.map { it.code })
        assertEquals("7E8", codes.single().ecu)
    }

    @Test fun staleFrameForAnotherPidIsNeverUsed() {
        // 01111 was once answered with 410B1F (the previous request's answer).
        val messages = FrameParser.parse(listOf("410B1F"), false, can)
        assertNull(PidDecoder.decode(messages, Pid.THROTTLE, 0))
        assertTrue(PidDecoder.hasAnswerForOtherPid(messages, Pid.THROTTLE.code))
        assertFalse(PidDecoder.hasAnswerForOtherPid(FrameParser.parse(listOf("41113A"), false, can), Pid.THROTTLE.code))
    }

    /** A link that replays scripted adapter output per command, in order. */
    private class ScriptedLink(private val script: Map<String, ArrayDeque<String>>) : ElmLink {
        override val description = "scripted"
        override val isSimulated = true
        private val out = Channel<ByteArray>(Channel.UNLIMITED)
        override suspend fun write(data: ByteArray) {
            val cmd = String(data).trim()
            out.trySend((script[cmd]?.removeFirstOrNull() ?: "NO DATA\r\r>").toByteArray())
        }
        override suspend fun read(timeoutMs: Long): ByteArray = withTimeoutOrNull(timeoutMs) { out.receive() } ?: ByteArray(0)
        override suspend fun drain() { while (out.tryReceive().isSuccess) Unit }
        override fun close() {}
    }

    @Test fun clientDiscardsStaleAnswerAndAsksAgain() = runBlocking {
        val link = ScriptedLink(mapOf("0111" to ArrayDeque(listOf("410B1F\r\r>", "41113A\r\r>"))))
        val client = ObdClient(Elm327Session(link, CommandLog(), minGapMs = 0))
        val v = client.readPid(Pid.THROTTLE)!!
        assertEquals(0x3A * 100.0 / 255, v.value, 0.001)
        assertEquals(1, client.staleAnswers)
    }

    @Test fun clientReturnsNothingRatherThanAWrongValue() = runBlocking {
        val link = ScriptedLink(mapOf("0111" to ArrayDeque(listOf("410B1F\r\r>", "410C1AF8\r\r>"))))
        val client = ObdClient(Elm327Session(link, CommandLog(), minGapMs = 0))
        assertNull(client.readPid(Pid.THROTTLE))
        assertEquals(2, client.staleAnswers)
    }
}
