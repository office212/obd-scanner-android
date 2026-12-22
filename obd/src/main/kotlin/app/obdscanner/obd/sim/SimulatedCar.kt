package app.obdscanner.obd.sim

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * A simple but physically plausible gasoline car driven through a repeating scenario:
 * cold start and warm-up idle, city driving with traffic lights, a traffic jam, highway,
 * a long work stop with the engine idling, more city driving, then parking with the ignition off.
 *
 * It has a stored DTC (P0171, system too lean) with matching positive fuel trims and a freeze frame,
 * so diagnostics, insights and readiness screens all have something real to show.
 */
class SimulatedCar(private val clock: SimClock, startLat: Double = 40.7484, startLon: Double = -73.9857) {

    // ---- Public state (SI-ish units used by the emulator) ----
    var engineOn = true; private set
    var ignitionOn = true; private set
    var speedKmh = 0.0; private set
    var accelMs2 = 0.0; private set
    var rpm = 1150.0; private set
    var throttlePct = 0.0; private set
    var loadPct = 0.0; private set
    var mafGs = 0.0; private set
    var mapKpa = 101.0; private set
    var coolantC = AMBIENT_C; private set
    var intakeC = AMBIENT_C; private set
    var fuelLevelPct = 48.0; private set
    var batteryV = 12.5; private set
    var o2Volts = 0.1; private set
    var stftPct = 0.0; private set
    var ltftPct = 11.0; private set
    var fuelSystemStatus = 0; private set
    var runTimeS = 0.0; private set
    var timingAdv = 10.0; private set
    var lat = startLat; private set
    var lon = startLon; private set
    var headingDeg = 30.0; private set
    var distanceSinceClearKm = 1834.0; private set
    var warmupsSinceClear = 41; private set

    // ---- Diagnostics ----
    val vin = "1SMXY2CA7RZ000042"
    var storedDtcs: MutableList<String> = mutableListOf("P0171"); private set
    var pendingDtcs: MutableList<String> = mutableListOf(); private set
    var permanentDtcs: MutableList<String> = mutableListOf("P0171"); private set
    var readinessCleared = false; private set
    var freezeFrameValid = true; private set

    /** Freeze frame captured when P0171 was set. */
    val freezeFrame = mapOf(
        0x03 to 2.0, 0x04 to 38.0, 0x05 to 91.0, 0x06 to 6.3, 0x07 to 14.1, 0x0B to 46.0,
        0x0C to 2210.0, 0x0D to 72.0, 0x0F to 24.0, 0x10 to 11.8, 0x11 to 19.0,
    )

    // ---- Scenario ----
    private sealed interface Step
    private data class EngineOn(val note: String) : Step
    private data class Idle(val seconds: Double) : Step
    private data class DriveTo(val kmh: Double, val accel: Double) : Step
    private data class Cruise(val seconds: Double) : Step
    private data class Stop(val decel: Double) : Step
    private data class EngineOff(val seconds: Double) : Step
    private data class Turn(val degrees: Double) : Step

    private val scenario: List<Step> = listOf(
        EngineOn("cold start"),
        Idle(40.0),
        DriveTo(40.0, 1.2), Cruise(25.0), Stop(1.6), Idle(25.0), Turn(90.0),
        DriveTo(50.0, 1.5), Cruise(30.0), Stop(4.8), Idle(35.0), // harsh braking at a yellow light
        DriveTo(35.0, 1.2), Cruise(10.0), Stop(1.5), Idle(15.0), // traffic jam
        DriveTo(15.0, 0.8), Cruise(8.0), Stop(1.0), Idle(50.0), // jam, still a short stop
        Turn(-90.0),
        DriveTo(60.0, 3.8), Cruise(20.0), // harsh acceleration onto the ramp
        DriveTo(100.0, 1.0), Cruise(150.0), DriveTo(50.0, 0.8), Cruise(30.0), Turn(45.0), Stop(1.5),
        Idle(240.0), // long work stop with the engine idling
        Turn(180.0),
        DriveTo(45.0, 1.3), Cruise(40.0), Stop(1.5), Idle(20.0), Turn(-90.0),
        DriveTo(40.0, 1.2), Cruise(30.0), Stop(1.4),
        EngineOff(45.0),
    )
    private val loopStart = 2 // after a warm restart, skip the cold idle
    // The scenario begins with the engine already cranked (cold start), so the first query finds the car on.
    private var stepIndex = 1
    private var stepElapsed = 0.0
    private var lastSimMs = clock.now()
    private var simSeconds = 0.0

    @Synchronized
    fun advance() {
        val now = clock.now()
        var dtTotal = (now - lastSimMs) / 1000.0
        lastSimMs = now
        // Cap catch-up so a paused app does not fast-forward through half the scenario.
        dtTotal = min(dtTotal, 30.0)
        while (dtTotal > 0) {
            val dt = min(0.1, dtTotal)
            step(dt)
            dtTotal -= dt
        }
    }

    /** Driver switched the car off (ignition off) and left it: overrides the scenario until cleared. */
    @Volatile var parked: Boolean = false

    private fun step(dt: Double) {
        simSeconds += dt
        if (parked) {
            engineOn = false; ignitionOn = false; speedKmh = 0.0; accelMs2 = 0.0
            updatePowertrain(dt)
            return
        }
        val s = scenario[stepIndex]
        stepElapsed += dt
        var targetAccel = 0.0
        var done = false
        when (s) {
            is EngineOn -> {
                engineOn = true; ignitionOn = true; runTimeS = 0.0
                if (coolantC < 60) warmupsSinceClear++
                done = true
            }
            is Idle -> { targetAccel = if (speedKmh > 0) -2.0 else 0.0; done = stepElapsed >= s.seconds }
            is DriveTo -> {
                val diff = s.kmh - speedKmh
                targetAccel = if (diff > 0) min(s.accel, diff / 3.6 / dt) else max(-s.accel, diff / 3.6 / dt)
                done = abs(diff) < 0.5
            }
            is Cruise -> { targetAccel = 0.15 * sin(simSeconds / 4.0); done = stepElapsed >= s.seconds }
            is Stop -> { targetAccel = -min(s.decel, speedKmh / 3.6 / dt); done = speedKmh <= 0.01 }
            is Turn -> { headingDeg = (headingDeg + s.degrees + 360) % 360; done = true }
            is EngineOff -> {
                engineOn = false; ignitionOn = false; speedKmh = 0.0
                done = stepElapsed >= s.seconds
            }
        }
        accelMs2 = targetAccel
        speedKmh = max(0.0, speedKmh + targetAccel * 3.6 * dt)
        if (s is DriveTo && done) speedKmh = s.kmh
        updatePowertrain(dt)
        moveGps(dt)
        if (done) {
            stepElapsed = 0.0
            stepIndex++
            if (stepIndex >= scenario.size) {
                stepIndex = 0
                // Warm restart after parking: skip cold idle unless the engine cooled down.
                scenarioRestart()
            }
        }
    }

    private fun scenarioRestart() {
        engineOn = true; ignitionOn = true; runTimeS = 0.0
        stepIndex = if (coolantC > 50) loopStart else 0
    }

    private fun updatePowertrain(dt: Double) {
        if (!engineOn) {
            rpm = 0.0; throttlePct = 0.0; loadPct = 0.0; mafGs = 0.0; mapKpa = 101.0
            batteryV = 12.45 + 0.05 * sin(simSeconds)
            coolantC -= dt * 0.015 * (coolantC - AMBIENT_C) / 10.0
            intakeC += (AMBIENT_C + 6 - intakeC) * dt * 0.01
            fuelSystemStatus = 0; o2Volts = 0.0; stftPct = 0.0
            return
        }
        runTimeS += dt
        val v = speedKmh / 3.6
        // Road load: inertia + rolling resistance + aerodynamic drag.
        val force = MASS_KG * accelMs2 + 0.012 * MASS_KG * 9.81 + 0.5 * 1.2 * 0.68 * v * v
        val powerW = force * v
        val fuelCut = accelMs2 < -0.3 && speedKmh > 20
        // Gear model (automatic).
        val ratios = doubleArrayOf(110.0, 65.0, 45.0, 34.0, 27.0, 21.0)
        val idleRpm = if (coolantC < 40) 1150.0 else if (coolantC < 70) 950.0 else 720.0
        var gearRpm = idleRpm
        if (speedKmh > 1) {
            var g = 0
            while (g < ratios.size - 1 && speedKmh * ratios[g] > (if (accelMs2 > 2.5) 3600.0 else 2300.0)) g++
            gearRpm = max(idleRpm, speedKmh * ratios[g])
        }
        rpm = rpm + (gearRpm - rpm) * min(1.0, dt * 4)
        val maxPower = 110_000.0 * min(1.0, rpm / 5500.0)
        val p = max(0.0, powerW)
        throttlePct = if (fuelCut) 0.0 else (if (speedKmh < 1) 3.0 else 6.0) + 82.0 * p / maxPower
        loadPct = if (fuelCut) 12.0 else min(100.0, 20.0 + 75.0 * p / maxPower)
        mapKpa = if (fuelCut) 22.0 else min(100.0, 29.0 + 70.0 * p / maxPower)
        // Fuel: brake power / efficiency + friction/idle power, LHV 43 kJ/g.
        val coldPenalty = if (coolantC < 60) 1.0 + (60 - coolantC) / 60.0 * 0.6 else 1.0
        val frictionW = (4_200.0 + rpm * 2.2) * coldPenalty
        val fuelGs = if (fuelCut) 0.0 else (p / 0.27 + frictionW) / 43_000.0
        val closedLoop = coolantC >= 45 && !fuelCut
        fuelSystemStatus = when {
            fuelCut -> 4
            !closedLoop -> 1
            else -> 2
        }
        val wave = sin(2 * PI * 1.1 * simSeconds)
        stftPct = if (closedLoop) 3.0 + 3.0 * wave else 0.0
        o2Volts = if (closedLoop) 0.45 + 0.38 * sin(2 * PI * 1.1 * simSeconds + 1.0) else if (fuelCut) 0.05 else 0.12
        val totalTrim = (stftPct + ltftPct) / 100.0
        // The ECU adds trim fuel on top of what MAF predicts: air = fuel * AFR / (1 + trim).
        val airGs = if (fuelCut) 1.0 + rpm / 2500.0 else fuelGs * STOICH_AFR / (1 + totalTrim)
        mafGs = mafGs + (airGs - mafGs) * min(1.0, dt * 5)
        fuelLevelPct = max(3.0, fuelLevelPct - fuelGs * dt / FUEL_DENSITY_G_PER_L / TANK_L * 100.0)
        batteryV = 14.25 + 0.08 * sin(simSeconds / 7.0)
        timingAdv = if (fuelCut) 25.0 else 8.0 + 20.0 * (1 - loadPct / 100.0)
        // Coolant warms with heat rejected, thermostat holds ~90 °C.
        val heatKw = fuelGs * 43.0 * 0.3
        if (coolantC < 88) coolantC += dt * (0.10 + 0.012 * heatKw)
        else coolantC += (90.5 - coolantC) * dt * 0.05 + 0.2 * sin(simSeconds / 30.0) * dt
        intakeC += ((AMBIENT_C + if (speedKmh < 10) 14 else 4) - intakeC) * dt * 0.01
        distanceSinceClearKm += v * dt / 1000.0
    }

    private fun moveGps(dt: Double) {
        val meters = speedKmh / 3.6 * dt
        if (meters <= 0) return
        val rad = headingDeg * PI / 180
        lat += meters * cos(rad) / 111_320.0
        lon += meters * sin(rad) / (111_320.0 * cos(lat * PI / 180))
    }

    // ---- Mode 04 ----
    @Synchronized
    fun clearDiagnostics() {
        storedDtcs.clear(); pendingDtcs.clear()
        // Permanent codes stay until the monitor passes on its own (as in a real car).
        readinessCleared = true
        freezeFrameValid = false
        distanceSinceClearKm = 0.0
        warmupsSinceClear = 0
    }

    val milOn: Boolean get() = storedDtcs.isNotEmpty()

    companion object {
        const val AMBIENT_C = 8.0
        const val MASS_KG = 1550.0
        const val TANK_L = 55.0
        const val STOICH_AFR = 14.7
        const val FUEL_DENSITY_G_PER_L = 740.0
    }
}
