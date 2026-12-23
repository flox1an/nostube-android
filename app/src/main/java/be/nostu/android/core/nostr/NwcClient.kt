package be.nostu.android.core.nostr

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.URLDecoder

/** Parsed `nostr+walletconnect://<walletPubkey>?relay=<url>&secret=<secret>` connection string. */
data class NwcConnection(
    val walletPubkey: String,
    val relayUrl: String,
    val secret: String
) {
    companion object {
        fun parse(uri: String): NwcConnection? {
            val trimmed = uri.trim()
            val prefix = "nostr+walletconnect://"
            if (!trimmed.startsWith(prefix, ignoreCase = true)) return null
            val rest = trimmed.substring(prefix.length)
            val queryStart = rest.indexOf('?')
            if (queryStart <= 0) return null
            val walletPubkey = rest.substring(0, queryStart).substringBefore('/').lowercase()
            if (!walletPubkey.matches(Regex("[0-9a-f]{64}"))) return null
            val params = rest.substring(queryStart + 1)
                .split('&')
                .mapNotNull { part ->
                    val eq = part.indexOf('=')
                    if (eq <= 0) null else part.substring(0, eq).lowercase() to URLDecoder.decode(part.substring(eq + 1), "UTF-8")
                }
            val relay = params.firstOrNull { it.first == "relay" }?.second?.trim()?.trimEnd('/')
                ?: return null
            if (!relay.startsWith("ws://") && !relay.startsWith("wss://")) return null
            val secret = params.firstOrNull { it.first == "secret" }?.second?.trim()?.lowercase()
                ?: return null
            if (!secret.matches(Regex("[0-9a-f]{64}"))) return null
            return NwcConnection(walletPubkey, relay, secret)
        }
    }
}

/**
 * Minimal NIP-47 client: negotiates NIP-44 / NIP-04 from the wallet's kind 13194 info event,
 * sends an encrypted `pay_invoice` request (kind 23194) and decrypts the response (kind 23195).
 */
class NwcClient {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun payInvoice(
        uri: String,
        bolt11: String,
        relayPool: RelayPool,
        timeoutMs: Long = 20_000L
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val connection = NwcConnection.parse(uri) ?: error("Invalid NWC connection string")
            val relay = relayPool.normalizeRelayUrl(connection.relayUrl)
            relayPool.connectEphemeralRelays(listOf(relay))
            withTimeoutOrNull(5_000L) {
                relayPool.relayStates.first { it[relay] == RelayConnectionState.CONNECTED }
            } ?: error("NWC relay is not reachable")

            val nip44 = supportsNip44(connection, relayPool)

            val requestEvent = if (nip44) {
                val conversationKey = Nip44.conversationKey(connection.secret, connection.walletPubkey)
                val payload = buildJsonObject {
                    put("method", "pay_invoice")
                    put("params", buildJsonObject { put("invoice", bolt11) })
                }.toString()
                signRequest(
                    connection = connection,
                    content = Nip44.encrypt(payload, conversationKey),
                    encryptionTag = "nip44_v2"
                )
            } else {
                val payload = buildJsonObject {
                    put("method", "pay_invoice")
                    put("params", buildJsonObject { put("invoice", bolt11) })
                }.toString()
                signRequest(
                    connection = connection,
                    content = Nip44.encryptNip04(payload, connection.secret, connection.walletPubkey),
                    encryptionTag = null
                )
            }

            val response = withTimeoutOrNull(timeoutMs) {
                val responseEvents = relayPool.subscribe(
                    filters = listOf(
                        NostrFilter(
                            kinds = listOf(NostrKinds.NWC_RESPONSE),
                            authors = listOf(connection.walletPubkey),
                            eTags = listOf(requestEvent.id),
                            pTags = listOf(requestEvent.pubkey),
                            limit = 1
                        )
                    ),
                    relayUrls = listOf(relay)
                )
                val deferred = async(start = CoroutineStart.UNDISPATCHED) {
                    responseEvents.firstOrNull { (_, event) ->
                        event.kind == NostrKinds.NWC_RESPONSE &&
                            event.pubkey == connection.walletPubkey &&
                            event.firstTagValue("e") == requestEvent.id
                    }?.second
                }
                check(relayPool.publish(requestEvent, listOf(relay)) > 0) { "Could not send NWC request to relay" }
                deferred.await()
            } ?: error("NWC wallet did not respond")

            val responseContent = if (nip44) {
                Nip44.decrypt(response.content, Nip44.conversationKey(connection.secret, connection.walletPubkey))
            } else {
                Nip44.decryptNip04(response.content, connection.secret, connection.walletPubkey)
            }
            val responseJson = json.parseToJsonElement(responseContent).jsonObject
            val error = responseJson["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
            if (!error.isNullOrBlank()) error(error)
            val preimage = responseJson["result"]?.jsonObject?.get("preimage")?.jsonPrimitive?.contentOrNull
            require(!preimage.isNullOrBlank()) { "NWC response did not include a preimage" }
            preimage
        }
    }

    private suspend fun supportsNip44(connection: NwcConnection, relayPool: RelayPool): Boolean {
        val info = withTimeoutOrNull(3_000L) {
            relayPool.subscribe(
                filters = listOf(
                    NostrFilter(
                        kinds = listOf(13194),
                        authors = listOf(connection.walletPubkey),
                        limit = 1
                    )
                ),
                relayUrls = listOf(relayPool.normalizeRelayUrl(connection.relayUrl)),
                closeOnEose = true
            ).firstOrNull()?.second
        } ?: return false
        val encryption = info.firstTagValue("encryption") ?: return false
        return encryption.split(' ').any { it == "nip44_v2" }
    }

    private fun signRequest(
        connection: NwcConnection,
        content: String,
        encryptionTag: String?
    ): NostrEvent {
        val tags = buildList {
            add(listOf("p", connection.walletPubkey))
            if (encryptionTag != null) add(listOf("encryption", encryptionTag))
        }
        val unsigned = UnsignedNostrEvent(
            pubkey = NostrCrypto.derivePubkeyHex(connection.secret),
            kind = NostrKinds.NWC_REQUEST,
            tags = tags,
            content = content
        )
        return NostrCrypto.signEvent(unsigned, connection.secret)
    }
}
