package app.obdscanner.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.obdscanner.AppContainer
import app.obdscanner.ui.trips.Days
import app.obdscanner.ui.trips.FuelTotals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModel(private val c: AppContainer) : ViewModel() {

    /** Saved trips/stops of today (simulator: the simulated clock's today). */
    val today: StateFlow<FuelTotals> = combine(
        c.settings.settings.map { it.activeVehicleId }.distinctUntilChanged(),
        c.session.live.map { it?.simulated == true }.distinctUntilChanged(),
    ) { id, sim -> id to sim }
        .flatMapLatest { (id, sim) ->
            if (id == null) flowOf(FuelTotals()) else {
                val now = if (sim) c.session.simClock?.now() ?: System.currentTimeMillis() else System.currentTimeMillis()
                val from = Days.startOfDay(now)
                val to = Days.addDays(from, 1)
                combine(c.db.trips().observeRange(id, from, to), c.db.stops().observeRange(id, from, to)) { t, s -> FuelTotals.of(t, s) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FuelTotals())
}
