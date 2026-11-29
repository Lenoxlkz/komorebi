package app.komorebi.core.player

import app.komorebi.core.data.db.AppDatabase

/**
 * Exact progress reporting from the native player (§6, issue #19) — the
 * counterpart of the plugin-reported embed `timeupdate`: the player knows
 * position and duration, so Item.lastPosition (seconds) and lastUrl are
 * written directly and the episode is marked seen when playback ends.
 * Nothing is invented: without a saved item or a matching row the update
 * is simply not written.
 */
class PlayerProgress(private val db: AppDatabase) {

    /** Periodic tick while playing; position/duration in whole seconds. */
    suspend fun recordPosition(
        itemId: Long,
        episodeUrl: String,
        positionSeconds: Long,
        durationSeconds: Long?,
    ): Boolean {
        val item = db.libraryDao().getById(itemId) ?: return false
        db.libraryDao().update(
            item.copy(
                lastUrl = episodeUrl,
                lastPosition = positionSeconds.coerceAtLeast(0),
                lastReadAt = System.currentTimeMillis(),
            ),
        )
        return true
    }

    /** Episode marked seen when playback reaches the end (exact, §6). */
    suspend fun markEpisodeSeen(itemId: Long, episodeUrl: String): Boolean {
        val episode = db.chapterDao().getByUrl(itemId, episodeUrl) ?: return false
        db.chapterDao().setSeen(episode.id, true)
        return true
    }
}
