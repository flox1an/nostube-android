package be.nostu.android.core.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class Nip71ParserTest {
    private val hash = "a".repeat(64)

    private fun event(
        kind: Int = NostrKinds.VIDEO_HORIZONTAL,
        tags: List<List<String>> = emptyList(),
        content: String = "",
        pubkey: String = "b".repeat(64),
    ) = NostrEvent(
        id = "c".repeat(64),
        pubkey = pubkey,
        createdAt = 1_700_000_000L,
        kind = kind,
        tags = tags,
        content = content,
        sig = "d".repeat(128),
    )

    @Test
    fun `direct url fallback builds hls and direct variants with derived title`() {
        val event = event(
            tags = listOf(
                listOf("url", "https://example.com/live.m3u8?token=1"),
                listOf("m", "video/mp4"),
                listOf("x", hash),
                listOf("fallback", "https://fallback.example.com/video.mp4"),
                listOf("fallback", "http://127.0.0.1/secret.mp4"),
            ),
            content = "  My video https://example.com/watch  ",
        )

        val video = Nip71Parser.parseVideoEvent(event)
        assertNotNull(video)
        assertEquals(1, video!!.variants.size)
        assertTrue(video.variants[0].isHls)
        assertEquals("Auto (HLS)", video.variants[0].qualityLabel)
        assertEquals(listOf("https://fallback.example.com/video.mp4"), video.variants[0].fallbackUrls)
        assertEquals("My video", video.title)
        assertFalse(video.isShort)
    }

    @Test
    fun `imeta variants prefer hls then resolution and skip unsupported entries`() {
        val event = event(
            tags = listOf(
                listOf("imeta", "url https://example.com/thumb.jpg", "m image/jpeg"),
                listOf("imeta", "url https://cdn.example.com/1080.mp4", "m video/mp4", "dim 1920x1080", "bitrate 500"),
                listOf("imeta", "url https://cdn.example.com/720.mp4", "m video/mp4", "dim 1280x720", "bitrate 1000"),
                listOf("imeta", "url https://cdn.example.com/master.m3u8", "m application/vnd.apple.mpegurl"),
                listOf("imeta", "url https://youtube.com/watch?v=abc", "m video/mp4"),
                listOf("imeta", "url http://127.0.0.1/evil.mp4", "m video/mp4"),
                listOf("title", "  "),
                listOf("alt", "Alt title"),
                listOf("summary", "Summary"),
                listOf("published_at", "1700000000"),
                listOf("t", " Nostr "),
                listOf("t", "nostr"),
                listOf("t", ""),
                listOf("text-track", "https://cdn.example.com/en.vtt", "en"),
                listOf("text-track", "https://cdn.example.com/blank.vtt", ""),
                listOf("text-track", "http://127.0.0.1/bad.vtt", "en"),
                listOf("text-track", "https://cdn.example.com/only-url"),
                listOf("content-warning", "flashing"),
            ),
        )

        val video = Nip71Parser.parseVideoEvent(event)
        assertNotNull(video)
        assertEquals(listOf("Auto (HLS)", "1080p", "720p"), video!!.variants.map { it.qualityLabel })
        assertEquals("Alt title", video.title)
        assertEquals("Summary", video.description)
        assertEquals("flashing", video.contentWarning)
        assertEquals(listOf("nostr"), video.hashtags)
        assertEquals(listOf("EN", "EN"), video.subtitles.map { it.label })
        assertEquals(listOf("en", "en"), video.subtitles.map { it.language })
        assertEquals(listOf("en.vtt", "blank.vtt"), video.subtitles.map { it.url.substringAfterLast('/') })
        assertEquals(1_700_000_000L, video.publishedAt)
        assertFalse(video.isShort)
    }

    @Test
    fun `imeta duration fills missing tag and title is truncated from content`() {
        val longContent = "A".repeat(120) + " https://example.com/ignored"
        val event = event(
            tags = listOf(
                listOf("imeta", "url https://cdn.example.com/video.mp4", "m video/mp4", "duration 42.9"),
                listOf("duration", "0"),
            ),
            content = longContent,
        )

        val video = Nip71Parser.parseVideoEvent(event)!!
        assertEquals(42L, video.durationSeconds)
        assertEquals(90, video.title.length)
        assertEquals("A".repeat(90), video.title)
        assertEquals("HD", video.variants.single().qualityLabel)
    }

    @Test
    fun `content warnings fall back from explicit reason to nsfw author and platform`() {
        val verticalTags = listOf(listOf("imeta", "url https://cdn.example.com/v.mp4", "m video/mp4", "dim 1080x1920"))

        val explicit = Nip71Parser.parseVideoEvent(event(kind = NostrKinds.VIDEO_VERTICAL, tags = verticalTags + listOf(listOf("content-warning"))))!!
        assertTrue(explicit.isShort)
        assertEquals("Sensitive content", explicit.contentWarning)

        val author = "f".repeat(64)
        val nsfwAuthor = Nip71Parser.parseVideoEvent(
            event(kind = NostrKinds.VIDEO_HORIZONTAL, tags = verticalTags, pubkey = author),
            nsfwPubkeys = setOf(author),
        )!!
        assertEquals("NSFW author", nsfwAuthor.contentWarning)

        val platform = Nip71Parser.parseVideoEvent(
            event(kind = NostrKinds.VIDEO_HORIZONTAL, tags = verticalTags + listOf(listOf("t", "NSFW"))),
        )!!
        assertEquals("NSFW content", platform.contentWarning)

        val reasonWins = Nip71Parser.parseVideoEvent(
            event(kind = NostrKinds.VIDEO_HORIZONTAL, tags = verticalTags + listOf(listOf("content-warning", "reason"))),
            nsfwPubkeys = setOf(author),
        )!!
        assertEquals("reason", reasonWins.contentWarning)
    }

    @Test
    fun `rejects non-video events and events without playable variants`() {
        assertNull(Nip71Parser.parseVideoEvent(event(kind = NostrKinds.TEXT_NOTE)))
        assertNull(
            Nip71Parser.parseVideoEvent(
                event(tags = listOf(listOf("imeta", "url https://example.com/a.jpg", "m image/jpeg"))),
            ),
        )
        assertNull(
            Nip71Parser.parseVideoEvent(
                event(tags = listOf(listOf("imeta", "url https://youtube.com/watch?v=x", "m video/mp4"))),
            ),
        )
    }

    @Test
    fun `parseChapters handles hours separators duplicates and invalid lines`() {
        val description = """
            00:05 Intro
            1:02:03 Longer
            03:15 - Chapter
            garbage
            00:05 Duplicate
            00:00:00 Start
        """.trimIndent()

        val chapters = Nip71Parser.parseChapters(description)
        assertEquals(
            listOf(0L to "Start", 5L to "Intro", 195L to "Chapter", 3723L to "Longer"),
            chapters.map { it.startSeconds to it.title },
        )
        assertTrue(Nip71Parser.parseChapters("   ").isEmpty())
    }

    @Test
    fun `duration and sats formatting handle boundaries`() {
        assertEquals("0:00", Nip71Parser.formatDuration(0))
        assertEquals("0:00", Nip71Parser.formatDuration(-5))
        assertEquals("0:59", Nip71Parser.formatDuration(59))
        assertEquals("1:00:00", Nip71Parser.formatDuration(3600))
        assertEquals("1:01:01", Nip71Parser.formatDuration(3661))

        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            assertEquals("999 sats", Nip71Parser.formatSats(999))
            assertEquals("1.0k sats", Nip71Parser.formatSats(1000))
            assertEquals("1.5M sats", Nip71Parser.formatSats(1_500_000))
        } finally {
            Locale.setDefault(previous)
        }
    }
}
