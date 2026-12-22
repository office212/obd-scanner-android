package app.obdscanner.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        VehicleEntity::class, TripEntity::class, TripPointEntity::class, StopEntity::class, FillUpEntity::class,
        DtcSnapshotEntity::class, WriteLogEntity::class, MaintenanceEntity::class, ObservationEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun vehicles(): VehicleDao
    abstract fun trips(): TripDao
    abstract fun stops(): StopDao
    abstract fun fillUps(): FillUpDao
    abstract fun diagnostics(): DiagnosticsDao
    abstract fun maintenance(): MaintenanceDao

    companion object {
        /** v2: trips record connection gaps (time without data), so a recovered drop keeps one honest trip. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN gapMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE trips ADD COLUMN gapCount INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "obd.db").addMigrations(MIGRATION_1_2).build()
    }
}
