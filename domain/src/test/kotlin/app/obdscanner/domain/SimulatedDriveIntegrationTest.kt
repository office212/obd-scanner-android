package app.obdscanner.domain

import app.obdscanner.domain.fuel.EngineInputs
import app.obdscanner.domain.fuel.FuelRateEstimator
import app.obdscanner.domain.fuel.FuelSpec
import app.obdscanner.domain.trip.DriveSample
import app.obdscanner.domain.trip.SegmentEvent
import app.obdscanner.domain.trip.StopKind
import app.obdscanner.domain.trip.TripSegmenter
import app.obdscanner.domain.units.Units
import app.obdscanner.obd.ObdClient
import app.obdscanner.obd.elm.Elm327Session
import app.obdscanner.obd.pid.Pid
import app.obdscanner.obd.sim.SimClock
import app.obdscanner.obd.sim.SimulatedCar
import app.obdscanner.obd.sim.SimulatedElmLink
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Drives the simulated car through its whole scenario via the real ELM327 session, parser, fuel estimator
 * and trip segmenter, with a fake wall clock (no real waiting).
 */
class SimulatedDriveIntegrationTest {

    @Test fun fullScenarioProducesTripsAndOneLongIdleStop() = runBlocking {
        var wall = 1_000_000L
        val clock = SimClock(1.0) { wall }
        val car = SimulatedCar(clock)
        val client = ObdClient(Elm327Session(SimulatedElmLink(car, latencyMs = 0), clock = clock::now, minGapMs = 0), clock::now)
        client.initialize()
        val est = FuelRateEstimator(FuelSpec(displacementL = 2.0))
        val seg = TripSegmenter()
        val events = mutableListOf<SegmentEvent>()
        var trueFuelL = 0.0

        // ~16 simulated minutes, 4 samples per second.
        repeat(16 * 60 * 4) {
            wall += 250
            val before = car.fuelLevelPct
            val rpm = client.readPid(Pid.RPM)?.value
            val speed = client.readPid(Pid.SPEED)?.value
            val maf = client.readPid(Pid.MAF)?.value
            val st = client.readPid(Pid.FUEL_SYSTEM_STATUS)?.raw?.get(0)
            val stft = client.readPid(Pid.STFT_B1)?.value
            val ltft = client.readPid(Pid.LTFT_B1)?.value
            trueFuelL += (before - car.fuelLevelPct) / 100.0 * SimulatedCar.TANK_L
            val running = rpm != null && rpm > 300
            val lph = est.estimate(EngineInputs(rpm, speed, mafGs = maf, stftPct = stft, ltftPct = ltft, fuelSystemStatus = st)).litersPerHour
            events += seg.onSample(DriveSample(clock.now(), speed ?: 0.0, running, if (running) lph else 0.0, car.lat, car.lon))
        }
        events += seg.finish()

        val trips = events.filterIsInstance<SegmentEvent.TripEnded>().map { it.trip }
        val stops = events.filterIsInstance<SegmentEvent.StopEnded>().map { it.stop }
        val longStops = stops.filter { it.kind == StopKind.LONG_IDLE }
        assertEquals("exactly the 4-minute work stop is idling", 1, longStops.size)
        assertEquals(240_000.0, longStops[0].durationMs.toDouble(), 6_000.0)
        assertTrue("trip before and after the work stop", trips.size >= 2)
        assertTrue("traffic lights stayed inside the first trip", trips[0].shortStopCount >= 4)

        val drivingL = trips.sumOf { it.drivingFuelL }
        val idleL = stops.sumOf { it.fuelL }
        val estimatedTotal = drivingL + idleL
        // The MAF method with trim correction should track the simulator's true fuel closely.
        assertEquals(trueFuelL, estimatedTotal, trueFuelL * 0.08)
        val km = trips.sumOf { it.distanceKm }
        val mpgDriving = Units.mpg(km, drivingL)!!
        val mpgTotal = Units.mpg(km, estimatedTotal)!!
        assertTrue("driving-only MPG ($mpgDriving) beats true total ($mpgTotal)", mpgDriving > mpgTotal * 1.05)
        assertTrue(trips[0].path.size > 10)
    }
}
