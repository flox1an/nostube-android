package be.nostu.android.core.nostr

import be.nostu.android.player.PlaybackUrlLadder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class NostrCoreTest {

    @Test
    fun `nip19 encodes and decodes npub and nsec cleanly`() {
        val sampleHex = "3bf0c63fcb93463407af97a5e5ee64fa883d107ef9e558472c4eb9aaaefa459d"
        val npub = Nip19.encodeNpub(sampleHex)
        assertTrue(npub.startsWith("npub1"))
        val decoded = Nip19.decodeToHex(npub)
        assertNotNull(decoded)
        assertEquals("npub", decoded!!.first)
        assertEquals(sampleHex, decoded.second)
    }

    @Test
    fun `event json keeps empty content and tags so relays accept it`() {
        // Same settings RelayPool uses for the EVENT payload.
        val relayJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; encodeDefaults = false; explicitNulls = false }
        val event = NostrEvent(id = "a".repeat(64), pubkey = "b".repeat(64), createdAt = 1L, kind = NostrKinds.MUTE_LIST, sig = "c".repeat(128))
        val obj = relayJson.parseToJsonElement(relayJson.encodeToString(NostrEvent.serializer(), event)).jsonObject
        assertEquals("", obj["content"]!!.jsonPrimitive.content)
        assertEquals(0, obj["tags"]!!.jsonArray.size)
    }

    @Test
    fun `nip71 parser extracts imeta variants, blossom failover ladder, chapters and subtitles`() {
        val sha = "a".repeat(64)
        val event = NostrEvent(
            id = "b".repeat(64),
            pubkey = "c".repeat(64),
            createdAt = 1_700_000_000L,
            kind = NostrKinds.VIDEO_HORIZONTAL,
            tags = listOf(
                listOf("d", "demo-video-1"),
                listOf("title", "Sovereign Video on Nostr"),
                listOf("duration", "742"),
                listOf(
                    "imeta",
                    "url https://blossom.primal.net/$sha.mp4",
                    "m video/mp4",
                    "x $sha",
                    "dim 1920x1080",
                    "image https://blossom.primal.net/thumb.jpg",
                    "fallback https://mirror.example.com/$sha.mp4"
                ),
                listOf("text-track", "https://blossom.primal.net/en.vtt", "en"),
                listOf("t", "nostr"),
                listOf("t", "bitcoin")
            ),
            content = "Full walkthrough.\n00:00 Intro\n03:15 Blossom Failover\n10:40 Q&A",
            sig = "d".repeat(128)
        )

        val video = Nip71Parser.parseVideoEvent(
            event = event,
            relayUrl = "wss://relay.nostu.be",
            blossomFallbackServers = listOf("https://cdn.satellite.earth")
        )

        assertNotNull(video)
        assertEquals("Sovereign Video on Nostr", video!!.title)
        assertEquals(742L, video.durationSeconds)
        assertFalse(video.isShort)
        assertEquals("1080p", video.variants.first().qualityLabel)
        assertEquals(3, video.allPlaybackUrls.size)
        assertTrue(video.allPlaybackUrls.contains("https://cdn.satellite.earth/$sha.mp4"))
        assertEquals(3, video.chapters.size)
        assertEquals(195L, video.chapters[1].startSeconds)
        assertEquals("Blossom Failover", video.chapters[1].title)
        assertEquals(1, video.subtitles.size)
        assertEquals("en", video.subtitles.first().language)
    }

    @Test
    fun `nip71 detects vertical shorts`() {
        val event = NostrEvent(
            id = "e".repeat(64),
            pubkey = "f".repeat(64),
            createdAt = 1_700_000_000L,
            kind = NostrKinds.VIDEO_VERTICAL,
            tags = listOf(
                listOf("d", "short-1"),
                listOf("title", "Quick Clip"),
                listOf("imeta", "url https://cdn.example.com/clip.mp4", "dim 1080x1920")
            ),
            content = "",
            sig = "1".repeat(128)
        )
        val parsed = Nip71Parser.parseVideoEvent(event)
        assertNotNull(parsed)
        assertTrue(parsed!!.isShort)
    }

    @Test
    fun `duration formatting handles minutes and hours with tabular precision`() {
        assertEquals("0:45", Nip71Parser.formatDuration(45))
        assertEquals("12:04", Nip71Parser.formatDuration(724))
        assertEquals("1:05:09", Nip71Parser.formatDuration(3909))
    }

    @Test
    fun `nostr crypto signs and verifies schnorr event`() {
        val (priv, pub) = NostrCrypto.generateKeyPair()
        val unsigned = UnsignedNostrEvent(
            pubkey = pub,
            createdAt = 1_700_000_123L,
            kind = NostrKinds.TEXT_NOTE,
            tags = listOf(listOf("t", "nostube")),
            content = "Hello from NosTube Android"
        )
        val signed = NostrCrypto.signEvent(unsigned, priv)
        assertTrue(NostrCrypto.verifyEvent(signed))
    }

    @Test
    fun `content safety blocks private ips, detects nsfw platforms, and excludes non-blossom cdns`() {
        assertTrue(ContentSafety.isAllowedEventMediaUrl("https://blossom.primal.net/video.mp4"))
        assertFalse(ContentSafety.isAllowedEventMediaUrl("http://127.0.0.1/secret.mp4"))
        assertFalse(ContentSafety.isAllowedEventMediaUrl("http://192.168.1.5/lan.mp4"))
        assertFalse(ContentSafety.isAllowedEventMediaUrl("https://user:pass@example.com/a.mp4"))

        assertTrue(ContentSafety.hasNsfwPlatformAttributes(listOf(listOf("t", "NSFW"))))
        assertTrue(ContentSafety.hasNsfwPlatformAttributes(listOf(listOf("d", "xhamster-123"))))
        assertFalse(ContentSafety.hasNsfwPlatformAttributes(listOf(listOf("t", "bitcoin"))))

        assertEquals(NsfwFilterMode.HIDE, ContentSafety.effectiveNsfwFilter(NsfwFilterMode.SHOW, ageConfirmed = false))
        assertEquals(NsfwFilterMode.SHOW, ContentSafety.effectiveNsfwFilter(NsfwFilterMode.SHOW, ageConfirmed = true))

        val sha = "a".repeat(64)
        assertNotNull(ContentSafety.extractBlossomHash("https://blossom.primal.net/$sha.mp4"))
        assertEquals(null, ContentSafety.extractBlossomHash("https://video.nostr.build/$sha.mp4"))
    }

    @Test
    fun `playback url ladder fails over hls segments and merges discovered mirrors`() {
        val segHash = "1".repeat(64)
        val masterHash = "2".repeat(64)
        val ladder = PlaybackUrlLadder(
            initialUrls = listOf("https://blossom.primal.net/$masterHash.m3u8"),
            blossomServers = listOf(
                BlossomServerConfig("https://cdn.satellite.earth", "satellite"),
                BlossomServerConfig("https://blossom.oxtr.dev", "oxtr")
            ),
            sha256Hint = masterHash,
            authorPubkey = "a".repeat(64)
        )

        val segUrl = "https://blossom.primal.net/$segHash.ts"
        val candidates = ladder.candidatesFor(segUrl)
        assertTrue(candidates.contains(segUrl))
        assertTrue(candidates.contains("https://cdn.satellite.earth/$segHash.ts"))
        assertTrue(candidates.contains("https://blossom.oxtr.dev/$segHash.ts"))

        ladder.markFailed(segUrl)
        val afterFail = ladder.candidatesFor(segUrl)
        assertFalse(afterFail.contains(segUrl))
        assertEquals("https://cdn.satellite.earth/$segHash.ts", afterFail.first())

        assertTrue(ladder.mergeDiscovered(listOf("https://mirror.new.example/$masterHash.m3u8")))
        assertTrue(ladder.allUrls.contains("https://mirror.new.example/$masterHash.m3u8"))
    }

    @Test
    fun `timeline zap parser decodes bolt11 amount and video timestamp`() {
        assertEquals(210L, TimelineZapParser.decodeBolt11Sats("lnbc2100n1p3test"))
        assertEquals(5000L, TimelineZapParser.decodeBolt11Sats("lnbc50u1p3test"))
        assertEquals(100_000L, TimelineZapParser.decodeBolt11Sats("lnbc1m1p3test"))

        val zapReqJson = """{"id":"${"a".repeat(64)}","pubkey":"${"b".repeat(64)}","created_at":1700000000,"kind":9734,"tags":[["amount","21000"],["timestamp","124"]],"content":"Great segment!","sig":"${"c".repeat(128)}"}"""
        val receipt = NostrEvent(
            id = "d".repeat(64),
            pubkey = "e".repeat(64),
            createdAt = 1_700_000_010L,
            kind = NostrKinds.ZAP_RECEIPT,
            tags = listOf(
                listOf("bolt11", "lnbc210n1p3test"),
                listOf("description", zapReqJson)
            ),
            content = "",
            sig = "f".repeat(128)
        )

        val parsed = TimelineZapParser.parseZapReceipt(receipt)
        assertNotNull(parsed)
        assertEquals(21L, parsed!!.amountSats)
        assertEquals(124L, parsed.timestampSeconds)
        assertEquals("Great segment!", parsed.comment)
    }

    @Test
    fun `search client maps external nostube search hits with blossom failover`() {
        val sha = "7".repeat(64)
        val client = SearchClient()
        val hit = ExternalSearchHitDto(
            eventId = "8".repeat(64),
            title = "MeiliSearch Result",
            contentPreview = "00:00 Start\n01:30 Demo",
            pubkey = "9".repeat(64),
            kind = NostrKinds.VIDEO_HORIZONTAL,
            createdAt = 1_700_000_000L,
            duration = 240.0,
            thumbnail = "https://blossom.primal.net/thumb.jpg",
            videoUrl = "https://blossom.primal.net/$sha.mp4",
            tags = listOf("nostr", "android"),
            dimensions = "1920x1080"
        )
        val mapped = client.mapHitToVideoItem(hit, listOf("https://cdn.satellite.earth"))
        assertNotNull(mapped)
        assertEquals("MeiliSearch Result", mapped!!.title)
        assertEquals(2, mapped.chapters.size)
        assertTrue(mapped.allPlaybackUrls.contains("https://cdn.satellite.earth/$sha.mp4"))
    }

    @Test
    fun `imgproxy builder generates preset urls and video frame fallback thumbnails`() {
        val sha = "a".repeat(64)
        val author = "b".repeat(64)

        val thumbUrl = ImgproxyUrlBuilder.resolveVideoThumbnailUrl(
            rawThumbnailUrl = "https://blossom.primal.net/$sha.jpg",
            primaryVideoUrl = null,
            primaryVideoSha256 = null,
            authorPubkey = author,
            blossomFallbackServers = listOf("https://cdn.satellite.earth")
        )
        assertNotNull(thumbUrl)
        assertTrue(thumbUrl!!.startsWith("https://imgproxy.nostu.be/v1/preset/feed-preview-v1/$sha.jpg?"))
        assertTrue(thumbUrl.contains("xs=blossom.primal.net"))
        assertTrue(thumbUrl.contains("xs=cdn.satellite.earth"))
        assertTrue(thumbUrl.contains("as=$author"))

        // Missing thumbnail falls back to server-side video frame extraction via video sha256!
        val extractedFrameUrl = ImgproxyUrlBuilder.resolveVideoThumbnailUrl(
            rawThumbnailUrl = null,
            primaryVideoUrl = "https://blossom.primal.net/$sha.mp4",
            primaryVideoSha256 = sha,
            authorPubkey = author
        )
        assertNotNull(extractedFrameUrl)
        assertTrue(extractedFrameUrl!!.startsWith("https://imgproxy.nostu.be/v1/preset/feed-preview-v1/$sha.mp4?"))
    }

    @Test
    fun `nip19 encodes and decodes naddr with relay hints`() {
        val pubkey = "3bf0c63fcb93463407af97a5e5ee64fa883d107ef9e558472c4eb9aaaefa459d"
        val relays = listOf("wss://relay.nostu.be", "wss://relay.damus.io")
        val naddr = Nip19.encodeNaddr(
            kind = NostrKinds.RELAY_SET,
            pubkeyHex = pubkey,
            identifier = "bitcoin-video",
            relays = relays
        )
        assertTrue(naddr.startsWith("naddr1"))

        val decoded = Nip19.decodeNaddr("nostr:$naddr")
        assertNotNull(decoded)
        assertEquals(NostrKinds.RELAY_SET, decoded!!.kind)
        assertEquals(pubkey, decoded.pubkey)
        assertEquals("bitcoin-video", decoded.identifier)
        assertEquals(relays, decoded.relays)
    }

    @Test
    fun `relay browsing normalizes urls and validates nip51 relay sets`() {
        assertEquals("wss://relay.damus.io", RelayBrowsing.normalizeBrowseRelay("relay.damus.io/").getOrThrow())
        assertTrue(RelayBrowsing.normalizeBrowseRelay("https://example.com").isFailure)
        assertTrue(RelayBrowsing.normalizeBrowseRelay("wss://user:pass@relay.example.com").isFailure)

        val pubkey = "a".repeat(64)
        val validSetEvent = NostrEvent(
            id = "1".repeat(64),
            pubkey = pubkey,
            createdAt = 1_700_000_000L,
            kind = NostrKinds.RELAY_SET,
            tags = listOf(
                listOf("d", "curated"),
                listOf("title", "Curated Video Relays"),
                listOf("relay", "wss://relay.nostu.be/"),
                listOf("relay", "wss://relay.damus.io"),
                listOf("relay", "wss://relay.nostu.be")
            ),
            content = "",
            sig = "2".repeat(128)
        )
        val parsed = RelayBrowsing.relaySetSource(validSetEvent).getOrThrow()
        assertEquals("Curated Video Relays", parsed.title)
        assertEquals(listOf("wss://relay.nostu.be", "wss://relay.damus.io"), parsed.relays)
        assertNotNull(parsed.address)
        assertEquals("30002:$pubkey:curated", RelayBrowsing.sourceKey(parsed))

        // Private-only / empty set fails
        val emptySetEvent = validSetEvent.copy(tags = listOf(listOf("d", "private-only")))
        assertTrue(RelayBrowsing.relaySetSource(emptySetEvent).isFailure)

        // Too many relays (> 12) fails
        val oversizedTags = listOf(listOf("d", "huge")) + (1..13).map { listOf("relay", "wss://r$it.example.com") }
        assertTrue(RelayBrowsing.relaySetSource(validSetEvent.copy(tags = oversizedTags)).isFailure)
    }

    @Test
    fun `daily grouping keeps at most one long video and one short per creator per utc day`() {
        fun sampleVideo(id: String, pubkey: String, publishedAt: Long, isShort: Boolean = false) = VideoItem(
            id = id,
            kind = if (isShort) NostrKinds.VIDEO_VERTICAL else NostrKinds.VIDEO_HORIZONTAL,
            dTag = id,
            pubkey = pubkey,
            title = "Video $id",
            description = "",
            thumbnailUrl = null,
            blurhash = null,
            durationSeconds = 60,
            publishedAt = publishedAt,
            createdAt = publishedAt,
            hashtags = emptyList(),
            variants = emptyList(),
            subtitles = emptyList(),
            chapters = emptyList(),
            contentWarning = null,
            isShort = isShort,
            relayUrl = null
        )

        val day1Morning = 1_700_010_000L
        val day1Evening = 1_700_040_000L
        val day2 = 1_700_120_000L
        val alice = "a".repeat(64)
        val bob = "b".repeat(64)

        val input = listOf(
            sampleVideo("alice-long-1", alice, day1Morning, isShort = false),
            sampleVideo("alice-long-2", alice, day1Evening, isShort = false),
            sampleVideo("alice-short-1", alice, day1Morning, isShort = true),
            sampleVideo("alice-day2", alice, day2, isShort = false),
            sampleVideo("bob-long-1", bob, day1Morning, isShort = false)
        )

        val grouped = FeedFilterPipeline.applyDailyGrouping(input, enabled = true)
        assertEquals(listOf("alice-day2", "alice-long-2", "alice-short-1", "bob-long-1"), grouped.map { it.id })

        val ungrouped = FeedFilterPipeline.applyDailyGrouping(input, enabled = false)
        assertEquals(5, ungrouped.size)
    }

    @Test
    fun `trust filter enforces thresholds and whitelists self and followed authors`() {
        val me = "1".repeat(64)
        val followed = "2".repeat(64)
        val trusted = "3".repeat(64)
        val lowPersonal = "4".repeat(64)
        val lowGlobal = "5".repeat(64)
        val unknown = "6".repeat(64)

        val details = mapOf(
            trusted to TrustScoreDetail(
                score = 0.55,
                validators = mapOf("nostube:video_creator_activity" to 0.35)
            ),
            lowPersonal to TrustScoreDetail(
                score = 0.30,
                validators = mapOf("nostube:video_creator_activity" to 0.80)
            ),
            lowGlobal to TrustScoreDetail(
                score = 0.80,
                validators = mapOf("nostube:video_creator_activity" to 0.10)
            )
        )

        fun videoFor(pk: String) = VideoItem(
            id = "vid-$pk",
            kind = NostrKinds.VIDEO_HORIZONTAL,
            dTag = pk,
            pubkey = pk,
            title = "T",
            description = "",
            thumbnailUrl = null,
            blurhash = null,
            durationSeconds = 30,
            publishedAt = 1_700_000_000L,
            createdAt = 1_700_000_000L,
            hashtags = emptyList(),
            variants = emptyList(),
            subtitles = emptyList(),
            chapters = emptyList(),
            contentWarning = null,
            isShort = false,
            relayUrl = null
        )

        val videos = listOf(me, followed, trusted, lowPersonal, lowGlobal, unknown).map { videoFor(it) }
        val result = FeedFilterPipeline.filterFeed(
            videos = videos,
            groupPerDay = false,
            trustFilterEnabled = true,
            trustScoresLoaded = true,
            currentUserPubkey = me,
            followedPubkeys = setOf(followed),
            trustDetails = details
        )

        assertEquals(listOf(me, followed, trusted), result.videos.map { it.pubkey })
        assertEquals(3, result.trustHiddenCount)

        // While trust scores are still loading, nothing is prematurely hidden
        val loadingResult = FeedFilterPipeline.filterFeed(
            videos = videos,
            groupPerDay = false,
            trustFilterEnabled = true,
            trustScoresLoaded = false,
            currentUserPubkey = me,
            followedPubkeys = setOf(followed),
            trustDetails = emptyMap()
        )
        assertEquals(6, loadingResult.videos.size)
        assertEquals(0, loadingResult.trustHiddenCount)
    }

    @Test
    fun `mixed feed layout interleaves landscape and vertical short blocks preserving contextual short indices`() {
        fun item(id: String, publishedAt: Long, isShort: Boolean) = VideoItem(
            id = id,
            kind = if (isShort) NostrKinds.VIDEO_VERTICAL else NostrKinds.VIDEO_HORIZONTAL,
            dTag = id,
            pubkey = "a".repeat(64),
            title = id,
            description = "",
            thumbnailUrl = null,
            blurhash = null,
            durationSeconds = 30,
            publishedAt = publishedAt,
            createdAt = publishedAt,
            hashtags = emptyList(),
            variants = emptyList(),
            subtitles = emptyList(),
            chapters = emptyList(),
            contentWarning = null,
            isShort = isShort,
            relayUrl = null
        )

        val videos = listOf(
            item("L1", 1000L, isShort = false),
            item("L2", 900L, isShort = false),
            item("S1", 850L, isShort = true),
            item("S2", 840L, isShort = true),
            item("S3", 830L, isShort = true),
            item("S4", 820L, isShort = true),
            item("L3", 800L, isShort = false),
            item("S5", 700L, isShort = true)
        )

        val plan = MixedFeedLayout.buildMixedPlan(
            videos = videos,
            wideColumns = 1,
            shortColumns = 2,
            wideRowsPerBlock = 2,
            shortRowsPerBlock = 2
        )

        // Newest is L1 -> 2 landscape rows, then 2 short rows (4 shorts), then 1 landscape row, then 1 short row
        assertEquals(listOf("S1", "S2", "S3", "S4", "S5"), plan.allShorts.map { it.id })
        assertEquals(6, plan.rows.size)
        assertTrue(plan.rows[0] is MixedFeedRow.LandscapeRow)
        assertTrue(plan.rows[1] is MixedFeedRow.LandscapeRow)
        val firstShortRow = plan.rows[2] as MixedFeedRow.ShortsRow
        val secondShortRow = plan.rows[3] as MixedFeedRow.ShortsRow
        assertEquals(0, firstShortRow.startIndexInAllShorts)
        assertTrue(firstShortRow.isFirstInBlock)
        assertFalse(firstShortRow.isLastInBlock)
        assertEquals(2, secondShortRow.startIndexInAllShorts)
        assertFalse(secondShortRow.isFirstInBlock)
        assertTrue(secondShortRow.isLastInBlock)
        assertTrue(plan.rows[4] is MixedFeedRow.LandscapeRow)
        val lastShortRow = plan.rows[5] as MixedFeedRow.ShortsRow
        assertEquals(4, lastShortRow.startIndexInAllShorts)
        assertEquals(listOf("S5"), lastShortRow.shorts.map { it.id })

        // When newest item is a short, portrait block leads
        val shortFirstPlan = MixedFeedLayout.buildMixedPlan(
            videos = listOf(item("S_NEW", 2000L, isShort = true), item("L_OLD", 1000L, isShort = false)),
            wideColumns = 1,
            shortColumns = 2
        )
        assertTrue(shortFirstPlan.rows.first() is MixedFeedRow.ShortsRow)
    }

    @Test
    fun `nip19 decodes npub, nevent, note, naddr entities and extracts mentioned pubkeys`() {
        val pubkey = "3bf0c63fcb93463407af97a5e5ee64fa883d107ef9e558472c4eb9aaaefa459d"
        val eventId = "a".repeat(64)
        val npub = Nip19.encodeNpub(pubkey)
        val nevent = Nip19.encodeNevent(eventId, pubkey, NostrKinds.VIDEO_VERTICAL, listOf("wss://relay.nostu.be"))
        val note = Nip19.encodeNote(eventId)

        val decodedProfile = Nip19.decodeEntity("nostr:$npub") as? NostrEntity.Profile
        assertNotNull(decodedProfile)
        assertEquals(pubkey, decodedProfile!!.pubkey)

        val decodedEvent = Nip19.decodeEntity("nostr:$nevent") as? NostrEntity.Event
        assertNotNull(decodedEvent)
        assertEquals(eventId, decodedEvent!!.eventId)
        assertEquals(pubkey, decodedEvent.author)
        assertEquals(NostrKinds.VIDEO_VERTICAL, decodedEvent.kind)
        assertEquals(listOf("wss://relay.nostu.be"), decodedEvent.relays)

        val decodedNote = Nip19.decodeEntity("nostr:$note") as? NostrEntity.Event
        assertNotNull(decodedNote)
        assertEquals(eventId, decodedNote!!.eventId)

        val commentText = "Shoutout to nostr:$npub for sharing nostr:$nevent!"
        assertEquals(listOf(pubkey), Nip19.extractMentionedPubkeys(commentText))
    }
}
