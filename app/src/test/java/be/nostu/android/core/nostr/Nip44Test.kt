package be.nostu.android.core.nostr

import be.nostu.android.core.nostr.Nip19.toHexString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Nip44Test {
    private fun hex(s: String) = Nip19.hexToBytes(s)

    private data class Vector(
        val sec1: String,
        val sec2: String,
        val conversationKey: String,
        val nonce: String,
        val plaintext: String,
        val payload: String
    )

    private val vectors = listOf(
        Vector(
            "0000000000000000000000000000000000000000000000000000000000000001",
            "0000000000000000000000000000000000000000000000000000000000000002",
            "c41c775356fd92eadc63ff5a0dc1da211b268cbea22316767095b2871ea1412d",
            "0000000000000000000000000000000000000000000000000000000000000001",
            "a",
            "AgAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAABee0G5VSK0/9YypIObAtDKfYEAjD35uVkHyB0F4DwrcNaCXlCWZKaArsGrY6M9wnuTMxWfp1RTN9Xga8no+kF5Vsb"
        ),
        Vector(
            "0000000000000000000000000000000000000000000000000000000000000002",
            "0000000000000000000000000000000000000000000000000000000000000001",
            "c41c775356fd92eadc63ff5a0dc1da211b268cbea22316767095b2871ea1412d",
            "f00000000000000000000000000000f00000000000000000000000000000000f",
            "🍕🫃",
            "AvAAAAAAAAAAAAAAAAAAAPAAAAAAAAAAAAAAAAAAAAAPSKSK6is9ngkX2+cSq85Th16oRTISAOfhStnixqZziKMDvB0QQzgFZdjLTPicCJaV8nDITO+QfaQ61+KbWQIOO2Yj"
        ),
        Vector(
            "5c0c523f52a5b6fad39ed2403092df8cebc36318b39383bca6c00808626fab3a",
            "4b22aa260e4acb7021e32f38a6cdf4b673c6a277755bfce287e370c924dc936d",
            "3e2b52a63be47d34fe0a80e34e73d436d6963bc8f39827f327057a9986c20a45",
            "b635236c42db20f021bb8d1cdff5ca75dd1a0cc72ea742ad750f33010b24f73b",
            "表ポあA鷗ŒéＢ逍Üßªąñ丂㐀𠀀",
            "ArY1I2xC2yDwIbuNHN/1ynXdGgzHLqdCrXUPMwELJPc7s7JqlCMJBAIIjfkpHReBPXeoMCyuClwgbT419jUWU1PwaNl4FEQYKCDKVJz+97Mp3K+Q2YGa77B6gpxB/lr1QgoqpDf7wDVrDmOqGoiPjWDqy8KzLueKDcm9BVP8xeTJIxs="
        )
    )

    @Test
    fun conversationKeyMatchesVectors() {
        for (v in vectors) {
            val key = Nip44.conversationKey(v.sec1, NostrCrypto.derivePubkeyHex(v.sec2))
            assertEquals(v.conversationKey, key.toHexString())
        }
    }

    @Test
    fun encryptAndDecryptMatchVectors() {
        for (v in vectors) {
            val key = hex(v.conversationKey)
            assertEquals(v.payload, Nip44.encrypt(v.plaintext, key, hex(v.nonce)))
            assertEquals(v.plaintext, Nip44.decrypt(v.payload, key))
        }
    }

    @Test
    fun nip04RoundTrips() {
        val a = NostrCrypto.generateKeyPair()
        val b = NostrCrypto.generateKeyPair()
        val content = Nip44.encryptNip04("hello ⚡", a.first, b.second)
        assertTrue(content.contains("?iv="))
        assertEquals("hello ⚡", Nip44.decryptNip04(content, b.first, a.second))
    }

    @Test
    fun parsesNwcConnection() {
        val pub = "a".repeat(64)
        val secret = "b".repeat(64)
        val parsed = NwcConnection.parse("nostr+walletconnect://$pub?relay=wss%3A%2F%2Frelay.example.com&secret=$secret")
        assertNotNull(parsed)
        assertEquals(pub, parsed!!.walletPubkey)
        assertEquals("wss://relay.example.com", parsed.relayUrl)
        assertEquals(secret, parsed.secret)
        assertNull(NwcConnection.parse("https://example.com"))
    }
}
