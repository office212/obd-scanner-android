package app.obdscanner.data.export

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import app.obdscanner.data.db.AppDatabase
import app.obdscanner.data.db.DtcSnapshotEntity
import app.obdscanner.data.db.FillUpEntity
import app.obdscanner.data.db.MaintenanceEntity
import app.obdscanner.data.db.StopEntity
import app.obdscanner.data.db.TripEntity
import app.obdscanner.data.db.TripPointEntity
import app.obdscanner.data.db.VehicleEntity
import app.obdscanner.data.db.WriteLogEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** CSV export of trips and stops. Always SI units with explicit column names, so spreadsheets can convert. */
object CsvExporter {
    private val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)

    fun trips(trips: List<TripEntity>, stops: List<StopEntity>): String = buildString {
        appendLine("type,start,end,duration_min,distance_km,driving_fuel_l,idle_fuel_l,driving_l_per_100km,driving_mpg_us,short_stops,score,harsh_accel,harsh_brake,fuel_cost,fuel_method,calibrated,data_gap_min")
        val rows = trips.map { it.startMs to it } + stops.map { it.startMs to it }
        for ((_, row) in rows.sortedBy { it.first }) {
            when (row) {
                is TripEntity -> {
                    val l100 = if (row.distanceKm > 0.05) row.drivingFuelL / row.distanceKm * 100 else null
                    val mpg = if (row.drivingFuelL > 0) row.distanceKm / 1.609344 / (row.drivingFuelL / 3.785411784) else null
                    appendLine(
                        listOf(
                            "trip", iso.format(Date(row.startMs)), iso.format(Date(row.endMs)), f((row.endMs - row.startMs) / 60000.0),
                            f(row.distanceKm), f(row.drivingFuelL), "", l100?.let(::f) ?: "", mpg?.let(::f) ?: "",
                            row.shortStopCount.toString(), row.score.toString(), row.harshAccelerations.toString(), row.harshBrakings.toString(),
                            f(row.drivingFuelL * row.fuelPricePerLiter), row.fuelMethod, row.calibrated.toString(), f(row.gapMs / 60000.0),
                        ).joinToString(","),
                    )
                }
                is StopEntity -> appendLine(
                    listOf(
                        "idle_stop", iso.format(Date(row.startMs)), iso.format(Date(row.endMs)), f((row.endMs - row.startMs) / 60000.0),
                        "0", "", f(row.fuelL), "", "", "", "", "", "", f(row.fuelL * row.fuelPricePerLiter), "", "", "",
                    ).joinToString(","),
                )
            }
        }
    }

    fun fillUps(list: List<FillUpEntity>): String = buildString {
        appendLine("date,liters,total_cost,odometer_km,full_tank,note")
        for (f in list) appendLine(listOf(iso.format(Date(f.timeMs)), f(f.liters), f(f.totalCost), f(f.odometerKm), f.fullTank.toString(), "\"" + f.note.replace("\"", "\"\"") + "\"").joinToString(","))
    }

    private fun f(d: Double) = String.format(Locale.US, "%.3f", d)
}

/** Full profile backup: vehicle + everything it owns. Plain JSON, readable by humans. */
@Serializable
data class ProfileBackup(
    val format: Int = 1,
    val app: String = "obd-scanner",
    val vehicle: VehicleJson,
    val trips: List<TripJson>,
    val stops: List<StopJson>,
    val fillUps: List<FillUpJson>,
    val maintenance: List<MaintenanceJson>,
    val dtcSnapshots: List<SnapshotJson>,
    val writes: List<WriteJson>,
)

@Serializable data class VehicleJson(
    val name: String, val make: String, val model: String, val year: Int?, val fuelType: String, val tankLiters: Double,
    val engineLiters: Double, val weightKg: Double?, val colorArgb: Int, val vin: String?, val longStopThresholdSec: Int,
    val fuelPricePerLiter: Double, val fuelCalibrationFactor: Double, val fuelCalibrated: Boolean, val volumetricEfficiency: Double,
    val distanceCounterKm: Double, val odoDashKm: Double?, val odoCounterAtCalibrationKm: Double?, val odoCalibratedAtMs: Long?,
)
@Serializable data class TripJson(
    val startMs: Long, val endMs: Long, val distanceKm: Double, val drivingFuelL: Double, val drivingMs: Long, val shortStopCount: Int,
    val shortStopMs: Long, val shortStopFuelL: Double, val maxSpeedKmh: Double, val endReason: String, val score: Int,
    val harshAccelerations: Int, val harshBrakings: Int, val fuelMethod: String, val fuelPricePerLiter: Double, val calibrated: Boolean,
    val fuelFactor: Double = 1.0,
    val gapMs: Long = 0,
    val gapCount: Int = 0,
    val path: List<List<Double>>,
)
@Serializable data class StopJson(val startMs: Long, val endMs: Long, val fuelL: Double, val lat: Double?, val lon: Double?, val kind: String, val endedByEngineOff: Boolean, val fuelPricePerLiter: Double, val fuelFactor: Double = 1.0)
@Serializable data class FillUpJson(val timeMs: Long, val liters: Double, val totalCost: Double, val odometerKm: Double, val fullTank: Boolean, val note: String)
@Serializable data class MaintenanceJson(val timeMs: Long, val odometerKm: Double?, val title: String, val note: String, val cost: Double)
@Serializable data class SnapshotJson(val timeMs: Long, val reason: String, val stored: String, val pending: String, val permanent: String, val milOn: Boolean?, val freezeFrameJson: String?)
@Serializable data class WriteJson(val timeMs: Long, val command: String, val description: String, val response: String, val success: Boolean)

class ProfileExporter(private val db: AppDatabase) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    suspend fun export(vehicleId: Long): String {
        val v = db.vehicles().get(vehicleId) ?: error("No vehicle $vehicleId")
        val trips = db.trips().all(vehicleId).map { t ->
            val pts = db.trips().points(t.id).map { listOf(it.lat, it.lon, it.timeMs.toDouble()) }
            TripJson(t.startMs, t.endMs, t.distanceKm, t.drivingFuelL, t.drivingMs, t.shortStopCount, t.shortStopMs, t.shortStopFuelL,
                t.maxSpeedKmh, t.endReason, t.score, t.harshAccelerations, t.harshBrakings, t.fuelMethod, t.fuelPricePerLiter, t.calibrated, t.fuelFactor, t.gapMs, t.gapCount, pts)
        }
        val backup = ProfileBackup(
            vehicle = VehicleJson(v.name, v.make, v.model, v.year, v.fuelType, v.tankLiters, v.engineLiters, v.weightKg, v.colorArgb, v.vin,
                v.longStopThresholdSec, v.fuelPricePerLiter, v.fuelCalibrationFactor, v.fuelCalibrated, v.volumetricEfficiency,
                v.distanceCounterKm, v.odoDashKm, v.odoCounterAtCalibrationKm, v.odoCalibratedAtMs),
            trips = trips,
            stops = db.stops().all(vehicleId).map { StopJson(it.startMs, it.endMs, it.fuelL, it.lat, it.lon, it.kind, it.endedByEngineOff, it.fuelPricePerLiter, it.fuelFactor) },
            fillUps = db.fillUps().all(vehicleId).map { FillUpJson(it.timeMs, it.liters, it.totalCost, it.odometerKm, it.fullTank, it.note) },
            maintenance = db.maintenance().all(vehicleId).map { MaintenanceJson(it.timeMs, it.odometerKm, it.title, it.note, it.cost) },
            dtcSnapshots = db.diagnostics().allSnapshots(vehicleId).map { SnapshotJson(it.timeMs, it.reason, it.stored, it.pending, it.permanent, it.milOn, it.freezeFrameJson) },
            writes = db.diagnostics().allWrites(vehicleId).map { WriteJson(it.timeMs, it.command, it.description, it.response, it.success) },
        )
        return json.encodeToString(ProfileBackup.serializer(), backup)
    }

    /** Imports as a NEW profile (never overwrites). The VIN link is dropped if another profile already has it. */
    suspend fun import(text: String): Long {
        val b = json.decodeFromString(ProfileBackup.serializer(), text)
        require(b.app == "obd-scanner" && b.format == 1) { "Not an obd-scanner profile backup" }
        val vj = b.vehicle
        val vinFree = vj.vin?.let { db.vehicles().findByVin(it) == null } ?: false
        val id = db.vehicles().insert(
            VehicleEntity(
                name = vj.name, make = vj.make, model = vj.model, year = vj.year, fuelType = vj.fuelType, tankLiters = vj.tankLiters,
                engineLiters = vj.engineLiters, weightKg = vj.weightKg, colorArgb = vj.colorArgb, vin = if (vinFree) vj.vin else null,
                longStopThresholdSec = vj.longStopThresholdSec, fuelPricePerLiter = vj.fuelPricePerLiter,
                fuelCalibrationFactor = vj.fuelCalibrationFactor, fuelCalibrated = vj.fuelCalibrated, volumetricEfficiency = vj.volumetricEfficiency,
                distanceCounterKm = vj.distanceCounterKm, odoDashKm = vj.odoDashKm, odoCounterAtCalibrationKm = vj.odoCounterAtCalibrationKm,
                odoCalibratedAtMs = vj.odoCalibratedAtMs,
            ),
        )
        for (t in b.trips) {
            db.trips().insertWithPoints(
                TripEntity(0, id, t.startMs, t.endMs, t.distanceKm, t.drivingFuelL, t.drivingMs, t.shortStopCount, t.shortStopMs, t.shortStopFuelL,
                    t.maxSpeedKmh, t.endReason, t.score, t.harshAccelerations, t.harshBrakings, t.fuelMethod, t.fuelPricePerLiter, t.calibrated, t.fuelFactor, t.gapMs, t.gapCount),
                t.path.filter { it.size >= 3 }.map { TripPointEntity(0, 0, it[0], it[1], it[2].toLong()) },
            )
        }
        b.stops.forEach { db.stops().insert(StopEntity(0, id, it.startMs, it.endMs, it.fuelL, it.lat, it.lon, it.kind, it.endedByEngineOff, it.fuelPricePerLiter, it.fuelFactor)) }
        b.fillUps.forEach { db.fillUps().insert(FillUpEntity(0, id, it.timeMs, it.liters, it.totalCost, it.odometerKm, it.fullTank, it.note)) }
        b.maintenance.forEach { db.maintenance().insert(MaintenanceEntity(0, id, it.timeMs, it.odometerKm, it.title, it.note, it.cost)) }
        b.dtcSnapshots.forEach { db.diagnostics().insertSnapshot(DtcSnapshotEntity(0, id, it.timeMs, it.reason, it.stored, it.pending, it.permanent, it.milOn, it.freezeFrameJson)) }
        b.writes.forEach { db.diagnostics().insertWrite(WriteLogEntity(0, id, it.timeMs, it.command, it.description, it.response, it.success)) }
        return id
    }
}

/** Writes text to the app cache and opens the Android share sheet. Nothing is sent anywhere by the app itself. */
object Sharer {
    fun shareText(context: Context, fileName: String, mime: String, content: String, chooserTitle: String) {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, fileName)
        file.writeText(content)
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, chooserTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
