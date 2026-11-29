package app.komorebi.core.repo

import org.json.JSONObject

/** Why the repo index or a plugin download was rejected (spec §7.4 chain). */
enum class RepoError {
    BAD_BASE_URL,
    BAD_PUBLIC_KEY,
    INDEX_DOWNLOAD_FAILED,
    SIGNATURE_INVALID,
    BAD_INDEX,
    ENTRY_DOWNLOAD_FAILED,
    SIZE_MISMATCH,
    SHA_MISMATCH,
}

class RepoException(val error: RepoError, message: String) : Exception(message)

/**
 * Index parsing (spec §7.4 entries: `{id, name, version, type, url, sha256,
 * size}`). Strict: an entry missing a field, with a non-https URL, a
 * malformed SHA-256 or a bogus version invalidates the whole listing — a
 * signed index that lies about a ZIP defeats the verification chain.
 */
object RepoIndexParser {

    private val SHA256_HEX = Regex("^[0-9a-fA-F]{64}$")

    /**
     * [allowInsecure] exists for tests only (MockWebServer speaks plain http
     * on localhost); production always enforces the §7.4 https-only rule.
     */
    fun parse(json: String, allowInsecure: Boolean = false): List<RepoEntry> {
        val plugins = try {
            JSONObject(json).getJSONArray("plugins")
        } catch (e: Exception) {
            throw RepoException(RepoError.BAD_INDEX, "index.json has no 'plugins' array")
        }
        val entries = mutableListOf<RepoEntry>()
        for (i in 0 until plugins.length()) {
            entries += entry(plugins.optJSONObject(i) ?: continue, allowInsecure)
        }
        if (entries.isEmpty()) {
            throw RepoException(RepoError.BAD_INDEX, "index.json lists no plugins")
        }
        val ids = entries.map { it.id }
        if (ids.size != ids.toSet().size) {
            throw RepoException(RepoError.BAD_INDEX, "duplicate plugin id in index")
        }
        return entries
    }

    private fun entry(obj: JSONObject, allowInsecure: Boolean): RepoEntry {
        val id = obj.optStringOrNull("id") ?: fail("missing 'id'")
        val name = obj.optStringOrNull("name") ?: fail("'$id' is missing 'name'")
        val type = obj.optStringOrNull("type") ?: fail("'$id' is missing 'type'")
        val url = obj.optStringOrNull("url") ?: fail("'$id' is missing 'url'")
        val httpsOk = url.startsWith("https://") || allowInsecure
        if (!httpsOk) fail("'$id' url must be https-only (§7.4), got '$url'")
        val sha256 = obj.optStringOrNull("sha256") ?: fail("'$id' is missing 'sha256'")
        if (!SHA256_HEX.matches(sha256)) fail("'$id' sha256 is not a 64-hex digest")
        val version = if (obj.has("version") &&
            !obj.isNull("version")
        ) {
            obj.optInt("version", -1)
        } else {
            -1
        }
        if (version <= 0) fail("'$id' version must be a positive integer")
        val size = obj.optLong("size", -1L)
        if (size < 0) fail("'$id' size must be ≥ 0")
        return RepoEntry(id, name, version, type, url, sha256, size)
    }

    private fun fail(message: String): Nothing = throw RepoException(RepoError.BAD_INDEX, message)
}

private fun JSONObject.optStringOrNull(key: String): String? {
    if (!has(key) || isNull(key)) return null
    val value = optString(key)
    return value.ifBlank { null }
}
