package app.obdscanner.domain

import app.obdscanner.domain.trip.DriveSample
import app.obdscanner.domain.trip.SegmentEvent
import app.obdscanner.domain.trip.SegmenterConfig
import app.obdscanner.domain.trip.StopKind
import app.obdscanner.domain.trip.TripEndReason
import app.obdscanner.domain.trip.TripSegmenter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TripSegmenterTest {
    private val idleLph = 0.8
    private val driveLph = 6.0

    /** Builds 1 Hz samples from (seconds, speed, engineOn) segments. */
    private class Script {
        val samples = mutableListOf<DriveSample>()
        var t = 0L
        fun run(seconds: Int, speed: Double, lph: Double, engine: Boolean = true) {
            repeat(seconds) {
                samples += DriveSample(t, speed, engine, if (engine) lph else 0.0)
                t += 1000
            }
        }
    }

    private fun feed(seg: TripSegmenter, samples: List<DriveSample>): List<SegmentEvent> =
        samples.flatMap { seg.onSample(it) } + seg.finish()

    @Test fun trafficLightIsPartOfDriving() {
        val s = Script().apply {
            run(60, 50.0, driveLph); run(45, 0.0, idleLph); run(60, 50.0, driveLph); run(3, 0.0, 0.0, engine = false)
        }
        val events = feed(TripSegmenter(), s.samples)
        val trips = events.filterIsInstance<SegmentEvent.TripEnded>().map { it.trip }
        assertEquals(1, trips.size)
        val trip = trips.single()
        assertEquals(1, trip.shortStopCount)
        assertEquals(45_000.0, trip.shortStopMs.toDouble(), 2000.0)
        // Driving fuel includes the light: ~120 s at 6 L/h + 45 s at 0.8 L/h.
        assertEquals(120 * 6.0 / 3600 + 45 * 0.8 / 3600, trip.drivingFuelL, 0.01)
        assertEquals(TripEndReason.ENGINE_OFF, trip.endReason)
        assertTrue(events.filterIsInstance<SegmentEvent.StopEnded>().isEmpty())
    }

    @Test fun longStopIsReclassifiedRetroactivelyAndSplitsTrips() {
        val s = Script().apply {
            run(120, 60.0, driveLph); run(240, 0.0, idleLph); run(120, 60.0, driveLph); run(2, 0.0, 0.0, false)
        }
        val seg = TripSegmenter(SegmenterConfig(longStopThresholdMs = 90_000))
        val events = mutableListOf<SegmentEvent>()
        var stateBefore = seg.state()
        for (sample in s.samples) {
            events += seg.onSample(sample)
            if (sample.timeMs == 200_000L) stateBefore = seg.state()
        }
        events += seg.finish()
        // At t=200 s the car had been stopped 80 s: still counted as driving.
        assertFalse(stateBefore.stopIsLong)
        assertTrue(stateBefore.tripDrivingFuelL > 120 * 6.0 / 3600)

        val trips = events.filterIsInstance<SegmentEvent.TripEnded>().map { it.trip }
        val stops = events.filterIsInstance<SegmentEvent.StopEnded>().map { it.stop }
        assertEquals(2, trips.size)
        assertEquals(1, stops.size)
        val stop = stops.single()
        assertEquals(StopKind.LONG_IDLE, stop.kind)
        // The whole stop, from its first second, is idling.
        assertEquals(240_000.0, stop.durationMs.toDouble(), 2_000.0)
        assertEquals(240 * 0.8 / 3600, stop.fuelL, 0.003)
        // First trip ended when the car stopped, and contains no idle fuel.
        assertEquals(stop.startMs.toDouble(), trips[0].endMs.toDouble(), 1_500.0)
        assertEquals(0, trips[0].shortStopCount)
        assertEquals(TripEndReason.LONG_STOP, trips[0].endReason)
        assertEquals(2.0, trips[0].distanceKm, 0.05)
        // True total = driving + idle.
        val total = trips.sumOf { it.drivingFuelL } + stops.sumOf { it.fuelL }
        assertEquals(240 * 6.0 / 3600 + 240 * 0.8 / 3600, total, 0.01)
    }

    @Test fun longStopEventFiresAtThreshold() {
        val s = Script().apply { run(30, 40.0, driveLph); run(100, 0.0, idleLph) }
        val seg = TripSegmenter()
        var firedAt = -1L
        for (sample in s.samples) {
            if (seg.onSample(sample).any { it is SegmentEvent.LongStopStarted }) firedAt = sample.timeMs
        }
        assertEquals(30_000.0 + 90_000.0, firedAt.toDouble(), 2_000.0)
        assertTrue(seg.state().stopIsLong)
        assertFalse(seg.state().tripActive)
    }

    @Test fun coldIdleBeforeDrivingOverThresholdIsIdleBefore() {
        val s = Script().apply { run(150, 0.0, 1.2); run(60, 30.0, driveLph); run(2, 0.0, 0.0, false) }
        val events = feed(TripSegmenter(), s.samples)
        val stop = events.filterIsInstance<SegmentEvent.StopEnded>().single().stop
        assertEquals(StopKind.LONG_IDLE, stop.kind)
        val trip = events.filterIsInstance<SegmentEvent.TripEnded>().single().trip
        assertEquals(stop.endMs.toDouble(), trip.startMs.toDouble(), 1500.0)
    }

    @Test fun engineRunWithoutMovingIsStationaryRun() {
        val s = Script().apply { run(40, 0.0, 1.0); run(2, 0.0, 0.0, false) }
        val events = feed(TripSegmenter(), s.samples)
        assertTrue(events.none { it is SegmentEvent.TripEnded })
        assertEquals(StopKind.STATIONARY_RUN, events.filterIsInstance<SegmentEvent.StopEnded>().single().stop.kind)
    }

    @Test fun dataGapEndsTrip() {
        val seg = TripSegmenter()
        val events = mutableListOf<SegmentEvent>()
        for (i in 0 until 60) events += seg.onSample(DriveSample(i * 1000L, 50.0, true, 5.0))
        events += seg.onSample(DriveSample(60_000L + 400_000L, 50.0, true, 5.0))
        val trip = events.filterIsInstance<SegmentEvent.TripEnded>().single().trip
        assertEquals(TripEndReason.DATA_GAP, trip.endReason)
    }

    @Test fun shortGapIntegratesOnlyCappedInterval() {
        val seg = TripSegmenter()
        seg.onSample(DriveSample(0, 36.0, true, 3.6))
        seg.onSample(DriveSample(1_000, 36.0, true, 3.6))
        seg.onSample(DriveSample(61_000, 36.0, true, 3.6)) // 60 s gap -> only 5 s integrated
        val st = seg.state()
        assertEquals(0.06, st.tripDistanceKm, 0.001) // 6 s at 10 m/s
    }

    @Test fun customThreshold() {
        val s = Script().apply { run(30, 40.0, driveLph); run(70, 0.0, idleLph); run(30, 40.0, driveLph) }
        val events = feed(TripSegmenter(SegmenterConfig(longStopThresholdMs = 60_000)), s.samples)
        assertEquals(1, events.filterIsInstance<SegmentEvent.StopEnded>().size)
    }

    @Test fun pathIsDownsampled() {
        val seg = TripSegmenter()
        for (i in 0 until 100) seg.onSample(DriveSample(i * 1000L, 36.0, true, 3.0, 40.0 + i * 0.00009, -73.0))
        val trip = seg.finish().filterIsInstance<SegmentEvent.TripEnded>().single().trip
        // 10 m per sample, points every >=20 m
        assertTrue(trip.path.size in 40..60)
    }
}

class TripGapTest {
    @Test fun recoveredDropContinuesTheSameTripAndInventsNothing() {
        val seg = TripSegmenter()
        val events = mutableListOf<SegmentEvent>()
        for (i in 0 until 180) events += seg.onSample(DriveSample(i * 1000L, 50.0, true, 6.0))
        // Connection lost for 4 minutes while driving, then recovered (longer than the 3 minute break gap).
        val back = 179_000L + 240_000L
        events += seg.onSample(DriveSample(back, 50.0, true, 6.0, afterGap = true))
        for (i in 1 until 60) events += seg.onSample(DriveSample(back + i * 1000L, 50.0, true, 6.0))
        events += seg.finish()
        val trip = events.filterIsInstance<SegmentEvent.TripEnded>().single().trip
        assertEquals(1, trip.gapCount)
        assertEquals(240_000L, trip.gapMs)
        // Only the 179 s + 59 s actually measured are counted (50 km/h): nothing for the 4 minute gap.
        assertEquals((179 + 59) * 50.0 / 3600, trip.distanceKm, 0.01)
        assertEquals((179 + 59) * 6.0 / 3600, trip.drivingFuelL, 0.01)
    }

    @Test fun unmarkedLongGapStillEndsTheTrip() {
        val seg = TripSegmenter()
        val events = mutableListOf<SegmentEvent>()
        for (i in 0 until 60) events += seg.onSample(DriveSample(i * 1000L, 50.0, true, 6.0))
        events += seg.onSample(DriveSample(60_000L + 400_000L, 50.0, true, 6.0))
        assertEquals(TripEndReason.DATA_GAP, events.filterIsInstance<SegmentEvent.TripEnded>().single().trip.endReason)
    }
}
