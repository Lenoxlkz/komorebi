package app.komorebi.core.plugin

import java.io.ByteArrayOutputStream

/** Builds minimal WebP headers so tests can craft icons of any size. */
object TestWebp {
    fun vp8x(width: Int, height: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("RIFF".toByteArray())
        out.write(le32(4 + 8 + 10))
        out.write("WEBP".toByteArray())
        out.write("VP8X".toByteArray())
        out.write(le32(10))
        // flags + 3 reserved bytes, then canvas size as two LE24 values.
        out.write(byteArrayOf(0x10, 0, 0, 0))
        out.write(le24(width - 1))
        out.write(le24(height - 1))
        return out.toByteArray()
    }

    fun le16(v: Int): ByteArray = byteArrayOf((v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte())

    fun le24(v: Int): ByteArray = le16(v) + ((v shr 16) and 0xFF).toByte()

    fun le32(v: Int): ByteArray = le24(v) + ((v shr 24) and 0xFF).toByte()
}
