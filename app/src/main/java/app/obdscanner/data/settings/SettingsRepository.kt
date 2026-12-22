package app.obdscanner.data.settings

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.obdscanner.domain.units.UnitSystem
import app.obdscanner.obd.link.TcpElmLink
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.Currency
import java.util.Locale

private val Context.dataStore by preferencesDataStore("settings")

/** Gauges available on the live dashboard. Order in settings = order on screen. */
enum class Gauge { SPEED, RPM, COOLANT, INSTANT_ECONOMY, TRIP_ECONOMY, FUEL_LEVEL, VOLTAGE, THROTTLE, LOAD, INTAKE_TEMP, FUEL_RATE, BOOST_MAP }

val DEFAULT_GAUGES = listOf(
    Gauge.SPEED, Gauge.RPM, Gauge.INSTANT_ECONOMY, Gauge.TRIP_ECONOMY, Gauge.COOLANT,
    Gauge.FUEL_LEVEL, Gauge.VOLTAGE, Gauge.THROTTLE, Gauge.LOAD, Gauge.INTAKE_TEMP,
)

data class AppSettings(
    val host: String = TcpElmLink.DEFAULT_HOST,
    val port: Int = TcpElmLink.DEFAULT_PORT,
    val tryKnownEndpoints: Boolean = true,
    val simulator: Boolean = false,
    val simulatorSpeed: Double = 1.0,
    val units: UnitSystem = defaultUnits(),
    val currencySymbol: String = defaultCurrency(),
    val activeVehicleId: Long? = null,
    val gauges: List<Gauge> = DEFAULT_GAUGES,
    val keepScreenOn: Boolean = true,
    val idleAlertSec: Int = 60,
    val shiftLightRpm: Int = 5500,
    val autoConnect: Boolean = false,
    val terminalWarningAccepted: Boolean = false,
)

fun defaultUnits(locale: Locale = Locale.getDefault()): UnitSystem =
    if (locale.country in setOf("US", "LR", "MM", "GB")) UnitSystem.IMPERIAL else UnitSystem.METRIC

fun defaultCurrency(locale: Locale = Locale.getDefault()): String =
    runCatching { Currency.getInstance(locale).getSymbol(locale) }.getOrDefault("$")

class SettingsRepository(private val context: Context) {

    private object K {
        val host = stringPreferencesKey("host")
        val port = intPreferencesKey("port")
        val tryKnown = booleanPreferencesKey("try_known")
        val sim = booleanPreferencesKey("simulator")
        val simSpeed = doublePreferencesKey("sim_speed")
        val units = stringPreferencesKey("units")
        val currency = stringPreferencesKey("currency")
        val vehicle = longPreferencesKey("active_vehicle")
        val gauges = stringPreferencesKey("gauges")
        val screenOn = booleanPreferencesKey("screen_on")
        val idleAlert = intPreferencesKey("idle_alert_sec")
        val shift = intPreferencesKey("shift_rpm")
        val autoConnect = booleanPreferencesKey("auto_connect")
        val terminalOk = booleanPreferencesKey("terminal_ok")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p -> read(p) }

    suspend fun current(): AppSettings = settings.first()

    private fun read(p: Preferences) = AppSettings(
        host = p[K.host] ?: TcpElmLink.DEFAULT_HOST,
        port = p[K.port] ?: TcpElmLink.DEFAULT_PORT,
        tryKnownEndpoints = p[K.tryKnown] ?: true,
        simulator = p[K.sim] ?: false,
        simulatorSpeed = p[K.simSpeed] ?: 1.0,
        units = p[K.units]?.let { runCatching { UnitSystem.valueOf(it) }.getOrNull() } ?: defaultUnits(),
        currencySymbol = p[K.currency] ?: defaultCurrency(),
        activeVehicleId = p[K.vehicle],
        gauges = p[K.gauges]?.split(",")?.mapNotNull { runCatching { Gauge.valueOf(it) }.getOrNull() }?.takeIf { it.isNotEmpty() } ?: DEFAULT_GAUGES,
        keepScreenOn = p[K.screenOn] ?: true,
        idleAlertSec = p[K.idleAlert] ?: 60,
        shiftLightRpm = p[K.shift] ?: 5500,
        autoConnect = p[K.autoConnect] ?: false,
        terminalWarningAccepted = p[K.terminalOk] ?: false,
    )

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { p ->
            val n = transform(read(p))
            p[K.host] = n.host.trim()
            p[K.port] = n.port
            p[K.tryKnown] = n.tryKnownEndpoints
            p[K.sim] = n.simulator
            p[K.simSpeed] = n.simulatorSpeed
            p[K.units] = n.units.name
            p[K.currency] = n.currencySymbol
            n.activeVehicleId?.let { p[K.vehicle] = it } ?: p.remove(K.vehicle)
            p[K.gauges] = n.gauges.joinToString(",") { it.name }
            p[K.screenOn] = n.keepScreenOn
            p[K.idleAlert] = n.idleAlertSec
            p[K.shift] = n.shiftLightRpm
            p[K.autoConnect] = n.autoConnect
            p[K.terminalOk] = n.terminalWarningAccepted
        }
    }
}
