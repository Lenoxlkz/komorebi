package app.komorebi.core.data

import app.komorebi.core.data.db.AppDatabase
import app.komorebi.core.data.db.HistoryEntity
import app.komorebi.core.data.db.ItemCategoryCrossRefEntity
import app.komorebi.core.data.db.ItemEntity
import app.komorebi.core.data.db.ItemStatus
import app.komorebi.core.data.db.ItemType
import app.komorebi.core.web.DetailPayload

/** Plugin manifest type (§7.2, validated to manga|anime) → Room enum. */
fun pluginTypeToItemType(type: String): ItemType =
    if (type == "anime") ItemType.ANIME else ItemType.MANGA

/**
 * §9.4 save-from-site: the two save paths (rich detail / generic bookmark)
 * plus the honest progress bookkeeping (§6) — updates exist only where the
 * data is real; progress is never invented.
 */
class SaveFromSite(private val db: AppDatabase) {

    /**
     * detailDetected save: upsert the Item keeping user data on re-save,
     * then assign the chosen categories.
     */
    suspend fun saveDetail(
        pluginId: String,
        payload: DetailPayload,
        type: ItemType,
        favorite: Boolean,
        status: ItemStatus,
        categoryIds: List<Long> = emptyList(),
    ): Long {
        val now = System.currentTimeMillis()
        val existing = db.libraryDao().getByUrl(pluginId, payload.url)
        val id = if (existing != null) {
            db.libraryDao().update(
                existing.copy(
                    title = payload.title ?: existing.title,
                    coverUrl = payload.cover ?: existing.coverUrl,
                ),
            )
            existing.id
        } else {
            db.libraryDao().insert(
                ItemEntity(
                    pluginId = pluginId,
                    url = payload.url,
                    type = type,
                    title = payload.title ?: payload.url,
                    coverUrl = payload.cover,
                    favorite = favorite,
                    status = status,
                    lastUrl = null,
                    lastPosition = null,
                    totalPages = null,
                    addedAt = now,
                    lastReadAt = null,
                ),
            )
        }
        categoryIds.forEach { categoryId ->
            db.categoryDao().assign(ItemCategoryCrossRefEntity(id, categoryId))
        }
        return id
    }

    /**
     * §9.4 fallback when the page has no rules: generic bookmark with the
     * origin favicon as cover — saving never fully breaks.
     */
    suspend fun saveBookmark(pluginId: String, url: String, title: String?, type: ItemType): Long {
        val existing = db.libraryDao().getByUrl(pluginId, url)
        if (existing != null) return existing.id
        val favicon = url.toUriSafe().let { uri ->
            "${uri.scheme}://${uri.host}/favicon.ico"
        }
        return db.libraryDao().insert(
            ItemEntity(
                pluginId = pluginId,
                url = url,
                type = type,
                title = title?.takeIf { it.isNotBlank() } ?: url,
                coverUrl = favicon,
                favorite = false,
                status = ItemStatus.NONE,
                lastUrl = null,
                lastPosition = null,
                totalPages = null,
                addedAt = System.currentTimeMillis(),
                lastReadAt = null,
            ),
        )
    }

    /**
     * §6: embed progress reported by the dispatcher. Only items whose
     * canonical URL matches get lastUrl/lastReadAt — chapter URLs are not
     * tracked until chapter discovery (F1), and nothing is invented.
     */
    suspend fun touchProgress(pluginId: String, url: String, position: Long? = null): Boolean {
        val item = db.libraryDao().getByUrl(pluginId, url) ?: return false
        db.libraryDao().update(
            item.copy(
                lastUrl = url,
                lastPosition = position ?: item.lastPosition,
                lastReadAt = System.currentTimeMillis(),
            ),
        )
        return true
    }

    /** Opening a saved item: History entry + lastReadAt refresh (§6, §9.3). */
    suspend fun recordVisit(itemId: Long, url: String) {
        val item = db.libraryDao().getById(itemId) ?: return
        db.historyDao().insert(
            HistoryEntity(
                itemId = itemId,
                url = url,
                title = item.title,
                visitedAt = System.currentTimeMillis(),
            ),
        )
        db.libraryDao().update(item.copy(lastReadAt = System.currentTimeMillis()))
    }
}

private fun String.toUriSafe(): android.net.Uri = android.net.Uri.parse(this)
