package app.obdscanner.domain.readiness

import app.obdscanner.obd.readiness.MonitorState
import app.obdscanner.obd.readiness.ReadinessStatus

enum class InspectionOutlook {
    /** Monitors are ready enough and the MIL is off. */
    LIKELY_READY,
    /** Too many non-continuous monitors are incomplete for this model year. */
    NOT_READY,
    /** The check engine light is commanded on: an OBD inspection fails regardless of readiness. */
    MIL_ON,
}

data class EmissionsVerdict(
    val outlook: InspectionOutlook,
    val allowedIncomplete: Int,
    val incomplete: List<MonitorState>,
    /** True if the model year was unknown and the stricter 2001+ rule was assumed. */
    val modelYearAssumed: Boolean,
)

/**
 * New York State OBD inspection readiness rule (NYVIP, per nyvip3.com "Ready vs Not Ready"):
 * model year 1996–2000 may have up to 2 incomplete monitors, 2001 and newer up to 1.
 * Continuous monitors (misfire, fuel system, components) always count as ready and unsupported monitors
 * do not count. This is guidance only; the inspection station decides.
 */
object EmissionsAdvisor {
    fun newYork(status: ReadinessStatus, modelYear: Int?): EmissionsVerdict {
        val allowed = if (modelYear != null && modelYear in 1996..2000) 2 else 1
        val incomplete = status.incomplete.filter { !it.monitor.continuous }
        val outlook = when {
            status.milOn -> InspectionOutlook.MIL_ON
            incomplete.size > allowed -> InspectionOutlook.NOT_READY
            else -> InspectionOutlook.LIKELY_READY
        }
        return EmissionsVerdict(outlook, allowed, incomplete, modelYear == null)
    }
}
