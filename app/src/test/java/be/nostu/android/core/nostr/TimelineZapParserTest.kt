package be.nostu.android.core.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TimelineZapParserTest {
    private val requestPubkey = "b".repeat(64)

    private fun receipt(
        tags: List<List<String>>,
        kind: Int = NostrKinds.ZAP_RECEIPT,
        createdAt: Long = 1_700_000_010L,
    ) = NostrEvent(
        id = "d".repeat(64),
        pubkey = "e".repeat(64),
        createdAt = createdAt,
        kind = kind,
        tags = tags,
        content = "",
        sig = "f".repeat(128),
    )

    private fun requestJson(
        content: String = " Thanks ",
        tags: List<List<String>> = listOf(listOf("amount", "21000"), listOf("timestamp", "124")),
    ): String = """
        {
          "id":"${"a".repeat(64)}",
          "pubkey":"$requestPubkey",
          "created_at":1700000000,
          "kind":9734,
          "tags":[${tags.joinToString(",") { tag -> tag.joinToString(",", "[", "]") { "\"$it\"" } }}],
          "content":${kotlinx.serialization.json.JsonPrimitive(content)},
          "sig":"${"c".repeat(128)}"
        }
    """.trimIndent()

    @Test
    fun `decodes bolt11 amounts for all unit prefixes and rejects invalid invoices`() {
        assertEquals(100_000L, TimelineZapParser.decodeBolt11Sats("lnbc1m1p"))
        assertEquals(5000L, TimelineZapParser.decodeBolt11Sats("lnbc50u1p"))
        assertEquals(210L, TimelineZapParser.decodeBolt11Sats("lnbc2100n1p"))
        assertEquals(1L, TimelineZapParser.decodeBolt11Sats("lnbc10000p"))
        assertEquals(2L, TimelineZapParser.decodeBolt11Sats("lnbc20000p"))
        assertEquals(0L, TimelineZapParser.decodeBolt11Sats("lnbc1p"))

        assertEquals(100_000L, TimelineZapParser.decodeBolt11Sats("  LNBC1M1ptest  "))
        assertEquals(100_000L, TimelineZapParser.decodeBolt11Sats("lntb1m1p"))
        assertNull(TimelineZapParser.decodeBolt11Sats("lnbc1"))
        assertNull(TimelineZapParser.decodeBolt11Sats("not-an-invoice"))
        assertNull(TimelineZapParser.decodeBolt11Sats(""))
    }

    @Test
    fun `parses receipt using bolt11 amount and trims comment`() {
        val parsed = TimelineZapParser.parseZapReceipt(
            receipt(
                tags = listOf(
                    listOf("bolt11", "lnbc210n1p3test"),
                    listOf("description", requestJson(tags = listOf(listOf("timestamp", "124")))),
                ),
            ),
        )
        assertNotNull(parsed)
        assertEquals(21L, parsed!!.amountSats)
        assertEquals(124L, parsed.timestampSeconds)
        assertEquals("Thanks", parsed.comment)
        assertEquals(requestPubkey, parsed.senderPubkey)
        assertEquals(1_700_000_010L, parsed.createdAt)
    }

    @Test
    fun `falls back to amount tag and ignores negative timestamps`() {
        val parsed = TimelineZapParser.parseZapReceipt(
            receipt(
                tags = listOf(
                    listOf("bolt11", "invalid"),
                    listOf("description", requestJson(tags = listOf(listOf("amount", "50000"), listOf("timestamp", "-5")))),
                ),
            ),
        )!!
        assertEquals(50L, parsed.amountSats)
        assertNull(parsed.timestampSeconds)

        val noAmount = TimelineZapParser.parseZapReceipt(
            receipt(
                tags = listOf(
                    listOf("description", requestJson(tags = listOf(listOf("timestamp", "10")))),
                ),
            ),
        )
        assertNull(noAmount)
    }

    @Test
    fun `rejects wrong kinds malformed requests and non-positive amounts`() {
        assertNull(TimelineZapParser.parseZapReceipt(receipt(emptyList(), kind = NostrKinds.TEXT_NOTE)))
        assertNull(TimelineZapParser.parseZapReceipt(receipt(listOf(listOf("bolt11", "lnbc210n1p")))))
        assertNull(
            TimelineZapParser.parseZapReceipt(
                receipt(listOf(listOf("description", "not json"))),
            ),
        )
        assertNull(
            TimelineZapParser.parseZapReceipt(
                receipt(listOf(listOf("description", requestJson(tags = listOf(listOf("amount", "0")))))),
            ),
        )
        val invalidTimestamp = TimelineZapParser.parseZapReceipt(
            receipt(listOf(listOf("bolt11", "lnbc210n1p"), listOf("description", requestJson(tags = listOf(listOf("timestamp", "not-a-number")))))),
        )
        assertNotNull(invalidTimestamp)
        assertNull(invalidTimestamp!!.timestampSeconds)
    }
}
