package app.komorebi.core.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** User-defined library category (spec §9.3). */
@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    // `order` is an SQL keyword; the column is spelled sortOrder instead.
    @ColumnInfo(name = "sortOrder") val order: Int,
)
