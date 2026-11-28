package app.komorebi.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.komorebi.core.data.db.AppDatabase
import app.komorebi.core.data.db.CategoryEntity
import app.komorebi.core.data.db.ItemStatus
import app.komorebi.core.data.db.ItemType
import app.komorebi.core.web.DetailPayload
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** §9.4 save paths + §6 honest progress bookkeeping (issue #10). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SaveFromSiteTest {

    private lateinit var db: AppDatabase
    private lateinit var save: SaveFromSite

    @Before
    fun setUp() {
        val context: Context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        save = SaveFromSite(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun detailPayload(
        url: String = "https://sitiox.com/manga/a",
        title: String? = "Obra A",
        cover: String? = "https://cdn.sitiox.com/a.webp",
    ) = DetailPayload(url = url, title = title, cover = cover, type = "manga")

    @Test
    fun saveDetailInsertsItemAndCategories() = runTest {
        val categoryId = db.categoryDao().insert(CategoryEntity(name = "Favoritos", order = 0))

        val id = save.saveDetail(
            pluginId = "sitio-x",
            payload = detailPayload(),
            type = ItemType.MANGA,
            favorite = true,
            status = ItemStatus.PENDING,
            categoryIds = listOf(categoryId),
        )

        val item = db.libraryDao().getById(id)!!
        assertEquals("https://sitiox.com/manga/a", item.url)
        assertEquals("Obra A", item.title)
        assertEquals("https://cdn.sitiox.com/a.webp", item.coverUrl)
        assertTrue(item.favorite)
        assertEquals(ItemStatus.PENDING, item.status)
        assertEquals(
            listOf(categoryId),
            db.categoryDao().observeAssignedCategoryIds(id).first(),
        )
        assertEquals(1, db.categoryDao().countCrossRefs())
    }

    @Test
    fun resaveKeepsUserDataAndRefreshesMetadata() = runTest {
        val id = save.saveDetail(
            "sitio-x",
            detailPayload(),
            ItemType.MANGA,
            favorite = true,
            status = ItemStatus.IN_PROGRESS,
        )

        save.saveDetail(
            "sitio-x",
            detailPayload(title = "Título nuevo", cover = "https://cdn.sitiox.com/nueva.webp"),
            ItemType.MANGA,
            favorite = false,
            status = ItemStatus.NONE,
        )

        val item = db.libraryDao().getById(id)!!
        assertEquals("Título nuevo", item.title)
        assertEquals("https://cdn.sitiox.com/nueva.webp", item.coverUrl)
        assertTrue("re-save must keep user data", item.favorite)
        assertEquals(ItemStatus.IN_PROGRESS, item.status)
        assertEquals(1, db.libraryDao().countAll())
    }

    @Test
    fun saveBookmarkUsesFaviconAndFallsBackToUrlTitle() = runTest {
        val id = save.saveBookmark(
            "sitio-x",
            "https://sitiox.com/lista/hoy",
            title = " ",
            ItemType.MANGA,
        )

        val item = db.libraryDao().getById(id)!!
        assertEquals("https://sitiox.com/lista/hoy", item.url)
        assertEquals("https://sitiox.com/lista/hoy", item.title)
        assertEquals("https://sitiox.com/favicon.ico", item.coverUrl)
        assertFalse(item.favorite)
    }

    @Test
    fun bookmarkTwiceDoesNotDuplicate() = runTest {
        val first = save.saveBookmark("sitio-x", "https://sitiox.com/x", "X", ItemType.MANGA)
        val second = save.saveBookmark(
            "sitio-x",
            "https://sitiox.com/x",
            "X otra vez",
            ItemType.MANGA,
        )

        assertEquals(first, second)
        assertEquals(1, db.libraryDao().countAll())
    }

    @Test
    fun touchProgressOnlyMatchesCanonicalUrls() = runTest {
        val id = save.saveDetail("sitio-x", detailPayload(), ItemType.MANGA, false, ItemStatus.NONE)

        // A chapter page is not the canonical URL: nothing is recorded (§6).
        assertFalse(save.touchProgress("sitio-x", "https://sitiox.com/cap-1", 30L))
        val untouched = db.libraryDao().getById(id)!!
        assertNull(untouched.lastUrl)
        assertNull(untouched.lastReadAt)

        // A revisit of the detail page is real progress.
        assertTrue(save.touchProgress("sitio-x", "https://sitiox.com/manga/a", 5L))
        val touched = db.libraryDao().getById(id)!!
        assertEquals("https://sitiox.com/manga/a", touched.lastUrl)
        assertEquals(5L, touched.lastPosition)
        assertTrue(touched.lastReadAt != null)
    }

    @Test
    fun recordVisitWritesHistoryAndBumpsLastRead() = runTest {
        val id = save.saveDetail("sitio-x", detailPayload(), ItemType.MANGA, false, ItemStatus.NONE)
        assertNull(db.libraryDao().getById(id)!!.lastReadAt)
        assertEquals(0, db.historyDao().countAll())

        save.recordVisit(id, "https://sitiox.com/manga/a")

        assertEquals(1, db.historyDao().countAll())
        assertTrue(db.libraryDao().getById(id)!!.lastReadAt != null)
    }

    @Test
    fun pluginTypeMapsToRoomEnum() {
        assertEquals(ItemType.MANGA, pluginTypeToItemType("manga"))
        assertEquals(ItemType.ANIME, pluginTypeToItemType("anime"))
        assertEquals(ItemType.MANGA, pluginTypeToItemType("lo-raro"))
    }
}
