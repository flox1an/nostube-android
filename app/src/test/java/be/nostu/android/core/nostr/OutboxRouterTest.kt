package be.nostu.android.core.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboxRouterTest {
    private val authorA = "a".repeat(64)
    private val authorB = "b".repeat(64)
    private val authorC = "c".repeat(64)

    private fun sampleVideo(relayUrl: String? = "wss://video.source.example") = VideoItem(
        id = "vid1",
        kind = NostrKinds.VIDEO_HORIZONTAL,
        dTag = "vid1",
        pubkey = authorA,
        title = "Demo",
        description = "",
        thumbnailUrl = null,
        blurhash = null,
        durationSeconds = 60L,
        publishedAt = 1_700_000_000L,
        createdAt = 1_700_000_000L,
        hashtags = emptyList(),
        variants = listOf(VideoVariant("https://cdn.example/v.mp4")),
        subtitles = emptyList(),
        chapters = emptyList(),
        contentWarning = null,
        isShort = false,
        relayUrl = relayUrl
    )

    @Test
    fun encodesAndParsesNip65TagsWithMarkersAndExcludesLocalhost() {
        val configs = listOf(
            RelayConfig("wss://both.example/", "both", read = true, write = true),
            RelayConfig("wss://inbox.example", "inbox", read = true, write = false),
            RelayConfig("wss://outbox.example", "outbox", read = false, write = true),
            RelayConfig("ws://127.0.0.1:4869", "citrine", read = true, write = true),
            RelayConfig("wss://disabled.example", "off", read = false, write = false)
        )
        val tags = OutboxRouter.buildNip65Tags(configs)
        assertEquals(
            listOf(
                listOf("r", "wss://both.example"),
                listOf("r", "wss://inbox.example", "read"),
                listOf("r", "wss://outbox.example", "write")
            ),
            tags
        )

        val event = NostrEvent("e1", authorA, 1_700_000_000L, NostrKinds.RELAY_LIST, tags, "", "sig")
        val parsed = OutboxRouter.parseNip65RelayConfigs(event)
        assertEquals(3, parsed.size)
        assertTrue(parsed[0].read && parsed[0].write)
        assertTrue(parsed[1].read && !parsed[1].write)
        assertTrue(!parsed[2].read && parsed[2].write)
    }

    @Test
    fun routesCommentsToOwnOutboxTaggedInboxesAndPrivateBackup() {
        val videoAuthorRelays = AuthorRelayList(
            pubkey = authorA,
            inboxRelays = listOf("wss://a-inbox.example"),
            outboxRelays = listOf("wss://a-outbox.example"),
            fetchedAtMs = 0L
        )
        val replyToRelays = AuthorRelayList(
            pubkey = authorB,
            inboxRelays = listOf("wss://b-inbox.example"),
            outboxRelays = listOf("wss://b-outbox.example"),
            fetchedAtMs = 0L
        )
        val mentionedRelays = AuthorRelayList(
            pubkey = authorC,
            inboxRelays = listOf("wss://c-inbox.example"),
            outboxRelays = emptyList(),
            fetchedAtMs = 0L
        )

        val publishTargets = OutboxRouter.commentPublishRelays(
            video = sampleVideo(),
            videoAuthorRelays = videoAuthorRelays,
            replyToAuthorRelays = replyToRelays,
            mentionedAuthorsRelays = listOf(mentionedRelays),
            ownOutboxRelays = listOf("wss://me-outbox.example"),
            configuredWriteRelays = listOf("wss://relay.nostu.be"),
            privateRelays = listOf("ws://127.0.0.1:4869")
        )
        assertTrue("wss://me-outbox.example" in publishTargets)
        assertTrue("wss://relay.nostu.be" in publishTargets)
        assertTrue("wss://a-inbox.example" in publishTargets)
        assertTrue("wss://b-inbox.example" in publishTargets)
        assertTrue("wss://c-inbox.example" in publishTargets)
        assertTrue("wss://video.source.example" in publishTargets)
        assertTrue("ws://127.0.0.1:4869" in publishTargets)
        // Author's write-only outbox is not where others send replies to them
        assertFalse("wss://b-outbox.example" in publishTargets)

        val readTargets = OutboxRouter.commentReadRelays(
            video = sampleVideo(),
            authorRelays = videoAuthorRelays,
            configuredReadRelays = listOf("wss://relay.nostu.be")
        )
        assertEquals("wss://video.source.example", readTargets.first())
        assertTrue("wss://a-inbox.example" in readTargets)
        assertTrue("wss://relay.nostu.be" in readTargets)
    }

    @Test
    fun prioritizesAuthorOutboxForContentAndPrivateRelaysForPrivateLists() {
        val authorRelays = AuthorRelayList(
            pubkey = authorA,
            inboxRelays = listOf("wss://a-inbox.example"),
            outboxRelays = listOf("wss://a-outbox.example"),
            fetchedAtMs = 0L
        )
        val contentTargets = OutboxRouter.authorContentRelays(
            authorRelays = authorRelays,
            configuredReadRelays = listOf("wss://relay.nostu.be")
        )
        assertEquals(listOf("wss://a-outbox.example", "wss://relay.nostu.be"), contentTargets)

        val privateTargets = OutboxRouter.privateListRelays(
            privateRelays = listOf("ws://127.0.0.1:4869", "wss://private.home.example"),
            ownOutboxRelays = listOf("wss://me-outbox.example"),
            ownInboxRelays = listOf("wss://me-inbox.example"),
            configuredRelays = listOf("wss://relay.nostu.be"),
            metadataRelays = listOf("wss://purplepag.es")
        )
        assertEquals("ws://127.0.0.1:4869", privateTargets[0])
        assertEquals("wss://private.home.example", privateTargets[1])
        assertTrue("wss://me-outbox.example" in privateTargets)
        assertTrue("wss://purplepag.es" in privateTargets)
    }

    @Test
    fun allowsLoopbackWsForPrivateRelaysOnly() {
        assertEquals("ws://127.0.0.1:4869", OutboxRouter.normalizeRelayUrl("ws://127.0.0.1:4869/", allowLocalWs = true))
        assertEquals("wss://relay.example.com", OutboxRouter.normalizeRelayUrl("wss://relay.example.com/", allowLocalWs = false))
        assertNull(OutboxRouter.normalizeRelayUrl("ws://public-insecure.example", allowLocalWs = false))
        assertNull(OutboxRouter.normalizeRelayUrl("https://not-a-relay.example", allowLocalWs = true))
    }
}
