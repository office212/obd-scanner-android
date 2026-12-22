package app.obdscanner.domain.eco

import kotlin.math.max

enum class HarshKind { ACCELERATION, BRAKING }

data class HarshEvent(val kind: HarshKind, val timeMs: Long, val accelMs2: Double, val speedKmh: Double)

enum class ConsumptionLevel { COASTING_FUEL_CUT, ECO, NORMAL, HEAVY, IDLING }

data class CoachSample(
    val timeMs: Long,
    val speedKmh: Double,
    val rpm: Double,
    val throttlePct: Double?,
    val fuelLph: Double,
    val fuelCut: Boolean,
)

data class TripScore(
    val score: Int,
    val harshAccelerations: Int,
    val harshBrakings: Int,
    val highRpmShare: Double,
    val heavyThrottleShare: Double,
)

data class CoachConfig(
    /** ≈0.31 g. Typical telematics "harsh acceleration" thresholds are 0.28–0.35 g. */
    val harshAccelMs2: Double = 3.0,
    /** ≈0.36 g. */
    val harshBrakeMs2: Double = 3.5,
    val highRpm: Double = 3000.0,
    val heavyThrottlePct: Double = 70.0,
    val cooldownMs: Long = 4_000,
)

/**
 * Live eco feedback and per-trip scoring. Acceleration is derived from OBD speed over a ~1 s window,
 * which is robust against the 1 km/h resolution of PID 0x0D.
 */
class EcoCoach(private val config: CoachConfig = CoachConfig()) {

    private val window = ArrayDeque<CoachSample>()
    private var lastAccelEvent = Long.MIN_VALUE / 2
    private var lastBrakeEvent = Long.MIN_VALUE / 2
    private var drivingMs = 0L
    private var highRpmMs = 0L
    private var heavyMs = 0L
    private var accels = 0
    private var brakes = 0
    private var last: CoachSample? = null

    fun resetTrip() {
        drivingMs = 0; highRpmMs = 0; heavyMs = 0; accels = 0; brakes = 0
    }

    /** Returns a harsh event if this sample completes one. */
    fun onSample(s: CoachSample): HarshEvent? {
        val prev = last
        last = s
        if (prev != null && s.speedKmh > 2) {
            val dt = (s.timeMs - prev.timeMs).coerceIn(0, 5_000)
            drivingMs += dt
            if (s.rpm > config.highRpm) highRpmMs += dt
            if ((s.throttlePct ?: 0.0) > config.heavyThrottlePct) heavyMs += dt
        }
        window.addLast(s)
        while (window.size > 2 && s.timeMs - window.first().timeMs > 1_600) window.removeFirst()
        val ref = window.firstOrNull { s.timeMs - it.timeMs in 700..1_600 } ?: return null
        val a = (s.speedKmh - ref.speedKmh) / 3.6 / ((s.timeMs - ref.timeMs) / 1000.0)
        if (a >= config.harshAccelMs2 && s.timeMs - lastAccelEvent > config.cooldownMs) {
            lastAccelEvent = s.timeMs; accels++
            return HarshEvent(HarshKind.ACCELERATION, s.timeMs, a, s.speedKmh)
        }
        if (-a >= config.harshBrakeMs2 && s.timeMs - lastBrakeEvent > config.cooldownMs) {
            lastBrakeEvent = s.timeMs; brakes++
            return HarshEvent(HarshKind.BRAKING, s.timeMs, a, s.speedKmh)
        }
        return null
    }

    fun score(): TripScore {
        val rpmShare = if (drivingMs > 0) highRpmMs.toDouble() / drivingMs else 0.0
        val heavyShare = if (drivingMs > 0) heavyMs.toDouble() / drivingMs else 0.0
        val penalty = minOf(48, (accels + brakes) * 8) + rpmShare * 30 + heavyShare * 20
        return TripScore(max(0.0, 100 - penalty).toInt(), accels, brakes, rpmShare, heavyShare)
    }

    companion object {
        /**
         * Compares instant consumption with the trip's driving average.
         * [tripAvgLper100] may be null early in a trip; then absolute thresholds are used.
         */
        fun level(s: CoachSample, tripAvgLper100: Double?): ConsumptionLevel {
            if (s.speedKmh < 3) return ConsumptionLevel.IDLING
            if (s.fuelCut || s.fuelLph < 0.05) return ConsumptionLevel.COASTING_FUEL_CUT
            val instant = s.fuelLph / s.speedKmh * 100
            val ref = tripAvgLper100?.takeIf { it > 1 } ?: 8.0
            return when {
                instant < ref * 0.8 -> ConsumptionLevel.ECO
                instant > ref * 1.7 -> ConsumptionLevel.HEAVY
                else -> ConsumptionLevel.NORMAL
            }
        }
    }
}
