package be.nostu.android.core.nostr

/**
 * Cached engagement counts (NIP-25 likes & NIP-57 zaps) for a video.
 */
data class VideoEngagement(
    val reactionCount: Int = 0,
    val zapTotalSats: Long = 0L,
    val fetchedAtMs: Long = 0L
)

/**
 * Parsed NIP-65 (kind 10002) relay list for an author.
 * - [inboxRelays]: "read" or unmarked relays where others send reactions, zaps, and replies to this author.
 * - [outboxRelays]: "write" or unmarked relays where this author publishes their videos (and where clients
 *   often also publish reactions/zaps alongside the video).
 */
data class AuthorRelayList(
    val pubkey: String,
    val inboxRelays: List<String>,
    val outboxRelays: List<String>,
    val fetchedAtMs: Long
) {
    /** Prioritized relays for discovering reactions & zaps targeting this author's videos. */
    val engagementRelays: List<String>
        get() = (inboxRelays + outboxRelays).distinct()
}

/**
 * Relay-grouped plan for fetching engagement (reactions + zaps) for a batch of videos
 * with minimal redundant WebSocket subscriptions.
 */
data class EngagementQueryPlan(
    val commonRelays: List<String>,
    val commonVideos: List<VideoItem>,
    val extraRelayGroups: Map<String, List<VideoItem>>
)

object EngagementAggregator {
    const val MAX_ENGAGEMENT_RELAYS_PER_VIDEO = 8
    const val MAX_EXTRA_AUTHOR_RELAYS_PER_AUTHOR = 4
    const val DEFAULT_CACHE_TTL_MS = 5 * 60 * 1000L // 5 minutes
    const val AUTHOR_RELAYS_TTL_MS = 30 * 60 * 1000L // 30 minutes

    /** Parses a NIP-65 kind-10002 event into normalized inbox (read) and outbox (write) relays. */
    fun parseNip65RelayList(
        pubkey: String,
        event: NostrEvent?,
        nowMs: Long = System.currentTimeMillis()
    ): AuthorRelayList {
        val inbox = mutableListOf<String>()
        val outbox = mutableListOf<String>()
        event?.tags?.forEach { tag ->
            if (tag.size >= 2 && tag[0] == "r") {
                val normalized = RelayBrowsing.normalizeBrowseRelay(tag[1]).getOrNull() ?: return@forEach
                when (tag.getOrNull(2)?.lowercase()) {
                    "read" -> inbox.add(normalized)
                    "write" -> outbox.add(normalized)
                    else -> {
                        inbox.add(normalized)
                        outbox.add(normalized)
                    }
                }
            }
        }
        return AuthorRelayList(
            pubkey = pubkey,
            inboxRelays = inbox.distinct(),
            outboxRelays = outbox.distinct(),
            fetchedAtMs = nowMs
        )
    }

    /**
     * NIP-25 reaction check: "+", empty string, or any emoji (e.g. "❤️", "🤙", "🔥") counts as a like;
     * "-" is an explicit downvote/dislike and is excluded from the like count.
     */
    fun isPositiveReaction(event: NostrEvent): Boolean {
        if (event.kind != NostrKinds.REACTION) return false
        return event.content.trim() != "-"
    }

    /**
     * Computes prioritized relays for the NIP-57 `kind 9734` Zap Request `["relays", ...]` tag,
     * telling the recipient's Lightning wallet where to publish the `kind 9735` Zap Receipt:
     * 1. Recipient's NIP-65 inbox relays (read / unmarked)
     * 2. Video's source relay
     * 3. App's configured write relays & sender's NIP-65 outbox relays
     * 4. Recipient's NIP-65 outbox relays & default zap relays as fallback
     */
    fun zapRequestRelays(
        video: VideoItem,
        recipientRelays: AuthorRelayList?,
        senderOutboxRelays: List<String>,
        configuredWriteRelays: List<String>,
        maxRelays: Int = 10
    ): List<String> {
        val raw = buildList {
            recipientRelays?.inboxRelays?.take(4)?.let { addAll(it) }
            video.relayUrl?.let { add(it) }
            addAll(configuredWriteRelays)
            addAll(senderOutboxRelays.take(3))
            recipientRelays?.outboxRelays?.take(2)?.let { addAll(it) }
            addAll(DefaultNosTubeConfig.ZAP_RELAYS)
        }
        return raw
            .mapNotNull { RelayBrowsing.normalizeBrowseRelay(it).getOrNull() }
            .distinct()
            .take(maxRelays)
    }

    /**
     * Computes prioritized relays for publishing a NIP-25 `kind 7` Reaction:
     * 1. Sender's outbox & app's configured write relays
     * 2. Recipient's NIP-65 inbox relays (read / unmarked)
     * 3. Video's source relay
     * 4. Recipient's NIP-65 outbox relays (fallback)
     */
    fun reactionPublishRelays(
        video: VideoItem,
        recipientRelays: AuthorRelayList?,
        senderOutboxRelays: List<String>,
        configuredWriteRelays: List<String>,
        maxRelays: Int = 10
    ): List<String> {
        val raw = buildList {
            addAll(configuredWriteRelays)
            addAll(senderOutboxRelays)
            recipientRelays?.inboxRelays?.take(4)?.let { addAll(it) }
            video.relayUrl?.let { add(it) }
            recipientRelays?.outboxRelays?.take(2)?.let { addAll(it) }
        }
        return raw
            .mapNotNull { RelayBrowsing.normalizeBrowseRelay(it).getOrNull() }
            .distinct()
            .take(maxRelays)
    }

    /**
     * Computes the prioritized list of relays to query for a single video's reactions & zaps:
     * configured read relays + video source relay + author NIP-65 inbox + author NIP-65 outbox (+ zap relays).
     */
    fun targetRelaysForVideo(
        video: VideoItem,
        configuredReadRelays: List<String>,
        authorRelays: AuthorRelayList?,
        includeZapRelays: Boolean = true,
        maxRelays: Int = MAX_ENGAGEMENT_RELAYS_PER_VIDEO
    ): List<String> {
        val raw = buildList {
            addAll(configuredReadRelays)
            video.relayUrl?.let { add(it) }
            if (authorRelays != null) {
                addAll(authorRelays.inboxRelays.take(MAX_EXTRA_AUTHOR_RELAYS_PER_AUTHOR))
                addAll(authorRelays.outboxRelays.take(MAX_EXTRA_AUTHOR_RELAYS_PER_AUTHOR))
            }
            if (includeZapRelays) {
                addAll(DefaultNosTubeConfig.ZAP_RELAYS)
            }
        }
        return raw
            .mapNotNull { RelayBrowsing.normalizeBrowseRelay(it).getOrNull() }
            .distinct()
            .take(maxRelays)
    }

    /**
     * Splits a batch of videos into:
     * 1. A single common query over configured read relays + zap relays + video source relays.
     * 2. Per-relay targeted queries only for author NIP-65 inbox/outbox relays that are NOT already
     *    covered by the common relays — grouping multiple videos by the same author/relay into one REQ.
     */
    fun buildBatchQueryPlan(
        videos: List<VideoItem>,
        configuredReadRelays: List<String>,
        authorRelayLists: Map<String, AuthorRelayList>,
        includeZapRelays: Boolean = true
    ): EngagementQueryPlan {
        val commonRelays = buildList {
            addAll(configuredReadRelays)
            if (includeZapRelays) addAll(DefaultNosTubeConfig.ZAP_RELAYS)
            videos.mapNotNull { it.relayUrl }.forEach { add(it) }
        }
            .mapNotNull { RelayBrowsing.normalizeBrowseRelay(it).getOrNull() }
            .distinct()
            .take(MAX_ENGAGEMENT_RELAYS_PER_VIDEO)

        val commonSet = commonRelays.toSet()
        val extraGroups = LinkedHashMap<String, MutableList<VideoItem>>()

        for (video in videos) {
            val authorRelays = authorRelayLists[video.pubkey] ?: continue
            val extras = authorRelays.engagementRelays
                .filter { it !in commonSet }
                .take(MAX_EXTRA_AUTHOR_RELAYS_PER_AUTHOR)
            for (relay in extras) {
                extraGroups.getOrPut(relay) { mutableListOf() }.add(video)
            }
        }

        return EngagementQueryPlan(
            commonRelays = commonRelays,
            commonVideos = videos,
            extraRelayGroups = extraGroups
        )
    }

    /**
     * Builds combined NIP-25 reaction + NIP-57 zap filters for a list of videos (by `#e` and `#a`).
     * Each addressable video gets its own `#a` reaction filter so a single viral video cannot
     * consume the relay's per-filter `limit` and starve neighboring videos in the batch.
     */
    fun buildEngagementFilters(videos: List<VideoItem>): List<NostrFilter> {
        if (videos.isEmpty()) return emptyList()
        val ids = videos.map { it.id }.distinct()
        val coords = videos.mapNotNull { v ->
            v.dTag?.takeIf { it.isNotBlank() }?.let { "${v.kind}:${v.pubkey}:$it" }
        }.distinct()

        return buildList {
            // Separate reaction and zap filters so high reaction counts never crowd out zap receipts
            add(
                NostrFilter(
                    kinds = listOf(NostrKinds.REACTION),
                    eTags = ids,
                    limit = 500
                )
            )
            add(
                NostrFilter(
                    kinds = listOf(NostrKinds.ZAP_RECEIPT),
                    eTags = ids,
                    limit = 300
                )
            )
            // One `#a` reaction filter per addressable video so each gets its own full limit budget
            for (coord in coords) {
                add(
                    NostrFilter(
                        kinds = listOf(NostrKinds.REACTION),
                        aTags = listOf(coord),
                        limit = 500
                    )
                )
            }
            if (coords.isNotEmpty()) {
                add(
                    NostrFilter(
                        kinds = listOf(NostrKinds.ZAP_RECEIPT),
                        aTags = coords,
                        limit = 300
                    )
                )
            }
        }
    }

    /**
     * Resolves which videos in [videosById] / [videosByCoord] an incoming reaction or zap event targets.
     */
    fun matchTargetVideoIds(
        event: NostrEvent,
        videosById: Map<String, VideoItem>,
        videosByCoord: Map<String, VideoItem>
    ): Set<String> {
        val matched = LinkedHashSet<String>(2)
        for (eId in event.allTagValues("e")) {
            if (eId in videosById) matched.add(eId)
        }
        for (aCoord in event.allTagValues("a")) {
            videosByCoord[aCoord]?.let { matched.add(it.id) }
        }
        return matched
    }
}
