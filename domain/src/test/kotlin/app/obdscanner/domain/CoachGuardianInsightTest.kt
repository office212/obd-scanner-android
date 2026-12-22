package app.obdscanner.domain

import app.obdscanner.domain.eco.CoachSample
import app.obdscanner.domain.eco.ColdEngineAdvice
import app.obdscanner.domain.eco.ColdEngineAdvisor
import app.obdscanner.domain.eco.ConsumptionLevel
import app.obdscanner.domain.eco.EcoCoach
import app.obdscanner.domain.eco.HarshKind
import app.obdscanner.domain.guardian.AlertType
import app.obdscanner.domain.guardian.EngineGuardian
import app.obdscanner.domain.guardian.GuardianInputs
import app.obdscanner.domain.insight.FuelThiefDetector
import app.obdscanner.domain.insight.InsightSample
import app.obdscanner.domain.insight.ObservationType
import app.obdscanner.domain.odometer.Odometer
import app.obdscanner.domain.odometer.OdometerCalibration
import app.obdscanner.domain.perf.AccelerationTimer
import app.obdscanner.domain.perf.PowerEstimator
import app.obdscanner.domain.readiness.EmissionsAdvisor
import app.obdscanner.domain.readiness.InspectionOutlook
import app.obdscanner.obd.readiness.ReadinessDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class CoachGuardianInsightTest {

    private fun cs(t: Long, v: Double, rpm: Double = 2000.0) = CoachSample(t, v, rpm, 20.0, 5.0, false)

    @Test fun harshBrakingDetected() {
        val coach = EcoCoach()
        var event: HarshKind? = null
        var v = 60.0
        for (i in 0..20) {
            val t = i * 250L
            if (i > 4) v = (v - 5.0 * 3.6 * 0.25).coerceAtLeast(0.0) // 5 m/s²
            coach.onSample(cs(t, v))?.let { event = it.kind }
        }
        assertEquals(HarshKind.BRAKING, event)
        assertEquals(1, coach.score().harshBrakings)
    }

    @Test fun gentleDrivingNoEvents() {
        val coach = EcoCoach()
        var v = 0.0
        var count = 0
        for (i in 0..200) {
            v += 1.5 * 3.6 * 0.25 // 1.5 m/s²
            if (coach.onSample(cs(i * 250L, v.coerceAtMost(90.0))) != null) count++
        }
        assertEquals(0, count)
        assertEquals(100, coach.score().score)
    }

    @Test fun consumptionLevels() {
        assertEquals(ConsumptionLevel.IDLING, EcoCoach.level(CoachSample(0, 0.0, 800.0, 0.0, 0.8, false), 7.0))
        assertEquals(ConsumptionLevel.COASTING_FUEL_CUT, EcoCoach.level(CoachSample(0, 50.0, 1500.0, 0.0, 0.0, true), 7.0))
        assertEquals(ConsumptionLevel.HEAVY, EcoCoach.level(CoachSample(0, 50.0, 3500.0, 80.0, 10.0, false), 7.0))
        assertEquals(ConsumptionLevel.ECO, EcoCoach.level(CoachSample(0, 80.0, 1800.0, 10.0, 3.5, false), 7.0))
    }

    @Test fun coldEngineGuidance() {
        val a = ColdEngineAdvisor()
        assertNull(a.evaluate(0, 15.0, 1100.0, 0.0, 3.0))
        assertEquals(ColdEngineAdvice.READY_FOR_GENTLE_DRIVING, a.evaluate(25_000, 18.0, 1100.0, 0.0, 3.0))
        assertEquals(ColdEngineAdvice.GO_EASY_STILL_COLD, a.evaluate(40_000, 30.0, 3500.0, 40.0, 70.0))
        assertEquals(ColdEngineAdvice.NOW_WARM, a.evaluate(600_000, 80.0, 2000.0, 50.0, 20.0))
        assertNull(a.evaluate(601_000, 81.0, 2000.0, 50.0, 20.0))
    }

    @Test fun guardianCoolantNeedsPersistence() {
        val g = EngineGuardian()
        fun at(t: Long, c: Double) = g.evaluate(GuardianInputs(t, true, c, 14.1, 50.0, 50.0, 8.0))
        assertTrue(at(0, 110.0).isEmpty())
        assertTrue(at(10_000, 110.0).isEmpty())
        assertEquals(AlertType.COOLANT_HOT, at(21_000, 110.0).single().type)
        assertTrue(at(22_000, 100.0).isEmpty())
    }

    @Test fun guardianLowFuelWithRange() {
        val g = EngineGuardian()
        g.evaluate(GuardianInputs(0, true, 90.0, 14.1, 8.0, 50.0, 8.0))
        val a = g.evaluate(GuardianInputs(31_000, true, 90.0, 14.1, 8.0, 50.0, 8.0)).single()
        assertEquals(AlertType.FUEL_LOW, a.type)
        assertEquals(50.0, a.rangeKm!!, 0.1) // 4 L at 8 L/100 km
    }

    @Test fun guardianNotChargingIgnoresCranking() {
        val g = EngineGuardian()
        assertTrue(g.evaluate(GuardianInputs(0, true, 50.0, 11.5, null, null, null)).isEmpty())
        assertTrue(g.evaluate(GuardianInputs(20_000, true, 50.0, 12.3, null, null, null)).isEmpty())
        assertTrue(g.evaluate(GuardianInputs(40_000, true, 50.0, 12.3, null, null, null)).isEmpty())
        val list = g.evaluate(GuardianInputs(101_000, true, 50.0, 12.3, null, null, null))
        assertEquals(AlertType.NOT_CHARGING, list.single().type)
    }

    @Test fun fuelThiefLeanTrims() {
        val d = FuelThiefDetector()
        for (i in 0..600) { // 5 min idle then 5 min cruise, 1 Hz... use 1 s steps
            val t = i * 1000L
            val speed = if (i < 120) 0.0 else 80.0
            d.onSample(InsightSample(t, true, speed, 90.0, 3.0, 11.0, 2))
        }
        val obs = d.observations(600_000)
        assertEquals(ObservationType.FUEL_TRIM_LEAN, obs.single().type)
        assertEquals(14.0, obs.single().evidence["idle_trim_pct"]!!, 0.01)
        // +14 % is a little above normal: a calm hint, not an alarm.
        assertEquals(app.obdscanner.domain.insight.Confidence.LOW, obs.single().confidence)
    }

    private fun trims(idleTotal: Double, cruiseTotal: Double): List<app.obdscanner.domain.insight.Observation> {
        val d = FuelThiefDetector()
        for (i in 0..600) {
            val idle = i < 120
            d.onSample(InsightSample(i * 1000L, true, if (idle) 0.0 else 80.0, 90.0, 0.0, if (idle) idleTotal else cruiseTotal, 2))
        }
        return d.observations(0)
    }

    @Test fun moderateLongTermTrimIsAMildHint() {
        // Long-term trim about +11 %.
        val o = trims(11.0, 11.0).single()
        assertEquals(ObservationType.FUEL_TRIM_LEAN, o.type)
        assertEquals(app.obdscanner.domain.insight.Confidence.LOW, o.confidence)
    }

    @Test fun clearlyLeanEverywhereIsWorthChecking() {
        assertEquals(app.obdscanner.domain.insight.Confidence.MEDIUM, trims(17.0, 16.0).single().confidence)
        assertEquals(app.obdscanner.domain.insight.Confidence.MEDIUM, trims(22.0, 8.0).single { it.type == ObservationType.FUEL_TRIM_LEAN }.confidence)
        assertTrue(trims(8.0, 9.0).isEmpty())
    }

    @Test fun fuelThiefLeanAtIdleOnly() {
        val d = FuelThiefDetector()
        for (i in 0..600) {
            val idle = i < 120
            d.onSample(InsightSample(i * 1000L, true, if (idle) 0.0 else 80.0, 90.0, 0.0, if (idle) 14.0 else 2.0, 2))
        }
        assertEquals(ObservationType.FUEL_TRIM_LEAN_AT_IDLE, d.observations(0).single().type)
    }

    @Test fun thermostatAndColdEngine() {
        val d = FuelThiefDetector()
        // Warm up to 88, then 6 min highway where coolant sags to 74.
        for (i in 0..1500) {
            val t = i * 1000L
            val coolant = when {
                i < 600 -> 20 + i * 0.113
                else -> (88 - (i - 600) * 0.05).coerceAtLeast(74.0)
            }
            d.onSample(InsightSample(t, true, if (i < 600) 40.0 else 100.0, coolant, 0.0, 0.0, 2))
        }
        assertTrue(d.observations(0).any { it.type == ObservationType.THERMOSTAT_MAY_STAY_OPEN })

        val cold = FuelThiefDetector()
        for (i in 0..1500) cold.onSample(InsightSample(i * 1000L, true, 60.0, 65.0, 0.0, 0.0, 2))
        assertTrue(cold.observations(0).any { it.type == ObservationType.NOT_REACHING_OPERATING_TEMP })
    }

    @Test fun lazyO2() {
        val healthy = FuelThiefDetector()
        val lazy = FuelThiefDetector()
        repeat(3) { b ->
            healthy.onO2Burst((0 until 40).map { i -> (b * 10_000L + i * 50L) to 0.45 + 0.4 * sin(i * 50 / 1000.0 * 2 * Math.PI * 1.2) })
            lazy.onO2Burst((0 until 40).map { i -> (b * 10_000L + i * 50L) to 0.5 + 0.1 * sin(i * 50 / 1000.0 * 2 * Math.PI * 0.2) })
        }
        assertTrue(healthy.observations(0).none { it.type == ObservationType.LAZY_O2_SENSOR })
        assertTrue(lazy.observations(0).any { it.type == ObservationType.LAZY_O2_SENSOR })
    }

    @Test fun nyReadinessRules() {
        val oneIncomplete = ReadinessDecoder.decode(intArrayOf(0x00, 0x07, 0x65, 0x04))
        val twoIncomplete = ReadinessDecoder.decode(intArrayOf(0x00, 0x07, 0x65, 0x24))
        val milOn = ReadinessDecoder.decode(intArrayOf(0x81, 0x07, 0x65, 0x00))
        assertEquals(InspectionOutlook.LIKELY_READY, EmissionsAdvisor.newYork(oneIncomplete, 2012).outlook)
        assertEquals(InspectionOutlook.NOT_READY, EmissionsAdvisor.newYork(twoIncomplete, 2012).outlook)
        assertEquals(InspectionOutlook.LIKELY_READY, EmissionsAdvisor.newYork(twoIncomplete, 1999).outlook)
        assertEquals(InspectionOutlook.MIL_ON, EmissionsAdvisor.newYork(milOn, 2012).outlook)
        assertTrue(EmissionsAdvisor.newYork(oneIncomplete, null).modelYearAssumed)
    }

    @Test fun zeroToSixty() {
        val t = AccelerationTimer()
        t.onSpeed(0, 0.0)
        t.onSpeed(500, 0.0)
        var time = 500L
        var v = 0.0
        while (t.state != AccelerationTimer.State.DONE && time < 30_000) {
            time += 250; v += 3.6 * 3.0 * 0.25 // 3 m/s²
            t.onSpeed(time, v)
        }
        // 26.82 m/s / 3 = 8.94 s (± half a sample at the start)
        assertEquals(8.94, t.resultS!!, 0.3)
    }

    @Test fun powerEstimate() {
        val p = PowerEstimator(1500.0)
        p.onSpeed(0, 50.0)
        val hp = p.onSpeed(1000, 50.0 + 3.6 * 3.0)!! // 3 m/s² around 15.4 m/s
        assertTrue(hp in 90.0..110.0) // ≈ 98.6 hp
        assertNotNull(p.peakHp)
    }

    @Test fun odometer() {
        val cal = OdometerCalibration(dashKm = 50_000.0, counterKmAtCalibration = 120.0, timeMs = 0)
        assertEquals(50_380.0, Odometer.currentKm(cal, 500.0)!!, 0.0)
        assertEquals(0.98, Odometer.accuracy(cal, 50_500.0, 610.0)!!, 0.001)
        assertNull(Odometer.currentKm(null, 10.0))
    }
}
