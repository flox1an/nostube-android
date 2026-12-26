package be.nostu.android.core.nostr

import java.net.URI

/**
 * Pure NIP-65 Inbox/Outbox + Private Relay routing rules for NosTube.
 *
 * Separates three distinct relay roles:
 * 1. **Video Feed Relays** (`configuredReadRelays` / `configuredWriteRelays`): Custom viewer content sources
 *    for browsing and loading video feeds.
 * 2. **Personal NIP-65 Inbox/Outbox (`kind 10002`)**:
 *    - Outbox (`write`): where an author publishes their own events (videos, profile, comments, mutes).
 *    - Inbox (`read`): where others send replies, mentions, reactions, and zaps targeting that author.
 * 3. **Private Relays**: Personal/self-hosted relays (never advertised in public `kind 10002`) for
 *    encrypted private lists (e.g. private mutes) and personal backups of own events.
 */
object OutboxRouter {
    const val MAX_COMMENT_PUBLISH_RELAYS = 12
    const val MAX_COMMENT_READ_RELAYS = 10
    const val MAX_AUTHOR_CONTENT_RELAYS = 10
    const val MAX_INBOX_RELAYS_PER_TAGGED_USER = 3

    /** Normalizes a relay URL for NIP-65/private routing. Allows local ws://127.0.0.1 / localhost for Citrine/local relays. */
    fun normalizeRelayUrl(raw: String, allowLocalWs: Boolean = false): String? {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
        val isLoopback = host == "127.0.0.1" || host == "localhost" || host == "::1"
        val validScheme = scheme == "wss" || (scheme == "ws" && (allowLocalWs || isLoopback))
        if (!validScheme) return null
        return trimmed
    }

    /** Encodes a user's NIP-65 Inbox/Outbox list into canonical `["r", url, marker?]` tags. */
    fun buildNip65Tags(relays: List<RelayConfig>): List<List<String>> {
        val merged = LinkedHashMap<String, Pair<Boolean, Boolean>>()
        for (relay in relays) {
            if (!relay.read && !relay.write) continue
            val url = normalizeRelayUrl(relay.url, allowLocalWs = false) ?: continue
            // Never publish loopback/localhost relays into public NIP-65 lists
            val host = runCatching { URI(url).host?.lowercase() }.getOrNull()
            if (host == "127.0.0.1" || host == "localhost" || host == "::1") continue
            val prev = merged[url]
            merged[url] = Pair(
                (prev?.first == true) || relay.read,
                (prev?.second == true) || relay.write
            )
        }
        return merged.entries.map { (url, flags) ->
            val (read, write) = flags
            when {
                read && write -> listOf("r", url)
                read -> listOf("r", url, "read")
                else -> listOf("r", url, "write")
            }
        }
    }

    /** Parses a NIP-65 `kind 10002` event into editable [RelayConfig] rows (`read` = Inbox, `write` = Outbox). */
    fun parseNip65RelayConfigs(event: NostrEvent?): List<RelayConfig> {
        val byUrl = LinkedHashMap<String, RelayConfig>()
        event?.tags?.forEach { tag ->
            if (tag.size < 2 || tag[0] != "r") return@forEach
            val url = normalizeRelayUrl(tag[1], allowLocalWs = false) ?: return@forEach
            val marker = tag.getOrNull(2)?.trim()?.lowercase()
            val existing = byUrl[url]
            byUrl[url] = RelayConfig(
                url = url,
                name = RelayBrowsing.shortRelayHost(url),
                read = marker != "write" || existing?.read == true,
                write = marker != "read" || existing?.write == true
            )
        }
        return byUrl.values.toList()
    }

    /**
     * Relays for fetching a creator's own videos, shorts, channels, and live streams:
     * Author's NIP-65 **outbox** (`write`) relays first, followed by configured feed read relays.
     */
    fun authorContentRelays(
        authorRelays: AuthorRelayList?,
        configuredReadRelays: List<String>,
        hintRelays: List<String> = emptyList(),
        maxRelays: Int = MAX_AUTHOR_CONTENT_RELAYS
    ): List<String> = buildList {
        authorRelays?.outboxRelays?.take(4)?.let { addAll(it) }
        addAll(hintRelays)
        addAll(configuredReadRelays)
    }.mapNotNull { normalizeRelayUrl(it, allowLocalWs = true) }.distinct().take(maxRelays)

    /**
     * Relays for reading comments on a video:
     * Video's source relay + video author's NIP-65 **inbox** (where other outbox clients send replies)
     * + configured read relays + author's outbox as fallback.
     */
    fun commentReadRelays(
        video: VideoItem,
        authorRelays: AuthorRelayList?,
        configuredReadRelays: List<String>,
        maxRelays: Int = MAX_COMMENT_READ_RELAYS
    ): List<String> = buildList {
        video.relayUrl?.let { add(it) }
        authorRelays?.inboxRelays?.take(4)?.let { addAll(it) }
        addAll(configuredReadRelays)
        authorRelays?.outboxRelays?.take(2)?.let { addAll(it) }
    }.mapNotNull { normalizeRelayUrl(it, allowLocalWs = true) }.distinct().take(maxRelays)

    /**
     * Relays for publishing a comment or reply per NIP-65:
     * 1. Sender's own NIP-65 **outbox** relays + configured write relays
     * 2. Video author's NIP-65 **inbox** relays
     * 3. Replied-to commenter's NIP-65 **inbox** relays (if replying)
     * 4. Mentioned users' NIP-65 **inbox** relays
     * 5. Video's source relay + personal private backup relays
     */
    fun commentPublishRelays(
        video: VideoItem,
        videoAuthorRelays: AuthorRelayList?,
        replyToAuthorRelays: AuthorRelayList?,
        mentionedAuthorsRelays: List<AuthorRelayList>,
        ownOutboxRelays: List<String>,
        configuredWriteRelays: List<String>,
        privateRelays: List<String> = emptyList(),
        maxRelays: Int = MAX_COMMENT_PUBLISH_RELAYS
    ): List<String> = buildList {
        addAll(ownOutboxRelays)
        addAll(configuredWriteRelays)
        videoAuthorRelays?.inboxRelays?.take(MAX_INBOX_RELAYS_PER_TAGGED_USER)?.let { addAll(it) }
        replyToAuthorRelays?.inboxRelays?.take(MAX_INBOX_RELAYS_PER_TAGGED_USER)?.let { addAll(it) }
        mentionedAuthorsRelays.forEach { mentioned ->
            addAll(mentioned.inboxRelays.take(2))
        }
        video.relayUrl?.let { add(it) }
        addAll(privateRelays)
    }.mapNotNull { normalizeRelayUrl(it, allowLocalWs = true) }.distinct().take(maxRelays)

    /**
     * Relays for publishing the user's own events (videos, deletions, profile, follows, kind 10002):
     * Own NIP-65 **outbox** relays + configured write relays + private backup relays (+ optional metadata relays).
     */
    fun ownPublishRelays(
        ownOutboxRelays: List<String>,
        configuredWriteRelays: List<String>,
        privateRelays: List<String> = emptyList(),
        extraRelays: List<String> = emptyList()
    ): List<String> = buildList {
        addAll(ownOutboxRelays)
        addAll(configuredWriteRelays)
        addAll(privateRelays)
        addAll(extraRelays)
    }.mapNotNull { normalizeRelayUrl(it, allowLocalWs = true) }.distinct()

    /**
     * Relays for syncing/storing private or self-encrypted personal lists (e.g. kind 10000 private mute list):
     * Private relays FIRST (highest priority, including local Citrine/self-hosted relays),
     * then own NIP-65 outbox/inbox, configured read relays, and metadata relays.
     */
    fun privateListRelays(
        privateRelays: List<String>,
        ownOutboxRelays: List<String>,
        ownInboxRelays: List<String>,
        configuredRelays: List<String>,
        metadataRelays: List<String> = DefaultNosTubeConfig.METADATA_RELAYS
    ): List<String> = buildList {
        addAll(privateRelays)
        addAll(ownOutboxRelays)
        addAll(ownInboxRelays)
        addAll(configuredRelays)
        addAll(metadataRelays)
    }.mapNotNull { normalizeRelayUrl(it, allowLocalWs = true) }.distinct()
}
