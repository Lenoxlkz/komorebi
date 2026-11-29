package app.komorebi.core.web

import android.content.Context
import app.komorebi.core.player.VideoRules
import app.komorebi.core.plugin.PluginSettings
import app.komorebi.core.reader.ReaderRules
import org.json.JSONObject
import java.io.File

/**
 * §8.1 session setup read from the installed plugin's manifest.json
 * (`files/plugins/<id>/manifest.json`): the §7.5-whitelisted dispatcher
 * config composed into the document-start script, plus the bridge rules.
 * Selectors are read straight from the raw manifest (see #5's manifest
 * KDoc) — the parser only validates required fields.
 */
object SessionSetup {

    data class Config(
        val matches: Set<String>,
        val thirdPartyCookies: Boolean,
        val type: String,
        val baseUrl: String,
        val documentScript: String,
        /** §7.2 manifest blocklist (host globs), enforced per §9.7 adblock. */
        val block: Set<String> = emptySet(),
        /** Per-plugin override (§9.7); null = the default sanitized UA. */
        val userAgent: String? = null,
        /** §7.2 Level 2 reader rules; null = plugin has no native reader. */
        val readerRules: ReaderRules? = null,
        /** §7.2 Level 2 video rules; null = plugin has no native player. */
        val videoRules: VideoRules? = null,
        /** §7.2/§8.5 selector for the next chapter link (prerender). */
        val prerenderNext: String? = null,
    )

    fun forPlugin(context: Context, pluginId: String, settings: PluginSettings? = null): Config {
        val manifestFile = File(File(context.filesDir, "plugins"), "$pluginId/manifest.json")
        val json = manifestFile.readText()
        return forManifest(context, json, settings)
    }

    fun forManifest(
        context: Context,
        manifestJson: String,
        settings: PluginSettings? = null,
    ): Config {
        val manifest = JSONObject(manifestJson)
        val matches = manifest.optJSONArray("matches")
            ?.let { array -> (0 until array.length()).mapNotNull { array.optString(it) } }
            ?.toSet()
            ?: emptySet()
        val effectiveSettings = settings ?: PluginSettings.DEFAULT
        return Config(
            matches = matches,
            thirdPartyCookies = effectiveSettings.thirdPartyCookies
                ?: manifest.optBoolean("thirdPartyCookies", false),
            type = manifest.optString("type"),
            baseUrl = manifest.optString("baseUrl"),
            block = manifest.optJSONArray("block")
                ?.let { array -> (0 until array.length()).mapNotNull { array.optString(it) } }
                ?.toSet()
                ?: emptySet(),
            userAgent = effectiveSettings.userAgent ?: manifest.optStringOrNull("userAgent"),
            readerRules = manifest.optJSONObject("reader")?.let { ReaderRules.fromJson(it) },
            videoRules = manifest.optJSONObject("video")?.let { VideoRules.fromJson(it) },
            prerenderNext = manifest.optStringOrNull("prerenderNext"),
            documentScript = DispatcherScript.compose(
                DispatcherScript.load(context),
                DispatcherScript.configFor(manifest).toString(),
            ),
        )
    }
}

private fun JSONObject.optStringOrNull(key: String): String? =
    if (has(key) && !isNull(key)) optString(key).ifBlank { null } else null
