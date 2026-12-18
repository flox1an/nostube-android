package be.nostu.android.core.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NostrModelsTest {
    private val pubkey = "a".repeat(64)
    private val eventId = "b".repeat(64)

    private fun video(
        kind: Int = NostrKinds.VIDEO_HORIZONTAL,
        dTag: String? = "slug",
        relayUrl: String? = "wss://relay.nostu.be",
        variants: List<VideoVariant> = listOf(VideoVariant(url = "https://example.com/v.mp4", sha256 = "c".repeat(64))),
    ) = VideoItem(
        id = eventId,
        kind = kind,
        dTag = dTag,
        pubkey = pubkey,
        title = "Title",
        description = "Description",
        thumbnailUrl = null,
        blurhash = null,
        durationSeconds = 10,
        publishedAt = 1,
        createdAt = 1,
        hashtags = emptyList(),
        variants = variants,
        subtitles = emptyList(),
        chapters = emptyList(),
        contentWarning = null,
        isShort = kind == NostrKinds.VIDEO_VERTICAL,
        relayUrl = relayUrl,
    )

    @Test
    fun `video media helpers deduplicate urls and pick the first hash`() {
        val item = video(
            variants = listOf(
                VideoVariant(url = "https://example.com/a.mp4", fallbackUrls = listOf("https://mirror.example.com/a.mp4")),
                VideoVariant(url = "https://example.com/b.mp4", sha256 = "d".repeat(64), fallbackUrls = listOf("https://mirror.example.com/a.mp4")),
            ),
        )

        assertEquals("https://example.com/a.mp4", item.primaryUrl)
        assertEquals("d".repeat(64), item.sha256)
        assertEquals(
            listOf(
                "https://example.com/a.mp4",
                "https://mirror.example.com/a.mp4",
                "https://example.com/b.mp4",
            ),
            item.allPlaybackUrls,
        )
        assertTrue(video(variants = emptyList()).allPlaybackUrls.isEmpty())
        assertNull(video(variants = emptyList()).primaryUrl)
        assertNull(video(variants = emptyList()).sha256)
    }

    @Test
    fun `naddrOrNevent uses addressable coordinates only for current video kinds`() {
        val addressable = video(kind = NostrKinds.VIDEO_HORIZONTAL, dTag = "slug")
        val address = Nip19.decodeEntity(addressable.naddrOrNevent) as NostrEntity.Address
        assertEquals(NostrKinds.VIDEO_HORIZONTAL, address.kind)
        assertEquals(pubkey, address.pubkey)
        assertEquals("slug", address.identifier)
        assertEquals(listOf("wss://relay.nostu.be"), address.relays)

        val vertical = video(kind = NostrKinds.VIDEO_VERTICAL, dTag = "slug")
        assertTrue(Nip19.decodeEntity(vertical.naddrOrNevent) is NostrEntity.Address)

        val legacy = video(kind = NostrKinds.VIDEO_HORIZONTAL_LEGACY, dTag = "slug")
        assertTrue(Nip19.decodeEntity(legacy.naddrOrNevent) is NostrEntity.Event)

        val noSlug = video(dTag = null)
        assertTrue(Nip19.decodeEntity(noSlug.naddrOrNevent) is NostrEntity.Event)
    }

    @Test
    fun `profile best name prefers display name then name then short npub`() {
        val expectedShort = Nip19.shortNpub(pubkey)
        assertEquals(expectedShort, ProfileMetadata(pubkey = pubkey).bestName)
        assertEquals("Name", ProfileMetadata(pubkey = pubkey, name = "Name").bestName)
        assertEquals("Display", ProfileMetadata(pubkey = pubkey, name = "Name", displayName = "Display").bestName)
        assertEquals("Name", ProfileMetadata(pubkey = pubkey, name = "Name", displayName = "  ").bestName)
        assertEquals(expectedShort, ProfileMetadata(pubkey = pubkey, name = " ").bestName)
    }

    @Test
    fun `event tag helpers require values and expose d tag coordinate`() {
        val event = NostrEvent(
            id = eventId,
            pubkey = pubkey,
            createdAt = 1,
            kind = NostrKinds.VIDEO_HORIZONTAL,
            tags = listOf(
                listOf("d", "my-video"),
                listOf("t", "one"),
                listOf("t", "two"),
                listOf("t"),
                listOf("d"),
            ),
            content = "",
            sig = "s".repeat(128),
        )

        assertEquals("my-video", event.firstTagValue("d"))
        assertEquals("my-video", event.dTag)
        assertEquals("34235:$pubkey:my-video", event.addressableCoordinate)
        assertEquals(listOf("one", "two"), event.allTagValues("t"))
        assertNull(event.firstTagValue("missing"))
        assertNull(NostrEvent(eventId, pubkey, 1, 1, emptyList(), "", "s").dTag)
        assertNull(NostrEvent(eventId, pubkey, 1, 1, emptyList(), "", "s").addressableCoordinate)
        assertEquals("EN", VideoSubtitle(language = "en", url = "https://example.com").label)
    }
}
