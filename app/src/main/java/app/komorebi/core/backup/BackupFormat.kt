package app.komorebi.core.backup

import app.komorebi.core.data.db.ItemStatus
import app.komorebi.core.data.db.ItemType
import org.json.JSONArray
import org.json.JSONObject

/** A backup failure the UI can show as-is (§9.8, §15.3). */
class BackupException(message: String) : Exception(message)

/** A user-defined library category in the backup (§9.8). */
data class BackupCategory(val name: String, val sortOrder: Int)

/** A chapter/episode in the backup; `seen` is the user's read state (§6). */
data class BackupChapter(
    val url: String,
    val number: Float,
    val title: String?,
    val seen: Boolean,
    val discoveredAt: Long,
)

/**
 * A saved manga/anime in the backup, keyed by its natural identity
 * `pluginId + url` — the DB row id is local and never exported.
 */
data class BackupItem(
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
    val categories: List<String>,
    val chapters: List<BackupChapter>,
)

/** An installed plugin reference — id + version + repo (§9.8). */
data class BackupPlugin(val id: String, val version: Int, val repoUrl: String?)

/** Everything a v1 backup file carries (§9.8). Cookies/sessions excluded by design. */
data class BackupData(
    val categories: List<BackupCategory>,
    val items: List<BackupItem>,
    val plugins: List<BackupPlugin>,
    val prefs: Map<String, Any>,
)

/**
 * The v1 backup codec (§9.8, issue #21). Versioned JSON: the file starts
 * with `{"version": 1}` so a future format is detectable and honestly
 * rejected instead of half-read. Item ids never leave the device — restore
 * matches by `pluginId + url`. Prefs travel with their declared type
 * (`boolean|int|long|string`) because DataStore keys are type-scoped per
 * name. Cookies and sessions are structurally absent: nothing here reads
 * or writes them.
 */
object BackupCodec {
    const val VERSION = 1

    fun write(data: BackupData, exportedAt: Long): String {
        val root = JSONObject()
        root.put("version", VERSION)
        root.put("exportedAt", exportedAt)

        val categories = JSONArray()
        data.categories.forEach { c ->
            categories.put(JSONObject().put("name", c.name).put("sortOrder", c.sortOrder))
        }
        root.put("categories", categories)

        val items = JSONArray()
        data.items.forEach { item ->
            val chapters = JSONArray()
            item.chapters.forEach { ch ->
                chapters.put(
                    JSONObject()
                        .put("url", ch.url)
                        .put("number", ch.number.toDouble())
                        .put("title", ch.title ?: JSONObject.NULL)
                        .put("seen", ch.seen)
                        .put("discoveredAt", ch.discoveredAt),
                )
            }
            items.put(
                JSONObject()
                    .put("pluginId", item.pluginId)
                    .put("url", item.url)
                    .put("type", item.type.name)
                    .put("title", item.title)
                    .put("coverUrl", item.coverUrl ?: JSONObject.NULL)
                    .put("favorite", item.favorite)
                    .put("status", item.status.name)
                    .put("lastUrl", item.lastUrl ?: JSONObject.NULL)
                    .put("lastPosition", item.lastPosition ?: JSONObject.NULL)
                    .put("totalPages", item.totalPages ?: JSONObject.NULL)
                    .put("addedAt", item.addedAt)
                    .put("lastReadAt", item.lastReadAt ?: JSONObject.NULL)
                    .put("categories", JSONArray(item.categories))
                    .put("chapters", chapters),
            )
        }
        root.put("items", items)

        val plugins = JSONArray()
        data.plugins.forEach { p ->
            plugins.put(
                JSONObject()
                    .put("id", p.id)
                    .put("version", p.version)
                    .put("repoUrl", p.repoUrl ?: JSONObject.NULL),
            )
        }
        root.put("plugins", plugins)

        val prefs = JSONArray()
        data.prefs.forEach { (name, value) ->
            val type = when (value) {
                is Boolean -> "boolean"
                is Int -> "int"
                is Long -> "long"
                is String -> "string"
                else -> return@forEach // JSON-unsafe value: never exported
            }
            prefs.put(JSONObject().put("name", name).put("type", type).put("value", value))
        }
        root.put("prefs", prefs)
        return root.toString(2)
    }

    fun parse(json: String): BackupData {
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            throw BackupException("Archivo de copia inválido: no es JSON")
        }
        val version = root.optInt("version", 0)
        if (version != VERSION) {
            throw BackupException(
                "Versión de copia no soportada: $version (esta app entiende la $VERSION)",
            )
        }

        val categories = mutableListOf<BackupCategory>()
        root.optJSONArray("categories")?.forEachObject { c ->
            val name = c.optString("name").trim()
            if (name.isNotEmpty()) categories.add(BackupCategory(name, c.optInt("sortOrder", 0)))
        }

        val items = mutableListOf<BackupItem>()
        root.optJSONArray("items")?.forEachObject { i ->
            val pluginId = i.optString("pluginId")
            val url = i.optString("url")
            val title = i.optString("title")
            if (pluginId.isEmpty() || url.isEmpty() || title.isEmpty()) {
                throw BackupException("Un título de la copia no tiene plugin, url o nombre")
            }
            val chapters = mutableListOf<BackupChapter>()
            i.optJSONArray("chapters")?.forEachObject { ch ->
                val chapterUrl = ch.optString("url")
                if (chapterUrl.isEmpty()) {
                    throw BackupException("Un capítulo de la copia no tiene url")
                }
                chapters.add(
                    BackupChapter(
                        url = chapterUrl,
                        number = ch.optDouble("number", 0.0).toFloat(),
                        title = if (ch.isNull("title")) null else ch.optString("title"),
                        seen = ch.optBoolean("seen", false),
                        discoveredAt = ch.optLong("discoveredAt", 0L),
                    ),
                )
            }
            items.add(
                BackupItem(
                    pluginId = pluginId,
                    url = url,
                    type = enum("type", i, ItemType.MANGA),
                    title = title,
                    coverUrl = if (i.isNull("coverUrl")) null else i.optString("coverUrl"),
                    favorite = i.optBoolean("favorite", false),
                    status = enum("status", i, ItemStatus.PENDING),
                    lastUrl = if (i.isNull("lastUrl")) null else i.optString("lastUrl"),
                    lastPosition = optLongOrNull(i, "lastPosition"),
                    totalPages = optIntOrNull(i, "totalPages"),
                    addedAt = i.optLong("addedAt", 0L),
                    lastReadAt = optLongOrNull(i, "lastReadAt"),
                    categories = buildList {
                        val names = i.optJSONArray("categories")
                        for (j in 0 until (names?.length() ?: 0)) {
                            names!!.optString(j).takeIf { it.isNotEmpty() }?.let(::add)
                        }
                    },
                    chapters = chapters,
                ),
            )
        }

        val plugins = mutableListOf<BackupPlugin>()
        root.optJSONArray("plugins")?.forEachObject { p ->
            val id = p.optString("id")
            if (id.isNotEmpty()) {
                plugins.add(
                    BackupPlugin(
                        id = id,
                        version = p.optInt("version", 1),
                        repoUrl = if (p.isNull("repoUrl")) null else p.optString("repoUrl"),
                    ),
                )
            }
        }

        val prefs = mutableMapOf<String, Any>()
        root.optJSONArray("prefs")?.forEachObject { p ->
            val name = p.optString("name")
            if (name.isEmpty()) return@forEachObject
            when (p.optString("type")) {
                "boolean" -> prefs[name] = p.optBoolean("value")
                "int" -> prefs[name] = p.optLong("value", 0L).toInt()
                "long" -> prefs[name] = p.optLong("value", 0L)
                "string" -> prefs[name] = p.optString("value")
                // Unknown type: skip honestly, never crash the restore.
            }
        }
        return BackupData(categories, items, plugins, prefs)
    }

    private inline fun <reified E : Enum<E>> enum(name: String, o: JSONObject, default: E): E =
        o.optString(name).let { raw -> enumValues<E>().firstOrNull { it.name == raw } ?: default }

    private fun optLongOrNull(o: JSONObject, name: String): Long? =
        if (o.isNull(name)) null else o.optLong(name, 0L)

    private fun optIntOrNull(o: JSONObject, name: String): Int? =
        if (o.isNull(name)) null else o.optInt(name, 0)

    /** org.json has no functional iteration helper — nulls are skipped. */
    private inline fun JSONArray.forEachObject(action: (JSONObject) -> Unit) {
        for (i in 0 until length()) {
            optJSONObject(i)?.let(action)
        }
    }
}
