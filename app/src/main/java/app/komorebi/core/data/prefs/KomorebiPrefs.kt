package app.komorebi.core.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Appearance theme values (spec §9.8). */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/**
 * DataStore preferences (spec §6): tour_done, theme, grid size, checker
 * interval, wifi-only, repo URL, last app-update check and the notification
 * channel opt-ins (§9.6/§9.8). Reads are reactive Flows, writes are suspend.
 */
class KomorebiPrefs(private val dataStore: DataStore<Preferences>) {

    private object Keys {
        val TOUR_DONE = booleanPreferencesKey("tour_done")
        val THEME = stringPreferencesKey("theme")
        val GRID_SIZE = intPreferencesKey("grid_size")
        val CHECKER_INTERVAL_HOURS = longPreferencesKey("checker_interval_hours")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val REPO_URL = stringPreferencesKey("repo_url")
        val LAST_APP_UPDATE_CHECK = longPreferencesKey("last_app_update_check")
        val LAST_MANUAL_CHECK = longPreferencesKey("last_manual_check")
        val NOTIF_UPDATES_ENABLED = booleanPreferencesKey("notif_updates_enabled")
        val NOTIF_APP_ENABLED = booleanPreferencesKey("notif_app_enabled")
    }

    val tourDone: Flow<Boolean> = dataStore.data.map { it[Keys.TOUR_DONE] ?: false }

    val theme: Flow<ThemeMode> = dataStore.data.map { prefs ->
        prefs[Keys.THEME]?.let(ThemeMode::valueOf) ?: ThemeMode.SYSTEM
    }

    val gridSize: Flow<Int> = dataStore.data.map { it[Keys.GRID_SIZE] ?: DEFAULT_GRID_SIZE }

    val checkerIntervalHours: Flow<Long> =
        dataStore.data.map { it[Keys.CHECKER_INTERVAL_HOURS] ?: DEFAULT_CHECKER_INTERVAL_HOURS }

    val wifiOnly: Flow<Boolean> = dataStore.data.map { it[Keys.WIFI_ONLY] ?: true }

    val repoUrl: Flow<String?> = dataStore.data.map { it[Keys.REPO_URL] }

    val lastAppUpdateCheck: Flow<Long> =
        dataStore.data.map { it[Keys.LAST_APP_UPDATE_CHECK] ?: 0L }

    /** §10.6 throttle: when the last manual (pull-to-refresh) check ran. */
    val lastManualCheck: Flow<Long> = dataStore.data.map { it[Keys.LAST_MANUAL_CHECK] ?: 0L }

    val notifUpdatesEnabled: Flow<Boolean> =
        dataStore.data.map { it[Keys.NOTIF_UPDATES_ENABLED] ?: false }

    val notifAppEnabled: Flow<Boolean> =
        dataStore.data.map { it[Keys.NOTIF_APP_ENABLED] ?: false }

    /** Per-plugin notification opt-in (§9.6); default off — it is opt-in. */
    fun notifyPluginEnabled(pluginId: String): Flow<Boolean> =
        dataStore.data.map { it[notifyPluginKey(pluginId)] ?: false }

    /** Ids of plugins whose notification opt-in is on (worker gate, §9.6). */
    val notifyEnabledPluginIds: Flow<Set<String>> = dataStore.data.map { prefs ->
        prefs.asMap()
            .filter { (key, value) -> key.name.startsWith("notif_plugin_") && value == true }
            .keys.map { it.name.removePrefix("notif_plugin_") }
            .toSet()
    }

    /**
     * §9.8 (#21): raw typed snapshot for the backup — JSON-safe values only
     * (Boolean/Int/Long/String). The codec keeps the declared type with the
     * name because DataStore keys are type-scoped per name.
     */
    suspend fun snapshot(): Map<String, Any> = dataStore.data.first().asMap()
        .filterValues { it is Boolean || it is Int || it is Long || it is String }
        .mapKeys { it.key.name }

    /**
     * §9.8 (#21): restore writes each key with the runtime type it carries;
     * unknown value types are skipped honestly — a bad key never kills the
     * whole restore.
     */
    suspend fun restore(values: Map<String, Any>) {
        dataStore.edit { prefs ->
            values.forEach { (name, value) ->
                when (value) {
                    is Boolean -> prefs[booleanPreferencesKey(name)] = value
                    is Int -> prefs[intPreferencesKey(name)] = value
                    is Long -> prefs[longPreferencesKey(name)] = value
                    is String -> prefs[stringPreferencesKey(name)] = value
                    else -> Unit // §15.3: skip, never crash
                }
            }
        }
    }

    suspend fun setTourDone(done: Boolean) {
        dataStore.edit { it[Keys.TOUR_DONE] = done }
    }

    suspend fun setTheme(mode: ThemeMode) {
        dataStore.edit { it[Keys.THEME] = mode.name }
    }

    suspend fun setGridSize(size: Int) {
        dataStore.edit { it[Keys.GRID_SIZE] = size }
    }

    suspend fun setCheckerIntervalHours(hours: Long) {
        dataStore.edit { it[Keys.CHECKER_INTERVAL_HOURS] = hours }
    }

    suspend fun setWifiOnly(wifiOnly: Boolean) {
        dataStore.edit { it[Keys.WIFI_ONLY] = wifiOnly }
    }

    suspend fun setRepoUrl(url: String?) {
        dataStore.edit { if (url == null) it.remove(Keys.REPO_URL) else it[Keys.REPO_URL] = url }
    }

    suspend fun setLastAppUpdateCheck(at: Long) {
        dataStore.edit { it[Keys.LAST_APP_UPDATE_CHECK] = at }
    }

    suspend fun setLastManualCheck(at: Long) {
        dataStore.edit { it[Keys.LAST_MANUAL_CHECK] = at }
    }

    suspend fun setNotifUpdatesEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.NOTIF_UPDATES_ENABLED] = enabled }
    }

    suspend fun setNotifAppEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.NOTIF_APP_ENABLED] = enabled }
    }

    suspend fun setNotifyPluginEnabled(pluginId: String, enabled: Boolean) {
        dataStore.edit { it[notifyPluginKey(pluginId)] = enabled }
    }

    private fun notifyPluginKey(pluginId: String) = booleanPreferencesKey("notif_plugin_$pluginId")

    companion object {
        const val DEFAULT_GRID_SIZE = 3
        const val DEFAULT_CHECKER_INTERVAL_HOURS = 6L

        /** Production store wired to the app context (§5, core/data). */
        fun fromContext(context: Context): KomorebiPrefs = KomorebiPrefs(context.komorebiDataStore)
    }
}

/** Single preferences file for the whole app (spec §6). */
private val Context.komorebiDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "komorebi_prefs",
)
