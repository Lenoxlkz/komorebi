package app.komorebi.core.reader

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.komorebi.core.data.db.AppDatabase
import app.komorebi.core.data.db.ChapterEntity
import app.komorebi.core.data.db.ItemEntity
import app.komorebi.core.data.db.ItemStatus
import app.komorebi.core.data.db.ItemType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Exact progress (§6, issue #18): the reader writes page + totals into the
 * item and marks the chapter seen by URL — without inventing anything when
 * the item or chapter row is missing.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ReaderProgressTest {

    private lateinit var db: AppDatabase
    private lateinit var progress: ReaderProgress
    private val chapterUrl = "https://sitiox.com/manga/x/ch-5"

    @Before
    fun setUp(): Unit = runBlocking {
        val context = RuntimeEnvironment.getApplication() as Context
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        progress = ReaderProgress(db)
        val itemId = db.libraryDao().insert(
            ItemEntity(
                pluginId = "sitio-x",
                url = "https://sitiox.com/manga/x",
                type = ItemType.MANGA,
                title = "Manga X",
                coverUrl = null,
                favorite = false,
                status = ItemStatus.IN_PROGRESS,
                lastUrl = null,
                lastPosition = null,
                totalPages = null,
                addedAt = 1L,
                lastReadAt = null,
            ),
        )
        db.chapterDao().insertAll(
            listOf(
                ChapterEntity(
                    itemId = itemId,
                    url = chapterUrl,
                    number = 5f,
                    title = "Capítulo 5",
                    seen = false,
                    discoveredAt = 1L,
                ),
            ),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun itemId(): Long = runBlocking {
        db.libraryDao().getByUrl("sitio-x", "https://sitiox.com/manga/x")!!.id
    }

    @Test
    fun recordPageWritesExactProgress() = runBlocking {
        val id = itemId()
        assertTrue(progress.recordPage(id, chapterUrl, page = 7, totalPages = 24))
        val item = db.libraryDao().getById(id)!!
        assertEquals(chapterUrl, item.lastUrl)
        assertEquals(7L, item.lastPosition)
        assertEquals(24, item.totalPages)
        assertTrue(item.lastReadAt != null)
    }

    @Test
    fun zeroTotalPagesKeepsPreviousValue() = runBlocking {
        val id = itemId()
        assertTrue(progress.recordPage(id, chapterUrl, page = 1, totalPages = 24))
        assertTrue(progress.recordPage(id, chapterUrl, page = 2, totalPages = 0))
        assertEquals(24, db.libraryDao().getById(id)!!.totalPages)
    }

    @Test
    fun markChapterSeenMatchesByUrl() = runBlocking {
        val id = itemId()
        assertFalse(progress.markChapterSeen(id, "https://sitiox.com/manga/x/ch-unknown"))
        assertTrue(progress.markChapterSeen(id, chapterUrl))
        val chapter = db.chapterDao().getForItem(id).single()
        assertTrue(chapter.seen)
    }

    @Test
    fun unknownItemIsANoOp() = runBlocking {
        assertFalse(progress.recordPage(9999L, chapterUrl, 1, 10))
        assertFalse(progress.markChapterSeen(9999L, chapterUrl))
    }
}
