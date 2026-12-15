package be.nostu.android.clip

import android.content.ContentResolver
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import be.nostu.android.core.nostr.BlossomClient
import be.nostu.android.core.nostr.Mp4Sanitizer
import be.nostu.android.core.nostr.NostrKinds
import be.nostu.android.core.nostr.RelayPublishResult
import be.nostu.android.core.nostr.SignerManager
import be.nostu.android.core.nostr.UnsignedNostrEvent
import be.nostu.android.core.nostr.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class PublishFields(
    val title: String = "",
    val description: String = "",
    val tags: List<String> = emptyList(),
    /** null = no warning; empty = warning without reason. */
    val contentWarning: String? = null,
    val expiresIn: Long = 0L,
)

data class UploadedVideo(
    val url: String,
    val sha256: String,
    val size: Long,
    val type: String,
    val image: String? = null,
    val fallbacks: List<String> = emptyList(),
    val blurhash: String? = null,
    /** The servers that accepted the video blob, so it can be deleted again later. */
    val servers: List<String> = emptyList(),
    val imageSha256: String? = null,
    val imageServer: String? = null,
)

data class PublishedInfo(
    val video: VideoItem,
    val relays: Int,
    val failures: List<RelayPublishResult> = emptyList()
)

/** What must survive closing and reopening the publish sheet for one exported film. */
class ClipPublishState {
    var identifier by mutableStateOf(UUID.randomUUID().toString())
    var fields by mutableStateOf<PublishFields?>(null)
    var targets by mutableStateOf<List<String>?>(null)
    /** The uploaded blob and the destination it went to, so a retry after a failed signature reuses it. */
    var upload by mutableStateOf<Pair<String, UploadedVideo>?>(null)
    var published by mutableStateOf<PublishedInfo?>(null)

    fun onNewResult() {
        identifier = UUID.randomUUID().toString()
        upload = null
        published = null
    }

    fun reset() {
        onNewResult()
        fields = null
        targets = null
    }
}

class UploadFailure(val server: String, val phase: String, val code: String, val status: Int? = null, val detail: String? = null) : Exception(code)

object ClipEvent {
    private const val SHORT_KIND = NostrKinds.VIDEO_VERTICAL
    private const val VIDEO_KIND = NostrKinds.VIDEO_HORIZONTAL

    fun parseTags(value: String): List<String> =
        value.split(Regex("[,\\s]+")).map { it.trimStart('#').lowercase() }.filter { it.isNotEmpty() }.distinct()

    /** Port of Clip's buildVideoEvent (src/nostr/index.js). */
    fun build(
        pubkey: String,
        identifier: String,
        fields: PublishFields,
        video: UploadedVideo,
        width: Int,
        height: Int,
        durationSeconds: Double,
        timestamp: Long = System.currentTimeMillis() / 1000L,
    ): UnsignedNostrEvent {
        val title = fields.title.trim()
        val description = fields.description.trim()
        val imeta = buildList {
            add("imeta")
            add("url ${video.url}")
            add("m ${video.type}")
            add("x ${video.sha256}")
            add("size ${video.size}")
            add("dim ${width}x$height")
            add("duration ${durationSeconds.toLong()}")
            video.image?.let { add("image $it") }
            video.blurhash?.let { add("blurhash $it") }
            video.fallbacks.forEach { add("fallback $it") }
        }
        val tags = buildList<List<String>> {
            add(listOf("d", identifier))
            add(listOf("title", title))
            add(listOf("alt", description.ifEmpty { title }))
            add(listOf("published_at", timestamp.toString()))
            add(listOf("duration", Math.round(durationSeconds).toString()))
            add(imeta)
            fields.tags.forEach { add(listOf("t", it)) }
            fields.contentWarning?.trim()?.let { add(if (it.isNotEmpty()) listOf("content-warning", it) else listOf("content-warning")) }
            if (fields.expiresIn > 0) add(listOf("expiration", (timestamp + fields.expiresIn).toString()))
            add(listOf("client", "clip"))
        }
        return UnsignedNostrEvent(pubkey = pubkey, createdAt = timestamp, kind = if (height > width) SHORT_KIND else VIDEO_KIND, tags = tags, content = description)
    }
}

object ClipUploader {
    /**
     * Uploads the film to every selected Blossom server in parallel (the first to succeed is the primary URL, the
     * rest become fallbacks), then the thumbnail to the primary server. Failed servers are reported, not fatal.
     */
    suspend fun upload(
        contentResolver: ContentResolver,
        blossom: BlossomClient,
        signer: SignerManager,
        pubkey: String,
        file: File,
        thumbnail: File?,
        blurhash: String?,
        servers: List<String>,
        onProgress: (phase: String, fraction: Float) -> Unit,
        onFailure: (UploadFailure) -> Unit,
    ): UploadedVideo = coroutineScope {
        val clean = withContext(Dispatchers.IO) { sanitizedCopy(file) }
        try {
            val sent = HashMap<String, Float>()
            val sign: suspend (UnsignedNostrEvent) -> be.nostu.android.core.nostr.NostrEvent? = { signer.signEvent(it) }
            val results = servers.map { server ->
                async {
                    blossom.uploadUri(contentResolver, Uri.fromFile(clean), "video/mp4", server, sign, pubkey) { p ->
                        synchronized(sent) {
                            sent[server] = p
                            onProgress("video", sent.values.sum() / servers.size)
                        }
                    }.onFailure { onFailure(failure(server, "video", it)) }.getOrNull()?.let { server to it }
                }
            }.awaitAll().filterNotNull()
            if (results.isEmpty()) throw UploadFailure(servers.firstOrNull().orEmpty(), "video", "uploadFailed")
            val (primaryServer, primary) = results.first()
            var image: String? = null
            var imageSha256: String? = null
            var imageServer: String? = null
            if (thumbnail != null) {
                blossom.uploadUri(contentResolver, Uri.fromFile(thumbnail), "image/jpeg", primaryServer, sign, pubkey) { onProgress("thumbnail", it) }
                    .onSuccess {
                        image = it.url
                        imageSha256 = it.sha256
                        imageServer = primaryServer
                    }
                    .onFailure { onFailure(failure(primaryServer, "thumbnail", it)) }
            }
            UploadedVideo(
                url = primary.url, sha256 = primary.sha256, size = if (primary.size > 0) primary.size else clean.length(), type = "video/mp4",
                image = image, fallbacks = results.drop(1).map { it.second.url }.distinct().filter { it != primary.url },
                blurhash = blurhash,
                servers = results.map { it.first },
                imageSha256 = imageSha256,
                imageServer = imageServer,
            )
        } finally {
            clean.delete()
        }
    }

    /**
     * The film without metadata, in a sibling temp file. Throws instead of falling back to the
     * original: a film that cannot be cleaned is never uploaded.
     * ponytail: whole file in memory (about 2x its size); stream the box walk if films grow past a few hundred MB.
     */
    private fun sanitizedCopy(file: File): File {
        val clean = Mp4Sanitizer.sanitize(file.readBytes())
            ?: throw UploadFailure("", "video", "sanitizeFailed")
        return File(file.parentFile, "${file.nameWithoutExtension}.clean.mp4").apply { writeBytes(clean) }
    }

    private fun failure(server: String, phase: String, error: Throwable): UploadFailure {
        val message = error.message.orEmpty()
        val status = Regex("\\((\\d{3})\\)").find(message)?.groupValues?.get(1)?.toIntOrNull()
        val code = when {
            status != null -> "uploadHttp"
            message.contains("Signing", ignoreCase = true) -> "approvalFailed"
            else -> "uploadNetwork"
        }
        return UploadFailure(server, phase, code, status, message.substringAfter("): ", "").take(80).ifEmpty { null })
    }
}
