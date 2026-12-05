package be.nostu.android.core.nostr

import android.content.ContentResolver
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

@Serializable
data class BlossomBlobDescriptor(
    val url: String,
    val sha256: String,
    val size: Long = 0L,
    val type: String? = null,
    val uploaded: Long? = null
)

/**
 * Blossom BUD-01 / BUD-02 media upload & mirror client.
 * Computes SHA-256 hash of local media, builds signed kind 24242 Authorization headers,
 * streams uploads with live progress, and mirrors to secondary Blossom servers.
 */
class BlossomClient(
    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.MINUTES)
        .readTimeout(2, TimeUnit.MINUTES)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Reachability probe for the settings indicator: any HTTP answer from the server root means it is up
     * (Blossom servers often 404 on `/`). Only network failures count as down.
     */
    suspend fun isReachable(serverUrl: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            okHttpClient.newBuilder().callTimeout(5, TimeUnit.SECONDS).build()
                .newCall(Request.Builder().url(serverUrl.trimEnd('/') + "/").head().build())
                .execute().use { true }
        }.getOrDefault(false)
    }

    suspend fun uploadUri(
        contentResolver: ContentResolver,
        uri: Uri,
        mimeType: String,
        serverUrl: String,
        signEvent: suspend (UnsignedNostrEvent) -> NostrEvent?,
        pubkey: String,
        onProgress: (Float) -> Unit = {}
    ): Result<BlossomBlobDescriptor> = withContext(Dispatchers.IO) {
        runCatching {
            // 1. Stream-hash file for content-addressed SHA-256 & byte size
            val (sha256, totalBytes) = computeSha256AndSize(contentResolver, uri)

            // 2. Build & sign BUD-01 kind 24242 upload authorization event
            val expiration = (System.currentTimeMillis() / 1000L) + 600L
            val authUnsigned = UnsignedNostrEvent(
                pubkey = pubkey,
                kind = NostrKinds.BLOSSOM_AUTH,
                tags = listOf(
                    listOf("t", "upload"),
                    listOf("x", sha256),
                    listOf("expiration", expiration.toString())
                ),
                content = "Upload video via NosTube Android"
            )
            val signedAuth = signEvent(authUnsigned)
                ?: error("Signing Blossom upload authorization failed")
            val authHeader = "Nostr " + Base64.encodeToString(
                json.encodeToString(signedAuth).toByteArray(Charsets.UTF_8),
                Base64.NO_WRAP
            )

            // 3. PUT /upload with streaming progress
            val cleanBase = serverUrl.trimEnd('/')
            val body = object : RequestBody() {
                override fun contentType() = mimeType.toMediaTypeOrNull()
                override fun contentLength() = totalBytes
                override fun writeTo(sink: BufferedSink) {
                    val stream = contentResolver.openInputStream(uri)
                        ?: error("Unable to open selected media file")
                    stream.use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var uploaded = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            sink.write(buffer, 0, read)
                            uploaded += read
                            if (totalBytes > 0) {
                                onProgress((uploaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
            }

            val request = Request.Builder()
                .url("$cleanBase/upload")
                .header("Authorization", authHeader)
                .header("Content-Type", mimeType)
                .put(body)
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                val respText = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    error("Blossom upload failed (${response.code}): ${respText.take(200)}")
                }
                val parsed = runCatching { json.decodeFromString<BlossomBlobDescriptor>(respText) }.getOrNull()
                parsed ?: BlossomBlobDescriptor(
                    url = "$cleanBase/$sha256",
                    sha256 = sha256,
                    size = totalBytes,
                    type = mimeType
                )
            }
        }
    }

    private fun computeSha256AndSize(contentResolver: ContentResolver, uri: Uri): Pair<String, Long> {
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        val stream: InputStream = contentResolver.openInputStream(uri)
            ?: error("Unable to read media URI")
        stream.use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
                total += n
            }
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        return hex to total
    }
}
