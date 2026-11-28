package app.komorebi.core.plugin

import org.json.JSONArray
import org.json.JSONObject

/**
 * Parsed plugin manifest (spec §7.2). Required: id, name, version, type,
 * baseUrl, matches, icon — everything else activates upper layers and is
 * kept optional here; §8 reads selectors straight from the extracted
 * manifest.json.
 */
data class PluginManifest(
    val id: String,
    val name: String,
    val version: Int,
    val type: String,
    val baseUrl: String,
    val matches: List<String>,
    val icon: String,
    val thirdPartyCookies: Boolean,
    val userAgent: String?,
    val searchUrl: String?,
    val cssFile: String?,
    val jsFile: String?,
)

/** Manifest parsing + validation (spec §7.2 required fields, §7.4 https-only). */
object PluginManifestParser {
    private val ID_REGEX = Regex("""^[A-Za-z0-9][A-Za-z0-9._-]*$""")
    private const val TYPE_MANGA = "manga"
    private const val TYPE_ANIME = "anime"

    fun parse(json: String): PluginManifest {
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            throw PluginInstallException(
                InstallRejectReason.BAD_MANIFEST,
                "manifest.json is not valid JSON: ${e.message}",
            )
        }
        val id = requireText(root, "id")
        if (!ID_REGEX.matches(id)) {
            throw PluginInstallException(
                InstallRejectReason.BAD_MANIFEST,
                "plugin id '$id' must match letters/digits/._- and start alphanumeric",
            )
        }
        val name = requireText(root, "name")
        val version = requireVersion(root)
        val type = requireText(root, "type")
        if (type != TYPE_MANGA && type != TYPE_ANIME) {
            throw PluginInstallException(
                InstallRejectReason.BAD_MANIFEST,
                "type must be '$TYPE_MANGA' or '$TYPE_ANIME', got '$type'",
            )
        }
        val baseUrl = requireText(root, "baseUrl")
        if (!baseUrl.startsWith("https://")) {
            throw PluginInstallException(
                InstallRejectReason.BAD_MANIFEST,
                "baseUrl must be https, got '$baseUrl'",
            )
        }
        val matches = requireMatches(root)
        val icon = requireText(root, "icon")
        return PluginManifest(
            id = id,
            name = name,
            version = version,
            type = type,
            baseUrl = baseUrl,
            matches = matches,
            icon = icon,
            thirdPartyCookies = root.optBoolean("thirdPartyCookies", false),
            userAgent = root.optStringOrNull("userAgent"),
            searchUrl = root.optStringOrNull("searchUrl"),
            cssFile = root.optStringOrNull("css"),
            jsFile = root.optStringOrNull("js"),
        )
    }

    private fun requireText(root: JSONObject, key: String): String {
        val value = root.optStringOrNull(key)
        if (value.isNullOrBlank()) {
            throw PluginInstallException(
                InstallRejectReason.BAD_MANIFEST,
                "missing required field '$key'",
            )
        }
        return value
    }

    private fun requireVersion(root: JSONObject): Int {
        if (!root.has("version") || root.opt("version") == JSONObject.NULL) {
            throw PluginInstallException(
                InstallRejectReason.BAD_MANIFEST,
                "missing required field 'version'",
            )
        }
        // Strict integer: do not coerce "4" or 4.5.
        val version = root.opt("version")
        if (version !is Int) {
            throw PluginInstallException(
                InstallRejectReason.BAD_MANIFEST,
                "version must be a JSON integer, got $version",
            )
        }
        if (version < 1) {
            throw PluginInstallException(
                InstallRejectReason.BAD_MANIFEST,
                "version must be a positive integer, got $version",
            )
        }
        return version
    }

    private fun requireMatches(root: JSONObject): List<String> {
        val raw = root.optJSONArray("matches") ?: JSONArray()
        val matches = (0 until raw.length()).mapNotNull { raw.optStringOrNull(it) }
        if (matches.isEmpty()) {
            throw PluginInstallException(
                InstallRejectReason.BAD_MANIFEST,
                "matches must not be empty",
            )
        }
        val offender = matches.firstOrNull { !it.startsWith("https://") }
        if (offender != null) {
            throw PluginInstallException(
                InstallRejectReason.MATCHES_NOT_HTTPS,
                "matches must be https-only (§7.4), got '$offender'",
            )
        }
        return matches
    }

    private fun JSONObject.optStringOrNull(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = optString(key)
        return value.ifBlank { null }
    }

    private fun JSONArray.optStringOrNull(index: Int): String? {
        if (isNull(index)) return null
        val value = optString(index)
        return value.ifBlank { null }
    }
}
