package app.komorebi.core.checker

import app.komorebi.core.data.db.ChapterEntity
import app.komorebi.core.data.db.UpdateEventEntity

/**
 * §10.4: candidates vs stored `Chapter` rows. New = URL never seen for that
 * item (numbers can be re-issued by sites; URLs are the identity). The
 * engine inserts the new chapters, pairs them with the returned row ids and
 * builds the events with [eventsFor].
 */
object ChapterDiff {

    data class Result(val newChapters: List<ChapterEntity>)

    fun diff(
        itemId: Long,
        stored: List<ChapterEntity>,
        candidates: List<ChapterCandidate>,
        now: Long,
    ): Result {
        val storedUrls = stored.map { it.url }.toSet()
        val seen = mutableSetOf<String>()
        val newChapters = mutableListOf<ChapterEntity>()
        for (candidate in candidates) {
            if (candidate.url in storedUrls || !seen.add(candidate.url)) continue
            newChapters += ChapterEntity(
                itemId = itemId,
                url = candidate.url,
                number = candidate.number,
                title = candidate.title,
                seen = false,
                discoveredAt = now,
            )
        }
        return Result(newChapters)
    }

    fun eventsFor(itemId: Long, chapterIds: List<Long>, now: Long): List<UpdateEventEntity> =
        chapterIds.map { chapterId ->
            UpdateEventEntity(
                itemId = itemId,
                chapterId = chapterId,
                timestamp = now,
                read = false,
            )
        }
}
