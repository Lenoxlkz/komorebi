package app.komorebi.core.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Filters, sorts and "Continue" row (spec §9.3) over an in-memory Room DB. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class LibraryDaoTest {

    private lateinit var db: AppDatabase
    private lateinit var dao: LibraryDao

    @Before
    fun setUp() {
        val context: Context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.libraryDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun item(
        pluginId: String,
        type: ItemType = ItemType.MANGA,
        status: ItemStatus = ItemStatus.NONE,
        favorite: Boolean = false,
        title: String,
        addedAt: Long = 0L,
        lastReadAt: Long? = null,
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
    fun insertThenQueryByTypeAndStatus() = runTest {
        dao.insert(
            item(
                "p1",
                type = ItemType.MANGA,
                status = ItemStatus.IN_PROGRESS,
                title = "bravo",
                addedAt = 200L,
                lastReadAt = 500L,
            ),
        )
        dao.insert(item("p1", type = ItemType.ANIME, title = "alpha", addedAt = 100L))
        dao.insert(
            item(
                "p1",
                status = ItemStatus.COMPLETED,
                title = "Charlie",
                addedAt = 300L,
                lastReadAt = 900L,
            ),
        )

        val manga = dao.observeLibrary(ItemType.MANGA, null, null, null, LibrarySort.NEWEST).first()
        assertEquals(listOf("Charlie", "bravo"), manga.map { it.title })

        val inProgress = dao.observeLibrary(
            null,
            null,
            ItemStatus.IN_PROGRESS,
            null,
            LibrarySort.TITLE,
        ).first()
        assertEquals(listOf("bravo"), inProgress.map { it.title })
    }

    @Test
    fun sortsApplyPerOption() = runTest {
        dao.insert(item("p1", title = "Alpha", addedAt = 100L))
        dao.insert(item("p1", title = "bravo", addedAt = 200L, lastReadAt = 500L))
        dao.insert(item("p1", title = "Charlie", addedAt = 300L, lastReadAt = 900L))

        val byLastRead = dao.observeLibrary(null, null, null, null, LibrarySort.LAST_READ).first()
        assertEquals(listOf("Charlie", "bravo", "Alpha"), byLastRead.map { it.title })

        val byTitle = dao.observeLibrary(null, null, null, null, LibrarySort.TITLE).first()
        assertEquals(listOf("Alpha", "bravo", "Charlie"), byTitle.map { it.title })

        val byNewest = dao.observeLibrary(null, null, null, null, LibrarySort.NEWEST).first()
        assertEquals(listOf("Charlie", "bravo", "Alpha"), byNewest.map { it.title })
    }

    @Test
    fun filtersByPluginAndFavorite() = runTest {
        dao.insert(item("p1", favorite = true, title = "fav", addedAt = 1L))
        dao.insert(item("p2", title = "other", addedAt = 2L))

        val favorites = dao.observeLibrary(null, null, null, true, LibrarySort.NEWEST).first()
        assertEquals(listOf("fav"), favorites.map { it.title })

        val fromP2 = dao.observeLibrary(null, "p2", null, null, LibrarySort.NEWEST).first()
        assertEquals(listOf("other"), fromP2.map { it.title })
    }

    @Test
    fun continueRowReturnsLastReadOrNull() = runTest {
        assertNull(dao.observeContinue().first())

        dao.insert(item("p1", title = "old", addedAt = 1L, lastReadAt = 100L))
        dao.insert(item("p1", title = "recent", addedAt = 2L, lastReadAt = 800L))
        assertEquals("recent", dao.observeContinue().first()?.title)
    }
}
