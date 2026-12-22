package app.obdscanner.obd.readiness

/** Readiness monitors as defined by SAE J1979 PID 01 / PID 41. */
enum class Monitor(val continuous: Boolean) {
    MISFIRE(true), FUEL_SYSTEM(true), COMPONENTS(true),
    // Spark ignition (gasoline)
    CATALYST(false), HEATED_CATALYST(false), EVAP(false), SECONDARY_AIR(false),
    GPF_OR_AC(false), O2_SENSOR(false), O2_HEATER(false), EGR_VVT(false),
    // Compression ignition (diesel)
    NMHC_CATALYST(false), NOX_SCR(false), BOOST_PRESSURE(false), EXHAUST_GAS_SENSOR(false), PM_FILTER(false),
}

data class MonitorState(val monitor: Monitor, val available: Boolean, val complete: Boolean)

data class ReadinessStatus(
    val milOn: Boolean,
    val storedDtcCount: Int,
    val compressionIgnition: Boolean,
    val monitors: List<MonitorState>,
) {
    val supported: List<MonitorState> get() = monitors.filter { it.available }
    val incomplete: List<MonitorState> get() = supported.filter { !it.complete }
}

object ReadinessDecoder {

    private val sparkBits = listOf(
        Monitor.CATALYST, Monitor.HEATED_CATALYST, Monitor.EVAP, Monitor.SECONDARY_AIR,
        Monitor.GPF_OR_AC, Monitor.O2_SENSOR, Monitor.O2_HEATER, Monitor.EGR_VVT,
    )
    private val dieselBits = listOf(
        Monitor.NMHC_CATALYST, Monitor.NOX_SCR, null, Monitor.BOOST_PRESSURE,
        null, Monitor.EXHAUST_GAS_SENSOR, Monitor.PM_FILTER, Monitor.EGR_VVT,
    )

    /**
     * Merges answers from several ECUs (e.g. engine + transmission both answer 0101), per SAE J1979:
     * a monitor is supported if ANY ECU supports it, and complete only if EVERY ECU that supports it reports it
     * complete. The MIL is on if any ECU commands it; stored DTC counts add up. The spark/diesel layout comes from the
     * ECU that reports the most monitors (normally the engine ECU), and only ECUs of that type are merged for the
     * non-continuous monitors. Returns null for no answers.
     */
    fun merge(answers: List<IntArray>): ReadinessStatus? {
        if (answers.isEmpty()) return null
        val decoded = answers.map { decode(it) }
        val primary = decoded.maxBy { it.supported.size }
        val sameType = decoded.filter { it.compressionIgnition == primary.compressionIgnition }
        val merged = primary.monitors.map { m ->
            val pool = if (m.monitor.continuous) decoded else sameType
            val states = pool.mapNotNull { st -> st.monitors.firstOrNull { it.monitor == m.monitor && it.available } }
            MonitorState(m.monitor, available = states.isNotEmpty(), complete = states.all { it.complete })
        }
        return ReadinessStatus(
            milOn = decoded.any { it.milOn },
            storedDtcCount = decoded.sumOf { it.storedDtcCount },
            compressionIgnition = primary.compressionIgnition,
            monitors = merged,
        )
    }

    /** [d] = the 4 data bytes A..D of PID 0x01 (or 0x41, where A is always 0). */
    fun decode(d: IntArray): ReadinessStatus {
        require(d.size >= 4)
        val (a, b, c, dd) = d
        val diesel = b and 0x08 != 0
        val list = mutableListOf<MonitorState>()
        listOf(Monitor.MISFIRE, Monitor.FUEL_SYSTEM, Monitor.COMPONENTS).forEachIndexed { i, m ->
            list += MonitorState(m, available = b and (1 shl i) != 0, complete = b and (1 shl (i + 4)) == 0)
        }
        val bits = if (diesel) dieselBits else sparkBits
        bits.forEachIndexed { i, m ->
            if (m != null) list += MonitorState(m, available = c and (1 shl i) != 0, complete = dd and (1 shl i) == 0)
        }
        return ReadinessStatus(milOn = a and 0x80 != 0, storedDtcCount = a and 0x7F, compressionIgnition = diesel, monitors = list)
    }
}
