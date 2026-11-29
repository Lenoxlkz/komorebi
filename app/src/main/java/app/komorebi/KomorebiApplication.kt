package app.komorebi

import android.app.Application
import app.komorebi.core.data.db.AppDatabase
import app.komorebi.core.data.prefs.KomorebiPrefs

/**
 * Application scope providers (spec §3): the Room database is the single
 * app-wide instance; every ViewModel reaches it through the factory.
 */
class KomorebiApplication : Application() {
    val database: AppDatabase by lazy { AppDatabase.create(this) }
    val prefs: KomorebiPrefs by lazy { KomorebiPrefs.fromContext(this) }
}
