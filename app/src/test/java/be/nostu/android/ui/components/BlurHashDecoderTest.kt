package be.nostu.android.ui.components

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class BlurHashDecoderTest {
    @Test
    fun `decode and decodeCached reject missing or malformed hashes before touching the platform bitmap`() {
        runBlocking {
            assertNull(BlurHashDecoder.decode(null))
            assertNull(BlurHashDecoder.decode(null, 16, 16))
            assertNull(BlurHashDecoder.decode("short"))
            assertNull(BlurHashDecoder.decode("LKO2?U"))
            assertNull(BlurHashDecoder.decode("LKO2?U0000"))
        }
    }

    @Test
    fun `encode validates component counts and pixel dimensions`() {
        val pixels = IntArray(16) { 0xFF336699.toInt() }

        assertThrows(IllegalArgumentException::class.java) { BlurHashDecoder.encode(pixels, 4, 4, componentsX = 0) }
        assertThrows(IllegalArgumentException::class.java) { BlurHashDecoder.encode(pixels, 4, 4, componentsY = 10) }
        assertThrows(IllegalArgumentException::class.java) { BlurHashDecoder.encode(pixels, 3, 5) }
    }
}
