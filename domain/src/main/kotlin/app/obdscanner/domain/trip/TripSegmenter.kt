package app.obdscanner.domain.trip

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Splits a stream of [DriveSample]s into trips and long stops.
 *
 * Rules (the "honest fuel numbers" idea):
 * - Every period of speed ≈ 0 with the engine running is a *stop*. While it is shorter than the threshold
 *   it is part of driving (traffic lights and jams ARE driving).
 * - The moment a stop crosses the threshold, the WHOLE stop (from its first second) is reclassified as
 *   idling, and the current trip is closed retroactively at the moment the car stopped.
 * - A trip is the driving between long stops or engine-off periods.
 * - Fuel and distance are integrated with the trapezoid rule; gaps longer than [SegmenterConfig.maxIntegrationGapMs]
 *   only integrate that much, gaps longer than [SegmenterConfig.breakGapMs] end the trip.
 *
 * Pure and deterministic: feed samples, receive events. Unit tested.
 */
class TripSegmenter(private val config: SegmenterConfig = SegmenterConfig()) {

    private class TripAcc(val startMs: Long) {
        var distanceKm = 0.0
        var drivingFuelL = 0.0
        var drivingMs = 0L
        var shortStops = 0
        var shortStopMs = 0L
        var shortStopFuelL = 0.0
        var maxSpeed = 0.0
        var gapMs = 0L
        var gapCount = 0
        val path = mutableListOf<GeoPoint>()
    }

    private class StopAcc(val startMs: Long, val lat: Double?, val lon: Double?) {
        var fuelL = 0.0
        var lastMs = startMs
        var long = false
        val durationMs get() = lastMs - startMs
    }

    private var trip: TripAcc? = null
    private var stop: StopAcc? = null
    private var last: DriveSample? = null

    fun onSample(s: DriveSample): List<SegmentEvent> {
        val events = mutableListOf<SegmentEvent>()
        var prev = last
        if (prev != null && s.timeMs <= prev.timeMs) return events // out of order / duplicate
        if (prev != null && s.afterGap && s.engineRunning && prev.engineRunning) {
            // Known connection drop that recovered: the trip continues, the gap is recorded, nothing is invented.
            val gap = s.timeMs - prev.timeMs
            trip?.let { it.gapMs += gap; it.gapCount++ }
            // What happened during the gap is unknown, so it never counts as stop time: a pending stop ends where
            // the data stopped, and a new one starts if the car is still standing.
            stop?.let { st ->
                st.lastMs = prev.timeMs
                if (st.long) {
                    events += SegmentEvent.StopEnded(StopSummary(st.startMs, prev.timeMs, st.fuelL, st.lat, st.lon, StopKind.LONG_IDLE, false))
                } else {
                    trip?.let { absorbShortStop(it, st) }
                }
            }
            stop = if (s.speedKmh <= config.stoppedSpeedKmh) StopAcc(s.timeMs, s.lat, s.lon) else null
            if (stop == null && trip == null) startTrip(s.timeMs, events)
            last = s
            addPoint(s)
            return events
        }
        if (prev != null && s.timeMs - prev.timeMs > config.breakGapMs) {
            closeAll(prev.timeMs, TripEndReason.DATA_GAP, events)
            prev = null
        }
        last = s

        if (!s.engineRunning) {
            if (prev != null && prev.engineRunning) {
                // Integrate the final interval into whatever was active, then close. Switching the engine
                // off is not a "stop" of its own, so a moving car's last interval goes straight to the trip.
                val t = trip
                if (stop == null && t != null) {
                    val dt = min(s.timeMs - prev.timeMs, config.maxIntegrationGapMs)
                    val hours = dt / 3_600_000.0
                    t.distanceKm += (prev.speedKmh + s.speedKmh) / 2.0 * hours
                    t.drivingFuelL += prev.fuelLph / 2.0 * hours
                    t.drivingMs += dt
                } else {
                    accumulate(prev, s, events)
                }
                closeAll(s.timeMs, TripEndReason.ENGINE_OFF, events)
            }
            return events
        }
        if (prev == null || !prev.engineRunning) {
            // Engine (re)start: begin fresh. The first sample opens a stop if stationary.
            if (s.speedKmh <= config.stoppedSpeedKmh) {
                stop = StopAcc(s.timeMs, s.lat, s.lon)
            } else {
                startTrip(s.timeMs, events)
                addPoint(s)
            }
            return events
        }
        accumulate(prev, s, events)
        return events
    }

    private fun accumulate(prev: DriveSample, s: DriveSample, events: MutableList<SegmentEvent>) {
        val dtReal = s.timeMs - prev.timeMs
        val dt = min(dtReal, config.maxIntegrationGapMs)
        val hours = dt / 3_600_000.0
        val fuel = (prev.fuelLph + s.fuelLph) / 2.0 * hours
        val dist = (prev.speedKmh + s.speedKmh) / 2.0 * hours
        val stationary = s.speedKmh <= config.stoppedSpeedKmh || !s.engineRunning

        if (stationary) {
            val st = stop ?: StopAcc(s.timeMs - dt / 2, s.lat ?: prev.lat, s.lon ?: prev.lon).also { stop = it }
            // Distance covered while rolling to a halt still belongs to the trip.
            if (dist > 0) {
                val t = trip ?: startTrip(prev.timeMs, events)
                t.distanceKm += dist
                t.drivingFuelL += fuel / 2
                t.drivingMs += dt / 2
                st.fuelL += fuel / 2
            } else {
                st.fuelL += fuel
            }
            st.lastMs = s.timeMs
            if (!st.long && st.durationMs >= config.longStopThresholdMs) {
                st.long = true
                trip?.let { endTrip(it, st.startMs, TripEndReason.LONG_STOP, events) }
                trip = null
                events += SegmentEvent.LongStopStarted(st.startMs, st.fuelL)
            }
        } else {
            val st = stop
            if (st != null) {
                st.lastMs = prev.timeMs
                if (st.long) {
                    events += SegmentEvent.StopEnded(StopSummary(st.startMs, prev.timeMs, st.fuelL, st.lat, st.lon, StopKind.LONG_IDLE, false))
                    startTrip(prev.timeMs, events)
                } else {
                    val t = trip ?: startTrip(st.startMs, events)
                    absorbShortStop(t, st)
                }
                stop = null
            }
            val t = trip ?: startTrip(prev.timeMs, events)
            t.distanceKm += dist
            t.drivingFuelL += fuel
            t.drivingMs += dt
            t.maxSpeed = max(t.maxSpeed, s.speedKmh)
            addPoint(s)
        }
    }

    private fun absorbShortStop(t: TripAcc, st: StopAcc) {
        t.shortStops++
        t.shortStopMs += st.durationMs
        t.shortStopFuelL += st.fuelL
        t.drivingFuelL += st.fuelL
        t.drivingMs += st.durationMs
    }

    private fun startTrip(startMs: Long, events: MutableList<SegmentEvent>): TripAcc {
        val t = TripAcc(startMs)
        trip = t
        events += SegmentEvent.TripStarted(startMs)
        return t
    }

    private fun addPoint(s: DriveSample) {
        val t = trip ?: return
        val lat = s.lat ?: return
        val lon = s.lon ?: return
        val lastP = t.path.lastOrNull()
        if (lastP == null || s.timeMs - lastP.timeMs >= 10_000 || distanceMeters(lastP.lat, lastP.lon, lat, lon) >= 20) {
            t.path += GeoPoint(lat, lon, s.timeMs)
        }
    }

    private fun endTrip(t: TripAcc, endMs: Long, reason: TripEndReason, events: MutableList<SegmentEvent>) {
        if (t.distanceKm < config.minTripKm) {
            // Never really moved: report the engine time as a stationary run so total fuel stays true.
            events += SegmentEvent.StopEnded(
                StopSummary(t.startMs, endMs, t.drivingFuelL, t.path.firstOrNull()?.lat, t.path.firstOrNull()?.lon, StopKind.STATIONARY_RUN, reason == TripEndReason.ENGINE_OFF),
            )
            return
        }
        events += SegmentEvent.TripEnded(
            TripSummary(
                t.startMs, endMs, t.distanceKm, t.drivingFuelL, t.drivingMs, t.shortStops, t.shortStopMs,
                t.shortStopFuelL, t.maxSpeed, t.path.toList(), reason, t.gapMs, t.gapCount,
            ),
        )
    }

    private fun closeAll(endMs: Long, reason: TripEndReason, events: MutableList<SegmentEvent>) {
        val st = stop
        val t = trip
        if (st != null) {
            st.lastMs = endMs
            when {
                st.long -> events += SegmentEvent.StopEnded(StopSummary(st.startMs, endMs, st.fuelL, st.lat, st.lon, StopKind.LONG_IDLE, reason == TripEndReason.ENGINE_OFF))
                t != null -> absorbShortStop(t, st)
                else -> events += SegmentEvent.StopEnded(StopSummary(st.startMs, endMs, st.fuelL, st.lat, st.lon, StopKind.STATIONARY_RUN, reason == TripEndReason.ENGINE_OFF))
            }
        }
        if (t != null) {
            val end = if (st != null && st.long) st.startMs else endMs
            endTrip(t, end, reason, events)
        }
        stop = null
        trip = null
    }

    /** Ends the open trip/stop at the last sample, with [reason] (e.g. a connection gap that never recovered). */
    fun close(reason: TripEndReason): List<SegmentEvent> {
        val events = mutableListOf<SegmentEvent>()
        last?.let { closeAll(it.timeMs, reason, events) }
        last = null
        return events
    }

    /** Ends everything (app closing, user disconnect). */
    fun finish(nowMs: Long = last?.timeMs ?: 0L): List<SegmentEvent> {
        val events = mutableListOf<SegmentEvent>()
        closeAll(last?.timeMs ?: nowMs, TripEndReason.SESSION_END, events)
        last = null
        return events
    }

    fun state(): SegmenterState {
        val t = trip
        val st = stop
        val pendingFuel = if (st != null && !st.long) st.fuelL else 0.0
        val pendingMs = if (st != null && !st.long) st.durationMs else 0L
        return SegmenterState(
            tripActive = t != null || (st != null && !st.long),
            tripStartMs = t?.startMs ?: st?.takeIf { !it.long }?.startMs,
            tripDistanceKm = t?.distanceKm ?: 0.0,
            tripDrivingFuelL = (t?.drivingFuelL ?: 0.0) + pendingFuel,
            tripDrivingMs = (t?.drivingMs ?: 0L) + pendingMs,
            stopStartMs = st?.startMs,
            stopFuelL = st?.fuelL ?: 0.0,
            stopIsLong = st?.long ?: false,
            stopDurationMs = st?.durationMs ?: 0L,
            tripGapMs = t?.gapMs ?: 0L,
            tripGapCount = t?.gapCount ?: 0,
        )
    }

    companion object {
        fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val dLat = (lat2 - lat1) * 111_320.0
            val dLon = (lon2 - lon1) * 111_320.0 * cos((lat1 + lat2) / 2 * PI / 180)
            return sqrt(dLat * dLat + dLon * dLon)
        }
    }
}
