package app.komorebi.core.web

import org.json.JSONObject

/**
 * Bridge envelope (§8.3): every web→app message is `{type, payload}` JSON.
 * Parsing is total — malformed messages return null and are dropped, never
 * crash. Protocol v1 message types and handlers land with issue #7.
 */
data class BridgeMessage(val type: String, val payload: JSONObject) {

    companion object {
        fun parse(raw: String?): BridgeMessage? {
            if (raw.isNullOrBlank()) return null
            val root = try {
                JSONObject(raw)
            } catch (e: Exception) {
                return null
            }
            if (!root.has("type") || root.isNull("type")) return null
            val type = root.optString("type").trim()
            if (type.isEmpty()) return null
            val payload = root.optJSONObject("payload") ?: JSONObject()
            return BridgeMessage(type, payload)
        }
    }
}
