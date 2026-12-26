package be.nostu.android.data.repository

import be.nostu.android.core.nostr.AuthorRelayList
import be.nostu.android.core.nostr.BlossomBlobDescriptor
import be.nostu.android.core.nostr.BlossomDeleteClient
import be.nostu.android.core.nostr.BlossomDeleteOutcome
import be.nostu.android.core.nostr.BlossomServerConfig
import be.nostu.android.core.nostr.BrowseSource
import be.nostu.android.core.nostr.CommunityAction
import be.nostu.android.core.nostr.ContentSafety
import be.nostu.android.core.nostr.DefaultNosTubeConfig
import be.nostu.android.core.nostr.EngagementAggregator
import be.nostu.android.core.nostr.LiveStreamStore
import be.nostu.android.core.nostr.MuteListParser
import be.nostu.android.core.nostr.MuteListSnapshot
import be.nostu.android.core.nostr.OutboxRouter
import be.nostu.android.core.nostr.OutgoingDeliveryManager
import be.nostu.android.core.nostr.buildChannelLiveFilters
import be.nostu.android.core.nostr.Nip19
import be.nostu.android.core.nostr.Nip71Parser
import be.nostu.android.core.nostr.NostrEvent
import be.nostu.android.core.nostr.NostrEntity
import be.nostu.android.core.nostr.NostrFilter
import be.nostu.android.core.nostr.NostrKinds
import be.nostu.android.core.nostr.NostubePresetContent
import be.nostu.android.core.nostr.ProfileMetadata
import be.nostu.android.core.nostr.RelayBrowsing
import be.nostu.android.core.nostr.RelayConfig
import be.nostu.android.core.nostr.RelayConnectionState
import be.nostu.android.core.nostr.RelayPool
import be.nostu.android.core.nostr.RelayPublishResult
import be.nostu.android.core.nostr.SignerManager
import be.nostu.android.core.nostr.TimelineZap
import be.nostu.android.core.nostr.TimelineZapParser
import be.nostu.android.core.nostr.UnsignedNostrEvent
import be.nostu.android.core.nostr.VideoChapter
import be.nostu.android.core.nostr.VideoComment
import be.nostu.android.core.nostr.VideoEngagement
import be.nostu.android.core.nostr.VideoItem
import be.nostu.android.core.nostr.VideoSubtitle
import be.nostu.android.core.nostr.VideoVariant
import be.nostu.android.core.nostr.allowLocalhostMedia
import be.nostu.android.data.local.AppPreferences
import be.nostu.android.data.local.NosTubeDatabase
import be.nostu.android.util.ignoringErrors
import be.nostu.android.data.local.OwnUpload
import be.nostu.android.data.local.PlaylistEntity
import be.nostu.android.data.local.PlaylistItemEntity
import be.nostu.android.data.local.ProfileEntity
import be.nostu.android.data.local.SubscriptionEntity
import be.nostu.android.data.local.VideoEntity
import be.nostu.android.data.local.WatchHistoryEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class PublishedVideo(
    val item: VideoItem,
    val relayCount: Int,
    val relayFailures: List<RelayPublishResult> = emptyList()
)

/** What a video deletion achieved: relays that took the kind 5, blobs removed, blobs a server refused. */
data class DeletionSummary(val relays: Int, val blobsDeleted: Int, val blobsRefused: Int)

/** The user's kind 0 on relays is newer than the version the editor loaded; reload before saving. */
class ProfileChangedElsewhere : IllegalStateException("Profile changed elsewhere")

data class ChannelPlaylist(
    val id: String,
    val pubkey: String,
    val title: String,
    val description: String,
    val image: String?,
    val videoIds: List<String>,
    val videoCoords: List<String>,
    val videos: List<VideoItem> = emptyList(),
    val createdAt: Long
)

data class ChannelExtras(
    val playlists: List<ChannelPlaylist> = emptyList(),
    val likedVideos: List<VideoItem> = emptyList(),
    val followingPubkeys: List<String> = emptyList(),
    val isLoading: Boolean = false
)

/**
 * Cache-first reactive repository bridging the Room SQLite cache and the live Nostr RelayPool.
 * Feeds render immediately from Room while fresh NIP-71 events & kind 0 profiles stream in.
 */
class VideoRepository(
    private val db: NosTubeDatabase,
    private val relayPool: RelayPool,
    private val signerManager: SignerManager,
    private val preferences: AppPreferences? = null,
    private val deliveryManager: OutgoingDeliveryManager? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }

    private val pendingProfilePubkeys = ConcurrentHashMap.newKeySet<String>()
    private val fetchedProfilePubkeys = ConcurrentHashMap.newKeySet<String>()
    private val channelFetchedAt = ConcurrentHashMap<String, Long>()
    private val authorVideosFetchedAt = ConcurrentHashMap<String, Long>()
    private val channelExtrasMap = ConcurrentHashMap<String, MutableStateFlow<ChannelExtras>>()
    private val authorLoadingMap = ConcurrentHashMap<String, MutableStateFlow<Boolean>>()
    private val pendingVideoEntities = ConcurrentHashMap<String, VideoEntity>()
    // Re-decoding the four JSON columns of every row on every Room emission dominated feed mapping.
    // Keyed by video id and validated against the column text, so a row rewrite misses and old entries age out.
    private data class DecodedVideoJson(
        val hashtagsJson: String,
        val variantsJson: String,
        val subtitlesJson: String,
        val chaptersJson: String,
        val hashtags: List<String>,
        val variants: List<VideoVariant>,
        val subtitles: List<VideoSubtitle>,
        val chapters: List<VideoChapter>,
    )
    private val decodedJsonCache = android.util.LruCache<String, DecodedVideoJson>(512)
    // NIP-09 deletions whose target is not cached yet, held until that target arrives (web deferred-deletions).
    private val heldDeletions = ConcurrentHashMap<String, NostrEvent>()
    private val heldDeletionsByTarget = ConcurrentHashMap<String, MutableSet<String>>()
    private var videoFlushJob: Job? = null
    private var profileBatchJob: Job? = null
    private var feedSubscriptionJob: Job? = null
    private var browseSubscriptionJob: Job? = null
    private var relaySetsSyncJob: Job? = null
    private var blossomFallbackUrls: List<String> = DefaultNosTubeConfig.DEFAULT_BLOSSOM_SERVERS.map { it.url }

    private val _activePreset = MutableStateFlow(NostubePresetContent())
    val activePreset: StateFlow<NostubePresetContent> = _activePreset.asStateFlow()

    // Direct-mode custom relay / relay-set browsing (mirrors nostu.be RelayBrowsingContext)
    private val _activeBrowseSource = MutableStateFlow<BrowseSource?>(null)
    val activeBrowseSource: StateFlow<BrowseSource?> = _activeBrowseSource.asStateFlow()
    private val _browseLongVideos = MutableStateFlow<List<VideoItem>>(emptyList())
    private val _browseShorts = MutableStateFlow<List<VideoItem>>(emptyList())

    // NIP-51 Favorite Relays (kind 10012) & Relay Sets (kind 30002)
    private val _favoriteRelayUrls = MutableStateFlow<List<String>>(emptyList())
    val favoriteRelayUrls: StateFlow<List<String>> = _favoriteRelayUrls.asStateFlow()
    private val _nip51RelaySets = MutableStateFlow<List<BrowseSource>>(emptyList())
    val nip51RelaySets: StateFlow<List<BrowseSource>> = _nip51RelaySets.asStateFlow()
    private val _relaySetsLoading = MutableStateFlow(false)
    val relaySetsLoading: StateFlow<Boolean> = _relaySetsLoading.asStateFlow()

    // NIP-51 Mute List (kind 10000) for the signed-in user (public + decrypted private entries)
    private val _muteList = MutableStateFlow(MuteListSnapshot.EMPTY)
    val muteList: StateFlow<MuteListSnapshot> = _muteList.asStateFlow()
    private val _mutedPubkeys = MutableStateFlow<Set<String>>(emptySet())
    val mutedPubkeys: StateFlow<Set<String>> = _mutedPubkeys.asStateFlow()
    private var latestMuteListEvent: NostrEvent? = null
    private var decryptedPrivateMuteCiphertext: String? = null
    private var muteListSyncJob: Job? = null
    private var mutePrivateDecryptJob: Job? = null
    private var latestMediaFollowsEvent: NostrEvent? = null

    // User's own NIP-65 (kind 10002) outbox/inbox relays + personal private relays
    private val _ownNip65Relays = MutableStateFlow<List<RelayConfig>>(emptyList())
    val ownNip65Relays: StateFlow<List<RelayConfig>> = _ownNip65Relays.asStateFlow()
    private val _ownOutboxRelays = MutableStateFlow<List<String>>(emptyList())
    private val _ownInboxRelays = MutableStateFlow<List<String>>(emptyList())
    private val _privateRelays = MutableStateFlow<List<String>>(emptyList())
    private var ownRelayListSyncedForPubkey: String? = null
    private val ownRelayListMutex = kotlinx.coroutines.sync.Mutex()

    fun updatePrivateRelays(urls: List<String>) {
        val normalized = urls.mapNotNull { OutboxRouter.normalizeRelayUrl(it, allowLocalWs = true) }.distinct()
        val prev = _privateRelays.value
        _privateRelays.value = normalized
        if (normalized.isNotEmpty()) {
            relayPool.connectEphemeralRelays(normalized)
        }
        if (normalized != prev) {
            signerManager.account.value.pubkeyHex?.let { syncMuteListFromRelays(it) }
        }
    }

    fun syncOwnRelayList(pubkey: String) {
        scope.launch { ensureOwnRelayListSynced(pubkey) }
    }

    fun clearOwnRelayList() {
        ownRelayListSyncedForPubkey = null
        _ownNip65Relays.value = emptyList()
        _ownOutboxRelays.value = emptyList()
        _ownInboxRelays.value = emptyList()
    }

    // User's own NIP-25 likes (event IDs & addressable coordinates) for persistent red hearts
    private val _likedVideoKeys = MutableStateFlow<Set<String>>(emptySet())
    val likedVideoKeys: StateFlow<Set<String>> = _likedVideoKeys.asStateFlow()
    private var ownLikesSyncJob: Job? = null

    // Videos currently awaiting a real NIP-57 kind-9735 Zap Receipt after opening a Lightning invoice
    private val _pendingZapVideoIds = MutableStateFlow<Set<String>>(emptySet())
    val pendingZapVideoIds: StateFlow<Set<String>> = _pendingZapVideoIds.asStateFlow()

    // Videos whose zap was confirmed by a genuine kind-9735 receipt (keeps bolt glowing gold)
    private val _zappedVideoIds = MutableStateFlow<Set<String>>(emptySet())
    val zappedVideoIds: StateFlow<Set<String>> = _zappedVideoIds.asStateFlow()
    private var ownZapsSyncJob: Job? = null

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val liveStreamStore = LiveStreamStore()
    private val _liveStreams = MutableStateFlow<List<VideoItem>>(emptyList())
    val liveStreams: StateFlow<List<VideoItem>> = _liveStreams.asStateFlow()

    private fun refreshActiveLiveStreams(nowSecs: Long = System.currentTimeMillis() / 1000L) {
        val preset = _activePreset.value
        _liveStreams.value = liveStreamStore.activeVideoItems(
            nowSecs = nowSecs,
            blockedPubkeys = preset.blockedPubkeys.toSet(),
            blockedEvents = preset.blockedEvents.toSet()
        )
    }

    private fun ingestLiveStream(event: NostrEvent, nowSecs: Long) {
        val preset = _activePreset.value
        val accepted = liveStreamStore.ingest(
            event = event,
            nowSecs = nowSecs,
            blockedPubkeys = preset.blockedPubkeys.toSet(),
            blockedEvents = preset.blockedEvents.toSet()
        ) ?: return
        refreshActiveLiveStreams(nowSecs)
        enqueueProfileFetch(accepted.hostPubkey)
        if (accepted.publisherPubkey != accepted.hostPubkey) {
            enqueueProfileFetch(accepted.publisherPubkey)
        }
    }

    // Cached NIP-65 author relay lists (pubkey -> AuthorRelayList) with TTL
    private val authorRelayListCache = ConcurrentHashMap<String, AuthorRelayList>()
    private val inFlightAuthorRelays = ConcurrentHashMap.newKeySet<String>()

    // Deduplicated per-video engagement cache (reactions by liker pubkey, zaps by receipt event ID)
    private val reactionLikersByVideo = ConcurrentHashMap<String, MutableSet<String>>()
    private val nip45ReactionCountByVideo = ConcurrentHashMap<String, Int>()
    private val zapAmountsByVideo = ConcurrentHashMap<String, ConcurrentHashMap<String, Long>>()
    private val engagementFetchedAtMs = ConcurrentHashMap<String, Long>()
    private val inFlightEngagementVideoIds = ConcurrentHashMap.newKeySet<String>()
    private val pendingEngagementVideos = ConcurrentHashMap<String, VideoItem>()
    private var engagementBatchJob: Job? = null

    private val _videoEngagement = MutableStateFlow<Map<String, VideoEngagement>>(emptyMap())
    val videoEngagement: StateFlow<Map<String, VideoEngagement>> = _videoEngagement.asStateFlow()

    init {
        scope.launch {
            db.playlistDao().insertPlaylist(
                PlaylistEntity(id = NosTubeDatabase.WATCH_LATER_PLAYLIST_ID, name = "Watch Later")
            )
        }
    }

    fun updateBlossomFallbackServers(urls: List<String>) {
        blossomFallbackUrls = urls
    }

    private fun deletionTargetKeys(deletion: NostrEvent): Set<String> {
        val out = LinkedHashSet<String>()
        for (tag in deletion.tags) {
            if (tag.size < 2) continue
            when (tag[0]) {
                "e" -> tag[1].takeIf { it.isNotBlank() }?.let { out.add(it) }
                "a" -> {
                    val parts = tag[1].split(":")
                    val kind = parts.getOrNull(0)?.toIntOrNull()
                    if (kind != null && parts.getOrNull(1) == deletion.pubkey) {
                        out.add("$kind:${deletion.pubkey}:${parts.drop(2).joinToString(":")}")
                    }
                }
            }
        }
        return out
    }

    private fun videoTargetKeys(video: VideoItem): List<String> = buildList {
        add(video.id)
        video.dTag?.let { add("${video.kind}:${video.pubkey}:$it") }
    }

    private fun releaseHeldDeletion(key: String, deletion: NostrEvent) {
        heldDeletions.remove(key)
        for (target in deletionTargetKeys(deletion)) {
            heldDeletionsByTarget[target]?.let { keys ->
                keys.remove(key)
                if (keys.isEmpty()) heldDeletionsByTarget.remove(target, keys)
            }
        }
    }

    private suspend fun applyDeletionToTarget(deletion: NostrEvent, target: String): Boolean {
        if (target.contains(':')) {
            val parts = target.split(":")
            val kind = parts.getOrNull(0)?.toIntOrNull() ?: return false
            val pubkey = parts.getOrNull(1) ?: return false
            val dTag = parts.drop(2).joinToString(":")
            if (pubkey != deletion.pubkey) return false
            val entity = db.videoDao().getByCoordinate(pubkey, kind, dTag) ?: return false
            if (deletion.createdAt < entity.createdAt) return false
            db.videoDao().deleteByCoordinate(pubkey, kind, dTag)
            return true
        }
        val entity = db.videoDao().getById(target) ?: return false
        if (entity.pubkey != deletion.pubkey || deletion.createdAt < entity.createdAt) return false
        db.videoDao().deleteById(entity.id)
        return true
    }

    private fun removeFromBrowseDeletion(deletion: NostrEvent, targets: Set<String>): Boolean {
        var hit = false
        fun filter(list: List<VideoItem>): List<VideoItem> = list.filterNot { video ->
            val match = video.pubkey == deletion.pubkey &&
                deletion.createdAt >= video.createdAt &&
                videoTargetKeys(video).any { it in targets }
            if (match) hit = true
            match
        }
        val longs = _browseLongVideos.value
        val filteredLongs = filter(longs)
        if (filteredLongs.size != longs.size) _browseLongVideos.value = filteredLongs
        val shorts = _browseShorts.value
        val filteredShorts = filter(shorts)
        if (filteredShorts.size != shorts.size) _browseShorts.value = filteredShorts
        return hit
    }

    /** Processes an incoming NIP-09 deletion; if its target is not cached yet, holds it until it arrives. */
    private suspend fun processDeletionEvent(event: NostrEvent) {
        val targets = deletionTargetKeys(event)
        if (targets.isEmpty()) return
        removeFromBrowseDeletion(event, targets)
        for (target in targets) {
            applyDeletionToTarget(event, target)
        }
        val key = event.id + event.sig
        if (heldDeletions.containsKey(key)) return
        heldDeletions[key] = event
        for (target in targets) {
            heldDeletionsByTarget
                .computeIfAbsent(target) { ConcurrentHashMap.newKeySet() }
                .add(key)
        }
        if (heldDeletions.size > 10_000) {
            val oldest = heldDeletions.keys.firstOrNull() ?: return
            heldDeletions[oldest]?.let { releaseHeldDeletion(oldest, it) }
        }
    }

    /** True when a held deletion already deletes [video]; removes the cache row too if present. */
    private suspend fun isVideoDeletedByHeld(video: VideoItem): Boolean {
        var deleted = false
        for (target in videoTargetKeys(video)) {
            val keys = heldDeletionsByTarget[target]?.toList() ?: continue
            for (key in keys) {
                val deletion = heldDeletions[key] ?: continue
                if (deletion.pubkey == video.pubkey && deletion.createdAt >= video.createdAt) {
                    deleted = true
                }
            }
        }
        if (deleted) ignoringErrors { db.videoDao().deleteById(video.id) }
        return deleted
    }

    private fun withDeletionFilters(filters: List<NostrFilter>): List<NostrFilter> {
        val deletions = filters.mapNotNull { f ->
            if (f.kinds?.contains(NostrKinds.DELETION) == true) null
            else NostrFilter(
                kinds = listOf(NostrKinds.DELETION),
                authors = f.authors,
                since = f.since,
                until = f.until,
                limit = f.limit
            )
        }.distinct()
        return filters + deletions
    }

    /**
     * Batches incoming video upserts every 350ms so Room emits once per burst
     * instead of 80 times/second during initial relay hydration — keeps scrolling 60fps smooth!
     */
    private fun enqueueVideoUpsert(entity: VideoEntity) {
        pendingVideoEntities[entity.id] = entity
        if (videoFlushJob?.isActive == true) return
        videoFlushJob = scope.launch {
            delay(350)
            val batch = pendingVideoEntities.values.toList()
            batch.forEach { pendingVideoEntities.remove(it.id) }
            if (batch.isNotEmpty()) {
                val existingById = db.videoDao().getByIds(batch.map { it.id }).associateBy { it.id }
                val engagementSnapshot = _videoEngagement.value
                val merged = batch.map { incoming ->
                    val existing = existingById[incoming.id]
                    val cached = engagementSnapshot[incoming.id]
                    val bestReactions = maxOf(
                        incoming.reactionCount,
                        existing?.reactionCount ?: 0,
                        cached?.reactionCount ?: 0
                    )
                    val bestZaps = maxOf(
                        incoming.zapTotalSats,
                        existing?.zapTotalSats ?: 0L,
                        cached?.zapTotalSats ?: 0L
                    )
                    val bestComments = maxOf(incoming.commentCount, existing?.commentCount ?: 0)
                    if (bestReactions != incoming.reactionCount ||
                        bestZaps != incoming.zapTotalSats ||
                        bestComments != incoming.commentCount
                    ) {
                        incoming.copy(
                            reactionCount = bestReactions,
                            zapTotalSats = bestZaps,
                            commentCount = bestComments
                        )
                    } else {
                        incoming
                    }
                }
                // Rows that did not change are not rewritten: a REPLACE invalidates every `videos` observer.
                val changed = merged
                    .map { incoming -> existingById[incoming.id]?.let { incoming.copy(cachedAt = it.cachedAt) } ?: incoming }
                    .filter { it != existingById[it.id] }
                if (changed.isNotEmpty()) db.videoDao().upsertAll(changed)
            }
        }
    }

    fun observeChannelLiveStream(pubkey: String): Flow<VideoItem?> =
        combine(
            _liveStreams,
            _activePreset,
            _muteList
        ) { _, preset, mutes ->
            liveStreamStore.liveStreamForHost(
                hostPubkey = pubkey,
                nowSecs = System.currentTimeMillis() / 1000L,
                blockedPubkeys = preset.blockedPubkeys.mapTo(HashSet()) { it.lowercase() } + mutes.allPubkeys,
                blockedEvents = preset.blockedEvents.mapTo(HashSet()) { it.lowercase() } + mutes.allEventIds
            )?.takeUnless { mutes.isVideoMuted(it) }
        }.distinctUntilChanged().flowOn(Dispatchers.Default)

    fun fetchChannelLive(pubkey: String) {
        val filters = buildChannelLiveFilters(pubkey, System.currentTimeMillis() / 1000L)
        if (filters.isEmpty()) return
        scope.launch {
            val authorRelays = resolveAuthorRelaysBatch(listOf(pubkey))[pubkey]?.outboxRelays.orEmpty()
            val targetRelays = (relayPool.configuredReadRelayUrls() + authorRelays).distinct()
            if (authorRelays.isNotEmpty()) {
                relayPool.connectEphemeralRelays(authorRelays)
            }
            relayPool.subscribe(
                filters = filters,
                relayUrls = targetRelays.ifEmpty { null },
                closeOnEose = true,
                eoseTimeoutMs = 4_500L
            ).collect { (_, event) ->
                if (event.kind == NostrKinds.LIVE_EVENT) {
                    ingestLiveStream(event, System.currentTimeMillis() / 1000L)
                }
            }
        }
    }

    fun observeLiveStreams(hideNsfw: Boolean = true): Flow<List<VideoItem>> =
        combine(
            _liveStreams,
            _activePreset,
            _muteList
        ) { streams, preset, mutes ->
            val blockedAuthors = preset.blockedPubkeys.mapTo(HashSet()) { it.lowercase() }
            val blockedEvents = preset.blockedEvents.mapTo(HashSet()) { it.lowercase() }
            val nsfwAuthors = preset.nsfwPubkeys.mapTo(HashSet()) { it.lowercase() }
            streams
                .filter {
                    it.pubkey.lowercase() !in blockedAuthors &&
                        it.creatorPubkey.lowercase() !in blockedAuthors &&
                        it.id.lowercase() !in blockedEvents &&
                        !mutes.isVideoMuted(it)
                }
                .filter {
                    !hideNsfw || (
                        it.contentWarning == null &&
                            it.pubkey.lowercase() !in nsfwAuthors &&
                            it.creatorPubkey.lowercase() !in nsfwAuthors
                        )
                }
        }.distinctUntilChanged().flowOn(Dispatchers.Default)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun observeFilteredFeed(
        browseFlow: StateFlow<List<VideoItem>>,
        localFlow: () -> Flow<List<VideoEntity>>,
        hideNsfw: Boolean
    ): Flow<List<VideoItem>> =
        _activeBrowseSource.flatMapLatest { source ->
            val rawFlow: Flow<List<VideoItem>> = if (source != null) {
                browseFlow
            } else {
                localFlow().conflate().map { list -> list.map { it.toDomain() } }
            }
            combine(
                rawFlow,
                _activePreset,
                _muteList,
                _videoEngagement
            ) { items, preset, mutes, engagementMap ->
                val blockedAuthors = preset.blockedPubkeys.mapTo(HashSet()) { it.lowercase() }
                val blockedEvents = preset.blockedEvents.mapTo(HashSet()) { it.lowercase() }
                val nsfwAuthors = preset.nsfwPubkeys.mapTo(HashSet()) { it.lowercase() }
                deduplicateAddressable(items)
                    .filter {
                        it.pubkey.lowercase() !in blockedAuthors &&
                            it.id.lowercase() !in blockedEvents &&
                            !mutes.isVideoMuted(it)
                    }
                    .filter { !hideNsfw || (it.contentWarning == null && it.pubkey.lowercase() !in nsfwAuthors) }
                    .map { applyEngagement(it, engagementMap[it.id]) }
            }.distinctUntilChanged().flowOn(Dispatchers.Default)
        }

    fun observeHomeVideos(hideNsfw: Boolean = true): Flow<List<VideoItem>> =
        observeFilteredFeed(_browseLongVideos, { db.videoDao().observeLongVideos(180) }, hideNsfw)

    fun observeShorts(hideNsfw: Boolean = true): Flow<List<VideoItem>> =
        observeFilteredFeed(_browseShorts, { db.videoDao().observeShorts(120) }, hideNsfw)

    private fun applyEngagement(video: VideoItem, engagement: VideoEngagement?): VideoItem {
        if (engagement == null) return video
        val reactions = maxOf(video.reactionCount, engagement.reactionCount)
        val zaps = maxOf(video.zapTotalSats, engagement.zapTotalSats)
        return if (reactions != video.reactionCount || zaps != video.zapTotalSats) {
            video.copy(reactionCount = reactions, zapTotalSats = zaps)
        } else {
            video
        }
    }

    /** Deduplicates NIP-71 addressable videos by kind:pubkey:dTag keeping the newest revision. */
    private fun deduplicateAddressable(videos: List<VideoItem>): List<VideoItem> {
        val seenCoords = HashSet<String>()
        val result = ArrayList<VideoItem>(videos.size)
        for (v in videos.sortedByDescending { it.createdAt }) {
            val coord = v.dTag?.let { "${v.kind}:${v.pubkey}:$it" }
            if (coord == null || seenCoords.add(coord)) {
                result.add(v)
            }
        }
        return result.sortedByDescending { it.publishedAt }
    }

    fun observeVideosByAuthor(pubkey: String): Flow<List<VideoItem>> =
        db.videoDao().observeByAuthor(pubkey)
            .conflate()
            .map { list -> deduplicateAddressable(list.map { it.toDomain() }) }
            .flowOn(Dispatchers.Default)

    fun observeVideosByAuthors(pubkeys: List<String>): Flow<List<VideoItem>> =
        if (pubkeys.isEmpty()) MutableStateFlow(emptyList())
        else combine(
            db.videoDao().observeByAuthors(pubkeys)
                .conflate()
                .map { list -> deduplicateAddressable(list.map { it.toDomain() }) },
            _activePreset,
            _muteList
        ) { items, preset, mutes ->
            val blockedAuthors = preset.blockedPubkeys.mapTo(HashSet()) { it.lowercase() }
            val blockedEvents = preset.blockedEvents.mapTo(HashSet()) { it.lowercase() }
            items.filter {
                it.pubkey.lowercase() !in blockedAuthors &&
                    it.id.lowercase() !in blockedEvents &&
                    !mutes.isVideoMuted(it)
            }
        }.distinctUntilChanged().flowOn(Dispatchers.Default)

    fun observeVideoById(videoId: String): Flow<VideoItem?> =
        db.videoDao().observeById(videoId).map { it?.toDomain() }

    suspend fun getVideoById(videoId: String): VideoItem? =
        db.videoDao().getById(videoId)?.toDomain()

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    fun observeProfilesMap(): Flow<Map<String, ProfileMetadata>> =
        db.profileDao().observeAll()
            .conflate()
            .debounce(200)
            .map { entities -> entities.associate { it.pubkey to it.toDomain() } }
            .distinctUntilChanged()
            .flowOn(Dispatchers.Default)

    fun observeProfile(pubkey: String): Flow<ProfileMetadata?> =
        db.profileDao().observeByPubkey(pubkey).map { it?.toDomain() }

    fun observeWatchHistory(): Flow<List<WatchHistoryEntity>> =
        db.watchHistoryDao().observeHistory()

    fun observeSubscribedPubkeys(): Flow<List<String>> =
        db.subscriptionDao().observeSubscribedPubkeys()

    fun observeWatchLaterIds(): Flow<List<String>> =
        db.playlistDao().observeVideoIds(NosTubeDatabase.WATCH_LATER_PLAYLIST_ID)

    fun observePlaylists(): Flow<List<PlaylistEntity>> =
        db.playlistDao().observePlaylists()

    fun searchLocalVideos(query: String): Flow<List<VideoItem>> =
        combine(
            db.videoDao().searchLocal(query)
                .conflate()
                .map { list -> list.map { it.toDomain() } },
            _muteList
        ) { items, mutes ->
            items.filter { !mutes.isVideoMuted(it) }
        }.distinctUntilChanged().flowOn(Dispatchers.Default)

    /** Fetches Nostube's curator preset (kind 30078, d="nostube-presets") for moderation & NSFW lists. */
    fun fetchDefaultPreset(presetPubkey: String = ContentSafety.DEFAULT_PRESET_PUBKEY) {
        scope.launch {
            val filter = listOf(
                NostrFilter(
                    authors = listOf(presetPubkey),
                    kinds = listOf(ContentSafety.PRESET_EVENT_KIND),
                    dTags = listOf(ContentSafety.PRESET_D_TAG),
                    limit = 1
                )
            )
            relayPool.subscribe(filters = filter, closeOnEose = true, eoseTimeoutMs = 4500L)
                .collect { (_, event) ->
                    runCatching {
                        json.decodeFromString<NostubePresetContent>(event.content)
                    }.onSuccess { parsed ->
                        _activePreset.value = parsed
                        refreshActiveLiveStreams()
                    }
                }
        }
    }

    /** Starts or refreshes live NIP-71 video & shorts subscriptions across all connected relays. */
    fun refreshFeeds() {
        fetchDefaultPreset()
        feedSubscriptionJob?.cancel()
        feedSubscriptionJob = scope.launch {
            _isRefreshing.value = true
            relayPool.ensureRelaysConnected(DefaultNosTubeConfig.METADATA_RELAYS)
            val nowSecs = System.currentTimeMillis() / 1000L
            refreshActiveLiveStreams(nowSecs)
            val filters = withDeletionFilters(listOf(
                NostrFilter(
                    kinds = listOf(NostrKinds.VIDEO_HORIZONTAL, NostrKinds.VIDEO_HORIZONTAL_LEGACY),
                    limit = 80
                ),
                NostrFilter(
                    kinds = listOf(NostrKinds.VIDEO_VERTICAL, NostrKinds.VIDEO_VERTICAL_LEGACY),
                    limit = 60
                ),
                NostrFilter(
                    kinds = listOf(NostrKinds.LIVE_EVENT),
                    since = nowSecs - 24 * 3600L,
                    limit = 300
                )
            ))
            // Stop spinner once relays finish their initial EOSE (or the subscription timeout passes).
            relayPool.subscribe(
                filters = filters,
                closeOnEose = false,
                eoseTimeoutMs = 4_000L,
                onEose = { _isRefreshing.value = false }
            ).collect { (relayUrl, event) ->
                if (event.kind == NostrKinds.DELETION) {
                    processDeletionEvent(event)
                    return@collect
                }
                if (event.kind == NostrKinds.LIVE_EVENT) {
                    ingestLiveStream(event, System.currentTimeMillis() / 1000L)
                    return@collect
                }
                val preset = _activePreset.value
                if (event.pubkey in preset.blockedPubkeys || event.id in preset.blockedEvents) {
                    return@collect
                }
                val parsed = Nip71Parser.parseVideoEvent(
                    event = event,
                    relayUrl = relayUrl,
                    blossomFallbackServers = blossomFallbackUrls,
                    nsfwPubkeys = preset.nsfwPubkeys.toSet()
                )
                if (parsed != null && !isVideoDeletedByHeld(parsed)) {
                    enqueueVideoUpsert(parsed.toEntity())
                    enqueueProfileFetch(parsed.pubkey)
                }
            }
        }
    }

    /**
     * Switches between default configured relays (`null`) and a direct-mode custom relay or relay set.
     * Direct mode queries only `source.relays` using ephemeral connections and never mutates the user's
     * configured read/publish relays or overwrites Room's per-video relay attribution.
     */
    fun selectBrowseSource(source: BrowseSource?) {
        browseSubscriptionJob?.cancel()
        _activeBrowseSource.value = source
        if (source == null) {
            _browseLongVideos.value = emptyList()
            _browseShorts.value = emptyList()
            relayPool.disconnectUnusedEphemeralRelays()
            return
        }
        startBrowseSourceSubscription(source)
    }

    fun refreshActiveBrowseSource() {
        val current = _activeBrowseSource.value
        if (current != null) {
            startBrowseSourceSubscription(current)
        } else {
            refreshFeeds()
        }
    }

    private fun startBrowseSourceSubscription(source: BrowseSource) {
        browseSubscriptionJob?.cancel()
        _browseLongVideos.value = emptyList()
        _browseShorts.value = emptyList()
        if (source.relays.isEmpty()) return

        browseSubscriptionJob = scope.launch {
            _isRefreshing.value = true
            val targetRelays = source.relays.take(RelayBrowsing.MAX_BROWSE_RELAYS)
            relayPool.disconnectUnusedEphemeralRelays(keepUrls = targetRelays.toSet())
            relayPool.connectEphemeralRelays(targetRelays)

            val filters = withDeletionFilters(listOf(
                NostrFilter(
                    kinds = listOf(NostrKinds.VIDEO_HORIZONTAL, NostrKinds.VIDEO_HORIZONTAL_LEGACY),
                    limit = 100
                ),
                NostrFilter(
                    kinds = listOf(NostrKinds.VIDEO_VERTICAL, NostrKinds.VIDEO_VERTICAL_LEGACY),
                    limit = 60
                )
            ))
            val longMap = ConcurrentHashMap<String, VideoItem>()
            val shortMap = ConcurrentHashMap<String, VideoItem>()
            var flushJob: Job? = null

            fun scheduleFlush() {
                if (flushJob?.isActive == true) return
                flushJob = launch {
                    delay(200)
                    _browseLongVideos.value = longMap.values.toList()
                    _browseShorts.value = shortMap.values.toList()
                }
            }

            relayPool.subscribe(
                filters = filters,
                relayUrls = targetRelays,
                closeOnEose = false,
                eoseTimeoutMs = 4_000L,
                onEose = { _isRefreshing.value = false }
            ).collect { (url, event) ->
                if (event.kind == NostrKinds.DELETION) {
                    processDeletionEvent(event)
                    return@collect
                }
                val preset = _activePreset.value
                if (event.pubkey in preset.blockedPubkeys || event.id in preset.blockedEvents) return@collect
                val parsed = Nip71Parser.parseVideoEvent(
                    event = event,
                    relayUrl = url,
                    blossomFallbackServers = blossomFallbackUrls,
                    nsfwPubkeys = preset.nsfwPubkeys.toSet()
                ) ?: return@collect
                if (isVideoDeletedByHeld(parsed)) return@collect
                if (parsed.isShort) {
                    shortMap[parsed.id] = parsed
                } else {
                    longMap[parsed.id] = parsed
                }
                enqueueProfileFetch(parsed.pubkey)
                scheduleFlush()
            }
        }
    }

    /**
     * Fetches the logged-in user's NIP-51 Favorite Relays (kind 10012) and Relay Sets (kind 30002),
     * including any kind-30002 sets referenced via `a` tags in kind 10012.
     */
    fun syncRelaySetsFromRelays(pubkey: String) {
        relaySetsSyncJob?.cancel()
        relaySetsSyncJob = scope.launch {
            _relaySetsLoading.value = true
            try {
                val discoveryRelays = (relayPool.configuredReadRelayUrls() + DefaultNosTubeConfig.METADATA_RELAYS)
                    .distinct()
                    .take(RelayBrowsing.MAX_BROWSE_RELAYS)
                relayPool.connectEphemeralRelays(discoveryRelays)

                val ownEvents = mutableListOf<Pair<String, NostrEvent>>()
                val ownFilters = listOf(
                    NostrFilter(kinds = listOf(NostrKinds.FAVORITE_RELAYS), authors = listOf(pubkey), limit = 1),
                    NostrFilter(kinds = listOf(NostrKinds.RELAY_SET), authors = listOf(pubkey), limit = 100)
                )
                relayPool.subscribe(
                    filters = ownFilters,
                    relayUrls = discoveryRelays,
                    closeOnEose = true,
                    eoseTimeoutMs = 4500L
                ).collect { pair -> ownEvents.add(pair) }

                val latestFeedList = ownEvents
                    .map { it.second }
                    .filter { it.kind == NostrKinds.FAVORITE_RELAYS }
                    .maxByOrNull { it.createdAt }

                val favUrls = latestFeedList
                    ?.allTagValues("relay")
                    ?.mapNotNull { RelayBrowsing.normalizeBrowseRelay(it).getOrNull() }
                    ?.distinct()
                    .orEmpty()
                _favoriteRelayUrls.value = favUrls

                val refFilters = latestFeedList?.tags?.mapNotNull { tag ->
                    if (tag.size >= 2 && tag[0] == "a") {
                        val parts = tag[1].split(":")
                        if (parts.size >= 3 && parts[0] == NostrKinds.RELAY_SET.toString() && parts[1].length == 64) {
                            val refPubkey = parts[1].lowercase()
                            val identifier = parts.drop(2).joinToString(":")
                            NostrFilter(
                                kinds = listOf(NostrKinds.RELAY_SET),
                                authors = listOf(refPubkey),
                                dTags = listOf(identifier),
                                limit = 1
                            )
                        } else null
                    } else null
                }?.take(50).orEmpty()

                val referencedEvents = mutableListOf<Pair<String, NostrEvent>>()
                if (refFilters.isNotEmpty()) {
                    relayPool.subscribe(
                        filters = refFilters,
                        relayUrls = discoveryRelays,
                        closeOnEose = true,
                        eoseTimeoutMs = 4500L
                    ).collect { pair -> referencedEvents.add(pair) }
                }

                val setsByKey = LinkedHashMap<String, BrowseSource>()
                val allSetEvents = (ownEvents + referencedEvents)
                    .filter { it.second.kind == NostrKinds.RELAY_SET }
                    .sortedBy { it.second.createdAt }

                for ((seenRelay, event) in allSetEvents) {
                    val parsed = RelayBrowsing.relaySetSource(event, listOf(seenRelay)).getOrNull()
                    if (parsed != null) {
                        setsByKey[RelayBrowsing.sourceKey(parsed)] = parsed
                    }
                }
                _nip51RelaySets.value = setsByKey.values.toList()
            } finally {
                _relaySetsLoading.value = false
            }
        }
    }

    fun clearRelaySets() {
        relaySetsSyncJob?.cancel()
        _favoriteRelayUrls.value = emptyList()
        _nip51RelaySets.value = emptyList()
        _relaySetsLoading.value = false
    }

    /**
     * Looks up a kind-30002 relay set by `naddr1…` for preview BEFORE connecting to any member relays.
     */
    suspend fun resolveRelaySet(input: String): Result<BrowseSource> {
        val pointer = RelayBrowsing.decodeRelaySet(input).getOrElse { return Result.failure(it) }

        val discoveryRelays = (relayPool.configuredReadRelayUrls() + DefaultNosTubeConfig.METADATA_RELAYS)
            .distinct()
        val hintRelays = pointer.relays.mapNotNull { RelayBrowsing.normalizeBrowseRelay(it).getOrNull() }

        // Optionally check author's kind 10002 outbox relays
        val outboxRelays = mutableListOf<String>()
        ignoringErrors {
            val outboxFilter = listOf(
                NostrFilter(kinds = listOf(NostrKinds.RELAY_LIST), authors = listOf(pointer.pubkey), limit = 1)
            )
            var latestList: NostrEvent? = null
            relayPool.subscribe(
                filters = outboxFilter,
                relayUrls = discoveryRelays.take(RelayBrowsing.MAX_BROWSE_RELAYS),
                closeOnEose = true,
                eoseTimeoutMs = 3000L
            ).collect { (_, ev) ->
                if (latestList == null || ev.createdAt >= latestList!!.createdAt) latestList = ev
            }
            latestList?.tags?.forEach { tag ->
                if (tag.size >= 2 && tag[0] == "r" && tag.getOrNull(2) != "read") {
                    RelayBrowsing.normalizeBrowseRelay(tag[1]).getOrNull()?.let { outboxRelays.add(it) }
                }
            }
        }

        val lookupRelays = (hintRelays + outboxRelays + discoveryRelays)
            .distinct()
            .take(RelayBrowsing.MAX_BROWSE_RELAYS)
        if (lookupRelays.isEmpty()) {
            return Result.failure(IllegalStateException("No discovery relays available."))
        }
        relayPool.connectEphemeralRelays(lookupRelays)

        val seenRelays = mutableListOf<String>()
        var latestEvent: NostrEvent? = null
        val setFilter = listOf(
            NostrFilter(
                kinds = listOf(NostrKinds.RELAY_SET),
                authors = listOf(pointer.pubkey),
                dTags = listOf(pointer.identifier),
                limit = 1
            )
        )
        relayPool.subscribe(
            filters = setFilter,
            relayUrls = lookupRelays,
            closeOnEose = true,
            eoseTimeoutMs = 5000L
        ).collect { (relayUrl, ev) ->
            seenRelays.add(relayUrl)
            if (latestEvent == null || ev.createdAt > latestEvent!!.createdAt) {
                latestEvent = ev
            }
        }

        val event = latestEvent
            ?: return Result.failure(IllegalStateException("Relay set could not be found on discovery relays."))
        enqueueProfileFetch(event.pubkey)
        return RelayBrowsing.relaySetSource(event, seenRelays)
    }

    /** Persists search.nostu.be video & creator hits into Room for instant subsequent access. */
    suspend fun cacheSearchHits(videos: List<VideoItem>, people: List<be.nostu.android.core.nostr.PeopleSearchHitDto>) {
        if (videos.isNotEmpty()) {
            db.videoDao().upsertAll(videos.map { it.toEntity() })
            videos.forEach { enqueueProfileFetch(it.pubkey) }
        }
        people.forEach { p ->
            db.profileDao().upsert(
                ProfileEntity(
                    pubkey = p.pubkey,
                    name = p.name,
                    displayName = p.displayName,
                    picture = p.picture,
                    banner = null,
                    about = p.about,
                    nip05 = p.nip05,
                    lud16 = p.lud16,
                    lud06 = null,
                    website = null,
                    updatedAt = System.currentTimeMillis() / 1000L
                )
            )
        }
    }

    fun observeChannelExtras(pubkey: String): Flow<ChannelExtras> =
        combine(
            channelExtrasMap.computeIfAbsent(pubkey) { MutableStateFlow(ChannelExtras()) },
            _muteList
        ) { extras, mutes ->
            if (mutes.isEmpty) extras
            else extras.copy(
                likedVideos = extras.likedVideos.filterNot { mutes.isVideoMuted(it) },
                playlists = extras.playlists.map { pl ->
                    pl.copy(videos = pl.videos.filterNot { mutes.isVideoMuted(it) })
                }
            )
        }.distinctUntilChanged().flowOn(Dispatchers.Default)

    fun observeAuthorLoading(pubkey: String): StateFlow<Boolean> =
        authorLoadingMap.computeIfAbsent(pubkey) { MutableStateFlow(false) }.asStateFlow()

    /**
     * Lightweight, non-blocking background fetch of a single creator's videos & shorts.
     * Batches all Room writes via [enqueueVideoUpsert] so the UI thread never stutters.
     */
    fun fetchAuthorVideos(pubkey: String) {
        val now = System.currentTimeMillis()
        val last = authorVideosFetchedAt[pubkey] ?: 0L
        if (now - last < 5 * 60 * 1000L) return
        authorVideosFetchedAt[pubkey] = now

        val videoKinds = listOf(
            NostrKinds.VIDEO_HORIZONTAL,
            NostrKinds.VIDEO_VERTICAL,
            NostrKinds.VIDEO_HORIZONTAL_LEGACY,
            NostrKinds.VIDEO_VERTICAL_LEGACY
        )
        val loading = authorLoadingMap.computeIfAbsent(pubkey) { MutableStateFlow(false) }
        loading.value = true
        scope.launch {
            try {
                val authorRelays = resolveAuthorRelaysBatch(listOf(pubkey))[pubkey]
                val targets = OutboxRouter.authorContentRelays(authorRelays, relayPool.configuredReadRelayUrls())
                if (targets.isNotEmpty()) relayPool.connectEphemeralRelays(targets)
                val filters = withDeletionFilters(listOf(
                    NostrFilter(authors = listOf(pubkey), kinds = videoKinds, limit = 60)
                ))
                relayPool.subscribe(
                    filters = filters,
                    relayUrls = targets.ifEmpty { null },
                    closeOnEose = true,
                    eoseTimeoutMs = 4000L
                )
                    .collect { (relayUrl, event) ->
                        if (event.kind == NostrKinds.DELETION) {
                            processDeletionEvent(event)
                            return@collect
                        }
                        val parsed = Nip71Parser.parseVideoEvent(event, relayUrl, blossomFallbackUrls) ?: return@collect
                        if (isVideoDeletedByHeld(parsed)) return@collect
                        enqueueVideoUpsert(parsed.toEntity())
                    }
            } finally {
                loading.value = false
            }
        }
    }

    /** Fetches videos, playlists, likes, following & profile for a creator channel with 5-minute TTL cache. */
    fun fetchChannel(pubkey: String, force: Boolean = false) {
        fetchChannelLive(pubkey)
        val now = System.currentTimeMillis()
        val last = channelFetchedAt[pubkey] ?: 0L
        if (!force && now - last < 5 * 60 * 1000L) {
            enqueueProfileFetch(pubkey, force = false)
            return
        }
        channelFetchedAt[pubkey] = now
        authorVideosFetchedAt[pubkey] = now
        enqueueProfileFetch(pubkey, force = true)
        val extrasFlow = channelExtrasMap.computeIfAbsent(pubkey) { MutableStateFlow(ChannelExtras()) }
        extrasFlow.value = extrasFlow.value.copy(isLoading = true)
        val pending = java.util.concurrent.atomic.AtomicInteger(2)
        fun partDone() {
            if (pending.decrementAndGet() == 0) extrasFlow.value = extrasFlow.value.copy(isLoading = false)
        }
        val videoKinds = listOf(
            NostrKinds.VIDEO_HORIZONTAL,
            NostrKinds.VIDEO_VERTICAL,
            NostrKinds.VIDEO_HORIZONTAL_LEGACY,
            NostrKinds.VIDEO_VERTICAL_LEGACY
        )

        // 1. Author's own videos & shorts (NIP-65 outbox relays + configured read relays)
        scope.launch {
            try {
                val authorRelays = resolveAuthorRelaysBatch(listOf(pubkey))[pubkey]
                val targets = OutboxRouter.authorContentRelays(authorRelays, relayPool.configuredReadRelayUrls())
                if (targets.isNotEmpty()) relayPool.connectEphemeralRelays(targets)
                val filters = withDeletionFilters(listOf(
                    NostrFilter(authors = listOf(pubkey), kinds = videoKinds, limit = 80)
                ))
                relayPool.subscribe(
                    filters = filters,
                    relayUrls = targets.ifEmpty { null },
                    closeOnEose = true,
                    eoseTimeoutMs = 4500L
                )
                    .collect { (relayUrl, event) ->
                        if (event.kind == NostrKinds.DELETION) {
                            processDeletionEvent(event)
                            return@collect
                        }
                        val parsed = Nip71Parser.parseVideoEvent(event, relayUrl, blossomFallbackUrls) ?: return@collect
                        if (isVideoDeletedByHeld(parsed)) return@collect
                        enqueueVideoUpsert(parsed.toEntity())
                    }
            } finally {
                partDone()
            }
        }

        // 2. Author's Playlists (kind 30005), Likes (kind 7), and Following (kind 3)
        scope.launch {
            try {
                fetchChannelMeta(pubkey, videoKinds, extrasFlow)
            } finally {
                partDone()
            }
        }
    }

    private suspend fun fetchChannelMeta(
        pubkey: String,
        videoKinds: List<Int>,
        extrasFlow: MutableStateFlow<ChannelExtras>
    ) {
            val playlistsByD = LinkedHashMap<String, ChannelPlaylist>()
            val likedIdsOrder = LinkedHashMap<String, Long>() // eventId -> reaction createdAt
            val likedCoordsOrder = LinkedHashMap<String, Long>() // "kind:pk:d" -> reaction createdAt
            var latestContacts: NostrEvent? = null

            val metaFilters = listOf(
                NostrFilter(authors = listOf(pubkey), kinds = listOf(NostrKinds.CURATION_SET), limit = 40),
                NostrFilter(authors = listOf(pubkey), kinds = listOf(NostrKinds.REACTION), limit = 100),
                NostrFilter(authors = listOf(pubkey), kinds = listOf(NostrKinds.MEDIA_FOLLOWS), limit = 5)
            )
            relayPool.subscribe(filters = metaFilters, closeOnEose = true, eoseTimeoutMs = 4500L)
                .collect { (_, event) ->
                    when (event.kind) {
                        NostrKinds.CURATION_SET -> {
                            val dTag = event.tags.firstOrNull { it.firstOrNull() == "d" }?.getOrNull(1) ?: event.id
                            val prev = playlistsByD[dTag]
                            if (prev == null || event.createdAt > prev.createdAt) {
                                val title = event.tags.firstOrNull { it.firstOrNull() == "title" }?.getOrNull(1)?.takeIf { it.isNotBlank() } ?: dTag
                                val desc = event.tags.firstOrNull { it.firstOrNull() == "description" }?.getOrNull(1).orEmpty()
                                val img = event.tags.firstOrNull { it.firstOrNull() == "image" }?.getOrNull(1)?.takeIf { it.isNotBlank() }
                                val eIds = event.tags.filter { it.firstOrNull() == "e" && it.size >= 2 }.map { it[1] }.distinct()
                                val aCoords = event.tags.filter { it.firstOrNull() == "a" && it.size >= 2 }.map { it[1] }
                                    .filter { coord ->
                                        val k = coord.substringBefore(':').toIntOrNull()
                                        k in videoKinds
                                    }.distinct()
                                if (eIds.isNotEmpty() || aCoords.isNotEmpty()) {
                                    playlistsByD[dTag] = ChannelPlaylist(
                                        id = dTag, pubkey = pubkey, title = title, description = desc,
                                        image = img, videoIds = eIds, videoCoords = aCoords, createdAt = event.createdAt
                                    )
                                }
                            }
                        }

                        NostrKinds.REACTION -> {
                            if (event.content.trim() != "-") {
                                event.tags.lastOrNull { it.firstOrNull() == "e" && it.size >= 2 }?.getOrNull(1)?.let { eid ->
                                    val prev = likedIdsOrder[eid]
                                    if (prev == null || event.createdAt > prev) likedIdsOrder[eid] = event.createdAt
                                }
                                event.tags.lastOrNull { it.firstOrNull() == "a" && it.size >= 2 }?.getOrNull(1)?.let { coord ->
                                    val k = coord.substringBefore(':').toIntOrNull()
                                    if (k in videoKinds) {
                                        val prev = likedCoordsOrder[coord]
                                        if (prev == null || event.createdAt > prev) likedCoordsOrder[coord] = event.createdAt
                                    }
                                }
                            }
                        }

                        NostrKinds.MEDIA_FOLLOWS -> {
                            if (latestContacts == null || event.createdAt > latestContacts!!.createdAt) {
                                latestContacts = event
                            }
                        }
                    }
                }

            val following = latestContacts?.tags
                ?.filter { it.firstOrNull() == "p" && it.size >= 2 && it[1].length == 64 }
                ?.map { it[1].lowercase() }
                ?.distinct()
                .orEmpty()
            following.take(80).forEach { enqueueProfileFetch(it) }

            val initialPlaylists = playlistsByD.values.sortedByDescending { it.createdAt }
            extrasFlow.value = extrasFlow.value.copy(
                playlists = initialPlaylists,
                followingPubkeys = following
            )

            // 3. Resolve referenced videos for Playlists + Liked videos
            val allRefIds = (initialPlaylists.flatMap { it.videoIds } + likedIdsOrder.keys).distinct().take(120)
            val allRefCoords = (initialPlaylists.flatMap { it.videoCoords } + likedCoordsOrder.keys).distinct().take(100)
            val resolvedById = LinkedHashMap<String, VideoItem>()
            val resolvedByCoord = LinkedHashMap<String, VideoItem>()

            // Check Room cache first for instant display
            allRefIds.forEach { id ->
                db.videoDao().getById(id)?.toDomain()?.let { v ->
                    resolvedById[v.id] = v
                    v.dTag?.let { d -> resolvedByCoord["${v.kind}:${v.pubkey}:$d"] = v }
                }
            }

            val missingIds = allRefIds.filter { it !in resolvedById }
            val refFilters = buildList {
                if (missingIds.isNotEmpty()) {
                    add(NostrFilter(ids = missingIds.take(100), kinds = videoKinds, limit = 100))
                }
                val dTags = allRefCoords.mapNotNull { it.split(':').getOrNull(2)?.takeIf(String::isNotBlank) }.distinct()
                val coordAuthors = allRefCoords.mapNotNull { it.split(':').getOrNull(1)?.takeIf { pk -> pk.length == 64 } }.distinct()
                if (dTags.isNotEmpty() && coordAuthors.isNotEmpty()) {
                    add(NostrFilter(authors = coordAuthors.take(60), kinds = videoKinds, dTags = dTags.take(60), limit = 100))
                }
            }

            if (refFilters.isNotEmpty()) {
                relayPool.subscribe(filters = refFilters, closeOnEose = true, eoseTimeoutMs = 4500L)
                    .collect { (relayUrl, event) ->
                        val video = Nip71Parser.parseVideoEvent(event, relayUrl, blossomFallbackUrls) ?: return@collect
                        if (isVideoDeletedByHeld(video)) return@collect
                        enqueueVideoUpsert(video.toEntity())
                        enqueueProfileFetch(video.pubkey)
                        resolvedById[video.id] = video
                        video.dTag?.let { d -> resolvedByCoord["${video.kind}:${video.pubkey}:$d"] = video }
                    }
            }

            val resolvedPlaylists = initialPlaylists.map { pl ->
                val vids = (pl.videoIds.mapNotNull { resolvedById[it] } + pl.videoCoords.mapNotNull { resolvedByCoord[it] })
                    .distinctBy { it.id }
                pl.copy(videos = vids)
            }.filter { it.videos.isNotEmpty() || it.videoIds.isNotEmpty() || it.videoCoords.isNotEmpty() }

            val likedCombined = buildList {
                likedIdsOrder.entries.sortedByDescending { it.value }.forEach { (id, _) ->
                    resolvedById[id]?.let { add(it) }
                }
                likedCoordsOrder.entries.sortedByDescending { it.value }.forEach { (coord, _) ->
                    resolvedByCoord[coord]?.let { add(it) }
                }
            }.distinctBy { it.id }

            extrasFlow.value = extrasFlow.value.copy(
                playlists = resolvedPlaylists,
                likedVideos = likedCombined,
                followingPubkeys = following
            )
    }

    /** Searches relays via NIP-50 search filter and caches matching videos into Room. */
    fun searchRelays(query: String) {
        if (query.isBlank()) return
        scope.launch {
            val filters = listOf(
                NostrFilter(
                    kinds = listOf(NostrKinds.VIDEO_HORIZONTAL, NostrKinds.VIDEO_VERTICAL),
                    search = query.trim(),
                    limit = 40
                ),
                NostrFilter(
                    kinds = listOf(NostrKinds.VIDEO_HORIZONTAL, NostrKinds.VIDEO_VERTICAL),
                    tTags = listOf(query.trim().lowercase().removePrefix("#")),
                    limit = 40
                )
            )
            relayPool.subscribe(filters = filters, closeOnEose = true, eoseTimeoutMs = 4500L)
                .collect { (relayUrl, event) ->
                    val parsed = Nip71Parser.parseVideoEvent(event, relayUrl, blossomFallbackUrls) ?: return@collect
                    if (isVideoDeletedByHeld(parsed)) return@collect
                    enqueueVideoUpsert(parsed.toEntity())
                    enqueueProfileFetch(parsed.pubkey)
                }
        }
    }

    /**
     * Streams NIP-57 zap receipts (kind 9735) for a video across configured read relays,
     * ZAP_RELAYS, the video's source relay, and the author's NIP-65 inbox/outbox relays,
     * extracting timestamped zaps for the video scrubber timeline & live toast overlay.
     */
    fun observeVideoZaps(video: VideoItem): Flow<List<TimelineZap>> {
        val state = MutableStateFlow<List<TimelineZap>>(emptyList())
        scope.launch {
            relayPool.ensureRelaysConnected(DefaultNosTubeConfig.ZAP_RELAYS)
            val authorRelays = resolveAuthorRelaysBatch(listOf(video.pubkey))[video.pubkey]
            val targetRelays = EngagementAggregator.targetRelaysForVideo(
                video = video,
                configuredReadRelays = relayPool.configuredReadRelayUrls(),
                authorRelays = authorRelays,
                includeZapRelays = true
            )
            if (targetRelays.isNotEmpty()) {
                relayPool.connectEphemeralRelays(targetRelays)
            }
            val map = LinkedHashMap<String, TimelineZap>()
            val filters = buildList {
                add(NostrFilter(kinds = listOf(NostrKinds.ZAP_RECEIPT), eTags = listOf(video.id), limit = 150))
                video.dTag?.let { d ->
                    add(
                        NostrFilter(
                            kinds = listOf(NostrKinds.ZAP_RECEIPT),
                            aTags = listOf("${video.kind}:${video.pubkey}:$d"),
                            limit = 150
                        )
                    )
                }
            }
            relayPool.subscribe(
                filters = filters,
                relayUrls = targetRelays.ifEmpty { null },
                closeOnEose = false
            ).collect { (_, event) ->
                val zap = TimelineZapParser.parseZapReceipt(event) ?: return@collect
                if (map.putIfAbsent(zap.id, zap) == null) {
                    state.value = map.values.sortedWith(
                        compareBy<TimelineZap> { it.timestampSeconds ?: Long.MAX_VALUE }
                            .thenByDescending { it.amountSats }
                    )
                    enqueueProfileFetch(zap.senderPubkey)
                    if (recordZapInCache(video.id, zap.id, zap.amountSats)) {
                        publishEngagementSnapshot(setOf(video.id), persistToDb = true)
                    }
                }
            }
        }
        return state.asStateFlow()
    }

    /**
     * Resolves NIP-65 (kind 10002) inbox/outbox relay lists for a batch of author pubkeys in one REQ,
     * using an in-memory TTL cache so repeated lookups for the same creator are free.
     */
    private suspend fun resolveAuthorRelaysBatch(pubkeys: List<String>): Map<String, AuthorRelayList> {
        val now = System.currentTimeMillis()
        val distinct = pubkeys.distinct()
        val missing = distinct.filter { pk ->
            val cached = authorRelayListCache[pk]
            val fresh = cached != null && (now - cached.fetchedAtMs) < EngagementAggregator.AUTHOR_RELAYS_TTL_MS
            !fresh && inFlightAuthorRelays.add(pk)
        }
        if (missing.isNotEmpty()) {
            try {
                awaitAnyConnectedRelay()
                val discoveryRelays = (relayPool.configuredReadRelayUrls() + DefaultNosTubeConfig.METADATA_RELAYS)
                    .distinct()
                    .take(RelayBrowsing.MAX_BROWSE_RELAYS)
                if (discoveryRelays.isNotEmpty()) {
                    relayPool.connectEphemeralRelays(discoveryRelays)
                    val latestByAuthor = HashMap<String, NostrEvent>(missing.size)
                    ignoringErrors {
                        relayPool.subscribe(
                            filters = listOf(
                                NostrFilter(
                                    kinds = listOf(NostrKinds.RELAY_LIST),
                                    authors = missing,
                                    limit = missing.size * 2
                                )
                            ),
                            relayUrls = discoveryRelays,
                            closeOnEose = true,
                            eoseTimeoutMs = 3_000L
                        ).collect { (_, ev) ->
                            val prev = latestByAuthor[ev.pubkey]
                            if (prev == null || ev.createdAt >= prev.createdAt) {
                                latestByAuthor[ev.pubkey] = ev
                            }
                        }
                    }
                    val fetchedAt = System.currentTimeMillis()
                    missing.forEach { pk ->
                        authorRelayListCache[pk] = EngagementAggregator.parseNip65RelayList(
                            pubkey = pk,
                            event = latestByAuthor[pk],
                            nowMs = fetchedAt
                        )
                    }
                }
            } finally {
                missing.forEach { inFlightAuthorRelays.remove(it) }
            }
        }
        return distinct.mapNotNull { pk -> authorRelayListCache[pk]?.let { pk to it } }.toMap()
    }

    /**
     * Enqueues a window of videos (e.g., current Short + lookahead, or active Watch video)
     * for batched NIP-25 reaction (`kind 7`) and NIP-57 zap (`kind 9735`) hydration.
     * Uses an in-memory TTL cache + in-flight deduplication + NIP-65 author inbox/outbox routing.
     */
    fun prefetchEngagement(videos: List<VideoItem>, forceRefresh: Boolean = false) {
        if (videos.isEmpty()) return
        val now = System.currentTimeMillis()
        var addedAny = false
        for (video in videos) {
            val lastFetched = engagementFetchedAtMs[video.id] ?: 0L
            val isFresh = !forceRefresh && (now - lastFetched) < EngagementAggregator.DEFAULT_CACHE_TTL_MS
            if (!isFresh && video.id !in inFlightEngagementVideoIds) {
                pendingEngagementVideos[video.id] = video
                addedAny = true
            }
        }
        if (!addedAny) return
        if (engagementBatchJob?.isActive == true) return
        engagementBatchJob = scope.launch {
            delay(150L)
            while (pendingEngagementVideos.isNotEmpty()) {
                val batch = pendingEngagementVideos.values.take(12)
                batch.forEach { pendingEngagementVideos.remove(it.id) }
                val toFetch = batch.filter { inFlightEngagementVideoIds.add(it.id) }
                if (toFetch.isNotEmpty()) {
                    try {
                        fetchEngagementBatch(toFetch)
                    } finally {
                        val doneAt = System.currentTimeMillis()
                        toFetch.forEach {
                            engagementFetchedAtMs[it.id] = doneAt
                            inFlightEngagementVideoIds.remove(it.id)
                        }
                    }
                }
            }
        }
    }

    private suspend fun fetchEngagementBatch(videos: List<VideoItem>) {
        awaitAnyConnectedRelay()
        // 1. Resolve all authors' NIP-65 relay lists in a single batched REQ (cached for 30 min)
        val authorRelays = resolveAuthorRelaysBatch(videos.map { it.pubkey })

        // 2. Plan common relays + per-relay extra author relays (minimizing redundant REQs)
        val plan = EngagementAggregator.buildBatchQueryPlan(
            videos = videos,
            configuredReadRelays = relayPool.configuredReadRelayUrls(),
            authorRelayLists = authorRelays,
            includeZapRelays = true
        )

        val allRelays = (plan.commonRelays + plan.extraRelayGroups.keys).distinct()
        if (allRelays.isEmpty()) return
        relayPool.connectEphemeralRelays(allRelays)

        val videosById = videos.associateBy { it.id }
        val videosByCoord = videos.mapNotNull { v ->
            v.dTag?.takeIf { it.isNotBlank() }?.let { "${v.kind}:${v.pubkey}:$it" to v }
        }.toMap()
        val dirtyVideoIds = ConcurrentHashMap.newKeySet<String>()
        val lastProgressiveEmitMs = java.util.concurrent.atomic.AtomicLong(0L)

        fun processEvent(event: NostrEvent) {
            val matchedIds = EngagementAggregator.matchTargetVideoIds(event, videosById, videosByCoord)
            if (matchedIds.isEmpty()) return
            var changed = false
            when (event.kind) {
                NostrKinds.REACTION -> {
                    if (!EngagementAggregator.isPositiveReaction(event)) return
                    for (vid in matchedIds) {
                        if (recordReactionInCache(vid, event.pubkey)) {
                            dirtyVideoIds.add(vid)
                            changed = true
                        }
                    }
                }
                NostrKinds.ZAP_RECEIPT -> {
                    val zap = TimelineZapParser.parseZapReceipt(event) ?: return
                    for (vid in matchedIds) {
                        if (recordZapInCache(vid, zap.id, zap.amountSats)) {
                            dirtyVideoIds.add(vid)
                            changed = true
                        }
                    }
                }
            }
            if (changed) {
                val now = System.currentTimeMillis()
                val prev = lastProgressiveEmitMs.get()
                if (now - prev >= 200L && lastProgressiveEmitMs.compareAndSet(prev, now)) {
                    publishEngagementSnapshot(dirtyVideoIds.toSet(), persistToDb = false)
                }
            }
        }

        // 3. Execute common batch REQ, extra author-relay REQs, and NIP-45 COUNT in parallel
        val startedAtMs = System.currentTimeMillis()
        coroutineScope {
            val jobs = buildList {
                if (plan.commonRelays.isNotEmpty() && plan.commonVideos.isNotEmpty()) {
                    add(async {
                        val filters = EngagementAggregator.buildEngagementFilters(plan.commonVideos)
                        runCatching {
                            relayPool.subscribe(
                                filters = filters,
                                relayUrls = plan.commonRelays,
                                closeOnEose = true,
                                eoseTimeoutMs = 2_500L
                            ).collect { (_, ev) ->
                                processEvent(ev)
                            }
                        }
                    })
                    // NIP-45 COUNT in parallel so relays like relay.divine.video return exact uncapped totals
                    for (video in plan.commonVideos) {
                        add(async {
                            val coord = video.dTag?.takeIf { it.isNotBlank() }?.let { "${video.kind}:${video.pubkey}:$it" }
                            val countFilters = buildList {
                                if (coord != null) {
                                    add(NostrFilter(kinds = listOf(NostrKinds.REACTION), aTags = listOf(coord)))
                                } else {
                                    add(NostrFilter(kinds = listOf(NostrKinds.REACTION), eTags = listOf(video.id)))
                                }
                            }
                            val counts = runCatching {
                                relayPool.count(
                                    filters = countFilters,
                                    relayUrls = plan.commonRelays,
                                    timeoutMs = 800L
                                )
                            }.getOrDefault(emptyMap())
                            val maxCount = counts.values.maxOrNull() ?: 0
                            if (maxCount > 0) {
                                val prev = nip45ReactionCountByVideo[video.id] ?: 0
                                if (maxCount > prev) {
                                    nip45ReactionCountByVideo[video.id] = maxCount
                                    dirtyVideoIds.add(video.id)
                                }
                            }
                        })
                    }
                }
                for ((relayUrl, groupVideos) in plan.extraRelayGroups) {
                    add(async {
                        val filters = EngagementAggregator.buildEngagementFilters(groupVideos)
                        runCatching {
                            relayPool.subscribe(
                                filters = filters,
                                relayUrls = listOf(relayUrl),
                                closeOnEose = true,
                                eoseTimeoutMs = 2_000L
                            ).collect { (_, ev) ->
                                processEvent(ev)
                            }
                        }
                    })
                }
            }
            jobs.awaitAll()
        }

        // 4. Final snapshot + Room persistence so counts survive restarts and feed refreshes
        if (dirtyVideoIds.isNotEmpty()) {
            publishEngagementSnapshot(dirtyVideoIds.toSet(), persistToDb = true)
        }
        val elapsedMs = System.currentTimeMillis() - startedAtMs
        ignoringErrors {
            val summary = videos.joinToString(" | ") { v ->
                val rx = reactionLikersByVideo[v.id]?.size ?: 0
                val cnt = nip45ReactionCountByVideo[v.id] ?: 0
                val zaps = zapAmountsByVideo[v.id]?.values?.sum() ?: 0L
                "${v.title.take(18)}(req=$rx,cnt=$cnt,zaps=$zaps)"
            }
            android.util.Log.d(
                "NosTubeEngagement",
                "batch=${videos.size} in ${elapsedMs}ms commonRelays=${plan.commonRelays} extraRelays=${plan.extraRelayGroups.keys} -> $summary"
            )
        }
    }

    private fun recordReactionInCache(videoId: String, likerPubkey: String): Boolean {
        val set = reactionLikersByVideo.getOrPut(videoId) { ConcurrentHashMap.newKeySet() }
        return set.add(likerPubkey)
    }

    private fun recordZapInCache(videoId: String, receiptEventId: String, amountSats: Long): Boolean {
        if (amountSats <= 0L) return false
        val map = zapAmountsByVideo.getOrPut(videoId) { ConcurrentHashMap() }
        return map.putIfAbsent(receiptEventId, amountSats) == null
    }

    private fun publishEngagementSnapshot(videoIds: Set<String>, persistToDb: Boolean) {
        if (videoIds.isEmpty()) return
        val now = System.currentTimeMillis()
        val updated = LinkedHashMap(_videoEngagement.value)
        val toPersist = mutableListOf<Triple<String, Int, Long>>()
        for (vid in videoIds) {
            val reactions = maxOf(
                reactionLikersByVideo[vid]?.size ?: 0,
                nip45ReactionCountByVideo[vid] ?: 0
            )
            val zaps = zapAmountsByVideo[vid]?.values?.sum() ?: 0L
            val prev = updated[vid]
            val finalReactions = maxOf(prev?.reactionCount ?: 0, reactions)
            val finalZaps = maxOf(prev?.zapTotalSats ?: 0L, zaps)
            updated[vid] = VideoEngagement(
                reactionCount = finalReactions,
                zapTotalSats = finalZaps,
                fetchedAtMs = now
            )
            if (persistToDb) {
                toPersist.add(Triple(vid, finalReactions, finalZaps))
            }
        }
        _videoEngagement.value = updated
        if (toPersist.isNotEmpty()) {
            scope.launch {
                toPersist.forEach { (vid, reactions, zaps) ->
                    ignoringErrors { db.videoDao().updateEngagement(vid, reactions, zaps) }
                }
            }
        }
    }

    /**
     * NIP-94 (`kind 1063`, `#x = sha256`) URL discovery: finds alternative hosts/mirrors
     * for a video's content hash when primary Blossom servers fail or stall.
     */
    fun discoverAlternativeUrls(sha256: String, onUrlsFound: (List<String>) -> Unit) {
        if (sha256.length != 64) return
        scope.launch {
            val found = LinkedHashSet<String>()
            val filter = listOf(
                NostrFilter(
                    kinds = listOf(NostrKinds.FILE_METADATA),
                    xTags = listOf(sha256),
                    limit = 20
                )
            )
            relayPool.subscribe(filters = filter, closeOnEose = true, eoseTimeoutMs = 4500L)
                .collect { (_, event) ->
                    val urls = buildList {
                        event.firstTagValue("url")?.let { add(it) }
                        addAll(event.allTagValues("fallback"))
                    }.filter { ContentSafety.isAllowedEventMediaUrl(it) }
                    if (found.addAll(urls)) {
                        onUrlsFound(found.toList())
                    }
                }
        }
    }

    /** Streams NIP-22 (kind 1111) and legacy kind 1 comments (including threaded replies) for a given video, filtered by mute list. */
    fun observeComments(video: VideoItem): Flow<List<VideoComment>> {
        val rawComments = kotlinx.coroutines.flow.callbackFlow {
            val map = LinkedHashMap<String, VideoComment>()
            val videoCoord = video.dTag?.let { "${video.kind}:${video.pubkey}:$it" }
            val filters = buildList {
                add(NostrFilter(kinds = listOf(NostrKinds.COMMENT, NostrKinds.TEXT_NOTE), eTags = listOf(video.id), limit = 100))
                add(NostrFilter(kinds = listOf(NostrKinds.COMMENT), rootETags = listOf(video.id), limit = 100))
                videoCoord?.let { coord ->
                    add(NostrFilter(kinds = listOf(NostrKinds.COMMENT), aTags = listOf(coord), limit = 100))
                    add(NostrFilter(kinds = listOf(NostrKinds.COMMENT), rootATags = listOf(coord), limit = 100))
                }
            }
            trySend(emptyList())
            val job = launch(Dispatchers.IO) {
                val authorRelays = resolveAuthorRelaysBatch(listOf(video.creatorPubkey))[video.creatorPubkey]
                val targetRelays = OutboxRouter.commentReadRelays(
                    video = video,
                    authorRelays = authorRelays,
                    configuredReadRelays = relayPool.configuredReadRelayUrls()
                )
                if (targetRelays.isNotEmpty()) relayPool.connectEphemeralRelays(targetRelays)
                relayPool.subscribe(
                    filters = filters,
                    relayUrls = targetRelays.ifEmpty { null },
                    closeOnEose = false
                ).collect { (_, event) ->
                    if (event.content.isNotBlank()) {
                        val replyToId = extractReplyToId(event, video.id)
                        val comment = VideoComment(
                            id = event.id,
                            pubkey = event.pubkey,
                            content = event.content.trim(),
                            createdAt = event.createdAt,
                            replyToId = replyToId
                        )
                        map[event.id] = comment
                        trySend(map.values.sortedByDescending { it.createdAt })
                        enqueueProfileFetch(event.pubkey)
                        Nip19.extractMentionedPubkeys(comment.content).forEach { enqueueProfileFetch(it) }
                    }
                }
            }
            awaitClose { job.cancel() }
        }
        return combine(rawComments, _muteList) { comments, mutes ->
            if (mutes.isEmpty) comments else comments.filterNot { mutes.isCommentMuted(it) }
        }.distinctUntilChanged().flowOn(Dispatchers.Default)
    }

    private fun extractReplyToId(event: NostrEvent, rootVideoId: String): String? {
        if (event.kind == NostrKinds.COMMENT) {
            // NIP-22: lowercase `e` tag is the immediate parent. If it differs from the root video ID, it's a reply.
            val parentE = event.tags.firstOrNull { it.size >= 2 && it[0] == "e" }?.get(1)
            if (parentE != null && parentE != rootVideoId) return parentE
            return null
        }
        // NIP-10 legacy kind 1: explicit "reply" marker `e` tag
        val replyTagged = event.tags.firstOrNull { it.size >= 4 && it[0] == "e" && it[3] == "reply" }?.get(1)
        if (replyTagged != null && replyTagged != rootVideoId) return replyTagged
        return null
    }

    suspend fun publishComment(
        video: VideoItem,
        text: String,
        replyTo: VideoComment? = null
    ): Result<NostrEvent> = runCatching {
        val acct = signerManager.account.value
        require(acct.pubkeyHex != null && acct.canSign) { "Sign in to post comments" }
        val videoCoord = video.dTag?.let { "${video.kind}:${video.pubkey}:$it" }
        val mentionedPubkeys = Nip19.extractMentionedPubkeys(text)
        val tags = buildList {
            // NIP-22 Uppercase root scope tags (always the video)
            add(listOf("E", video.id, video.relayUrl.orEmpty(), video.pubkey))
            videoCoord?.let { add(listOf("A", it, video.relayUrl.orEmpty())) }
            add(listOf("K", video.kind.toString()))
            add(listOf("P", video.pubkey))

            // NIP-22 Lowercase parent tags (parent comment when replying, or video when top-level)
            if (replyTo != null) {
                add(listOf("e", replyTo.id, video.relayUrl.orEmpty(), replyTo.pubkey))
                add(listOf("k", NostrKinds.COMMENT.toString()))
                add(listOf("p", replyTo.pubkey))
            } else {
                add(listOf("e", video.id, video.relayUrl.orEmpty(), video.pubkey))
                videoCoord?.let { add(listOf("a", it, video.relayUrl.orEmpty())) }
                add(listOf("k", video.kind.toString()))
                add(listOf("p", video.pubkey))
            }

            // Include `p` tags for mentioned users
            val existingPs = setOfNotNull(video.pubkey, replyTo?.pubkey)
            mentionedPubkeys.filter { it !in existingPs }.forEach { pk ->
                add(listOf("p", pk))
            }
        }
        val unsigned = UnsignedNostrEvent(
            pubkey = acct.pubkeyHex,
            kind = NostrKinds.COMMENT,
            tags = tags,
            content = text.trim()
        )
        ensureOwnRelayListSynced(acct.pubkeyHex)
        val taggedAuthors = buildList {
            add(video.creatorPubkey)
            replyTo?.pubkey?.let { add(it) }
            addAll(mentionedPubkeys)
        }.distinct()
        val resolvedByPubkey = resolveAuthorRelaysBatch(taggedAuthors)
        val targets = OutboxRouter.commentPublishRelays(
            video = video,
            videoAuthorRelays = resolvedByPubkey[video.creatorPubkey],
            replyToAuthorRelays = replyTo?.pubkey?.let { resolvedByPubkey[it] },
            mentionedAuthorsRelays = mentionedPubkeys.mapNotNull { resolvedByPubkey[it] },
            ownOutboxRelays = _ownOutboxRelays.value,
            configuredWriteRelays = relayPool.configuredWriteRelayUrls(),
            privateRelays = _privateRelays.value
        )
        val opKey = "comment:${videoCoord ?: video.id}"
        if (deliveryManager != null) {
            deliveryManager.dispatch(
                key = opKey,
                action = CommunityAction.COMMENT,
                unsignedEvent = unsigned,
                targetRelays = targets
            ).getOrThrow()
        } else {
            val signed = signerManager.signEvent(unsigned) ?: error("Signing comment failed")
            if (targets.isNotEmpty()) {
                relayPool.connectEphemeralRelays(targets)
                kotlinx.coroutines.withTimeoutOrNull(2_000L) {
                    relayPool.relayStates.first { states ->
                        targets.any { states[relayPool.normalizeRelayUrl(it)] == RelayConnectionState.CONNECTED }
                    }
                }
            }
            check(relayPool.publish(signed, targetRelays = targets.ifEmpty { null }) > 0) { "No relay is connected" }
            signed
        }
    }

    /** Attempts to resolve a Nostr content entity (`nevent`, `naddr`, `note`) into a playable [VideoItem]. */
    suspend fun resolveVideoEntity(entity: NostrEntity): VideoItem? {
        val videoKinds = listOf(
            NostrKinds.VIDEO_HORIZONTAL,
            NostrKinds.VIDEO_VERTICAL,
            NostrKinds.VIDEO_HORIZONTAL_LEGACY,
            NostrKinds.VIDEO_VERTICAL_LEGACY
        )
        return when (entity) {
            is NostrEntity.Event -> {
                getVideoById(entity.eventId)?.let { return it }
                val hints = entity.relays.mapNotNull { RelayBrowsing.normalizeBrowseRelay(it).getOrNull() }
                if (hints.isNotEmpty()) relayPool.connectEphemeralRelays(hints)
                val targetRelays = (hints + relayPool.configuredReadRelayUrls()).distinct().take(8)
                var found: VideoItem? = null
                relayPool.subscribe(
                    filters = listOf(NostrFilter(ids = listOf(entity.eventId), kinds = videoKinds, limit = 1)),
                    relayUrls = targetRelays.ifEmpty { null },
                    closeOnEose = true,
                    eoseTimeoutMs = 3500L
                ).collect { (relayUrl, ev) ->
                    if (found == null) {
                        found = Nip71Parser.parseVideoEvent(ev, relayUrl, blossomFallbackUrls)
                    }
                }
                found
            }
            is NostrEntity.Address -> {
                val isLiveKind = entity.kind == NostrKinds.LIVE_EVENT
                if (entity.kind !in videoKinds && !isLiveKind) return null
                val hints = entity.relays.mapNotNull { RelayBrowsing.normalizeBrowseRelay(it).getOrNull() }
                val authorRelays = resolveAuthorRelaysBatch(listOf(entity.pubkey))[entity.pubkey]
                val targetRelays = OutboxRouter.authorContentRelays(
                    authorRelays = authorRelays,
                    configuredReadRelays = relayPool.configuredReadRelayUrls(),
                    hintRelays = hints,
                    maxRelays = 8
                )
                if (targetRelays.isNotEmpty()) relayPool.connectEphemeralRelays(targetRelays)
                var found: VideoItem? = null
                relayPool.subscribe(
                    filters = listOf(
                        NostrFilter(
                            kinds = listOf(entity.kind),
                            authors = listOf(entity.pubkey),
                            dTags = listOf(entity.identifier),
                            limit = 1
                        )
                    ),
                    relayUrls = targetRelays.ifEmpty { null },
                    closeOnEose = true,
                    eoseTimeoutMs = 3500L
                ).collect { (relayUrl, ev) ->
                    if (found == null || ev.createdAt > found!!.createdAt) {
                        found = if (isLiveKind) {
                            val nowSecs = System.currentTimeMillis() / 1000L
                            ingestLiveStream(ev, nowSecs)
                            be.nostu.android.core.nostr.parseLiveStream(ev, nowSecs)?.toVideoItem(nowSecs)
                        } else {
                            Nip71Parser.parseVideoEvent(ev, relayUrl, blossomFallbackUrls)
                        }
                    }
                }
                found
            }
            is NostrEntity.Profile -> null
        }
    }

    fun isVideoLiked(video: VideoItem, likedKeys: Set<String> = _likedVideoKeys.value): Boolean {
        if (video.id in likedKeys) return true
        val coord = video.dTag?.let { "${video.kind}:${video.pubkey}:$it" }
        return coord != null && coord in likedKeys
    }

    private suspend fun awaitAnyConnectedRelay(timeoutMs: Long = 3_000L) {
        if (relayPool.relayStates.value.values.any { it == RelayConnectionState.CONNECTED }) return
        kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
            relayPool.relayStates.first { states ->
                states.values.any { it == RelayConnectionState.CONNECTED }
            }
        }
    }

    private suspend fun ensureOwnRelayListSynced(pubkey: String) {
        if (ownRelayListSyncedForPubkey == pubkey) return
        ownRelayListMutex.lock()
        try {
            if (ownRelayListSyncedForPubkey == pubkey) return
            awaitAnyConnectedRelay()
            val discoveryRelays = (relayPool.configuredReadRelayUrls() + DefaultNosTubeConfig.METADATA_RELAYS)
                .distinct()
            if (discoveryRelays.isEmpty()) return
            relayPool.connectEphemeralRelays(discoveryRelays)
            var latestList: NostrEvent? = null
            ignoringErrors {
                relayPool.subscribe(
                    filters = listOf(NostrFilter(kinds = listOf(NostrKinds.RELAY_LIST), authors = listOf(pubkey), limit = 1)),
                    relayUrls = discoveryRelays.take(RelayBrowsing.MAX_BROWSE_RELAYS),
                    closeOnEose = true,
                    eoseTimeoutMs = 3_500L
                ).collect { (_, ev) ->
                    if (latestList == null || ev.createdAt >= latestList!!.createdAt) latestList = ev
                }
            }
            val configs = OutboxRouter.parseNip65RelayConfigs(latestList)
            _ownNip65Relays.value = configs
            _ownOutboxRelays.value = configs.filter { it.write }.map { it.url }.distinct()
            _ownInboxRelays.value = configs.filter { it.read }.map { it.url }.distinct()
            val allOwn = (_ownOutboxRelays.value + _ownInboxRelays.value).distinct()
            if (allOwn.isNotEmpty()) {
                relayPool.connectEphemeralRelays(allOwn)
            }
            ownRelayListSyncedForPubkey = pubkey
        } finally {
            ownRelayListMutex.unlock()
        }
    }

    private fun outboxPublishRelays(): List<String> =
        OutboxRouter.ownPublishRelays(
            ownOutboxRelays = _ownOutboxRelays.value,
            configuredWriteRelays = relayPool.configuredWriteRelayUrls(),
            privateRelays = _privateRelays.value
        )

    /**
     * Publishes an updated NIP-65 Relay List Metadata event (`kind 10002`) with explicit Inbox (`read`)
     * and Outbox (`write`) markers, keeping private/local relays strictly out of the public event.
     */
    suspend fun publishOwnNip65RelayList(relays: List<RelayConfig>): Result<List<RelayConfig>> = runCatching {
        val acct = signerManager.account.value
        val pubkey = acct.pubkeyHex
        check(pubkey != null && acct.canSign) { "Sign in to publish your NIP-65 relay list" }

        val tags = OutboxRouter.buildNip65Tags(relays)
        require(tags.isNotEmpty()) { "Add at least one public Inbox or Outbox relay" }

        val unsigned = UnsignedNostrEvent(
            pubkey = pubkey,
            kind = NostrKinds.RELAY_LIST,
            tags = tags,
            content = ""
        )
        val previewConfigs = OutboxRouter.parseNip65RelayConfigs(
            NostrEvent("", pubkey, 0L, NostrKinds.RELAY_LIST, tags, "", "")
        )
        val previousOutbox = _ownOutboxRelays.value
        val nextOutbox = previewConfigs.filter { it.write }.map { it.url }.distinct()
        val nextInbox = previewConfigs.filter { it.read }.map { it.url }.distinct()
        val targets = OutboxRouter.ownPublishRelays(
            ownOutboxRelays = (nextOutbox + previousOutbox).distinct(),
            configuredWriteRelays = relayPool.configuredWriteRelayUrls(),
            privateRelays = _privateRelays.value,
            extraRelays = (nextInbox + DefaultNosTubeConfig.METADATA_RELAYS).distinct()
        )
        val applyConfirmed: suspend (NostrEvent) -> Unit = { signed ->
            val confirmedConfigs = OutboxRouter.parseNip65RelayConfigs(signed)
            _ownNip65Relays.value = confirmedConfigs
            _ownOutboxRelays.value = confirmedConfigs.filter { it.write }.map { it.url }.distinct()
            _ownInboxRelays.value = confirmedConfigs.filter { it.read }.map { it.url }.distinct()
            ownRelayListSyncedForPubkey = pubkey
            authorRelayListCache[pubkey] = EngagementAggregator.parseNip65RelayList(pubkey, signed)
        }
        val signed = if (deliveryManager != null) {
            deliveryManager.dispatch(
                key = "relays:$pubkey",
                action = CommunityAction.RELAY_LIST,
                unsignedEvent = unsigned,
                targetRelays = targets,
                onConfirmed = applyConfirmed
            ).getOrThrow()
        } else {
            val s = signerManager.signEvent(unsigned) ?: error("Signing NIP-65 relay list failed")
            relayPool.connectEphemeralRelays(targets)
            kotlinx.coroutines.withTimeoutOrNull(3_000L) {
                relayPool.relayStates.first { states ->
                    targets.any { states[relayPool.normalizeRelayUrl(it)] == RelayConnectionState.CONNECTED }
                }
            }
            check(relayPool.publish(s, targetRelays = targets) > 0) { "No relay is connected" }
            applyConfirmed(s)
            s
        }
        OutboxRouter.parseNip65RelayConfigs(signed)
    }

    /**
     * Replaces the configured relays with the signed-in user's own NIP-65 list (kind 10002). The list is
     * read from bootstrap relays, so this also works when the configured relays are empty or all removed.
     * Returns the relays taken over; fails when the account has no relay list.
     */
    suspend fun restoreRelaysFromOwnList(): Result<List<RelayConfig>> = runCatching {
        val pubkey = signerManager.account.value.pubkeyHex ?: error("Sign in to read your relay list")
        val store = preferences ?: error("Settings are unavailable")
        val bootstrap = (DefaultNosTubeConfig.DEFAULT_RELAYS.map { it.url } + DefaultNosTubeConfig.METADATA_RELAYS).distinct()
        relayPool.connectEphemeralRelays(bootstrap)
        var latest: NostrEvent? = null
        ignoringErrors {
            relayPool.subscribe(
                filters = listOf(NostrFilter(kinds = listOf(NostrKinds.RELAY_LIST), authors = listOf(pubkey), limit = 1)),
                relayUrls = bootstrap,
                closeOnEose = true,
                eoseTimeoutMs = 5_000L
            ).collect { (_, event) ->
                if (latest == null || event.createdAt > latest!!.createdAt) latest = event
            }
        }
        val byUrl = linkedMapOf<String, RelayConfig>()
        latest?.tags?.forEach { tag ->
            if (tag.size < 2 || tag[0] != "r") return@forEach
            val url = RelayBrowsing.normalizeBrowseRelay(tag[1]).getOrNull() ?: return@forEach
            // NIP-65: no marker means read and write.
            val marker = tag.getOrNull(2)?.lowercase()
            val existing = byUrl[url]
            byUrl[url] = RelayConfig(
                url = url,
                name = RelayBrowsing.shortRelayHost(url),
                read = marker != "write" || existing?.read == true,
                write = marker != "read" || existing?.write == true
            )
        }
        val configs = byUrl.values.toList()
        if (configs.isEmpty()) error("No relay list found")
        store.setRelays(configs)
        configs
    }

    /**
     * Replaces the configured Blossom servers with the account's own BUD-03 list (kind 10063, `server` tags),
     * read from bootstrap relays so it also works when nothing is configured.
     */
    suspend fun restoreBlossomServersFromOwnList(): Result<List<BlossomServerConfig>> = runCatching {
        val pubkey = signerManager.account.value.pubkeyHex ?: error("Sign in to read your server list")
        val store = preferences ?: error("Settings are unavailable")
        val bootstrap = (DefaultNosTubeConfig.DEFAULT_RELAYS.map { it.url } + DefaultNosTubeConfig.METADATA_RELAYS).distinct()
        relayPool.connectEphemeralRelays(bootstrap)
        var latest: NostrEvent? = null
        ignoringErrors {
            relayPool.subscribe(
                filters = listOf(NostrFilter(kinds = listOf(NostrKinds.BLOSSOM_SERVERS), authors = listOf(pubkey), limit = 1)),
                relayUrls = bootstrap,
                closeOnEose = true,
                eoseTimeoutMs = 5_000L
            ).collect { (_, event) ->
                if (latest == null || event.createdAt > latest!!.createdAt) latest = event
            }
        }
        val servers = latest?.tags.orEmpty()
            .filter { it.size >= 2 && it[0] == "server" }
            .mapNotNull { tag ->
                val url = tag[1].trim().trimEnd('/')
                val localTest = allowLocalhostMedia && url.startsWith("http://localhost:")
                if (!url.startsWith("https://") && !localTest) return@mapNotNull null
                BlossomServerConfig(url = url, name = url.substringAfter("://").substringBefore('/'))
            }
            .distinctBy { it.url }
        if (servers.isEmpty()) error("No server list found")
        store.setBlossomServers(servers)
        servers
    }

    /** Syncs the signed-in user's own NIP-25 likes (kind 7) from relays so liked hearts stay red. */
    fun syncOwnLikesFromRelays(pubkey: String) {
        ownLikesSyncJob?.cancel()
        ownLikesSyncJob = scope.launch {
            preferences?.loadLikedKeys(pubkey)?.let { cached ->
                if (cached.isNotEmpty()) {
                    _likedVideoKeys.value = _likedVideoKeys.value + cached
                }
            }
            ensureOwnRelayListSynced(pubkey)
            awaitAnyConnectedRelay()
            val targetRelays = (
                relayPool.configuredReadRelayUrls() +
                    _ownOutboxRelays.value +
                    _ownInboxRelays.value
                ).distinct()
            if (targetRelays.isEmpty()) return@launch
            relayPool.connectEphemeralRelays(targetRelays)

            val found = HashSet<String>()
            val filter = listOf(
                NostrFilter(
                    authors = listOf(pubkey),
                    kinds = listOf(NostrKinds.REACTION),
                    limit = 300
                )
            )
            relayPool.subscribe(
                filters = filter,
                relayUrls = targetRelays,
                closeOnEose = true,
                eoseTimeoutMs = 5_000L
            ).collect { (_, event) ->
                val content = event.content.trim()
                if (content == "-") return@collect // ignore downvotes
                event.allTagValues("e").forEach { if (it.isNotBlank()) found.add(it) }
                event.allTagValues("a").forEach { if (it.isNotBlank()) found.add(it) }
            }
            if (found.isNotEmpty()) {
                val merged = _likedVideoKeys.value + found
                _likedVideoKeys.value = merged
                preferences?.saveLikedKeys(pubkey, merged)
            }
        }
    }

    fun clearOwnLikes() {
        ownLikesSyncJob?.cancel()
        _likedVideoKeys.value = emptySet()
        _ownOutboxRelays.value = emptyList()
        _ownInboxRelays.value = emptyList()
        ownRelayListSyncedForPubkey = null
    }

    /** Syncs the signed-in user's own NIP-57 Zap Receipts (kind 9735 with P-tag) from relays. */
    fun syncOwnZapsFromRelays(pubkey: String) {
        ownZapsSyncJob?.cancel()
        ownZapsSyncJob = scope.launch {
            preferences?.loadZappedIds(pubkey)?.let { cached ->
                if (cached.isNotEmpty()) {
                    _zappedVideoIds.value = _zappedVideoIds.value + cached
                }
            }
            ensureOwnRelayListSynced(pubkey)
            awaitAnyConnectedRelay()
            val targetRelays = (
                relayPool.configuredReadRelayUrls() +
                    DefaultNosTubeConfig.ZAP_RELAYS +
                    _ownOutboxRelays.value +
                    _ownInboxRelays.value
                ).distinct()
            if (targetRelays.isEmpty()) return@launch
            relayPool.connectEphemeralRelays(targetRelays)

            val found = HashSet<String>()
            val filter = listOf(
                NostrFilter(
                    kinds = listOf(NostrKinds.ZAP_RECEIPT),
                    upperPTags = listOf(pubkey),
                    limit = 300
                )
            )
            relayPool.subscribe(
                filters = filter,
                relayUrls = targetRelays,
                closeOnEose = true,
                eoseTimeoutMs = 5_000L
            ).collect { (_, event) ->
                event.allTagValues("e").forEach { if (it.isNotBlank()) found.add(it) }
                event.allTagValues("a").forEach { if (it.isNotBlank()) found.add(it) }
            }
            if (found.isNotEmpty()) {
                val merged = _zappedVideoIds.value + found
                _zappedVideoIds.value = merged
                preferences?.saveZappedIds(pubkey, merged)
            }
        }
    }

    fun clearOwnZaps() {
        ownZapsSyncJob?.cancel()
        _zappedVideoIds.value = emptySet()
    }

    suspend fun publishReaction(video: VideoItem, emoji: String = "+"): Result<NostrEvent> = runCatching {
        val acct = signerManager.account.value
        require(acct.pubkeyHex != null && acct.canSign) { "Sign in to react" }
        val coord = video.dTag?.let { "${video.kind}:${video.pubkey}:$it" }
        // Mark liked immediately for snappy UI persistence
        val updatedLikes = _likedVideoKeys.value + listOfNotNull(video.id, coord)
        _likedVideoKeys.value = updatedLikes
        scope.launch { preferences?.saveLikedKeys(acct.pubkeyHex, updatedLikes) }

        val tags = buildList {
            add(listOf("e", video.id))
            add(listOf("p", video.pubkey))
            add(listOf("k", video.kind.toString()))
            coord?.let { add(listOf("a", it)) }
        }
        val unsigned = UnsignedNostrEvent(
            pubkey = acct.pubkeyHex,
            kind = NostrKinds.REACTION,
            tags = tags,
            content = emoji
        )
        ensureOwnRelayListSynced(acct.pubkeyHex)
        val recipientRelays = resolveAuthorRelaysBatch(listOf(video.pubkey))[video.pubkey]
        val targets = EngagementAggregator.reactionPublishRelays(
            video = video,
            recipientRelays = recipientRelays,
            senderOutboxRelays = _ownOutboxRelays.value,
            configuredWriteRelays = relayPool.configuredWriteRelayUrls()
        )
        val onConfirmed: suspend (NostrEvent) -> Unit = {
            if (recordReactionInCache(video.id, acct.pubkeyHex)) {
                publishEngagementSnapshot(setOf(video.id), persistToDb = true)
            } else {
                db.videoDao().incrementReactions(video.id)
            }
        }
        if (deliveryManager != null) {
            deliveryManager.dispatch(
                key = "react:${coord ?: video.id}",
                action = CommunityAction.REACTION,
                unsignedEvent = unsigned,
                targetRelays = targets.ifEmpty { outboxPublishRelays() },
                onConfirmed = onConfirmed
            ).getOrThrow()
        } else {
            val signed = signerManager.signEvent(unsigned) ?: error("Signing reaction failed")
            if (targets.isNotEmpty()) {
                relayPool.connectEphemeralRelays(targets)
                relayPool.publish(signed, targetRelays = targets)
            } else {
                relayPool.publish(signed)
            }
            onConfirmed(signed)
            signed
        }
    }

    suspend fun publishVideoEvent(
        title: String,
        description: String,
        hashtags: List<String>,
        isShort: Boolean,
        blob: BlossomBlobDescriptor,
        thumbnailUrl: String?,
        durationSeconds: Long,
        contentWarning: String?
    ): Result<VideoItem> = runCatching {
        val acct = signerManager.account.value
        require(acct.pubkeyHex != null && acct.canSign) { "Sign in with Amber or nsec to publish videos" }
        val kind = if (isShort) NostrKinds.VIDEO_VERTICAL else NostrKinds.VIDEO_HORIZONTAL
        val dTag = UUID.randomUUID().toString()
        val now = System.currentTimeMillis() / 1000L

        val imetaTag = buildList {
            add("imeta")
            add("url ${blob.url}")
            add("x ${blob.sha256}")
            blob.type?.let { add("m $it") }
            if (blob.size > 0) add("size ${blob.size}")
            if (durationSeconds > 0) add("duration $durationSeconds")
            thumbnailUrl?.let { add("image $it") }
        }

        val tags = buildList {
            add(listOf("d", dTag))
            add(listOf("title", title.trim()))
            add(listOf("published_at", now.toString()))
            if (durationSeconds > 0) add(listOf("duration", durationSeconds.toString()))
            thumbnailUrl?.let { add(listOf("thumb", it)) }
            add(imetaTag)
            hashtags.map { it.trim().removePrefix("#").lowercase() }
                .filter { it.isNotEmpty() }
                .distinct()
                .forEach { add(listOf("t", it)) }
            contentWarning?.takeIf { it.isNotBlank() }?.let { add(listOf("content-warning", it)) }
        }

        val signed = signerManager.signEvent(
            UnsignedNostrEvent(
                pubkey = acct.pubkeyHex,
                createdAt = now,
                kind = kind,
                tags = tags,
                content = description.trim()
            )
        ) ?: error("Signing video event failed")

        ensureOwnRelayListSynced(acct.pubkeyHex)
        val publishTargets = outboxPublishRelays()
        if (publishTargets.isNotEmpty()) relayPool.connectEphemeralRelays(publishTargets)
        val responses = relayPool.publishAndAwait(signed, targetRelays = publishTargets.ifEmpty { null })
        val parsed = Nip71Parser.parseVideoEvent(signed, null, blossomFallbackUrls)
            ?: error("Published event could not be parsed")
        db.videoDao().upsert(parsed.toEntity())
        parsed
    }

    /** Signs a fully built NIP-71 draft (see Clip studio), publishes it to the write relays and caches it. */
    suspend fun publishPreparedVideo(
        unsigned: UnsignedNostrEvent,
        onConfirmed: (String) -> Unit = {}
    ): Result<PublishedVideo> = runCatching {
        val signed = signerManager.signEvent(unsigned) ?: error("Signing video event failed")
        ensureOwnRelayListSynced(signed.pubkey)
        val publishTargets = outboxPublishRelays()
        if (publishTargets.isNotEmpty()) relayPool.connectEphemeralRelays(publishTargets)
        val responses = relayPool.publishAndAwait(
            signed,
            targetRelays = publishTargets.ifEmpty { null },
            onConfirmed = onConfirmed
        )
        val parsed = Nip71Parser.parseVideoEvent(signed, null, blossomFallbackUrls)
            ?: error("Published event could not be parsed")
        db.videoDao().upsert(parsed.toEntity())
        PublishedVideo(
            item = parsed,
            relayCount = responses.count { it.accepted },
            relayFailures = responses.filterNot { it.accepted }
        )
    }

    /** Remembers where an own upload's files are, so they can be deleted when its post expires. */
    suspend fun recordOwnUpload(upload: OwnUpload) {
        preferences?.addOwnUpload(upload)
    }

    /**
     * NIP-09 deletion of one of the user's own videos: kind 5 with `e`, `a` and `k` tags (same shape as
     * the web app's `buildVideoDeletion`), then the cached copy goes. With [deleteBlobs] the files are
     * also removed from the Blossom servers holding them (BUD-02); servers that refuse or are
     * unreachable are reported, not fatal — the deletion request is already out.
     */
    suspend fun deleteOwnVideo(video: VideoItem, deleteBlobs: Boolean): Result<DeletionSummary> = runCatching {
        val acct = signerManager.account.value
        val pubkey = acct.pubkeyHex
        require(pubkey != null && acct.canSign && pubkey == video.pubkey) { "Sign in as the author to delete this video" }
        val dTag = video.dTag ?: error("This video has no addressable identifier")
        require(video.kind == NostrKinds.VIDEO_HORIZONTAL || video.kind == NostrKinds.VIDEO_VERTICAL) {
            "Not an addressable video event"
        }
        val unsigned = UnsignedNostrEvent(
            pubkey = pubkey,
            createdAt = maxOf(System.currentTimeMillis() / 1000L, video.createdAt + 1),
            kind = NostrKinds.DELETION,
            tags = listOf(
                listOf("e", video.id),
                listOf("a", "${video.kind}:$pubkey:$dTag"),
                listOf("k", video.kind.toString())
            ),
            content = ""
        )
        ensureOwnRelayListSynced(pubkey)
        val deleteTargets = outboxPublishRelays()
        val sent = if (deliveryManager != null) {
            deliveryManager.dispatch(
                key = "delete:${video.kind}:$pubkey:$dTag",
                action = CommunityAction.DELETION,
                unsignedEvent = unsigned,
                targetRelays = deleteTargets,
                onConfirmed = { db.videoDao().deleteById(video.id) }
            ).getOrThrow()
            1
        } else {
            val signed = signerManager.signEvent(unsigned) ?: error("Signing the deletion request failed")
            val count = relayPool.publish(signed, targetRelays = deleteTargets.ifEmpty { null })
            check(count > 0) { "No relay is connected" }
            db.videoDao().deleteById(video.id)
            count
        }

        var deleted = 0
        var refused = 0
        if (deleteBlobs) {
            val ledger = preferences?.settings?.first()?.ownUploads?.firstOrNull { it.eventId == video.id }
            val targets = ledger?.let { ledgerTargets(it) } ?: urlTargets(video)
            val sign: suspend (UnsignedNostrEvent) -> NostrEvent? = { signerManager.signEvent(it) }
            for ((hash, servers) in targets) {
                val results = runCatching { BlossomDeleteClient().delete(servers, listOf(hash), sign, pubkey) }
                    .getOrDefault(emptyList())
                deleted += results.count { it.outcome == BlossomDeleteOutcome.DELETED }
                refused += results.count { it.outcome != BlossomDeleteOutcome.DELETED }
            }
        }
        preferences?.removeOwnUpload(video.id)
        DeletionSummary(sent, deleted, refused)
    }

    private fun ledgerTargets(upload: OwnUpload): Map<String, List<String>> = buildMap {
        put(upload.sha256, upload.servers)
        val imageHash = upload.imageSha256
        val imageServer = upload.imageServer
        if (imageHash != null && imageServer != null) put(imageHash, listOf(imageServer))
    }

    /** Hash → server for a video this device did not upload: whatever its Blossom URLs point at. */
    private fun urlTargets(video: VideoItem): Map<String, List<String>> {
        val out = mutableMapOf<String, MutableList<String>>()
        fun add(url: String?, hash: String?) {
            val uri = url?.let { runCatching { java.net.URI(it) }.getOrNull() } ?: return
            val host = uri.host ?: return
            val server = "${uri.scheme}://$host${if (uri.port > 0) ":${uri.port}" else ""}"
            val sha = hash?.takeIf { it.length == 64 }?.lowercase()
                ?: ContentSafety.extractBlossomHash(url)?.first
                ?: return
            out.getOrPut(sha) { mutableListOf() }.let { if (server !in it) it += server }
        }
        video.variants.forEach { variant ->
            add(variant.url, variant.sha256)
            variant.fallbackUrls.forEach { add(it, null) }
        }
        add(video.thumbnailUrl, null)
        return out
    }

    /** Toggles a creator subscription locally and publishes the updated NIP-51 kind 10020 Media Follows list. */
    suspend fun toggleSubscription(pubkey: String, currentlySubscribed: Boolean) {
        if (currentlySubscribed) {
            db.subscriptionDao().unsubscribe(pubkey)
        } else {
            db.subscriptionDao().subscribe(SubscriptionEntity(pubkey))
        }
        val acct = signerManager.account.value
        if (acct.pubkeyHex != null && acct.canSign) {
            val existing = latestMediaFollowsEvent
            val existingPTags = existing?.tags
                ?.filter { it.size >= 2 && it[0] == "p" && it[1] != pubkey }
                .orEmpty()
            val nextTags = buildList {
                addAll(existingPTags)
                if (!currentlySubscribed) {
                    val hasSelf = existingPTags.any { it[1] == acct.pubkeyHex }
                    if (!hasSelf && pubkey != acct.pubkeyHex) {
                        add(listOf("p", acct.pubkeyHex))
                    }
                    add(listOf("p", pubkey))
                }
            }
            val nowSec = System.currentTimeMillis() / 1000L
            val createdAt = maxOf(nowSec, (existing?.createdAt ?: 0L) + 1L)
            val unsigned = UnsignedNostrEvent(
                pubkey = acct.pubkeyHex,
                createdAt = createdAt,
                kind = NostrKinds.MEDIA_FOLLOWS,
                tags = nextTags,
                content = existing?.content.orEmpty()
            )
            ensureOwnRelayListSynced(acct.pubkeyHex)
            val targets = OutboxRouter.ownPublishRelays(
                ownOutboxRelays = _ownOutboxRelays.value,
                configuredWriteRelays = relayPool.configuredWriteRelayUrls(),
                privateRelays = _privateRelays.value,
                extraRelays = DefaultNosTubeConfig.METADATA_RELAYS
            )
            if (deliveryManager != null) {
                deliveryManager.dispatch(
                    key = "follow:${acct.pubkeyHex}",
                    action = CommunityAction.FOLLOW_SET,
                    unsignedEvent = unsigned,
                    targetRelays = targets,
                    onConfirmed = { latestMediaFollowsEvent = it }
                )
            } else {
                val signed = signerManager.signEvent(unsigned)
                if (signed != null) {
                    latestMediaFollowsEvent = signed
                    if (targets.isNotEmpty()) relayPool.connectEphemeralRelays(targets)
                    relayPool.publish(signed, targetRelays = targets.ifEmpty { null })
                }
            }
        }
    }

    /**
     * Keeps the user's NIP-51 Mute List (kind 10000) subscribed for the session across configured,
     * metadata, and the user's own NIP-65 outbox relays; the newest version wins.
     * Parses both public tags and encrypted private tags (`content`, NIP-44 or legacy NIP-04).
     */
    fun syncMuteListFromRelays(userPubkey: String) {
        muteListSyncJob?.cancel()
        mutePrivateDecryptJob?.cancel()
        val normalizedUser = userPubkey.trim().lowercase()
        muteListSyncJob = scope.launch {
            val filter = listOf(
                NostrFilter(
                    authors = listOf(normalizedUser),
                    kinds = listOf(NostrKinds.MUTE_LIST),
                    limit = 5
                )
            )
            // Ensure private relays + metadata relays are connected immediately so kind 10000 is found fast.
            val immediateExtra = (_privateRelays.value + DefaultNosTubeConfig.METADATA_RELAYS).distinct()
            if (immediateExtra.isNotEmpty()) relayPool.connectEphemeralRelays(immediateExtra)
            val initialTargets = OutboxRouter.privateListRelays(
                privateRelays = _privateRelays.value,
                ownOutboxRelays = _ownOutboxRelays.value,
                ownInboxRelays = _ownInboxRelays.value,
                configuredRelays = relayPool.configuredReadRelayUrls()
            )

            // Also fetch from the user's NIP-65 outbox relays (where Primal/Damus/Amethyst publish kind 10000).
            launch {
                ensureOwnRelayListSynced(normalizedUser)
                val extraRelays = outboxPublishRelays()
                    .map { relayPool.normalizeRelayUrl(it) }
                    .filter { it !in initialTargets }
                    .distinct()
                if (extraRelays.isNotEmpty()) {
                    relayPool.connectEphemeralRelays(extraRelays)
                    relayPool.subscribe(
                        filters = filter,
                        relayUrls = extraRelays,
                        closeOnEose = true,
                        eoseTimeoutMs = 4_500L
                    ).collect { (_, event) ->
                        maybeApplyMuteList(event)
                    }
                }
            }

            relayPool.subscribe(
                filters = filter,
                relayUrls = initialTargets.ifEmpty { null }
            ).collect { (_, event) ->
                maybeApplyMuteList(event)
            }
        }
    }

    private fun maybeApplyMuteList(event: NostrEvent) {
        val current = latestMuteListEvent
        val isNewer = current == null ||
            event.createdAt > current.createdAt ||
            (event.createdAt == current.createdAt && event.id != current.id && event.id > current.id)
        if (isNewer) {
            applyMuteList(event)
        }
    }

    fun clearMuteList() {
        muteListSyncJob?.cancel()
        muteListSyncJob = null
        mutePrivateDecryptJob?.cancel()
        mutePrivateDecryptJob = null
        latestMuteListEvent = null
        decryptedPrivateMuteCiphertext = null
        _muteList.value = MuteListSnapshot.EMPTY
        _mutedPubkeys.value = emptySet()
    }

    suspend fun clearSubscriptions() {
        latestMediaFollowsEvent = null
        db.subscriptionDao().replaceAll(emptyList())
    }

    /**
     * Adds or removes [targetPubkey] in the signed-in user's NIP-51 kind 10000 mute list and publishes it.
     * Edits the newest list found on relays so newer mutes from other clients are never dropped.
     * When muting, preserves encrypted private entries untouched; when unmuting, also removes the
     * author from encrypted private entries (re-encrypting with NIP-44) if they were privately muted.
     */
    suspend fun setAuthorMuted(targetPubkey: String, muted: Boolean): Result<Unit> = runCatching {
        val acct = signerManager.account.value
        val userPubkey = acct.pubkeyHex
        check(userPubkey != null && acct.canSign) { "Sign in to mute" }
        val normalizedTarget = MuteListSnapshot.normalizeHex(targetPubkey)

        ensureOwnRelayListSynced(userPubkey)
        val discoveryRelays = OutboxRouter.privateListRelays(
            privateRelays = _privateRelays.value,
            ownOutboxRelays = _ownOutboxRelays.value,
            ownInboxRelays = _ownInboxRelays.value,
            configuredRelays = relayPool.configuredReadRelayUrls()
        )
        relayPool.connectEphemeralRelays(discoveryRelays)
        var existing = latestMuteListEvent
        relayPool.subscribe(
            filters = listOf(NostrFilter(authors = listOf(userPubkey), kinds = listOf(NostrKinds.MUTE_LIST), limit = 1)),
            relayUrls = discoveryRelays,
            closeOnEose = true,
            eoseTimeoutMs = 4_000L,
            waitForAllEose = true
        ).collect { (_, ev) ->
            if (existing == null || ev.createdAt > existing!!.createdAt) existing = ev
        }

        val currentTags = existing?.tags.orEmpty()
        val isPubliclyMuted = currentTags.any {
            it.size >= 2 && it[0] == "p" && MuteListSnapshot.normalizeHex(it[1]) == normalizedTarget
        }

        var nextContent = existing?.content.orEmpty()
        var privateChanged = false
        var updatedPrivateTags: List<List<String>>? = null

        if (!muted && nextContent.isNotBlank()) {
            val decrypted = signerManager.decryptFromSelf(nextContent)
            val privateTags = decrypted?.let { MuteListParser.parsePrivateTags(it) }
            if (privateTags != null) {
                val filtered = privateTags.filterNot {
                    it.size >= 2 && it[0] == "p" && MuteListSnapshot.normalizeHex(it[1]) == normalizedTarget
                }
                if (filtered.size != privateTags.size) {
                    privateChanged = true
                    updatedPrivateTags = filtered
                    nextContent = if (filtered.isEmpty()) {
                        ""
                    } else {
                        signerManager.encryptToSelf(MuteListParser.serializePrivateTags(filtered))
                            ?: error("Could not re-encrypt private mute list")
                    }
                }
            }
        }

        val isPrivatelyMuted = normalizedTarget in _muteList.value.privatePubkeys
        val nextTags = when {
            muted && !isPubliclyMuted && !isPrivatelyMuted -> currentTags + listOf(listOf("p", normalizedTarget))
            !muted && isPubliclyMuted -> currentTags.filterNot {
                it.size >= 2 && it[0] == "p" && MuteListSnapshot.normalizeHex(it[1]) == normalizedTarget
            }
            privateChanged -> currentTags
            else -> null
        }
        val base = existing
        if (nextTags == null) {
            if (base != null) applyMuteList(base)
            return@runCatching
        }
        val createdAt = maxOf(System.currentTimeMillis() / 1000L, (base?.createdAt ?: 0L) + 1L)
        val unsigned = UnsignedNostrEvent(
            pubkey = userPubkey,
            createdAt = createdAt,
            kind = NostrKinds.MUTE_LIST,
            tags = nextTags,
            content = nextContent
        )
        val targets = (outboxPublishRelays() + DefaultNosTubeConfig.METADATA_RELAYS).distinct()
        val applyMuteConfirmed: suspend (NostrEvent) -> Unit = { signed ->
            if (privateChanged && updatedPrivateTags != null) {
                decryptedPrivateMuteCiphertext = nextContent.trim().ifEmpty { null }
                val merged = MuteListParser.withPrivateTags(MuteListParser.fromPublicTags(signed.tags), updatedPrivateTags)
                latestMuteListEvent = signed
                _muteList.value = merged
                _mutedPubkeys.value = merged.allPubkeys
                refreshActiveLiveStreams()
            } else {
                applyMuteList(signed)
            }
        }
        if (deliveryManager != null) {
            deliveryManager.dispatch(
                key = "mute:$userPubkey",
                action = CommunityAction.MUTE_LIST,
                unsignedEvent = unsigned,
                targetRelays = targets,
                onConfirmed = applyMuteConfirmed
            ).getOrThrow()
        } else {
            val signed = signerManager.signEvent(unsigned) ?: error("Signing mute list failed")
            applyMuteConfirmed(signed)
            relayPool.connectEphemeralRelays(targets)
            kotlinx.coroutines.withTimeoutOrNull(3_000L) {
                relayPool.relayStates.first { states -> targets.all { states[relayPool.normalizeRelayUrl(it)] != RelayConnectionState.CONNECTING } }
            }
            check(relayPool.publish(signed, targetRelays = targets) > 0) { "No relay is connected" }
        }
    }

    private fun applyMuteList(event: NostrEvent) {
        latestMuteListEvent = event
        val publicOnly = MuteListParser.fromPublicTags(event.tags)
        val ciphertext = event.content.trim()
        val preserved = if (ciphertext.isNotEmpty() && ciphertext == decryptedPrivateMuteCiphertext) {
            MuteListParser.withPrivateTags(publicOnly, _muteList.value.privateTags)
        } else {
            publicOnly
        }
        _muteList.value = preserved
        _mutedPubkeys.value = preserved.allPubkeys
        refreshActiveLiveStreams()

        if (ciphertext.isEmpty()) {
            decryptedPrivateMuteCiphertext = null
            mutePrivateDecryptJob?.cancel()
            return
        }
        if (ciphertext == decryptedPrivateMuteCiphertext) return

        mutePrivateDecryptJob?.cancel()
        mutePrivateDecryptJob = scope.launch {
            val plaintext = signerManager.decryptFromSelf(ciphertext) ?: return@launch
            if (latestMuteListEvent?.content?.trim() != ciphertext) return@launch
            val merged = MuteListParser.withDecryptedPrivateContent(
                MuteListParser.fromPublicTags(latestMuteListEvent?.tags.orEmpty()),
                plaintext
            )
            decryptedPrivateMuteCiphertext = ciphertext
            _muteList.value = merged
            _mutedPubkeys.value = merged.allPubkeys
            refreshActiveLiveStreams()
        }
    }

    /** Syncs the user's NIP-51 Media Follows list (kind 10020) from relays and fetches their videos. */
    suspend fun syncSubscriptionsFromRelays(userPubkey: String) {
        scope.launch {
            // Ensure metadata relays are connected so kind 10020 is reliably found right after boot/login
            relayPool.ensureRelaysConnected(
                listOf("wss://relay.nostu.be", "wss://purplepag.es", "wss://relay.damus.io", "wss://nos.lol")
            )
            var latest: NostrEvent? = null
            val filter = listOf(NostrFilter(authors = listOf(userPubkey), kinds = listOf(NostrKinds.MEDIA_FOLLOWS), limit = 5))
            relayPool.subscribe(filters = filter, closeOnEose = true, eoseTimeoutMs = 5000L).collect { (_, event) ->
                if (latest == null || event.createdAt >= latest!!.createdAt) {
                    latest = event
                }
            }
            latestMediaFollowsEvent = latest
            val followed = latest?.allTagValues("p")
                ?.map { it.lowercase() }
                ?.filter { it.length == 64 }
                ?.distinct()
                .orEmpty()
            db.subscriptionDao().replaceAll(followed.map { SubscriptionEntity(it) })
            followed.take(80).forEach { enqueueProfileFetch(it) }

            // Fetch recent videos from the user's Media Follows so Subscriptions feed is immediately fresh
            if (followed.isNotEmpty()) {
                val videoFilter = withDeletionFilters(listOf(
                    NostrFilter(
                        authors = followed.take(100),
                        kinds = listOf(
                            NostrKinds.VIDEO_HORIZONTAL,
                            NostrKinds.VIDEO_VERTICAL,
                            NostrKinds.VIDEO_HORIZONTAL_LEGACY,
                            NostrKinds.VIDEO_VERTICAL_LEGACY
                        ),
                        limit = 80
                    )
                ))
                relayPool.subscribe(filters = videoFilter, closeOnEose = true, eoseTimeoutMs = 5000L)
                    .collect { (relayUrl, videoEvent) ->
                        if (videoEvent.kind == NostrKinds.DELETION) {
                            processDeletionEvent(videoEvent)
                            return@collect
                        }
                        val parsed = Nip71Parser.parseVideoEvent(videoEvent, relayUrl, blossomFallbackUrls) ?: return@collect
                        if (isVideoDeletedByHeld(parsed)) return@collect
                        enqueueVideoUpsert(parsed.toEntity())
                    }
            }
        }
    }

    suspend fun saveWatchProgress(videoId: String, positionMs: Long, durationMs: Long) {
        if (durationMs <= 0L) return
        db.watchHistoryDao().upsert(WatchHistoryEntity(videoId, positionMs, durationMs))
    }

    suspend fun getWatchProgress(videoId: String): Long =
        db.watchHistoryDao().getProgress(videoId)?.positionMs ?: 0L

    suspend fun toggleWatchLater(videoId: String, isCurrentlySaved: Boolean) {
        if (isCurrentlySaved) {
            db.playlistDao().removeItem(NosTubeDatabase.WATCH_LATER_PLAYLIST_ID, videoId)
        } else {
            db.playlistDao().addItem(PlaylistItemEntity(NosTubeDatabase.WATCH_LATER_PLAYLIST_ID, videoId))
        }
    }

    suspend fun recordZapSats(videoId: String, sats: Long) {
        db.videoDao().addZapSats(videoId, sats)
    }

    /**
     * Resolves the prioritized relay list for a NIP-57 `kind 9734` Zap Request (`["relays", ...]`),
     * prioritizing the recipient's NIP-65 inbox relays so the Lightning wallet publishes the
     * `kind 9735` Zap Receipt where both the recipient and NosTube read it.
     */
    suspend fun resolveZapRequestRelays(video: VideoItem): List<String> {
        signerManager.account.value.pubkeyHex?.let { ensureOwnRelayListSynced(it) }
        val recipientPubkey = video.creatorPubkey
        val recipientRelays = resolveAuthorRelaysBatch(listOf(recipientPubkey))[recipientPubkey]
        val baseRelays = EngagementAggregator.zapRequestRelays(
            video = video,
            recipientRelays = recipientRelays,
            senderOutboxRelays = _ownOutboxRelays.value,
            configuredWriteRelays = relayPool.configuredWriteRelayUrls()
        )
        return (video.liveRelays + baseRelays).distinct()
    }

    /**
     * Marks a zap as PENDING and listens on Nostr relays for the matching NIP-57 Zap Receipt (kind 9735).
     * Only records the zap in Room once a genuine `kind 9735` receipt with the matching `bolt11` tag arrives;
     * if the user cancels in their Lightning wallet, the pending state expires cleanly without faking a zap.
     */
    fun watchForZapReceipt(
        video: VideoItem,
        expectedBolt11: String,
        fallbackAmountSats: Long,
        extraRelays: List<String> = emptyList(),
        timeoutMs: Long = 90_000L,
        onConfirmed: (Long) -> Unit = {}
    ) {
        val targetBolt11 = expectedBolt11.trim().lowercase()
        _pendingZapVideoIds.value = _pendingZapVideoIds.value + video.id
        scope.launch {
            var confirmed = false
            try {
                val sinceSec = (System.currentTimeMillis() / 1000L) - 30L
                val videoCoord = video.dTag?.let { "${video.kind}:${video.pubkey}:$it" }
                val filters = buildList {
                    add(NostrFilter(kinds = listOf(NostrKinds.ZAP_RECEIPT), eTags = listOf(video.id), since = sinceSec, limit = 20))
                    videoCoord?.let { coord ->
                        add(NostrFilter(kinds = listOf(NostrKinds.ZAP_RECEIPT), aTags = listOf(coord), since = sinceSec, limit = 20))
                    }
                }
                val authorRelays = resolveAuthorRelaysBatch(listOf(video.pubkey))[video.pubkey]
                val targetRelays = (
                    extraRelays +
                        EngagementAggregator.targetRelaysForVideo(
                            video = video,
                            configuredReadRelays = relayPool.configuredReadRelayUrls(),
                            authorRelays = authorRelays,
                            includeZapRelays = true
                        ) + _ownOutboxRelays.value + _ownInboxRelays.value
                    ).mapNotNull { RelayBrowsing.normalizeBrowseRelay(it).getOrNull() }.distinct()
                relayPool.connectEphemeralRelays(targetRelays)
                kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
                    relayPool.subscribe(
                        filters = filters,
                        relayUrls = targetRelays,
                        closeOnEose = false
                    ).collect { (_, event) ->
                        val receiptBolt11 = event.firstTagValue("bolt11")?.trim()?.lowercase()
                        if (receiptBolt11 == targetBolt11) {
                            val parsedSats = TimelineZapParser.parseZapReceipt(event)?.amountSats
                                ?.takeIf { it > 0L } ?: fallbackAmountSats
                            if (recordZapInCache(video.id, event.id, parsedSats)) {
                                publishEngagementSnapshot(setOf(video.id), persistToDb = true)
                            } else {
                                db.videoDao().addZapSats(video.id, parsedSats)
                            }
                            val updatedZaps = _zappedVideoIds.value + listOfNotNull(video.id, videoCoord)
                            _zappedVideoIds.value = updatedZaps
                            signerManager.account.value.pubkeyHex?.let { pk ->
                                preferences?.saveZappedIds(pk, updatedZaps)
                            }
                            confirmed = true
                            onConfirmed(parsedSats)
                            throw kotlinx.coroutines.CancellationException("Zap receipt confirmed")
                        }
                    }
                }
            } catch (_: kotlinx.coroutines.CancellationException) {
                // Normal completion once confirmed or timed out
            } finally {
                _pendingZapVideoIds.value = _pendingZapVideoIds.value - video.id
            }
        }
    }

    /** Loads the newest own kind 0 from the configured read and metadata relays. */
    suspend fun fetchOwnProfile(): Result<ProfileMetadata?> = runCatching {
        val pubkey = signerManager.account.value.pubkeyHex ?: error("Sign in to edit your profile")
        val event = fetchOwnProfileEvent(pubkey) ?: return@runCatching null
        val profile = parseProfileEvent(event) ?: error("Profile metadata is invalid")
        db.profileDao().upsert(profile)
        profile.toDomain()
    }

    fun isValidProfileField(key: String, input: String): Boolean {
        val value = input.trim()
        if (value.isEmpty()) return true
        return when (key) {
            "picture", "banner", "website" -> {
                val uri = runCatching { java.net.URI(value) }.getOrNull()
                uri != null && uri.scheme?.lowercase() in listOf("http", "https") &&
                    !uri.host.isNullOrBlank() && uri.userInfo == null
            }
            "nip05", "lud16" -> Regex("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9](?:[A-Za-z0-9\\-]*[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9\\-]*[A-Za-z0-9])?)*$").matches(value)
            else -> true
        }
    }

    /**
     * Publishes edited fields over the latest kind 0, preserving other metadata.
     * [baseCreatedAt] is the created_at of the version the form was filled from (0 = none existed): if relays now
     * hold a newer profile, fail with [ProfileChangedElsewhere] rather than overwrite edits made in another client.
     */
    suspend fun publishProfile(profile: ProfileMetadata, baseCreatedAt: Long): Result<Unit> = runCatching {
        val account = signerManager.account.value
        val pubkey = account.pubkeyHex
        check(pubkey != null && account.canSign && pubkey == profile.pubkey) { "Sign in to edit your profile" }

        val fields = mapOf(
            "name" to profile.name,
            "display_name" to profile.displayName,
            "about" to profile.about,
            "picture" to profile.picture,
            "banner" to profile.banner,
            "website" to profile.website,
            "nip05" to profile.nip05,
            "lud16" to profile.lud16
        ).mapValues { (_, value) -> value?.trim().orEmpty() }
        for (key in listOf("picture", "banner", "website", "nip05", "lud16")) {
            require(isValidProfileField(key, fields.getValue(key))) { "Invalid $key" }
        }

        val existing = fetchOwnProfileEvent(pubkey)
        if ((existing?.createdAt ?: 0L) > baseCreatedAt) throw ProfileChangedElsewhere()
        val metadata = if (existing == null) mutableMapOf() else {
            val obj = json.parseToJsonElement(existing.content) as? JsonObject
                ?: error("Profile metadata is invalid")
            obj.toMutableMap()
        }
        fields.forEach { (key, value) ->
            if (value.isEmpty()) metadata.remove(key)
            else metadata[key] = kotlinx.serialization.json.JsonPrimitive(value)
        }
        check(signerManager.account.value.pubkeyHex == pubkey && signerManager.account.value.canSign) {
            "Account changed while editing profile"
        }
        val unsigned = UnsignedNostrEvent(
            pubkey = pubkey,
            createdAt = maxOf(System.currentTimeMillis() / 1000L, (existing?.createdAt ?: 0L) + 1L),
            kind = NostrKinds.METADATA,
            tags = existing?.tags.orEmpty(),
            content = JsonObject(metadata).toString()
        )
        ensureOwnRelayListSynced(pubkey)
        val targets = (outboxPublishRelays() + DefaultNosTubeConfig.METADATA_RELAYS).distinct()
        val persistProfile: suspend (NostrEvent) -> Unit = { signed ->
            db.profileDao().upsert(parseProfileEvent(signed) ?: error("Published profile metadata is invalid"))
        }
        if (deliveryManager != null) {
            deliveryManager.dispatch(
                key = "profile:$pubkey",
                action = CommunityAction.PROFILE,
                unsignedEvent = unsigned,
                targetRelays = targets,
                onConfirmed = persistProfile
            ).getOrThrow()
        } else {
            val signed = signerManager.signEvent(unsigned) ?: error("Signing profile failed")
            relayPool.connectEphemeralRelays(targets)
            kotlinx.coroutines.withTimeoutOrNull(3_000L) {
                relayPool.relayStates.first { states -> targets.all { states[relayPool.normalizeRelayUrl(it)] != RelayConnectionState.CONNECTING } }
            }
            check(relayPool.publish(signed, targetRelays = targets) > 0) { "No relay is connected" }
            persistProfile(signed)
        }
    }

    private suspend fun fetchOwnProfileEvent(pubkey: String): NostrEvent? {
        val relays = (relayPool.configuredReadRelayUrls() + DefaultNosTubeConfig.METADATA_RELAYS).distinct()
        relayPool.connectEphemeralRelays(relays)
        kotlinx.coroutines.withTimeoutOrNull(3_000L) {
            relayPool.relayStates.first { states -> relays.any { states[relayPool.normalizeRelayUrl(it)] == RelayConnectionState.CONNECTED } }
        }
        check(relays.any { relayPool.relayStates.value[relayPool.normalizeRelayUrl(it)] == RelayConnectionState.CONNECTED }) {
            "No relay is connected"
        }
        var newest: NostrEvent? = null
        relayPool.subscribe(
            filters = listOf(NostrFilter(authors = listOf(pubkey), kinds = listOf(NostrKinds.METADATA), limit = 1)),
            relayUrls = relays,
            closeOnEose = true,
            eoseTimeoutMs = 4_000L,
            waitForAllEose = true
        ).collect { (_, event) ->
            val current = newest
            if (current == null || event.createdAt > current.createdAt ||
                (event.createdAt == current.createdAt && event.id < current.id)) newest = event
        }
        return newest
    }

    fun enqueueProfileFetch(pubkey: String, force: Boolean = false) {
        if (!force && !fetchedProfilePubkeys.add(pubkey)) return
        pendingProfilePubkeys.add(pubkey)
        if (profileBatchJob?.isActive == true) return
        profileBatchJob = scope.launch {
            delay(250)
            val batch = pendingProfilePubkeys.toList().take(60)
            pendingProfilePubkeys.removeAll(batch.toSet())
            if (batch.isEmpty()) return@launch
            val filter = listOf(NostrFilter(authors = batch, kinds = listOf(NostrKinds.METADATA), limit = batch.size))
            val collectedProfiles = mutableListOf<ProfileEntity>()
            relayPool.subscribe(
                filters = filter,
                relayUrls = DefaultNosTubeConfig.METADATA_RELAYS,
                closeOnEose = true,
                eoseTimeoutMs = 3500L
            ).collect { (_, event) ->
                parseProfileEvent(event)?.let { collectedProfiles.add(it) }
                if (collectedProfiles.size >= 15) {
                    db.profileDao().upsertAll(collectedProfiles.toList())
                    collectedProfiles.clear()
                }
            }
            if (collectedProfiles.isNotEmpty()) {
                db.profileDao().upsertAll(collectedProfiles)
            }
        }
    }

    private fun parseProfileEvent(event: NostrEvent): ProfileEntity? = runCatching {
        val obj = json.parseToJsonElement(event.content) as? JsonObject ?: return null
        fun str(key: String) = obj[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ProfileEntity(
            pubkey = event.pubkey,
            name = str("name"),
            displayName = str("display_name") ?: str("displayName"),
            picture = str("picture"),
            banner = str("banner"),
            about = str("about"),
            nip05 = str("nip05"),
            lud16 = str("lud16"),
            lud06 = str("lud06"),
            website = str("website"),
            updatedAt = event.createdAt
        )
    }.getOrNull()

    private fun VideoItem.toEntity(): VideoEntity = VideoEntity(
        id = id,
        kind = kind,
        dTag = dTag,
        pubkey = pubkey,
        title = title,
        description = description,
        thumbnailUrl = thumbnailUrl,
        blurhash = blurhash,
        durationSeconds = durationSeconds,
        publishedAt = publishedAt,
        createdAt = createdAt,
        hashtagsJson = json.encodeToString(hashtags),
        variantsJson = json.encodeToString(variants),
        subtitlesJson = json.encodeToString(subtitles),
        chaptersJson = json.encodeToString(chapters),
        contentWarning = contentWarning,
        isShort = isShort,
        relayUrl = relayUrl,
        zapTotalSats = zapTotalSats,
        reactionCount = reactionCount,
        commentCount = commentCount
    )

    private fun VideoEntity.decodedJson(): DecodedVideoJson {
        val cached = decodedJsonCache.get(id)
        if (cached != null &&
            cached.hashtagsJson == hashtagsJson &&
            cached.variantsJson == variantsJson &&
            cached.subtitlesJson == subtitlesJson &&
            cached.chaptersJson == chaptersJson
        ) return cached
        return DecodedVideoJson(
            hashtagsJson = hashtagsJson,
            variantsJson = variantsJson,
            subtitlesJson = subtitlesJson,
            chaptersJson = chaptersJson,
            hashtags = runCatching { json.decodeFromString<List<String>>(hashtagsJson) }.getOrDefault(emptyList()),
            variants = runCatching { json.decodeFromString<List<VideoVariant>>(variantsJson) }.getOrDefault(emptyList()),
            subtitles = runCatching { json.decodeFromString<List<VideoSubtitle>>(subtitlesJson) }.getOrDefault(emptyList()),
            chapters = runCatching { json.decodeFromString<List<VideoChapter>>(chaptersJson) }.getOrDefault(emptyList()),
        ).also { decodedJsonCache.put(id, it) }
    }

    private fun VideoEntity.toDomain(): VideoItem {
        val decoded = decodedJson()
        return VideoItem(
            id = id,
            kind = kind,
            dTag = dTag,
            pubkey = pubkey,
            title = title,
            description = description,
            thumbnailUrl = thumbnailUrl,
            blurhash = blurhash,
            durationSeconds = durationSeconds,
            publishedAt = publishedAt,
            createdAt = createdAt,
            hashtags = decoded.hashtags,
            variants = decoded.variants,
            subtitles = decoded.subtitles,
            chapters = decoded.chapters,
            contentWarning = contentWarning,
            isShort = isShort,
            relayUrl = relayUrl,
            zapTotalSats = zapTotalSats,
            reactionCount = reactionCount,
            commentCount = commentCount
        )
    }

    private fun ProfileEntity.toDomain(): ProfileMetadata = ProfileMetadata(
        pubkey = pubkey,
        name = name,
        displayName = displayName,
        picture = picture,
        banner = banner,
        about = about,
        nip05 = nip05,
        lud16 = lud16,
        lud06 = lud06,
        website = website,
        updatedAt = updatedAt
    )
}
