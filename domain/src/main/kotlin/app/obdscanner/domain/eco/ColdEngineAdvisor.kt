package app.obdscanner.domain.eco

enum class ColdEngineAdvice {
    /** Cold and idling: modern engines warm up faster and cleaner with gentle driving than with idling. */
    READY_FOR_GENTLE_DRIVING,
    /** Cold and working hard: go easy until warm. */
    GO_EASY_STILL_COLD,
    /** Just reached operating temperature. */
    NOW_WARM,
}

/** Cold engine guidance. Thresholds are deliberately conservative and not model specific. */
class ColdEngineAdvisor(private val coldBelowC: Double = 60.0, private val warmAtC: Double = 75.0) {
    private var wasCold = false
    private var stationarySinceMs: Long? = null
    private var announcedWarm = false

    fun evaluate(timeMs: Long, coolantC: Double?, rpm: Double, speedKmh: Double, throttlePct: Double?): ColdEngineAdvice? {
        coolantC ?: return null
        if (rpm < 300) { stationarySinceMs = null; return null }
        if (coolantC < coldBelowC) {
            wasCold = true; announcedWarm = false
            if (speedKmh < 2) {
                val since = stationarySinceMs ?: timeMs.also { stationarySinceMs = it }
                if (timeMs - since >= 20_000) return ColdEngineAdvice.READY_FOR_GENTLE_DRIVING
            } else {
                stationarySinceMs = null
                if (rpm > 3000 || (throttlePct ?: 0.0) > 60) return ColdEngineAdvice.GO_EASY_STILL_COLD
            }
            return null
        }
        stationarySinceMs = null
        if (wasCold && coolantC >= warmAtC && !announcedWarm) {
            announcedWarm = true
            return ColdEngineAdvice.NOW_WARM
        }
        return null
    }
}
