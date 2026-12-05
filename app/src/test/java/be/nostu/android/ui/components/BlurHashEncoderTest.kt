package be.nostu.android.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/** Expected hashes come from the reference implementation (npm `blurhash@2` `encode(pixels, w, h, 4, 3)`). */
class BlurHashEncoderTest {
    private fun argb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun `solid red matches reference`() {
        val px = IntArray(16 * 16) { argb(255, 0, 0) }
        assertEquals("LKTI:j|cfQ|c|co1fQo1fQfQfQfQ", BlurHashDecoder.encode(px, 16, 16))
    }

    @Test
    fun `horizontal grey gradient matches reference`() {
        val w = 32; val h = 32
        val px = IntArray(w * h) { i -> val v = (i % w) * 255 / (w - 1); argb(v, v, v) }
        assertEquals("LEHetW00~qM{xuRjofayfQfQfQfQ", BlurHashDecoder.encode(px, w, h))
    }

    @Test
    fun `mixed colour pattern matches reference`() {
        val w = 32; val h = 32
        val px = IntArray(w * h) { i -> val x = i % w; val y = i / w; argb((x * 8) and 255, (y * 8) and 255, ((x + y) * 4) and 255) }
        assertEquals("LDH2cg2}|gO,ujRso2aMhZf*fQf*", BlurHashDecoder.encode(px, w, h))
    }
}
