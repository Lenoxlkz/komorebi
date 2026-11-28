package app.komorebi.core.plugin

import java.nio.charset.StandardCharsets

/**
 * Minimal WebP dimension reader for the §7.4 icon cap (≤ 512 px). Pure JVM —
 * parses the container headers (VP8X / VP8 / VP8L) instead of decoding
 * pixels, so it works anywhere and costs nothing.
 */
object WebpDimensions {
    data class Size(val width: Int, val height: Int)

    fun parse(bytes: ByteArray): Size? {
        if (bytes.size < 16) return null
        val riff = String(bytes, 0, 4, StandardCharsets.US_ASCII)
        val webp = String(bytes, 8, 4, StandardCharsets.US_ASCII)
        if (riff != "RIFF" || webp != "WEBP") return null

        var offset = 12
        while (offset + 8 <= bytes.size) {
            val tag = String(bytes, offset, 4, StandardCharsets.US_ASCII)
            val payloadSize = le32(bytes, offset + 4)
            if (payloadSize < 0 || offset + 8 + payloadSize > bytes.size) return null
            val payload = offset + 8
            when (tag) {
                "VP8X" -> {
                    if (bytes.size < payload + 10) return null
                    return Size(le24(bytes, payload + 4) + 1, le24(bytes, payload + 7) + 1)
                }
                "VP8 " -> {
                    if (bytes.size < payload + 10) return null
                    // and 0xFF: Byte.toInt() sign-extends (0x9D.toByte() == -99).
                    val isKeyFrame = (bytes[payload + 3].toInt() and 0xFF) == 0x9D &&
                        (bytes[payload + 4].toInt() and 0xFF) == 0x01 &&
                        (bytes[payload + 5].toInt() and 0xFF) == 0x2A
                    if (!isKeyFrame) return null
                    val width = le16(bytes, payload + 6) and 0x3FFF
                    val height = le16(bytes, payload + 8) and 0x3FFF
                    return Size(width, height)
                }
                "VP8L" -> {
                    if (bytes.size < payload + 5 || bytes[payload].toInt() != 0x2F) return null
                    val b1 = bytes[payload + 1].toInt() and 0xFF
                    val b2 = bytes[payload + 2].toInt() and 0xFF
                    val b3 = bytes[payload + 3].toInt() and 0xFF
                    val b4 = bytes[payload + 4].toInt() and 0xFF
                    val width = (b1 or ((b2 and 0x3F) shl 8)) + 1
                    val height = (((b2 shr 6) and 0x03) or (b3 shl 2) or ((b4 and 0x0F) shl 10)) + 1
                    return Size(width, height)
                }
                else -> offset += 8 + payloadSize + (payloadSize and 1)
            }
        }
        return null
    }

    private fun le16(bytes: ByteArray, at: Int): Int =
        (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8)

    private fun le24(bytes: ByteArray, at: Int): Int =
        le16(bytes, at) or ((bytes[at + 2].toInt() and 0xFF) shl 16)

    private fun le32(bytes: ByteArray, at: Int): Int =
        le24(bytes, at) or ((bytes[at + 3].toInt() and 0xFF) shl 24)
}
