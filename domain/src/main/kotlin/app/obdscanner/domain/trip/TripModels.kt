package app.obdscanner.domain.trip

data class DriveSample(
    val timeMs: Long,
    val speedKmh: Double,
    val engineRunning: Boolean,
    /** Estimated fuel flow at this instant (already calibrated). */
    val fuelLph: Double,
    val lat: Double? = null,
    val lon: Double? = null,
    /**
     * The car could not be read between the previous sample and this one (adapter or WiFi dropped and recovered).
     * The interval is recorded as a gap: nothing is integrated over it, and the trip continues.
     */
    val afterGap: Boolean = false,
)

data class GeoPoint(val lat: Double, val lon: Double, val timeMs: Long)

enum class TripEndReason { LONG_STOP, ENGINE_OFF, DATA_GAP, SESSION_END }

/** A drive between long stops (or engine off). Traffic lights and jams shorter than the threshold are inside it. */
data class TripSummary(
    val startMs: Long,
    val endMs: Long,
    val distanceKm: Double,
    /** Fuel burned while driving, including short stops (lights, jams). The headline MPG uses this. */
    val drivingFuelL: Double,
    val drivingMs: Long,
    val shortStopCount: Int,
    val shortStopMs: Long,
    val shortStopFuelL: Double,
    val maxSpeedKmh: Double,
    val path: List<GeoPoint>,
    val endReason: TripEndReason,
    /** Time with no data (connection drops). Distance and fuel during it are unknown and NOT included. */
    val gapMs: Long = 0,
    val gapCount: Int = 0,
) {
    val durationMs: Long get() = endMs - startMs
}

enum class StopKind {
    /** Engine idling while stopped longer than the threshold. */
    LONG_IDLE,
    /** Engine ran without the car moving at all (e.g. started, idled, switched off). */
    STATIONARY_RUN,
}

data class StopSummary(
    val startMs: Long,
    val endMs: Long,
    val fuelL: Double,
    val lat: Double?,
    val lon: Double?,
    val kind: StopKind,
    val endedByEngineOff: Boolean,
) {
    val durationMs: Long get() = endMs - startMs
}

sealed interface SegmentEvent {
    data class TripStarted(val startMs: Long) : SegmentEvent
    data class TripEnded(val trip: TripSummary) : SegmentEvent
    /** A stop just crossed the threshold; it started at [startMs] and is now idling (reclassified retroactively). */
    data class LongStopStarted(val startMs: Long, val fuelSoFarL: Double) : SegmentEvent
    data class StopEnded(val stop: StopSummary) : SegmentEvent
}

data class SegmenterConfig(
    /** A stop longer than this is idling, not driving. User setting, default 90 s. */
    val longStopThresholdMs: Long = 90_000,
    /** Speeds at or below this count as stopped (OBD speed is integer km/h). */
    val stoppedSpeedKmh: Double = 1.0,
    /** Longest interval integrated between two samples; longer gaps integrate only this much. */
    val maxIntegrationGapMs: Long = 5_000,
    /** A gap longer than this (lost connection) ends the trip. */
    val breakGapMs: Long = 180_000,
    /** Trips shorter than this never really moved; they are recorded as a stationary run instead. */
    val minTripKm: Double = 0.05,
)

/** Live view of what the segmenter is doing right now. */
data class SegmenterState(
    val tripActive: Boolean = false,
    val tripStartMs: Long? = null,
    val tripDistanceKm: Double = 0.0,
    /** Includes the current short stop, which is still counted as driving until it crosses the threshold. */
    val tripDrivingFuelL: Double = 0.0,
    val tripDrivingMs: Long = 0,
    val stopStartMs: Long? = null,
    val stopFuelL: Double = 0.0,
    val stopIsLong: Boolean = false,
    val stopDurationMs: Long = 0,
    val tripGapMs: Long = 0,
    val tripGapCount: Int = 0,
)
