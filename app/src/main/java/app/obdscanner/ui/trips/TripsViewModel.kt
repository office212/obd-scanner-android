package app.obdscanner.ui.trips

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.obdscanner.AppContainer
import app.obdscanner.data.db.StopEntity
import app.obdscanner.data.db.TripEntity
import app.obdscanner.data.db.TripPointEntity
import app.obdscanner.data.export.CsvExporter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class PeriodData(val from: Long, val to: Long, val trips: List<TripEntity>, val stops: List<StopEntity>) {
    val totals get() = FuelTotals.of(trips, stops)
}

@OptIn(ExperimentalCoroutinesApi::class)
class TripsViewModel(private val c: AppContainer) : ViewModel() {
    private fun now(): Long =
        if (c.session.live.value?.simulated == true) c.session.simClock?.now() ?: System.currentTimeMillis() else System.currentTimeMillis()

    val weekMode = MutableStateFlow(false)
    val anchor = MutableStateFlow(Days.startOfDay(now()))

    private val vehicleId = c.settings.settings.map { it.activeVehicleId }

    val period: StateFlow<PeriodData?> = combine(vehicleId, anchor, weekMode) { id, a, w -> Triple(id, a, w) }
        .flatMapLatest { (id, a, week) ->
            if (id == null) flowOf(null) else {
                val from = if (week) Days.startOfWeek(a) else a
                val to = Days.addDays(from, if (week) 7 else 1)
                combine(c.db.trips().observeRange(id, from, to), c.db.stops().observeRange(id, from, to)) { t, s -> PeriodData(from, to, t, s) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun shift(n: Int) { anchor.value = Days.addDays(anchor.value, if (weekMode.value) 7 * n else n) }
    fun today() { anchor.value = Days.startOfDay(now()) }

    fun trip(id: Long) = c.db.trips().observe(id)
    suspend fun points(tripId: Long): List<TripPointEntity> = c.db.trips().points(tripId)
    suspend fun stopsAround(t: TripEntity): Pair<StopEntity?, StopEntity?> {
        val stops = c.db.stops().range(t.vehicleId, t.startMs - 6 * 3_600_000, t.endMs + 6 * 3_600_000)
        val before = stops.lastOrNull { kotlin.math.abs(it.endMs - t.startMs) < 120_000 }
        val after = stops.firstOrNull { kotlin.math.abs(it.startMs - t.endMs) < 120_000 }
        return before to after
    }
    suspend fun delete(id: Long) = c.db.trips().delete(id)

    suspend fun csvAll(): String? {
        val id = c.settings.current().activeVehicleId ?: return null
        return CsvExporter.trips(c.db.trips().all(id), c.db.stops().all(id))
    }
}
