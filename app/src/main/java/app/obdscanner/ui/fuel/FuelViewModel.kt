package app.obdscanner.ui.fuel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.obdscanner.AppContainer
import app.obdscanner.data.db.FillUpEntity
import app.obdscanner.data.db.VehicleEntity
import app.obdscanner.domain.fuel.CalibrationSuggestion
import app.obdscanner.domain.fuel.ConsumptionInterval
import app.obdscanner.domain.fuel.FillUp
import app.obdscanner.domain.fuel.FillUpAnalyzer
import app.obdscanner.domain.odometer.Odometer
import app.obdscanner.domain.odometer.OdometerCalibration
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class FuelState(
    val vehicle: VehicleEntity,
    val fillUps: List<FillUpEntity>,
    val intervals: List<ConsumptionInterval>,
    val suggestion: CalibrationSuggestion?,
    val odometerKm: Double?,
    /** How this car's fuel was estimated on its most recent trip (null before the first trip). */
    val lastMethod: app.obdscanner.domain.fuel.FuelMethod?,
)

@OptIn(ExperimentalCoroutinesApi::class)
class FuelViewModel(private val c: AppContainer) : ViewModel() {

    val state: StateFlow<FuelState?> = c.settings.settings.map { it.activeVehicleId }
        .flatMapLatest { id -> if (id == null) flowOf(null) else c.db.vehicles().observe(id) }
        .flatMapLatest { v -> if (v == null) flowOf(null to emptyList()) else c.db.fillUps().observe(v.id).map { v to it } }
        .mapLatest { (v, list) -> v?.let { build(it, list) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private suspend fun build(v: VehicleEntity, list: List<FillUpEntity>): FuelState {
        val trips = c.db.trips().all(v.id)
        val stops = c.db.stops().all(v.id)
        fun est(from: Long, to: Long): Double? {
            val t = trips.filter { it.startMs in from until to }
            val s = stops.filter { it.startMs in from until to }
            if (t.isEmpty()) return null
            // Each record stores litres with the factor that applied then; re-express them with the current factor.
            val cur = v.fuelCalibrationFactor
            return t.sumOf { it.drivingFuelL / it.fuelFactor * cur } + s.sumOf { it.fuelL / it.fuelFactor * cur }
        }
        fun km(from: Long, to: Long) = trips.filter { it.startMs in from until to }.sumOf { it.distanceKm }
        val fills = list.map { FillUp(it.id, it.timeMs, it.liters, it.totalCost, it.odometerKm, it.fullTank) }
        val intervals = FillUpAnalyzer.intervals(fills, ::est)
        val suggestion = FillUpAnalyzer.suggest(intervals, v.fuelCalibrationFactor, ::km)
        val odo = if (v.odoDashKm != null && v.odoCounterAtCalibrationKm != null) {
            Odometer.currentKm(OdometerCalibration(v.odoDashKm, v.odoCounterAtCalibrationKm, v.odoCalibratedAtMs ?: 0), v.distanceCounterKm)
        } else null
        val lastMethod = trips.lastOrNull()?.let { runCatching { app.obdscanner.domain.fuel.FuelMethod.valueOf(it.fuelMethod) }.getOrNull() }
        return FuelState(v, list, intervals.reversed(), suggestion, odo, lastMethod)
    }

    fun save(f: FillUpEntity) = viewModelScope.launch {
        if (f.id == 0L) c.db.fillUps().insert(f) else c.db.fillUps().update(f)
    }

    fun delete(id: Long) = viewModelScope.launch { c.db.fillUps().delete(id) }

    fun setFactor(v: VehicleEntity, factor: Double) = viewModelScope.launch {
        c.db.vehicles().update(v.copy(fuelCalibrationFactor = factor.coerceIn(0.5, 1.6), fuelCalibrated = true))
        c.session.restart()
    }

    fun setPrice(v: VehicleEntity, perLiter: Double) = viewModelScope.launch {
        c.db.vehicles().update(v.copy(fuelPricePerLiter = perLiter))
        c.session.restart()
    }
}
