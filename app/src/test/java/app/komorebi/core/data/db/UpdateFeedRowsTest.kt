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

/**
 * §9.6 feed join (issue #12): event → item → chapter → plugin state, plus
 * the read/unread bookkeeping behind the badge.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class UpdateFeedRowsTest {

    private lateinit var db: AppDatabase
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun seed(): Pair<Long, Long> {
        db.pluginDao().upsert(
            PluginEntity(
                id = "p1",
                name = "Plugin Uno",
                version = 1,
                type = "manga",
                enabled = true,
                repoUrl = null,
                settingsJson = "",
                nextCheckAt = 0L,
                checkerState = CheckerState.UNVERIFIED,
            ),
        )
        val item = ItemEntity(
            pluginId = "p1",
            url = "https://a.com/manga/x",
            type = ItemType.MANGA,
            title = "Obra X",
            coverUrl = "https://a.com/cover.jpg",
            favorite = false,
            status = ItemStatus.NONE,
            lastUrl = "https://a.com/manga/x/1",
            lastPosition = null,
            totalPages = null,
            addedAt = 0L,
            lastReadAt = null,
        )
        val itemId = db.libraryDao().insert(item)
        val chapterIds = db.chapterDao().insertAll(
            listOf(
                ChapterEntity(
                    itemId = itemId,
                    url = "https://a.com/c/2",
                    number = 2f,
                    title = "Capítulo 2",
                    seen = false,
                    discoveredAt = 10L,
                ),
                ChapterEntity(
                    itemId = itemId,
                    url = "https://a.com/c/1",
                    number = 1f,
                    title = null,
                    seen = true,
                    discoveredAt = 5L,
                ),
            ),
        )
        db.updateEventDao().insertAll(
            listOf(
                UpdateEventEntity(
                    itemId = itemId,
                    chapterId = chapterIds[0],
                    timestamp = 200L,
                    read = false,
                ),
                UpdateEventEntity(
                    itemId = itemId,
                    chapterId = chapterIds[1],
                    timestamp = 100L,
                    read = false,
                ),
            ),
        )
        return itemId to chapterIds[0]
    }

    @Test
    fun feedJoinsItemChapterAndPluginStateNewestFirst() = runTest {
        seed()

        val rows = db.updateEventDao().observeFeedRows().first()

        assertEquals(2, rows.size)
        val first = rows[0]
        assertEquals(200L, first.timestamp)
        assertEquals("Obra X", first.itemTitle)
        assertEquals("https://a.com/cover.jpg", first.coverUrl)
        assertEquals("p1", first.pluginId)
        assertEquals("https://a.com/c/2", first.chapterUrl)
        assertEquals(2f, first.chapterNumber)
        assertEquals("Capítulo 2", first.chapterTitle)
        assertEquals(CheckerState.UNVERIFIED, first.checkerState)
        assertEquals("https://a.com/manga/x/1", first.lastUrl)
        val second = rows[1]
        assertEquals("https://a.com/c/1", second.chapterUrl)
        assertEquals(null, second.chapterTitle)
    }

    @Test
    fun getFeedRowsOneShotMatchesObservableFeed() = runTest {
        seed()

        val rows = db.updateEventDao().getFeedRows()

        assertEquals(2, rows.size)
        assertEquals(db.updateEventDao().observeFeedRows().first(), rows)
    }

    @Test
    fun markReadSingleAndAllUpdateRowsAndBadge() = runTest {
        seed()
        val rows = db.updateEventDao().observeFeedRows().first()
        assertEquals(2, db.updateEventDao().observeUnreadCount().first())

        db.updateEventDao().setRead(rows[0].eventId, true)
        var updated = db.updateEventDao().observeFeedRows().first()
        assertEquals(true, updated[0].read)
        assertEquals(false, updated[1].read)
        assertEquals(1, db.updateEventDao().observeUnreadCount().first())

        db.updateEventDao().markAllRead()
        updated = db.updateEventDao().observeFeedRows().first()
        assertEquals(true, updated[1].read)
        assertEquals(0, db.updateEventDao().observeUnreadCount().first())
    }
}
