package be.nostu.android.core.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveStreamTest {
    private val publisher = "b".repeat(64)
    private val host = "a".repeat(64)

    private fun event(
        id: String = "event1",
        status: String = "live",
        updatedAt: Long = 1_700_000_000L,
        dTag: String = "room",
        streamingUrl: String? = "https://stream.example/live/playlist.m3u8",
        eventPubkey: String = publisher,
        hostPubkey: String = host
    ) = NostrEvent(
        id = id,
        pubkey = eventPubkey,
        createdAt = updatedAt,
        kind = NostrKinds.LIVE_EVENT,
        tags = buildList {
            add(listOf("d", dTag))
            add(listOf("title", "Test stream"))
            add(listOf("summary", "Summary"))
            add(listOf("status", status))
            if (streamingUrl != null) add(listOf("streaming", streamingUrl))
            add(listOf("image", "https://stream.example/thumb.jpg"))
            add(listOf("relays", "wss://relay.example.com/"))
            add(listOf("current_participants", "42"))
            add(listOf("p", hostPubkey, "", "host"))
        },
        content = "",
        sig = "sig"
    )

    @Test
    fun parsesLiveStreamAndBuildsVideoItem() {
        val stream = parseLiveStream(event(), nowSecs = 1_700_000_100L)
        assertNotNull(stream)
        assertEquals("30311:$publisher:room", stream!!.address)
        assertEquals(host, stream.hostPubkey)
        assertEquals("Test stream", stream.title)
        assertEquals(LiveStreamStatus.LIVE, stream.status)
        assertTrue(stream.streamingUrl!!.endsWith(".m3u8"))
        val video = stream.toVideoItem()
        assertTrue(video.isLive)
        assertEquals(publisher, video.pubkey)
        assertEquals(host, video.creatorPubkey)
        assertEquals(stream.address, video.liveStreamAddress)
        assertEquals(listOf("wss://relay.example.com"), video.liveRelays)
        assertTrue(video.variants.single().isHls)
        assertTrue(video.naddrOrNevent.startsWith("naddr1"))
        assertEquals(42, video.liveViewers)
    }

    @Test
    fun rejectsInvalidEventsAndExpiresStatus() {
        assertNull(parseLiveStream(event(), nowSecs = 1_700_000_000L - 120L))
        assertEquals(LiveStreamStatus.STALE, effectiveLiveStatus("live", 1_700_000_000L, 1_700_000_000L + 2 * 3600L + 1L))
        assertEquals(LiveStreamStatus.ENDED, effectiveLiveStatus("live", 1_700_000_000L, 1_700_000_000L + 12 * 3600L + 1L))
    }

    @Test
    fun storeReplacesRevisionsExpiresOldStreamsAndEnforcesBlocklists() {
        val store = LiveStreamStore()
        val t0 = 1_700_000_000L

        // Unplayable stream (no streaming url) is ignored in activeVideoItems
        store.ingest(event(id = "e0", dTag = "no-url", streamingUrl = null, updatedAt = t0), nowSecs = t0 + 10)
        assertTrue(store.activeVideoItems(nowSecs = t0 + 10).isEmpty())

        // Ingest active stream and verify older event does not overwrite newer revision
        store.ingest(event(id = "e2", updatedAt = t0 + 50), nowSecs = t0 + 60)
        assertNull(store.ingest(event(id = "e1", updatedAt = t0 + 20), nowSecs = t0 + 60))
        assertEquals(listOf("e2"), store.activeVideoItems(nowSecs = t0 + 60).map { it.id })

        // Blocklist on hostPubkey filters stream out even if already stored
        assertTrue(
            store.activeVideoItems(nowSecs = t0 + 60, blockedPubkeys = setOf(host)).isEmpty()
        )
        // Blocklist on publisherPubkey prevents ingestion
        assertNull(
            store.ingest(event(id = "e3", dTag = "blocked", updatedAt = t0 + 70), nowSecs = t0 + 80, blockedPubkeys = setOf(publisher))
        )

        // Status transition to ended removes it from active list
        store.ingest(event(id = "e4", status = "ended", updatedAt = t0 + 90), nowSecs = t0 + 100)
        assertTrue(store.activeVideoItems(nowSecs = t0 + 100).isEmpty())

        // Time-based expiration (>12h) drops stream automatically without new events
        store.ingest(event(id = "e5", dTag = "expiring", status = "live", updatedAt = t0), nowSecs = t0 + 10)
        assertEquals(1, store.activeVideoItems(nowSecs = t0 + 3600L).size)
        assertTrue(store.activeVideoItems(nowSecs = t0 + 12 * 3600L + 1L).isEmpty())
    }

    @Test
    fun findsActiveLiveStreamForChannelHostAndBuildsChannelFilters() {
        val t0 = 1_700_000_000L
        val filters = buildChannelLiveFilters(host, nowSecs = t0)
        assertEquals(2, filters.size)
        assertEquals(listOf(host), filters[0].authors)
        assertEquals(listOf(host), filters[1].pTags)

        val store = LiveStreamStore()
        store.ingest(event(id = "e-live", status = "live", updatedAt = t0), nowSecs = t0 + 30)
        // Matched by hostPubkey even though published by a different service pubkey
        val live = store.liveStreamForHost(host, nowSecs = t0 + 30)
        assertNotNull(live)
        assertEquals("e-live", live!!.id)
        assertEquals(42, live.liveViewers)

        // Stale streams (>2h without update) do not show the live profile banner
        assertNull(store.liveStreamForHost(host, nowSecs = t0 + 2 * 3600L + 10L))
    }
}
