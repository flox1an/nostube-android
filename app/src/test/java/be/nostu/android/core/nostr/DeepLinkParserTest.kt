package be.nostu.android.core.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepLinkParserTest {
    private val pubkey = "a".repeat(64)
    private val eventId = "b".repeat(64)

    @Test
    fun parsesNostrUriSchemesForProfilesVideosAndLiveStreams() {
        val npub = Nip19.encodeNpub(pubkey)
        val profileTarget = DeepLinkParser.parse("nostr:$npub")
        assertEquals(DeepLinkTarget.Profile(pubkey), profileTarget)

        val liveNaddr = Nip19.encodeNaddr(NostrKinds.LIVE_EVENT, pubkey, "live-room", listOf("wss://relay.example.com"))
        val liveTarget = DeepLinkParser.parse("nostr:$liveNaddr")
        assertTrue(liveTarget is DeepLinkTarget.Content)
        val address = (liveTarget as DeepLinkTarget.Content).entity as NostrEntity.Address
        assertEquals(NostrKinds.LIVE_EVENT, address.kind)
        assertEquals(pubkey, address.pubkey)
        assertEquals("live-room", address.identifier)

        val nevent = Nip19.encodeNevent(eventId, pubkey, NostrKinds.VIDEO_HORIZONTAL, emptyList())
        val eventTarget = DeepLinkParser.parse("nostr:$nevent")
        assertTrue(eventTarget is DeepLinkTarget.Content)
        assertEquals(eventId, ((eventTarget as DeepLinkTarget.Content).entity as NostrEntity.Event).eventId)
    }

    @Test
    fun parsesNostubeIntentUrlsAndRejectsOtherHosts() {
        val videoNaddr = Nip19.encodeNaddr(NostrKinds.VIDEO_HORIZONTAL, pubkey, "clip-1", emptyList())
        val target = DeepLinkParser.parse("https://nostu.be/v/$videoNaddr")
        assertTrue(target is DeepLinkTarget.Content)
        val address = (target as DeepLinkTarget.Content).entity as NostrEntity.Address
        assertEquals("clip-1", address.identifier)

        assertNull(DeepLinkParser.parse("https://evil.example/v/$videoNaddr"))
        assertNull(DeepLinkParser.parse("https://nostu.be/about"))
        assertNull(DeepLinkParser.parse("nostr:invalid123"))
        assertNull(DeepLinkParser.parse(null))
    }
}
