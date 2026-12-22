package app.obdscanner.domain.perf

import app.obdscanner.domain.units.Units

/**
 * 0–60 mph (or 0–100 km/h) timer from OBD speed. OBD speed arrives every ~0.2–0.5 s with 1 km/h resolution,
 * so start and finish are linearly interpolated; expect roughly ±0.3 s versus a GPS performance meter.
 */
class AccelerationTimer(private val targetKmh: Double = Units.MPH_60_IN_KMH) {
    enum class State { WAITING_FOR_STOP, READY, RUNNING, DONE }

    var state = State.WAITING_FOR_STOP; private set
    var resultS: Double? = null; private set
    private var lastStillMs = 0L
    private var startMs = 0L
    private var prevT = 0L
    private var prevV = 0.0

    fun reset() { state = State.WAITING_FOR_STOP; resultS = null }

    fun elapsedS(nowMs: Long): Double? = if (state == State.RUNNING) (nowMs - startMs) / 1000.0 else resultS

    fun onSpeed(timeMs: Long, kmh: Double) {
        when (state) {
            State.WAITING_FOR_STOP, State.READY -> {
                if (kmh < 0.5) { state = State.READY; lastStillMs = timeMs }
                else if (state == State.READY) {
                    // Moved: assume launch halfway between the last still sample and now.
                    startMs = (lastStillMs + timeMs) / 2
                    state = State.RUNNING
                }
            }
            State.RUNNING -> {
                if (kmh < 0.5) { state = State.READY; lastStillMs = timeMs }
                else if (kmh >= targetKmh) {
                    val frac = if (kmh > prevV) (targetKmh - prevV) / (kmh - prevV) else 1.0
                    val cross = prevT + ((timeMs - prevT) * frac.coerceIn(0.0, 1.0)).toLong()
                    resultS = (cross - startMs) / 1000.0
                    state = State.DONE
                } else if (timeMs - startMs > 60_000) {
                    state = State.WAITING_FOR_STOP // gave up: not a launch
                }
            }
            State.DONE -> Unit
        }
        prevT = timeMs; prevV = kmh
    }
}

/**
 * Wheel power estimate from acceleration and the user-entered vehicle weight:
 *   P = (m·a + Crr·m·g + ½·ρ·CdA·v²) · v
 * With default rolling (Crr 0.012) and drag (CdA 0.7 m²) assumptions. Drivetrain losses, slope, wind,
 * passengers and OBD speed lag make this a rough estimate of power at the wheels, not crank horsepower.
 */
class PowerEstimator(private val massKg: Double, private val cdA: Double = 0.7, private val crr: Double = 0.012) {
    private var prevT: Long? = null
    private var prevV = 0.0
    var peakHp = 0.0; private set
    var lastHp = 0.0; private set

    fun reset() { peakHp = 0.0; prevT = null }

    fun onSpeed(timeMs: Long, kmh: Double): Double? {
        val pt = prevT
        val v = kmh / 3.6
        prevT = timeMs
        val pv = prevV
        prevV = v
        if (pt == null) return null
        val dt = (timeMs - pt) / 1000.0
        if (dt < 0.15 || dt > 2.0) return null
        val a = (v - pv) / dt
        val vm = (v + pv) / 2
        val watts = (massKg * a + crr * massKg * 9.81 + 0.5 * 1.2 * cdA * vm * vm) * vm
        val hp = watts / 745.7
        lastHp = hp
        if (a > 0.5 && hp > peakHp) peakHp = hp
        return hp
    }
}
