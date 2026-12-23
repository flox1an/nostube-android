package be.nostu.android.core.nostr

import be.nostu.android.core.nostr.Nip19.hexToBytes
import be.nostu.android.core.nostr.Nip19.toHexString
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * NIP-44 v2 encrypted payloads (secp256k1 ECDH, HKDF, padding, ChaCha20, HMAC-SHA256, base64),
 * plus the legacy NIP-04 AES-CBC format that old NWC wallets still use.
 */
object Nip44 {
    private val random = SecureRandom()
    private val salt = "nip44-v2".toByteArray(Charsets.UTF_8)

    fun conversationKey(privKeyHex: String, pubKeyHex: String): ByteArray {
        val sharedX = NostrCrypto.ecdhSharedX(privKeyHex, pubKeyHex)
        return hkdfExtract(salt, sharedX)
    }

    fun encrypt(plaintext: String, conversationKey: ByteArray, nonce: ByteArray = randomNonce()): String {
        require(nonce.size == 32) { "NIP-44 nonce must be 32 bytes" }
        val (chachaKey, chachaNonce, hmacKey) = messageKeys(conversationKey, nonce)
        val padded = pad(plaintext)
        val ciphertext = chacha20(chachaKey, chachaNonce, padded)
        val mac = hmacSha256(hmacKey, nonce + ciphertext)
        val payload = byteArrayOf(0x02) + nonce + ciphertext + mac
        return Base64.getEncoder().encodeToString(payload)
    }

    fun decrypt(payload: String, conversationKey: ByteArray): String {
        require(payload.isNotEmpty() && payload[0] != '#') { "Unsupported NIP-44 payload version" }
        require(payload.length >= 132) { "Invalid NIP-44 payload size" }
        val data = Base64.getDecoder().decode(payload)
        require(data.size >= 99) { "Invalid NIP-44 payload size" }
        require(data[0].toInt() == 0x02) { "Unsupported NIP-44 version ${data[0]}" }
        val nonce = data.copyOfRange(1, 33)
        val ciphertext = data.copyOfRange(33, data.size - 32)
        val mac = data.copyOfRange(data.size - 32, data.size)
        val (chachaKey, chachaNonce, hmacKey) = messageKeys(conversationKey, nonce)
        val expected = hmacSha256(hmacKey, nonce + ciphertext)
        require(MessageDigest.isEqual(mac, expected)) { "NIP-44 MAC mismatch" }
        return unpad(chacha20(chachaKey, chachaNonce, ciphertext))
    }

    /** Legacy NIP-04: AES-256-CBC with the unhashed ECDH x-coordinate as key. */
    fun encryptNip04(plaintext: String, privKeyHex: String, pubKeyHex: String): String {
        val key = NostrCrypto.ecdhSharedX(privKeyHex, pubKeyHex)
        val iv = ByteArray(16).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(encrypted) + "?iv=" + Base64.getEncoder().encodeToString(iv)
    }

    fun decryptNip04(content: String, privKeyHex: String, pubKeyHex: String): String {
        val parts = content.split("?iv=", limit = 2)
        require(parts.size == 2) { "Invalid NIP-04 payload" }
        val key = NostrCrypto.ecdhSharedX(privKeyHex, pubKeyHex)
        val iv = Base64.getDecoder().decode(parts[1])
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return String(cipher.doFinal(Base64.getDecoder().decode(parts[0])), Charsets.UTF_8)
    }

    private fun randomNonce(): ByteArray = ByteArray(32).also { random.nextBytes(it) }

    private fun messageKeys(conversationKey: ByteArray, nonce: ByteArray): Triple<ByteArray, ByteArray, ByteArray> {
        require(conversationKey.size == 32) { "NIP-44 conversation key must be 32 bytes" }
        require(nonce.size == 32) { "NIP-44 nonce must be 32 bytes" }
        val okm = hkdfExpand(conversationKey, nonce, 76)
        return Triple(
            okm.copyOfRange(0, 32),
            okm.copyOfRange(32, 44),
            okm.copyOfRange(44, 76)
        )
    }

    private fun pad(plaintext: String): ByteArray {
        val unpadded = plaintext.toByteArray(Charsets.UTF_8)
        require(unpadded.isNotEmpty()) { "NIP-44 plaintext must not be empty" }
        val prefix = if (unpadded.size >= 65536) {
            ByteArray(6).also {
                it[2] = (unpadded.size ushr 24).toByte()
                it[3] = (unpadded.size ushr 16).toByte()
                it[4] = (unpadded.size ushr 8).toByte()
                it[5] = unpadded.size.toByte()
            }
        } else {
            byteArrayOf((unpadded.size ushr 8).toByte(), unpadded.size.toByte())
        }
        val paddedLen = calcPaddedLen(unpadded.size)
        return prefix + unpadded + ByteArray(paddedLen - unpadded.size)
    }

    private fun unpad(padded: ByteArray): String {
        require(padded.size >= 2) { "Invalid NIP-44 padding" }
        val firstTwo = ((padded[0].toInt() and 0xff) shl 8) or (padded[1].toInt() and 0xff)
        val (length, prefixLen) = if (firstTwo == 0) {
            require(padded.size >= 6) { "Invalid NIP-44 padding" }
            val len = ((padded[2].toInt() and 0xff) shl 24) or ((padded[3].toInt() and 0xff) shl 16) or
                ((padded[4].toInt() and 0xff) shl 8) or (padded[5].toInt() and 0xff)
            require(len >= 65536) { "Invalid NIP-44 padding" }
            len to 6
        } else {
            firstTwo to 2
        }
        require(length > 0 && prefixLen + length <= padded.size) { "Invalid NIP-44 padding" }
        require(padded.size == prefixLen + calcPaddedLen(length)) { "Invalid NIP-44 padding" }
        return String(padded, prefixLen, length, Charsets.UTF_8)
    }

    internal fun calcPaddedLen(unpaddedLen: Int): Int {
        if (unpaddedLen <= 32) return 32
        var nextPower = 1
        while (nextPower <= unpaddedLen - 1) nextPower = nextPower shl 1
        val chunk = if (nextPower <= 256) 32 else nextPower / 8
        return chunk * ((unpaddedLen - 1) / chunk + 1)
    }

    private fun hkdfExtract(salt: ByteArray, ikm: ByteArray): ByteArray =
        hmacSha256(salt, ikm)

    private fun hkdfExpand(prk: ByteArray, info: ByteArray, length: Int): ByteArray {
        val out = ByteArray(length)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            t = hmacSha256(prk, t + info + byteArrayOf(counter.toByte()))
            val take = minOf(t.size, length - offset)
            System.arraycopy(t, 0, out, offset, take)
            offset += take
            counter++
        }
        return out
    }

    private fun hmacSha256(key: ByteArray, message: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(message)
    }

    /** RFC 8439 ChaCha20, 32-bit block counter starting at 0. */
    private fun chacha20(key: ByteArray, nonce: ByteArray, data: ByteArray): ByteArray {
        require(key.size == 32 && nonce.size == 12) { "Invalid ChaCha20 key/nonce" }
        val state = IntArray(16)
        state[0] = 0x61707865
        state[1] = 0x3320646e
        state[2] = 0x79622d32
        state[3] = 0x6b206574
        for (i in 0 until 8) state[4 + i] = leInt(key, i * 4)
        state[12] = 0
        for (i in 0 until 3) state[13 + i] = leInt(nonce, i * 4)

        val out = ByteArray(data.size)
        val block = ByteArray(64)
        var counter = 0
        while (counter * 64 < data.size) {
            state[12] = counter
            val working = state.copyOf()
            for (round in 0 until 10) {
                quarterRound(working, 0, 4, 8, 12)
                quarterRound(working, 1, 5, 9, 13)
                quarterRound(working, 2, 6, 10, 14)
                quarterRound(working, 3, 7, 11, 15)
                quarterRound(working, 0, 5, 10, 15)
                quarterRound(working, 1, 6, 11, 12)
                quarterRound(working, 2, 7, 8, 13)
                quarterRound(working, 3, 4, 9, 14)
            }
            for (i in 0 until 16) putLeInt(block, i * 4, working[i] + state[i])
            val blockStart = counter * 64
            val take = minOf(64, data.size - blockStart)
            for (i in 0 until take) out[blockStart + i] = (data[blockStart + i].toInt() xor block[i].toInt()).toByte()
            counter++
        }
        return out
    }

    private fun quarterRound(s: IntArray, a: Int, b: Int, c: Int, d: Int) {
        s[a] += s[b]; s[d] = Integer.rotateLeft(s[d] xor s[a], 16)
        s[c] += s[d]; s[b] = Integer.rotateLeft(s[b] xor s[c], 12)
        s[a] += s[b]; s[d] = Integer.rotateLeft(s[d] xor s[a], 8)
        s[c] += s[d]; s[b] = Integer.rotateLeft(s[b] xor s[c], 7)
    }

    private fun leInt(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or
            ((bytes[offset + 1].toInt() and 0xff) shl 8) or
            ((bytes[offset + 2].toInt() and 0xff) shl 16) or
            ((bytes[offset + 3].toInt() and 0xff) shl 24)

    private fun putLeInt(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = value.toByte()
        bytes[offset + 1] = (value ushr 8).toByte()
        bytes[offset + 2] = (value ushr 16).toByte()
        bytes[offset + 3] = (value ushr 24).toByte()
    }
}
