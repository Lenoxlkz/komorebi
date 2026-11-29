package app.komorebi.core.repo

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest

/**
 * Fetches and verifies the plugin repo (spec §7.4, issue #15). The chain:
 * **index signature** (ECDSA P-256 over the raw index.json bytes, key pinned
 * in the app) → **per-ZIP SHA-256** against the signed entry → **https-only
 * URLs** (base + entries) → **size cap** on every download. A tampered ZIP
 * or an unsigned/unfalsifiable index dies before any install touches disk.
 */
class PluginRepoClient(
    private val http: OkHttpClient = OkHttpClient(),
    private val publicKeyPem: String = OfficialRepo.PUBLIC_KEY_PEM,
    private val maxSizeBytes: Long = PluginRepoLimits.MAX_ZIP_BYTES,
    /** Tests only: MockWebServer speaks plain http on localhost. */
    private val allowInsecureBaseUrl: Boolean = false,
) {

    suspend fun fetchIndex(baseUrl: String): RepoIndex = withContext(Dispatchers.IO) {
        val normalized = baseUrl.trimEnd('/')
        if (!normalized.startsWith("https://") && !allowInsecureBaseUrl) {
            throw RepoException(RepoError.BAD_BASE_URL, "repo URL must be https-only (§7.4)")
        }
        val key = RepoSignatureVerifier.publicKey(publicKeyPem)
        val indexBytes = download("$normalized/index.json", RepoError.INDEX_DOWNLOAD_FAILED)
        val signature = String(
            download("$normalized/index.json.sig", RepoError.INDEX_DOWNLOAD_FAILED),
            Charsets.UTF_8,
        ).trim()
        val official = RepoSignatureVerifier.verify(indexBytes, signature, key)
        val entries = RepoIndexParser.parse(
            String(indexBytes, Charsets.UTF_8),
            allowInsecure = allowInsecureBaseUrl,
        )
        RepoIndex(entries, normalized, official)
    }

    /**
     * Downloads the entry's ZIP and verifies size + SHA-256 against the
     * signed listing before returning any bytes to the installer.
     */
    suspend fun downloadEntryZip(entry: RepoEntry): ByteArray = withContext(Dispatchers.IO) {
        if (!entry.url.startsWith("https://") && !allowInsecureBaseUrl) {
            throw RepoException(RepoError.BAD_BASE_URL, "entry url must be https-only (§7.4)")
        }
        val bytes = download(entry.url, RepoError.ENTRY_DOWNLOAD_FAILED, entry.size)
        if (bytes.size.toLong() != entry.size) {
            throw RepoException(
                RepoError.SIZE_MISMATCH,
                "'${entry.id}' downloaded ${bytes.size} bytes, index says ${entry.size}",
            )
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
        if (!digest.equals(entry.sha256, ignoreCase = true)) {
            throw RepoException(
                RepoError.SHA_MISMATCH,
                "'${entry.id}' hash $digest does not match the signed index ${entry.sha256}",
            )
        }
        bytes
    }

    private fun download(url: String, error: RepoError, knownSize: Long? = null): ByteArray {
        val call = http.newCall(Request.Builder().url(url).build())
        val response = try {
            call.execute()
        } catch (e: Exception) {
            throw RepoException(error, "$url unreachable: ${e.message}")
        }
        response.use { res ->
            if (!res.isSuccessful) {
                throw RepoException(error, "$url answered HTTP ${res.code}")
            }
            val body = res.body ?: throw RepoException(error, "$url returned an empty body")
            val cap = knownSize?.coerceAtMost(maxSizeBytes) ?: maxSizeBytes
            val bytes = body.byteStream().use { stream ->
                val buffer = ByteArray(64 * 1024)
                var out = ByteArray(0)
                while (true) {
                    val read = stream.read(buffer)
                    if (read < 0) break
                    if (out.size + read > cap) {
                        throw RepoException(
                            RepoError.SIZE_MISMATCH,
                            "$url exceeds the ${maxSizeBytes / 1024} KB cap (§7.4)",
                        )
                    }
                    out += buffer.copyOf(read)
                }
                out
            }
            return bytes
        }
    }
}

/** §7.4 size cap — the same 512 KB the local installer enforces. */
object PluginRepoLimits {
    const val MAX_ZIP_BYTES: Long = 512 * 1024
}

private fun ByteArray.toHexString(): String = joinToString("") { "%02x".format(it) }
