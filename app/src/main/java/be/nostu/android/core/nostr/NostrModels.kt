package be.nostu.android.core.nostr

import androidx.compose.runtime.Immutable
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

object NostrKinds {
    const val METADATA = 0
    const val TEXT_NOTE = 1
    const val CONTACTS = 3
    const val DELETION = 5
    const val REACTION = 7
    const val FILE_METADATA = 1063 // NIP-94 URL discovery
    const val VIDEO_HORIZONTAL_LEGACY = 21
    const val VIDEO_VERTICAL_LEGACY = 22
    const val COMMENT = 1111 // NIP-22
    const val ZAP_REQUEST = 9734 // NIP-57
    const val ZAP_RECEIPT = 9735 // NIP-57
    const val MUTE_LIST = 10000 // NIP-51
    const val RELAY_LIST = 10002 // NIP-65
    const val FAVORITE_RELAYS = 10012 // NIP-51 Favorite relays / relay feeds
    const val MEDIA_FOLLOWS = 10020 // NIP-51 Media Follows (NosTube subscriptions)
    const val BLOSSOM_SERVERS = 10063 // BUD-03
    const val VIEW_EVENT = 22236 // NosTube view tracking
    const val NWC_REQUEST = 23194 // NIP-47
    const val NWC_RESPONSE = 23195 // NIP-47
    const val BLOSSOM_AUTH = 24242 // BUD-01
    const val RELAY_SET = 30002 // NIP-51 Relay sets
    const val CURATION_SET = 30005 // Video playlists
    const val VIDEO_HORIZONTAL = 34235 // NIP-71 landscape
    const val VIDEO_VERTICAL = 34236 // NIP-71 portrait / Shorts
    const val LIVE_EVENT = 30311 // NIP-53 live stream
    const val LIVE_CHAT = 1311 // NIP-53 live chat message
}

// NIP-01 requires every field on the wire. RelayPool encodes with encodeDefaults = false (to keep filters
// compact), so the defaulted fields must opt in or an empty list/content is dropped and relays reject the event.
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class NostrEvent(
    val id: String,
    val pubkey: String,
    @SerialName("created_at") val createdAt: Long,
    val kind: Int,
    @EncodeDefault val tags: List<List<String>> = emptyList(),
    @EncodeDefault val content: String = "",
    val sig: String
) {
    fun firstTagValue(name: String): String? =
        tags.firstOrNull { it.size >= 2 && it[0] == name }?.get(1)

    fun allTagValues(name: String): List<String> =
        tags.filter { it.size >= 2 && it[0] == name }.map { it[1] }

    val dTag: String? get() = firstTagValue("d")

    val addressableCoordinate: String?
        get() = dTag?.let { "$kind:$pubkey:$it" }
}

data class UnsignedNostrEvent(
    val pubkey: String,
    val createdAt: Long = System.currentTimeMillis() / 1000L,
    val kind: Int,
    val tags: List<List<String>> = emptyList(),
    val content: String = ""
)

@Serializable
data class NostrFilter(
    val ids: List<String>? = null,
    val authors: List<String>? = null,
    val kinds: List<Int>? = null,
    @SerialName("#e") val eTags: List<String>? = null,
    @SerialName("#E") val rootETags: List<String>? = null,
    @SerialName("#p") val pTags: List<String>? = null,
    @SerialName("#P") val upperPTags: List<String>? = null,
    @SerialName("#t") val tTags: List<String>? = null,
    @SerialName("#d") val dTags: List<String>? = null,
    @SerialName("#a") val aTags: List<String>? = null,
    @SerialName("#A") val rootATags: List<String>? = null,
    @SerialName("#x") val xTags: List<String>? = null,
    @SerialName("#K") val kTags: List<String>? = null,
    val since: Long? = null,
    val until: Long? = null,
    val limit: Int? = null,
    val search: String? = null
)

@Immutable
@Serializable
data class RelayConfig(
    val url: String,
    val name: String,
    val read: Boolean = true,
    val write: Boolean = true
)

enum class RelayConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

@Immutable
@Serializable
data class BlossomServerConfig(
    val url: String,
    val name: String,
    val uploadEnabled: Boolean = true
)

@Immutable
@Serializable
data class ProfileMetadata(
    val pubkey: String,
    val name: String? = null,
    val displayName: String? = null,
    val picture: String? = null,
    val banner: String? = null,
    val about: String? = null,
    val nip05: String? = null,
    val lud16: String? = null,
    val lud06: String? = null,
    val website: String? = null,
    val updatedAt: Long = 0L
) {
    val bestName: String
        get() = displayName?.takeIf { it.isNotBlank() }
            ?: name?.takeIf { it.isNotBlank() }
            ?: Nip19.shortNpub(pubkey)
}

@Immutable
@Serializable
data class VideoVariant(
    val url: String,
    val sha256: String? = null,
    val mimeType: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val sizeBytes: Long? = null,
    val bitrate: Long? = null,
    val qualityLabel: String = "Auto",
    val fallbackUrls: List<String> = emptyList(),
    val isHls: Boolean = false
)

@Immutable
@Serializable
data class VideoSubtitle(
    val language: String,
    val url: String,
    val label: String = language.uppercase()
)

@Immutable
@Serializable
data class VideoChapter(
    val title: String,
    val startSeconds: Long
)

@Immutable
@Serializable
data class VideoItem(
    val id: String,
    val kind: Int,
    val dTag: String?,
    val pubkey: String,
    val title: String,
    val description: String,
    val thumbnailUrl: String?,
    val blurhash: String?,
    val durationSeconds: Long,
    val publishedAt: Long,
    val createdAt: Long,
    val hashtags: List<String>,
    val variants: List<VideoVariant>,
    val subtitles: List<VideoSubtitle>,
    val chapters: List<VideoChapter>,
    val contentWarning: String?,
    val isShort: Boolean,
    val relayUrl: String?,
    val zapTotalSats: Long = 0L,
    val reactionCount: Int = 0,
    val commentCount: Int = 0,
    val liveStreamAddress: String? = null,
    val liveHostPubkey: String? = null,
    val liveRelays: List<String> = emptyList(),
    val liveViewers: Int? = null
) {
    val isLive: Boolean get() = liveStreamAddress != null
    val creatorPubkey: String get() = liveHostPubkey ?: pubkey
    val primaryUrl: String? get() = variants.firstOrNull()?.url

    val allPlaybackUrls: List<String>
        get() = buildList {
            for (v in variants) {
                add(v.url)
                addAll(v.fallbackUrls)
            }
        }.distinct()

    val sha256: String?
        get() = variants.firstNotNullOfOrNull { it.sha256 }

    val naddrOrNevent: String
        get() = if (dTag != null && (kind == NostrKinds.VIDEO_HORIZONTAL || kind == NostrKinds.VIDEO_VERTICAL || kind == NostrKinds.LIVE_EVENT)) {
            Nip19.encodeNaddr(kind, pubkey, dTag, listOfNotNull(relayUrl))
        } else {
            Nip19.encodeNevent(id, pubkey, kind, listOfNotNull(relayUrl))
        }
}

@Immutable
data class VideoComment(
    val id: String,
    val pubkey: String,
    val content: String,
    val createdAt: Long,
    val replyToId: String? = null
)

object DefaultNosTubeConfig {
    /** Exact default relays from nostu.be (apps/web/src/constants/relays.ts) */
    val DEFAULT_RELAYS = listOf(
        RelayConfig("wss://relay.nostu.be", "relay.nostu.be", read = true, write = true),
        RelayConfig("wss://relay.divine.video", "relay.divine.video", read = true, write = true),
        RelayConfig("wss://relay.primal.net", "relay.primal.net", read = true, write = true),
        RelayConfig("wss://nos.lol", "nos.lol", read = true, write = true),
        RelayConfig("wss://offchain.pub", "offchain.pub", read = true, write = false),
        RelayConfig("wss://nostr.wine", "nostr.wine", read = true, write = false)
    )

    val METADATA_RELAYS = listOf(
        "wss://purplepag.es",
        "wss://relay.primal.net",
        "wss://nos.lol"
    )

    val ZAP_RELAYS = listOf(
        "wss://relay.primal.net",
        "wss://nos.lol"
    )

    val DEFAULT_BLOSSOM_SERVERS = listOf(
        BlossomServerConfig("https://blossom.primal.net", "blossom.primal.net"),
        BlossomServerConfig("https://cdn.satellite.earth", "cdn.satellite.earth"),
        BlossomServerConfig("https://blossom.oxtr.dev", "blossom.oxtr.dev")
    )

    val ZAP_PRESET_AMOUNTS = listOf(21L, 100L, 500L, 1000L, 5000L)
}
