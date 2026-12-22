package app.obdscanner.obd.sim

/**
 * Simulation time. Runs [speedFactor] times faster than the wall clock so long scenarios
 * (e.g. a 4 minute work stop) can be tested quickly. Timestamps produced in simulator mode are
 * simulated and are stored only under the dedicated simulator vehicle profile.
 */
class SimClock(
    @Volatile var speedFactor: Double = 1.0,
    private val wall: () -> Long = System::currentTimeMillis,
) {
    private val startWall = wall()
    private var anchorWall = startWall
    private var anchorSim = startWall

    @Synchronized
    fun now(): Long = anchorSim + ((wall() - anchorWall) * speedFactor).toLong()

    @Synchronized
    fun changeSpeed(factor: Double) {
        val n = now()
        anchorWall = wall()
        anchorSim = n
        speedFactor = factor
    }
}
