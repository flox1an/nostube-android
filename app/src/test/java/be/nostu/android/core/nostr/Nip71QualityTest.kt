package be.nostu.android.core.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Nip71QualityTest {
    private val eventId = "c".repeat(64)

    private fun event(tags: List<List<String>>) = NostrEvent(
        id = eventId,
        pubkey = "b".repeat(64),
        createdAt = 1_700_000_000L,
        kind = NostrKinds.VIDEO_HORIZONTAL,
        tags = tags,
        content = "",
        sig = "d".repeat(128),
    )

    @Test
    fun `derives quality labels across the full resolution range`() {
        val tags = listOf(
            listOf("imeta", "url https://cdn.example.com/4k.mp4", "m video/mp4", "dim 3840x2160"),
            listOf("imeta", "url https://cdn.example.com/1440.mp4", "m video/mp4", "dim 2560x1440"),
            listOf("imeta", "url https://cdn.example.com/720.mp4", "m video/mp4", "dim 1280x720"),
            listOf("imeta", "url https://cdn.example.com/480.mp4", "m video/mp4", "dim 854x480"),
            listOf("imeta", "url https://cdn.example.com/360.mp4", "m video/mp4", "dim 640x360"),
            listOf("imeta", "url https://cdn.example.com/audio.m4a", "m audio/mp4"),
        )

        val video = Nip71Parser.parseVideoEvent(event(tags))!!
        assertEquals(listOf("4K", "1440p", "720p", "480p", "360p"), video.variants.map { it.qualityLabel })

        val unknown = Nip71Parser.parseVideoEvent(
            event(listOf(listOf("imeta", "url https://cdn.example.com/video.mp4", "m video/mp4", "dim invalid"))),
        )!!
        assertEquals("HD", unknown.variants.single().qualityLabel)

        val hlsNoDim = Nip71Parser.parseVideoEvent(
            event(listOf(listOf("imeta", "url https://cdn.example.com/live.m3u8"))),
        )!!
        assertEquals("Auto (HLS)", hlsNoDim.variants.single().qualityLabel)
        assertTrue(hlsNoDim.variants.single().isHls)
    }

    @Test
    fun `extracts image blurhash size bitrate and fallback from imeta`() {
        val video = Nip71Parser.parseVideoEvent(
            event(
                listOf(
                    listOf(
                        "imeta",
                        "url https://cdn.example.com/video.mp4",
                        "m video/mp4",
                        "dim 1920x1080",
                        "size 1234",
                        "bitrate 800",
                        "x ${"a".repeat(64)}",
                        "image https://cdn.example.com/thumb.jpg",
                        "blurhash LKO2?U%2Tw=w]~RBVZRi};RPxuwH",
                        "fallback https://mirror.example.com/video.mp4",
                        "fallback https://youtube.com/watch?v=ignored",
                        "ignored-entry-without-space",
                        "image ",
                    ),
                ),
            ),
        )!!

        val variant = video.variants.single()
        assertEquals(1234L, variant.sizeBytes)
        assertEquals(800L, variant.bitrate)
        assertEquals(listOf("https://mirror.example.com/video.mp4"), variant.fallbackUrls)
        assertEquals("https://cdn.example.com/thumb.jpg", video.thumbnailUrl)
        assertEquals("LKO2?U%2Tw=w]~RBVZRi};RPxuwH", video.blurhash)
        assertTrue(variant.fallbackUrls.none { it.contains("youtube") })
    }

    @Test
    fun `direct urls without dimensions and direct hls variants are labelled correctly`() {
        val direct = Nip71Parser.parseVideoEvent(
            event(listOf(listOf("url", "https://cdn.example.com/video.webm"), listOf("m", "video/webm"))),
        )!!
        assertEquals("Direct", direct.variants.single().qualityLabel)

        val directHls = Nip71Parser.parseVideoEvent(
            event(listOf(listOf("url", "https://cdn.example.com/live.m3u8?token=1"))),
        )!!
        assertEquals("Auto (HLS)", directHls.variants.single().qualityLabel)
        assertTrue(directHls.variants.single().isHls)
    }

    @Test
    fun `imeta thumbnails and title fallbacks use safe urls`() {
        val fromAlt = Nip71Parser.parseVideoEvent(
            event(
                listOf(
                    listOf("imeta", "url https://cdn.example.com/video.mp4", "m video/mp4", "image http://127.0.0.1/bad.jpg"),
                    listOf("image", "https://cdn.example.com/event-thumb.jpg"),
                    listOf("alt", "Alt title"),
                    listOf("t", ""),
                ),
            ),
        )!!
        assertEquals("Alt title", fromAlt.title)
        assertEquals("https://cdn.example.com/event-thumb.jpg", fromAlt.thumbnailUrl)

        val untitled = Nip71Parser.parseVideoEvent(
            event(listOf(listOf("url", "https://cdn.example.com/video.mp4"))),
        )!!
        assertEquals("Untitled video", untitled.title)
    }
}
