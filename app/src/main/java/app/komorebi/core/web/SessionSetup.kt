package app.komorebi.core.web

import android.content.Context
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
    )

    fun forPlugin(context: Context, pluginId: String): Config {
        val manifestFile = File(File(context.filesDir, "plugins"), "$pluginId/manifest.json")
        val json = manifestFile.readText()
        return forManifest(context, json)
    }

    fun forManifest(context: Context, manifestJson: String): Config {
        val manifest = JSONObject(manifestJson)
        val matches = manifest.optJSONArray("matches")
            ?.let { array -> (0 until array.length()).mapNotNull { array.optString(it) } }
            ?.toSet()
            ?: emptySet()
        return Config(
            matches = matches,
            thirdPartyCookies = manifest.optBoolean("thirdPartyCookies", false),
            type = manifest.optString("type"),
            baseUrl = manifest.optString("baseUrl"),
            documentScript = DispatcherScript.compose(
                DispatcherScript.load(context),
                DispatcherScript.configFor(manifest).toString(),
            ),
        )
    }
}
