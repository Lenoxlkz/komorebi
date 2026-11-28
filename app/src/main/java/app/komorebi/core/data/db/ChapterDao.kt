package app.komorebi.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Chapters/episodes of a saved item (spec §6). */
@Dao
interface ChapterDao {
    @Insert
    suspend fun insertAll(chapters: List<ChapterEntity>): List<Long>

    @Query("UPDATE chapters SET seen = :seen WHERE id = :id")
    suspend fun setSeen(id: Long, seen: Boolean)

    @Query("SELECT * FROM chapters WHERE itemId = :itemId ORDER BY number DESC")
    fun observeForItem(itemId: Long): Flow<List<ChapterEntity>>

    @Query("SELECT COUNT(*) FROM chapters WHERE itemId = :itemId")
    suspend fun countForItem(itemId: Long): Int

    @Query("SELECT COUNT(*) FROM chapters")
    suspend fun countAll(): Int
}
