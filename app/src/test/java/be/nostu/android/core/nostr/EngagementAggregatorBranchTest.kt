package be.nostu.android.core.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngagementAggregatorBranchTest {
    private val alice = "a".repeat(64)

    private fun video(
        id: String = "v1",
        pubkey: String = alice,
        dTag: String? = "slug",
        kind: Int = NostrKinds.VIDEO_VERTICAL,
        relayUrl: String? = "wss://relay.divine.video",
    ) = VideoItem(
        id = id,
        kind = kind,
        dTag = dTag,
        pubkey = pubkey,
        title = "Title",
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
        relayUrl = relayUrl,
    )

    @Test
    fun `nip65 parsing handles missing events malformed tags and duplicates`() {
        val empty = EngagementAggregator.parseNip65RelayList(alice, null, nowMs = 42L)
        assertTrue(empty.inboxRelays.isEmpty())
        assertTrue(empty.outboxRelays.isEmpty())
        assertEquals(42L, empty.fetchedAtMs)

        val event = NostrEvent(
            id = "e",
            pubkey = alice,
            createdAt = 1,
            kind = NostrKinds.RELAY_LIST,
            tags = listOf(
                listOf("r"),
                listOf("p", "wss://not-a-relay.example"),
                listOf("r", "wss://bad host"),
                listOf("r", "wss://read.example", "READ"),
                listOf("r", "wss://read.example", "read"),
                listOf("r", "wss://write.example", "write"),
                listOf("r", "wss://both.example"),
            ),
            content = "",
            sig = "0".repeat(128),
        )
        val parsed = EngagementAggregator.parseNip65RelayList(alice, event, nowMs = 7L)
        assertEquals(listOf("wss://read.example", "wss://both.example"), parsed.inboxRelays)
        assertEquals(listOf("wss://write.example", "wss://both.example"), parsed.outboxRelays)
    }

    @Test
    fun `reaction check rejects non-reaction events and dashes`() {
        val reaction = NostrEvent("r", alice, 1, NostrKinds.REACTION, emptyList(), "+", "0")
        assertTrue(EngagementAggregator.isPositiveReaction(reaction))
        assertFalse(EngagementAggregator.isPositiveReaction(reaction.copy(kind = NostrKinds.TEXT_NOTE)))
        assertFalse(EngagementAggregator.isPositiveReaction(reaction.copy(content = " - ")))
    }

    @Test
    fun `target relays prioritize configured video author and zap relays with deduplication`() {
        val author = AuthorRelayList(
            pubkey = alice,
            inboxRelays = listOf("wss://in1.example", "wss://in2.example", "wss://in3.example", "wss://in4.example", "wss://in5.example"),
            outboxRelays = listOf("wss://out1.example", "wss://out2.example", "wss://out3.example", "wss://out4.example", "wss://out5.example"),
            fetchedAtMs = 1,
        )
        val relays = EngagementAggregator.targetRelaysForVideo(
            video = video(relayUrl = "wss://video.example/"),
            configuredReadRelays = listOf("wss://read.example/", "wss://read.example", "wss://video.example"),
            authorRelays = author,
            includeZapRelays = true,
            maxRelays = 20,
        )

        assertEquals("wss://read.example", relays.first())
        assertTrue(relays.contains("wss://video.example"))
        assertTrue(relays.contains("wss://in4.example"))
        assertFalse(relays.contains("wss://in5.example"))
        assertTrue(relays.contains("wss://out4.example"))
        assertFalse(relays.contains("wss://out5.example"))
        assertTrue(relays.containsAll(DefaultNosTubeConfig.ZAP_RELAYS))
        assertEquals(relays.distinct(), relays)

        val noExtras = EngagementAggregator.targetRelaysForVideo(
            video = video(relayUrl = null),
            configuredReadRelays = listOf("wss://read.example"),
            authorRelays = null,
            includeZapRelays = false,
        )
        assertEquals(listOf("wss://read.example"), noExtras)
    }

    @Test
    fun `publish relay lists ignore invalid entries and honor max`() {
        val recipient = AuthorRelayList(alice, listOf("wss://in.example"), listOf("wss://out.example"), 1)
        val relays = EngagementAggregator.reactionPublishRelays(
            video = video(),
            recipientRelays = recipient,
            senderOutboxRelays = listOf("bad relay", "wss://sender.example"),
            configuredWriteRelays = listOf("wss://configured.example"),
            maxRelays = 3,
        )
        assertEquals(listOf("wss://configured.example", "wss://sender.example", "wss://in.example"), relays)

        val zapRelays = EngagementAggregator.zapRequestRelays(
            video = video(relayUrl = "bad relay"),
            recipientRelays = null,
            senderOutboxRelays = listOf("wss://sender.example"),
            configuredWriteRelays = emptyList(),
            maxRelays = 2,
        )
        assertEquals(listOf("wss://sender.example", DefaultNosTubeConfig.ZAP_RELAYS[0]), zapRelays)
    }

    @Test
    fun `engagement filters handle empty inputs blanks and multiple coordinates`() {
        assertTrue(EngagementAggregator.buildEngagementFilters(emptyList()).isEmpty())

        val filters = EngagementAggregator.buildEngagementFilters(
            listOf(
                video(id = "a", dTag = "one"),
                video(id = "a", dTag = "one"),
                video(id = "b", dTag = " "),
                video(id = "c", dTag = null, kind = NostrKinds.VIDEO_HORIZONTAL_LEGACY),
            ),
        )
        assertEquals(4, filters.size)
        assertEquals(listOf("a", "b", "c"), filters[0].eTags)
        assertEquals(listOf("${NostrKinds.VIDEO_VERTICAL}:$alice:one"), filters[2].aTags)
        assertEquals(listOf("${NostrKinds.VIDEO_VERTICAL}:$alice:one"), filters[3].aTags)
    }

    @Test
    fun `batch query plan skips videos without author relays and optional zap relays`() {
        val videos = listOf(video(id = "a"), video(id = "b", pubkey = "b".repeat(64)))
        val plan = EngagementAggregator.buildBatchQueryPlan(
            videos = videos,
            configuredReadRelays = listOf("wss://read.example"),
            authorRelayLists = mapOf(
                alice to AuthorRelayList(alice, listOf("wss://read.example", "wss://alice.example"), emptyList(), 1),
            ),
            includeZapRelays = false,
        )
        assertFalse(plan.commonRelays.contains(DefaultNosTubeConfig.ZAP_RELAYS[0]))
        assertEquals(listOf("a", "b"), plan.commonVideos.map { it.id })
        assertEquals(listOf("a"), plan.extraRelayGroups["wss://alice.example"]?.map { it.id })
        assertEquals(1, plan.extraRelayGroups.size)
    }

    @Test
    fun `matching targets ignores unknown ids and tags without matches`() {
        val target = video()
        val byId = mapOf(target.id to target)
        val byCoord = mapOf("${target.kind}:${target.pubkey}:${target.dTag}" to target)

        val event = NostrEvent(
            id = "e",
            pubkey = alice,
            createdAt = 1,
            kind = NostrKinds.REACTION,
            tags = listOf(
                listOf("e", "unknown"),
                listOf("a", "34236:unknown:slug"),
                listOf("a"),
            ),
            content = "+",
            sig = "0",
        )
        assertTrue(EngagementAggregator.matchTargetVideoIds(event, byId, byCoord).isEmpty())

        val matching = event.copy(
            tags = listOf(
                listOf("e", target.id),
                listOf("a", "${target.kind}:${target.pubkey}:${target.dTag}"),
            ),
        )
        assertEquals(setOf(target.id), EngagementAggregator.matchTargetVideoIds(matching, byId, byCoord))
    }
}
