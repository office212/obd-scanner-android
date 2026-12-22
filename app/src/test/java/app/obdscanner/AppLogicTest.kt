package app.obdscanner

import app.obdscanner.data.db.StopEntity
import app.obdscanner.data.db.TripEntity
import app.obdscanner.data.export.CsvExporter
import app.obdscanner.session.ConnectionReport
import app.obdscanner.ui.terminal.isVehicleWrite
import app.obdscanner.ui.trips.FuelTotals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLogicTest {
    @Test fun terminalWriteDetection() {
        assertTrue(isVehicleWrite("04"))
        assertTrue(isVehicleWrite("2E F1 90 00"))
        assertTrue(isVehicleWrite("31 01 FF 00"))
        assertTrue(isVehicleWrite("14FFFFFF"))
        assertFalse(isVehicleWrite("0100"))
        assertFalse(isVehicleWrite("010C"))
        assertFalse(isVehicleWrite("03"))
        assertFalse(isVehicleWrite("0902"))
        assertFalse(isVehicleWrite("ATRV"))
        assertFalse(isVehicleWrite("ATSP0"))
    }

    private val trip = TripEntity(1, 1, 0, 600_000, 10.0, 0.8, 600_000, 2, 60_000, 0.02, 80.0, "ENGINE_OFF", 90, 1, 0, "MAF", 1.0, false)
    private val stop = StopEntity(1, 1, 700_000, 940_000, 0.05, null, null, "LONG_IDLE", false, 1.0)

    @Test fun vinIsMaskedInSharedReport() {
        val masked = ConnectionReport.maskVin("VIN 1SMXY2CA7RZ000042 found")
        assertEquals("VIN 1SMXY2CA7RZ****** found", masked)
        assertEquals("ELM327 v2.1", ConnectionReport.maskVin("ELM327 v2.1"))
    }

    @Test fun threeNumbers() {
        val t = FuelTotals.of(listOf(trip), listOf(stop))
        assertEquals(0.8, t.drivingFuelL, 1e-9)
        assertEquals(0.05, t.idleFuelL, 1e-9)
        assertEquals(0.85, t.totalFuelL, 1e-9)
        assertEquals(0.85, t.totalCost, 1e-9)
    }

    @Test fun csvHasTripsAndIdleStops() {
        val csv = CsvExporter.trips(listOf(trip), listOf(stop)).lines()
        assertTrue(csv[0].startsWith("type,start,end"))
        assertTrue(csv[1].startsWith("trip,"))
        assertTrue(csv[1].contains(",8.000,")) // 0.8 L / 10 km = 8 L/100km
        assertTrue(csv[2].startsWith("idle_stop,"))
        assertEquals(csv[0].split(",").size, csv[1].split(",").size)
        assertEquals(csv[0].split(",").size, csv[2].split(",").size)
        assertTrue(csv[0].endsWith(",data_gap_min"))
    }
}
