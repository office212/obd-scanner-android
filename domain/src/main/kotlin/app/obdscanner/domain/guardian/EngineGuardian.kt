package app.obdscanner.domain.guardian

enum class AlertSeverity { WARNING, CRITICAL }

enum class AlertType { COOLANT_HOT, COOLANT_CRITICAL, NOT_CHARGING, OVERCHARGING, BATTERY_LOW, FUEL_LOW }

/** [value] is the measured value in SI (°C, V, %). [rangeKm] only for FUEL_LOW, when it can be estimated. */
data class GuardianAlert(val type: AlertType, val severity: AlertSeverity, val value: Double, val rangeKm: Double? = null)

data class GuardianInputs(
    val timeMs: Long,
    val engineRunning: Boolean,
    val coolantC: Double?,
    val voltage: Double?,
    val fuelLevelPct: Double?,
    val tankLiters: Double?,
    /** Recent driving consumption, for a range estimate. */
    val litersPer100Km: Double?,
)

/**
 * Engine guardian: a few clear, conservative alerts. Each condition must persist for a while before it
 * fires (sensor noise, cranking dips), and clears with hysteresis.
 * Thresholds are generic: some engines normally run up to ~105 °C, so "hot" starts at 108 °C.
 */
class EngineGuardian(
    private val coolantWarnC: Double = 108.0,
    private val coolantCriticalC: Double = 115.0,
    private val lowChargeV: Double = 12.9,
    private val highChargeV: Double = 15.3,
    private val batteryLowV: Double = 12.0,
    private val fuelLowPct: Double = 12.0,
    private val persistMs: Long = 20_000,
) {
    private val since = mutableMapOf<AlertType, Long>()
    private var runningSinceMs: Long? = null

    fun evaluate(i: GuardianInputs): List<GuardianAlert> {
        if (i.engineRunning) { if (runningSinceMs == null) runningSinceMs = i.timeMs } else runningSinceMs = null
        val warmedUp = runningSinceMs?.let { i.timeMs - it > 30_000 } ?: false
        val active = mutableListOf<GuardianAlert>()

        fun check(type: AlertType, condition: Boolean, severity: AlertSeverity, value: Double, persist: Long = persistMs, range: Double? = null) {
            if (!condition) { since.remove(type); return }
            val start = since.getOrPut(type) { i.timeMs }
            if (i.timeMs - start >= persist) active += GuardianAlert(type, severity, value, range)
        }

        i.coolantC?.let { c ->
            check(AlertType.COOLANT_CRITICAL, i.engineRunning && c >= coolantCriticalC, AlertSeverity.CRITICAL, c, persist = 5_000)
            check(AlertType.COOLANT_HOT, i.engineRunning && c >= coolantWarnC && c < coolantCriticalC, AlertSeverity.WARNING, c)
        }
        i.voltage?.let { v ->
            check(AlertType.NOT_CHARGING, i.engineRunning && warmedUp && v < lowChargeV, AlertSeverity.WARNING, v, persist = 60_000)
            check(AlertType.OVERCHARGING, i.engineRunning && v > highChargeV, AlertSeverity.WARNING, v, persist = 30_000)
            check(AlertType.BATTERY_LOW, !i.engineRunning && v in 5.0..batteryLowV, AlertSeverity.WARNING, v, persist = 10_000)
        }
        i.fuelLevelPct?.let { f ->
            val range = if (i.tankLiters != null && i.litersPer100Km != null && i.litersPer100Km > 1) {
                i.tankLiters * f / 100.0 / i.litersPer100Km * 100.0
            } else null
            check(AlertType.FUEL_LOW, f < fuelLowPct, AlertSeverity.WARNING, f, persist = 30_000, range = range)
        }
        // If critical coolant is active, the warning is redundant.
        return if (active.any { it.type == AlertType.COOLANT_CRITICAL }) active.filterNot { it.type == AlertType.COOLANT_HOT } else active
    }
}
