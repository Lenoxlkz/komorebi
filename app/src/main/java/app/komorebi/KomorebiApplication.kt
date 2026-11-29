package app.komorebi

import android.app.Application
import androidx.work.Configuration
import app.komorebi.core.checker.CheckerWorker
import app.komorebi.core.data.db.AppDatabase
import app.komorebi.core.data.prefs.KomorebiPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Application scope providers (spec §3): the Room database is the single
 * app-wide instance; every ViewModel reaches it through the factory. The
 * checker worker is (re)scheduled on every start so constraints track the
 * current prefs (§10.2). WorkManager initializes on demand
 * (`Configuration.Provider` — the manifest initializer is removed), which
 * also keeps Robolectric tests free of eager WorkManager setup.
 */
class KomorebiApplication :
    Application(),
    Configuration.Provider {

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    val database: AppDatabase by lazy { AppDatabase.create(this) }
    val prefs: KomorebiPrefs by lazy { KomorebiPrefs.fromContext(this) }

    override fun onCreate() {
        super.onCreate()
        CoroutineScope(Dispatchers.Default).launch {
            CheckerWorker.schedule(
                this@KomorebiApplication,
                intervalHours = prefs.checkerIntervalHours.first(),
                wifiOnly = prefs.wifiOnly.first(),
            )
        }
    }
}
