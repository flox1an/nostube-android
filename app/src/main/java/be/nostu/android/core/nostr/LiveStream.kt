package be.nostu.android.core.nostr

import java.net.URI
import java.util.concurrent.ConcurrentHashMap

private const val STALE_AFTER_SECS = 2 * 3600L
private const val ENDED_AFTER_SECS = 12 * 3600L
private const val LIVE_LOOKBACK_SECS = 24 * 3600L
private const val CHANNEL_LIVE_LIMIT = 30
private const val MAX_FUTURE_SKEW_SECS = 60L

/** Builds NIP-53 kind-30311 filters for one channel: published directly or naming it in a `p` tag (e.g. zap.stream). */
fun buildChannelLiveFilters(pubkey: String, nowSecs: Long): List<NostrFilter> {
    val clean = pubkey.trim().lowercase()
    if (!clean.matches(HEX64)) return emptyList()
    val since = (nowSecs - LIVE_LOOKBACK_SECS).coerceAtLeast(0L)
    return listOf(
        NostrFilter(
            authors = listOf(clean),
            kinds = listOf(NostrKinds.LIVE_EVENT),
            since = since,
            limit = CHANNEL_LIVE_LIMIT
        ),
        NostrFilter(
            kinds = listOf(NostrKinds.LIVE_EVENT),
            pTags = listOf(clean),
            since = since,
            limit = CHANNEL_LIVE_LIMIT
        )
    )
}

enum class LiveStreamStatus { PLANNED, LIVE, STALE, ENDED }

data class LiveStream(
    val address: String,
    val eventId: String,
    val publisherPubkey: String,
    val hostPubkey: String,
    val identifier: String,
    val title: String,
    val summary: String,
    val imageUrl: String?,
    val streamingUrl: String?,
    val recordingUrl: String?,
    val status: LiveStreamStatus,
    val rawStatus: String,
    val startsAt: Long?,
    val endsAt: Long?,
    val updatedAt: Long,
    val relays: List<String>,
    val hashtags: List<String>,
    val contentWarning: String?,
    val viewers: Int? = null
) {
    fun currentStatus(nowSecs: Long): LiveStreamStatus =
        effectiveLiveStatus(rawStatus, updatedAt, nowSecs)

    fun toVideoItem(nowSecs: Long = updatedAt): VideoItem {
        val current = currentStatus(nowSecs)
        val playbackUrl = if (current == LiveStreamStatus.ENDED) recordingUrl else streamingUrl
        val u = playbackUrl?.let { runCatching { URI(it) }.getOrNull() }
        val isHls = u?.path?.lowercase()?.endsWith(".m3u8") == true
        return VideoItem(
            id = eventId,
            kind = NostrKinds.LIVE_EVENT,
            dTag = identifier,
            pubkey = publisherPubkey,
            title = title.ifBlank { identifier },
            description = summary,
            thumbnailUrl = imageUrl,
            blurhash = null,
            durationSeconds = 0L,
            publishedAt = startsAt ?: updatedAt,
            createdAt = updatedAt,
            hashtags = hashtags,
            variants = if (playbackUrl != null) listOf(VideoVariant(url = playbackUrl, isHls = isHls)) else emptyList(),
            subtitles = emptyList(),
            chapters = emptyList(),
            contentWarning = contentWarning,
            isShort = false,
            relayUrl = relays.firstOrNull(),
            liveStreamAddress = address,
            liveHostPubkey = hostPubkey,
            liveRelays = relays,
            liveViewers = viewers
        )
    }
}

/**
 * In-memory replaceable store for NIP-53 live stream events.
 * Keeps the newest revision per addressable coordinate, enforces blocklists,
 * and dynamically expires stale/ended streams against the current clock.
 */
class LiveStreamStore {
    private val byAddress = ConcurrentHashMap<String, LiveStream>()

    /**
     * Ingests a kind-30311 event. Returns the accepted [LiveStream] if it updated the store,
     * or null if it was invalid, older than an existing revision, or blocked.
     */
    fun ingest(
        event: NostrEvent,
        nowSecs: Long,
        blockedPubkeys: Set<String> = emptySet(),
        blockedEvents: Set<String> = emptySet()
    ): LiveStream? {
        if (event.id in blockedEvents) return null
        val stream = parseLiveStream(event, nowSecs) ?: return null
        if (stream.publisherPubkey in blockedPubkeys || stream.hostPubkey in blockedPubkeys) return null

        var accepted: LiveStream? = null
        byAddress.compute(stream.address) { _, existing ->
            val shouldReplace = existing == null ||
                stream.updatedAt > existing.updatedAt ||
                (stream.updatedAt == existing.updatedAt && stream.eventId > existing.eventId)
            if (shouldReplace) {
                accepted = stream
                stream
            } else {
                existing
            }
        }
        return accepted
    }

    /**
     * Returns currently active, playable live streams (re-evaluating time-based expiration
     * and blocklists), and prunes streams that have expired to [LiveStreamStatus.ENDED].
     */
    fun activeVideoItems(
        nowSecs: Long,
        blockedPubkeys: Set<String> = emptySet(),
        blockedEvents: Set<String> = emptySet()
    ): List<VideoItem> {
        val active = ArrayList<LiveStream>()
        val iterator = byAddress.entries.iterator()
        while (iterator.hasNext()) {
            val stream = iterator.next().value
            val status = stream.currentStatus(nowSecs)
            if (status == LiveStreamStatus.ENDED && stream.rawStatus == "live") {
                iterator.remove()
                continue
            }
            if ((status == LiveStreamStatus.LIVE || status == LiveStreamStatus.STALE) &&
                stream.streamingUrl != null &&
                stream.publisherPubkey !in blockedPubkeys &&
                stream.hostPubkey !in blockedPubkeys &&
                stream.eventId !in blockedEvents
            ) {
                active.add(stream)
            }
        }
        return active
            .sortedWith(
                compareBy<LiveStream> { it.currentStatus(nowSecs) == LiveStreamStatus.STALE }
                    .thenByDescending { it.viewers ?: 0 }
                    .thenByDescending { it.updatedAt }
                    .thenByDescending { it.eventId }
            )
            .map { it.toVideoItem(nowSecs) }
    }

    /** Returns the channel's currently live (non-stale) playable stream, matching the desktop profile banner. */
    fun liveStreamForHost(
        hostPubkey: String,
        nowSecs: Long,
        blockedPubkeys: Set<String> = emptySet(),
        blockedEvents: Set<String> = emptySet()
    ): VideoItem? {
        val target = hostPubkey.trim().lowercase()
        return byAddress.values
            .asSequence()
            .filter {
                it.hostPubkey == target &&
                    it.currentStatus(nowSecs) == LiveStreamStatus.LIVE &&
                    it.streamingUrl != null &&
                    it.publisherPubkey !in blockedPubkeys &&
                    it.hostPubkey !in blockedPubkeys &&
                    it.eventId !in blockedEvents
            }
            .sortedWith(
                compareByDescending<LiveStream> { it.viewers ?: 0 }
                    .thenByDescending { it.updatedAt }
                    .thenByDescending { it.eventId }
            )
            .firstOrNull()
            ?.toVideoItem(nowSecs)
    }

    fun clear() {
        byAddress.clear()
    }
}

fun effectiveLiveStatus(rawStatus: String, updatedAt: Long, nowSecs: Long): LiveStreamStatus =
    when (rawStatus.trim().lowercase()) {
        "planned" -> LiveStreamStatus.PLANNED
        "live" -> {
            val age = (nowSecs - updatedAt).coerceAtLeast(0L)
            when {
                age > ENDED_AFTER_SECS -> LiveStreamStatus.ENDED
                age > STALE_AFTER_SECS -> LiveStreamStatus.STALE
                else -> LiveStreamStatus.LIVE
            }
        }
        else -> LiveStreamStatus.ENDED
    }

fun parseLiveStream(event: NostrEvent, nowSecs: Long = System.currentTimeMillis() / 1000L): LiveStream? {
    if (event.kind != NostrKinds.LIVE_EVENT) return null
    val updatedAt = event.createdAt
    if (updatedAt > nowSecs + MAX_FUTURE_SKEW_SECS) return null
    val publisher = event.pubkey.lowercase()
    if (!publisher.matches(HEX64)) return null
    val identifier = event.firstTagValue("d")?.takeIf { it.isNotEmpty() && it.length <= 255 } ?: return null
    val host = event.tags.firstOrNull { tag ->
        tag.size >= 4 && tag[0] == "p" && tag[3].trim().equals("host", ignoreCase = true)
    }?.getOrNull(1)?.trim()?.lowercase()?.takeIf { it.matches(HEX64) } ?: publisher
    val rawStatus = event.firstTagValue("status")?.trim()?.lowercase().orEmpty()
    val status = effectiveLiveStatus(rawStatus, updatedAt, nowSecs)
    val streaming = event.tags.firstOrNull { it.size >= 2 && it[0] == "streaming" }
        ?.getOrNull(1)?.let { safePlaybackUrl(it) }
    val recording = event.firstTagValue("recording")?.let { safePlaybackUrl(it) }
    val image = event.firstTagValue("image")?.let { safeMediaUrl(it) }
    val relays = event.tags.filter { it.firstOrNull() == "relays" }
        .flatMap { it.drop(1) }
        .mapNotNull { safeRelayUrl(it) }
        .distinct()
        .take(10)
    val hashtags = event.tags.filter { it.size >= 2 && it[0] == "t" }
        .mapNotNull { it[1].trim().takeIf { v -> v.isNotEmpty() } }
    val contentWarning = event.tags.firstOrNull { it.firstOrNull() == "content-warning" }?.let { tag ->
        tag.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() } ?: "NSFW"
    }
    return LiveStream(
        address = "30311:$publisher:$identifier",
        eventId = event.id,
        publisherPubkey = publisher,
        hostPubkey = host,
        identifier = identifier,
        title = event.firstTagValue("title")?.trim().orEmpty(),
        summary = event.firstTagValue("summary")?.trim() ?: event.content.trim(),
        imageUrl = image,
        streamingUrl = streaming,
        recordingUrl = recording,
        status = status,
        rawStatus = rawStatus,
        startsAt = event.firstTagValue("starts")?.toLongOrNull(),
        endsAt = event.firstTagValue("ends")?.toLongOrNull(),
        updatedAt = updatedAt,
        relays = relays,
        hashtags = hashtags,
        contentWarning = contentWarning,
        viewers = event.firstTagValue("current_participants")?.toIntOrNull()?.takeIf { it > 0 }
    )
}

private val HEX64 = Regex("[0-9a-f]{64}")

private fun safeRelayUrl(raw: String): String? {
    val uri = runCatching { URI(raw.trim()) }.getOrNull() ?: return null
    if (uri.host.isNullOrBlank()) return null
    if (uri.scheme != "wss" && uri.scheme != "ws") return null
    return raw.trim().trimEnd('/')
}

private fun safeMediaUrl(raw: String): String? {
    val uri = runCatching { URI(raw.trim()) }.getOrNull() ?: return null
    if (uri.host.isNullOrBlank()) return null
    if (uri.scheme != "https" && uri.scheme != "http") return null
    return raw.trim()
}

private fun safePlaybackUrl(raw: String): String? {
    val url = safeMediaUrl(raw) ?: return null
    val path = runCatching { URI(url).path }.getOrNull()?.lowercase().orEmpty()
    return url.takeIf { path.endsWith(".m3u8") || path.endsWith(".mp4") }
}
