package app.obdscanner.obd

import app.obdscanner.obd.dtc.DtcDecoder
import app.obdscanner.obd.dtc.DtcKind
import app.obdscanner.obd.dtc.Dtc
import app.obdscanner.obd.dtc.VinDecoder
import app.obdscanner.obd.elm.FrameParser
import app.obdscanner.obd.elm.ObdProtocol
import app.obdscanner.obd.pid.Pid
import app.obdscanner.obd.pid.PidDecoder
import app.obdscanner.obd.readiness.Monitor
import app.obdscanner.obd.readiness.ReadinessDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DecoderTest {
    private val can = ObdProtocol.ISO_15765_4_CAN_11_500
    private fun msgs(vararg lines: String, headers: Boolean = false, p: ObdProtocol = can) = FrameParser.parse(lines.toList(), headers, p)

    @Test fun rpm() = assertEquals(1726.0, PidDecoder.decode(msgs("410C1AF8"), Pid.RPM, 0)!!.value, 0.001)
    @Test fun speed() = assertEquals(50.0, PidDecoder.decode(msgs("410D32"), Pid.SPEED, 0)!!.value, 0.001)
    @Test fun coolant() = assertEquals(90.0, PidDecoder.decode(msgs("410582"), Pid.COOLANT_TEMP, 0)!!.value, 0.001)
    @Test fun maf() = assertEquals(26.82, PidDecoder.decode(msgs("41100A7A"), Pid.MAF, 0)!!.value, 0.001)
    @Test fun trimNegative() = assertEquals(-6.25, PidDecoder.decode(msgs("410678"), Pid.STFT_B1, 0)!!.value, 0.001)
    @Test fun trimPositive() = assertEquals(10.9375, PidDecoder.decode(msgs("41078E"), Pid.LTFT_B1, 0)!!.value, 0.001)
    @Test fun throttle() = assertEquals(100.0, PidDecoder.decode(msgs("4111FF"), Pid.THROTTLE, 0)!!.value, 0.001)
    @Test fun fuelRate() = assertEquals(2.5, PidDecoder.decode(msgs("415E0032"), Pid.ENGINE_FUEL_RATE, 0)!!.value, 0.001)
    @Test fun moduleVoltage() = assertEquals(14.2, PidDecoder.decode(msgs("41423778"), Pid.CONTROL_MODULE_VOLTAGE, 0)!!.value, 0.001)
    @Test fun wrongPidReturnsNull() = assertNull(PidDecoder.decode(msgs("410D32"), Pid.RPM, 0))
    @Test fun truncatedReturnsNull() = assertNull(PidDecoder.decode(msgs("410C1A"), Pid.RPM, 0))

    @Test fun freezeFrameMode02() =
        assertEquals(2210.0, PidDecoder.decode(msgs("420C002288"), Pid.RPM, 0, mode = 0x02)!!.value, 0.001)

    @Test fun supportedBitmap() {
        val s = PidDecoder.supportedFromBitmap(msgs("4100BE3EB811"), 0x00)
        // BE = 1011 1110 -> 01,03,04,05,06,07
        assertTrue(s.containsAll(listOf(0x01, 0x03, 0x04, 0x05, 0x06, 0x07)))
        assertFalse(0x02 in s)
        assertTrue(0x20 in s) // last bit of 11 -> PID 0x20
    }

    @Test fun supportedBitmapOrsEcus() {
        val s = PidDecoder.supportedFromBitmap(msgs("7E8064100800000 00".replace(" ", ""), "7E906410040000000", headers = true), 0x00)
        assertTrue(0x01 in s && 0x02 in s)
    }

    @Test fun dtcBytes() {
        assertEquals("P0133", DtcDecoder.decode(0x01, 0x33))
        assertEquals("C0123", DtcDecoder.decode(0x41, 0x23))
        assertEquals("B1234", DtcDecoder.decode(0x92, 0x34))
        assertEquals("U0100", DtcDecoder.decode(0xC1, 0x00))
        assertEquals("P2096", DtcDecoder.decode(0x20, 0x96))
        assertNull(DtcDecoder.decode(0, 0))
    }

    @Test fun dtcCanWithCount() {
        val codes = DtcDecoder.decode(msgs("43020171 0420".replace(" ", "")), DtcKind.STORED, isCan = true)
        assertEquals(listOf("P0171", "P0420"), codes.map { it.code })
    }

    @Test fun dtcCanZeroCodes() = assertTrue(DtcDecoder.decode(msgs("4300"), DtcKind.STORED, true).isEmpty())

    @Test fun dtcCanMultiFrame() {
        val m = msgs("00A", "0:43040171030004", "1:20013300")
        val codes = DtcDecoder.decode(m, DtcKind.STORED, true)
        assertEquals(listOf("P0171", "P0300", "P0420", "P0133"), codes.map { it.code })
    }

    @Test fun dtcLegacyNoCountPadded() {
        val m = msgs("43 01 33 00 00 00 00", "43 04 20 03 00 01 71", p = ObdProtocol.ISO_9141_2)
        val codes = DtcDecoder.decode(m, DtcKind.STORED, false)
        assertEquals(listOf("P0133", "P0420", "P0300", "P0171"), codes.map { it.code })
    }

    @Test fun dtcPendingMode07() {
        val codes = DtcDecoder.decode(msgs("47010442"), DtcKind.PENDING, true)
        assertEquals("P0442", codes.single().code)
        assertEquals(DtcKind.PENDING, codes.single().kind)
    }

    @Test fun genericVsManufacturer() {
        assertTrue(Dtc("P0171", DtcKind.STORED, "").isGeneric)
        assertTrue(Dtc("P2096", DtcKind.STORED, "").isGeneric)
        assertFalse(Dtc("P1456", DtcKind.STORED, "").isGeneric)
        assertFalse(Dtc("B1234", DtcKind.STORED, "").isGeneric)
        assertTrue(Dtc("U0100", DtcKind.STORED, "").isGeneric)
    }

    @Test fun readinessSpark() {
        // A: MIL on, 1 code. B: 07 (misfire/fuel/comp available, complete). C: 65 available. D: 04 EVAP incomplete.
        val r = ReadinessDecoder.decode(intArrayOf(0x81, 0x07, 0x65, 0x04))
        assertTrue(r.milOn)
        assertEquals(1, r.storedDtcCount)
        assertFalse(r.compressionIgnition)
        assertEquals(listOf(Monitor.EVAP), r.incomplete.map { it.monitor })
        assertEquals(7, r.supported.size)
    }

    @Test fun readinessDiesel() {
        val r = ReadinessDecoder.decode(intArrayOf(0x00, 0x0F, 0xC1, 0x40))
        assertTrue(r.compressionIgnition)
        assertTrue(r.supported.any { it.monitor == Monitor.PM_FILTER })
        assertEquals(listOf(Monitor.PM_FILTER), r.incomplete.map { it.monitor })
    }

    @Test fun vinCan() {
        val m = msgs("014", "0: 49 02 01 31 44 34", "1: 47 50 30 30 52 35 35", "2: 42 31 32 33 34 35 36")
        assertEquals("1D4GP00R55B123456", VinDecoder.decode(m, true))
    }

    @Test fun vinLegacy() {
        val m = msgs(
            "49 02 01 00 00 00 31", "49 02 02 44 34 47 50", "49 02 03 30 30 52 35",
            "49 02 04 35 42 31 32", "49 02 05 33 34 35 36", p = ObdProtocol.J1850_PWM,
        )
        assertEquals("1D4GP00R55B123456", VinDecoder.decode(m, false))
    }

    @Test fun vinCheckDigit() {
        assertTrue(VinDecoder.checkDigitValid("1HGBH41JXMN109186"))
        assertFalse(VinDecoder.checkDigitValid("1HGBH41J1MN109186"))
        assertEquals(2021, VinDecoder.modelYear("1HGBH41JXMN109186", 2026))
    }
}
