package app.komorebi.core.checker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.komorebi.KomorebiApplication
import app.komorebi.core.plugin.PluginSettings
import app.komorebi.core.web.AndroidWebKitRuntime
import app.komorebi.core.web.PluginProfiles
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * §10.2: WorkManager periodic worker. Selects items whose plugin's
 * `nextCheckAt` expired (per-plugin interval respected), builds
 * [CheckerEngine.WorkUnit]s and runs the sequential queue. Failures never
 * crash the worker — §10.5 keeps the whole app functional.
 */
class CheckerWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as KomorebiApplication
        val now = System.currentTimeMillis()
        val duePlugins = app.database.pluginDao().getDue(now)
        if (duePlugins.isEmpty()) return Result.success()

        val items = app.database.libraryDao().getForPlugins(duePlugins.map { it.id })
        val units = items.mapNotNull { item ->
            val plugin = duePlugins.first { it.id == item.pluginId }
            val manifest =
                readInstalledManifest(applicationContext, plugin.id) ?: return@mapNotNull null
            val config = CheckerConfig.fromManifest(manifest) ?: return@mapNotNull null
            // §9.7: the per-plugin settings override the manifest cadence.
            val settings = PluginSettings.fromJson(plugin.settingsJson)
            CheckerEngine.WorkUnit(item, plugin, withSettings(config, settings))
        }.take(CheckerEngine.DEFAULT_BATCH_CAP)
        if (units.isEmpty()) return Result.success()

        val engine = CheckerEngineFactory(applicationContext).create()
        engine.runBatch(units, app.prefs.checkerIntervalHours.first())

        // §9.6: grouped notifications, opt-in per plugin — the notifier also
        // gates on POST_NOTIFICATIONS (§13, requested in context, not here).
        val enabledPlugins = app.prefs.notifyEnabledPluginIds.first()
        if (enabledPlugins.isNotEmpty()) {
            val fresh = app.database.updateEventDao().getFeedRows()
                .filter { !it.read && it.pluginId in enabledPlugins }
            if (fresh.isNotEmpty()) {
                UpdateNotifier.post(applicationContext, fresh, enabledPlugins)
            }
        }
        return Result.success()
    }

    companion object {
        private const val PERIODIC_NAME = "checker_periodic"
        private const val MANUAL_NAME = "checker_manual"

        /** Global cadence (§10.2: 6/12/24 h configurable, wifi-only optional). */
        fun schedule(context: Context, intervalHours: Long, wifiOnly: Boolean) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                periodicRequest(intervalHours, wifiOnly),
            )
        }

        /**
         * §10.2 request builder: period = configured hours (coerced ≥ 1),
         * network always required, wifi-only adds UNMETERED + battery-not-low
         * (the "optional wifi+battery" of the spec — charge-friendly checks).
         * Internal so tests can assert period and constraints directly.
         */
        internal fun periodicRequest(intervalHours: Long, wifiOnly: Boolean): PeriodicWorkRequest {
            val periodicHours = intervalHours.coerceAtLeast(1)
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(
                    if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED,
                )
                .setRequiresBatteryNotLow(wifiOnly)
                .build()
            return PeriodicWorkRequestBuilder<CheckerWorker>(
                periodicHours,
                TimeUnit.HOURS,
            ).setConstraints(constraints).build()
        }

        /** §10.6: manual refresh → expedited one-time run (pull-to-refresh). */
        fun runNow(context: Context) {
            val request = OneTimeWorkRequestBuilder<CheckerWorker>().build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                MANUAL_NAME,
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }
    }
}

/** Raw installed manifest (§8.1 layout); null when the plugin vanished. */
fun readInstalledManifest(context: Context, pluginId: String): JSONObject? = runCatching {
    JSONObject(
        File(File(context.filesDir, "plugins"), "$pluginId/manifest.json").readText(),
    )
}.getOrNull()

/**
 * §9.7 (issue #16): per-plugin settings override the manifest's cadence.
 * `null` in the settings means inherit — the manifest value (or the global
 * schedule downstream) stands.
 */
internal fun withSettings(config: CheckerConfig, settings: PluginSettings): CheckerConfig =
    settings.checkIntervalHours?.let { config.copy(intervalHours = it) } ?: config

/** Composition root for the checker stack (single source of wiring). */
class CheckerEngineFactory(private val context: Context) {
    fun create(): CheckerEngine {
        val app = context.applicationContext as KomorebiApplication
        return CheckerEngine(
            context = app,
            db = app.database,
            httpFetcher = OkHttpFetcher(OkHttpClient.Builder().build()),
            domFetcher = DomChecker(PluginProfiles(AndroidWebKitRuntime())),
        )
    }
}
