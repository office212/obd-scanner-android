package app.obdscanner.ui.trips

import app.obdscanner.data.db.StopEntity
import app.obdscanner.data.db.TripEntity
import java.util.Calendar

/** The three honest numbers for any period: driving, idling, true total. */
data class FuelTotals(
    val distanceKm: Double = 0.0,
    val drivingFuelL: Double = 0.0,
    val drivingMs: Long = 0,
    val drivingCost: Double = 0.0,
    val idleFuelL: Double = 0.0,
    val idleMs: Long = 0,
    val idleCost: Double = 0.0,
    val trips: Int = 0,
    val longStops: Int = 0,
) {
    val totalFuelL get() = drivingFuelL + idleFuelL
    val totalCost get() = drivingCost + idleCost

    operator fun plus(o: FuelTotals) = FuelTotals(
        distanceKm + o.distanceKm, drivingFuelL + o.drivingFuelL, drivingMs + o.drivingMs, drivingCost + o.drivingCost,
        idleFuelL + o.idleFuelL, idleMs + o.idleMs, idleCost + o.idleCost, trips + o.trips, longStops + o.longStops,
    )

    companion object {
        fun of(trips: List<TripEntity>, stops: List<StopEntity>) = FuelTotals(
            distanceKm = trips.sumOf { it.distanceKm },
            drivingFuelL = trips.sumOf { it.drivingFuelL },
            drivingMs = trips.sumOf { it.endMs - it.startMs },
            drivingCost = trips.sumOf { it.drivingFuelL * it.fuelPricePerLiter },
            idleFuelL = stops.sumOf { it.fuelL },
            idleMs = stops.sumOf { it.endMs - it.startMs },
            idleCost = stops.sumOf { it.fuelL * it.fuelPricePerLiter },
            trips = trips.size,
            longStops = stops.size,
        )
    }
}

object Days {
    fun startOfDay(ms: Long): Long = Calendar.getInstance().apply {
        timeInMillis = ms
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    fun addDays(dayStart: Long, n: Int): Long = Calendar.getInstance().apply { timeInMillis = dayStart; add(Calendar.DAY_OF_YEAR, n) }.timeInMillis

    fun startOfWeek(ms: Long): Long = Calendar.getInstance().apply {
        timeInMillis = startOfDay(ms)
        set(Calendar.DAY_OF_WEEK, firstDayOfWeek)
    }.timeInMillis
}
