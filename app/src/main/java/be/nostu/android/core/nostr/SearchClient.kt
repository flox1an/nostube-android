package be.nostu.android.core.nostr

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

@Serializable
data class SearchTextTrackDto(
    val url: String,
    val lang: String? = null
)

@Serializable
data class ExternalSearchHitDto(
    @SerialName("event_id") val eventId: String,
    val title: String = "",
    @SerialName("content_preview") val contentPreview: String = "",
    val pubkey: String,
    val kind: Int = NostrKinds.VIDEO_HORIZONTAL,
    @SerialName("created_at") val createdAt: Long = 0L,
    @SerialName("published_at") val publishedAt: Long? = null,
    val duration: Double? = null,
    val thumbnail: String? = null,
    val videoUrl: String? = null,
    val tags: List<String> = emptyList(),
    val mimeType: String? = null,
    val dimensions: String? = null,
    val textTracks: List<SearchTextTrackDto>? = null,
    val contentWarning: String? = null
)

@Serializable
data class SearchVideosResponseDto(
    val hits: List<ExternalSearchHitDto> = emptyList()
)

@Serializable
data class PeopleSearchHitDto(
    val pubkey: String,
    val npub: String = "",
    val name: String? = null,
    @SerialName("display_name") val displayName: String? = null,
    val username: String? = null,
    val about: String? = null,
    val picture: String? = null,
    val nip05: String? = null,
    val lud16: String? = null,
    val videoCount: Int = 0,
    val globalTrustScore: Double = 0.0
)

@Serializable
data class SearchPeopleResponseDto(
    val hits: List<PeopleSearchHitDto> = emptyList()
)

data class SearchResponse(
    val videos: List<VideoItem>,
    val people: List<PeopleSearchHitDto>,
    val fromSearchEngine: Boolean
)

/**
 * Native Kotlin client for `https://search.nostu.be` (MeiliSearch-backed Nostube Search API),
 * matching `apps/web/src/lib/search-client.ts`.
 */
class SearchClient(
    private val baseUrl: String = DEFAULT_SEARCH_SERVICE_URL,
    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun searchVideosAndPeople(
        query: String,
        presetPubkey: String = ContentSafety.DEFAULT_PRESET_PUBKEY,
        nsfwFilter: NsfwFilterMode = NsfwFilterMode.HIDE,
        blossomFallbackServers: List<String> = emptyList()
    ): Result<SearchResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = query.trim()
            val nsfwParam = nsfwFilter.name.lowercase()
            val videoUrl = if (clean.startsWith("#") && clean.length > 1) {
                val tag = clean.removePrefix("#").lowercase()
                "$baseUrl/api/tags?t=${enc(tag)}&limit=60&presetPubkey=${enc(presetPubkey)}&nsfwFilter=${enc(nsfwParam)}"
            } else {
                "$baseUrl/api/search?q=${enc(clean)}&limit=50&presetPubkey=${enc(presetPubkey)}&nsfwFilter=${enc(nsfwParam)}"
            }

            val videoBody = fetchString(videoUrl)
            val videoResp = json.decodeFromString<SearchVideosResponseDto>(videoBody)
            val videos = videoResp.hits.mapNotNull { mapHitToVideoItem(it, blossomFallbackServers) }

            val people = if (!clean.startsWith("#")) {
                runCatching {
                    val peopleUrl = "$baseUrl/api/people?q=${enc(clean)}&limit=10&presetPubkey=${enc(presetPubkey)}&nsfwFilter=${enc(nsfwParam)}"
                    json.decodeFromString<SearchPeopleResponseDto>(fetchString(peopleUrl)).hits
                }.getOrDefault(emptyList())
            } else emptyList()

            SearchResponse(videos = videos, people = people, fromSearchEngine = true)
        }
    }

    internal fun mapHitToVideoItem(
        hit: ExternalSearchHitDto,
        blossomFallbackServers: List<String> = emptyList()
    ): VideoItem? {
        val safeVideoUrl = hit.videoUrl?.takeIf { ContentSafety.isAllowedEventMediaUrl(it) && !ContentSafety.isYouTubeUrl(it) }
            ?: return null
        val safeThumb = hit.thumbnail?.takeIf { ContentSafety.isAllowedEventMediaUrl(it) }
        val extracted = ContentSafety.extractBlossomHash(safeVideoUrl)
        val resolvedThumb = ImgproxyUrlBuilder.resolveVideoThumbnailUrl(
            rawThumbnailUrl = safeThumb,
            primaryVideoUrl = safeVideoUrl,
            primaryVideoSha256 = extracted?.first,
            authorPubkey = hit.pubkey,
            blossomFallbackServers = blossomFallbackServers
        )
        val fallbacks = if (extracted != null) {
            val ext = extracted.second?.let { ".$it" } ?: ".mp4"
            blossomFallbackServers.map { "${it.trimEnd('/')}/${extracted.first}$ext" }.filter { it != safeVideoUrl }
        } else emptyList()

        val isHls = hit.mimeType?.contains("mpegurl", true) == true ||
            safeVideoUrl.substringBefore('?').endsWith(".m3u8", true)

        val (w, h) = parseDimensions(hit.dimensions)
        val isShort = hit.kind == NostrKinds.VIDEO_VERTICAL ||
            hit.kind == NostrKinds.VIDEO_VERTICAL_LEGACY ||
            (w != null && h != null && h > w)

        val warning = hit.contentWarning?.takeIf { it.isNotBlank() }
            ?: if (ContentSafety.hasNsfwPlatformAttributes(hit.tags.map { listOf("t", it) })) "NSFW" else null

        val subtitles = hit.textTracks.orEmpty().mapNotNull { t ->
            if (!t.lang.isNullOrBlank() && ContentSafety.isAllowedEventMediaUrl(t.url)) {
                VideoSubtitle(language = t.lang, url = t.url, label = t.lang.uppercase())
            } else null
        }

        return VideoItem(
            id = hit.eventId,
            kind = hit.kind,
            dTag = null,
            pubkey = hit.pubkey,
            title = hit.title.ifBlank { "Untitled video" },
            description = hit.contentPreview,
            thumbnailUrl = resolvedThumb,
            blurhash = null,
            durationSeconds = hit.duration?.toLong() ?: 0L,
            publishedAt = hit.publishedAt ?: hit.createdAt,
            createdAt = hit.createdAt,
            hashtags = hit.tags.map { it.lowercase() }.distinct(),
            variants = listOf(
                VideoVariant(
                    url = safeVideoUrl,
                    sha256 = extracted?.first,
                    mimeType = hit.mimeType,
                    width = w,
                    height = h,
                    qualityLabel = if (isHls) "Auto (HLS)" else (h?.let { "${minOf(w ?: it, it)}p" } ?: "HD"),
                    fallbackUrls = fallbacks,
                    isHls = isHls
                )
            ),
            subtitles = subtitles,
            chapters = Nip71Parser.parseChapters(hit.contentPreview),
            contentWarning = warning,
            isShort = isShort,
            relayUrl = null
        )
    }

    private fun parseDimensions(dim: String?): Pair<Int?, Int?> {
        if (dim.isNullOrBlank()) return null to null
        val parts = dim.lowercase().split("x")
        if (parts.size != 2) return null to null
        return parts[0].trim().toIntOrNull() to parts[1].trim().toIntOrNull()
    }

    private fun fetchString(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build()
        okHttpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("Search API HTTP ${resp.code}")
            return body
        }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    companion object {
        const val DEFAULT_SEARCH_SERVICE_URL = "https://search.nostu.be"
    }
}
