package app.obdscanner.ui

import android.app.Application
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.obdscanner.AppContainer
import app.obdscanner.ObdApp
import app.obdscanner.data.db.VehicleEntity
import app.obdscanner.data.settings.AppSettings
import app.obdscanner.service.ObdService
import app.obdscanner.session.ConnectionState
import app.obdscanner.ui.format.Fmt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

val LocalFmt = staticCompositionLocalOf<Fmt> { error("Fmt not provided") }

/** App-wide state shared by all screens. */
@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(app: Application) : AndroidViewModel(app) {
    val container: AppContainer = (app as ObdApp).container
    val session = container.session

    val settings: StateFlow<AppSettings?> = container.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val connection: StateFlow<ConnectionState> = session.state
    val live = session.live
    val vehicles: StateFlow<List<VehicleEntity>> = container.db.vehicles().observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val activeVehicle: StateFlow<VehicleEntity?> = container.settings.settings.map { it.activeVehicleId }
        .flatMapLatest { id -> if (id == null) flowOf(null) else container.db.vehicles().observe(id) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val unmatchedVin = session.unmatchedVin

    fun connect() {
        ObdService.start(getApplication())
        session.connect()
    }

    fun disconnect() = session.disconnect()

    fun updateSettings(transform: (AppSettings) -> AppSettings) = viewModelScope.launch {
        val before = container.settings.current()
        container.settings.update(transform)
        val after = container.settings.current()
        if (before.simulatorSpeed != after.simulatorSpeed) session.setSimulationSpeed(after.simulatorSpeed)
        if (before.simulator != after.simulator || before.host != after.host || before.port != after.port) session.restart()
    }

    fun selectVehicle(id: Long) = viewModelScope.launch {
        container.settings.update { it.copy(activeVehicleId = id) }
        session.restart()
    }

    fun linkVin(vehicleId: Long) = viewModelScope.launch { session.linkVin(vehicleId) }

    fun createVehicleForVin(year: Int?) = viewModelScope.launch {
        val vin = session.unmatchedVin.value?.vin ?: return@launch
        val id = container.db.vehicles().insert(
            VehicleEntity(name = getApplication<android.app.Application>().getString(app.obdscanner.R.string.default_vin_vehicle_name, vin.takeLast(4)), year = year),
        )
        session.linkVin(id)
    }

    fun dismissVin() = session.dismissVin()
}

/** Factory for screen view models that need the container. */
inline fun <reified VM : ViewModel> containerFactory(crossinline create: (AppContainer) -> VM): ViewModelProvider.Factory =
    viewModelFactory { initializer { create((this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as ObdApp).container) } }
