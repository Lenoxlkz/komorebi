package app.komorebi.core.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A chapter or episode (spec §6: one entity serves both). Deleting the parent
 * item cascades at the storage level; plugin-wide deletion is done explicitly
 * by [PluginDao.deleteCascade] (spec §9.4).
 */
@Entity(
    tableName = "chapters",
    indices = [Index("itemId"), Index("itemId", "number")],
    foreignKeys = [
        ForeignKey(
            entity = ItemEntity::class,
            parentColumns = ["id"],
            childColumns = ["itemId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ChapterEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemId: Long,
    val url: String,
    val number: Float,
    val title: String?,
    val seen: Boolean,
    val discoveredAt: Long,
)
