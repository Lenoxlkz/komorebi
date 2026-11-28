package app.komorebi.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** Categories and their item assignments (spec §9.3). */
@Dao
interface CategoryDao {
    @Insert
    suspend fun insert(category: CategoryEntity): Long

    @Query("SELECT * FROM categories ORDER BY sortOrder ASC")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun assign(crossRef: ItemCategoryCrossRefEntity)

    @Query("DELETE FROM item_category_cross_ref WHERE itemId = :itemId AND categoryId = :categoryId")
    suspend fun unassign(itemId: Long, categoryId: Long)

    @Query("SELECT COUNT(*) FROM item_category_cross_ref")
    suspend fun countCrossRefs(): Int
}
