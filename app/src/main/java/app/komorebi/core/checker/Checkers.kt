package app.komorebi.core.checker

import android.util.Xml
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser

/** A chapter as the checker sees it, before any storage decision. */
data class ChapterCandidate(val number: Float, val url: String, val title: String?)

/**
 * `json` mode (spec §10.1 preferred source): navigate [CheckerConfig.listPath]
 * to the array, map the configured fields. Entries without a URL or a
 * parsable number are skipped — nothing is invented.
 */
object JsonChecker {

    fun parse(body: String, config: CheckerConfig): List<ChapterCandidate> {
        val root = JSONObject(body)
        val array = resolvePath(root, config.listPath)
            ?: return emptyList()
        val candidates = mutableListOf<ChapterCandidate>()
        for (i in 0 until array.length()) {
            val entry = array.optJSONObject(i) ?: continue
            val url = entry.optString(config.urlField).ifBlank { null } ?: continue
            val number = CheckerConfig.parseNumber(
                entry.optString(config.numberField),
                null,
            ) ?: continue
            candidates += ChapterCandidate(
                number = number,
                url = url,
                title = entry.optString(config.titleField).ifBlank { null },
            )
        }
        return candidates
    }

    private fun resolvePath(root: JSONObject, listPath: String): JSONArray? {
        var node: Any = root
        for (part in listPath.split('.')) {
            node = when (node) {
                is JSONObject -> node.opt(part) ?: return null
                else -> return null
            }
        }
        return node as? JSONArray
    }
}

/**
 * `rss` mode (spec §10.1): `<item><title>/<link>` pairs; the chapter number
 * hides in the title ([CheckerConfig.numberRegex] or the default heuristic).
 */
object RssChecker {

    fun parse(body: String, config: CheckerConfig): List<ChapterCandidate> {
        val parser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            setInput(body.reader())
        }
        val candidates = mutableListOf<ChapterCandidate>()
        var currentTitle: String? = null
        var currentLink: String? = null
        var insideItem = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name.lowercase()) {
                        "item", "entry" -> {
                            insideItem = true
                            currentTitle = null
                            currentLink = null
                        }
                        "title" -> if (insideItem) currentTitle = parser.nextTextSafe()
                        "link" -> if (insideItem) {
                            currentLink = parser.getAttributeValue(null, "href")
                                ?: parser.nextTextSafe()
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name.lowercase() == "item" || parser.name.lowercase() == "entry") {
                        insideItem = false
                        val title = currentTitle
                        val link = currentLink
                        if (title != null && link != null) {
                            CheckerConfig.parseNumber(title, config.numberRegex)?.let { number ->
                                candidates += ChapterCandidate(number, link, title)
                            }
                        }
                    }
                }
            }
            event = parser.next()
        }
        return candidates
    }

    private fun XmlPullParser.nextTextSafe(): String? = try {
        nextText()
    } catch (_: Exception) {
        null
    }
}
