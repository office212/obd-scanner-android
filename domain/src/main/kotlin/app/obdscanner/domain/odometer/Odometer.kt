package app.obdscanner.domain.odometer

/**
 * Generic OBD has no odometer PID that most cars support, so the app counts distance itself.
 * The user enters the dash reading once; from then on odometer = dash value + distance counted since.
 */
data class OdometerCalibration(val dashKm: Double, val counterKmAtCalibration: Double, val timeMs: Long)

object Odometer {
    fun currentKm(cal: OdometerCalibration?, counterKm: Double): Double? =
        cal?.let { it.dashKm + (counterKm - it.counterKmAtCalibration) }

    /**
     * On re-calibration, compares what the app counted with what the dash says. A ratio far from 1 means
     * the speed signal reads high/low (tires, gearing), and is shown to the user as distance accuracy.
     */
    fun accuracy(old: OdometerCalibration, newDashKm: Double, counterKm: Double): Double? {
        val dashDelta = newDashKm - old.dashKm
        val appDelta = counterKm - old.counterKmAtCalibration
        return if (dashDelta > 20 && appDelta > 0) appDelta / dashDelta else null
    }
}
