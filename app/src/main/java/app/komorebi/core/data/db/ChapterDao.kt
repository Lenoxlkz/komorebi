package app.komorebi.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Grid badge projection (spec §9.3): unseen chapters per saved item. */
data class UnreadChapterCount(val itemId: Long, val count: Int)

/** Chapters/episodes of a saved item (spec §6). */
@Dao
interface ChapterDao {
    @Insert
    suspend fun insertAll(chapters: List<ChapterEntity>): List<Long>

    @Query("UPDATE chapters SET seen = :seen WHERE id = :id")
    suspend fun setSeen(id: Long, seen: Boolean)

    @Query("SELECT * FROM chapters WHERE itemId = :itemId ORDER BY number DESC")
    fun observeForItem(itemId: Long): Flow<List<ChapterEntity>>

    /** Diff base for the checker (spec §10.4). */
    @Query("SELECT * FROM chapters WHERE itemId = :itemId")
    suspend fun getForItem(itemId: Long): List<ChapterEntity>

    /** Exact reader progress (§6, issue #18): match a chapter by its URL. */
    @Query("SELECT * FROM chapters WHERE itemId = :itemId AND url = :url LIMIT 1")
    suspend fun getByUrl(itemId: Long, url: String): ChapterEntity?

    /** Items without unseen chapters are simply absent from the result. */
    @Query(
        "SELECT itemId AS itemId, COUNT(*) AS count FROM chapters WHERE seen = 0 GROUP BY itemId",
    )
    fun observeUnreadCounts(): Flow<List<UnreadChapterCount>>

    @Query("SELECT COUNT(*) FROM chapters WHERE itemId = :itemId")
    suspend fun countForItem(itemId: Long): Int

    @Query("SELECT COUNT(*) FROM chapters")
    suspend fun countAll(): Int
}
