package be.nostu.android.core.nostr

import java.io.ByteArrayOutputStream

data class NaddrPointer(
    val kind: Int,
    val pubkey: String,
    val identifier: String,
    val relays: List<String> = emptyList()
)

sealed interface NostrEntity {
    val rawBech32: String

    data class Profile(
        override val rawBech32: String,
        val pubkey: String,
        val relays: List<String> = emptyList()
    ) : NostrEntity

    data class Event(
        override val rawBech32: String,
        val eventId: String,
        val author: String? = null,
        val kind: Int? = null,
        val relays: List<String> = emptyList()
    ) : NostrEntity

    data class Address(
        override val rawBech32: String,
        val kind: Int,
        val pubkey: String,
        val identifier: String,
        val relays: List<String> = emptyList()
    ) : NostrEntity
}

/**
 * Pure Kotlin NIP-19 Bech32 encoder/decoder for npub, nsec, note, nevent, naddr, nprofile.
 */
object Nip19 {
    private const val CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
    private val GENERATOR = intArrayOf(0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3)

    fun encodeNpub(hexPubkey: String): String =
        bech32Encode("npub", hexToBytes(hexPubkey))

    fun encodeNsec(hexPrivkey: String): String =
        bech32Encode("nsec", hexToBytes(hexPrivkey))

    fun encodeNote(hexEventId: String): String =
        bech32Encode("note", hexToBytes(hexEventId))

    fun encodeNevent(
        eventIdHex: String,
        authorHex: String? = null,
        kind: Int? = null,
        relays: List<String> = emptyList()
    ): String {
        val out = ByteArrayOutputStream()
        writeTlv(out, 0, hexToBytes(eventIdHex))
        relays.forEach { writeTlv(out, 1, it.toByteArray(Charsets.UTF_8)) }
        authorHex?.let { writeTlv(out, 2, hexToBytes(it)) }
        kind?.let { writeTlv(out, 3, intToBigEndianBytes(it)) }
        return bech32Encode("nevent", out.toByteArray())
    }

    fun encodeNaddr(
        kind: Int,
        pubkeyHex: String,
        identifier: String,
        relays: List<String> = emptyList()
    ): String {
        val out = ByteArrayOutputStream()
        writeTlv(out, 0, identifier.toByteArray(Charsets.UTF_8))
        relays.forEach { writeTlv(out, 1, it.toByteArray(Charsets.UTF_8)) }
        writeTlv(out, 2, hexToBytes(pubkeyHex))
        writeTlv(out, 3, intToBigEndianBytes(kind))
        return bech32Encode("naddr", out.toByteArray())
    }

    fun decodeToHex(bech32: String): Pair<String, String>? {
        val clean = bech32.trim().removePrefix("nostr:")
        val decoded = bech32Decode(clean) ?: return null
        val (hrp, bytes) = decoded
        return when (hrp) {
            "npub", "nsec", "note" -> hrp to bytes.toHexString()
            else -> null
        }
    }

    fun decodeNaddr(bech32: String): NaddrPointer? {
        val clean = bech32.trim().replace(Regex("^nostr:", RegexOption.IGNORE_CASE), "")
        val decoded = bech32Decode(clean) ?: return null
        val (hrp, bytes) = decoded
        if (hrp != "naddr") return null

        var identifier: String? = null
        var pubkey: String? = null
        var kind: Int? = null
        val relays = mutableListOf<String>()

        var idx = 0
        while (idx + 2 <= bytes.size) {
            val type = bytes[idx].toInt() and 0xFF
            val len = bytes[idx + 1].toInt() and 0xFF
            idx += 2
            if (idx + len > bytes.size) return null
            val value = bytes.copyOfRange(idx, idx + len)
            idx += len
            when (type) {
                0 -> identifier = value.toString(Charsets.UTF_8)
                1 -> relays.add(value.toString(Charsets.UTF_8))
                2 -> if (value.size == 32) pubkey = value.toHexString()
                3 -> if (value.size == 4) {
                    kind = ((value[0].toInt() and 0xFF) shl 24) or
                        ((value[1].toInt() and 0xFF) shl 16) or
                        ((value[2].toInt() and 0xFF) shl 8) or
                        (value[3].toInt() and 0xFF)
                }
            }
        }
        if (identifier == null || pubkey == null || kind == null) return null
        return NaddrPointer(
            kind = kind,
            pubkey = pubkey,
            identifier = identifier,
            relays = relays
        )
    }

    /**
     * Decodes any NIP-19 entity (`npub`, `nprofile`, `note`, `nevent`, `naddr`), with or without `nostr:` prefix.
     */
    fun decodeEntity(input: String): NostrEntity? {
        val clean = input.trim().replace(Regex("^nostr:", RegexOption.IGNORE_CASE), "")
        val decoded = bech32Decode(clean) ?: return null
        val (hrp, bytes) = decoded
        return when (hrp) {
            "npub" -> if (bytes.size == 32) NostrEntity.Profile(clean, bytes.toHexString()) else null
            "note" -> if (bytes.size == 32) NostrEntity.Event(clean, bytes.toHexString()) else null
            "nprofile" -> {
                var pubkey: String? = null
                val relays = mutableListOf<String>()
                var idx = 0
                while (idx + 2 <= bytes.size) {
                    val type = bytes[idx].toInt() and 0xFF
                    val len = bytes[idx + 1].toInt() and 0xFF
                    idx += 2
                    if (idx + len > bytes.size) return null
                    val value = bytes.copyOfRange(idx, idx + len)
                    idx += len
                    when (type) {
                        0 -> if (value.size == 32) pubkey = value.toHexString()
                        1 -> relays.add(value.toString(Charsets.UTF_8))
                    }
                }
                pubkey?.let { NostrEntity.Profile(clean, it, relays) }
            }
            "nevent" -> {
                var eventId: String? = null
                var author: String? = null
                var kind: Int? = null
                val relays = mutableListOf<String>()
                var idx = 0
                while (idx + 2 <= bytes.size) {
                    val type = bytes[idx].toInt() and 0xFF
                    val len = bytes[idx + 1].toInt() and 0xFF
                    idx += 2
                    if (idx + len > bytes.size) return null
                    val value = bytes.copyOfRange(idx, idx + len)
                    idx += len
                    when (type) {
                        0 -> if (value.size == 32) eventId = value.toHexString()
                        1 -> relays.add(value.toString(Charsets.UTF_8))
                        2 -> if (value.size == 32) author = value.toHexString()
                        3 -> if (value.size == 4) {
                            kind = ((value[0].toInt() and 0xFF) shl 24) or
                                ((value[1].toInt() and 0xFF) shl 16) or
                                ((value[2].toInt() and 0xFF) shl 8) or
                                (value[3].toInt() and 0xFF)
                        }
                    }
                }
                eventId?.let { NostrEntity.Event(clean, it, author, kind, relays) }
            }
            "naddr" -> decodeNaddr(clean)?.let {
                NostrEntity.Address(clean, it.kind, it.pubkey, it.identifier, it.relays)
            }
            else -> null
        }
    }

    private val NOSTR_MENTION_REGEX = Regex("nostr:(npub1|nprofile1)[a-z0-9]{20,}", RegexOption.IGNORE_CASE)

    /** Extracts all hex pubkeys referenced via `nostr:npub1…` or `nostr:nprofile1…` in a text string. */
    fun extractMentionedPubkeys(text: String): List<String> =
        NOSTR_MENTION_REGEX.findAll(text)
            .mapNotNull { (decodeEntity(it.value) as? NostrEntity.Profile)?.pubkey }
            .distinct()
            .toList()

    fun shortNpub(hexPubkey: String): String {
        if (hexPubkey.length != 64) return hexPubkey.take(12)
        return runCatching {
            val npub = encodeNpub(hexPubkey)
            "${npub.take(10)}…${npub.takeLast(6)}"
        }.getOrDefault(hexPubkey.take(12))
    }

    private fun writeTlv(out: ByteArrayOutputStream, type: Int, value: ByteArray) {
        out.write(type)
        out.write(value.size)
        out.write(value)
    }

    private fun intToBigEndianBytes(v: Int): ByteArray = byteArrayOf(
        ((v ushr 24) and 0xFF).toByte(),
        ((v ushr 16) and 0xFF).toByte(),
        ((v ushr 8) and 0xFF).toByte(),
        (v and 0xFF).toByte()
    )

    private fun bech32Encode(hrp: String, data: ByteArray): String {
        val fiveBit = convertBits(data, 8, 5, true)
        val checksum = createChecksum(hrp, fiveBit)
        val combined = fiveBit + checksum
        return buildString(hrp.length + 1 + combined.size) {
            append(hrp)
            append('1')
            for (b in combined) append(CHARSET[b.toInt()])
        }
    }

    fun bech32Decode(str: String): Pair<String, ByteArray>? {
        val lower = str.lowercase()
        val pos = lower.lastIndexOf('1')
        if (pos < 1 || pos + 7 > lower.length) return null
        val hrp = lower.substring(0, pos)
        val dataPart = lower.substring(pos + 1)
        val values = ByteArray(dataPart.length) { i ->
            val idx = CHARSET.indexOf(dataPart[i])
            if (idx < 0) return null
            idx.toByte()
        }
        if (!verifyChecksum(hrp, values)) return null
        val payload5 = values.copyOfRange(0, values.size - 6)
        val bytes = convertBits(payload5, 5, 8, false)
        return hrp to bytes
    }

    private fun polymod(values: IntArray): Int {
        var chk = 1
        for (v in values) {
            val top = chk ushr 25
            chk = ((chk and 0x1ffffff) shl 5) xor v
            for (i in 0..4) {
                if (((top ushr i) and 1) != 0) chk = chk xor GENERATOR[i]
            }
        }
        return chk
    }

    private fun hrpExpand(hrp: String): IntArray {
        val ret = IntArray(hrp.length * 2 + 1)
        for (i in hrp.indices) ret[i] = hrp[i].code ushr 5
        ret[hrp.length] = 0
        for (i in hrp.indices) ret[hrp.length + 1 + i] = hrp[i].code and 31
        return ret
    }

    private fun verifyChecksum(hrp: String, data: ByteArray): Boolean {
        val expanded = hrpExpand(hrp)
        val combined = IntArray(expanded.size + data.size)
        expanded.copyInto(combined)
        for (i in data.indices) combined[expanded.size + i] = data[i].toInt() and 0xFF
        return polymod(combined) == 1
    }

    private fun createChecksum(hrp: String, data: ByteArray): ByteArray {
        val expanded = hrpExpand(hrp)
        val values = IntArray(expanded.size + data.size + 6)
        expanded.copyInto(values)
        for (i in data.indices) values[expanded.size + i] = data[i].toInt() and 0xFF
        val mod = polymod(values) xor 1
        return ByteArray(6) { i -> ((mod ushr (5 * (5 - i))) and 31).toByte() }
    }

    private fun convertBits(data: ByteArray, fromBits: Int, toBits: Int, pad: Boolean): ByteArray {
        var acc = 0
        var bits = 0
        val out = ByteArrayOutputStream()
        val maxv = (1 shl toBits) - 1
        for (b in data) {
            acc = (acc shl fromBits) or (b.toInt() and 0xFF)
            bits += fromBits
            while (bits >= toBits) {
                bits -= toBits
                out.write((acc ushr bits) and maxv)
            }
        }
        if (pad && bits > 0) {
            out.write((acc shl (toBits - bits)) and maxv)
        }
        return out.toByteArray()
    }

    fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim()
        require(clean.length % 2 == 0) { "Invalid hex length" }
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    fun ByteArray.toHexString(): String = joinToString("") { "%02x".format(it) }
}
