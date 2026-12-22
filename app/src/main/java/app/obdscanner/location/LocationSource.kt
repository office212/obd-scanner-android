package app.obdscanner.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import androidx.core.content.ContextCompat
import app.obdscanner.obd.sim.SimulatedCar

data class Fix(val lat: Double, val lon: Double, val timeMs: Long)

interface LocationSource {
    fun start() {}
    fun stop() {}
    fun current(): Fix?
}

/**
 * Plain platform GPS (LocationManager). No Google Play services, no network location, nothing leaves the phone.
 * Optional: without permission, trips simply have no map.
 */
class GpsLocationSource(private val context: Context) : LocationSource, LocationListener {
    private val lm = context.getSystemService(LocationManager::class.java)
    @Volatile private var last: Location? = null
    private var running = false

    fun hasPermission() = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    override fun start() {
        if (running || !hasPermission()) return
        runCatching {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 3f, this, Looper.getMainLooper())
            running = true
        }
    }

    override fun stop() {
        if (running) runCatching { lm.removeUpdates(this) }
        running = false
    }

    override fun onLocationChanged(location: Location) { last = location }

    override fun current(): Fix? {
        val l = last ?: return null
        // Ignore stale fixes (tunnel, garage).
        if (System.currentTimeMillis() - l.time > 15_000) return null
        return Fix(l.latitude, l.longitude, l.time)
    }
}

/** Positions from the simulated car. */
class SimulatedLocationSource(private val car: SimulatedCar, private val clock: () -> Long) : LocationSource {
    override fun current(): Fix = Fix(car.lat, car.lon, clock())
}
