package app.komorebi.core.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Dimension headers for the §7.4 icon cap — crafted container bytes. */
class WebpDimensionsTest {

    @Test
    fun readsVp8xCanvas() {
        val size = WebpDimensions.parse(TestWebp.vp8x(800, 600))
        assertEquals(WebpDimensions.Size(800, 600), size)
    }

    @Test
    fun readsVp8Lossy() {
        val payload = byteArrayOf(0, 0, 0, 0x9D.toByte(), 0x01, 0x2A) +
            TestWebp.le16(640) + TestWebp.le16(480)
        val bytes = "RIFF".toByteArray() + TestWebp.le32(4 + 8 + payload.size) +
            "WEBP".toByteArray() + "VP8 ".toByteArray() + TestWebp.le32(payload.size) + payload
        assertEquals(WebpDimensions.Size(640, 480), WebpDimensions.parse(bytes))
    }

    @Test
    fun readsVp8l() {
        // 300x200: width-1 = 299 = 0x12B, height-1 = 199 = 0xC7, 14-bit LSB packing.
        val b1 = 0x2B
        val b2 = ((299 shr 8) and 0x3F) or ((199 and 0x03) shl 6)
        val b3 = (199 shr 2) and 0xFF
        val b4 = (199 shr 10) and 0x0F
        val payload = byteArrayOf(0x2F, b1.toByte(), b2.toByte(), b3.toByte(), b4.toByte())
        val bytes = "RIFF".toByteArray() + TestWebp.le32(4 + 8 + payload.size) +
            "WEBP".toByteArray() + "VP8L".toByteArray() + TestWebp.le32(payload.size) + payload
        assertEquals(WebpDimensions.Size(300, 200), WebpDimensions.parse(bytes))
    }

    @Test
    fun rejectsNonWebpAndTruncated() {
        assertNull(WebpDimensions.parse("plainly not a webp file at all".toByteArray()))
        assertNull(WebpDimensions.parse(byteArrayOf(0x52, 0x49, 0x46, 0x46)))
        assertNull(WebpDimensions.parse(ByteArray(0)))
    }
}
