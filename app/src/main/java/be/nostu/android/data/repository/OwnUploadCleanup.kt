package be.nostu.android.data.repository

import be.nostu.android.core.nostr.BlossomDeleteClient
import be.nostu.android.core.nostr.BlossomDeleteOutcome
import be.nostu.android.core.nostr.NostrEvent
import be.nostu.android.core.nostr.SignerManager
import be.nostu.android.core.nostr.SignerMode
import be.nostu.android.core.nostr.UnsignedNostrEvent
import be.nostu.android.data.local.AppPreferences
import be.nostu.android.data.local.OwnUpload
import kotlinx.coroutines.flow.first

/**
 * Removes the Blossom files of own uploads whose post has expired. The relay drops the event
 * (NIP-40), the files would stay forever otherwise.
 *
 * A hash another own upload still uses is kept, like the web app's server-side cleanup. What other
 * people published with the same file cannot be known here.
 *
 * Runs while the app is open, not in a background job: a signer like Amber needs the app in the
 * foreground to approve the kind 24242 authorization. An upload stays in the ledger until every
 * server answered, so a refused or failed run is simply retried on the next start.
 */
object OwnUploadCleanup {

    /**
     * Deletes the blobs of every expired upload and drops the cleaned entries from the ledger.
     * Returns how many uploads were cleaned. [force] ignores the "clean automatically" setting and
     * also runs for Amber, which then asks for approval; an automatic run needs a local key so the
     * app never pops a signer prompt at cold start.
     */
    suspend fun cleanExpired(
        preferences: AppPreferences,
        signer: SignerManager,
        client: BlossomDeleteClient = BlossomDeleteClient(),
        force: Boolean = false
    ): Int {
        val settings = preferences.settings.first()
        if (!force && !settings.autoCleanExpired) return 0
        val account = signer.account.value
        val pubkey = account.pubkeyHex ?: return 0
        if (!account.canSign) return 0
        if (!force && account.mode != SignerMode.LOCAL_NSEC) return 0
        val now = System.currentTimeMillis() / 1000L
        val expired = settings.ownUploads.filter { it.expiresAt in 1..now }
        if (expired.isEmpty()) return 0
        val stillUsed = settings.ownUploads
            .filter { it.expiresAt == 0L || it.expiresAt > now }
            .flatMap { listOfNotNull(it.sha256, it.imageSha256) }
            .toSet()
        var cleaned = 0
        for (upload in expired) {
            val done = runCatching { deleteBlobs(upload, stillUsed, signer, pubkey, client) }.getOrDefault(false)
            if (done) {
                preferences.removeOwnUpload(upload.eventId)
                cleaned++
            }
        }
        return cleaned
    }

    /** True when nothing is left to delete on a server we know of (including "every blob is still used"). */
    private suspend fun deleteBlobs(
        upload: OwnUpload,
        stillUsed: Set<String>,
        signer: SignerManager,
        pubkey: String,
        client: BlossomDeleteClient
    ): Boolean {
        val sign: suspend (UnsignedNostrEvent) -> NostrEvent? = { signer.signEvent(it) }
        val results = buildList {
            upload.sha256.takeUnless { it in stillUsed }?.let { hash ->
                addAll(client.delete(upload.servers, listOf(hash), sign, pubkey))
            }
            val imageHash = upload.imageSha256?.takeUnless { it in stillUsed }
            val imageServer = upload.imageServer
            if (imageHash != null && imageServer != null) {
                addAll(client.delete(listOf(imageServer), listOf(imageHash), sign, pubkey))
            }
        }
        return results.all { it.outcome == BlossomDeleteOutcome.DELETED }
    }
}
