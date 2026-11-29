package app.komorebi.core.plugin

import org.json.JSONObject

/**
 * Per-plugin settings (spec §9.7, issue #16), persisted in
 * `PluginEntity.settingsJson` (written `"{}"` at install). Every field is
 * nullable on purpose: `null` means "inherit" — cookies/UA from the
 * manifest, check cadence from the global schedule, adblock from the
 * manifest blocklist. Notifications live in DataStore prefs (§9.6, #13).
 *
 * Backed by one JSON object; unknown keys survive round-trips.
 */
data class PluginSettings(
    val thirdPartyCookies: Boolean? = null,
    val userAgent: String? = null,
    val adblock: Boolean? = null,
    val checkIntervalHours: Long? = null,
) {
    fun toJson(): String {
        val obj = JSONObject()
        thirdPartyCookies?.let { obj.put(KEY_COOKIES, it) }
        userAgent?.let { obj.put(KEY_UA, it) }
        adblock?.let { obj.put(KEY_ADBLOCK, it) }
        checkIntervalHours?.let { obj.put(KEY_INTERVAL, it) }
        return obj.toString()
    }

    companion object {
        private const val KEY_COOKIES = "thirdPartyCookies"
        private const val KEY_UA = "userAgent"
        private const val KEY_ADBLOCK = "adblock"
        private const val KEY_INTERVAL = "checkIntervalHours"

        val DEFAULT = PluginSettings()

        fun fromJson(json: String?): PluginSettings {
            if (json.isNullOrBlank()) return DEFAULT
            return runCatching {
                val obj = JSONObject(json)
                PluginSettings(
                    thirdPartyCookies = obj.optBooleanOrNull(KEY_COOKIES),
                    userAgent = obj.optStringOrNull(KEY_UA),
                    adblock = obj.optBooleanOrNull(KEY_ADBLOCK),
                    checkIntervalHours = obj.optLongOrNull(KEY_INTERVAL),
                )
            }.getOrDefault(DEFAULT)
        }

        private fun JSONObject.optBooleanOrNull(key: String): Boolean? =
            if (has(key) && !isNull(key)) optBoolean(key) else null

        private fun JSONObject.optStringOrNull(key: String): String? =
            if (has(key) && !isNull(key)) optString(key).ifBlank { null } else null

        private fun JSONObject.optLongOrNull(key: String): Long? =
            if (has(key) && !isNull(key)) optLong(key) else null
    }
}
