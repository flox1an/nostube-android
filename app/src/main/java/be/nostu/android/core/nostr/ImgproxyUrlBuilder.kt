package be.nostu.android.core.nostr

import java.net.URI
import java.net.URLEncoder

/**
 * Faithful Kotlin port of nostube's `packages/core/src/preset-thumbnail-url.ts`
 * and `imgproxy-config.ts` (`https://imgproxy.nostu.be`).
 *
 * Supports:
 * - Fast resized WebP thumbnails for Blossom images (`feed-preview-v1`, `profile-avatar-v1`)
 * - Server-side video-frame thumbnail extraction when a video event has no thumbnail (passing `.mp4` / `.webm` hash!)
 * - Automatic Blossom mirror discovery via `xs` (up to 4 server hints) and `as` (author pubkey kind-10063 lookup)
 */
object ImgproxyUrlBuilder {
    const val DEFAULT_IMGPROXY_BASE_URL = "https://imgproxy.nostu.be"
    private const val MAX_SERVER_HINTS = 4

    enum class Preset(val pathSegment: String) {
        FEED_PREVIEW("feed-preview-v1"),
        PROFILE_AVATAR("profile-avatar-v1"),
        EMBED_CARD("embed-card-v1")
    }

    fun presetThumbnailUrl(
        preset: Preset,
        sha256: String,
        extension: String? = null,
        serverHints: List<String> = emptyList(),
        authorPubkey: String? = null,
        baseUrl: String = DEFAULT_IMGPROXY_BASE_URL
    ): String {
        val cleanBase = baseUrl.trim().trimEnd('/').ifBlank { DEFAULT_IMGPROXY_BASE_URL }
        val filename = if (!extension.isNullOrBlank()) "$sha256.$extension" else sha256
        val params = buildList {
            serverHints
                .mapNotNull { normalizeHostHint(it) }
                .distinct()
                .take(MAX_SERVER_HINTS)
                .forEach { hint -> add("xs=${enc(hint)}") }
            if (!authorPubkey.isNullOrBlank()) {
                add("as=${enc(authorPubkey.lowercase())}")
            }
        }
        val base = "$cleanBase/v1/preset/${preset.pathSegment}/$filename"
        return if (params.isEmpty()) base else "$base?${params.joinToString("&")}"
    }

    /**
     * Resolves the best fast thumbnail URL for a video:
     * 1. If explicit thumbnail is a Blossom URL → `imgproxy.nostu.be/v1/preset/feed-preview-v1/<hash>.<ext>?xs=...&as=...`
     * 2. If explicit thumbnail is a normal non-Blossom URL → keep as-is
     * 3. If no thumbnail exists, extract a frame from the video's Blossom hash (`<videoSha256>.mp4`)!
     */
    fun resolveVideoThumbnailUrl(
        rawThumbnailUrl: String?,
        primaryVideoUrl: String?,
        primaryVideoSha256: String?,
        authorPubkey: String,
        blossomFallbackServers: List<String> = emptyList()
    ): String? {
        if (!rawThumbnailUrl.isNullOrBlank()) {
            if (isLocalTestUrl(rawThumbnailUrl)) return rawThumbnailUrl
            val extractedThumb = ContentSafety.extractBlossomHash(rawThumbnailUrl)
            if (extractedThumb != null) {
                val hints = listOfNotNull(rawThumbnailUrl) + blossomFallbackServers
                return presetThumbnailUrl(
                    preset = Preset.FEED_PREVIEW,
                    sha256 = extractedThumb.first,
                    extension = extractedThumb.second,
                    serverHints = hints,
                    authorPubkey = authorPubkey
                )
            }
            return rawThumbnailUrl
        }

        // No thumbnail in event → generate video-frame thumbnail via imgproxy.nostu.be!
        val extractedVideo = primaryVideoUrl?.let { ContentSafety.extractBlossomHash(it) }
        val videoHash = extractedVideo?.first ?: primaryVideoSha256?.takeIf { it.length == 64 }
        if (videoHash != null) {
            val ext = extractedVideo?.second?.takeUnless { it.equals("m3u8", ignoreCase = true) } ?: "mp4"
            val hints = listOfNotNull(primaryVideoUrl) + blossomFallbackServers
            return presetThumbnailUrl(
                preset = Preset.FEED_PREVIEW,
                sha256 = videoHash,
                extension = ext,
                serverHints = hints,
                authorPubkey = authorPubkey
            )
        }
        return null
    }

    /** Routes Blossom profile avatars through `profile-avatar-v1` (160x160 WebP). */
    fun resolveAvatarUrl(rawAvatarUrl: String?, pubkey: String? = null): String? {
        if (rawAvatarUrl.isNullOrBlank()) return null
        if (isLocalTestUrl(rawAvatarUrl)) return rawAvatarUrl
        val extracted = ContentSafety.extractBlossomHash(rawAvatarUrl) ?: return rawAvatarUrl
        return presetThumbnailUrl(
            preset = Preset.PROFILE_AVATAR,
            sha256 = extracted.first,
            extension = extracted.second,
            serverHints = listOf(rawAvatarUrl),
            authorPubkey = pubkey
        )
    }

    /** A local test Blossom server (debug + adb reverse) is unreachable for the public imgproxy: load it directly. */
    private fun isLocalTestUrl(url: String): Boolean =
        allowLocalhostMedia && runCatching { java.net.URI(url).host }.getOrNull() == "localhost"

    private fun normalizeHostHint(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        return runCatching {
            val host = if (trimmed.contains("://")) URI(trimmed).host else trimmed.substringBefore('/')
            host?.lowercase()?.takeIf { it.isNotBlank() && it != "localhost" }
        }.getOrNull()
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}
