package be.nostu.android.core.nostr

import kotlinx.serialization.Serializable
import java.net.URI

@Serializable
data class BrowseSource(
    val title: String,
    val relays: List<String>,
    /** NIP-19 naddr of a public kind-30002 relay set, if this source came from a relay set. */
    val address: String? = null
) {
    val isRelaySet: Boolean get() = address != null || relays.size > 1
}

/**
 * Pure Kotlin relay browsing & NIP-51 relay set helpers mirroring nostu.be's `relay-browsing.ts`.
 */
object RelayBrowsing {
    const val MAX_BROWSE_RELAYS = 12
    private val NADDR_REGEX = Regex("^(nostr:)?naddr1", RegexOption.IGNORE_CASE)

    fun isNaddrInput(input: String): Boolean = NADDR_REGEX.containsMatchIn(input.trim())

    fun shortRelayHost(url: String): String =
        url.removePrefix("wss://").removePrefix("ws://").trimEnd('/')

    fun normalizeBrowseRelay(input: String): Result<String> {
        val value = input.trim()
        if (value.isEmpty() || value.any { it.isWhitespace() }) {
            return Result.failure(IllegalArgumentException("Enter a relay hostname or WebSocket URL."))
        }
        val withScheme = if ("://" in value) value else "wss://$value"
        val uri = runCatching { URI(withScheme) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Enter a valid relay hostname or WebSocket URL."))

        val scheme = uri.scheme?.lowercase()
        val host = uri.host
        if (scheme !in setOf("wss", "ws") || host.isNullOrBlank() || !uri.userInfo.isNullOrEmpty() || uri.fragment != null) {
            return Result.failure(
                IllegalArgumentException("Use a ws:// or wss:// relay URL without credentials or a fragment.")
            )
        }
        val normalized = uri.toString().trimEnd('/')
        return Result.success(normalized)
    }

    fun relaySource(input: String): Result<BrowseSource> =
        normalizeBrowseRelay(input).map { url ->
            BrowseSource(
                title = shortRelayHost(url),
                relays = listOf(url)
            )
        }

    fun decodeRelaySet(input: String): Result<NaddrPointer> {
        val pointer = Nip19.decodeNaddr(input)
            ?: return Result.failure(IllegalArgumentException("Use an naddr link to a relay set (kind 30002)."))
        if (pointer.kind != NostrKinds.RELAY_SET) {
            return Result.failure(IllegalArgumentException("Use an naddr link to a relay set (kind 30002)."))
        }
        return Result.success(pointer)
    }

    fun relaySetSource(event: NostrEvent, seenRelays: List<String> = emptyList()): Result<BrowseSource> {
        val identifier = event.dTag
        if (event.kind != NostrKinds.RELAY_SET || identifier == null) {
            return Result.failure(IllegalArgumentException("This event is not a relay set."))
        }
        val entries = event.allTagValues("relay").filter { it.isNotBlank() }
        if (entries.isEmpty()) {
            return Result.failure(
                IllegalArgumentException("This set has no publicly readable relays. Private entries are not decrypted.")
            )
        }
        val normalizedRelays = LinkedHashSet<String>()
        for (entry in entries) {
            val norm = normalizeBrowseRelay(entry).getOrElse { return Result.failure(it) }
            normalizedRelays.add(norm)
        }
        if (normalizedRelays.size > MAX_BROWSE_RELAYS) {
            return Result.failure(
                IllegalArgumentException(
                    "This set has ${normalizedRelays.size} relays. Open a set with at most $MAX_BROWSE_RELAYS relays."
                )
            )
        }
        val title = event.firstTagValue("title")?.takeIf { it.isNotBlank() }
            ?: identifier.takeIf { it.isNotBlank() }
            ?: "Relay set"
        val address = Nip19.encodeNaddr(
            kind = NostrKinds.RELAY_SET,
            pubkeyHex = event.pubkey,
            identifier = identifier,
            relays = seenRelays.distinct().take(3)
        )
        return Result.success(
            BrowseSource(
                title = title,
                relays = normalizedRelays.toList(),
                address = address
            )
        )
    }

    /**
     * Stable key for deduplicating saved/active sources:
     * - kind-30002 sets key by `30002:<pubkey>:<dTag>`
     * - direct relay sources key by sorted normalized relay URLs
     */
    fun sourceKey(source: BrowseSource): String {
        val addr = source.address
        if (addr != null) {
            decodeRelaySet(addr).getOrNull()?.let { pointer ->
                return "${pointer.kind}:${pointer.pubkey}:${pointer.identifier}"
            }
        }
        return source.relays.map { it.trimEnd('/') }.sorted().joinToString("|")
    }
}
