package be.nostu.android.core.nostr

import be.nostu.android.core.nostr.Nip19.hexToBytes
import be.nostu.android.core.nostr.Nip19.toHexString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Pure Kotlin NIP-01 / BIP-340 Schnorr secp256k1 cryptography.
 * Zero native `.so` dependencies (100% Android 16 KB page-size safe across all ABIs).
 */
object NostrCrypto {
    private val secureRandom = SecureRandom()

    // secp256k1 curve parameters
    private val P = BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEFFFFFC2F", 16)
    private val N = BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEBAAEDCE6AF48A03BBFD25E8CD0364141", 16)
    private val GX = BigInteger("79BE667EF9DCBBAC55A06295CE870B07029BFCDB2DCE28D959F2815B16F81798", 16)
    private val GY = BigInteger("483ADA7726A3C4655DA4FBFC0E1108A8FD17B448A68554199C47D08FFB10D4B8", 16)
    private val G = Point(GX, GY)
    private val SQRT_EXP = P.add(BigInteger.ONE).shiftRight(2) // (P + 1) / 4 since P ≡ 3 (mod 4)
    private val THREE = BigInteger.valueOf(3)
    private val SEVEN = BigInteger.valueOf(7)

    private data class Point(val x: BigInteger, val y: BigInteger)

    fun generateKeyPair(): Pair<String, String> {
        val privBytes = ByteArray(32)
        var d: BigInteger
        do {
            secureRandom.nextBytes(privBytes)
            d = BigInteger(1, privBytes)
        } while (d <= BigInteger.ZERO || d >= N)
        val pubBytes = pointMul(G, d)!!.x.to32Bytes()
        return privBytes.toHexString() to pubBytes.toHexString()
    }

    fun derivePubkeyHex(privKeyHex: String): String {
        val d = BigInteger(1, hexToBytes(privKeyHex))
        require(d > BigInteger.ZERO && d < N) { "Invalid private key scalar" }
        return pointMul(G, d)!!.x.to32Bytes().toHexString()
    }

    /** Unhashed 32-byte x-coordinate of the ECDH shared point (NIP-04 / NIP-44). */
    fun ecdhSharedX(privKeyHex: String, pubKeyHex: String): ByteArray {
        val d = BigInteger(1, hexToBytes(privKeyHex))
        require(d > BigInteger.ZERO && d < N) { "Invalid private key scalar" }
        val pubBytes = hexToBytes(pubKeyHex)
        require(pubBytes.size == 32) { "Invalid public key" }
        val pub = liftX(BigInteger(1, pubBytes)) ?: error("Public key is not on secp256k1")
        return pointMul(pub, d)!!.x.to32Bytes()
    }

    fun computeEventId(event: UnsignedNostrEvent): String {
        val serialized = buildJsonArray {
            add(JsonPrimitive(0))
            add(JsonPrimitive(event.pubkey))
            add(JsonPrimitive(event.createdAt))
            add(JsonPrimitive(event.kind))
            add(JsonArray(event.tags.map { tag -> JsonArray(tag.map { JsonPrimitive(it) }) }))
            add(JsonPrimitive(event.content))
        }.toString()
        return sha256Hex(serialized.toByteArray(Charsets.UTF_8))
    }

    /** BIP-340 Schnorr signature over 32-byte event ID. */
    fun signEvent(unsigned: UnsignedNostrEvent, privKeyHex: String): NostrEvent {
        val idHex = computeEventId(unsigned)
        val msg = hexToBytes(idHex)
        val d0 = BigInteger(1, hexToBytes(privKeyHex))
        require(d0 > BigInteger.ZERO && d0 < N) { "Invalid private key" }

        val pPoint = pointMul(G, d0)!!
        val d = if (hasEvenY(pPoint)) d0 else N.subtract(d0)
        val px = pPoint.x.to32Bytes()

        val auxRand = ByteArray(32).also { secureRandom.nextBytes(it) }
        val t = xorBytes(d.to32Bytes(), taggedHash("BIP0340/aux", auxRand))
        val rand = taggedHash("BIP0340/nonce", t + px + msg)
        val k0 = BigInteger(1, rand).mod(N)
        require(k0 != BigInteger.ZERO) { "Invalid nonce" }

        val rPoint = pointMul(G, k0)!!
        val k = if (hasEvenY(rPoint)) k0 else N.subtract(k0)
        val rx = rPoint.x.to32Bytes()

        val e = BigInteger(1, taggedHash("BIP0340/challenge", rx + px + msg)).mod(N)
        val s = k.add(e.multiply(d)).mod(N)
        val sigBytes = rx + s.to32Bytes()

        return NostrEvent(
            id = idHex,
            pubkey = unsigned.pubkey,
            createdAt = unsigned.createdAt,
            kind = unsigned.kind,
            tags = unsigned.tags,
            content = unsigned.content,
            sig = sigBytes.toHexString()
        )
    }

    /** BIP-340 Schnorr verification. */
    fun verifyEvent(event: NostrEvent): Boolean = runCatching {
        val expectedId = computeEventId(
            UnsignedNostrEvent(
                pubkey = event.pubkey,
                createdAt = event.createdAt,
                kind = event.kind,
                tags = event.tags,
                content = event.content
            )
        )
        if (expectedId != event.id) return false

        val sigBytes = hexToBytes(event.sig)
        if (sigBytes.size != 64) return false
        val pubBytes = hexToBytes(event.pubkey)
        if (pubBytes.size != 32) return false
        val msgBytes = hexToBytes(event.id)

        val pPoint = liftX(BigInteger(1, pubBytes)) ?: return false
        val r = BigInteger(1, sigBytes.copyOfRange(0, 32))
        val s = BigInteger(1, sigBytes.copyOfRange(32, 64))
        if (r >= P || s >= N) return false

        val e = BigInteger(1, taggedHash("BIP0340/challenge", r.to32Bytes() + pubBytes + msgBytes)).mod(N)
        val sG = pointMul(G, s)
        val negE = N.subtract(e).mod(N)
        val eP = pointMul(pPoint, negE)
        val rPoint = pointAdd(sG, eP) ?: return false

        hasEvenY(rPoint) && rPoint.x == r
    }.getOrDefault(false)

    fun sha256Hex(bytes: ByteArray): String = sha256(bytes).toHexString()

    fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    private fun taggedHash(tag: String, msg: ByteArray): ByteArray {
        val tagHash = sha256(tag.toByteArray(Charsets.UTF_8))
        return sha256(tagHash + tagHash + msg)
    }

    private fun hasEvenY(p: Point): Boolean = !p.y.testBit(0)

    private fun liftX(x: BigInteger): Point? {
        if (x >= P) return null
        val c = x.modPow(THREE, P).add(SEVEN).mod(P)
        val y = c.modPow(SQRT_EXP, P)
        if (y.modPow(BigInteger.TWO, P) != c) return null
        val evenY = if (y.testBit(0)) P.subtract(y) else y
        return Point(x, evenY)
    }

    private fun pointAdd(p1: Point?, p2: Point?): Point? {
        if (p1 == null) return p2
        if (p2 == null) return p1
        if (p1.x == p2.x && p1.y != p2.y) return null
        val lam = if (p1 == p2) {
            p1.x.multiply(p1.x).multiply(THREE).multiply(p1.y.shiftLeft(1).modInverse(P)).mod(P)
        } else {
            p2.y.subtract(p1.y).multiply(p2.x.subtract(p1.x).mod(P).modInverse(P)).mod(P)
        }
        val x3 = lam.multiply(lam).subtract(p1.x).subtract(p2.x).mod(P)
        val y3 = lam.multiply(p1.x.subtract(x3)).subtract(p1.y).mod(P)
        return Point(x3, y3)
    }

    private fun pointMul(p: Point, scalar: BigInteger): Point? {
        var r: Point? = null
        var q: Point? = p
        var k = scalar
        while (k > BigInteger.ZERO) {
            if (k.testBit(0)) r = pointAdd(r, q)
            q = pointAdd(q, q)
            k = k.shiftRight(1)
        }
        return r
    }

    private fun BigInteger.to32Bytes(): ByteArray {
        val raw = toByteArray()
        return when {
            raw.size == 32 -> raw
            raw.size > 32 -> raw.copyOfRange(raw.size - 32, raw.size)
            else -> ByteArray(32).also { System.arraycopy(raw, 0, it, 32 - raw.size, raw.size) }
        }
    }

    private fun xorBytes(a: ByteArray, b: ByteArray): ByteArray =
        ByteArray(a.size) { i -> (a[i].toInt() xor b[i].toInt()).toByte() }
}
