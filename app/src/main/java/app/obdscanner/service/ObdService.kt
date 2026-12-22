package app.obdscanner.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import app.obdscanner.MainActivity
import app.obdscanner.ObdApp
import app.obdscanner.R
import app.obdscanner.domain.guardian.AlertType
import app.obdscanner.session.ConnectionState
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps the process alive while connected so trips are recorded with the screen off.
 * All the work happens in [app.obdscanner.session.SessionController]; this only holds the foreground
 * notification and raises guardian alerts as notifications.
 */
class ObdService : LifecycleService() {

    private val notifiedAlerts = mutableMapOf<AlertType, Long>()
    private var lastText: String? = null
    private var wakeLock: android.os.PowerManager.WakeLock? = null
    private var wifiLock: android.net.wifi.WifiManager.WifiLock? = null

    /**
     * While connected, keep the CPU running (screen off in the car) and keep the WiFi radio out of power save, so the
     * adapter link does not stall or drop mid-drive. Released as soon as the session is idle.
     */
    @Suppress("DEPRECATION")
    private fun holdLocks() {
        if (wakeLock == null) {
            wakeLock = getSystemService(android.os.PowerManager::class.java)
                .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "obdscanner:drive").apply { setReferenceCounted(false); acquire(12 * 60 * 60_000L) }
        }
        if (wifiLock == null) {
            val mode = if (Build.VERSION.SDK_INT >= 29) android.net.wifi.WifiManager.WIFI_MODE_FULL_LOW_LATENCY else android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF
            wifiLock = applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
                .createWifiLock(mode, "obdscanner:adapter").apply { setReferenceCounted(false); acquire() }
        }
    }

    private fun releaseLocks() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
        wifiLock = null
    }

    override fun onDestroy() {
        releaseLocks()
        super.onDestroy()
    }

    override fun onCreate() {
        super.onCreate()
        createChannels(this)
        startInForeground(getString(R.string.notif_connecting))
        holdLocks()
        val session = (application as ObdApp).container.session
        lifecycleScope.launch {
            combine(session.state, session.live.map { it?.segment?.tripActive to (it?.simulated == true) }.distinctUntilChanged()) { s, l -> s to l }
                .collect { (state, live) ->
                    val text = when (state) {
                        ConnectionState.Idle, is ConnectionState.AdapterAway -> { releaseLocks(); stopSelf(); return@collect }
                        // During a drive, reconnect attempts show one steady line instead of flickering per attempt.
                        is ConnectionState.Connecting, is ConnectionState.Waiting ->
                            if (live.first == true || lastText == getString(R.string.notif_reconnecting_drive)) getString(R.string.notif_reconnecting_drive)
                            else if (state is ConnectionState.Waiting && state.vehicleAsleep) getString(R.string.notif_waiting_vehicle)
                            else getString(R.string.notif_connecting)
                        is ConnectionState.Connected -> getString(
                            if (live.first == true) R.string.notif_recording_trip else R.string.notif_connected,
                        ) + if (state.simulated) " · " + getString(R.string.simulated_label) else ""
                    }
                    if (text != lastText) {
                        lastText = text
                        update(text)
                    }
                }
        }
        lifecycleScope.launch {
            session.live.map { it?.alerts.orEmpty() }.distinctUntilChanged().collect { alerts ->
                // Each alert type notifies at most once per 30 minutes, so a reconnect never re-fires the same alert.
                val now = System.currentTimeMillis()
                for (a in alerts) {
                    val last = notifiedAlerts[a.type]
                    if (last != null && now - last < 30 * 60_000L) continue
                    notifiedAlerts[a.type] = now
                    alert(a.type.ordinal + 100, alertText(a.type))
                }
            }
        }
    }

    private fun alertText(t: AlertType): String = getString(
        when (t) {
            AlertType.COOLANT_HOT -> R.string.alert_coolant_hot_short
            AlertType.COOLANT_CRITICAL -> R.string.alert_coolant_critical_short
            AlertType.NOT_CHARGING -> R.string.alert_not_charging_short
            AlertType.OVERCHARGING -> R.string.alert_overcharging_short
            AlertType.BATTERY_LOW -> R.string.alert_battery_low_short
            AlertType.FUEL_LOW -> R.string.alert_fuel_low_short
        },
    )

    private fun contentIntent() = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun build(text: String) = NotificationCompat.Builder(this, CHANNEL_STATUS)
        .setSmallIcon(R.drawable.ic_launcher_foreground)
        .setContentTitle(getString(R.string.app_name))
        .setContentText(text)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(contentIntent())
        .build()

    private fun startInForeground(text: String) {
        var type = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            }
        }
        ServiceCompat.startForeground(this, NOTIF_ID, build(text), type)
    }

    private fun update(text: String) {
        if (!canNotify()) return
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, build(text))
    }

    private fun alert(id: Int, text: String) {
        if (!canNotify()) return
        val n = NotificationCompat.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.alerts_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentIntent())
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(id, n)
    }

    private fun canNotify() = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    override fun onBind(intent: Intent): IBinder? = super.onBind(intent)

    companion object {
        private const val NOTIF_ID = 1
        private const val CHANNEL_STATUS = "status"
        private const val CHANNEL_ALERTS = "alerts"

        fun createChannels(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_STATUS, context.getString(R.string.channel_status), NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ALERTS, context.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_HIGH))
        }

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, ObdService::class.java))
        }
    }
}
