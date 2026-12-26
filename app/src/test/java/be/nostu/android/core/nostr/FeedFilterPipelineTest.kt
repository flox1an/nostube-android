package be.nostu.android.core.nostr

import org.junit.Assert.assertEquals
import org.junit.Test

class FeedFilterPipelineTest {
    private val botPublisher = "0".repeat(64)
    private val hostA = "a".repeat(64)
    private val hostB = "b".repeat(64)

    private fun vod(id: String, pubkey: String, publishedAt: Long) = VideoItem(
        id = id,
        kind = NostrKinds.VIDEO_HORIZONTAL,
        dTag = id,
        pubkey = pubkey,
        title = id,
        description = "",
        thumbnailUrl = null,
        blurhash = null,
        durationSeconds = 120L,
        publishedAt = publishedAt,
        createdAt = publishedAt,
        hashtags = emptyList(),
        variants = listOf(VideoVariant("https://cdn.example/$id.mp4")),
        subtitles = emptyList(),
        chapters = emptyList(),
        contentWarning = null,
        isShort = false,
        relayUrl = null
    )

    private fun live(id: String, host: String, publishedAt: Long) = VideoItem(
        id = id,
        kind = NostrKinds.LIVE_EVENT,
        dTag = id,
        pubkey = botPublisher,
        title = id,
        description = "",
        thumbnailUrl = null,
        blurhash = null,
        durationSeconds = 0L,
        publishedAt = publishedAt,
        createdAt = publishedAt,
        hashtags = emptyList(),
        variants = listOf(VideoVariant("https://stream.example/$id.m3u8", isHls = true)),
        subtitles = emptyList(),
        chapters = emptyList(),
        contentWarning = null,
        isShort = false,
        relayUrl = null,
        liveStreamAddress = "30311:$botPublisher:$id",
        liveHostPubkey = host,
        liveRelays = listOf("wss://relay.example.com")
    )

    @Test
    fun keepsLiveStreamsPinnedAndGroupsByHostPubkey() {
        val day = 1_700_000_000L
        val items = listOf(
            vod("vod-new", hostA, day + 500),
            live("live-a", hostA, day + 100),
            live("live-b", hostB, day + 200)
        )
        val grouped = FeedFilterPipeline.applyDailyGrouping(items, enabled = true)
        // Both hosts' live streams survive (not collapsed under botPublisher) and stay above VODs,
        // and hostA's VOD is not collapsed with hostA's live stream.
        assertEquals(listOf("live-b", "live-a", "vod-new"), grouped.map { it.id })
    }

    @Test
    fun trustFilterUsesLiveHostPubkeyInsteadOfPublisherBot() {
        val day = 1_700_000_000L
        val items = listOf(
            live("live-followed", hostA, day + 100),
            live("live-untrusted", hostB, day + 200)
        )
        val result = FeedFilterPipeline.filterFeed(
            videos = items,
            groupPerDay = true,
            trustFilterEnabled = true,
            trustScoresLoaded = true,
            currentUserPubkey = null,
            followedPubkeys = setOf(hostA),
            trustDetails = emptyMap()
        )
        assertEquals(listOf("live-followed"), result.videos.map { it.id })
        assertEquals(1, result.trustHiddenCount)
    }
}
