package app.komorebi.core.checker

import org.junit.Assert.assertEquals
import org.junit.Test

/** §10.4 diff: URL identity, no duplicates, events pair with chapters. */
class ChapterDiffTest {

    private fun stored(url: String) = app.komorebi.core.data.db.ChapterEntity(
        id = 0,
        itemId = 1,
        url = url,
        number = 1f,
        title = null,
        seen = true,
        discoveredAt = 0L,
    )

    private fun candidate(number: Float, url: String) =
        ChapterCandidate(number = number, url = url, title = "T$number")

    @Test
    fun newUrlsBecomeChapters() {
        val result = ChapterDiff.diff(
            itemId = 1,
            stored = listOf(stored("https://a.com/c/1")),
            candidates = listOf(
                candidate(3f, "https://a.com/c/3"),
                candidate(2f, "https://a.com/c/2"),
            ),
            now = 1000L,
        )

        assertEquals(2, result.newChapters.size)
        assertEquals("https://a.com/c/3", result.newChapters[0].url)
        assertEquals(3f, result.newChapters[0].number)
        assertEquals(1000L, result.newChapters[0].discoveredAt)
        assertEquals(1, result.newChapters[0].itemId)
    }

    @Test
    fun knownUrlsAndDuplicatesAreSkipped() {
        val result = ChapterDiff.diff(
            itemId = 1,
            stored = listOf(stored("https://a.com/c/1")),
            candidates = listOf(
                candidate(1f, "https://a.com/c/1"),
                candidate(2f, "https://a.com/c/2"),
                candidate(2f, "https://a.com/c/2"),
            ),
            now = 0L,
        )

        assertEquals(1, result.newChapters.size)
        assertEquals("https://a.com/c/2", result.newChapters[0].url)
    }

    @Test
    fun eventsPairWithChapterIdsInOrder() {
        val events = ChapterDiff.eventsFor(7, listOf(41, 42, 43), now = 500L)

        assertEquals(3, events.size)
        assertEquals(7, events[0].itemId)
        assertEquals(41, events[0].chapterId)
        assertEquals(42, events[1].chapterId)
        assertEquals(43, events[2].chapterId)
        assertEquals(500L, events[0].timestamp)
        assertEquals(false, events[0].read)
    }
}
