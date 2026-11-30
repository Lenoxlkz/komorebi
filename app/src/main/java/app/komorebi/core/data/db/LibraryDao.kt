package app.komorebi.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Library sort options (spec §9.3): last read, title, newest. */
enum class LibrarySort { LAST_READ, TITLE, NEWEST }

/** Reactive library queries (spec §9.3) and item CRUD. */
@Dao
interface LibraryDao {
    @Insert
    suspend fun insert(item: ItemEntity): Long

    @Update
    suspend fun update(item: ItemEntity)

    @Query("DELETE FROM items WHERE id = :id")
    suspend fun deleteById(id: Long)

    /** Filterable, sortable library grid (spec §9.3). NULL args are ignored filters. */
    @Query(
        """
        SELECT * FROM items
        WHERE (:type IS NULL OR type = :type)
          AND (:pluginId IS NULL OR pluginId = :pluginId)
          AND (:status IS NULL OR status = :status)
          AND (:favorite IS NULL OR favorite = :favorite)
        ORDER BY
          CASE WHEN :sort = 'LAST_READ' THEN lastReadAt END DESC,
          CASE WHEN :sort = 'TITLE' THEN title COLLATE NOCASE END ASC,
          CASE WHEN :sort = 'NEWEST' THEN addedAt END DESC,
          lastReadAt IS NULL,
          lastReadAt DESC
        """,
    )
    fun observeLibrary(
        type: ItemType?,
        pluginId: String?,
        status: ItemStatus?,
        favorite: Boolean?,
        sort: LibrarySort,
    ): Flow<List<ItemEntity>>

    /** Canonical lookup for save/progress bookkeeping (§8.3 unique per plugin). */
    @Query("SELECT * FROM items WHERE pluginId = :pluginId AND url = :url")
    suspend fun getByUrl(pluginId: String, url: String): ItemEntity?

    /** §10.2: items of the plugins selected for a checker batch. */
    @Query("SELECT * FROM items WHERE pluginId IN (:pluginIds)")
    suspend fun getForPlugins(pluginIds: List<String>): List<ItemEntity>

    /** "Continue" row on top of the grid (spec §9.3): last opened item. */
    @Query(
        """
        SELECT * FROM items
        WHERE lastReadAt IS NOT NULL
        ORDER BY lastReadAt DESC
        LIMIT 1
        """,
    )
    fun observeContinue(): Flow<ItemEntity?>

    @Query("SELECT * FROM items WHERE id = :id")
    suspend fun getById(id: Long): ItemEntity?

    @Query("SELECT COUNT(*) FROM items")
    suspend fun countAll(): Int

    /** §9.8 (#21): full library snapshot for the backup export. */
    @Query("SELECT * FROM items ORDER BY addedAt ASC, id ASC")
    suspend fun all(): List<ItemEntity>
}
