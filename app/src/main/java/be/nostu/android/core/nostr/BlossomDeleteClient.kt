package be.nostu.android.core.nostr

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** What happened to one file on one server. */
enum class BlossomDeleteOutcome { DELETED, REFUSED, UNREACHABLE }

/** One server's answer to one deletion request. */
data class BlossomDeleteResult(
    val server: String,
    val sha256: String,
    val outcome: BlossomDeleteOutcome,
    val reason: String = ""
)

/**
 * Blossom BUD-02 deletion client: asks the user's Blossom servers to remove
 * files by SHA-256 (`DELETE /<sha256>`), authorized with signed kind 24242
 * events (`t` = `delete`, one `x` tag per file, short expiration). Ported
 * from Mialuna's `blossom.dart`.
 *
 * One authorization covers every file, so a signer like Amber is asked once;
 * a server answering 401 is asked again with one authorization per file, for
 * servers that accept a single `x` tag only. A server's answer never throws:
 * each one is in the result. Signing failures do throw.
 */
class BlossomDeleteClient(
    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Asks [servers] to delete [hashes]. Throws when [signEvent] refuses to
     * authorize (the signer declined or failed).
     */
    suspend fun delete(
        servers: List<String>,
        hashes: List<String>,
        signEvent: suspend (UnsignedNostrEvent) -> NostrEvent?,
        pubkey: String
    ): List<BlossomDeleteResult> = withContext(Dispatchers.IO) {
        val files = hashes.map { it.trim().lowercase() }.filter { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }.distinct()
        val targets = servers.map { it.trim().trimEnd('/') }.filter { isDeletableServer(it) }.distinct()
        if (files.isEmpty() || targets.isEmpty()) return@withContext emptyList()

        // The signer is asked once, up front: a refusal aborts before any server is contacted.
        val shared = signDelete(files, signEvent, pubkey)
            ?: throw IllegalStateException("Signing Blossom delete authorization failed")
        targets.flatMap { server ->
            runCatching { deleteOnServer(server, files, shared, signEvent, pubkey) }
                .getOrElse { emptyList() }
        }
    }

    private suspend fun deleteOnServer(
        server: String,
        files: List<String>,
        shared: NostrEvent,
        signEvent: suspend (UnsignedNostrEvent) -> NostrEvent?,
        pubkey: String
    ): List<BlossomDeleteResult> {
        val results = mutableListOf<BlossomDeleteResult>()
        for (hash in files) {
            // A server that did not answer once is not asked for every other file.
            val last = results.lastOrNull()
            if (last?.outcome == BlossomDeleteOutcome.UNREACHABLE) {
                results += BlossomDeleteResult(server, hash, BlossomDeleteOutcome.UNREACHABLE, last.reason)
                continue
            }
            results += deleteFile(server, hash, shared, signEvent, pubkey)
        }
        return results
    }

    private suspend fun deleteFile(
        server: String,
        hash: String,
        shared: NostrEvent,
        signEvent: suspend (UnsignedNostrEvent) -> NostrEvent?,
        pubkey: String
    ): BlossomDeleteResult {
        val request = Request.Builder()
            .url("$server/$hash")
            .delete()
            .header("Authorization", authHeader(shared))
            .build()
        val response = runCatching { okHttpClient.newCall(request).execute() }.getOrNull()
            ?: return BlossomDeleteResult(server, hash, BlossomDeleteOutcome.UNREACHABLE, "no response")
        response.use { resp ->
            return when (resp.code) {
                in 200..299 -> BlossomDeleteResult(server, hash, BlossomDeleteOutcome.DELETED)
                // Nothing left to remove: the goal of a delete is reached either way.
                404 -> BlossomDeleteResult(server, hash, BlossomDeleteOutcome.DELETED, "already gone")
                401 -> {
                    // Retry with a per-file authorization: some servers accept
                    // only a single `x` tag.
                    val single = signDelete(listOf(hash), signEvent, pubkey)
                        ?: return BlossomDeleteResult(server, hash, BlossomDeleteOutcome.REFUSED, "signer refused")
                    val retry = Request.Builder()
                        .url("$server/$hash")
                        .delete()
                        .header("Authorization", authHeader(single))
                        .build()
                    val retryResp = runCatching { okHttpClient.newCall(retry).execute() }.getOrNull()
                        ?: return BlossomDeleteResult(server, hash, BlossomDeleteOutcome.UNREACHABLE, "no response")
                    retryResp.use { r ->
                        if (r.code in 200..299 || r.code == 404) BlossomDeleteResult(server, hash, BlossomDeleteOutcome.DELETED)
                        else BlossomDeleteResult(server, hash, BlossomDeleteOutcome.REFUSED, "HTTP ${r.code}")
                    }
                }
                else -> BlossomDeleteResult(server, hash, BlossomDeleteOutcome.REFUSED, "HTTP ${resp.code}")
            }
        }
    }

    /** Signs one kind 24242 authorization naming every file (t = delete). */
    private suspend fun signDelete(
        hashes: List<String>,
        signEvent: suspend (UnsignedNostrEvent) -> NostrEvent?,
        pubkey: String
    ): NostrEvent? {
        val expiration = (System.currentTimeMillis() / 1000L) + 600L
        val tags = buildList {
            add(listOf("t", "delete"))
            hashes.forEach { add(listOf("x", it)) }
            add(listOf("expiration", expiration.toString()))
        }
        return signEvent(
            UnsignedNostrEvent(
                pubkey = pubkey,
                kind = NostrKinds.BLOSSOM_AUTH,
                tags = tags,
                content = "Delete media"
            )
        )
    }

    private fun authHeader(event: NostrEvent): String =
        "Nostr " + Base64.encodeToString(
            json.encodeToString(event).toByteArray(Charsets.UTF_8),
            Base64.NO_WRAP
        )

    /** HTTPS only; a debug build may also reach the local test Blossom server (`adb reverse`). */
    private fun isDeletableServer(url: String): Boolean {
        if (url.startsWith("https://")) return true
        if (!allowLocalhostMedia) return false
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        return uri.scheme == "http" && uri.host == "localhost" && uri.port > 0
    }
}