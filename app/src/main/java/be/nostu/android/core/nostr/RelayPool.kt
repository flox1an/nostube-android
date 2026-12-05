package be.nostu.android.core.nostr

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.channels.awaitClose

data class RelayEventMessage(
    val relayUrl: String,
    val subscriptionId: String,
    val event: NostrEvent
)

/**
 * High-performance multiplexed Nostr WebSocket relay pool built on OkHttp.
 * Features:
 * - Persistent WebSocket connections with exponential backoff reconnect
 * - Subscription multiplexing across all active read relays
 * - Fast in-memory event ID deduplication
 * - Real-time per-relay connection status StateFlow
 * - Broadcast publishing to all write relays
 */
class RelayPool(
    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .pingInterval(25, TimeUnit.SECONDS)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
    }

    private data class ActiveSubscription(
        val filters: List<NostrFilter>,
        val targetRelays: Set<String>?
    )

    private val relays = ConcurrentHashMap<String, RelayConfig>()
    private val ephemeralRelays = ConcurrentHashMap.newKeySet<String>()
    private val sockets = ConcurrentHashMap<String, WebSocket>()
    private val activeSubscriptions = ConcurrentHashMap<String, ActiveSubscription>()
    private val reconnectAttempts = ConcurrentHashMap<String, Int>()

    private val _relayStates = MutableStateFlow<Map<String, RelayConnectionState>>(emptyMap())
    val relayStates: StateFlow<Map<String, RelayConnectionState>> = _relayStates.asStateFlow()

    private val incomingEvents = MutableSharedFlow<RelayEventMessage>(extraBufferCapacity = 2048)
    private val eoseFlow = MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 256)
    private val countFlow = MutableSharedFlow<Triple<String, String, Int>>(extraBufferCapacity = 256)

    fun setRelays(configs: List<RelayConfig>) {
        val targetUrls = configs.map { normalizeRelayUrl(it.url) }.toSet()
        // Close removed permanent relays (unless currently kept alive as ephemeral)
        relays.keys.filterNot { it in targetUrls }.forEach { url ->
            relays.remove(url)
            if (url !in ephemeralRelays) {
                sockets.remove(url)?.close(1000, "Removed")
                _relayStates.update { it - url }
            }
        }
        // Add & connect new relays
        configs.forEach { cfg ->
            val normalized = normalizeRelayUrl(cfg.url)
            val normalizedCfg = cfg.copy(url = normalized)
            val isNew = !relays.containsKey(normalized)
            relays[normalized] = normalizedCfg
            if (isNew || _relayStates.value[normalized] != RelayConnectionState.CONNECTED) {
                connect(normalized)
            }
        }
    }

    fun ensureRelaysConnected(urls: List<String>) {
        urls.forEach { rawUrl ->
            val normalized = normalizeRelayUrl(rawUrl)
            if (!relays.containsKey(normalized)) {
                relays[normalized] = RelayConfig(normalized, normalized.removePrefix("wss://"), read = true, write = false)
            }
            val state = _relayStates.value[normalized]
            if (state != RelayConnectionState.CONNECTED && state != RelayConnectionState.CONNECTING) {
                connect(normalized)
            }
        }
    }

    /**
     * Connects temporary browse relays without adding them to the user's configured read relays.
     * Subscriptions that explicitly pass `relayUrls` will use these sockets; default feeds ignore them.
     */
    fun connectEphemeralRelays(urls: List<String>) {
        urls.forEach { rawUrl ->
            val normalized = normalizeRelayUrl(rawUrl)
            if (!relays.containsKey(normalized)) {
                ephemeralRelays.add(normalized)
            }
            val state = _relayStates.value[normalized]
            if (state != RelayConnectionState.CONNECTED && state != RelayConnectionState.CONNECTING) {
                connect(normalized)
            }
        }
    }

    /** Closes ephemeral browse sockets that are no longer needed and not part of configured relays. */
    fun disconnectUnusedEphemeralRelays(keepUrls: Set<String> = emptySet()) {
        val normalizedKeep = keepUrls.map { normalizeRelayUrl(it) }.toSet()
        ephemeralRelays.toList().forEach { url ->
            if (url !in normalizedKeep && !relays.containsKey(url)) {
                ephemeralRelays.remove(url)
                sockets.remove(url)?.close(1000, "Browse closed")
                _relayStates.update { it - url }
            }
        }
    }

    fun configuredReadRelayUrls(): List<String> =
        relays.values.filter { it.read }.map { it.url }

    fun configuredWriteRelayUrls(): List<String> =
        relays.values.filter { it.write }.map { it.url }

    private fun isManagedRelay(url: String): Boolean =
        relays.containsKey(url) || url in ephemeralRelays

    private fun connect(url: String) {
        if (!isManagedRelay(url)) return
        _relayStates.update { it + (url to RelayConnectionState.CONNECTING) }
        val request = Request.Builder().url(url).build()
        val ws = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                reconnectAttempts[url] = 0
                _relayStates.update { it + (url to RelayConnectionState.CONNECTED) }
                // Replay only subscriptions targeting this relay
                val isPermanentRead = relays[url]?.read == true
                activeSubscriptions.forEach { (subId, entry) ->
                    val shouldReplay = if (entry.targetRelays != null) {
                        url in entry.targetRelays
                    } else {
                        isPermanentRead
                    }
                    if (shouldReplay) {
                        sendReq(webSocket, subId, entry.filters)
                    }
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleIncomingMessage(url, text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                sockets.remove(url, webSocket)
                _relayStates.update { it + (url to RelayConnectionState.ERROR) }
                scheduleReconnect(url)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                sockets.remove(url, webSocket)
                _relayStates.update { it + (url to RelayConnectionState.DISCONNECTED) }
                if (code != 1000) scheduleReconnect(url)
            }
        })
        sockets[url] = ws
    }

    private fun scheduleReconnect(url: String) {
        if (!isManagedRelay(url)) return
        val attempt = (reconnectAttempts[url] ?: 0) + 1
        reconnectAttempts[url] = attempt
        val backoffMs = (1500L * (1 shl minOf(attempt, 5))).coerceAtMost(30_000L)
        scope.launch {
            delay(backoffMs)
            if (isManagedRelay(url) && !sockets.containsKey(url)) {
                connect(url)
            }
        }
    }

    private fun handleIncomingMessage(relayUrl: String, text: String) {
        runCatching {
            val arr = json.parseToJsonElement(text) as? JsonArray ?: return
            val type = arr.getOrNull(0)?.jsonPrimitive?.content ?: return
            when (type) {
                "EVENT" -> {
                    if (arr.size < 3) return
                    val subId = arr[1].jsonPrimitive.content
                    val event = json.decodeFromJsonElement<NostrEvent>(arr[2])
                    incomingEvents.tryEmit(RelayEventMessage(relayUrl, subId, event))
                }
                "EOSE" -> {
                    val subId = arr.getOrNull(1)?.jsonPrimitive?.content ?: return
                    eoseFlow.tryEmit(relayUrl to subId)
                }
                "COUNT" -> {
                    if (arr.size < 3) return
                    val subId = arr[1].jsonPrimitive.content
                    val obj = arr[2] as? JsonObject ?: return
                    val count = obj["count"]?.jsonPrimitive?.intOrNull ?: return
                    countFlow.tryEmit(Triple(relayUrl, subId, count))
                }
            }
        }
    }

    private fun sendReq(webSocket: WebSocket, subId: String, filters: List<NostrFilter>) {
        val payload = buildJsonArray {
            add(JsonPrimitive("REQ"))
            add(JsonPrimitive(subId))
            filters.forEach { filter ->
                add(json.parseToJsonElement(json.encodeToString(filter)))
            }
        }.toString()
        webSocket.send(payload)
    }

    private fun sendClose(subId: String) {
        val payload = buildJsonArray {
            add(JsonPrimitive("CLOSE"))
            add(JsonPrimitive(subId))
        }.toString()
        sockets.values.forEach { it.send(payload) }
    }

    /**
     * Opens a live subscription across read relays (or specified relayUrls),
     * deduplicating events by ID and automatically closing on flow cancellation.
     */
    fun subscribe(
        filters: List<NostrFilter>,
        relayUrls: List<String>? = null,
        closeOnEose: Boolean = false,
        eoseTimeoutMs: Long = 5_000L,
        waitForAllEose: Boolean = false
    ): Flow<Pair<String, NostrEvent>> = callbackFlow {
        val subId = "nt_${UUID.randomUUID().toString().take(10)}"
        val seenIds = ConcurrentHashMap.newKeySet<String>()
        val explicitTargets = relayUrls?.map { normalizeRelayUrl(it) }?.toSet()
        val targetRelays = explicitTargets
            ?: relays.values.filter { it.read }.map { it.url }.toSet()

        activeSubscriptions[subId] = ActiveSubscription(filters, explicitTargets)
        targetRelays.forEach { url ->
            sockets[url]?.let { sendReq(it, subId, filters) }
        }

        val eventJob = launch {
            incomingEvents.collect { msg ->
                if (msg.subscriptionId == subId && seenIds.add(msg.event.id)) {
                    trySend(msg.relayUrl to msg.event)
                }
            }
        }

        val eoseJob = if (closeOnEose) {
            launch {
                val eoseRelays = mutableSetOf<String>()
                val collector = launch {
                    eoseFlow.collect { (relayUrl, id) ->
                        if (id == subId) {
                            eoseRelays.add(relayUrl)
                            val threshold = if (waitForAllEose) {
                                val states = _relayStates.value
                                val reachableCount = targetRelays.count { url ->
                                    val st = states[url]
                                    st == RelayConnectionState.CONNECTED || st == RelayConnectionState.CONNECTING
                                }
                                maxOf(1, reachableCount)
                            } else {
                                maxOf(1, targetRelays.size / 2)
                            }
                            if (eoseRelays.size >= threshold) {
                                delay(if (waitForAllEose) 150L else 350L)
                                close()
                            }
                        }
                    }
                }
                delay(eoseTimeoutMs)
                collector.cancel()
                close()
            }
        } else null

        awaitClose {
            eventJob.cancel()
            eoseJob?.cancel()
            activeSubscriptions.remove(subId)
            sendClose(subId)
        }
    }

    /**
     * Issues a NIP-45 `COUNT` query across connected target relays and returns per-relay counts
     * for every relay that responds before [timeoutMs]. Relays that don't support NIP-45 are skipped.
     */
    suspend fun count(
        filters: List<NostrFilter>,
        relayUrls: List<String>,
        timeoutMs: Long = 2_500L
    ): Map<String, Int> {
        val targets = relayUrls.map { normalizeRelayUrl(it) }.distinct()
        val connectedSockets = targets.mapNotNull { url -> sockets[url]?.let { url to it } }
        if (connectedSockets.isEmpty() || filters.isEmpty()) return emptyMap()

        val subId = "cnt_${UUID.randomUUID().toString().take(10)}"
        val payload = buildJsonArray {
            add(JsonPrimitive("COUNT"))
            add(JsonPrimitive(subId))
            filters.forEach { filter ->
                add(json.parseToJsonElement(json.encodeToString(filter)))
            }
        }.toString()

        val results = ConcurrentHashMap<String, Int>()
        kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
            kotlinx.coroutines.coroutineScope {
                val collector = launch {
                    countFlow.collect { (relayUrl, id, count) ->
                        if (id == subId) {
                            results[relayUrl] = count
                            if (results.size >= connectedSockets.size) {
                                throw kotlinx.coroutines.CancellationException("All counts received")
                            }
                        }
                    }
                }
                connectedSockets.forEach { (_, ws) -> ws.send(payload) }
                try {
                    collector.join()
                } catch (_: kotlinx.coroutines.CancellationException) {
                    // Done
                } finally {
                    collector.cancel()
                }
            }
        }
        return results.toMap()
    }

    /** Publishes a signed event to all write-enabled relays (or explicit target relays). */
    fun publish(event: NostrEvent, targetRelays: List<String>? = null): Int {
        val payload = buildJsonArray {
            add(JsonPrimitive("EVENT"))
            add(json.parseToJsonElement(json.encodeToString(event)))
        }.toString()

        val targets = targetRelays?.map { normalizeRelayUrl(it) }
            ?: relays.values.filter { it.write }.map { it.url }

        var sentCount = 0
        targets.forEach { url ->
            val sent = sockets[url]?.send(payload) == true
            if (sent) sentCount++
        }
        return sentCount
    }

    fun normalizeRelayUrl(url: String): String =
        url.trim().trimEnd('/')
}
