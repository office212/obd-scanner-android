package app.obdscanner.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** A vehicle profile. Each profile owns its trips, stops, fill-ups, diagnostics, maintenance and settings. */
@Entity(tableName = "vehicles", indices = [Index("vin")])
data class VehicleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val make: String = "",
    val model: String = "",
    val year: Int? = null,
    /** [app.obdscanner.domain.fuel.FuelType] name. */
    val fuelType: String = "GASOLINE",
    val tankLiters: Double = 50.0,
    val engineLiters: Double = 2.0,
    val weightKg: Double? = null,
    val colorArgb: Int = 0xFF4FD1A5.toInt(),
    val photoPath: String? = null,
    val vin: String? = null,
    /** The built-in simulator profile. Its data never mixes with real vehicles. */
    val isSimulator: Boolean = false,
    // Per-vehicle settings
    val longStopThresholdSec: Int = 90,
    /** Fuel price per liter, in the user's currency. */
    val fuelPricePerLiter: Double = 0.0,
    val fuelCalibrationFactor: Double = 1.0,
    /** True once the user accepted a calibration from fill-ups (or set it by hand). */
    val fuelCalibrated: Boolean = false,
    val volumetricEfficiency: Double = 0.85,
    // Odometer: dash value entered by the user + distance counted by the app since.
    val distanceCounterKm: Double = 0.0,
    val odoDashKm: Double? = null,
    val odoCounterAtCalibrationKm: Double? = null,
    val odoCalibratedAtMs: Long? = null,
    val lastProtocol: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "trips",
    foreignKeys = [ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicleId"), Index("startMs")],
)
data class TripEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    val startMs: Long,
    val endMs: Long,
    val distanceKm: Double,
    val drivingFuelL: Double,
    val drivingMs: Long,
    val shortStopCount: Int,
    val shortStopMs: Long,
    val shortStopFuelL: Double,
    val maxSpeedKmh: Double,
    val endReason: String,
    val score: Int,
    val harshAccelerations: Int,
    val harshBrakings: Int,
    val fuelMethod: String,
    val fuelPricePerLiter: Double,
    val calibrated: Boolean,
    /** Calibration factor that was applied to this trip's litres. */
    val fuelFactor: Double = 1.0,
    /** Time the car could not be read during the trip (connection drops). Not included in distance or fuel. */
    @ColumnInfo(defaultValue = "0") val gapMs: Long = 0,
    @ColumnInfo(defaultValue = "0") val gapCount: Int = 0,
)

@Entity(
    tableName = "trip_points",
    foreignKeys = [ForeignKey(entity = TripEntity::class, parentColumns = ["id"], childColumns = ["tripId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("tripId")],
)
data class TripPointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tripId: Long,
    val lat: Double,
    val lon: Double,
    val timeMs: Long,
)

@Entity(
    tableName = "stops",
    foreignKeys = [ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicleId"), Index("startMs")],
)
data class StopEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    val startMs: Long,
    val endMs: Long,
    val fuelL: Double,
    val lat: Double?,
    val lon: Double?,
    /** [app.obdscanner.domain.trip.StopKind] name. */
    val kind: String,
    val endedByEngineOff: Boolean,
    val fuelPricePerLiter: Double,
    val fuelFactor: Double = 1.0,
)

@Entity(
    tableName = "fillups",
    foreignKeys = [ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicleId")],
)
data class FillUpEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    val timeMs: Long,
    val liters: Double,
    val totalCost: Double,
    val odometerKm: Double,
    val fullTank: Boolean = true,
    val note: String = "",
)

/** Snapshot of diagnostic state: every scan, and always right before codes are cleared. */
@Entity(
    tableName = "dtc_snapshots",
    foreignKeys = [ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicleId")],
)
data class DtcSnapshotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    val timeMs: Long,
    /** "scan" or "before_clear". */
    val reason: String,
    val stored: String,
    val pending: String,
    val permanent: String,
    val milOn: Boolean?,
    /** JSON: {"trigger":"P0171","values":{"RPM":2210.0,...}} */
    val freezeFrameJson: String?,
)

/** Every write to the vehicle (today: only Mode 04 clear codes). */
@Entity(
    tableName = "write_log",
    foreignKeys = [ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicleId")],
)
data class WriteLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    val timeMs: Long,
    val command: String,
    val description: String,
    val response: String,
    val success: Boolean,
)

@Entity(
    tableName = "maintenance",
    foreignKeys = [ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicleId")],
)
data class MaintenanceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    val timeMs: Long,
    val odometerKm: Double?,
    val title: String,
    val note: String = "",
    val cost: Double = 0.0,
)

/** A fuel-thief / engine observation from one engine run. */
@Entity(
    tableName = "observations",
    foreignKeys = [ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"], childColumns = ["vehicleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicleId")],
)
data class ObservationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    val timeMs: Long,
    val type: String,
    val confidence: String,
    val evidenceJson: String,
)
