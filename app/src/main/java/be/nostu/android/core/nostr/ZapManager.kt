package be.nostu.android.core.nostr

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

@Serializable
data class LnurlPayResponse(
    val callback: String,
    val minSendable: Long = 1000L,
    val maxSendable: Long = 100_000_000_000L,
    val allowsNostr: Boolean = false,
    val nostrPubkey: String? = null
)

@Serializable
data class LnurlInvoiceResponse(
    val pr: String? = null,
    val status: String? = null,
    val reason: String? = null
)

data class ZapOutcome(
    val bolt11: String
)

/**
 * NIP-57 Lightning Zap manager supporting:
 * - Lightning Address (lud16) LNURL-pay resolution
 * - Signed NIP-57 kind 9734 Zap Request attachment
 * - External Lightning wallet intent (`lightning:<bolt11>`)
 * - NIP-47 Nostr Wallet Connect `pay_invoice` payments
 */
class ZapManager(
    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val nwcClient = NwcClient()

    suspend fun payInvoiceViaNwc(
        nwcUri: String,
        bolt11: String,
        relayPool: RelayPool,
        timeoutMs: Long = 20_000L
    ): Result<String> = nwcClient.payInvoice(nwcUri, bolt11, relayPool, timeoutMs)

    suspend fun createZapInvoice(
        recipientProfile: ProfileMetadata,
        video: VideoItem,
        amountSats: Long,
        comment: String,
        relays: List<String>,
        signerManager: SignerManager,
        timestampSeconds: Long? = null
    ): Result<ZapOutcome> = withContext(Dispatchers.IO) {
        runCatching {
            val lud16 = recipientProfile.lud16?.takeIf { it.contains("@") }
                ?: error("Creator has no Lightning address (lud16) configured")

            val (user, domain) = lud16.split("@", limit = 2)
            val lnurlEndpoint = "https://$domain/.well-known/lnurlp/$user"

            val payInfo = fetchJson<LnurlPayResponse>(lnurlEndpoint)
            val amountMillisats = amountSats * 1000L
            require(amountMillisats in payInfo.minSendable..payInfo.maxSendable) {
                "Amount must be between ${payInfo.minSendable / 1000} and ${payInfo.maxSendable / 1000} sats"
            }

            val sep = if (payInfo.callback.contains("?")) "&" else "?"
            val callbackUrl = buildString {
                append(payInfo.callback)
                append(sep)
                append("amount=").append(amountMillisats)
                val acct = signerManager.account.value
                if (payInfo.allowsNostr && acct.pubkeyHex != null && acct.canSign) {
                    val zapTags = buildList {
                        add(listOf("relays") + relays.distinct().take(10))
                        add(listOf("amount", amountMillisats.toString()))
                        add(listOf("p", recipientProfile.pubkey))
                        add(listOf("e", video.id))
                        video.dTag?.let { add(listOf("a", "${video.kind}:${video.pubkey}:$it")) }
                        if (timestampSeconds != null && timestampSeconds >= 0L) {
                            add(listOf("timestamp", timestampSeconds.toString()))
                        }
                    }
                    val zapReq = signerManager.signEvent(
                        UnsignedNostrEvent(
                            pubkey = acct.pubkeyHex,
                            kind = NostrKinds.ZAP_REQUEST,
                            tags = zapTags,
                            content = comment
                        )
                    )
                    if (zapReq != null) {
                        val encoded = URLEncoder.encode(json.encodeToString(zapReq), "UTF-8")
                        append("&nostr=").append(encoded)
                    }
                } else if (comment.isNotBlank()) {
                    append("&comment=").append(URLEncoder.encode(comment, "UTF-8"))
                }
            }

            val invoiceResp = fetchJson<LnurlInvoiceResponse>(callbackUrl)
            val bolt11 = invoiceResp.pr?.takeIf { it.isNotBlank() }
                ?: error(invoiceResp.reason ?: "Failed to obtain Lightning invoice")

            ZapOutcome(bolt11 = bolt11)
        }
    }

    fun openLightningWallet(context: Context, bolt11: String): Boolean = runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("lightning:$bolt11")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    private inline fun <reified T> fetchJson(url: String): T {
        val req = Request.Builder().url(url).get().build()
        okHttpClient.newCall(req).execute().use { resp ->
            val body = resp.body.string()
            if (!resp.isSuccessful) error("HTTP ${resp.code} from $url")
            return json.decodeFromString(body)
        }
    }
}
