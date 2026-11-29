package app.komorebi.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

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

    /** Unread badge on the bottom nav (spec §9.6). */
    @Query("SELECT COUNT(*) FROM update_events WHERE read = 0")
    fun observeUnreadCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM update_events")
    suspend fun countAll(): Int
}
