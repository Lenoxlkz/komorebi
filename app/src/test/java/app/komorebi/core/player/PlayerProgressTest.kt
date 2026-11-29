package app.komorebi.core.player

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
 * Exact player progress (§6, issue #19): position seconds into the item and
 * the episode marked seen by URL — without inventing anything when the
 * item or episode row is missing.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PlayerProgressTest {

    private lateinit var db: AppDatabase
    private lateinit var progress: PlayerProgress
    private val episodeUrl = "https://sitiox.com/anime/y/ep-3"

    @Before
    fun setUp(): Unit = runBlocking {
        val context = RuntimeEnvironment.getApplication() as Context
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        progress = PlayerProgress(db)
        val itemId = db.libraryDao().insert(
            ItemEntity(
                pluginId = "sitio-x",
                url = "https://sitiox.com/anime/y",
                type = ItemType.ANIME,
                title = "Anime Y",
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
                    url = episodeUrl,
                    number = 3f,
                    title = "Episodio 3",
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
        db.libraryDao().getByUrl("sitio-x", "https://sitiox.com/anime/y")!!.id
    }

    @Test
    fun recordPositionWritesExactProgress() = runBlocking {
        val id = itemId()
        assertTrue(
            progress.recordPosition(id, episodeUrl, positionSeconds = 742, durationSeconds = 1440),
        )
        val item = db.libraryDao().getById(id)!!
        assertEquals(episodeUrl, item.lastUrl)
        assertEquals(742L, item.lastPosition)
        assertTrue(item.lastReadAt != null)
    }

    @Test
    fun negativePositionIsClamped() = runBlocking {
        val id = itemId()
        assertTrue(
            progress.recordPosition(id, episodeUrl, positionSeconds = -5, durationSeconds = null),
        )
        assertEquals(0L, db.libraryDao().getById(id)!!.lastPosition)
    }

    @Test
    fun markEpisodeSeenMatchesByUrl() = runBlocking {
        val id = itemId()
        assertFalse(progress.markEpisodeSeen(id, "https://sitiox.com/anime/y/ep-unknown"))
        assertTrue(progress.markEpisodeSeen(id, episodeUrl))
        val episode = db.chapterDao().getForItem(id).single()
        assertTrue(episode.seen)
    }

    @Test
    fun unknownItemIsANoOp() = runBlocking {
        assertFalse(progress.recordPosition(9999L, episodeUrl, 10, 20))
        assertFalse(progress.markEpisodeSeen(9999L, episodeUrl))
    }
}
