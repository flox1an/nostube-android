package be.nostu.android.core.nostr

import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchClientTest {
    private val hash = "7".repeat(64)
    private val searchBase = "https://search.test"

    private fun hit(
        videoUrl: String? = "https://cdn.example.com/video.mp4",
        thumbnail: String? = "https://cdn.example.com/thumb.jpg",
        title: String = "Title",
        kind: Int = NostrKinds.VIDEO_HORIZONTAL,
        contentPreview: String = "Preview",
        tags: List<String> = emptyList(),
        dimensions: String? = null,
        mimeType: String? = null,
        duration: Double? = 20.0,
        textTracks: List<SearchTextTrackDto>? = null,
        contentWarning: String? = null,
        publishedAt: Long? = null,
        createdAt: Long = 1_700_000_000L,
    ) = ExternalSearchHitDto(
        eventId = "e".repeat(64),
        title = title,
        contentPreview = contentPreview,
        pubkey = "p".repeat(64),
        kind = kind,
        createdAt = createdAt,
        publishedAt = publishedAt,
        duration = duration,
        thumbnail = thumbnail,
        videoUrl = videoUrl,
        tags = tags,
        mimeType = mimeType,
        dimensions = dimensions,
        textTracks = textTracks,
        contentWarning = contentWarning,
    )

    private fun response(request: Request, code: Int, body: String = "{}"): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 200) "OK" else "Error")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    private fun searchClient(routes: (Request) -> Response?): Pair<SearchClient, MutableList<String>> {
        val urls = mutableListOf<String>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            urls.add(request.url.toString())
            routes(request) ?: response(request, 404)
        }.build()
        return SearchClient(searchBase, http) to urls
    }

    @Test
    fun `rejects disallowed and youtube video urls`() {
        val client = SearchClient()
        assertNull(client.mapHitToVideoItem(hit(videoUrl = null)))
        assertNull(client.mapHitToVideoItem(hit(videoUrl = "http://127.0.0.1/video.mp4")))
        assertNull(client.mapHitToVideoItem(hit(videoUrl = "https://youtube.com/watch?v=abc")))
        assertNull(client.mapHitToVideoItem(hit(videoUrl = "https://youtu.be/abc")))
    }

    @Test
    fun `maps plain remote hits with defaults and sanitized metadata`() {
        val mapped = SearchClient().mapHitToVideoItem(
            hit(
                title = "  ",
                contentPreview = "00:00 Intro\n01:30 Demo",
                thumbnail = "http://127.0.0.1/thumb.jpg",
                tags = listOf("Nostr", "nostr", "Android"),
                dimensions = "1920x1080",
                duration = null,
                textTracks = listOf(
                    SearchTextTrackDto("https://cdn.example.com/en.vtt", "en"),
                    SearchTextTrackDto("https://cdn.example.com/no-lang.vtt", null),
                    SearchTextTrackDto("http://127.0.0.1/bad.vtt", "en"),
                ),
                contentWarning = "flashing",
            ),
        ) ?: error("expected mapped video")

        assertEquals("Untitled video", mapped.title)
        assertEquals("00:00 Intro\n01:30 Demo", mapped.description)
        assertNull(mapped.thumbnailUrl)
        assertEquals(0L, mapped.durationSeconds)
        assertEquals(1_700_000_000L, mapped.publishedAt)
        assertEquals(listOf("nostr", "android"), mapped.hashtags)
        assertEquals("1080p", mapped.variants.single().qualityLabel)
        assertFalse(mapped.isShort)
        assertEquals("flashing", mapped.contentWarning)
        assertEquals(listOf("en"), mapped.subtitles.map { it.language })
        assertEquals(2, mapped.chapters.size)
        assertTrue(mapped.chapters.any { it.title == "Demo" })
    }

    @Test
    fun `maps vertical hls blossom hits with mirrors and fallback content warning`() {
        val mapped = SearchClient().mapHitToVideoItem(
            hit(
                videoUrl = "https://blossom.primal.net/$hash.mp4",
                thumbnail = "https://blossom.primal.net/$hash.jpg",
                kind = NostrKinds.VIDEO_VERTICAL_LEGACY,
                dimensions = "1080X1920",
                tags = listOf("NSFW"),
            ),
            blossomFallbackServers = listOf("https://cdn.satellite.earth"),
        ) ?: error("expected mapped video")

        assertTrue(mapped.isShort)
        val variant = mapped.variants.single()
        assertEquals(hash, variant.sha256)
        assertEquals("1080p", variant.qualityLabel)
        assertEquals(listOf("https://cdn.satellite.earth/$hash.mp4"), variant.fallbackUrls)
        assertEquals("NSFW", mapped.contentWarning)
        assertTrue(mapped.thumbnailUrl!!.startsWith("https://imgproxy.nostu.be/v1/preset/feed-preview-v1/$hash.jpg?"))

        val hls = SearchClient().mapHitToVideoItem(
            hit(
                videoUrl = "https://cdn.example.com/master.m3u8?token=1",
                mimeType = "application/x-mpegURL",
                dimensions = "720x1280",
            ),
        )!!
        assertTrue(hls.variants.single().isHls)
        assertEquals("Auto (HLS)", hls.variants.single().qualityLabel)
        assertTrue(hls.isShort)
    }

    @Test
    fun `maps dimensions and hls from url suffix even without mime type`() {
        val mapped = SearchClient().mapHitToVideoItem(
            hit(
                videoUrl = "https://cdn.example.com/master.M3U8?token=1",
                dimensions = "1280x720",
                createdAt = 123L,
                publishedAt = null,
            ),
        )!!

        assertEquals("Auto (HLS)", mapped.variants.single().qualityLabel)
        assertTrue(mapped.variants.single().isHls)
        assertFalse(mapped.isShort)
        assertEquals(123L, mapped.publishedAt)

        val invalidDimensions = SearchClient().mapHitToVideoItem(hit(dimensions = "not-dimensions"))!!
        assertEquals("HD", invalidDimensions.variants.single().qualityLabel)
    }

    @Test
    fun `searchVideosAndPeople queries search and people endpoints`() = runBlocking {
        val searchBody = """
            {"hits":[{"event_id":"${"e".repeat(64)}","title":"Result","pubkey":"${"p".repeat(64)}","videoUrl":"https://cdn.example.com/v.mp4","thumbnail":"https://cdn.example.com/t.jpg"}]}
        """.trimIndent()
        val peopleBody = """{"hits":[{"pubkey":"${"q".repeat(64)}","name":"Alice"}]}"""
        val (client, urls) = searchClient { request ->
            when (request.url.encodedPath) {
                "/api/search" -> response(request, 200, searchBody)
                "/api/people" -> response(request, 200, peopleBody)
                else -> null
            }
        }

        val result = client.searchVideosAndPeople(
            query = "  nostr video ",
            presetPubkey = "preset",
            nsfwFilter = NsfwFilterMode.WARNING,
            blossomFallbackServers = listOf("https://cdn.satellite.earth"),
        )

        assertTrue(result.isSuccess)
        val response = result.getOrThrow()
        assertTrue(response.fromSearchEngine)
        assertEquals(1, response.videos.size)
        assertEquals("Result", response.videos.single().title)
        assertEquals(1, response.people.size)
        assertEquals("Alice", response.people.single().name)
        assertEquals(2, urls.size)
        assertTrue(urls[0].startsWith("$searchBase/api/search?q=nostr+video&limit=50&presetPubkey=preset&nsfwFilter=warning"))
        assertTrue(urls[1].startsWith("$searchBase/api/people?q=nostr+video&limit=10&presetPubkey=preset&nsfwFilter=warning"))
    }

    @Test
    fun `tag searches skip the people endpoint`() = runBlocking {
        val searchBody = """{"hits":[{"event_id":"${"e".repeat(64)}","title":"Tagged","pubkey":"${"p".repeat(64)}","videoUrl":"https://cdn.example.com/v.mp4"}]}"""
        val (client, urls) = searchClient { request ->
            if (request.url.encodedPath == "/api/tags") response(request, 200, searchBody) else null
        }

        val response = client.searchVideosAndPeople(
            query = "  #Nostr ",
            nsfwFilter = NsfwFilterMode.SHOW,
        ).getOrThrow()

        assertEquals(listOf("/api/tags"), urls.map { it.substringAfter(searchBase).substringBefore('?') })
        assertTrue(urls.single().contains("t=nostr&limit=60"))
        assertTrue(urls.single().contains("nsfwFilter=show"))
        assertEquals(1, response.videos.size)
        assertTrue(response.people.isEmpty())
    }

    @Test
    fun `people endpoint failure does not discard video search results`() = runBlocking {
        val searchBody = """{"hits":[{"event_id":"${"e".repeat(64)}","title":"Result","pubkey":"${"p".repeat(64)}","videoUrl":"https://cdn.example.com/v.mp4"}]}"""
        val (client, _) = searchClient { request ->
            if (request.url.encodedPath == "/api/search") response(request, 200, searchBody) else response(request, 500)
        }

        val result = client.searchVideosAndPeople("nostr").getOrThrow()
        assertEquals(1, result.videos.size)
        assertTrue(result.people.isEmpty())
    }

    @Test
    fun `search endpoint errors and malformed response fail the result`() = runBlocking {
        val (failing, _) = searchClient { request -> response(request, 500) }
        assertTrue(failing.searchVideosAndPeople("nostr").isFailure)

        val (malformed, _) = searchClient { request -> response(request, 200, "not json") }
        assertTrue(malformed.searchVideosAndPeople("nostr").isFailure)
    }
}
