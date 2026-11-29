package app.komorebi.ui.home

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.komorebi.core.data.db.AppDatabase
import app.komorebi.core.data.db.ChapterEntity
import app.komorebi.core.data.db.CheckerState
import app.komorebi.core.data.db.ItemEntity
import app.komorebi.core.data.db.ItemStatus
import app.komorebi.core.data.db.ItemType
import app.komorebi.core.data.db.LibrarySort
import app.komorebi.core.data.db.PluginEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Library flows + quick-edit actions over an in-memory DB (spec §9.3). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class LibraryViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    private lateinit var db: AppDatabase
    private lateinit var vm: LibraryViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        val context: Context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        vm = LibraryViewModel(
            libraryDao = db.libraryDao(),
            categoryDao = db.categoryDao(),
            chapterDao = db.chapterDao(),
            pluginDao = db.pluginDao(),
        )
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun item(
        title: String,
        pluginId: String = "sitio-x",
        type: ItemType = ItemType.MANGA,
        status: ItemStatus = ItemStatus.NONE,
        favorite: Boolean = false,
        lastReadAt: Long? = null,
        addedAt: Long = 0L,
    ) = ItemEntity(
        pluginId = pluginId,
        url = "https://site/$title",
        type = type,
        title = title,
        coverUrl = null,
        favorite = favorite,
        status = status,
        lastUrl = null,
        lastPosition = null,
        totalPages = null,
        addedAt = addedAt,
        lastReadAt = lastReadAt,
    )

    @Test
    fun itemsFlowMergesUnreadCounts() = runTest(dispatcher) {
        val id = db.libraryDao().insert(item("bravo"))
        db.chapterDao().insertAll(
            listOf(
                chapter(id, 1, seen = false),
                chapter(id, 2, seen = false),
                chapter(id, 3, seen = true),
            ),
        )

        val models = vm.items.first { it.isNotEmpty() }

        assertEquals(1, models.size)
        assertEquals(2, models[0].unread)
    }

    @Test
    fun itemsFlowSurfacesPluginCheckerState() = runTest(dispatcher) {
        // §9.7 (issue #14): the plugin's checker state rides along wherever
        // the item renders. OK for a known-good plugin; UNVERIFIED after a
        // broken checker; default OK when no plugin row exists.
        db.pluginDao().upsert(
            PluginEntity(
                id = "p-ok",
                name = "Ok",
                version = 1,
                type = "manga",
                enabled = true,
                repoUrl = null,
                settingsJson = "",
                nextCheckAt = 0L,
                checkerState = CheckerState.OK,
            ),
        )
        db.pluginDao().upsert(
            PluginEntity(
                id = "p-bad",
                name = "Bad",
                version = 1,
                type = "manga",
                enabled = true,
                repoUrl = null,
                settingsJson = "",
                nextCheckAt = 0L,
                checkerState = CheckerState.UNVERIFIED,
            ),
        )
        db.libraryDao().insert(item("sana", pluginId = "p-ok"))
        db.libraryDao().insert(item("rota", pluginId = "p-bad"))
        db.libraryDao().insert(item("huérfana", pluginId = "p-gone"))

        val models = vm.items.first { it.size == 3 }
        val byTitle = models.associate { it.item.title to it.checkerState }

        assertEquals(CheckerState.OK, byTitle["sana"])
        assertEquals(CheckerState.UNVERIFIED, byTitle["rota"])
        assertEquals(CheckerState.OK, byTitle["huérfana"])
    }

    @Test
    fun filtersTypeAndFavorite() = runTest(dispatcher) {
        db.libraryDao().insert(item("manga", favorite = true))
        db.libraryDao().insert(item("anime", type = ItemType.ANIME))

        assertEquals(
            listOf("manga"),
            vm.itemsFlow(LibraryFilters(type = ItemType.MANGA)).first().map { it.item.title },
        )
        assertEquals(
            listOf("manga"),
            vm.itemsFlow(LibraryFilters(favorite = true)).first().map { it.item.title },
        )
        assertEquals(
            listOf("manga", "anime"),
            vm.itemsFlow(LibraryFilters()).first().map { it.item.title },
        )
    }

    @Test
    fun sortByTitleAndNewest() = runTest(dispatcher) {
        db.libraryDao().insert(item("Alpha", addedAt = 100L))
        db.libraryDao().insert(item("bravo", addedAt = 300L))
        db.libraryDao().insert(item("Charlie", addedAt = 200L))

        assertEquals(
            listOf("Alpha", "bravo", "Charlie"),
            vm.itemsFlow(LibraryFilters(sort = LibrarySort.TITLE)).first().map { it.item.title },
        )
        assertEquals(
            listOf("bravo", "Charlie", "Alpha"),
            vm.itemsFlow(LibraryFilters(sort = LibrarySort.NEWEST)).first().map { it.item.title },
        )
    }

    @Test
    fun continueIsMostRecentReadOrNull() = runTest(dispatcher) {
        assertNull(vm.continueFlow().first())

        db.libraryDao().insert(item("old", lastReadAt = 100L))
        db.libraryDao().insert(item("recent", lastReadAt = 800L))

        assertEquals("recent", vm.continueFlow().first()?.title)
    }

    @Test
    fun quickEditPersistsFavoriteAndStatus() = runTest(dispatcher) {
        val id = db.libraryDao().insert(item("bravo"))

        vm.setFavorite(id, true).join()
        vm.setStatus(id, ItemStatus.IN_PROGRESS).join()

        val saved = db.libraryDao().getById(id)!!
        assertTrue(saved.favorite)
        assertEquals(ItemStatus.IN_PROGRESS, saved.status)
    }

    @Test
    fun categoriesCreateAssignUnassign() = runTest(dispatcher) {
        val id = db.libraryDao().insert(item("bravo"))

        vm.createCategory("  Favoritos  ").join()
        val category = db.categoryDao().observeAll().first().single()
        assertEquals("Favoritos", category.name)
        assertEquals(0, category.order)

        vm.createCategory("Lectura").join()
        val second = db.categoryDao().observeAll().first().last()
        assertEquals(1, second.order)

        vm.toggleCategory(id, category.id, assign = true).join()
        assertEquals(
            listOf(category.id),
            db.categoryDao().observeAssignedCategoryIds(id).first(),
        )

        vm.toggleCategory(id, category.id, assign = false).join()
        assertTrue(db.categoryDao().observeAssignedCategoryIds(id).first().isEmpty())
    }

    @Test
    fun deleteRemovesItem() = runTest(dispatcher) {
        val id = db.libraryDao().insert(item("bravo"))

        vm.deleteItem(id).join()

        assertNull(db.libraryDao().getById(id))
    }

    private fun chapter(itemId: Long, number: Int, seen: Boolean) = ChapterEntity(
        itemId = itemId,
        url = "https://site/ch-$number",
        number = number.toFloat(),
        title = null,
        seen = seen,
        discoveredAt = 0L,
    )
}
