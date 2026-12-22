package app.obdscanner.session

import app.obdscanner.domain.eco.ColdEngineAdvice
import app.obdscanner.domain.eco.ConsumptionLevel
import app.obdscanner.domain.eco.HarshEvent
import app.obdscanner.domain.eco.TripScore
import app.obdscanner.domain.fuel.FuelMethod
import app.obdscanner.domain.guardian.GuardianAlert
import app.obdscanner.domain.insight.Observation
import app.obdscanner.domain.trip.SegmenterState
import app.obdscanner.obd.pid.Pid

/**
 * How the link to the CAR (not the adapter) is doing.
 * RECOVERING: the car stopped answering; re-searching the protocol / resetting the adapter.
 * LOST_WHILE_RUNNING: still no answer, but the voltage says the engine is running: keep trying, keep the trip.
 * ENGINE_OFF: the engine was switched off (voltage dropped or it was not running): trip closed, calm waiting.
 */
enum class LinkHealth { OK, RECOVERING, LOST_WHILE_RUNNING, ENGINE_OFF }

/** Everything the live screens need, recomputed every polling cycle. All values SI. */
data class LiveSnapshot(
    val timeMs: Long,
    val simulated: Boolean,
    val vehicleId: Long,
    val vehicleResponding: Boolean,
    val engineRunning: Boolean,
    val values: Map<Pid, Double>,
    val batteryV: Double?,
    val fuelLph: Double,
    val fuelMethod: FuelMethod,
    val fuelCalibrated: Boolean,
    /** L/100 km right now; null when nearly stopped. */
    val instantLper100: Double?,
    val segment: SegmenterState,
    val tripScore: TripScore,
    val level: ConsumptionLevel?,
    val coldAdvice: ColdEngineAdvice?,
    val alerts: List<GuardianAlert>,
    val lastHarsh: HarshEvent?,
    val observations: List<Observation>,
    val cycleMs: Long,
    val polledPidCount: Int,
    val longStopThresholdMs: Long,
    val pricePerLiter: Double?,
    val linkHealth: LinkHealth = LinkHealth.OK,
    val recoveryAttempts: Int = 0,
) {
    fun v(pid: Pid): Double? = values[pid]
    val speedKmh: Double get() = values[Pid.SPEED] ?: 0.0
    /** The car's own module voltage (PID 42) when available; otherwise the adapter's reading, which often reads low. */
    val voltage: Double? get() = values[Pid.CONTROL_MODULE_VOLTAGE] ?: batteryV
    val voltageFromAdapter: Boolean get() = values[Pid.CONTROL_MODULE_VOLTAGE] == null && batteryV != null
}
