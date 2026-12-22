package app.obdscanner.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface VehicleDao {
    @Query("SELECT * FROM vehicles ORDER BY isSimulator, name COLLATE NOCASE")
    fun observeAll(): Flow<List<VehicleEntity>>

    @Query("SELECT * FROM vehicles WHERE id = :id")
    fun observe(id: Long): Flow<VehicleEntity?>

    @Query("SELECT * FROM vehicles WHERE id = :id")
    suspend fun get(id: Long): VehicleEntity?

    @Query("SELECT * FROM vehicles WHERE vin = :vin LIMIT 1")
    suspend fun findByVin(vin: String): VehicleEntity?

    @Query("SELECT * FROM vehicles WHERE isSimulator = 1 LIMIT 1")
    suspend fun simulator(): VehicleEntity?

    @Query("SELECT * FROM vehicles WHERE isSimulator = 0 ORDER BY name")
    suspend fun allReal(): List<VehicleEntity>

    @Insert suspend fun insert(v: VehicleEntity): Long
    @Update suspend fun update(v: VehicleEntity)
    @Delete suspend fun delete(v: VehicleEntity)

    @Query("UPDATE vehicles SET distanceCounterKm = distanceCounterKm + :km WHERE id = :id")
    suspend fun addDistance(id: Long, km: Double)
}

@Dao
interface TripDao {
    @Query("SELECT * FROM trips WHERE vehicleId = :vehicleId AND startMs >= :fromMs AND startMs < :toMs ORDER BY startMs")
    fun observeRange(vehicleId: Long, fromMs: Long, toMs: Long): Flow<List<TripEntity>>

    @Query("SELECT * FROM trips WHERE vehicleId = :vehicleId AND startMs >= :fromMs AND startMs < :toMs ORDER BY startMs")
    suspend fun range(vehicleId: Long, fromMs: Long, toMs: Long): List<TripEntity>

    @Query("SELECT * FROM trips WHERE vehicleId = :vehicleId ORDER BY startMs DESC LIMIT :limit")
    fun observeRecent(vehicleId: Long, limit: Int): Flow<List<TripEntity>>

    @Query("SELECT * FROM trips WHERE vehicleId = :vehicleId ORDER BY startMs")
    suspend fun all(vehicleId: Long): List<TripEntity>

    @Query("SELECT * FROM trips WHERE id = :id")
    fun observe(id: Long): Flow<TripEntity?>

    @Query("SELECT * FROM trip_points WHERE tripId = :tripId ORDER BY timeMs")
    suspend fun points(tripId: Long): List<TripPointEntity>

    @Insert suspend fun insert(t: TripEntity): Long
    @Insert suspend fun insertPoints(points: List<TripPointEntity>)

    @Transaction
    suspend fun insertWithPoints(t: TripEntity, points: List<TripPointEntity>): Long {
        val id = insert(t)
        if (points.isNotEmpty()) insertPoints(points.map { it.copy(tripId = id) })
        return id
    }

    @Query("DELETE FROM trips WHERE id = :id") suspend fun delete(id: Long)
}

@Dao
interface StopDao {
    @Query("SELECT * FROM stops WHERE vehicleId = :vehicleId AND startMs >= :fromMs AND startMs < :toMs ORDER BY startMs")
    fun observeRange(vehicleId: Long, fromMs: Long, toMs: Long): Flow<List<StopEntity>>

    @Query("SELECT * FROM stops WHERE vehicleId = :vehicleId AND startMs >= :fromMs AND startMs < :toMs ORDER BY startMs")
    suspend fun range(vehicleId: Long, fromMs: Long, toMs: Long): List<StopEntity>

    @Query("SELECT * FROM stops WHERE vehicleId = :vehicleId ORDER BY startMs")
    suspend fun all(vehicleId: Long): List<StopEntity>

    @Insert suspend fun insert(s: StopEntity): Long
}

@Dao
interface FillUpDao {
    @Query("SELECT * FROM fillups WHERE vehicleId = :vehicleId ORDER BY timeMs DESC")
    fun observe(vehicleId: Long): Flow<List<FillUpEntity>>

    @Query("SELECT * FROM fillups WHERE vehicleId = :vehicleId ORDER BY timeMs")
    suspend fun all(vehicleId: Long): List<FillUpEntity>

    @Insert suspend fun insert(f: FillUpEntity): Long
    @Update suspend fun update(f: FillUpEntity)
    @Query("DELETE FROM fillups WHERE id = :id") suspend fun delete(id: Long)
}

@Dao
interface DiagnosticsDao {
    @Query("SELECT * FROM dtc_snapshots WHERE vehicleId = :vehicleId ORDER BY timeMs DESC")
    fun observeSnapshots(vehicleId: Long): Flow<List<DtcSnapshotEntity>>

    @Query("SELECT * FROM dtc_snapshots WHERE vehicleId = :vehicleId ORDER BY timeMs")
    suspend fun allSnapshots(vehicleId: Long): List<DtcSnapshotEntity>

    @Insert suspend fun insertSnapshot(s: DtcSnapshotEntity): Long

    @Query("SELECT * FROM write_log WHERE vehicleId = :vehicleId ORDER BY timeMs DESC")
    fun observeWrites(vehicleId: Long): Flow<List<WriteLogEntity>>

    @Query("SELECT * FROM write_log WHERE vehicleId = :vehicleId ORDER BY timeMs")
    suspend fun allWrites(vehicleId: Long): List<WriteLogEntity>

    @Insert suspend fun insertWrite(w: WriteLogEntity): Long

    @Query("SELECT * FROM observations WHERE vehicleId = :vehicleId ORDER BY timeMs DESC LIMIT 50")
    fun observeObservations(vehicleId: Long): Flow<List<ObservationEntity>>

    @Query("SELECT * FROM observations WHERE vehicleId = :vehicleId ORDER BY timeMs")
    suspend fun allObservations(vehicleId: Long): List<ObservationEntity>

    @Insert suspend fun insertObservation(o: ObservationEntity): Long
}

@Dao
interface MaintenanceDao {
    @Query("SELECT * FROM maintenance WHERE vehicleId = :vehicleId ORDER BY timeMs DESC")
    fun observe(vehicleId: Long): Flow<List<MaintenanceEntity>>

    @Query("SELECT * FROM maintenance WHERE vehicleId = :vehicleId ORDER BY timeMs")
    suspend fun all(vehicleId: Long): List<MaintenanceEntity>

    @Insert suspend fun insert(m: MaintenanceEntity): Long
    @Query("DELETE FROM maintenance WHERE id = :id") suspend fun delete(id: Long)
}
