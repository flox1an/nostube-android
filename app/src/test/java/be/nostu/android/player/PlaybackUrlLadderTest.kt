package be.nostu.android.player

import be.nostu.android.core.nostr.BlossomServerConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackUrlLadderTest {
    private val hash = "2".repeat(64)
    private val author = "A".repeat(64)
    private val original = "https://blossom.primal.net/$hash.mp4"

    private fun ladder() = PlaybackUrlLadder(
        initialUrls = listOf(original),
        blossomServers = listOf(
            BlossomServerConfig("https://cdn.satellite.earth", "satellite"),
            BlossomServerConfig("https://cache.example.com", "cache"),
        ),
        cachingServers = listOf("https://cache.example.com/"),
        authorPubkey = author,
    )

    @Test
    fun `builds caching original and mirror urls in priority order`() {
        val ladder = ladder()
        val cacheUrl = "https://cache.example.com/$hash.mp4" +
            "?xs=blossom.primal.net&xs=cdn.satellite.earth&as=${author.lowercase()}"
        val cdnMirror = "https://cdn.satellite.earth/$hash.mp4"
        val cacheMirror = "https://cache.example.com/$hash.mp4"

        assertEquals(listOf(cacheUrl, original, cdnMirror, cacheMirror), ladder.allUrls)
        assertEquals(cacheUrl, ladder.currentUrl)

        ladder.markFailed(cacheUrl)
        assertTrue(ladder.isFailed(cacheUrl))
        assertEquals(original, ladder.currentUrl)

        ladder.markFailed(original)
        assertEquals(cdnMirror, ladder.currentUrl)
        ladder.markFailed(cdnMirror)
        ladder.markFailed(cacheMirror)
        assertNull(ladder.currentUrl)
    }

    @Test
    fun `candidates for hls segments generate mirrors and filter failed urls`() {
        val ladder = ladder()
        val segmentHash = "3".repeat(64)
        val segment = "https://blossom.primal.net/$segmentHash.ts"
        val candidates = ladder.candidatesFor(segment)

        assertTrue(candidates.contains(segment))
        assertTrue(candidates.contains("https://cdn.satellite.earth/$segmentHash.ts"))
        assertTrue(candidates.contains("https://cache.example.com/$segmentHash.ts"))
        assertTrue(candidates.none { it == original })

        ladder.markFailed(segment)
        assertFalse(ladder.candidatesFor(segment).contains(segment))
        assertEquals("https://cdn.satellite.earth/$segmentHash.ts", ladder.candidatesFor(segment)[1])

        assertEquals(listOf(original), ladder.candidatesFor(original).filter { it == original })
        assertEquals(
            listOf("https://example.com/video.mp4"),
            ladder.candidatesFor("https://example.com/video.mp4"),
        )
    }

    @Test
    fun `merge discovered keeps only allowed unique urls`() {
        val ladder = ladder()
        val next = "https://mirror.example.com/$hash.mp4"

        assertFalse(ladder.mergeDiscovered(listOf(original, "http://127.0.0.1/bad.mp4")))
        assertTrue(ladder.mergeDiscovered(listOf(next, next)))
        assertFalse(ladder.mergeDiscovered(listOf(next)))
        assertEquals(next, ladder.allUrls.last())
        assertFalse(ladder.allUrls.any { it.contains("127.0.0.1") })
    }

    @Test
    fun `disallowed and non-blossom sources are handled separately`() {
        assertTrue(PlaybackUrlLadder(listOf("http://127.0.0.1/a.mp4"), emptyList()).allUrls.isEmpty())

        val plain = PlaybackUrlLadder(
            initialUrls = listOf("https://example.com/video.mp4"),
            blossomServers = listOf(BlossomServerConfig("https://cdn.satellite.earth", "satellite")),
        )
        assertEquals(listOf("https://example.com/video.mp4"), plain.allUrls)

        val nonBlossom = PlaybackUrlLadder(
            initialUrls = listOf("https://video.nostr.build/abc.mp4"),
            blossomServers = listOf(BlossomServerConfig("https://cdn.satellite.earth", "satellite")),
            sha256Hint = hash,
        )
        assertEquals(listOf("https://video.nostr.build/abc.mp4"), nonBlossom.allUrls)

        val withHint = PlaybackUrlLadder(
            initialUrls = listOf("https://example.com/video.mp4"),
            blossomServers = listOf(BlossomServerConfig("https://cdn.satellite.earth", "satellite")),
            sha256Hint = hash,
        )
        assertEquals(
            listOf("https://cdn.satellite.earth/$hash", "https://example.com/video.mp4"),
            withHint.allUrls,
        )
    }
}
