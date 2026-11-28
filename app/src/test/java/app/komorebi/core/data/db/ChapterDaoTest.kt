package app.komorebi.core.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Unread badge projection for the library grid (spec §9.3, issue #9). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ChapterDaoTest {

    private lateinit var db: AppDatabase
    private lateinit var dao: ChapterDao

    @Before
    fun setUp() {
        val context: Context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.chapterDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun insertItem(id: Long) {
        db.libraryDao().insert(
            ItemEntity(
                id = id,
                pluginId = "sitio-x",
                url = "https://site/item-$id",
                type = ItemType.MANGA,
                title = "item $id",
                coverUrl = null,
                favorite = false,
                status = ItemStatus.NONE,
                lastUrl = null,
                lastPosition = null,
                totalPages = null,
                addedAt = 0L,
                lastReadAt = null,
            ),
        )
    }

    private fun chapter(itemId: Long, id: Long = 0, seen: Boolean = false) = ChapterEntity(
        id = id,
        itemId = itemId,
        url = "https://site/ch-$id",
        number = 1f,
        title = null,
        seen = seen,
        discoveredAt = 0L,
    )

    @Test
    fun countsUnseenChaptersPerItem() = runTest {
        insertItem(1)
        insertItem(2)
        dao.insertAll(
            listOf(
                chapter(1, seen = false),
                chapter(1, seen = false),
                chapter(1, seen = true),
                chapter(2, seen = false),
            ),
        )

        val counts = dao.observeUnreadCounts().first().associate { it.itemId to it.count }

        assertEquals(2, counts[1])
        assertEquals(1, counts[2])
    }

    @Test
    fun fullySeenItemsAreAbsent() = runTest {
        insertItem(1)
        dao.insertAll(listOf(chapter(1, seen = true), chapter(1, seen = true)))

        assertEquals(0, dao.observeUnreadCounts().first().size)
    }
}
