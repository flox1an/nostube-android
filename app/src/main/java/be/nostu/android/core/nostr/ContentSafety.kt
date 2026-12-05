package be.nostu.android.core.nostr

import kotlinx.serialization.Serializable
import java.net.URI

/** True only in debug builds: lets a local test relay/Blossom server on localhost through the URL guards. */
val allowLocalhostMedia: Boolean = be.nostu.android.BuildConfig.DEBUG

enum class NsfwFilterMode {
    HIDE,
    WARNING,
    SHOW
}

@Serializable
data class NostubePresetContent(
    val defaultRelays: List<String> = emptyList(),
    val defaultBlossomProxy: String? = null,
    val blockedPubkeys: List<String> = emptyList(),
    val nsfwPubkeys: List<String> = emptyList(),
    val blockedEvents: List<String> = emptyList()
)

/**
 * Faithful Kotlin port of nostube's `content-safety.ts`, `nsfw-platform-detection.ts`,
 * `media-url-policy.ts`, `blossom-url.ts`, and `preset.ts`.
 */
object ContentSafety {
    const val PRESET_EVENT_KIND = 30078
    const val PRESET_D_TAG = "nostube-presets"
    const val DEFAULT_PRESET_PUBKEY =
        "7e3decf0396b7b2e35fe26bbf46306f19a3ae34f73726f306f45390c96dd0c94"

    private val NSFW_IDENTIFIER_PREFIXES = listOf("xhamster", "porntubeai", "pmvhaven")
    private val NSFW_CLIENTS = setOf("porntubeai", "pmvhaven")
    private val NSFW_HASHTAGS = setOf("nsfw", "porn", "xxx", "hentai")

    private val NON_BLOSSOM_SERVERS = listOf(
        "video.nostr.build",
        "image.nostr.build",
        "cdn.nostrcheck.me"
    )
    private val BLOSSOM_PATH_WITH_EXT = Regex("""^/([a-f0-9]{64})\.([^.]+)$""", RegexOption.IGNORE_CASE)
    private val BLOSSOM_PATH_BARE = Regex("""^/([a-f0-9]{64})$""", RegexOption.IGNORE_CASE)
    private val YOUTUBE_REGEX = Regex("""(?:youtube\.com/(?:watch\?v=|shorts/|embed/)|youtu\.be/)""", RegexOption.IGNORE_CASE)

    /** Effective NSFW filter: opting into WARNING or SHOW requires explicit 18+ confirmation. */
    fun effectiveNsfwFilter(mode: NsfwFilterMode, ageConfirmed: Boolean): NsfwFilterMode {
        if (mode == NsfwFilterMode.HIDE) return NsfwFilterMode.HIDE
        return if (ageConfirmed) mode else NsfwFilterMode.HIDE
    }

    fun isNsfwTag(tag: String): Boolean =
        tag.trim().lowercase().removePrefix("#") in NSFW_HASHTAGS

    fun hasNsfwPlatformAttributes(tags: List<List<String>>): Boolean =
        tags.any { tag ->
            if (tag.size < 2) return@any false
            val name = tag[0]
            val value = tag[1].trim().lowercase()
            when (name) {
                "d" -> NSFW_IDENTIFIER_PREFIXES.any { value.startsWith(it) }
                "source" -> value == "xhamster"
                "client" -> value in NSFW_CLIENTS
                "t" -> value in NSFW_HASHTAGS
                else -> false
            }
        }

    fun isYouTubeUrl(url: String): Boolean = YOUTUBE_REGEX.containsMatchIn(url)

    fun isNonBlossomServer(url: String): Boolean = runCatching {
        val host = URI(url).host?.lowercase() ?: return false
        NON_BLOSSOM_SERVERS.any { host.contains(it) }
    }.getOrDefault(false)

    /** Extracts (sha256, ext?) from a genuine root-path Blossom URL; ignores re-encoding CDNs. */
    fun extractBlossomHash(url: String): Pair<String, String?>? {
        if (url.startsWith("data:") || isNonBlossomServer(url)) return null
        val path = runCatching { URI(url).path }.getOrNull() ?: return null
        BLOSSOM_PATH_WITH_EXT.matchEntire(path)?.let { m ->
            return m.groupValues[1].lowercase() to m.groupValues[2]
        }
        BLOSSOM_PATH_BARE.matchEntire(path)?.let { m ->
            return m.groupValues[1].lowercase() to null
        }
        return null
    }

    /**
     * Port of `media-url-policy.ts`: rejects untrusted event URLs pointing to loopback,
     * private/link-local/CGNAT IPs, embedded credentials, or non-http(s) schemes.
     */
    fun isAllowedEventMediaUrl(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return false
        if (!uri.userInfo.isNullOrEmpty()) return false
        val host = uri.host?.lowercase()?.trim('[', ']') ?: return false
        if (host.isEmpty()) return false
        // Debug builds may play from a local test Blossom server reached via `adb reverse` (localhost with an explicit
        // port only); loopback IPs and portless localhost stay blocked, and release never takes this path.
        if (allowLocalhostMedia && host == "localhost" && uri.port > 0) return true
        if (host == "localhost" || host.endsWith(".localhost")) return false

        // IPv4 private / loopback / CGNAT / multicast checks
        val ipv4 = parseIpv4(host)
        if (ipv4 != null) return !isBlockedIpv4(ipv4)

        // IPv6 loopback / ULA / link-local / unspecified
        if (host.contains(':')) {
            if (host == "::1" || host == "::") return false
            if (host.startsWith("fc") || host.startsWith("fd") || host.startsWith("fe8") ||
                host.startsWith("fe9") || host.startsWith("fea") || host.startsWith("feb")
            ) return false
            if (host.startsWith("::ffff:")) {
                val mapped = parseIpv4(host.removePrefix("::ffff:"))
                if (mapped == null || isBlockedIpv4(mapped)) return false
            }
        }
        return true
    }

    private fun parseIpv4(host: String): IntArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val octets = IntArray(4)
        for (i in 0..3) {
            val v = parts[i].toIntOrNull() ?: return null
            if (v !in 0..255) return null
            octets[i] = v
        }
        return octets
    }

    private fun isBlockedIpv4(o: IntArray): Boolean {
        val (a, b) = o[0] to o[1]
        if (a == 127 || a == 10 || a == 0) return true
        if (a == 172 && b in 16..31) return true
        if (a == 192 && b == 168) return true
        if (a == 169 && b == 254) return true
        if (a == 100 && b in 64..127) return true
        if (a >= 224) return true
        return false
    }
}
