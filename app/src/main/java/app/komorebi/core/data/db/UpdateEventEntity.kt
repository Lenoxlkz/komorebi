package app.komorebi.core.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A new-chapter/episode event feeding the Updates screen (spec §9.6).
 * `chapterId` stays a plain reference: pruning a chapter must not rewrite
 * update history.
 */
@Entity(
    tableName = "update_events",
    indices = [Index("itemId"), Index("chapterId")],
    foreignKeys = [
        ForeignKey(
            entity = ItemEntity::class,
            parentColumns = ["id"],
            childColumns = ["itemId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class UpdateEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemId: Long,
    val chapterId: Long,
    val timestamp: Long,
    val read: Boolean,
)
