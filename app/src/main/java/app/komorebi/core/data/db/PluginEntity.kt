package app.komorebi.core.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * An installed plugin (spec §6/§7). `settingsJson` keeps user overrides;
 * disable (enabled = false) never touches user data — only delete does,
 * via [PluginDao.deleteCascade].
 */
@Entity(tableName = "plugins")
data class PluginEntity(
    @PrimaryKey val id: String,
    val name: String,
    val version: Int,
    val type: String,
    val enabled: Boolean,
    val repoUrl: String?,
    val settingsJson: String,
    val nextCheckAt: Long,
    val checkerState: CheckerState,
)
