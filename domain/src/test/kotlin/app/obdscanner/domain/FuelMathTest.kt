package app.obdscanner.domain

import app.obdscanner.domain.fuel.EngineInputs
import app.obdscanner.domain.fuel.FillUp
import app.obdscanner.domain.fuel.FillUpAnalyzer
import app.obdscanner.domain.fuel.FuelMethod
import app.obdscanner.domain.fuel.FuelRateEstimator
import app.obdscanner.domain.fuel.FuelSpec
import app.obdscanner.domain.fuel.FuelType
import app.obdscanner.domain.units.Units
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FuelMathTest {
    private val est = FuelRateEstimator(FuelSpec(FuelType.GASOLINE, displacementL = 2.0))

    @Test fun mafMethod() {
        // 10 g/s air / 14.7 = 0.6803 g/s fuel -> *3600/740 = 3.309 L/h
        val r = est.estimate(EngineInputs(rpm = 2000.0, speedKmh = 60.0, mafGs = 10.0))
        assertEquals(FuelMethod.MAF, r.method)
        assertEquals(3.309, r.litersPerHour, 0.01)
    }

    @Test fun fuelTrimsAddFuel() {
        val base = est.estimate(EngineInputs(2000.0, 60.0, mafGs = 10.0)).litersPerHour
        val lean = est.estimate(EngineInputs(2000.0, 60.0, mafGs = 10.0, stftPct = 4.0, ltftPct = 6.0)).litersPerHour
        assertEquals(base * 1.10, lean, 0.001)
    }

    @Test fun decelFuelCutIsZero() {
        val r = est.estimate(EngineInputs(2000.0, 60.0, mafGs = 4.0, fuelSystemStatus = 4))
        assertEquals(0.0, r.litersPerHour, 0.0)
    }

    @Test fun engineOffIsZero() = assertEquals(0.0, est.estimate(EngineInputs(0.0, 0.0, mafGs = 0.0)).litersPerHour, 0.0)

    @Test fun fuelRatePidWins() {
        val r = est.estimate(EngineInputs(2000.0, 60.0, mafGs = 10.0, fuelRateLph = 2.0))
        assertEquals(FuelMethod.FUEL_RATE_PID, r.method)
        assertEquals(2.0, r.litersPerHour, 0.0)
    }

    @Test fun speedDensityFallback() {
        // 2.0 L, 2000 rpm, 50 kPa, 25 °C, VE .85: air = 16.67*0.85*2*50*28.97/(8.314*298.15) = 16.56 g/s
        val air = FuelRateEstimator.speedDensityAirGs(2000.0, 50.0, 25.0, 2.0, 0.85)
        assertEquals(16.56, air, 0.05)
        val r = est.estimate(EngineInputs(2000.0, 60.0, mapKpa = 50.0, intakeTempC = 25.0))
        assertEquals(FuelMethod.SPEED_DENSITY, r.method)
        assertEquals(air / 14.7 * 3600 / 740, r.litersPerHour, 0.01)
    }

    @Test fun calibrationFactorScales() {
        val cal = FuelRateEstimator(FuelSpec(calibrationFactor = 1.1)).estimate(EngineInputs(2000.0, 60.0, mafGs = 10.0))
        assertEquals(3.309 * 1.1, cal.litersPerHour, 0.01)
    }

    @Test fun dieselWithoutFuelRateIsHonestlyNone() {
        val d = FuelRateEstimator(FuelSpec(FuelType.DIESEL)).estimate(EngineInputs(2000.0, 60.0, mafGs = 20.0))
        assertEquals(FuelMethod.NONE, d.method)
    }

    @Test fun unitConversions() {
        assertEquals(23.52, Units.mpg(100.0, 10.0)!!, 0.01) // 10 L/100km = 23.5 mpg US
        assertEquals(10.0, Units.litersPer100Km(100.0, 10.0)!!, 0.0001)
        assertNull(Units.mpg(10.0, 0.0))
        assertEquals(3.785, Units.gallonsToLiters(1.0), 0.001)
        assertEquals(212.0, Units.cToF(100.0), 0.001)
    }

    private fun f(id: Long, day: Int, liters: Double, odo: Double, full: Boolean = true) =
        FillUp(id, day * 86_400_000L, liters, liters * 1.0, odo, full)

    @Test fun fillUpIntervalsFullToFull() {
        val ups = listOf(f(1, 0, 40.0, 10_000.0), f(2, 5, 20.0, 10_250.0, full = false), f(3, 9, 15.0, 10_500.0))
        val iv = FillUpAnalyzer.intervals(ups) { _, _ -> 30.0 }
        assertEquals(1, iv.size)
        assertEquals(500.0, iv[0].distanceKm, 0.0)
        assertEquals(35.0, iv[0].litersMeasured, 0.0)
        assertEquals(7.0, Units.litersPer100Km(iv[0].distanceKm, iv[0].litersMeasured)!!, 0.0001)
    }

    @Test fun calibrationSuggestion() {
        val ups = listOf(f(1, 0, 40.0, 10_000.0), f(2, 9, 35.0, 10_500.0))
        val iv = FillUpAnalyzer.intervals(ups) { _, _ -> 31.8 } // app estimated 10 % low
        val s = FillUpAnalyzer.suggest(iv, 1.0) { _, _ -> 500.0 }!!
        assertEquals(35.0 / 31.8, s.suggestedFactor, 0.001)
    }

    @Test fun noSuggestionWithPoorCoverage() {
        val ups = listOf(f(1, 0, 40.0, 10_000.0), f(2, 9, 35.0, 10_500.0))
        val iv = FillUpAnalyzer.intervals(ups) { _, _ -> 10.0 }
        assertNull(FillUpAnalyzer.suggest(iv, 1.0) { _, _ -> 100.0 })
    }

    @Test fun partialCoverageIsScaled() {
        val ups = listOf(f(1, 0, 40.0, 10_000.0), f(2, 9, 35.0, 10_500.0))
        // Tracked 400 of 500 km, estimated 28 L for those -> 35 L for all.
        val iv = FillUpAnalyzer.intervals(ups) { _, _ -> 28.0 }
        val s = FillUpAnalyzer.suggest(iv, 1.0) { _, _ -> 400.0 }!!
        assertEquals(1.0, s.suggestedFactor, 0.001)
    }
}
