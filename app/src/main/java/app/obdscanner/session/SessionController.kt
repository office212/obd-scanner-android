package app.obdscanner.session

import android.content.Context
import app.obdscanner.R
import app.obdscanner.connection.WifiNetworkBinder
import app.obdscanner.data.db.AppDatabase
import app.obdscanner.data.db.DtcSnapshotEntity
import app.obdscanner.data.db.VehicleEntity
import app.obdscanner.data.db.WriteLogEntity
import app.obdscanner.data.settings.SettingsRepository
import app.obdscanner.location.GpsLocationSource
import app.obdscanner.location.SimulatedLocationSource
import app.obdscanner.obd.AdapterInfo
import app.obdscanner.obd.DtcReport
import app.obdscanner.obd.FreezeFrame
import app.obdscanner.obd.InitException
import app.obdscanner.obd.InitStep
import app.obdscanner.obd.ObdClient
import app.obdscanner.obd.elm.CommandLog
import app.obdscanner.obd.elm.Elm327Session
import app.obdscanner.obd.elm.ElmResponse
import app.obdscanner.obd.elm.LogKind
import app.obdscanner.obd.link.ElmLink
import app.obdscanner.obd.link.TcpElmLink
import app.obdscanner.obd.readiness.ReadinessStatus
import app.obdscanner.obd.sim.SimClock
import app.obdscanner.obd.sim.SimulatedCar
import app.obdscanner.obd.sim.SimulatedElmLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.IOException

enum class WaitKind { VEHICLE_ASLEEP, STEP_FAILED, CONNECTION_LOST, ERROR }

sealed interface ConnectionState {
    data object Idle : ConnectionState
    data class Connecting(val simulated: Boolean, val attempt: Int) : ConnectionState
    data class Connected(val info: AdapterInfo, val endpoint: String, val simulated: Boolean, val vehicleId: Long) : ConnectionState
    /**
     * Will retry automatically. [reason] is English for the debug report; the UI shows [kind] (and the step that
     * failed, [failedStepId]) in the user's language. [vehicleAsleep] when the adapter answers but the car does not.
     */
    data class Waiting(
        val reason: String,
        val attempt: Int,
        val retryAtMs: Long,
        val vehicleAsleep: Boolean,
        val kind: WaitKind = WaitKind.ERROR,
        val failedStepId: String? = null,
    ) : ConnectionState

    /**
     * The adapter's WiFi is gone (the driver walked away, or the adapter went to sleep): the drive is over and its
     * trip was saved. Nothing retries; the app reconnects by itself when the adapter network reappears, or on Connect.
     */
    data class AdapterAway(val sinceMs: Long) : ConnectionState

    val isLive: Boolean get() = this is Connected
}

/** A VIN read from a car that matches no profile: the UI offers to link or create one. */
data class UnmatchedVin(val vin: String, val modelYear: Int?)

data class DiagnosticResult(
    val dtcs: DtcReport,
    val freezeFrame: FreezeFrame?,
    val readiness: ReadinessStatus?,
    val readinessThisCycle: ReadinessStatus?,
    val timeMs: Long,
)

/**
 * Owns the adapter connection for the whole app: opening the link (WiFi binding, endpoint fallback, simulator),
 * the init sequence, auto-reconnect with backoff, the live poller, and the few on-demand diagnostic operations.
 * Lives in the application scope; the foreground service keeps the process alive while connected.
 */
/** Retry delays while the adapter itself is unreachable; after these (about a minute) the drive is over. */
private val ABSENT_BACKOFF_MS = longArrayOf(2_000, 4_000, 8_000, 15_000, 30_000)

class SessionController(
    private val context: Context,
    private val db: AppDatabase,
    private val settingsRepo: SettingsRepository,
    private val scope: CoroutineScope,
) {
    // Large enough to keep several minutes of polling; init steps are kept separately in [steps].
    val log = CommandLog(capacity = 8000)
    private val binder = WifiNetworkBinder(context)

    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Idle)
    val state: StateFlow<ConnectionState> = _state.asStateFlow()

    private val _steps = MutableStateFlow<List<InitStep>>(emptyList())
    /** Steps of the most recent connection attempt, for the connection diagnostics screen. */
    val steps: StateFlow<List<InitStep>> = _steps.asStateFlow()

    private val _live = MutableStateFlow<LiveSnapshot?>(null)
    val live: StateFlow<LiveSnapshot?> = _live.asStateFlow()

    private val _unmatchedVin = MutableStateFlow<UnmatchedVin?>(null)
    val unmatchedVin: StateFlow<UnmatchedVin?> = _unmatchedVin.asStateFlow()

    private val _harsh = MutableSharedFlow<app.obdscanner.domain.eco.HarshEvent>(extraBufferCapacity = 4)
    val harshEvents: SharedFlow<app.obdscanner.domain.eco.HarshEvent> = _harsh

    @Volatile private var client: ObdClient? = null
    private var job: Job? = null
    @Volatile var simClock: SimClock? = null
        private set
    @Volatile var simCar: SimulatedCar? = null
        private set

    val isSimulated: Boolean get() = (state.value as? ConnectionState.Connected)?.simulated ?: false

    fun connect() {
        if (job?.isActive == true) return
        binder.stopWatching()
        // Leave Idle synchronously, so the foreground service (which stops itself on Idle) can never race us.
        _state.value = ConnectionState.Connecting(simulated = false, attempt = 0)
        job = scope.launch { connectLoop() }
    }

    fun disconnect() {
        binder.stopWatching()
        job?.cancel()
        job = null
        if (_state.value is ConnectionState.AdapterAway) _state.value = ConnectionState.Idle
    }

    /** Waits quietly for the adapter network to come back, then reconnects (only if the adapter answers). */
    private fun watchForAdapter() {
        binder.watch { network ->
            scope.launch {
                delay(3_000) // let the WiFi settle
                if (_state.value !is ConnectionState.AdapterAway || job?.isActive == true) return@launch
                val s = settingsRepo.current()
                val reachable = runCatching {
                    TcpElmLink.connect(s.host, s.port, network.socketFactory, connectTimeoutMs = 2_000).close()
                }.isSuccess
                if (reachable) {
                    log.milestone("Adapter network is back: reconnecting")
                    connect()
                }
            }
        }
    }

    fun networkReport(): List<String> = binder.describe()

    fun setSimulationSpeed(factor: Double) { simClock?.changeSpeed(factor) }

    private suspend fun connectLoop() {
        var attempt = 0
        // One poller per DRIVE, not per connection: it survives WiFi/TCP reconnects so the trip stays one trip.
        var drivePoller: LivePoller? = null
        var driveKey: Pair<Long, Boolean>? = null
        // Attempts in a row where the adapter itself could not be reached (no WiFi, nothing answering on TCP).
        var absentAttempts = 0
        var endState: ConnectionState = ConnectionState.Idle
        try {
            while (scope.isActive) {
                attempt++
                val settings = settingsRepo.current()
                _state.value = ConnectionState.Connecting(settings.simulator, attempt)
                _steps.value = emptyList()
                var link: ElmLink? = null
                var connected = false
                var adapterUnreachable = false
                var asleep = false
                var reason: String
                var kind = WaitKind.ERROR
                try {
                    val clock: () -> Long
                    if (settings.simulator) {
                        val sc = simClock ?: SimClock(settings.simulatorSpeed).also { simClock = it }
                        sc.changeSpeed(settings.simulatorSpeed)
                        val car = simCar ?: SimulatedCar(sc).also { simCar = it }
                        link = SimulatedElmLink(car)
                        clock = sc::now
                        step("Simulator", null, "Built-in simulated car (no adapter used)", true, id = "sim", responseKey = "sim")
                    } else {
                        link = openTcp(settings.host, settings.port, settings.tryKnownEndpoints)
                        clock = System::currentTimeMillis
                    }
                    log.add(LogKind.INFO, "Connected to ${link.description}")
                    val c = ObdClient(Elm327Session(link, log, clock), clock)
                    val info = c.initialize { s -> _steps.value = _steps.value + s }
                    val vehicle = resolveVehicle(info, settings.simulator)
                    client = c
                    attempt = 0
                    _state.value = ConnectionState.Connected(info, link.description, settings.simulator, vehicle.id)
                    connected = true
                    absentAttempts = 0
                    val key = vehicle.id to settings.simulator
                    val p = drivePoller
                    val poller = if (p != null && driveKey == key) {
                        p.attach(c)
                        p
                    } else {
                        p?.let { withContext(NonCancellable) { it.finish() } }
                        val location = if (settings.simulator) SimulatedLocationSource(simCar!!, clock) else GpsLocationSource(context)
                        LivePoller(
                            c, vehicle, settings.simulator, clock, location, TripRecorder(db, vehicle),
                            onSnapshot = { _live.value = it },
                            onHarsh = { _harsh.tryEmit(it) },
                        ).also { drivePoller = it; driveKey = key }
                    }
                    poller.run()
                    reason = "Polling stopped"
                    kind = WaitKind.CONNECTION_LOST
                } catch (e: CancellationException) {
                    throw e
                } catch (e: InitException) {
                    asleep = e.steps.any { it.command == "0100" }
                    reason = e.message ?: "Init failed"
                    kind = if (asleep) WaitKind.VEHICLE_ASLEEP else WaitKind.STEP_FAILED
                } catch (e: IOException) {
                    if (connected) {
                        reason = "Connection lost: ${e.message ?: e.javaClass.simpleName}"
                        kind = WaitKind.CONNECTION_LOST
                        step("Connection", null, reason, false, id = "lost", responseKey = "lost")
                    } else {
                        // Failed while opening the link (WiFi, TCP): the adapter is not reachable.
                        reason = e.message ?: e.javaClass.simpleName
                        kind = WaitKind.STEP_FAILED
                        adapterUnreachable = true
                    }
                } catch (e: Exception) {
                    reason = "Error: ${e.message ?: e.javaClass.simpleName}"
                    log.add(LogKind.ERROR, reason)
                } finally {
                    client = null
                    runCatching { link?.close() }
                }
                log.add(LogKind.ERROR, reason)
                if (adapterUnreachable) absentAttempts++ else if (!connected) absentAttempts = 0
                // Adapter network gone for about a minute: the drive is over. Save the trip and stop retrying.
                if (absentAttempts > ABSENT_BACKOFF_MS.size) {
                    log.milestone("Adapter not reachable for about a minute: drive over, trip saved, waiting for V-LINK")
                    withContext(NonCancellable) { runCatching { drivePoller?.finish() } }
                    drivePoller = null
                    _live.value = null
                    endState = ConnectionState.AdapterAway(System.currentTimeMillis())
                    break
                }
                val inDrive = drivePoller?.tripActive == true
                if (drivePoller != null && connected) drivePoller?.adapterLost(reason)
                if (drivePoller == null) _live.value = null
                // Backoff: during a drive, retry every 2 s; otherwise quick first retries, then every 15 s
                // (or 5 s while the car is just asleep).
                val wait = when {
                    adapterUnreachable -> ABSENT_BACKOFF_MS[(absentAttempts - 1).coerceIn(0, ABSENT_BACKOFF_MS.lastIndex)]
                    inDrive -> 2_000L
                    asleep -> 5_000L
                    else -> minOf(15_000L, 2_000L * attempt)
                }
                val failed = _steps.value.lastOrNull { !it.ok }?.id
                _state.value = ConnectionState.Waiting(reason, attempt, System.currentTimeMillis() + wait, asleep, kind, failed)
                delay(wait)
            }
        } finally {
            withContext(NonCancellable) { runCatching { drivePoller?.finish() } }
            binder.release()
            client = null
            _live.value = null
            _state.value = endState
            if (endState is ConnectionState.AdapterAway) watchForAdapter()
        }
    }

    private fun step(
        title: String, cmd: String?, response: String, ok: Boolean, hint: String? = null, id: String = "",
        responseKey: String? = null, hintKey: String? = null, args: List<String> = emptyList(),
    ) {
        _steps.value = _steps.value + InitStep(title, cmd, response, ok, 0, hint, id, responseKey, hintKey, args)
    }

    private suspend fun openTcp(host: String, port: Int, tryKnown: Boolean): ElmLink {
        if (!binder.isWifiEnabled) {
            step("WiFi", null, "WiFi is off", false, "Turn WiFi on and join the adapter network (V-LINK / WiFiOBD).", id = "wifi",
                responseKey = "wifi_off", hintKey = "wifi_off")
            throw IOException("WiFi is off")
        }
        val network = binder.acquire()
        if (network == null) {
            step("Adapter WiFi network", null, "Phone is not on a WiFi network", false,
                "Open Android WiFi settings and join the adapter network (usually V-LINK or WiFiOBD). If Android asks, choose to stay connected without internet.", id = "wifi",
                responseKey = "wifi_none", hintKey = "wifi_none")
            throw IOException("No WiFi network")
        }
        val ssid = binder.currentSsidOrNull()
        step("Adapter WiFi network", null, ssid?.let { "Bound to WiFi \"$it\" (no internet needed)" } ?: "Bound to the current WiFi (no internet needed)", true, id = "wifi",
            responseKey = if (ssid != null) "wifi_bound_ssid" else "wifi_bound", args = listOfNotNull(ssid))
        val endpoints = buildList {
            add(host to port)
            if (tryKnown) TcpElmLink.KNOWN_ENDPOINTS.filter { it != host to port }.forEach { add(it) }
        }
        var lastError: Exception? = null
        for ((h, p) in endpoints) {
            try {
                val link = TcpElmLink.connect(h, p, network.socketFactory, connectTimeoutMs = 3_000)
                step("Open TCP $h:$p", null, "Connected", true, id = "tcp", responseKey = "tcp_ok", args = listOf("$h:$p"))
                return link
            } catch (e: Exception) {
                lastError = e
                step("Open TCP $h:$p", null, e.message ?: e.javaClass.simpleName, false,
                    if (h == host && p == port) "Nothing answered at the configured address. Check the adapter is plugged in and the phone is on its WiFi." else null, id = "tcp",
                    hintKey = if (h == host && p == port) "tcp_configured" else null, args = listOf("$h:$p"))
            }
        }
        throw IOException("No adapter answered (${lastError?.message})")
    }

    private suspend fun resolveVehicle(info: AdapterInfo, simulated: Boolean): VehicleEntity {
        val dao = db.vehicles()
        if (simulated) {
            val sim = dao.simulator() ?: dao.get(
                dao.insert(
                    VehicleEntity(
                        name = context.getString(R.string.default_sim_vehicle_name), make = context.getString(R.string.simulated_label),
                        model = context.getString(R.string.default_sim_vehicle_model), year = 2024, tankLiters = SimulatedCar.TANK_L,
                        engineLiters = 2.0, weightKg = SimulatedCar.MASS_KG, colorArgb = 0xFF9C8CFF.toInt(), vin = info.vin,
                        isSimulator = true, fuelPricePerLiter = 0.92,
                    ),
                ),
            )!!
            settingsRepo.update { it.copy(activeVehicleId = sim.id) }
            return sim
        }
        info.vin?.let { vin ->
            dao.findByVin(vin)?.let { match ->
                settingsRepo.update { it.copy(activeVehicleId = match.id) }
                _unmatchedVin.value = null
                dao.update(match.copy(lastProtocol = info.protocol.name))
                return match
            }
        }
        val activeId = settingsRepo.current().activeVehicleId
        val active = activeId?.let { dao.get(it) }?.takeIf { !it.isSimulator }
        val chosen = active ?: dao.allReal().firstOrNull() ?: dao.get(
            dao.insert(VehicleEntity(name = context.getString(R.string.default_vehicle_name), vin = null)),
        )!!
        if (chosen.id != activeId) settingsRepo.update { it.copy(activeVehicleId = chosen.id) }
        _unmatchedVin.value = info.vin?.let { UnmatchedVin(it, app.obdscanner.obd.dtc.VinDecoder.modelYear(it, java.util.Calendar.getInstance().get(java.util.Calendar.YEAR))) }
        return chosen
    }

    /** Links the VIN just read to [vehicleId]. Reconnects so the poller uses that profile's settings. */
    suspend fun linkVin(vehicleId: Long) {
        val vin = _unmatchedVin.value?.vin ?: return
        val v = db.vehicles().get(vehicleId) ?: return
        db.vehicles().update(v.copy(vin = vin))
        settingsRepo.update { it.copy(activeVehicleId = vehicleId) }
        _unmatchedVin.value = null
        restart()
    }

    fun dismissVin() { _unmatchedVin.value = null }

    /** Re-opens the session, e.g. after switching vehicle or editing its fuel settings. */
    fun restart() {
        if (job?.isActive == true) {
            scope.launch {
                job?.cancel(); job?.join(); job = null
                connect()
            }
        }
    }

    // ---- On-demand operations (all serialized with polling through the session queue) ----

    private suspend fun <T> withClient(block: suspend (ObdClient) -> T): T {
        val c = client ?: throw IllegalStateException("Not connected")
        return withTimeout(60_000) { block(c) }
    }

    suspend fun readDiagnostics(): DiagnosticResult = withClient { c ->
        val dtcs = c.readAllDtcs()
        val ff = if (dtcs.stored.isNotEmpty() || dtcs.pending.isNotEmpty()) c.readFreezeFrame() else null
        val r = c.readReadiness(false)
        val r41 = if (c.isSupported(app.obdscanner.obd.pid.Pid.MONITOR_STATUS_THIS_CYCLE)) c.readReadiness(true) else null
        val result = DiagnosticResult(dtcs, ff, r, r41, System.currentTimeMillis())
        saveSnapshot(result, "scan")
        result
    }

    suspend fun readReadiness(): Pair<ReadinessStatus?, ReadinessStatus?> = withClient { c ->
        c.readReadiness(false) to (if (c.isSupported(app.obdscanner.obd.pid.Pid.MONITOR_STATUS_THIS_CYCLE)) c.readReadiness(true) else null)
    }

    private suspend fun saveSnapshot(r: DiagnosticResult, reason: String) {
        val vehicleId = (state.value as? ConnectionState.Connected)?.vehicleId ?: return
        val ff = r.freezeFrame?.let { f ->
            buildJsonObject {
                f.triggerDtc?.let { put("trigger", it) }
                putJsonObject("values") { f.values.forEach { put(it.pid.name, it.value) } }
            }.toString()
        }
        db.diagnostics().insertSnapshot(
            DtcSnapshotEntity(
                vehicleId = vehicleId, timeMs = r.timeMs, reason = reason,
                stored = r.dtcs.stored.joinToString(",") { it.code }, pending = r.dtcs.pending.joinToString(",") { it.code },
                permanent = r.dtcs.permanent.joinToString(",") { it.code }, milOn = r.readiness?.milOn, freezeFrameJson = ff,
            ),
        )
    }

    /**
     * Mode 04. Only called after the user confirmed the explanation dialog. Codes, freeze frame and readiness are
     * read and saved to history FIRST; if that fails, nothing is cleared. The write is logged either way.
     */
    suspend fun clearCodes(): ElmResponse = withClient { c ->
        val vehicleId = (state.value as? ConnectionState.Connected)?.vehicleId ?: error("No vehicle")
        val dtcs = c.readAllDtcs()
        val ff = c.readFreezeFrame()
        val r = c.readReadiness(false)
        saveSnapshot(DiagnosticResult(dtcs, ff, r, null, System.currentTimeMillis()), "before_clear")
        val resp = c.clearDtcs()
        db.diagnostics().insertWrite(
            WriteLogEntity(
                vehicleId = vehicleId, timeMs = System.currentTimeMillis(), command = "04",
                description = "Clear diagnostic trouble codes (Mode 04). Codes before: " +
                    (dtcs.stored + dtcs.pending).joinToString(",") { it.code }.ifEmpty { "none" },
                response = resp.raw.replace("\r", " ").replace(">", "").trim(), success = resp.isOk,
            ),
        )
        resp
    }

    suspend fun terminal(command: String): ElmResponse = withClient { c ->
        log.add(LogKind.INFO, "Expert terminal command")
        c.raw(command)
    }

    /** Restores the parser's expected adapter settings after terminal use. */
    suspend fun restoreAdapterSettings() {
        val c = client ?: return
        for (cmd in listOf("ATE0", "ATL0", "ATS0", "ATH0")) c.raw(cmd, 2_000)
    }
}
