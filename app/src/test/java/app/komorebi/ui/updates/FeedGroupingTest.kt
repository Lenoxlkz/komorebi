package app.komorebi.ui.updates

import app.komorebi.core.data.db.CheckerState
import app.komorebi.core.data.db.ItemType
import app.komorebi.core.data.db.UpdateFeedRow
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** §9.6 date grouping (issue #12): Hoy/Ayer/calendar labels, newest first. */
class FeedGroupingTest {

    private val zone = ZoneId.of("Europe/Madrid")
    private val now: ZonedDateTime = LocalDateTime
        .of(2026, 11, 29, 15, 0)
        .atZone(zone)

    private fun row(eventId: Long, timestamp: Long) = UpdateFeedRow(
        eventId = eventId,
        timestamp = timestamp,
        read = false,
        itemId = 1,
        itemTitle = "Obra",
        coverUrl = null,
        pluginId = "p1",
        itemUrl = "https://a.com/x",
        lastUrl = null,
        itemType = ItemType.MANGA,
        chapterId = 1,
        chapterUrl = "https://a.com/c/1",
        chapterNumber = 1f,
        chapterTitle = null,
        checkerState = CheckerState.OK,
    )

    @Test
    fun groupsTodayYesterdayAndCalendarDatesInOrder() {
        val todayMorning = now.toLocalDate().atStartOfDay(
            zone,
        ).plusHours(2).toInstant().toEpochMilli()
        val yesterday = now.toLocalDate().minusDays(1).atStartOfDay(zone).plusHours(10)
            .toInstant().toEpochMilli()
        val older = now.toLocalDate().minusDays(30).atStartOfDay(zone).plusHours(10)
            .toInstant().toEpochMilli()
        val olderOtherYear = now.toLocalDate().minusDays(400).atStartOfDay(zone)
            .toInstant().toEpochMilli()

        val sections = groupFeedByDay(
            listOf(
                row(1, older),
                row(2, todayMorning),
                row(3, yesterday),
                row(4, olderOtherYear),
            ),
            now = now,
        )

        assertEquals(4, sections.size)
        assertEquals("Hoy", sections[0].label)
        assertEquals(listOf(2L), sections[0].rows.map { it.eventId })
        assertEquals("Ayer", sections[1].label)
        assertEquals("30 de octubre", sections[2].label)
        // Older than a year keeps the year in the label.
        assertEquals(true, sections[3].label.endsWith("2025"))
    }

    @Test
    fun rowsInsideOneDayKeepTheirFeedOrder() {
        val t1 = now.toLocalDate().atStartOfDay(zone).plusHours(1).toInstant().toEpochMilli()
        val t2 = now.toLocalDate().atStartOfDay(zone).plusHours(5).toInstant().toEpochMilli()

        // Room ships the feed newest-first (timestamp DESC); grouping must
        // not reorder within a day.
        val sections = groupFeedByDay(listOf(row(2, t2), row(1, t1)), now = now)

        assertEquals(1, sections.size)
        assertEquals("Hoy", sections[0].label)
        assertEquals(listOf(2L, 1L), sections[0].rows.map { it.eventId })
    }

    @Test
    fun emptyFeedHasNoSections() {
        assertEquals(0, groupFeedByDay(emptyList(), now = now).size)
    }
}
