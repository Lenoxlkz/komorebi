package app.komorebi.core.plugin

import android.content.Context
import app.komorebi.core.data.db.AppDatabase
import app.komorebi.core.data.db.CheckerState
import app.komorebi.core.data.db.PluginEntity
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipInputStream

/** Why a plugin ZIP was rejected (spec §7.2/§7.4 rules). */
enum class InstallRejectReason {
    ZIP_TOO_LARGE,
    BAD_ZIP,
    BAD_MANIFEST,
    MATCHES_NOT_HTTPS,
    ICON_MISSING,
    ICON_INVALID,
    ICON_TOO_LARGE,
}

class PluginInstallException(val reason: InstallRejectReason, message: String) : Exception(message)

/**
 * Plugin lifecycle (spec §7.3): ZIP → validate → extract to
 * `files/plugins/<id>/` → register in Room → enabled. Installing again with
 * the same id replaces the files (update path) and never touches user data.
 */
class PluginInstaller(private val context: Context, private val db: AppDatabase) {
    fun pluginDir(pluginId: String): File = File(File(context.filesDir, "plugins"), pluginId)

    suspend fun installFromZip(zip: File, repoUrl: String? = null): PluginEntity {
        if (zip.length() > MAX_ZIP_BYTES) {
            throw PluginInstallException(
                InstallRejectReason.ZIP_TOO_LARGE,
                "ZIP is ${(zip.length() + 1023) / 1024} KB, cap is ${MAX_ZIP_BYTES / 1024} KB (§7.4)",
            )
        }
        return installFromZip(zip.readBytes(), repoUrl)
    }

    suspend fun installFromZip(zipBytes: ByteArray, repoUrl: String? = null): PluginEntity {
        if (zipBytes.size > MAX_ZIP_BYTES) {
            throw PluginInstallException(
                InstallRejectReason.ZIP_TOO_LARGE,
                "ZIP is ${(zipBytes.size + 1023) / 1024} KB, cap is ${MAX_ZIP_BYTES / 1024} KB (§7.4)",
            )
        }
        val manifest = readManifest(zipBytes)
        val iconBytes = readEntry(zipBytes, manifest.icon)
            ?: throw PluginInstallException(
                InstallRejectReason.ICON_MISSING,
                "icon file '${manifest.icon}' is not inside the ZIP",
            )
        val iconSize = WebpDimensions.parse(iconBytes)
            ?: throw PluginInstallException(
                InstallRejectReason.ICON_INVALID,
                "icon file '${manifest.icon}' is not a readable WebP",
            )
        if (iconSize.width > MAX_ICON_EDGE || iconSize.height > MAX_ICON_EDGE) {
            throw PluginInstallException(
                InstallRejectReason.ICON_TOO_LARGE,
                "icon is ${iconSize.width}x${iconSize.height}, cap is ${MAX_ICON_EDGE}px (§7.4)",
            )
        }
        val dir = pluginDir(manifest.id)
        dir.deleteRecursively()
        dir.mkdirs()
        extractAll(zipBytes, dir)
        val entity = PluginEntity(
            id = manifest.id,
            name = manifest.name,
            version = manifest.version,
            type = manifest.type,
            enabled = true,
            repoUrl = repoUrl,
            settingsJson = "{}",
            nextCheckAt = 0L,
            checkerState = CheckerState.UNVERIFIED,
        )
        db.pluginDao().upsert(entity)
        return entity
    }

    /**
     * Full wipe (spec §9.4): Room cascade + plugin files + web session
     * profile. The profile callback is wired by core/web (#6); until then it
     * is simply not invoked.
     */
    suspend fun uninstall(pluginId: String, deleteProfile: (suspend (String) -> Unit)? = null) {
        db.pluginDao().deleteCascade(pluginId)
        pluginDir(pluginId).deleteRecursively()
        deleteProfile?.invoke(pluginId)
    }

    private fun readManifest(zipBytes: ByteArray): PluginManifest {
        val text = readEntry(zipBytes, MANIFEST_FILE)
            ?: throw PluginInstallException(
                InstallRejectReason.BAD_MANIFEST,
                "the ZIP does not contain $MANIFEST_FILE (§7.1)",
            )
        return PluginManifestParser.parse(String(text, Charsets.UTF_8))
    }

    private fun readEntry(zipBytes: ByteArray, name: String): ByteArray? {
        var sawAnyEntry = false
        try {
            ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    sawAnyEntry = true
                    if (entry.name == name) return zis.readBytes()
                }
            }
        } catch (e: Exception) {
            throw PluginInstallException(
                InstallRejectReason.BAD_ZIP,
                "not a readable ZIP: ${e.message}",
            )
        }
        // ZipInputStream treats non-ZIP bytes as "no entries" instead of failing;
        // an empty stream is a corrupt artifact, not a plugin (§7.1).
        if (!sawAnyEntry) {
            throw PluginInstallException(
                InstallRejectReason.BAD_ZIP,
                "the data contains no ZIP entries",
            )
        }
        return null
    }

    private fun extractAll(zipBytes: ByteArray, target: File) {
        try {
            ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.isDirectory) {
                        entry.name.safeChild(target)?.mkdirs() ?: throw zipSlip(entry.name)
                        zis.closeEntry()
                        continue
                    }
                    val out = entry.name.safeChild(target)
                        ?: throw zipSlip(entry.name)
                    out.parentFile?.mkdirs()
                    out.outputStream().use { zis.copyTo(it) }
                    zis.closeEntry()
                }
            }
        } catch (e: PluginInstallException) {
            throw e
        } catch (e: Exception) {
            throw PluginInstallException(
                InstallRejectReason.BAD_ZIP,
                "not a readable ZIP: ${e.message}",
            )
        }
    }

    /** Resolves a ZIP entry name inside [target], or null when it escapes it (zip-slip). */
    private fun String.safeChild(target: File): File? {
        val child = File(target, this)
        val base = target.canonicalPath + File.separator
        return if (child.canonicalPath.startsWith(base)) child else null
    }

    private fun zipSlip(name: String) = PluginInstallException(
        InstallRejectReason.BAD_ZIP,
        "unsafe ZIP entry '$name' escapes the plugin folder",
    )

    companion object {
        const val MAX_ZIP_BYTES = 512 * 1024
        const val MAX_ICON_EDGE = 512
        const val MANIFEST_FILE = "manifest.json"
    }
}
