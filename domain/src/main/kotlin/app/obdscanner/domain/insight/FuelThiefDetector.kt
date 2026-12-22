package app.obdscanner.domain.insight

import kotlin.math.abs

enum class ObservationType {
    /** Coolant drops well below its warm value while cruising: thermostat may stay partly open. */
    THERMOSTAT_MAY_STAY_OPEN,
    /** Engine never reached normal operating temperature during a long drive. */
    NOT_REACHING_OPERATING_TEMP,
    /** Upstream narrowband O2 switches slowly or with small amplitude. */
    LAZY_O2_SENSOR,
    /** Total fuel trim strongly positive at idle and cruise: running lean. */
    FUEL_TRIM_LEAN,
    /** Lean at idle but normal at cruise: classic sign of an intake (vacuum) leak. */
    FUEL_TRIM_LEAN_AT_IDLE,
    /** Total fuel trim strongly negative: running rich. */
    FUEL_TRIM_RICH,
}

enum class Confidence { LOW, MEDIUM }

/**
 * An observation with its evidence. NOT a diagnosis: the UI presents these as "what the data shows" with
 * the numbers that led to it. Evidence keys are stable identifiers the UI translates.
 */
data class Observation(
    val type: ObservationType,
    val confidence: Confidence,
    val evidence: Map<String, Double>,
    val timeMs: Long,
)

data class InsightSample(
    val timeMs: Long,
    val engineRunning: Boolean,
    val speedKmh: Double,
    val coolantC: Double?,
    val stftPct: Double?,
    val ltftPct: Double?,
    /** PID 0x03: 2 = closed loop. */
    val fuelSystemStatus: Int?,
    val ambientC: Double? = null,
)

/**
 * "Hidden fuel thief" checks on live data, over one engine run. Each check requires enough of the right
 * kind of driving before it says anything; otherwise it stays silent.
 */
class FuelThiefDetector {

    private var runMs = 0L
    private var drivingMs = 0L
    private var maxCoolant = Double.NEGATIVE_INFINITY
    private var reachedWarm = false
    private var cruiseColdMs = 0L
    private var cruiseMinCoolantAfterWarm = Double.POSITIVE_INFINITY
    private var cruiseWarmMs = 0L
    private var last: InsightSample? = null
    private var ambient: Double? = null

    private var idleTrimSum = 0.0; private var idleTrimMs = 0L
    private var cruiseTrimSum = 0.0; private var cruiseTrimMs = 0L

    private val o2Bursts = mutableListOf<Pair<Double, Double>>() // (crossings per second, range V)

    fun reset() {
        runMs = 0; drivingMs = 0; maxCoolant = Double.NEGATIVE_INFINITY; reachedWarm = false
        cruiseColdMs = 0; cruiseMinCoolantAfterWarm = Double.POSITIVE_INFINITY; cruiseWarmMs = 0
        idleTrimSum = 0.0; idleTrimMs = 0; cruiseTrimSum = 0.0; cruiseTrimMs = 0
        o2Bursts.clear(); last = null
    }

    fun onSample(s: InsightSample) {
        val prev = last
        last = s
        s.ambientC?.let { ambient = it }
        if (prev == null || !s.engineRunning) return
        val dt = (s.timeMs - prev.timeMs).coerceIn(0, 5_000)
        runMs += dt
        if (s.speedKmh > 5) drivingMs += dt
        val c = s.coolantC
        if (c != null) {
            if (c > maxCoolant) maxCoolant = c
            if (c >= 80) reachedWarm = true
            if (reachedWarm && s.speedKmh >= 70) {
                cruiseWarmMs += dt
                if (cruiseWarmMs > 60_000 && c < cruiseMinCoolantAfterWarm) cruiseMinCoolantAfterWarm = c
            }
        }
        val closedLoopWarm = s.fuelSystemStatus == 2 && (c ?: 0.0) >= 75
        val trim = if (s.stftPct != null || s.ltftPct != null) (s.stftPct ?: 0.0) + (s.ltftPct ?: 0.0) else null
        if (closedLoopWarm && trim != null) {
            if (s.speedKmh < 2) { idleTrimSum += trim * dt; idleTrimMs += dt }
            else if (s.speedKmh > 40) { cruiseTrimSum += trim * dt; cruiseTrimMs += dt }
        }
    }

    /**
     * Analyse a fast burst of upstream narrowband O2 voltages captured during warm, steady, closed-loop cruise.
     * A healthy sensor crosses 0.45 V roughly once a second or faster with a 0.1–0.9 V swing.
     */
    fun onO2Burst(samples: List<Pair<Long, Double>>) {
        if (samples.size < 10) return
        val durationS = (samples.last().first - samples.first().first) / 1000.0
        if (durationS < 1.5) return
        var crossings = 0
        for (i in 1 until samples.size) {
            val a = samples[i - 1].second - 0.45
            val b = samples[i].second - 0.45
            if (a * b < 0) crossings++
        }
        val range = samples.maxOf { it.second } - samples.minOf { it.second }
        o2Bursts += (crossings / durationS) to range
    }

    fun observations(nowMs: Long): List<Observation> {
        val out = mutableListOf<Observation>()
        if (runMs >= 20 * 60_000 && drivingMs >= 10 * 60_000 && maxCoolant > Double.NEGATIVE_INFINITY && maxCoolant < 75) {
            val cold = ambient?.let { it < -10 } ?: false
            out += Observation(
                ObservationType.NOT_REACHING_OPERATING_TEMP,
                if (cold) Confidence.LOW else Confidence.MEDIUM,
                buildMap {
                    put("max_coolant_c", maxCoolant); put("run_min", runMs / 60_000.0)
                    ambient?.let { put("ambient_c", it) }
                },
                nowMs,
            )
        }
        if (reachedWarm && cruiseWarmMs >= 3 * 60_000 && maxCoolant - cruiseMinCoolantAfterWarm >= 8) {
            out += Observation(
                ObservationType.THERMOSTAT_MAY_STAY_OPEN, Confidence.MEDIUM,
                mapOf("max_coolant_c" to maxCoolant, "cruise_min_coolant_c" to cruiseMinCoolantAfterWarm, "cruise_min" to cruiseWarmMs / 60_000.0),
                nowMs,
            )
        }
        val idleAvg = if (idleTrimMs >= 60_000) idleTrimSum / idleTrimMs else null
        val cruiseAvg = if (cruiseTrimMs >= 120_000) cruiseTrimSum / cruiseTrimMs else null
        val evidence = buildMap {
            idleAvg?.let { put("idle_trim_pct", it) }
            cruiseAvg?.let { put("cruise_trim_pct", it) }
        }
        // Total trim within about ±10 % is normal. Slightly beyond (many healthy engines sit at +10-15 %) is only a
        // hint to watch. "Worth checking" needs more than 15 % at both idle and cruise, or more than 20 % anywhere.
        fun strength(values: List<Double>): Confidence =
            if ((values.size == 2 && values.all { it > 15 }) || values.any { it > 20 }) Confidence.MEDIUM else Confidence.LOW
        val known = listOfNotNull(idleAvg, cruiseAvg)
        when {
            idleAvg != null && cruiseAvg != null && idleAvg > 10 && cruiseAvg < 5 ->
                out += Observation(ObservationType.FUEL_TRIM_LEAN_AT_IDLE, if (idleAvg > 15) Confidence.MEDIUM else Confidence.LOW, evidence, nowMs)
            known.any { it > 10 } ->
                out += Observation(ObservationType.FUEL_TRIM_LEAN, strength(known), evidence, nowMs)
            known.any { it < -10 } ->
                out += Observation(ObservationType.FUEL_TRIM_RICH, strength(known.map { -it }), evidence, nowMs)
        }
        if (o2Bursts.size >= 3) {
            val rate = o2Bursts.map { it.first }.sorted()[o2Bursts.size / 2]
            val range = o2Bursts.map { it.second }.sorted()[o2Bursts.size / 2]
            if (rate < 0.6 || range < 0.45) {
                out += Observation(ObservationType.LAZY_O2_SENSOR, Confidence.LOW, mapOf("switch_hz" to rate, "range_v" to range, "bursts" to o2Bursts.size.toDouble()), nowMs)
            }
        }
        return out.distinctBy { it.type }.filter { abs(it.timeMs) >= 0 }
    }
}
