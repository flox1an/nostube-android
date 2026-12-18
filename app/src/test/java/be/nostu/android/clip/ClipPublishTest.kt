package be.nostu.android.clip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipPublishTest {
    @Test
    fun `parseTags splits whitespace and commas lowercases and deduplicates`() {
        assertEquals(
            listOf("nostr", "bitcoin", "clip"),
            ClipEvent.parseTags("#Nostr,  bitcoin\t#NOSTR\n#clip"),
        )
        assertTrue(ClipEvent.parseTags("  ,, \n ").isEmpty())
    }

    @Test
    fun `build omits optional imeta fields and emits bare warning and alt fallback`() {
        val video = UploadedVideo(
            url = "https://blossom.primal.net/video.mp4",
            sha256 = "0123456789abcdef",
            size = 42L,
            type = "video/mp4",
        )
        val event = ClipEvent.build(
            pubkey = "deadbeef",
            identifier = "id",
            fields = PublishFields(
                title = "  Title  ",
                description = "  ",
                tags = listOf("tag"),
                contentWarning = "  ",
                expiresIn = 0L,
            ),
            video = video,
            width = 640,
            height = 480,
            durationSeconds = 1.5,
            timestamp = 1000L,
        )

        assertEquals(34235, event.kind)
        assertEquals("", event.content)
        assertTrue(event.tags.contains(listOf("alt", "Title")))
        assertTrue(event.tags.contains(listOf("content-warning")))
        assertTrue(event.tags.none { it.firstOrNull() == "expiration" })
        val imeta = event.tags.first { it.firstOrNull() == "imeta" }
        assertEquals(
            listOf("imeta", "url https://blossom.primal.net/video.mp4", "m video/mp4", "x 0123456789abcdef", "size 42", "dim 640x480", "duration 1"),
            imeta,
        )
    }

    @Test
    fun `publish state rotates identifiers and clears retry data`() {
        val state = ClipPublishState()
        val firstIdentifier = state.identifier
        val upload = UploadedVideo("https://example.com/v.mp4", "abc", 1L, "video/mp4")
        state.fields = PublishFields(title = "Title")
        state.targets = listOf("wss://relay.example")
        state.upload = "wss://relay.example" to upload

        state.onNewResult()
        assertNotEquals(firstIdentifier, state.identifier)
        assertNull(state.upload)
        assertNull(state.published)
        assertEquals("Title", state.fields?.title)

        state.reset()
        assertNull(state.fields)
        assertNull(state.targets)
        assertNotEquals(firstIdentifier, state.identifier)
    }
}
