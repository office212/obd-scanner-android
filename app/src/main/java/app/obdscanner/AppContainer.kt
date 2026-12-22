package app.obdscanner

import android.content.Context
import app.obdscanner.data.db.AppDatabase
import app.obdscanner.data.export.ProfileExporter
import app.obdscanner.data.settings.SettingsRepository
import app.obdscanner.domain.dtc.DtcKnowledgeBase
import app.obdscanner.session.SessionController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Manual dependency injection: one instance of each long-lived object. */
class AppContainer(context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db: AppDatabase = AppDatabase.create(context)
    val settings = SettingsRepository(context)
    val session = SessionController(context, db, settings, appScope)
    val profiles = ProfileExporter(db)
    val dtcKnowledge: DtcKnowledgeBase by lazy { DtcKnowledgeBase.loadFromResources() }
}
