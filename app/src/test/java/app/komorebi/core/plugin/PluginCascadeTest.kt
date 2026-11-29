package app.komorebi.core.plugin

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.komorebi.core.data.db.AppDatabase
import app.komorebi.core.data.db.ChapterEntity
import app.komorebi.core.data.db.HistoryEntity
import app.komorebi.core.data.db.ItemEntity
import app.komorebi.core.data.db.ItemStatus
import app.komorebi.core.data.db.ItemType
import app.komorebi.core.data.db.PluginInventory
import app.komorebi.core.data.db.UpdateEventEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * §9.4 acceptance (issue #16): the delete inventory reports the exact row
 * counts, and the cascade removes every one of them plus files — with the
 * web-profile callback invoked. No silent deletes.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PluginCascadeTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var installer: PluginInstaller

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        installer = PluginInstaller(context, db)
        runBlocking { installer.installFromZip(sampleZip()) }
    }

    @After
    fun tearDown() {
        db.close()
        File(context.filesDir, "plugins").deleteRecursively()
    }

    private fun manifestJson() =
        """
        {"id": "sitio-x", "name": "Sitio X", "version": 1, "type": "manga",
         "baseUrl": "https://sitiox.com",
         "matches": ["https://sitiox.com/*"],
         "icon": "icon.webp"}
        """.trimIndent()

    private fun sampleZip() = zipOf(
        "manifest.json" to manifestJson().toByteArray(),
        "inject.js" to "console.log()".toByteArray(),
        "icon.webp" to TestWebp.vp8x(128, 128),
    )

    private fun zipOf(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            entries.forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private suspend fun seedUserData(): Long {
        val itemId = db.libraryDao().insert(
            ItemEntity(
                pluginId = "sitio-x",
                url = "https://sitiox.com/manga/obra-a",
                type = ItemType.MANGA,
                title = "Obra A",
                coverUrl = null,
                favorite = false,
                status = ItemStatus.IN_PROGRESS,
                lastUrl = null,
                lastPosition = null,
                totalPages = null,
                addedAt = 0L,
                lastReadAt = null,
            ),
        )
        val chapterIds = db.chapterDao().insertAll(
            (1..2).map { n ->
                ChapterEntity(
                    itemId = itemId,
                    url = "https://sitiox.com/ch/$n",
                    number = n.toFloat(),
                    title = "Cap $n",
                    seen = false,
                    discoveredAt = 0L,
                )
            },
        )
        db.updateEventDao().insertAll(
            chapterIds.take(2).map { chapterId ->
                UpdateEventEntity(
                    itemId = itemId,
                    chapterId = chapterId,
                    timestamp = 0L,
                    read = false,
                )
            },
        )
        db.historyDao().insert(
            HistoryEntity(
                itemId = itemId,
                url = "https://sitiox.com/ch/1",
                title = "Cap 1",
                visitedAt = 0L,
            ),
        )
        return itemId
    }

    @Test
    fun inventoryMatchesActualRows() = runTest {
        seedUserData()
        val inv = db.pluginDao().inventoryFor("sitio-x")
        // The dialog numbers are the truth (§9.4), verified against the tables.
        assertEquals(1, inv.items)
        assertEquals(2, inv.chapters)
        assertEquals(2, inv.events)
        assertEquals(1, inv.history)
        assertEquals(1, db.libraryDao().getForPlugins(listOf("sitio-x")).size)
    }

    @Test
    fun emptyInventoryReportsZeros() = runTest {
        val inv = db.pluginDao().inventoryFor("sitio-x")
        assertEquals(PluginInventory(0, 0, 0, 0), inv)
    }

    @Test
    fun uninstallCascadesEverythingAndWiresProfile() = runTest {
        seedUserData()
        var profileDeleted: String? = null

        installer.uninstall("sitio-x") { pluginId -> profileDeleted = pluginId }

        // §9.4: Room rows, plugin files, web profile — all three, visibly.
        assertTrue(db.pluginDao().observeAll().first().isEmpty())
        assertFalse(installer.pluginDir("sitio-x").exists())
        assertEquals("sitio-x", profileDeleted)
        assertTrue(db.libraryDao().getForPlugins(listOf("sitio-x")).isEmpty())
    }

    @Test
    fun disableKeepsDataAndSkipsChecks() = runTest {
        val itemId = seedUserData()
        db.pluginDao().setEnabled("sitio-x", false)

        val plugin = db.pluginDao().getById("sitio-x")!!
        assertFalse(plugin.enabled)
        // §7.3: disabled = no checking... the due-query filters it out.
        assertTrue(db.pluginDao().getDue(Long.MAX_VALUE).none { it.id == "sitio-x" })
        // ...but data is intact.
        assertEquals(itemId, db.libraryDao().getForPlugins(listOf("sitio-x")).first().id)
        assertTrue(installer.pluginDir("sitio-x").exists())
    }
}
