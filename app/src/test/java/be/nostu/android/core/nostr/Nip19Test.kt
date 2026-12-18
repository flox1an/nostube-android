package be.nostu.android.core.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class Nip19Test {
    private val pubkey = "3bf0c63fcb93463407af97a5e5ee64fa883d107ef9e558472c4eb9aaaefa459d"
    private val eventId = "a".repeat(64)

    @Test
    fun `decodeToHex accepts nostr prefix case and rejects unsupported entities`() {
        val npub = Nip19.encodeNpub(pubkey)
        assertEquals("npub" to pubkey, Nip19.decodeToHex("nostr:$npub"))
        assertEquals("npub" to pubkey, Nip19.decodeToHex("  ${npub.uppercase()}  "))

        assertNull(Nip19.decodeToHex(""))
        assertNull(Nip19.decodeToHex("npub1invalid"))
        assertNull(Nip19.decodeToHex(Nip19.encodeNevent(eventId)))
    }

    @Test
    fun `decodeEntity returns null for corrupt or incomplete payloads`() {
        assertNull(Nip19.decodeEntity("not-bech32"))
        assertNull(Nip19.decodeEntity(Nip19.encodeNpub(pubkey).dropLast(1)))
        assertNull(Nip19.decodeEntity("npub1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq"))
        assertNull(Nip19.decodeNaddr(Nip19.encodeNpub(pubkey)))
        assertNull(Nip19.decodeNaddr("naddr1invalid"))

        val eventNaddr = Nip19.encodeNaddr(NostrKinds.VIDEO_HORIZONTAL, pubkey, "slug", listOf("wss://relay.nostu.be"))
        val entity = Nip19.decodeEntity(eventNaddr) as? NostrEntity.Address
        assertNotNull(entity)
        assertEquals(NostrKinds.VIDEO_HORIZONTAL, entity!!.kind)
        assertEquals(pubkey, entity.pubkey)
        assertEquals("slug", entity.identifier)
        assertEquals(listOf("wss://relay.nostu.be"), entity.relays)
    }

    @Test
    fun `nevent round trip carries author kind and relay hints`() {
        val nevent = Nip19.encodeNevent(eventId, pubkey, NostrKinds.VIDEO_VERTICAL, listOf("wss://relay.nostu.be"))
        val decoded = Nip19.decodeEntity("nostr:$nevent") as? NostrEntity.Event
        assertNotNull(decoded)
        assertEquals(eventId, decoded!!.eventId)
        assertEquals(pubkey, decoded.author)
        assertEquals(NostrKinds.VIDEO_VERTICAL, decoded.kind)
        assertEquals(listOf("wss://relay.nostu.be"), decoded.relays)

        val note = Nip19.decodeEntity(Nip19.encodeNote(eventId)) as? NostrEntity.Event
        assertNotNull(note)
        assertEquals(eventId, note!!.eventId)
        assertNull(note.author)
        assertNull(note.kind)
    }

    @Test
    fun `mentioned pubkeys are deduplicated and invalid mentions are ignored`() {
        val npub = Nip19.encodeNpub(pubkey)
        val text = "Hi nostr:$npub and NOSTR:${npub.uppercase()} plus nostr:${npub.dropLast(1)} and npub1invalid"
        assertEquals(listOf(pubkey), Nip19.extractMentionedPubkeys(text))
        assertTrue(Nip19.extractMentionedPubkeys("no mentions here").isEmpty())
    }

    @Test
    fun `short npub and hex conversion validate input`() {
        val npub = Nip19.encodeNpub(pubkey)
        assertEquals("${npub.take(10)}…${npub.takeLast(6)}", Nip19.shortNpub(pubkey))
        assertEquals("short", Nip19.shortNpub("short"))
        assertEquals("abcdef", Nip19.shortNpub("abcdef"))
        assertEquals("not-hex", Nip19.shortNpub("not-hex"))

        assertTrue(Nip19.hexToBytes("00ff10").contentEquals(byteArrayOf(0, -1, 16)))
        assertThrows(IllegalArgumentException::class.java) { Nip19.hexToBytes("abc") }

        val invalid = Nip19.encodeNpub(pubkey).replaceRange(0, 5, "NOPE!")
        assertNull(Nip19.bech32Decode(invalid))
        assertNull(Nip19.bech32Decode("no-separator"))
        assertNotNull(Nip19.bech32Decode(npub))
    }
}
