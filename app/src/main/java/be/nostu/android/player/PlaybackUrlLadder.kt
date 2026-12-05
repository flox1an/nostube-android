package be.nostu.android.player

import be.nostu.android.core.nostr.BlossomServerConfig
import be.nostu.android.core.nostr.ContentSafety
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Faithful Kotlin port of nostube's `PlaybackUrlLadder` + `media-url-generator.ts`.
 * Generates prioritized playback URLs for both MP4 and HLS (master, variant, segment):
 *  1. Configured caching/proxy servers (with `?xs=<host>&as=<author>` hints)
 *  2. Original Blossom URL
 *  3. Configured Blossom mirror servers (`/{sha256}[.{ext}]`)
 *  4. Dynamically discovered NIP-94 (kind 1063) URLs
 *  5. Non-Blossom original fallback URLs
 *
 * Thread-safe for concurrent access from Media3 OkHttp loader threads and UI.
 */
class PlaybackUrlLadder(
    initialUrls: List<String>,
    private val blossomServers: List<BlossomServerConfig>,
    private val cachingServers: List<String> = emptyList(),
    private val sha256Hint: String? = null,
    private val authorPubkey: String? = null
) {
    private val urls = CopyOnWriteArrayList<String>()
    private val failed = ConcurrentHashMap.newKeySet<String>()

    init {
        appendUnique(generateLadder(initialUrls, sha256Hint))
    }

    val allUrls: List<String> get() = urls.toList()

    val currentUrl: String?
        get() = urls.firstOrNull { !failed.contains(it) }

    fun markFailed(url: String) {
        failed.add(url)
    }

    fun isFailed(url: String): Boolean = failed.contains(url)

    /** Merges newly discovered NIP-94 (kind 1063) URLs into the live ladder. */
    fun mergeDiscovered(discoveredUrls: List<String>): Boolean {
        val valid = discoveredUrls.filter { ContentSafety.isAllowedEventMediaUrl(it) }
        return appendUnique(valid)
    }

    /**
     * Returns all non-failed candidate URLs for a specific Media3 request URL
     * (works for MP4 files, HLS master playlists, HLS variant playlists, AND `.ts`/`.m4s` segments!).
     */
    fun candidatesFor(requestUrl: String): List<String> {
        val extracted = ContentSafety.extractBlossomHash(requestUrl)
        val own = if (extracted != null) {
            generateLadder(listOf(requestUrl), extracted.first)
        } else {
            listOf(requestUrl)
        }
        val pool = if (urls.contains(requestUrl)) {
            (own + urls.toList()).distinct()
        } else {
            own.distinct()
        }
        return pool.filterNot { failed.contains(it) }
    }

    private fun generateLadder(sourceUrls: List<String>, explicitSha256: String?): List<String> {
        val out = LinkedHashSet<String>()
        for (original in sourceUrls) {
            val allowed = ContentSafety.isAllowedEventMediaUrl(original)
            val extracted = ContentSafety.extractBlossomHash(original)
            val hash = extracted?.first ?: explicitSha256?.takeIf { it.length == 64 && !ContentSafety.isNonBlossomServer(original) }
            val ext = extracted?.second

            // 1. Proxy / Caching servers with xs + as query parameters
            if (hash != null && cachingServers.isNotEmpty()) {
                val origHost = runCatching { URI(original).host }.getOrNull()
                for (cacheSrv in cachingServers) {
                    val base = cacheSrv.trimEnd('/')
                    val cacheHost = runCatching { URI(base).host }.getOrNull()
                    if (origHost != null && origHost == cacheHost) continue
                    val path = if (ext != null) "$base/$hash.$ext" else "$base/$hash"
                    val params = buildList {
                        if (origHost != null && allowed) add("xs=${enc(origHost)}")
                        blossomServers.forEach { srv ->
                            val h = runCatching { URI(srv.url).host }.getOrNull()
                            if (h != null && h != cacheHost && h != origHost) add("xs=${enc(h)}")
                        }
                        if (!authorPubkey.isNullOrBlank()) add("as=${enc(authorPubkey.lowercase())}")
                    }
                    out.add(if (params.isEmpty()) path else "$path?${params.joinToString("&")}")
                }
            }

            // 2. Original Blossom URL
            if (allowed && extracted != null) {
                out.add(original)
            }

            // 3. Blossom Mirror URLs
            if (hash != null) {
                for (srv in blossomServers) {
                    val base = srv.url.trimEnd('/')
                    val mirror = if (ext != null) "$base/$hash.$ext" else "$base/$hash"
                    if (mirror != original) out.add(mirror)
                }
            }

            // 4. Non-Blossom original URL fallback
            if (allowed && extracted == null) {
                out.add(original)
            }
        }
        return out.toList()
    }

    private fun appendUnique(candidates: List<String>): Boolean {
        var added = false
        for (c in candidates) {
            if (!urls.contains(c)) {
                urls.add(c)
                added = true
            }
        }
        return added
    }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")
}
