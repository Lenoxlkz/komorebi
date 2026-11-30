package app.komorebi.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Categories and their item assignments (spec §9.3). */
@Dao
interface CategoryDao {
    @Insert
    suspend fun insert(category: CategoryEntity): Long

    /** Order for a new category: append at the end (spec §9.3). */
    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM categories")
    suspend fun nextOrder(): Int

    /** Categories assigned to an item, for the quick-edit sheet (spec §9.3). */
    @Query("SELECT categoryId FROM item_category_cross_ref WHERE itemId = :itemId")
    fun observeAssignedCategoryIds(itemId: Long): Flow<List<Long>>

    @Query("SELECT * FROM categories ORDER BY sortOrder ASC")
    fun observeAll(): Flow<List<CategoryEntity>>

    /** §9.8 (#21): snapshot for the backup export. */
    @Query("SELECT * FROM categories ORDER BY sortOrder ASC")
    suspend fun all(): List<CategoryEntity>

    /** §9.8 (#21): every item↔category assignment in one query (export). */
    @Query("SELECT * FROM item_category_cross_ref")
    suspend fun allAssignments(): List<ItemCategoryCrossRefEntity>

    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun assign(crossRef: ItemCategoryCrossRefEntity)

    @Query(
        "DELETE FROM item_category_cross_ref WHERE itemId = :itemId AND categoryId = :categoryId",
    )
    suspend fun unassign(itemId: Long, categoryId: Long)

    @Query("SELECT COUNT(*) FROM item_category_cross_ref")
    suspend fun countCrossRefs(): Int
}
