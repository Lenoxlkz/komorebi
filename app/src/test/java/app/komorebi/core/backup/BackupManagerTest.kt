package app.komorebi.core.backup

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.komorebi.core.data.db.AppDatabase
import app.komorebi.core.data.db.CategoryEntity
import app.komorebi.core.data.db.ChapterEntity
import app.komorebi.core.data.db.CheckerState
import app.komorebi.core.data.db.ItemCategoryCrossRefEntity
import app.komorebi.core.data.db.ItemEntity
import app.komorebi.core.data.db.ItemStatus
import app.komorebi.core.data.db.ItemType
import app.komorebi.core.data.db.PluginEntity
import app.komorebi.core.data.prefs.KomorebiPrefs
import app.komorebi.core.plugin.TestWebp
import app.komorebi.core.repo.RepoEntry
import app.komorebi.core.repo.RepoIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * §9.8 (issue #21), the F3 exit criterion in miniature: **a backup restores
 * the library on a clean install** — items, categories, assignments,
 * chapters with their `seen` state, prefs with types, and the plugins
 * re-downloaded from their repo. Also: the merge rules on an existing
 * library and the honest degradation when a plugin download fails.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class BackupManagerTest {

    private lateinit var context: Context
    private lateinit var scope: CoroutineScope
    private lateinit var dir: File

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        dir = Files.createTempDirectory("komorebi-backup").toFile()
    }

    @After
    fun tearDown() {
        scope.cancel()
        dir.deleteRecursively()
        File(context.filesDir, "plugins").deleteRecursively()
    }

    private fun newDb() = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
        .allowMainThreadQueries()
        .build()

    private fun newPrefs() = KomorebiPrefs(
        PreferenceDataStoreFactory.create(scope = scope) {
            File(dir, "prefs-${System.nanoTime()}.preferences_pb")
        },
    )

    private fun pluginZip(): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            listOf(
                "manifest.json" to """
                    {"id": "sitio-x", "name": "Sitio X", "version": 1, "type": "manga",
                     "baseUrl": "https://sitiox.com",
                     "matches": ["https://sitiox.com/*"],
                     "icon": "icon.webp"}
                """.trimIndent().toByteArray(),
                "inject.js" to "console.log('injected')".toByteArray(),
                "icon.webp" to TestWebp.vp8x(128, 128),
            ).forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun repoWithPlugin() = RepoIndex(
        entries = listOf(
            RepoEntry(
                id = "sitio-x",
                name = "Sitio X",
                version = 1,
                type = "manga",
                url = "https://repo.example/plugins/sitio-x-1.zip",
                sha256 = "00",
                size = 1L,
            ),
        ),
        baseUrl = "https://repo.example",
        official = false,
    )

    private fun seedLibrary(db: AppDatabase, prefs: KomorebiPrefs) {
        runBlocking {
            val catId = db.categoryDao().insert(CategoryEntity(name = "Leyendo", order = 0))
            val itemId = db.libraryDao().insert(
                ItemEntity(
                    pluginId = "sitio-x",
                    url = "https://sitiox.com/manga/a",
                    type = ItemType.MANGA,
                    title = "Título A",
                    coverUrl = "https://sitiox.com/a.webp",
                    favorite = true,
                    status = ItemStatus.IN_PROGRESS,
                    lastUrl = "https://sitiox.com/manga/a/2",
                    lastPosition = 7L,
                    totalPages = 10,
                    addedAt = 1_700_000_000_000L,
                    lastReadAt = 1_700_000_100_000L,
                ),
            )
            db.categoryDao().assign(ItemCategoryCrossRefEntity(itemId, catId))
            db.chapterDao().insertAll(
                listOf(
                    ChapterEntity(
                        itemId = itemId,
                        url = "https://sitiox.com/manga/a/1",
                        number = 1f,
                        title = "Cap 1",
                        seen = true,
                        discoveredAt = 1_700_000_050_000L,
                    ),
                    ChapterEntity(
                        itemId = itemId,
                        url = "https://sitiox.com/manga/a/2",
                        number = 2f,
                        title = null,
                        seen = false,
                        discoveredAt = 1_700_000_060_000L,
                    ),
                ),
            )
            db.pluginDao().upsert(
                PluginEntity(
                    id = "sitio-x",
                    name = "Sitio X",
                    version = 1,
                    type = "manga",
                    enabled = true,
                    repoUrl = "https://repo.example",
                    settingsJson = "{}",
                    nextCheckAt = 0L,
                    checkerState = CheckerState.OK,
                ),
            )
            prefs.setCheckerIntervalHours(12L)
            prefs.setGridSize(4)
        }
    }

    @Test
    fun backupRestoresTheLibraryOnACleanInstall() = runBlocking {
        val source = newDb()
        val sourcePrefs = newPrefs()
        seedLibrary(source, sourcePrefs)
        val json = BackupManager(context, source, sourcePrefs).export()

        // A clean install: fresh db, fresh prefs, no plugin installed.
        val target = newDb()
        val targetPrefs = newPrefs()
        val zip = pluginZip()
        val result = BackupManager(
            context,
            target,
            targetPrefs,
            fetchRepo = { repoWithPlugin() },
            downloadPlugin = { zip },
        ).import(json, repoFallbackUrl = null)

        assertEquals(1, result.itemsRestored)
        assertEquals(1, result.categoriesRestored)
        assertEquals(2, result.chaptersRestored)
        assertEquals(1, result.pluginsReinstalled)
        assertTrue(result.pluginsFailed.isEmpty())

        val item = target.libraryDao().all().single()
        assertEquals("sitio-x", item.pluginId)
        assertEquals("https://sitiox.com/manga/a", item.url)
        assertEquals(ItemStatus.IN_PROGRESS, item.status)
        assertEquals(7L, item.lastPosition)
        assertEquals(10, item.totalPages)

        val catId = target.categoryDao().all().single().id
        assertEquals(
            listOf(catId),
            target.categoryDao().allAssignments().map { it.categoryId },
        )

        val chapters = target.chapterDao().getForItem(item.id)
        assertEquals(2, chapters.size)
        assertTrue(chapters.first { it.number == 1f }.seen)
        assertEquals(1_700_000_000_000L, item.addedAt)

        // Prefs came back with their types intact.
        assertEquals(12L, targetPrefs.checkerIntervalHours.first())
        assertEquals(4, targetPrefs.gridSize.first())

        // The plugin was re-downloaded from its repo (§9.8).
        assertNotNull(target.pluginDao().getById("sitio-x"))
        assertTrue(File(File(context.filesDir, "plugins"), "sitio-x").exists())
        Unit
    }

    @Test
    fun restoreMergesInsteadOfDuplicating() = runBlocking {
        val source = newDb()
        val sourcePrefs = newPrefs()
        seedLibrary(source, sourcePrefs)
        val json = BackupManager(context, source, sourcePrefs).export()

        val target = newDb()
        val targetPrefs = newPrefs()
        val manager = BackupManager(
            context,
            target,
            targetPrefs,
            fetchRepo = { repoWithPlugin() },
            downloadPlugin = { pluginZip() },
        )
        val first = manager.import(json, repoFallbackUrl = null)
        assertEquals(1, first.itemsRestored)
        val second = manager.import(json, repoFallbackUrl = null)

        // Everything already existed: nothing inserted twice.
        assertEquals(1, second.itemsRestored)
        assertEquals(0, second.categoriesRestored)
        assertEquals(0, second.chaptersRestored)
        assertEquals(1, target.libraryDao().countAll())
        assertEquals(1, target.categoryDao().all().size)
        assertEquals(2, target.chapterDao().countAll())
        assertEquals(1, target.pluginDao().all().size)
        Unit
    }

    @Test
    fun localChapterProgressWinsOnMerge() = runBlocking {
        val source = newDb()
        val sourcePrefs = newPrefs()
        seedLibrary(source, sourcePrefs)
        val json = BackupManager(context, source, sourcePrefs).export()

        val target = newDb()
        val targetPrefs = newPrefs()
        val manager = BackupManager(
            context,
            target,
            targetPrefs,
            fetchRepo = { repoWithPlugin() },
            downloadPlugin = { pluginZip() },
        )
        manager.import(json, repoFallbackUrl = null)

        // The user re-read chapter 1 as unseen locally; re-importing must
        // not resurrect the backup's `seen` (chapters insert-missing only).
        val item = target.libraryDao().all().single()
        val ch1 = target.chapterDao().getForItem(item.id).first { it.number == 1f }
        target.chapterDao().setSeen(ch1.id, false)

        manager.import(json, repoFallbackUrl = null)
        val reread = target.chapterDao().getForItem(item.id).first { it.number == 1f }
        assertEquals(false, reread.seen)
        Unit
    }

    @Test
    fun failedPluginDownloadStillRestoresTheLibrary() = runBlocking {
        val source = newDb()
        val sourcePrefs = newPrefs()
        seedLibrary(source, sourcePrefs)
        val json = BackupManager(context, source, sourcePrefs).export()

        val target = newDb()
        val targetPrefs = newPrefs()
        val result = BackupManager(
            context,
            target,
            targetPrefs,
            fetchRepo = { error("repo caído") },
            downloadPlugin = { error("descarga caída") },
        ).import(json, repoFallbackUrl = null)

        // The data is back; only the plugin is honestly reported missing.
        assertEquals(1, result.itemsRestored)
        assertEquals(1, target.libraryDao().countAll())
        assertEquals(listOf("sitio-x"), result.pluginsFailed)
        assertNull(target.pluginDao().getById("sitio-x"))
        Unit
    }

    @Test
    fun pluginWithoutAnyRepoUrlGoesToTheFailedList() = runBlocking {
        val json = BackupCodec.write(
            BackupData(
                categories = emptyList(),
                items = emptyList(),
                plugins = listOf(BackupPlugin("sitio-z", 1, null)),
                prefs = emptyMap(),
            ),
            exportedAt = 0L,
        )
        val target = newDb()
        val result = BackupManager(context, target, newPrefs()).import(json, repoFallbackUrl = null)
        assertEquals(listOf("sitio-z"), result.pluginsFailed)
        Unit
    }
}
