package app.obdscanner.domain.units

/** All domain math is SI (km, km/h, liters, °C). Conversion happens only at the UI edge. */
enum class UnitSystem { IMPERIAL, METRIC }

object Units {
    const val KM_PER_MILE = 1.609344
    const val LITERS_PER_US_GALLON = 3.785411784
    const val MPH_60_IN_KMH = 96.56064

    fun kmToMiles(km: Double) = km / KM_PER_MILE
    fun milesToKm(mi: Double) = mi * KM_PER_MILE
    fun litersToGallons(l: Double) = l / LITERS_PER_US_GALLON
    fun gallonsToLiters(g: Double) = g * LITERS_PER_US_GALLON
    fun cToF(c: Double) = c * 9.0 / 5.0 + 32
    fun kmhToMph(kmh: Double) = kmh / KM_PER_MILE
    fun kpaToPsi(kpa: Double) = kpa * 0.145037738

    /** US miles per gallon. Returns null when no fuel was used (avoid showing "infinite MPG"). */
    fun mpg(km: Double, liters: Double): Double? =
        if (liters <= 1e-6) null else kmToMiles(km) / litersToGallons(liters)

    /** Liters per 100 km. Returns null for too short a distance to be meaningful. */
    fun litersPer100Km(km: Double, liters: Double): Double? = if (km < 0.05) null else liters / km * 100.0
}
