package app.komorebi.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** Exact inventory for the plugin delete dialog (spec §9.4). */
data class PluginInventory(val items: Int, val chapters: Int, val events: Int, val history: Int)

/** Plugin registry plus the plugin-removal cascade (spec §9.4). */
@Dao
interface PluginDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(plugin: PluginEntity)

    @Query("SELECT * FROM plugins ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<PluginEntity>>

    @Query("SELECT * FROM plugins WHERE id = :id")
    suspend fun getById(id: String): PluginEntity?

    /** §9.8 (#21): id+version+repo refs for the backup export. */
    @Query("SELECT * FROM plugins ORDER BY id ASC")
    suspend fun all(): List<PluginEntity>

    @Query("UPDATE plugins SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean)

    @Query("UPDATE plugins SET checkerState = :state WHERE id = :id")
    suspend fun setCheckerState(id: String, state: CheckerState)

    @Query("UPDATE plugins SET nextCheckAt = :nextCheckAt WHERE id = :id")
    suspend fun setNextCheckAt(id: String, nextCheckAt: Long)

    /** §9.7 per-plugin settings blob (PluginSettings JSON). */
    @Query("UPDATE plugins SET settingsJson = :settingsJson WHERE id = :id")
    suspend fun updateSettings(id: String, settingsJson: String)

    /** §10.2 selection: enabled plugins whose check time expired. */
    @Query(
        """
        SELECT * FROM plugins
        WHERE enabled = 1
          AND checkerState != 'DISABLED'
          AND nextCheckAt <= :now
        """,
    )
    suspend fun getDue(now: Long): List<PluginEntity>

    @Query("DELETE FROM plugins WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT COUNT(*) FROM items WHERE pluginId = :pluginId")
    suspend fun countItemsForPlugin(pluginId: String): Int

    @Query(
        """
        SELECT COUNT(*) FROM chapters
        WHERE itemId IN (SELECT id FROM items WHERE pluginId = :pluginId)
        """,
    )
    suspend fun countChaptersForPlugin(pluginId: String): Int

    @Query(
        """
        SELECT COUNT(*) FROM update_events
        WHERE itemId IN (SELECT id FROM items WHERE pluginId = :pluginId)
        """,
    )
    suspend fun countEventsForPlugin(pluginId: String): Int

    @Query(
        """
        SELECT COUNT(*) FROM history
        WHERE itemId IN (SELECT id FROM items WHERE pluginId = :pluginId)
        """,
    )
    suspend fun countHistoryForPlugin(pluginId: String): Int

    /** Inventory shown before deletion (spec §9.4: no silent deletes). */
    @Transaction
    suspend fun inventoryFor(pluginId: String): PluginInventory = PluginInventory(
        items = countItemsForPlugin(pluginId),
        chapters = countChaptersForPlugin(pluginId),
        events = countEventsForPlugin(pluginId),
        history = countHistoryForPlugin(pluginId),
    )

    /**
     * Full plugin removal (spec §9.4): explicit deletes in one transaction.
     * Deliberately not FK-cascaded — the user confirmed the inventory first.
     */
    @Transaction
    suspend fun deleteCascade(pluginId: String) {
        deleteChaptersForPlugin(pluginId)
        deleteEventsForPlugin(pluginId)
        deleteHistoryForPlugin(pluginId)
        deleteCrossRefsForPlugin(pluginId)
        deleteItemsForPlugin(pluginId)
        deleteById(pluginId)
    }

    @Query(
        """
        DELETE FROM chapters
        WHERE itemId IN (SELECT id FROM items WHERE pluginId = :pluginId)
        """,
    )
    suspend fun deleteChaptersForPlugin(pluginId: String)

    @Query(
        """
        DELETE FROM update_events
        WHERE itemId IN (SELECT id FROM items WHERE pluginId = :pluginId)
        """,
    )
    suspend fun deleteEventsForPlugin(pluginId: String)

    @Query(
        """
        DELETE FROM history
        WHERE itemId IN (SELECT id FROM items WHERE pluginId = :pluginId)
        """,
    )
    suspend fun deleteHistoryForPlugin(pluginId: String)

    @Query(
        """
        DELETE FROM item_category_cross_ref
        WHERE itemId IN (SELECT id FROM items WHERE pluginId = :pluginId)
        """,
    )
    suspend fun deleteCrossRefsForPlugin(pluginId: String)

    @Query("DELETE FROM items WHERE pluginId = :pluginId")
    suspend fun deleteItemsForPlugin(pluginId: String)
}
