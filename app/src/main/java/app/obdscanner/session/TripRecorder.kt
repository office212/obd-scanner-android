package app.obdscanner.session

import app.obdscanner.data.db.AppDatabase
import app.obdscanner.data.db.ObservationEntity
import app.obdscanner.data.db.StopEntity
import app.obdscanner.data.db.TripEntity
import app.obdscanner.data.db.TripPointEntity
import app.obdscanner.data.db.VehicleEntity
import app.obdscanner.domain.eco.TripScore
import app.obdscanner.domain.fuel.FuelMethod
import app.obdscanner.domain.insight.Observation
import app.obdscanner.domain.trip.SegmentEvent

/** Where the live poller sends finished trips, stops and observations. */
interface TripSink {
    suspend fun record(event: SegmentEvent, score: TripScore, method: FuelMethod)
    suspend fun recordObservations(list: List<Observation>)
}

/** Persists segmenter output for one vehicle. */
class TripRecorder(private val db: AppDatabase, private val vehicle: VehicleEntity) : TripSink {

    override suspend fun record(event: SegmentEvent, score: TripScore, method: FuelMethod) {
        when (event) {
            is SegmentEvent.TripEnded -> {
                val t = event.trip
                db.trips().insertWithPoints(
                    TripEntity(
                        vehicleId = vehicle.id, startMs = t.startMs, endMs = t.endMs, distanceKm = t.distanceKm,
                        drivingFuelL = t.drivingFuelL, drivingMs = t.drivingMs, shortStopCount = t.shortStopCount,
                        shortStopMs = t.shortStopMs, shortStopFuelL = t.shortStopFuelL, maxSpeedKmh = t.maxSpeedKmh,
                        endReason = t.endReason.name, score = score.score, harshAccelerations = score.harshAccelerations,
                        harshBrakings = score.harshBrakings, fuelMethod = method.name,
                        fuelPricePerLiter = vehicle.fuelPricePerLiter, calibrated = vehicle.fuelCalibrated,
                        fuelFactor = vehicle.fuelCalibrationFactor,
                        gapMs = t.gapMs, gapCount = t.gapCount,
                    ),
                    t.path.map { TripPointEntity(tripId = 0, lat = it.lat, lon = it.lon, timeMs = it.timeMs) },
                )
                db.vehicles().addDistance(vehicle.id, t.distanceKm)
            }
            is SegmentEvent.StopEnded -> {
                val s = event.stop
                if (s.fuelL <= 0 && s.durationMs < 5_000) return
                db.stops().insert(
                    StopEntity(
                        vehicleId = vehicle.id, startMs = s.startMs, endMs = s.endMs, fuelL = s.fuelL, lat = s.lat, lon = s.lon,
                        kind = s.kind.name, endedByEngineOff = s.endedByEngineOff, fuelPricePerLiter = vehicle.fuelPricePerLiter,
                        fuelFactor = vehicle.fuelCalibrationFactor,
                    ),
                )
            }
            else -> Unit
        }
    }

    override suspend fun recordObservations(list: List<Observation>) {
        for (o in list) {
            val evidence = o.evidence.entries.joinToString(",", "{", "}") { "\"${it.key}\":${"%.3f".format(java.util.Locale.US, it.value)}" }
            db.diagnostics().insertObservation(ObservationEntity(vehicleId = vehicle.id, timeMs = o.timeMs, type = o.type.name, confidence = o.confidence.name, evidenceJson = evidence))
        }
    }
}
