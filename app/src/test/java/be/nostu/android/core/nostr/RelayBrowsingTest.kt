package be.nostu.android.core.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RelayBrowsingTest {
    private val pubkey = "a".repeat(64)

    private fun relaySet(
        tags: List<List<String>> = listOf(listOf("d", "curated"), listOf("title", "Curated"), listOf("relay", "wss://relay.nostu.be/")),
        kind: Int = NostrKinds.RELAY_SET,
    ) = NostrEvent(
        id = "1".repeat(64),
        pubkey = pubkey,
        createdAt = 1_700_000_000L,
        kind = kind,
        tags = tags,
        content = "",
        sig = "2".repeat(128),
    )

    @Test
    fun `normalizes relay inputs and rejects unsafe or malformed urls`() {
        assertEquals("wss://relay.damus.io", RelayBrowsing.normalizeBrowseRelay(" relay.damus.io/ ").getOrThrow())
        assertEquals("ws://relay.example.com/path", RelayBrowsing.normalizeBrowseRelay("ws://relay.example.com/path").getOrThrow())
        assertEquals("wss://relay.example.com:8080", RelayBrowsing.normalizeBrowseRelay("wss://relay.example.com:8080/").getOrThrow())

        assertTrue(RelayBrowsing.normalizeBrowseRelay("").isFailure)
        assertTrue(RelayBrowsing.normalizeBrowseRelay("relay with spaces").isFailure)
        assertTrue(RelayBrowsing.normalizeBrowseRelay("https://example.com").isFailure)
        assertTrue(RelayBrowsing.normalizeBrowseRelay("wss://user:pass@relay.example.com").isFailure)
        assertTrue(RelayBrowsing.normalizeBrowseRelay("wss://relay.example.com/#fragment").isFailure)
        assertTrue(RelayBrowsing.normalizeBrowseRelay("wss://[::1").isFailure)
    }

    @Test
    fun `relay source derives a short host title and keeps the normalized relay`() {
        val source = RelayBrowsing.relaySource("relay.damus.io/").getOrThrow()
        assertEquals("relay.damus.io", source.title)
        assertEquals(listOf("wss://relay.damus.io"), source.relays)
        assertFalse(source.isRelaySet)

        assertEquals("relay.example.com/path", RelayBrowsing.shortRelayHost("ws://relay.example.com/path/"))
        assertTrue(RelayBrowsing.isNaddrInput("  nostr:naddr1abc  "))
        assertFalse(RelayBrowsing.isNaddrInput("npub1abc"))
    }

    @Test
    fun `relay set source normalizes relays and builds an address with seen relays`() {
        val event = relaySet(
            tags = listOf(
                listOf("d", "curated"),
                listOf("title", "Curated Video Relays"),
                listOf("relay", "wss://relay.nostu.be/"),
                listOf("relay", "relay.damus.io"),
                listOf("relay", "wss://relay.nostu.be"),
                listOf("relay", " "),
            ),
        )
        val source = RelayBrowsing.relaySetSource(event, seenRelays = listOf("wss://a.example", "wss://b.example", "wss://a.example")).getOrThrow()
        assertEquals("Curated Video Relays", source.title)
        assertEquals(listOf("wss://relay.nostu.be", "wss://relay.damus.io"), source.relays)
        assertTrue(source.isRelaySet)

        val pointer = RelayBrowsing.decodeRelaySet(source.address!!).getOrThrow()
        assertEquals(NostrKinds.RELAY_SET, pointer.kind)
        assertEquals(pubkey, pointer.pubkey)
        assertEquals("curated", pointer.identifier)
        assertEquals(listOf("wss://a.example", "wss://b.example"), pointer.relays)

        val fallbackTitle = RelayBrowsing.relaySetSource(
            relaySet(tags = listOf(listOf("d", "plain-set"), listOf("relay", "wss://relay.nostu.be")))
        ).getOrThrow()
        assertEquals("plain-set", fallbackTitle.title)
    }

    @Test
    fun `relay set rejects invalid kinds identifiers and relay lists`() {
        assertTrue(RelayBrowsing.relaySetSource(relaySet(kind = NostrKinds.TEXT_NOTE)).isFailure)
        assertTrue(RelayBrowsing.relaySetSource(relaySet(tags = listOf(listOf("relay", "wss://relay.nostu.be")))).isFailure)
        assertTrue(RelayBrowsing.relaySetSource(relaySet(tags = listOf(listOf("d", "empty")))).isFailure)
        assertTrue(
            RelayBrowsing.relaySetSource(relaySet(tags = listOf(listOf("d", "bad"), listOf("relay", "https://not-a-relay.example")))).isFailure,
        )
        val tooMany = listOf(listOf("d", "huge")) + (1..13).map { listOf("relay", "wss://r$it.example.com") }
        assertTrue(RelayBrowsing.relaySetSource(relaySet(tags = tooMany)).isFailure)
    }

    @Test
    fun `decode relay set requires a relay set naddr`() {
        val eventNaddr = Nip19.encodeNevent("b".repeat(64), kind = NostrKinds.VIDEO_HORIZONTAL)
        assertTrue(RelayBrowsing.decodeRelaySet(eventNaddr).isFailure)
        assertTrue(RelayBrowsing.decodeRelaySet("not-an-naddr").isFailure)

        val naddr = Nip19.encodeNaddr(NostrKinds.RELAY_SET, pubkey, "set")
        assertNotNull(RelayBrowsing.decodeRelaySet(naddr).getOrNull())
    }

    @Test
    fun `source keys use relay set coordinates or sorted direct relays`() {
        val address = Nip19.encodeNaddr(NostrKinds.RELAY_SET, pubkey, "set")
        val relaySetSource = BrowseSource("Set", listOf("wss://relay.example"), address = address)
        assertEquals("30002:$pubkey:set", RelayBrowsing.sourceKey(relaySetSource))

        val direct = BrowseSource("Direct", listOf("wss://b.example/", "wss://a.example/"), address = null)
        assertEquals("wss://a.example|wss://b.example", RelayBrowsing.sourceKey(direct))
        assertTrue(direct.isRelaySet)
        assertFalse(BrowseSource("One", listOf("wss://a.example")).isRelaySet)
    }
}
