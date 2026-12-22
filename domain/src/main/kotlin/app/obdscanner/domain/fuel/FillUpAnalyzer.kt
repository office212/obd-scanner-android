package app.obdscanner.domain.fuel

import app.obdscanner.domain.units.Units

data class FillUp(
    val id: Long,
    val timeMs: Long,
    val liters: Double,
    val totalCost: Double,
    val odometerKm: Double,
    /** Tank filled to the top. Consumption can only be measured between two full fill-ups. */
    val fullTank: Boolean,
)

data class ConsumptionInterval(
    val from: FillUp,
    val to: FillUp,
    val distanceKm: Double,
    val litersMeasured: Double,
    /** What the app estimated for the same period, if trips were recorded. */
    val litersEstimated: Double?,
) {
    val measuredMpg: Double? get() = Units.mpg(distanceKm, litersMeasured)
    val estimatedMpg: Double? get() = litersEstimated?.let { Units.mpg(distanceKm, it) }
}

data class CalibrationSuggestion(
    val currentFactor: Double,
    val suggestedFactor: Double,
    val basedOnIntervals: Int,
    val distanceKm: Double,
)

/**
 * Measures real consumption between full fill-ups ("fill to full" method: the fuel bought at the second
 * fill-up, plus any partial fill-ups in between, is what was burned over the distance) and compares it with
 * the app's estimate to suggest a calibration factor.
 */
object FillUpAnalyzer {

    const val MIN_INTERVAL_KM = 80.0
    const val MIN_COVERAGE = 0.7

    fun intervals(fillUps: List<FillUp>, estimateLiters: (fromMs: Long, toMs: Long) -> Double?): List<ConsumptionInterval> {
        val sorted = fillUps.sortedBy { it.odometerKm }
        val out = mutableListOf<ConsumptionInterval>()
        var lastFull: FillUp? = null
        var litersSinceFull = 0.0
        for (f in sorted) {
            if (lastFull == null) {
                if (f.fullTank) lastFull = f
                continue
            }
            litersSinceFull += f.liters
            if (f.fullTank) {
                val distance = f.odometerKm - lastFull.odometerKm
                if (distance > 0) {
                    out += ConsumptionInterval(lastFull, f, distance, litersSinceFull, estimateLiters(lastFull.timeMs, f.timeMs))
                }
                lastFull = f
                litersSinceFull = 0.0
            }
        }
        return out
    }

    /**
     * Suggests a new factor = current × measured / estimated, distance-weighted over usable intervals.
     * An interval is usable if it is long enough and the app actually recorded most of that driving
     * (estimated distance coverage is the caller's job via [trackedKm]).
     */
    fun suggest(
        intervals: List<ConsumptionInterval>,
        currentFactor: Double,
        trackedKm: (fromMs: Long, toMs: Long) -> Double,
    ): CalibrationSuggestion? {
        var measured = 0.0
        var estimated = 0.0
        var distance = 0.0
        var used = 0
        for (i in intervals) {
            val est = i.litersEstimated ?: continue
            if (i.distanceKm < MIN_INTERVAL_KM || est <= 0) continue
            val coverage = trackedKm(i.from.timeMs, i.to.timeMs) / i.distanceKm
            if (coverage < MIN_COVERAGE) continue
            // Scale the estimate up to the full distance when a few trips were not recorded.
            measured += i.litersMeasured
            estimated += est / coverage.coerceAtMost(1.0)
            distance += i.distanceKm
            used++
        }
        if (used == 0 || estimated <= 0) return null
        val factor = (currentFactor * measured / estimated).coerceIn(0.5, 1.6)
        return CalibrationSuggestion(currentFactor, factor, used, distance)
    }
}
