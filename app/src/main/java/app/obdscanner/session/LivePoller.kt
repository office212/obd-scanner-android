package app.obdscanner.session

import app.obdscanner.data.db.VehicleEntity
import app.obdscanner.domain.eco.CoachSample
import app.obdscanner.domain.eco.ColdEngineAdvice
import app.obdscanner.domain.eco.ColdEngineAdvisor
import app.obdscanner.domain.eco.ConsumptionLevel
import app.obdscanner.domain.eco.EcoCoach
import app.obdscanner.domain.eco.HarshEvent
import app.obdscanner.domain.eco.TripScore
import app.obdscanner.domain.fuel.EngineInputs
import app.obdscanner.domain.fuel.FuelMethod
import app.obdscanner.domain.fuel.FuelRate
import app.obdscanner.domain.fuel.FuelRateEstimator
import app.obdscanner.domain.fuel.FuelSpec
import app.obdscanner.domain.fuel.FuelType
import app.obdscanner.domain.guardian.EngineGuardian
import app.obdscanner.domain.guardian.GuardianAlert
import app.obdscanner.domain.guardian.GuardianInputs
import app.obdscanner.domain.insight.FuelThiefDetector
import app.obdscanner.domain.insight.InsightSample
import app.obdscanner.domain.trip.DriveSample
import app.obdscanner.domain.trip.SegmentEvent
import app.obdscanner.domain.trip.SegmenterConfig
import app.obdscanner.domain.trip.SegmenterState
import app.obdscanner.domain.trip.TripEndReason
import app.obdscanner.domain.trip.TripSegmenter
import app.obdscanner.location.LocationSource
import app.obdscanner.obd.ObdClient
import app.obdscanner.obd.elm.ElmStatus
import app.obdscanner.obd.pid.Pid
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * The live polling loop. One instance lives for a whole drive: it survives CAN drops (recovered in place) and
 * WiFi/TCP reconnects ([attach] hands it the new client), so a trip with drops stays one trip.
 *
 * Polling strategy, gentle on cheap clone adapters (the reference iCar2 lost the car after ~3 minutes at ~20 requests/s):
 * - Exactly one request at a time, at most one every [REQUEST_SPACING_MS] (about 4 per second, including ATRV).
 * - Only what the screens use, each at its own interval: speed ~1.3/s, RPM and airflow/manifold pressure ~1/s,
 *   throttle and fuel status every 2 s, temperatures and trims every 5 s, fuel level every 30 s.
 *   The most overdue PID goes next, so everything stays staggered.
 * - No immediate retries for live reads: a failed read just waits for its next turn.
 * - A PID that keeps answering NO DATA is rested for 30 s.
 * - Every request goes through the session's serialized queue; diagnostics and the terminal wait their turn.
 *
 * When the car stops answering while the adapter still talks to us, see [attemptRecovery].
 */
class LivePoller(
    client: ObdClient,
    private val vehicle: VehicleEntity,
    private val simulated: Boolean,
    private val clock: () -> Long,
    private val location: LocationSource,
    private val recorder: TripSink,
    private val onSnapshot: (LiveSnapshot) -> Unit,
    private val onHarsh: (HarshEvent) -> Unit = {},
) {
    private var client: ObdClient = client
    private var polled: List<Pid> = planFor(client)

    private val nextDue = mutableMapOf<Pid, Long>()
    private val misses = mutableMapOf<Pid, Int>()
    private val values = mutableMapOf<Pid, Double>()
    private var batteryV: Double? = null
    private var nextBatteryMs = 0L
    private var lastO2BurstMs = 0L

    private val fuelType = runCatching { FuelType.valueOf(vehicle.fuelType) }.getOrDefault(FuelType.GASOLINE)
    private val estimator = FuelRateEstimator(
        FuelSpec(fuelType, vehicle.engineLiters, vehicle.volumetricEfficiency, vehicle.fuelCalibrationFactor),
    )
    private val thresholdMs = vehicle.longStopThresholdSec * 1000L
    private val segmenter = TripSegmenter(SegmenterConfig(longStopThresholdMs = thresholdMs))
    private val coach = EcoCoach()
    private val cold = ColdEngineAdvisor()
    private val guardian = EngineGuardian()
    private val detector = FuelThiefDetector()
    private var lastMethod = FuelMethod.NONE
    private var lastHarsh: HarshEvent? = null
    private var coldAdvice: ColdEngineAdvice? = null
    private var coldAdviceUntil = 0L
    private var wasRunning = false
    private var lastRate: FuelRate? = null
    private var lastAlerts: List<GuardianAlert> = emptyList()
    private var lastLevel: ConsumptionLevel? = null

    // ---- Link health and recovery ----
    private var health = LinkHealth.OK
    private var coreMisses = 0
    private var recoveryAttempts = 0
    private var nextRecoveryMs = 0L
    private var lostAtMs = 0L
    private var runningAtLoss = false
    /** Adapter voltage (ATRV) last seen with the engine running. Adapters read low, so it is only compared with itself. */
    private var runningAdapterV: Double? = null
    private val runningReadings = ArrayDeque<Double>()
    private var lastSampleMs: Long? = null
    /** Next trip sample follows a drop: record the gap instead of integrating over it. */
    private var pendingGap = false
    private var drops = 0
    private var upSinceMs = clock()
    private var requestsAtUp = client.session.commandsSent

    private fun planFor(c: ObdClient): List<Pid> {
        val air = if (c.isSupported(Pid.MAF)) Pid.MAF else Pid.MAP
        return listOf(
            Pid.SPEED, Pid.RPM, air, Pid.ENGINE_FUEL_RATE, Pid.THROTTLE, Pid.FUEL_SYSTEM_STATUS, Pid.ENGINE_LOAD,
            Pid.COMMANDED_LAMBDA, Pid.INTAKE_TEMP, Pid.COOLANT_TEMP, Pid.STFT_B1, Pid.LTFT_B1, Pid.STFT_B2, Pid.LTFT_B2,
            Pid.FUEL_LEVEL, Pid.CONTROL_MODULE_VOLTAGE, Pid.AMBIENT_TEMP,
        ).distinct().filter { c.isSupported(it) }
    }

    private fun intervalMs(p: Pid): Long = when (p) {
        Pid.SPEED -> 750
        Pid.RPM, Pid.MAF, Pid.MAP, Pid.ENGINE_FUEL_RATE -> 1_000
        Pid.THROTTLE, Pid.FUEL_SYSTEM_STATUS -> 2_000
        Pid.ENGINE_LOAD, Pid.COMMANDED_LAMBDA -> 4_000
        Pid.INTAKE_TEMP, Pid.COOLANT_TEMP, Pid.STFT_B1, Pid.LTFT_B1, Pid.STFT_B2, Pid.LTFT_B2 -> 5_000
        Pid.FUEL_LEVEL -> 30_000
        else -> 10_000
    }

    suspend fun run() {
        location.start()
        try {
            while (true) {
                val start = System.currentTimeMillis()
                pollOnce()
                val spacing = if (health == LinkHealth.OK) REQUEST_SPACING_MS else 1_000L
                // Pacing is about the adapter, so it uses wall time (the simulator clock may run faster).
                delay((spacing - (System.currentTimeMillis() - start)).coerceAtLeast(10))
            }
        } finally {
            location.stop()
        }
    }

    val tripActive: Boolean get() = segmenter.state().tripActive

    /**
     * Hands the poller a fresh client after a WiFi/TCP reconnect; the trip continues with the gap recorded.
     * If the adapter was gone for longer than [MAX_GAP_MS], the old trip is closed at its last sample first.
     */
    suspend fun attach(newClient: ObdClient, now: Long = clock()) {
        val last = lastSampleMs
        if (wasRunning && last != null && now - last >= MAX_GAP_MS) {
            handle(segmenter.close(TripEndReason.DATA_GAP))
            recorder.recordObservations(detector.observations(last))
            wasRunning = false
            health = LinkHealth.ENGINE_OFF // no gap marking for the next drive
        }
        client.session.log.milestone("RECONNECTED after adapter drop #$drops")
        client = newClient
        polled = planFor(newClient)
        nextDue.clear()
        misses.clear()
        if (health != LinkHealth.ENGINE_OFF) pendingGap = true
        health = LinkHealth.OK
        coreMisses = 0
        recoveryAttempts = 0
        nextBatteryMs = 0
        upSinceMs = now
        requestsAtUp = newClient.session.commandsSent
    }

    /** The adapter connection itself is gone (WiFi/TCP): show it, keep the trip open. */
    fun adapterLost(reason: String) {
        val now = clock()
        newDrop(now, "adapter connection lost ($reason)")
        health = LinkHealth.RECOVERING
        values.clear()
        onSnapshot(snapshot(now, running = false, rate = null, alerts = emptyList()))
    }

    /** One request (or recovery step). Internal so tests can drive it with a fake clock. */
    internal suspend fun pollOnce() {
        val now = clock()
        closeIfGapTooLong(now)
        if (health != LinkHealth.OK) {
            if (now >= nextRecoveryMs) attemptRecovery(now)
            onSnapshot(snapshot(clock(), running = false, rate = null, alerts = emptyList()))
            return
        }
        if (now >= nextBatteryMs) {
            batteryV = client.readBatteryVoltage()
            nextBatteryMs = now + 10_000
            // Reference "engine running" voltage only while fresh RPM data shows it running (not merely believed).
            if ((values[Pid.RPM] ?: 0.0) > 300 && coreMisses == 0) batteryV?.let { v ->
                runningReadings.addLast(v)
                while (runningReadings.size > 6) runningReadings.removeFirst()
                // Highest of the last ~minute of running readings, so a sample taken just as the engine stops can't lower it.
                runningAdapterV = runningReadings.max()
            }
            return
        }
        val pid = polled
            .filter { (nextDue[it] ?: 0) <= now }
            .maxByOrNull { (now - (nextDue[it] ?: 0)).toDouble() / intervalMs(it) }
            ?: return
        nextDue[pid] = now + intervalMs(pid)
        val v = read(pid)
        if (pid == Pid.SPEED || pid == Pid.RPM) {
            if (v == null) coreMisses++ else coreMisses = 0
        }
        // The car went silent: bus errors from the adapter, or speed and RPM stop answering.
        if (client.busErrorsInRow >= 3 || coreMisses >= 4) {
            enterRecovery(now)
            return
        }
        // A trip sample needs BOTH a fresh speed and a fresh RPM: an unknown RPM (e.g. right after a recovery)
        // must never be mistaken for "engine off".
        if (v != null && pid == Pid.SPEED && values.containsKey(Pid.RPM)) {
            maybeO2Burst(now)
            process(clock())
        } else if (v != null) {
            onSnapshot(snapshot(clock(), wasRunning, lastRate, lastAlerts, lastLevel))
        }
    }

    private suspend fun read(pid: Pid): Double? {
        val v = client.readPid(pid)?.value
        if (v == null) {
            val m = (misses[pid] ?: 0) + 1
            misses[pid] = m
            if (m >= 5 && client.lastStatus == ElmStatus.NO_DATA && pid != Pid.SPEED && pid != Pid.RPM) {
                nextDue[pid] = clock() + 30_000
                misses[pid] = 0
            }
            values.remove(pid)
        } else {
            misses[pid] = 0
            values[pid] = v
        }
        return v
    }

    private fun newDrop(now: Long, what: String) {
        drops++
        val upS = (now - upSinceMs) / 1000.0
        val requests = client.session.commandsSent - requestsAtUp
        val rate = if (upS > 0) requests / upS else 0.0
        client.session.log.milestone(
            "DROP #$drops: $what after %.0f s since (re)connect, %d requests (%.1f/s), last status %s"
                .format(java.util.Locale.US, upS, requests, rate, client.lastStatus),
        )
    }

    /** The car stopped answering (CAN ERROR, NO DATA, ...) while the adapter still talks to us. */
    private fun enterRecovery(now: Long) {
        newDrop(now, "car stopped answering")
        health = LinkHealth.RECOVERING
        recoveryAttempts = 0
        nextRecoveryMs = now
        lostAtMs = now
        runningAtLoss = wasRunning
        values.clear()
        onSnapshot(snapshot(now, running = false, rate = null, alerts = emptyList()))
    }

    /**
     * Recovery ladder: protocol search, then adapter reset (inside [ObdClient.recover]). If the car still does not
     * answer, decide between "switched off" and "adapter lost the car": a running engine keeps the alternator
     * charging, so if the adapter's voltage stays near what it read with the engine running, the engine is most likely
     * still on and we keep trying (and keep the trip). A real switch-off settles into calm waiting.
     */
    private suspend fun attemptRecovery(now: Long) {
        recoveryAttempts++
        if (health == LinkHealth.ENGINE_OFF) {
            // Calm waiting for the engine to start: a cheap probe every 5 s for 2 minutes, then every 30 s;
            // a full re-init every 6th probe.
            if (client.readPid(Pid.RPM) != null || (recoveryAttempts % 6 == 0 && client.recover() != ObdClient.Recovery.FAILED)) {
                backToOk(now, "car answers again")
            } else {
                nextRecoveryMs = now + if (now - lostAtMs < 2 * 60_000) 5_000 else 30_000
            }
            return
        }
        val how = client.recover()
        if (how != ObdClient.Recovery.FAILED) {
            backToOk(now, if (how == ObdClient.Recovery.PROTOCOL_SEARCH) "protocol search" else "adapter reset")
            return
        }
        val v = client.readBatteryVoltage()
        batteryV = v
        val ref = runningAdapterV
        val engineOff = !runningAtLoss || (ref != null && v != null && v <= ref - 0.6)
        if (engineOff) {
            client.session.log.milestone(
                "DROP #$drops classified: engine off (adapter %s V, %s V while running)".format(java.util.Locale.US, v, ref),
            )
            health = LinkHealth.ENGINE_OFF
            closeTripForEngineOff()
            nextRecoveryMs = now + 5_000
        } else {
            health = LinkHealth.LOST_WHILE_RUNNING
            nextRecoveryMs = now + minOf(15_000L, 3_000L * recoveryAttempts)
        }
    }

    private fun backToOk(now: Long, how: String) {
        client.session.log.milestone("RECOVERED #$drops after %.0f s by %s".format(java.util.Locale.US, (now - lostAtMs) / 1000.0, how))
        if (health != LinkHealth.ENGINE_OFF) pendingGap = true
        health = LinkHealth.OK
        coreMisses = 0
        recoveryAttempts = 0
        nextBatteryMs = 0
        nextDue.clear()
        upSinceMs = now
        requestsAtUp = client.session.commandsSent
    }

    /** After 15 minutes without data the drive is over as far as we can honestly tell: close it at the last sample. */
    private suspend fun closeIfGapTooLong(now: Long) {
        val last = lastSampleMs ?: return
        if (health == LinkHealth.OK || !wasRunning || now - last < MAX_GAP_MS) return
        handle(segmenter.close(TripEndReason.DATA_GAP))
        recorder.recordObservations(detector.observations(last))
        wasRunning = false
        pendingGap = false
    }

    /** A genuine switch-off: end the trip at the last moment the car answered. */
    private suspend fun closeTripForEngineOff() {
        val last = lastSampleMs ?: return
        if (!wasRunning) return
        handle(segmenter.onSample(DriveSample(last + 1, 0.0, false, 0.0)))
        recorder.recordObservations(detector.observations(last))
        wasRunning = false
        pendingGap = false
    }

    private suspend fun process(t: Long) {
        val rpm = values[Pid.RPM]
        val speed = values[Pid.SPEED] ?: 0.0
        val running = rpm != null && rpm > 300
        val status = values[Pid.FUEL_SYSTEM_STATUS]?.toInt()

        if (running && !wasRunning) { detector.reset(); coach.resetTrip() }
        if (!running && wasRunning) recorder.recordObservations(detector.observations(t))
        wasRunning = running

        val rate = estimator.estimate(
            EngineInputs(
                rpm = rpm, speedKmh = speed, mafGs = values[Pid.MAF], mapKpa = values[Pid.MAP], intakeTempC = values[Pid.INTAKE_TEMP],
                fuelRateLph = values[Pid.ENGINE_FUEL_RATE], stftPct = values[Pid.STFT_B1], ltftPct = values[Pid.LTFT_B1],
                fuelSystemStatus = status, commandedLambda = values[Pid.COMMANDED_LAMBDA],
            ),
        )
        if (rate.method != FuelMethod.NONE) lastMethod = rate.method
        lastRate = rate
        val fix = location.current()
        val events = segmenter.onSample(
            DriveSample(t, speed, running, if (running) rate.litersPerHour else 0.0, fix?.lat, fix?.lon, afterGap = pendingGap),
        )
        pendingGap = false
        lastSampleMs = t
        handle(events)

        val coachSample = CoachSample(t, speed, rpm ?: 0.0, values[Pid.THROTTLE], rate.litersPerHour, status == 4)
        if (running) coach.onSample(coachSample)?.let { lastHarsh = it; onHarsh(it) }

        cold.evaluate(t, values[Pid.COOLANT_TEMP], rpm ?: 0.0, speed, values[Pid.THROTTLE])?.let {
            coldAdvice = it; coldAdviceUntil = t + 30_000
        }
        if (t > coldAdviceUntil) coldAdvice = null

        detector.onSample(InsightSample(t, running, speed, values[Pid.COOLANT_TEMP], values[Pid.STFT_B1], values[Pid.LTFT_B1], status, values[Pid.AMBIENT_TEMP]))

        val seg = segmenter.state()
        val tripL100 = if (seg.tripDistanceKm > 0.5) seg.tripDrivingFuelL / seg.tripDistanceKm * 100 else null
        lastAlerts = guardian.evaluate(
            // Voltage alerts only from the car's own reading (PID 42): adapter ATRV readings are often low.
            GuardianInputs(t, running, values[Pid.COOLANT_TEMP], values[Pid.CONTROL_MODULE_VOLTAGE], values[Pid.FUEL_LEVEL], vehicle.tankLiters, tripL100),
        )
        lastLevel = if (running) EcoCoach.level(coachSample, tripL100) else null
        onSnapshot(snapshot(t, running, rate, lastAlerts, lastLevel, speed))
    }

    private fun snapshot(
        t: Long,
        running: Boolean,
        rate: FuelRate?,
        alerts: List<GuardianAlert>,
        level: ConsumptionLevel? = null,
        speed: Double = values[Pid.SPEED] ?: 0.0,
        seg: SegmenterState = segmenter.state(),
        score: TripScore = coach.score(),
    ) = LiveSnapshot(
        timeMs = t, simulated = simulated, vehicleId = vehicle.id, vehicleResponding = health == LinkHealth.OK, engineRunning = running,
        values = values.toMap(), batteryV = batteryV, fuelLph = if (running && rate != null) rate.litersPerHour else 0.0, fuelMethod = lastMethod,
        fuelCalibrated = vehicle.fuelCalibrated,
        instantLper100 = if (rate != null && speed > 5 && running) rate.litersPerHour / speed * 100 else null,
        segment = seg, tripScore = score,
        level = level,
        coldAdvice = coldAdvice, alerts = alerts, lastHarsh = lastHarsh?.takeIf { t - it.timeMs < 6_000 },
        observations = detector.observations(t), cycleMs = 0, polledPidCount = polled.size,
        longStopThresholdMs = thresholdMs,
        pricePerLiter = vehicle.fuelPricePerLiter,
        linkHealth = health,
        recoveryAttempts = recoveryAttempts,
    )

    private suspend fun handle(events: List<SegmentEvent>) {
        for (e in events) {
            when (e) {
                is SegmentEvent.TripEnded -> { recorder.record(e, coach.score(), lastMethod); coach.resetTrip() }
                is SegmentEvent.TripStarted -> coach.resetTrip()
                else -> recorder.record(e, coach.score(), lastMethod)
            }
        }
    }

    /**
     * Rapid O2 sampling for the lazy-sensor check: narrowband sensors only, warm, closed loop, steady cruise, every
     * 10 minutes, 20 samples at the normal request spacing (it pauses other polling for about 5 seconds).
     */
    private suspend fun maybeO2Burst(t: Long) {
        if (!client.isSupported(Pid.O2_B1S1) || client.isSupported(Pid.O2_WIDE_B1S1_LAMBDA) || client.isSupported(Pid.O2_WIDE_B1S1_LAMBDA_CURRENT)) return
        if (t - lastO2BurstMs < 10 * 60_000) return
        val speed = values[Pid.SPEED] ?: return
        if (values[Pid.FUEL_SYSTEM_STATUS]?.toInt() != 2 || (values[Pid.COOLANT_TEMP] ?: 0.0) < 80 || speed !in 50.0..120.0) return
        if (abs((values[Pid.THROTTLE] ?: 0.0) - 15) > 15) return
        lastO2BurstMs = t
        val samples = mutableListOf<Pair<Long, Double>>()
        repeat(20) {
            client.readPid(Pid.O2_B1S1)?.let { samples += it.timeMs to it.value }
            delay(REQUEST_SPACING_MS / 2)
        }
        detector.onO2Burst(samples)
    }

    /** Closes open trips/stops (user disconnect, vehicle change, app exit). */
    suspend fun finish() {
        handle(segmenter.finish(clock()))
        if (wasRunning) recorder.recordObservations(detector.observations(clock()))
    }

    companion object {
        /** Minimum time between two requests while polling: about 4 requests per second including ATRV. */
        const val REQUEST_SPACING_MS = 250L
        const val MAX_GAP_MS = 15 * 60_000L
    }
}
