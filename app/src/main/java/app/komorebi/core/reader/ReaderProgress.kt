package app.komorebi.core.reader

import app.komorebi.core.data.db.AppDatabase

/**
 * Exact progress reporting from the native reader (§6, issue #18) — the
 * counterpart of the plugin-reported embed progress: the reader knows the
 * page and the totals, so Item.lastPosition/lastUrl/totalPages/lastReadAt
 * are written directly and the chapter is marked seen when finished.
 * Nothing is invented: without a saved item or a matching chapter row the
 * update is simply not written.
 */
class ReaderProgress(private val db: AppDatabase) {

    /** One line per page turn; page is 1-based (lastPosition = current page). */
    suspend fun recordPage(itemId: Long, chapterUrl: String, page: Int, totalPages: Int): Boolean {
        val item = db.libraryDao().getById(itemId) ?: return false
        db.libraryDao().update(
            item.copy(
                lastUrl = chapterUrl,
                lastPosition = page.coerceAtLeast(1).toLong(),
                totalPages = totalPages.takeIf { it > 0 } ?: item.totalPages,
                lastReadAt = System.currentTimeMillis(),
            ),
        )
        return true
    }

    /** Chapter marked seen when its last page is reached (exact, §6). */
    suspend fun markChapterSeen(itemId: Long, chapterUrl: String): Boolean {
        val chapter = db.chapterDao().getByUrl(itemId, chapterUrl) ?: return false
        db.chapterDao().setSeen(chapter.id, true)
        return true
    }
}
