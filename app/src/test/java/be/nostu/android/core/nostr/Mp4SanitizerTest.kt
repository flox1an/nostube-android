package be.nostu.android.core.nostr

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Mp4SanitizerTest {

    private fun box(type: String, payload: ByteArray): ByteArray {
        val size = 8 + payload.size
        return ByteArray(size).also { out ->
            out[0] = (size shr 24).toByte()
            out[1] = (size shr 16).toByte()
            out[2] = (size shr 8).toByte()
            out[3] = size.toByte()
            System.arraycopy(type.toByteArray(Charsets.ISO_8859_1), 0, out, 4, 4)
            System.arraycopy(payload, 0, out, 8, payload.size)
        }
    }

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    /** version 0 + flags, creation 0x11223344, modification 0x55667788, timescale, duration. */
    private val mvhd = box("mvhd", bytes(
        0, 0, 0, 0,
        0x11, 0x22, 0x33, 0x44,
        0x55, 0x66, 0x77, 0x88,
        0, 0, 0x03, 0xE8,
        0, 0, 0, 10
    ))

    private val ftyp = box("ftyp", "isom".toByteArray(Charsets.ISO_8859_1) + bytes(0, 0, 2, 0))
    private val mdat = box("mdat", bytes(1, 2, 3, 4, 5, 6, 7, 8))

    private fun film(vararg moovChildren: ByteArray): ByteArray =
        ftyp + box("moov", moovChildren.fold(ByteArray(0)) { acc, child -> acc + child }) + mdat

    @Test
    fun `strips metadata boxes and timestamps without moving offsets`() {
        val udta = box("udta", "©xyz vendor note".toByteArray(Charsets.ISO_8859_1))
        val original = film(mvhd, udta)
        assertTrue(Mp4Sanitizer.hasLeftovers(original))

        val clean = Mp4Sanitizer.sanitize(original)!!
        assertEquals(original.size, clean.size)
        assertFalse(Mp4Sanitizer.hasLeftovers(clean))
        assertEquals("isom", Mp4Sanitizer.detect(clean))
        // mdat payload untouched, udta payload gone, mvhd timestamps zeroed.
        assertArrayEquals(mdat, clean.copyOfRange(clean.size - mdat.size, clean.size))
        assertFalse(String(clean, Charsets.ISO_8859_1).contains("vendor note"))
        val mvhdStart = 8 + ftyp.size + 8
        assertArrayEquals(bytes(0, 0, 0, 0, 0, 0, 0, 0), clean.copyOfRange(mvhdStart + 4, mvhdStart + 12))
        // The original is never touched.
        assertTrue(String(original, Charsets.ISO_8859_1).contains("vendor note"))
    }

    @Test
    fun `strips metadata nested in trak`() {
        val trak = box("trak", box("udta", "nested".toByteArray(Charsets.ISO_8859_1)))
        val clean = Mp4Sanitizer.sanitize(film(mvhd, trak))!!
        assertFalse(Mp4Sanitizer.hasLeftovers(clean))
        assertFalse(String(clean, Charsets.ISO_8859_1).contains("nested"))
    }

    @Test
    fun `rejects a file whose GPS coordinate cannot be removed`() {
        val free = box("free", "loc +52.5200+013.4050/".toByteArray(Charsets.ISO_8859_1))
        assertTrue(Mp4Sanitizer.hasLeftovers(film(mvhd, free)))
        assertNull(Mp4Sanitizer.sanitize(film(mvhd, free)))
    }

    @Test
    fun `rejects anything that is not a complete MP4`() {
        assertNull(Mp4Sanitizer.sanitize("not a video".toByteArray()))
        assertNull(Mp4Sanitizer.sanitize(ftyp + mdat))
        assertNull(Mp4Sanitizer.sanitize(ftyp + box("moov", mvhd)))
        assertEquals("", Mp4Sanitizer.detect("not a video".toByteArray()))
    }

    @Test
    fun `hasLeftovers does not modify its input`() {
        val original = film(mvhd, box("udta", "keep me".toByteArray(Charsets.ISO_8859_1)))
        val copy = original.copyOf()
        assertTrue(Mp4Sanitizer.hasLeftovers(original))
        assertArrayEquals(copy, original)
    }

    @Test
    fun `drops a vendor trailer after the last box`() {
        val clean = Mp4Sanitizer.sanitize(film(mvhd) + "trailer".toByteArray())!!
        assertEquals(film(mvhd).size, clean.size)
    }
}
