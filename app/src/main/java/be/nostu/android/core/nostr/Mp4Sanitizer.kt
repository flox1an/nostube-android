package be.nostu.android.core.nostr

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Removes metadata from MP4/MOV files before they leave the device, ported
 * from Mialuna's `media_sanitizer.dart` (ISO-BMFF box filtering). Metadata
 * boxes are renamed to `free` with zeroed payloads and the creation/
 * modification timestamps in `mvhd`/`tkhd`/`mdhd` are cleared, so every
 * offset stays valid and no recompression happens.
 *
 * Fail-closed like Mialuna: a file without `moov`+`mdat`, or one that still
 * shows metadata (or an ISO 6709 GPS string) afterwards, is rejected and the
 * original is never uploaded as a fallback.
 */
object Mp4Sanitizer {

    /** The container brand from bytes 4..8 ("ftyp" marker), empty when not ISO-BMFF. */
    fun detect(bytes: ByteArray): String =
        if (bytes.size >= 12 && ascii(bytes, 4, 4) == "ftyp") ascii(bytes, 8, 4) else ""

    /** Cleaned bytes, or null when [bytes] is not a valid MP4/MOV or cannot be cleaned. */
    fun sanitize(bytes: ByteArray): ByteArray? {
        if (detect(bytes).isEmpty()) return null
        val buf = ByteBuffer.wrap(bytes.copyOf()).order(ByteOrder.BIG_ENDIAN)
        var sawMoov = false
        var sawMdat = false
        val end = walk(buf, 0, bytes.size, strip = true) { type, _ ->
            if (type == "moov") sawMoov = true
            if (type == "mdat") sawMdat = true
        }
        if (!sawMoov || !sawMdat) return null
        val out = buf.array()
        // Vendor trailers after the last valid box are dropped.
        val trimmed = if (end < out.size) out.copyOf(end) else out
        return if (hasLeftovers(trimmed)) null else trimmed
    }

    /** True when metadata (or a GPS coordinate string) is still present. Never modifies [bytes]. */
    fun hasLeftovers(bytes: ByteArray): Boolean {
        if (detect(bytes).isEmpty()) return false
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        var found = false
        walk(buf, 0, bytes.size, strip = false) { type, start ->
            if (type in STRIP) {
                found = true
                return@walk
            }
            if (type == "moov") {
                val size = boxSizeAt(buf, start) ?: return@walk
                if (size <= (bytes.size - start).toLong()) {
                    val text = String(bytes, start, size.toInt(), Charsets.ISO_8859_1)
                    if (GPS.containsMatchIn(text)) found = true
                }
            }
        }
        return found
    }

    private val CONTAINERS = setOf("moov", "trak", "mdia")
    private val STRIP = setOf("udta", "meta", "uuid", "XMP_", "Xtra", "smta")
    private val GPS = Regex("[+-]\\d{2,3}\\.\\d{2,}[+-]\\d{2,3}\\.\\d{2,}")

    /**
     * Walks the box chain from [start] to [end] and reports every box (any depth) as
     * `(type, boxStart)`. With [strip] it neutralises metadata boxes in place; without it
     * the bytes are only read. Returns the offset where the valid chain ends.
     */
    private fun walk(
        buf: ByteBuffer,
        start: Int,
        end: Int,
        strip: Boolean,
        onBox: (type: String, boxStart: Int) -> Unit
    ): Int {
        val arr = buf.array()
        var i = start
        while (i + 8 <= end) {
            buf.position(i)
            var size = buf.int.toLong()
            val type = ascii(arr, i + 4, 4)
            var header = 8
            if (size == 1L) {
                if (i + 16 > end) return i
                buf.position(i + 8)
                size = buf.long
                header = 16
            } else if (size == 0L) {
                size = (end - i).toLong()
            }
            if (size < header || size > (end - i).toLong()) return i
            val boxEnd = i + size.toInt()
            onBox(type, i)
            when {
                !strip -> if (type in CONTAINERS) walk(buf, i + header, boxEnd, false, onBox)
                type in STRIP -> {
                    // Rename to `free` and zero the payload.
                    arr[i + 4] = 'f'.code.toByte()
                    arr[i + 5] = 'r'.code.toByte()
                    arr[i + 6] = 'e'.code.toByte()
                    arr[i + 7] = 'e'.code.toByte()
                    for (k in i + header until boxEnd) arr[k] = 0
                }
                type in CONTAINERS -> walk(buf, i + header, boxEnd, true, onBox)
                type == "mvhd" || type == "tkhd" || type == "mdhd" -> {
                    // Creation/modification timestamps (version 1: 8 bytes each, 0: 4).
                    if (i + header < boxEnd) {
                        val version = arr[i + header].toInt() and 0xFF
                        val span = if (version == 1) 16 else 8
                        for (k in 0 until span) {
                            val pos = i + header + 4 + k
                            if (pos < boxEnd) arr[pos] = 0
                        }
                    }
                }
            }
            i = boxEnd
        }
        return i
    }

    /** Size of the box at [pos] (64-bit when the 32-bit size is 1), null past the end. */
    private fun boxSizeAt(buf: ByteBuffer, pos: Int): Long? {
        if (pos + 8 > buf.limit()) return null
        buf.position(pos)
        var size = buf.int.toLong()
        if (size == 1L) {
            if (pos + 16 > buf.limit()) return null
            buf.position(pos + 8)
            size = buf.long
        }
        return size.takeIf { it > 0 }
    }

    private fun ascii(b: ByteArray, offset: Int, length: Int): String {
        if (offset + length > b.size) return ""
        return String(b, offset, length, Charsets.ISO_8859_1)
    }
}
