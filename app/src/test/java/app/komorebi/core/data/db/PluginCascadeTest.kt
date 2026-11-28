package app.komorebi.core.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Acceptance for issue #4: insert → query → cascade delete (spec §9.4) and
 * disable-keeps-data vs delete-wipes-it.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PluginCascadeTest {

    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        val context: Context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun item(pluginId: String, url: String) = ItemEntity(
        pluginId = pluginId,
        url = url,
        type = ItemType.MANGA,
        title = "Obra " + url.substringAfterLast('/'),
        coverUrl = null,
        favorite = false,
        status = ItemStatus.NONE,
        lastUrl = null,
        lastPosition = null,
        totalPages = null,
        addedAt = 0L,
        lastReadAt = null,
    )

    private fun chapter(itemId: Long, url: String, number: Float, discoveredAt: Long) =
        ChapterEntity(
            itemId = itemId,
            url = url,
            number = number,
            title = null,
            seen = false,
            discoveredAt = discoveredAt,
        )

    private suspend fun installPlugin(id: String) {
        db.pluginDao().upsert(
            PluginEntity(
                id = id,
                name = "Sitio X",
                version = 1,
                type = "manga",
                enabled = true,
                repoUrl = null,
                settingsJson = "{}",
                nextCheckAt = 0L,
                checkerState = CheckerState.OK,
            ),
        )
    }

    @Test
    fun insertQueryAndCascadeDelete() = runTest {
        installPlugin("p1")
        val categoryId = db.categoryDao().insert(CategoryEntity(name = "Reading", order = 0))
        val itemId = db.libraryDao().insert(item("p1", "https://site/a"))
        val itemId2 = db.libraryDao().insert(item("p1", "https://site/b"))
        db.categoryDao().assign(ItemCategoryCrossRefEntity(itemId, categoryId))
        val chapterIds = db.chapterDao().insertAll(
            listOf(
                chapter(itemId, "https://site/a/1", 1f, 1L),
                chapter(itemId, "https://site/a/2", 2f, 2L),
                chapter(itemId2, "https://site/b/1", 1f, 3L),
            ),
        )
        db.updateEventDao().insert(
            UpdateEventEntity(
                itemId = itemId,
                chapterId = chapterIds[0],
                timestamp = 10L,
                read = false,
            ),
        )
        db.updateEventDao().insert(
            UpdateEventEntity(
                itemId = itemId2,
                chapterId = chapterIds[2],
                timestamp = 11L,
                read = false,
            ),
        )
        db.historyDao().insert(
            HistoryEntity(
                itemId = itemId,
                url = "https://site/a/2",
                title = "Cap 2",
                visitedAt = 12L,
            ),
        )

        // Exact inventory for the delete dialog (spec §9.4).
        val inventory = db.pluginDao().inventoryFor("p1")
        assertEquals(2, inventory.items)
        assertEquals(3, inventory.chapters)
        assertEquals(2, inventory.events)
        assertEquals(1, inventory.history)

        assertEquals(3, db.chapterDao().countAll())
        assertEquals(1, db.categoryDao().countCrossRefs())

        db.pluginDao().deleteCascade("p1")

        assertEquals(0, db.libraryDao().countAll())
        assertEquals(0, db.chapterDao().countAll())
        assertEquals(0, db.updateEventDao().countAll())
        assertEquals(0, db.historyDao().countAll())
        assertEquals(0, db.categoryDao().countCrossRefs())
        assertNull(db.pluginDao().getById("p1"))
    }

    @Test
    fun disableKeepsDataDeleteWipesIt() = runTest {
        installPlugin("p1")
        val itemId = db.libraryDao().insert(item("p1", "https://site/a"))
        db.chapterDao().insertAll(listOf(chapter(itemId, "https://site/a/1", 1f, 1L)))

        db.pluginDao().setEnabled("p1", false)
        assertFalse(db.pluginDao().getById("p1")!!.enabled)
        assertEquals(1, db.libraryDao().countAll())
        assertEquals(1, db.chapterDao().countAll())

        db.pluginDao().deleteCascade("p1")
        assertEquals(0, db.libraryDao().countAll())
        assertEquals(0, db.chapterDao().countAll())
    }
}
