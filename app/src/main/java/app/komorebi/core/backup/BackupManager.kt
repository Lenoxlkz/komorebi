package app.komorebi.core.backup

import android.content.Context
import app.komorebi.core.data.db.AppDatabase
import app.komorebi.core.data.db.CategoryEntity
import app.komorebi.core.data.db.ChapterEntity
import app.komorebi.core.data.db.ItemCategoryCrossRefEntity
import app.komorebi.core.data.db.ItemEntity
import app.komorebi.core.data.prefs.KomorebiPrefs
import app.komorebi.core.plugin.PluginInstaller
import app.komorebi.core.repo.PluginRepoClient
import app.komorebi.core.repo.RepoEntry
import app.komorebi.core.repo.RepoIndex

/** What a restore actually did — the UI reports it verbatim (§9.8). */
data class ImportResult(
    val itemsRestored: Int,
    val categoriesRestored: Int,
    val chaptersRestored: Int,
    val pluginsReinstalled: Int,
    /** Plugins whose repo download failed — data still restored (§15.3). */
    val pluginsFailed: List<String>,
)

/**
 * Backup/restore engine (§9.8, issue #21). Export snapshots the library
 * (items + categories + assignments + chapters), the plugin references
 * (id + version + repo) and the prefs into versioned JSON. Restore merges
 * by natural identity (`pluginId + url` for items, name for categories,
 * url for chapters) so it is safe on a clean install AND on an existing
 * library, and re-downloads missing plugins from their repos. Cookies and
 * sessions are never part of this: they live in WebView profiles the
 * backup code cannot even reach.
 */
class BackupManager(
    context: Context,
    private val db: AppDatabase,
    private val prefs: KomorebiPrefs,
    /** Seams so tests drive the repo path without network. */
    private val fetchRepo: suspend (String) -> RepoIndex = { PluginRepoClient().fetchIndex(it) },
    private val downloadPlugin: suspend (RepoEntry) -> ByteArray =
        { PluginRepoClient().downloadEntryZip(it) },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val installer = PluginInstaller(context, db)

    suspend fun export(): String {
        val categories = db.categoryDao().all()
        val nameById = categories.associate { it.id to it.name }
        val assignments = db.categoryDao().allAssignments()
            .groupBy({ it.itemId }, { it.categoryId })
        val items = db.libraryDao().all().map { item ->
            BackupItem(
                pluginId = item.pluginId,
                url = item.url,
                type = item.type,
                title = item.title,
                coverUrl = item.coverUrl,
                favorite = item.favorite,
                status = item.status,
                lastUrl = item.lastUrl,
                lastPosition = item.lastPosition,
                totalPages = item.totalPages,
                addedAt = item.addedAt,
                lastReadAt = item.lastReadAt,
                categories = (assignments[item.id] ?: emptyList())
                    .mapNotNull { nameById[it] },
                chapters = db.chapterDao().getForItem(item.id).map {
                    BackupChapter(
                        url = it.url,
                        number = it.number,
                        title = it.title,
                        seen = it.seen,
                        discoveredAt = it.discoveredAt,
                    )
                },
            )
        }
        val plugins = db.pluginDao().all().map {
            BackupPlugin(id = it.id, version = it.version, repoUrl = it.repoUrl)
        }
        return BackupCodec.write(
            BackupData(
                categories = categories.map { BackupCategory(it.name, it.order) },
                items = items,
                plugins = plugins,
                prefs = prefs.snapshot(),
            ),
            exportedAt = clock(),
        )
    }

    /**
     * Restore merges (never deletes): new rows are inserted, existing rows
     * are updated for items and inserted-if-missing for chapters/categories
     * so local progress survives. `repoFallbackUrl` is the repo used for
     * plugins that carry none in the backup (§7.4).
     */
    suspend fun import(json: String, repoFallbackUrl: String?): ImportResult {
        val data = BackupCodec.parse(json)

        // Categories: keyed by name; existing ones keep their local id.
        val nameToId = db.categoryDao().all().associate { it.name to it.id }.toMutableMap()
        var categoriesRestored = 0
        data.categories.forEach { backup ->
            if (!nameToId.containsKey(backup.name)) {
                val id = db.categoryDao()
                    .insert(CategoryEntity(name = backup.name, order = backup.sortOrder))
                nameToId[backup.name] = id
                categoriesRestored++
            }
        }

        var itemsRestored = 0
        var chaptersRestored = 0
        data.items.forEach { backup ->
            val existing = db.libraryDao().getByUrl(backup.pluginId, backup.url)
            val itemId = if (existing == null) {
                db.libraryDao().insert(backup.toEntity())
            } else {
                db.libraryDao().update(backup.toEntity(id = existing.id))
                existing.id
            }
            itemsRestored++
            backup.categories.forEach { name ->
                nameToId[name]?.let { categoryId ->
                    db.categoryDao().assign(ItemCategoryCrossRefEntity(itemId, categoryId))
                }
            }
            // Chapters: insert-missing only — local `seen` progress on an
            // existing chapter wins over the backup.
            val knownUrls = db.chapterDao().getForItem(itemId).map { it.url }.toSet()
            val missing = backup.chapters
                .filter { it.url !in knownUrls }
                .map { it.toEntity(itemId) }
            if (missing.isNotEmpty()) {
                db.chapterDao().insertAll(missing)
                chaptersRestored += missing.size
            }
        }

        // Plugins: re-download the missing ones from their repo (§9.8). A
        // failure is honest and non-fatal — the library rows are already
        // back; opening a site without its plugin degrades per §15.3.
        var pluginsReinstalled = 0
        val pluginsFailed = mutableListOf<String>()
        data.plugins.forEach { plugin ->
            if (db.pluginDao().getById(plugin.id) != null) return@forEach
            val baseUrl = plugin.repoUrl ?: repoFallbackUrl
            if (baseUrl == null) {
                pluginsFailed.add(plugin.id)
                return@forEach
            }
            try {
                val index = fetchRepo(baseUrl)
                val entry = index.entries.firstOrNull { it.id == plugin.id }
                    ?: error("no está en el índice del repositorio")
                installer.installFromZip(downloadPlugin(entry), plugin.repoUrl)
                pluginsReinstalled++
            } catch (e: Exception) {
                pluginsFailed.add(plugin.id)
            }
        }

        prefs.restore(data.prefs)
        return ImportResult(
            itemsRestored = itemsRestored,
            categoriesRestored = categoriesRestored,
            chaptersRestored = chaptersRestored,
            pluginsReinstalled = pluginsReinstalled,
            pluginsFailed = pluginsFailed,
        )
    }

    private fun BackupItem.toEntity(id: Long = 0) = ItemEntity(
        id = id,
        pluginId = pluginId,
        url = url,
        type = type,
        title = title,
        coverUrl = coverUrl,
        favorite = favorite,
        status = status,
        lastUrl = lastUrl,
        lastPosition = lastPosition,
        totalPages = totalPages,
        addedAt = addedAt,
        lastReadAt = lastReadAt,
    )

    private fun BackupChapter.toEntity(itemId: Long) = ChapterEntity(
        itemId = itemId,
        url = url,
        number = number,
        title = title,
        seen = seen,
        discoveredAt = discoveredAt,
    )
}
