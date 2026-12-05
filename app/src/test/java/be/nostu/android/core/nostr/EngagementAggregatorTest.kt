package be.nostu.android.core.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngagementAggregatorTest {

    private fun sampleVideo(
        id: String,
        pubkey: String = "a".repeat(64),
        dTag: String? = "d-$id",
        kind: Int = NostrKinds.VIDEO_VERTICAL,
        relayUrl: String? = "wss://relay.divine.video"
    ) = VideoItem(
        id = id,
        kind = kind,
        dTag = dTag,
        pubkey = pubkey,
        title = "Title $id",
        description = "",
        thumbnailUrl = null,
        blurhash = null,
        durationSeconds = 6,
        publishedAt = 1_700_000_000L,
        createdAt = 1_700_000_000L,
        hashtags = emptyList(),
        variants = emptyList(),
        subtitles = emptyList(),
        chapters = emptyList(),
        contentWarning = null,
        isShort = kind == NostrKinds.VIDEO_VERTICAL,
        relayUrl = relayUrl
    )

    @Test
    fun `parses NIP-65 kind 10002 relay list into inbox and outbox relays`() {
        val pk = "1".repeat(64)
        val event = NostrEvent(
            id = "e1",
            pubkey = pk,
            createdAt = 1_700_000_000L,
            kind = NostrKinds.RELAY_LIST,
            tags = listOf(
                listOf("r", "wss://inbox.example.com/", "read"),
                listOf("r", "wss://outbox.example.com", "write"),
                listOf("r", "wss://both.example.com"),
                listOf("r", "http://invalid.example.com")
            ),
            content = "",
            sig = "0".repeat(128)
        )

        val parsed = EngagementAggregator.parseNip65RelayList(pk, event, nowMs = 1234L)
        assertEquals(listOf("wss://inbox.example.com", "wss://both.example.com"), parsed.inboxRelays)
        assertEquals(listOf("wss://outbox.example.com", "wss://both.example.com"), parsed.outboxRelays)
        assertEquals(
            listOf("wss://inbox.example.com", "wss://both.example.com", "wss://outbox.example.com"),
            parsed.engagementRelays
        )
        assertEquals(1234L, parsed.fetchedAtMs)
    }

    @Test
    fun `positive reaction check accepts plus, empty, and emojis but rejects minus`() {
        fun react(content: String) = NostrEvent(
            id = "r1",
            pubkey = "2".repeat(64),
            createdAt = 1_700_000_000L,
            kind = NostrKinds.REACTION,
            tags = emptyList(),
            content = content,
            sig = "0".repeat(128)
        )

        assertTrue(EngagementAggregator.isPositiveReaction(react("+")))
        assertTrue(EngagementAggregator.isPositiveReaction(react("")))
        assertTrue(EngagementAggregator.isPositiveReaction(react("❤️")))
        assertTrue(EngagementAggregator.isPositiveReaction(react("🤙")))
        assertFalse(EngagementAggregator.isPositiveReaction(react("-")))
        assertFalse(EngagementAggregator.isPositiveReaction(react(" - ")))
    }

    @Test
    fun `batch query plan groups extra author inbox and outbox relays without duplicating common relays`() {
        val alice = "a".repeat(64)
        val bob = "b".repeat(64)
        val v1 = sampleVideo("v1", pubkey = alice, relayUrl = "wss://relay.divine.video")
        val v2 = sampleVideo("v2", pubkey = alice, relayUrl = "wss://relay.divine.video")
        val v3 = sampleVideo("v3", pubkey = bob, relayUrl = "wss://relay.nostu.be")

        val authorRelays = mapOf(
            alice to AuthorRelayList(
                pubkey = alice,
                inboxRelays = listOf("wss://alice-inbox.example.com", "wss://nos.lol"),
                outboxRelays = listOf("wss://alice-outbox.example.com"),
                fetchedAtMs = 1000L
            ),
            bob to AuthorRelayList(
                pubkey = bob,
                inboxRelays = listOf("wss://alice-inbox.example.com", "wss://bob-inbox.example.com"),
                outboxRelays = emptyList(),
                fetchedAtMs = 1000L
            )
        )

        val plan = EngagementAggregator.buildBatchQueryPlan(
            videos = listOf(v1, v2, v3),
            configuredReadRelays = listOf("wss://relay.nostu.be", "wss://nos.lol"),
            authorRelayLists = authorRelays,
            includeZapRelays = true
        )

        // Common relays contain configured + zap + video source relays
        assertTrue("wss://relay.nostu.be" in plan.commonRelays)
        assertTrue("wss://nos.lol" in plan.commonRelays)
        assertTrue("wss://relay.divine.video" in plan.commonRelays)
        assertTrue("wss://relay.primal.net" in plan.commonRelays)

        // nos.lol is already common, so it should NOT be in extraRelayGroups
        assertFalse("wss://nos.lol" in plan.extraRelayGroups)

        // Shared extra relay groups all 3 videos (alice's v1, v2 + bob's v3) in one group
        assertEquals(listOf("v1", "v2", "v3"), plan.extraRelayGroups["wss://alice-inbox.example.com"]?.map { it.id })
        // Alice's outbox only queries Alice's videos
        assertEquals(listOf("v1", "v2"), plan.extraRelayGroups["wss://alice-outbox.example.com"]?.map { it.id })
        // Bob's inbox only queries Bob's video
        assertEquals(listOf("v3"), plan.extraRelayGroups["wss://bob-inbox.example.com"]?.map { it.id })
    }

    @Test
    fun `builds separate reaction and zap filters for both event IDs and addressable coordinates`() {
        val alice = "a".repeat(64)
        val v1 = sampleVideo("v1", pubkey = alice, dTag = "clip-1", kind = NostrKinds.VIDEO_VERTICAL)
        val v2 = sampleVideo("v2", pubkey = alice, dTag = null, kind = NostrKinds.VIDEO_VERTICAL_LEGACY)

        val filters = EngagementAggregator.buildEngagementFilters(listOf(v1, v2))
        assertEquals(4, filters.size)

        val reactionE = filters[0]
        assertEquals(listOf(NostrKinds.REACTION), reactionE.kinds)
        assertEquals(listOf("v1", "v2"), reactionE.eTags)

        val zapE = filters[1]
        assertEquals(listOf(NostrKinds.ZAP_RECEIPT), zapE.kinds)
        assertEquals(listOf("v1", "v2"), zapE.eTags)

        val reactionA = filters[2]
        assertEquals(listOf(NostrKinds.REACTION), reactionA.kinds)
        assertEquals(listOf("34236:$alice:clip-1"), reactionA.aTags)

        val zapA = filters[3]
        assertEquals(listOf(NostrKinds.ZAP_RECEIPT), zapA.kinds)
        assertEquals(listOf("34236:$alice:clip-1"), zapA.aTags)
    }

    @Test
    fun `matches incoming reactions and zaps by both e-tag and a-tag`() {
        val alice = "a".repeat(64)
        val v1 = sampleVideo("vid1", pubkey = alice, dTag = "slug1", kind = NostrKinds.VIDEO_VERTICAL)
        val byId = mapOf(v1.id to v1)
        val byCoord = mapOf("34236:$alice:slug1" to v1)

        val byETagEvent = NostrEvent(
            id = "rx1",
            pubkey = "c".repeat(64),
            createdAt = 1L,
            kind = NostrKinds.REACTION,
            tags = listOf(listOf("e", "vid1")),
            content = "+",
            sig = "0".repeat(128)
        )
        val byATagEvent = NostrEvent(
            id = "rx2",
            pubkey = "d".repeat(64),
            createdAt = 1L,
            kind = NostrKinds.ZAP_RECEIPT,
            tags = listOf(listOf("a", "34236:$alice:slug1")),
            content = "",
            sig = "0".repeat(128)
        )

        assertEquals(setOf("vid1"), EngagementAggregator.matchTargetVideoIds(byETagEvent, byId, byCoord))
        assertEquals(setOf("vid1"), EngagementAggregator.matchTargetVideoIds(byATagEvent, byId, byCoord))
    }

    @Test
    fun `zapRequestRelays prioritizes recipient inbox relays, video relay, and app write relays`() {
        val alice = "a".repeat(64)
        val video = sampleVideo("vid1", pubkey = alice, relayUrl = "wss://relay.divine.video/")
        val recipientRelays = AuthorRelayList(
            pubkey = alice,
            inboxRelays = listOf("wss://alice-inbox.example.com/", "wss://alice-inbox2.example.com"),
            outboxRelays = listOf("wss://alice-outbox.example.com"),
            fetchedAtMs = 1000L
        )

        val relays = EngagementAggregator.zapRequestRelays(
            video = video,
            recipientRelays = recipientRelays,
            senderOutboxRelays = listOf("wss://sender-outbox.example.com"),
            configuredWriteRelays = listOf("wss://relay.nostu.be", "wss://nos.lol")
        )

        // Recipient inbox relays come first so the Lightning wallet always publishes the 9735 receipt there
        assertEquals("wss://alice-inbox.example.com", relays[0])
        assertEquals("wss://alice-inbox2.example.com", relays[1])
        assertEquals("wss://relay.divine.video", relays[2])
        assertTrue("wss://relay.nostu.be" in relays)
        assertTrue("wss://sender-outbox.example.com" in relays)
        assertTrue("wss://alice-outbox.example.com" in relays)
        assertEquals(relays.size, relays.distinct().size)
    }

    @Test
    fun `reactionPublishRelays combines sender outbox, recipient inbox, video relay, and recipient outbox`() {
        val alice = "a".repeat(64)
        val video = sampleVideo("vid1", pubkey = alice, relayUrl = "wss://relay.divine.video")
        val recipientRelays = AuthorRelayList(
            pubkey = alice,
            inboxRelays = listOf("wss://alice-inbox.example.com"),
            outboxRelays = listOf("wss://alice-outbox.example.com"),
            fetchedAtMs = 1000L
        )

        val relays = EngagementAggregator.reactionPublishRelays(
            video = video,
            recipientRelays = recipientRelays,
            senderOutboxRelays = listOf("wss://sender-outbox.example.com"),
            configuredWriteRelays = listOf("wss://relay.nostu.be")
        )

        assertTrue("wss://relay.nostu.be" in relays)
        assertTrue("wss://sender-outbox.example.com" in relays)
        assertTrue("wss://alice-inbox.example.com" in relays)
        assertTrue("wss://relay.divine.video" in relays)
        assertTrue("wss://alice-outbox.example.com" in relays)
        assertEquals(relays.size, relays.distinct().size)
    }
}
