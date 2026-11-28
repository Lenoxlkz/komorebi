package app.komorebi.core.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A saved manga/anime (spec §6). `url` is the canonical detail URL and is
 * unique per plugin; `lastUrl`/`lastPosition`/`totalPages` carry the honest
 * progress rules (embed → plugin-reported, native → exact, never invented).
 */
@Entity(
    tableName = "items",
    indices = [
        Index(value = ["pluginId"]),
        Index(value = ["pluginId", "url"], unique = true),
    ],
)
data class ItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val pluginId: String,
    val url: String,
    val type: ItemType,
    val title: String,
    val coverUrl: String?,
    val favorite: Boolean,
    val status: ItemStatus,
    val lastUrl: String?,
    val lastPosition: Long?,
    val totalPages: Int?,
    val addedAt: Long,
    val lastReadAt: Long?,
)
