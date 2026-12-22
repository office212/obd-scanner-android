package app.obdscanner.ui.diagnostics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.obdscanner.AppContainer
import app.obdscanner.data.db.DtcSnapshotEntity
import app.obdscanner.data.db.ObservationEntity
import app.obdscanner.data.db.WriteLogEntity
import app.obdscanner.obd.readiness.ReadinessStatus
import app.obdscanner.session.DiagnosticResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface ClearState {
    data object Idle : ClearState
    data object Confirming : ClearState
    data object Working : ClearState
    data class Done(val ok: Boolean, val message: String) : ClearState
}

@OptIn(ExperimentalCoroutinesApi::class)
class DiagnosticsViewModel(private val c: AppContainer) : ViewModel() {
    val kb get() = c.dtcKnowledge

    val result = MutableStateFlow<DiagnosticResult?>(null)
    val busy = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
    val clear = MutableStateFlow<ClearState>(ClearState.Idle)
    val readiness = MutableStateFlow<Pair<ReadinessStatus?, ReadinessStatus?>?>(null)

    private val vehicleId = c.settings.settings.map { it.activeVehicleId }

    val snapshots: StateFlow<List<DtcSnapshotEntity>> = vehicleId.flatMapLatest { id -> if (id == null) flowOf(emptyList()) else c.db.diagnostics().observeSnapshots(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val writes: StateFlow<List<WriteLogEntity>> = vehicleId.flatMapLatest { id -> if (id == null) flowOf(emptyList()) else c.db.diagnostics().observeWrites(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val observations: StateFlow<List<ObservationEntity>> = vehicleId.flatMapLatest { id -> if (id == null) flowOf(emptyList()) else c.db.diagnostics().observeObservations(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun scan() = viewModelScope.launch {
        busy.value = true; error.value = null
        try {
            val r = c.session.readDiagnostics()
            result.value = r
            readiness.value = r.readiness to r.readinessThisCycle
        } catch (e: Exception) {
            error.value = errorText(e)
        } finally { busy.value = false }
    }

    fun readReadiness() = viewModelScope.launch {
        busy.value = true; error.value = null
        try { readiness.value = c.session.readReadiness() } catch (e: Exception) { error.value = errorText(e) } finally { busy.value = false }
    }

    /** "" = not connected (shown as the localized "connect first" text); otherwise a short technical detail. */
    private fun errorText(e: Exception): String =
        if (e is IllegalStateException && e.message == "Not connected") "" else (e.message ?: e.javaClass.simpleName)

    fun askClear() { clear.value = ClearState.Confirming }
    fun cancelClear() { clear.value = ClearState.Idle }

    /** Only reachable from the confirmation dialog with the checkbox ticked. */
    fun confirmClear() = viewModelScope.launch {
        clear.value = ClearState.Working
        clear.value = try {
            val r = c.session.clearCodes()
            if (r.isOk) {
                result.value = null
                scan()
                ClearState.Done(true, "")
            } else ClearState.Done(false, r.status.name + " " + r.text)
        } catch (e: Exception) {
            ClearState.Done(false, e.message ?: e.javaClass.simpleName)
        }
    }
}
