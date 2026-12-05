package be.nostu.android.core.nostr

import android.icu.text.DisplayContext
import android.icu.text.RelativeDateTimeFormatter
import android.icu.util.ULocale

/**
 * Faithful Kotlin NIP-71 Video Event parser ported from nostube's `packages/core/src/video-event.ts`.
 * Parses kind 34235 (landscape), 34236 (portrait/shorts), and legacy kind 21/22 events,
 * extracting imeta variants, Blossom failover ladders, thumbnails, chapters, and WebVTT subtitles.
 */
object Nip71Parser {
    private val URL_REGEX = Regex("""https?://[^\s)]+""")
    private val CHAPTER_REGEX = Regex("""(?m)^\s*(?:(\d{1,2}):)?(\d{1,2}):(\d{2})\s*[-–—|]?\s*(.+)$""")

    fun parseVideoEvent(
        event: NostrEvent,
        relayUrl: String? = null,
        blossomFallbackServers: List<String> = emptyList(),
        nsfwPubkeys: Set<String> = emptySet()
    ): VideoItem? {
        if (event.kind !in setOf(
                NostrKinds.VIDEO_HORIZONTAL,
                NostrKinds.VIDEO_VERTICAL,
                NostrKinds.VIDEO_HORIZONTAL_LEGACY,
                NostrKinds.VIDEO_VERTICAL_LEGACY
            )
        ) return null

        val rawVariants = mutableListOf<VideoVariant>()
        var thumbnailUrl: String? = event.firstTagValue("thumb") ?: event.firstTagValue("image")
        var blurhash: String? = null
        var durationSeconds = event.firstTagValue("duration")?.toDoubleOrNull()?.toLong() ?: 0L

        // 1. Parse structured `imeta` tags (NIP-71 / NIP-92)
        for (tag in event.tags) {
            if (tag.firstOrNull() != "imeta") continue
            val fields = mutableMapOf<String, MutableList<String>>()
            for (i in 1 until tag.size) {
                val entry = tag[i]
                val sepIdx = entry.indexOf(' ')
                if (sepIdx > 0) {
                    val key = entry.substring(0, sepIdx).trim()
                    val value = entry.substring(sepIdx + 1).trim()
                    if (value.isNotEmpty()) {
                        fields.getOrPut(key) { mutableListOf() }.add(value)
                    }
                }
            }
            val url = fields["url"]?.firstOrNull() ?: continue
            if (!isSafeHttpUrl(url) || ContentSafety.isYouTubeUrl(url)) continue
            val mime = fields["m"]?.firstOrNull()
            val extractedBlossom = ContentSafety.extractBlossomHash(url)
            val sha256 = fields["x"]?.firstOrNull() ?: extractedBlossom?.first
            val size = fields["size"]?.firstOrNull()?.toLongOrNull()
            val bitrate = fields["bitrate"]?.firstOrNull()?.toLongOrNull()
            val dim = fields["dim"]?.firstOrNull()
            val (width, height) = parseDimensions(dim)
            if (durationSeconds == 0L) {
                durationSeconds = fields["duration"]?.firstOrNull()?.toDoubleOrNull()?.toLong() ?: 0L
            }
            if (thumbnailUrl == null) {
                thumbnailUrl = fields["image"]?.firstOrNull()?.takeIf { isSafeHttpUrl(it) }
            }
            if (blurhash == null) {
                blurhash = fields["blurhash"]?.firstOrNull()
            }

            // Skip image-only or audio-only imeta entries for primary video variants
            if (mime != null && (mime.startsWith("image/") || mime.startsWith("audio/"))) continue

            val fallbacks = buildList {
                fields["fallback"]?.filter { isSafeHttpUrl(it) && !ContentSafety.isYouTubeUrl(it) }?.let { addAll(it) }
                // Build Blossom failover ladder from verified SHA-256 hash (skipping non-Blossom re-encoding CDNs)
                if (sha256 != null && sha256.length == 64 && !ContentSafety.isNonBlossomServer(url)) {
                    val ext = extractedBlossom?.second?.let { ".$it" } ?: extensionForMime(mime)
                    blossomFallbackServers.forEach { server ->
                        val cleanServer = server.trimEnd('/')
                        val candidate = "$cleanServer/$sha256$ext"
                        if (candidate != url) add(candidate)
                    }
                }
            }.distinct()

            val isHls = mime?.contains("mpegurl", ignoreCase = true) == true ||
                url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)

            val qualityLabel = deriveQualityLabel(width, height, isHls)

            rawVariants.add(
                VideoVariant(
                    url = url,
                    sha256 = sha256,
                    mimeType = mime,
                    width = width,
                    height = height,
                    sizeBytes = size,
                    bitrate = bitrate,
                    qualityLabel = qualityLabel,
                    fallbackUrls = fallbacks,
                    isHls = isHls
                )
            )
        }

        // 2. Fallback to direct `url` tag if no imeta tags present
        if (rawVariants.isEmpty()) {
            val directUrl = event.firstTagValue("url")?.takeIf { isSafeHttpUrl(it) }
            if (directUrl != null) {
                val mime = event.firstTagValue("m")
                val sha256 = event.firstTagValue("x")
                val isHls = directUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true)
                rawVariants.add(
                    VideoVariant(
                        url = directUrl,
                        sha256 = sha256,
                        mimeType = mime,
                        qualityLabel = if (isHls) "Auto (HLS)" else "Direct",
                        fallbackUrls = event.allTagValues("fallback").filter { isSafeHttpUrl(it) },
                        isHls = isHls
                    )
                )
            }
        }

        if (rawVariants.isEmpty()) return null

        // Prefer HLS first, then highest resolution descending
        val sortedVariants = rawVariants.sortedWith(
            compareByDescending<VideoVariant> { it.isHls }
                .thenByDescending { it.height ?: 0 }
                .thenByDescending { it.bitrate ?: 0L }
        )

        val title = event.firstTagValue("title")?.trim()?.takeIf { it.isNotEmpty() }
            ?: event.firstTagValue("alt")?.trim()?.takeIf { it.isNotEmpty() }
            ?: deriveTitleFromContent(event.content)

        val description = event.firstTagValue("summary")?.takeIf { it.isNotBlank() }
            ?: event.content

        val publishedAt = event.firstTagValue("published_at")?.toLongOrNull() ?: event.createdAt
        val hashtags = event.allTagValues("t").map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
        val explicitWarning = event.tags.firstOrNull { it.firstOrNull() == "content-warning" }?.let {
            it.getOrNull(1)?.takeIf { reason -> reason.isNotBlank() } ?: "Sensitive content"
        }
        val contentWarning = explicitWarning ?: when {
            event.pubkey in nsfwPubkeys -> "NSFW author"
            ContentSafety.hasNsfwPlatformAttributes(event.tags) -> "NSFW content"
            else -> null
        }

        val subtitles = event.tags
            .filter { it.firstOrNull() == "text-track" && it.size >= 3 }
            .mapNotNull { tag ->
                val url = tag[1].takeIf { isSafeHttpUrl(it) } ?: return@mapNotNull null
                val lang = tag.getOrNull(2)?.ifBlank { "en" } ?: "en"
                VideoSubtitle(language = lang, url = url, label = lang.uppercase())
            }

        val chapters = parseChapters(description)

        val firstDim = sortedVariants.firstOrNull { it.width != null && it.height != null }
        val isShort = event.kind == NostrKinds.VIDEO_VERTICAL ||
            event.kind == NostrKinds.VIDEO_VERTICAL_LEGACY ||
            (firstDim != null && (firstDim.height ?: 0) > (firstDim.width ?: 0))

        val primaryVariant = sortedVariants.firstOrNull { !it.isHls } ?: sortedVariants.firstOrNull()
        val resolvedThumbnailUrl = ImgproxyUrlBuilder.resolveVideoThumbnailUrl(
            rawThumbnailUrl = thumbnailUrl,
            primaryVideoUrl = primaryVariant?.url,
            primaryVideoSha256 = primaryVariant?.sha256,
            authorPubkey = event.pubkey,
            blossomFallbackServers = blossomFallbackServers
        )

        return VideoItem(
            id = event.id,
            kind = event.kind,
            dTag = event.dTag,
            pubkey = event.pubkey,
            title = title,
            description = description,
            thumbnailUrl = resolvedThumbnailUrl,
            blurhash = blurhash,
            durationSeconds = durationSeconds,
            publishedAt = publishedAt,
            createdAt = event.createdAt,
            hashtags = hashtags,
            variants = sortedVariants,
            subtitles = subtitles,
            chapters = chapters,
            contentWarning = contentWarning,
            isShort = isShort,
            relayUrl = relayUrl
        )
    }

    fun parseChapters(description: String): List<VideoChapter> {
        if (description.isBlank()) return emptyList()
        return CHAPTER_REGEX.findAll(description).mapNotNull { match ->
            val hours = match.groupValues[1].toLongOrNull() ?: 0L
            val minutes = match.groupValues[2].toLongOrNull() ?: return@mapNotNull null
            val seconds = match.groupValues[3].toLongOrNull() ?: return@mapNotNull null
            val title = match.groupValues[4].trim()
            if (title.isEmpty()) return@mapNotNull null
            VideoChapter(title = title, startSeconds = hours * 3600 + minutes * 60 + seconds)
        }.sortedBy { it.startSeconds }.distinctBy { it.startSeconds }.toList()
    }

    private fun deriveTitleFromContent(content: String): String {
        val cleaned = content.replace(URL_REGEX, " ").replace(Regex("\\s+"), " ").trim()
        return cleaned.take(90).ifBlank { "Untitled video" }
    }

    private fun parseDimensions(dim: String?): Pair<Int?, Int?> {
        if (dim.isNullOrBlank()) return null to null
        val parts = dim.lowercase().split("x")
        if (parts.size != 2) return null to null
        return parts[0].trim().toIntOrNull() to parts[1].trim().toIntOrNull()
    }

    private fun deriveQualityLabel(width: Int?, height: Int?, isHls: Boolean): String {
        if (isHls && height == null) return "Auto (HLS)"
        val shortSide = if (width != null && height != null) minOf(width, height) else height
        return when {
            shortSide == null -> if (isHls) "Auto (HLS)" else "HD"
            shortSide >= 2160 -> "4K"
            shortSide >= 1440 -> "1440p"
            shortSide >= 1080 -> "1080p"
            shortSide >= 720 -> "720p"
            shortSide >= 480 -> "480p"
            else -> "${shortSide}p"
        }
    }

    private fun extensionForMime(mime: String?): String = when (mime?.lowercase()?.substringBefore(';')) {
        "video/mp4" -> ".mp4"
        "video/webm" -> ".webm"
        "video/quicktime" -> ".mov"
        "application/vnd.apple.mpegurl", "application/x-mpegurl" -> ".m3u8"
        else -> ".mp4"
    }

    private fun isSafeHttpUrl(url: String): Boolean =
        ContentSafety.isAllowedEventMediaUrl(url)

    fun formatDuration(seconds: Long): String {
        if (seconds <= 0L) return "0:00"
        val hrs = seconds / 3600
        val mins = (seconds % 3600) / 60
        val secs = seconds % 60
        return if (hrs > 0) {
            "%d:%02d:%02d".format(hrs, mins, secs)
        } else {
            "%d:%02d".format(mins, secs)
        }
    }

    /** Localized "3h ago" style text; ICU supplies every language, so no string resources are needed. */
    fun formatRelativeTime(epochSeconds: Long, nowSeconds: Long = System.currentTimeMillis() / 1000L): String {
        val diff = (nowSeconds - epochSeconds).coerceAtLeast(0L)
        val fmt = RelativeDateTimeFormatter.getInstance(ULocale.getDefault(), null, RelativeDateTimeFormatter.Style.SHORT, DisplayContext.CAPITALIZATION_NONE)
        val past = RelativeDateTimeFormatter.Direction.LAST
        return when {
            diff < 60 -> fmt.format(RelativeDateTimeFormatter.Direction.PLAIN, RelativeDateTimeFormatter.AbsoluteUnit.NOW)
            diff < 3600 -> fmt.format((diff / 60).toDouble(), past, RelativeDateTimeFormatter.RelativeUnit.MINUTES)
            diff < 86400 -> fmt.format((diff / 3600).toDouble(), past, RelativeDateTimeFormatter.RelativeUnit.HOURS)
            diff < 86400 * 30 -> fmt.format((diff / 86400).toDouble(), past, RelativeDateTimeFormatter.RelativeUnit.DAYS)
            diff < 86400 * 365 -> fmt.format((diff / (86400 * 30)).toDouble(), past, RelativeDateTimeFormatter.RelativeUnit.MONTHS)
            else -> fmt.format((diff / (86400 * 365)).toDouble(), past, RelativeDateTimeFormatter.RelativeUnit.YEARS)
        }
    }

    fun formatSats(sats: Long): String = when {
        sats >= 1_000_000 -> "%.1fM sats".format(sats / 1_000_000.0)
        sats >= 1_000 -> "%.1fk sats".format(sats / 1_000.0)
        else -> "$sats sats"
    }
}
