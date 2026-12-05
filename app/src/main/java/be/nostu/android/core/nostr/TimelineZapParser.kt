package be.nostu.android.core.nostr

import kotlinx.serialization.json.Json

/**
 * A verified/parsed NIP-57 Zap Receipt (`kind 9735`) attached to a video,
 * optionally pinned to a specific playback timestamp in seconds (`["timestamp", "124"]`)
 * so it renders as a Lightning Gold marker right on the video scrubber timeline.
 */
data class TimelineZap(
    val id: String,
    val senderPubkey: String,
    val amountSats: Long,
    val comment: String,
    val timestampSeconds: Long?,
    val createdAt: Long
)

object TimelineZapParser {
    private val json = Json { ignoreUnknownKeys = true }
    private val BOLT11_AMOUNT_REGEX = Regex("""^ln(?:bc|tb|bcrt)(\d+)([munp])""", RegexOption.IGNORE_CASE)

    fun parseZapReceipt(event: NostrEvent): TimelineZap? {
        if (event.kind != NostrKinds.ZAP_RECEIPT) return null
        val bolt11 = event.firstTagValue("bolt11")
        val descriptionJson = event.firstTagValue("description") ?: return null
        val zapRequest = runCatching {
            json.decodeFromString<NostrEvent>(descriptionJson)
        }.getOrNull() ?: return null

        val satsFromBolt11 = bolt11?.let { decodeBolt11Sats(it) }
        val satsFromTag = zapRequest.firstTagValue("amount")?.toLongOrNull()?.div(1000L)
        val amountSats = satsFromBolt11 ?: satsFromTag ?: return null
        if (amountSats <= 0L) return null

        val timestampSeconds = zapRequest.firstTagValue("timestamp")
            ?.toDoubleOrNull()
            ?.toLong()
            ?.takeIf { it >= 0L }

        return TimelineZap(
            id = event.id,
            senderPubkey = zapRequest.pubkey,
            amountSats = amountSats,
            comment = zapRequest.content.trim(),
            timestampSeconds = timestampSeconds,
            createdAt = event.createdAt
        )
    }

    /**
     * Decodes satoshi amount from a BOLT11 Lightning invoice prefix (`lnbc<num><m|u|n|p>`).
     * - m (milli-BTC) = 100,000 sats
     * - u (micro-BTC) = 100 sats
     * - n (nano-BTC)  = 0.1 sats
     * - p (pico-BTC)  = 0.0001 sats
     */
    fun decodeBolt11Sats(bolt11: String): Long? {
        val match = BOLT11_AMOUNT_REGEX.find(bolt11.trim()) ?: return null
        val num = match.groupValues[1].toLongOrNull() ?: return null
        return when (match.groupValues[2].lowercase()) {
            "m" -> num * 100_000L
            "u" -> num * 100L
            "n" -> num / 10L
            "p" -> num / 10_000L
            else -> null
        }
    }
}
