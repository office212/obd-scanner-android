package app.obdscanner.ui.format

import android.content.Context
import app.obdscanner.R
import app.obdscanner.domain.units.UnitSystem
import app.obdscanner.domain.units.Units
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale

/** Converts SI domain values to the user's units and formats them for the current locale. */
class Fmt(private val context: Context, val units: UnitSystem, val currency: String, val locale: Locale = Locale.getDefault()) {
    private val imperial get() = units == UnitSystem.IMPERIAL

    private fun n(v: Double, decimals: Int): String = NumberFormat.getNumberInstance(locale).apply {
        maximumFractionDigits = decimals; minimumFractionDigits = decimals
    }.format(v)

    // Units
    val speedUnit get() = context.getString(if (imperial) R.string.unit_mph else R.string.unit_kmh)
    val distanceUnit get() = context.getString(if (imperial) R.string.unit_mi else R.string.unit_km)
    val volumeUnit get() = context.getString(if (imperial) R.string.unit_gal else R.string.unit_l)
    val economyUnit get() = context.getString(if (imperial) R.string.unit_mpg else R.string.unit_l100)
    val flowUnit get() = context.getString(if (imperial) R.string.unit_gph else R.string.unit_lph)
    val tempUnit get() = context.getString(if (imperial) R.string.unit_f else R.string.unit_c)

    fun speedValue(kmh: Double) = if (imperial) Units.kmhToMph(kmh) else kmh
    fun speed(kmh: Double?) = kmh?.let { n(speedValue(it), 0) } ?: DASH
    fun distanceValue(km: Double) = if (imperial) Units.kmToMiles(km) else km
    fun distance(km: Double?, decimals: Int = 1) = km?.let { n(distanceValue(it), decimals) + " " + distanceUnit } ?: DASH
    fun distanceFromUser(v: Double) = if (imperial) Units.milesToKm(v) else v
    fun volumeValue(l: Double) = if (imperial) Units.litersToGallons(l) else l
    fun volume(l: Double?, decimals: Int = 2) = l?.let { n(volumeValue(it), decimals) + " " + volumeUnit } ?: DASH
    fun volumeFromUser(v: Double) = if (imperial) Units.gallonsToLiters(v) else v
    fun flow(lph: Double?) = lph?.let { n(volumeValue(it), 2) } ?: DASH
    fun temp(c: Double?) = c?.let { n(if (imperial) Units.cToF(it) else it, 0) } ?: DASH
    fun tempWithUnit(c: Double?) = c?.let { temp(it) + tempUnit } ?: DASH

    /** Economy from distance and fuel. MPG (US) or L/100 km. */
    fun economyValue(km: Double, liters: Double): Double? =
        if (imperial) Units.mpg(km, liters) else Units.litersPer100Km(km, liters)

    fun economy(km: Double, liters: Double): String {
        if (km < 0.1) return DASH
        return economyValue(km, liters)?.let { n(it.coerceAtMost(999.0), 1) } ?: DASH
    }

    fun economyWithUnit(km: Double, liters: Double): String {
        val e = economy(km, liters)
        return if (e == DASH) e else "$e $economyUnit"
    }

    /** From L/100 km. */
    fun economyFromL100(l100: Double?): String = l100?.let {
        if (imperial) n((235.214583 / it).coerceAtMost(999.0), 1) else n(it, 1)
    } ?: DASH

    /** Price per user volume unit -> per liter. */
    fun pricePerLiterFromUser(p: Double) = if (imperial) p / Units.LITERS_PER_US_GALLON else p
    fun pricePerUserUnit(perLiter: Double) = if (imperial) perLiter * Units.LITERS_PER_US_GALLON else perLiter

    fun money(v: Double?) = v?.let { currency + n(it, 2) } ?: DASH
    fun number(v: Double?, decimals: Int = 1) = v?.let { n(it, decimals) } ?: DASH

    fun duration(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) String.format(locale, "%d:%02d:%02d", h, m, sec) else String.format(locale, "%d:%02d", m, sec)
    }

    fun time(ms: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT, locale).format(Date(ms))
    fun date(ms: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(Date(ms))
    fun dateTime(ms: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale).format(Date(ms))

    companion object { const val DASH = "–" }
}
