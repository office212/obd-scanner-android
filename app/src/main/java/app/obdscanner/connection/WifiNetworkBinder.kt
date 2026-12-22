package app.obdscanner.connection

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Finds the adapter's WiFi network even though it has no internet, and keeps Android from tearing it down.
 *
 * Why: when the phone joins the iCar2 WiFi ("V-LINK"/"WiFiOBD") Android notices there is no internet and keeps
 * mobile data as the default network. A plain `Socket()` then goes out over mobile data and never reaches
 * 192.168.0.10. Samsung phones may also auto-switch away from such a network.
 *
 * Fix: `requestNetwork()` for TRANSPORT_WIFI *without* NET_CAPABILITY_INTERNET. While this request is held the
 * system keeps the network up for us, and we create the OBD socket with `network.socketFactory`, which binds it
 * to that WiFi regardless of the default route. We do NOT use bindProcessToNetwork(), so nothing else in the app
 * is affected. The request is released on disconnect.
 */
class WifiNetworkBinder(context: Context) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
    private var callback: ConnectivityManager.NetworkCallback? = null

    @Volatile var network: Network? = null
        private set

    @Volatile var lost: Boolean = false
        private set

    val isWifiEnabled: Boolean get() = runCatching { wifi.isWifiEnabled }.getOrDefault(true)

    /** Returns the WiFi network, or null if the phone is not on any WiFi within [timeoutMs]. */
    suspend fun acquire(timeoutMs: Long = 6_000): Network? {
        network?.let { if (!lost) return it }
        release()
        val found = CompletableDeferred<Network?>()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) {
                network = n
                lost = false
                found.complete(n)
            }

            override fun onLost(n: Network) {
                if (n == network) lost = true
            }

            override fun onUnavailable() {
                found.complete(null)
            }
        }
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            .build()
        callback = cb
        cm.requestNetwork(request, cb, timeoutMs.toInt())
        return withTimeoutOrNull(timeoutMs + 500) { found.await() }
    }

    /** SSID of the WiFi the phone is on, if Android lets us read it (needs location permission; may be "<unknown ssid>"). */
    fun currentSsidOrNull(): String? = runCatching {
        val fromCaps = if (android.os.Build.VERSION.SDK_INT >= 29) {
            val caps = cm.getNetworkCapabilities(network ?: return null)
            (caps?.transportInfo as? android.net.wifi.WifiInfo)?.ssid?.trim('"')?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
        } else null
        @Suppress("DEPRECATION")
        fromCaps ?: wifi.connectionInfo?.ssid?.trim('"')?.takeIf { it != "<unknown ssid>" }
    }.getOrNull()

    /**
     * How Android currently sees the networks, for the shared connection log:
     * which network is the default (mobile data or WiFi), and whether our bound WiFi is up.
     */
    fun describe(): List<String> = buildList {
        fun caps(n: android.net.Network?): String {
            val c = n?.let { cm.getNetworkCapabilities(it) } ?: return "none"
            val transport = when {
                c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WiFi"
                c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile data"
                c.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
                else -> "other"
            }
            return transport + ", internet=" + c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) +
                ", validated=" + c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
        runCatching {
            add("WiFi enabled: $isWifiEnabled")
            add("Default network: " + caps(cm.activeNetwork))
            add("Bound adapter network: " + (network?.let { caps(it) } ?: "not acquired") + if (lost) " (LOST)" else "")
            add("SSID: " + (currentSsidOrNull() ?: "hidden by Android (needs location permission) or not on WiFi"))
        }.onFailure { add("Network info unavailable: ${it.message}") }
    }

    private var watchCallback: ConnectivityManager.NetworkCallback? = null

    /**
     * Calls [onWifi] whenever any WiFi network becomes available (no internet required). Used after the adapter
     * went out of range, to reconnect by itself when V-LINK is back instead of retrying forever.
     */
    fun watch(onWifi: (Network) -> Unit) {
        stopWatching()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) = onWifi(n)
        }
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { cm.registerNetworkCallback(request, cb); watchCallback = cb }
    }

    fun stopWatching() {
        watchCallback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        watchCallback = null
    }

    fun release() {
        callback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        callback = null
        network = null
        lost = false
    }
}
