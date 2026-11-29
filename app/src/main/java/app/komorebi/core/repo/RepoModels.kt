package app.komorebi.core.repo

/** One plugin listed in the signed repo index (spec §7.4). */
data class RepoEntry(
    val id: String,
    val name: String,
    val version: Int,
    val type: String,
    val url: String,
    val sha256: String,
    val size: Long,
) {
    /** True when the ZIP carries a different version than the installed plugin. */
    fun isNewerThan(installedVersion: Int): Boolean = version > installedVersion
}

/**
 * A fetched repo index: parsed entries plus the exact bytes and signature
 * they were verified against, so the download step can prove it came from
 * the same (signed) listing.
 */
data class RepoIndex(val entries: List<RepoEntry>, val baseUrl: String, val official: Boolean)
