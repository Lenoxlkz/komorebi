package app.komorebi.core.update

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * §11 (issue #17): check GitHub Releases "latest" for a newer app build.
 * The release's tag is the version (`v0.2.0` style semver), its body is the
 * changelog, and the update is the (single) `.apk` asset. A sibling
 * `<asset>.sha256` asset (preferred) or a `sha256:` line in the body
 * carries the pre-install digest; both feed [AppUpdateVerifier].
 */
data class AppUpdateInfo(
    val versionName: String,
    val changelog: String,
    val apkUrl: String,
    val apkSizeBytes: Long,
    val sha256: String?,
)

object AppUpdateChecker {

    const val DEFAULT_OWNER = "Lenoxlkz"
    const val DEFAULT_REPO = "komorebi"

    fun client(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /** null = up to date or nothing usable published; throws on transport failure. */
    fun fetchLatest(
        owner: String = DEFAULT_OWNER,
        repo: String = DEFAULT_REPO,
        installedVersionName: String,
        client: OkHttpClient = client(),
        baseUrl: String = "https://api.github.com",
    ): AppUpdateInfo? {
        val request = Request.Builder()
            .url("$baseUrl/repos/$owner/$repo/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null // 404: no releases yet
            val release = JSONObject(response.body!!.string())
            val tag = release.optString("tag_name")
            // §11: never downgrade — equal or older release tags are ignored.
            if (!ReleaseVersions.isNewer(tag, installedVersionName)) return null
            val apk = release.optJSONArray("assets")
                ?.let { assets ->
                    (0 until assets.length())
                        .map { assets.getJSONObject(it) }
                        .filter { it.optString("name").endsWith(".apk") }
                        .firstOrNull()
                } ?: return null
            val url = apk.optString("browser_download_url")
            if (url.isBlank()) return null
            return AppUpdateInfo(
                versionName = ReleaseVersions.normalized(tag),
                changelog = release.optString("body").trim(),
                apkUrl = url,
                apkSizeBytes = apk.optLong("size", 0L),
                sha256 = findSha256(release, apk.optString("name"), client),
            )
        }
    }

    /** Sibling `<apk>.sha256` asset first; else a `sha256:` line in the body. */
    private fun findSha256(release: JSONObject, apkName: String, client: OkHttpClient): String? {
        val assets = release.optJSONArray("assets") ?: return sha256FromBody(release)
        val digestAsset = (0 until assets.length())
            .map { assets.getJSONObject(it) }
            .firstOrNull {
                it.optString("name") == "$apkName.sha256" ||
                    it.optString("name") == "sha256.txt"
            }
        if (digestAsset != null) {
            val url = digestAsset.optString("browser_download_url")
            if (url.isNotBlank()) {
                runCatching {
                    client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                        if (r.isSuccessful) return r.body!!.string().trim().split(" ").first()
                    }
                }
            }
        }
        return sha256FromBody(release)
    }

    private fun sha256FromBody(release: JSONObject): String? =
        release.optString("body").lineSequence()
            .firstOrNull { it.trim().startsWith("sha256:", ignoreCase = true) }
            ?.substringAfter(':')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
}

/** §11: strictly-semver compare — equal or older releases never install. */
object ReleaseVersions {

    fun normalized(tag: String): String = tag.removePrefix("v").removePrefix("V").trim()

    fun parse(version: String): List<Int>? {
        val clean = normalized(version)
        if (clean.isEmpty()) return null
        val parts = clean.split(".")
        if (parts.isEmpty() ||
            parts.size > 3 ||
            parts.any { !it.all(Char::isDigit) || it.isEmpty() }
        ) {
            return null
        }
        return parts.map { it.toInt() }
    }

    /**
     * True only when `release` is a *strictly newer* semver than
     * `installed`. A malformed release tag is ignored (no update) rather
     * than guessed — honest behavior for a self-updater.
     */
    fun isNewer(release: String, installed: String): Boolean {
        val rel = parse(release) ?: return false
        val ins = parse(installed) ?: return false
        for (i in 0 until maxOf(rel.size, ins.size)) {
            val r = rel.getOrElse(i) { 0 }
            val i2 = ins.getOrElse(i) { 0 }
            when {
                r > i2 -> return true
                r < i2 -> return false
            }
        }
        return false
    }
}
