package app.komorebi.core.data.db

import androidx.room.Entity

/** Many-to-many between saved items and categories (spec §6, §9.3). */
@Entity(tableName = "item_category_cross_ref", primaryKeys = ["itemId", "categoryId"])
data class ItemCategoryCrossRefEntity(
    val itemId: Long,
    val categoryId: Long,
)
