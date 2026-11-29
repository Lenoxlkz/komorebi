package app.komorebi.core.update

import java.io.File
import java.security.MessageDigest
import java.util.Locale

/**
 * §11 pre-install verification (issue #17): the downloaded APK must match
 * the release's declared SHA-256 and be signed with the same certificate
 * as the installed app. A corrupt or mis-signed file is aborted and removed.
 */
object AppUpdateVerifier {

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Exact match; `null` expected means the release shipped no digest. */
    fun sha256Matches(file: File, expectedSha256: String?): Boolean =
        expectedSha256 == null || sha256Hex(file) == normalize(expectedSha256)

    /**
     * The downloaded APK's signing certificate(s) must equal the installed
     * app's — the §11 rule that stops a swapped payload from installing.
     * `installedCerts` comes from `PackageManager` for our own package,
     * `apkCerts` from `getPackageArchiveInfo` on the download; an APK the
     * framework cannot parse yields no certs and must fail.
     */
    fun certificatesMatch(apkCerts: List<ByteArray>, installedCerts: List<ByteArray>): Boolean =
        apkCerts.isNotEmpty() &&
            installedCerts.isNotEmpty() &&
            apkCerts.all { apk -> installedCerts.any { it.contentEquals(apk) } } &&
            installedCerts.all { installed -> apkCerts.any { it.contentEquals(installed) } }

    private fun normalize(hex: String): String = hex.trim().lowercase(Locale.US)
}
