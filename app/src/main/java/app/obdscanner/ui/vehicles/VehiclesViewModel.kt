package app.obdscanner.ui.vehicles

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.obdscanner.AppContainer
import app.obdscanner.data.db.MaintenanceEntity
import app.obdscanner.data.db.VehicleEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class VehiclesViewModel(private val c: AppContainer) : ViewModel() {
    val vehicles: StateFlow<List<VehicleEntity>> = c.db.vehicles().observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun observe(id: Long): Flow<VehicleEntity?> = c.db.vehicles().observe(id)
    fun maintenance(id: Long): Flow<List<MaintenanceEntity>> = c.db.maintenance().observe(id)

    suspend fun save(v: VehicleEntity): Long {
        return if (v.id == 0L) c.db.vehicles().insert(v).also { id ->
            if (c.settings.current().activeVehicleId == null) c.settings.update { it.copy(activeVehicleId = id) }
        } else {
            c.db.vehicles().update(v)
            if (c.settings.current().activeVehicleId == v.id) c.session.restart()
            v.id
        }
    }

    fun delete(v: VehicleEntity) = viewModelScope.launch {
        v.photoPath?.let { File(it).delete() }
        c.db.vehicles().delete(v)
        if (c.settings.current().activeVehicleId == v.id) {
            val next = c.db.vehicles().allReal().firstOrNull()?.id
            c.settings.update { it.copy(activeVehicleId = next) }
        }
    }

    fun calibrateOdometer(v: VehicleEntity, dashKm: Double) = viewModelScope.launch {
        c.db.vehicles().get(v.id)?.let { fresh ->
            c.db.vehicles().update(fresh.copy(odoDashKm = dashKm, odoCounterAtCalibrationKm = fresh.distanceCounterKm, odoCalibratedAtMs = System.currentTimeMillis()))
        }
    }

    fun addMaintenance(m: MaintenanceEntity) = viewModelScope.launch { c.db.maintenance().insert(m) }
    fun deleteMaintenance(id: Long) = viewModelScope.launch { c.db.maintenance().delete(id) }

    suspend fun export(id: Long): String = c.profiles.export(id)
    suspend fun import(text: String): Long = c.profiles.import(text)

    /** Copies a picked photo into private storage, downscaled. Never uploaded anywhere. */
    suspend fun storePhoto(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: return@runCatching null
            val scale = 640f / maxOf(bmp.width, bmp.height)
            val scaled = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
            val dir = File(context.filesDir, "photos").apply { mkdirs() }
            val f = File(dir, "vehicle_${System.currentTimeMillis()}.jpg")
            f.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            f.absolutePath
        }.getOrNull()
    }
}
