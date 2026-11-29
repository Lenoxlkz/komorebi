package app.komorebi.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Flat feed row for the Updates screen (spec §9.6): the event with the
 * item, the chapter it points at and the plugin's checker state — one
 * query, no N+1 in the UI layer.
 */
data class UpdateFeedRow(
    val eventId: Long,
    val timestamp: Long,
    val read: Boolean,
    val itemId: Long,
    val itemTitle: String,
    val coverUrl: String?,
    val pluginId: String,
    val itemUrl: String,
    val lastUrl: String?,
    val itemType: ItemType,
    val chapterId: Long,
    val chapterUrl: String,
    val chapterNumber: Float,
    val chapterTitle: String?,
    val checkerState: CheckerState,
)

/** New-chapter events for the Updates screen (spec §9.6). */
@Dao
interface UpdateEventDao {
    @Insert
    suspend fun insert(event: UpdateEventEntity): Long

    @Insert
    suspend fun insertAll(events: List<UpdateEventEntity>): List<Long>

    @Query("UPDATE update_events SET read = :read WHERE id = :id")
    suspend fun setRead(id: Long, read: Boolean)

    @Query("UPDATE update_events SET read = 1")
    suspend fun markAllRead()

    @Query("SELECT * FROM update_events ORDER BY timestamp DESC")
    fun observeFeed(): Flow<List<UpdateEventEntity>>

    /** Joined feed for §9.6 (newest first). */
    @Query(
        """
        SELECT e.id AS eventId, e.timestamp AS timestamp, e.read AS read,
               i.id AS itemId, i.title AS itemTitle, i.coverUrl AS coverUrl,
               i.pluginId AS pluginId, i.url AS itemUrl, i.lastUrl AS lastUrl,
               i.type AS itemType,
               c.id AS chapterId, c.url AS chapterUrl, c.number AS chapterNumber,
               c.title AS chapterTitle,
               p.checkerState AS checkerState
        FROM update_events e
        INNER JOIN items i ON i.id = e.itemId
        INNER JOIN chapters c ON c.id = e.chapterId
        INNER JOIN plugins p ON p.id = i.pluginId
        ORDER BY e.timestamp DESC
        """,
    )
    fun observeFeedRows(): Flow<List<UpdateFeedRow>>

    /** One-shot variant for the worker's post-run notification pass (§9.6). */
    @Query(
        """
        SELECT e.id AS eventId, e.timestamp AS timestamp, e.read AS read,
               i.id AS itemId, i.title AS itemTitle, i.coverUrl AS coverUrl,
               i.pluginId AS pluginId, i.url AS itemUrl, i.lastUrl AS lastUrl,
               i.type AS itemType,
               c.id AS chapterId, c.url AS chapterUrl, c.number AS chapterNumber,
               c.title AS chapterTitle,
               p.checkerState AS checkerState
        FROM update_events e
        INNER JOIN items i ON i.id = e.itemId
        INNER JOIN chapters c ON c.id = e.chapterId
        INNER JOIN plugins p ON p.id = i.pluginId
        ORDER BY e.timestamp DESC
        """,
    )
    suspend fun getFeedRows(): List<UpdateFeedRow>

    /** Unread badge on the bottom nav (spec §9.6). */
    @Query("SELECT COUNT(*) FROM update_events WHERE read = 0")
    fun observeUnreadCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM update_events")
    suspend fun countAll(): Int
}
