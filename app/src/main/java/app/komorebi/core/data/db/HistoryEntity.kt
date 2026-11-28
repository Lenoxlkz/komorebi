package app.komorebi.core.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Recently opened items, feeding "Continue" hints and search (spec §6, §9.3). */
@Entity(
    tableName = "history",
    indices = [Index("itemId"), Index("visitedAt")],
    foreignKeys = [
        ForeignKey(
            entity = ItemEntity::class,
            parentColumns = ["id"],
            childColumns = ["itemId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemId: Long,
    val url: String,
    val title: String,
    val visitedAt: Long,
)
