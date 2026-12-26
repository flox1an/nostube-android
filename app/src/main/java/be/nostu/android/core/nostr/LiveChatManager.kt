package be.nostu.android.core.nostr

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@Immutable
data class LiveChatMessage(
    val id: String,
    val pubkey: String,
    val content: String,
    val createdAt: Long,
    val zapAmountSats: Long? = null
)

private const val MAX_LIVE_CHAT_MESSAGES = 300
private const val MAX_FUTURE_SKEW_SECS = 60L

/** Parses a kind-1311 live chat message or kind-9735 zap receipt for [streamAddress]. */
internal fun parseLiveChatEvent(
    event: NostrEvent,
    streamAddress: String,
    nowSecs: Long
): LiveChatMessage? {
    val matchesStream = event.tags.any { it.size >= 2 && it[0] == "a" && it[1] == streamAddress }
    if (!matchesStream) return null
    if (event.createdAt > nowSecs + MAX_FUTURE_SKEW_SECS) return null
    return when (event.kind) {
        NostrKinds.ZAP_RECEIPT -> TimelineZapParser.parseZapReceipt(event)?.let { zap ->
            LiveChatMessage(
                id = event.id,
                pubkey = zap.senderPubkey,
                content = zap.comment,
                createdAt = event.createdAt,
                zapAmountSats = zap.amountSats
            )
        }
        NostrKinds.LIVE_CHAT -> LiveChatMessage(
            id = event.id,
            pubkey = event.pubkey,
            content = event.content,
            createdAt = event.createdAt
        )
        else -> null
    }
}

/** Bounded, chronologically sorted buffer for live chat messages. */
internal class LiveChatBuffer(private val maxMessages: Int = MAX_LIVE_CHAT_MESSAGES) {
    private val byId = LinkedHashMap<String, LiveChatMessage>()

    fun add(message: LiveChatMessage): List<LiveChatMessage> {
        byId[message.id] = message
        val ordered = byId.values
            .sortedWith(compareBy<LiveChatMessage> { it.createdAt }.thenBy { it.id })
        val trimmed = if (ordered.size > maxMessages) ordered.takeLast(maxMessages) else ordered
        if (byId.size > maxMessages) {
            byId.clear()
            trimmed.forEach { byId[it.id] = it }
        }
        return trimmed
    }
}

/** NIP-53 live chat: subscribes to kind 1311 messages (plus kind 9735 zap receipts) and sends new ones. */
class LiveChatManager(
    private val relayPool: RelayPool,
    private val signerManager: SignerManager,
    private val nowSeconds: () -> Long = { System.currentTimeMillis() / 1000L },
    private val deliveryManager: OutgoingDeliveryManager? = null
) {
    fun observeMessages(streamAddress: String, streamRelays: List<String>): Flow<List<LiveChatMessage>> = callbackFlow {
        val targets = (streamRelays + relayPool.configuredReadRelayUrls())
            .map { relayPool.normalizeRelayUrl(it) }
            .distinct()
        if (streamRelays.isNotEmpty()) {
            relayPool.connectEphemeralRelays(streamRelays)
        }
        val buffer = LiveChatBuffer()
        trySend(emptyList())
        val job = launch(Dispatchers.IO) {
            relayPool.subscribe(
                filters = listOf(
                    NostrFilter(
                        kinds = listOf(NostrKinds.LIVE_CHAT, NostrKinds.ZAP_RECEIPT),
                        aTags = listOf(streamAddress),
                        limit = 100
                    )
                ),
                relayUrls = targets.ifEmpty { null }
            ).collect { (_, event) ->
                val message = parseLiveChatEvent(event, streamAddress, nowSeconds()) ?: return@collect
                trySend(buffer.add(message))
            }
        }
        awaitClose { job.cancel() }
    }

    suspend fun sendMessage(streamAddress: String, content: String, streamRelays: List<String>): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val text = content.trim()
                require(text.isNotEmpty()) { "Message is empty" }
                val account = signerManager.account.value
                require(account.canSign && account.pubkeyHex != null) { "Sign in to send chat messages" }
                val unsigned = UnsignedNostrEvent(
                    pubkey = account.pubkeyHex,
                    kind = NostrKinds.LIVE_CHAT,
                    tags = listOf(listOf("a", streamAddress)),
                    content = text
                )
                val targets = (streamRelays + relayPool.configuredWriteRelayUrls())
                    .map { relayPool.normalizeRelayUrl(it) }
                    .distinct()
                if (deliveryManager != null) {
                    deliveryManager.dispatch(
                        key = "chat:$streamAddress",
                        action = CommunityAction.LIVE_CHAT,
                        unsignedEvent = unsigned,
                        targetRelays = targets
                    ).getOrThrow()
                } else {
                    val signed = signerManager.signEvent(unsigned) ?: error("Could not sign chat message")
                    if (streamRelays.isNotEmpty()) {
                        relayPool.connectEphemeralRelays(streamRelays)
                    }
                    withTimeoutOrNull(5_000L) {
                        relayPool.relayStates.first { states ->
                            targets.any { states[it] == RelayConnectionState.CONNECTED }
                        }
                    }
                    check(relayPool.publish(signed, targets) > 0) { "Could not reach a chat relay" }
                }
                Unit
            }
        }
}
