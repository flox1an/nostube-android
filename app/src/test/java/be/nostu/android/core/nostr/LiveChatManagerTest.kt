package be.nostu.android.core.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LiveChatManagerTest {
    private val streamAddress = "30311:${"a".repeat(64)}:live-room"
    private val sender = "c".repeat(64)

    private fun chatEvent(
        id: String,
        createdAt: Long,
        content: String = "hello chat",
        address: String = streamAddress
    ) = NostrEvent(
        id = id,
        pubkey = sender,
        createdAt = createdAt,
        kind = NostrKinds.LIVE_CHAT,
        tags = listOf(listOf("a", address)),
        content = content,
        sig = "sig"
    )

    @Test
    fun acceptsMessagesAsClockAdvancesAndRejectsFutureSkew() {
        val start = 1_700_000_000L
        // Arriving 5 minutes after stream opened must be accepted when nowSecs is current
        val later = chatEvent(id = "m1", createdAt = start + 300L)
        val parsed = parseLiveChatEvent(later, streamAddress, nowSecs = start + 300L)
        assertNotNull(parsed)
        assertEquals("hello chat", parsed!!.content)
        assertEquals(sender, parsed.pubkey)

        // More than 60s in the future relative to current clock is rejected
        val tooFuture = chatEvent(id = "m2", createdAt = start + 365L)
        assertNull(parseLiveChatEvent(tooFuture, streamAddress, nowSecs = start + 300L))

        // Different stream address is ignored
        val otherStream = chatEvent(id = "m3", createdAt = start + 300L, address = "30311:${"a".repeat(64)}:other")
        assertNull(parseLiveChatEvent(otherStream, streamAddress, nowSecs = start + 300L))
    }

    @Test
    fun parsesZapReceiptsInLiveChat() {
        val zapReqJson = """{"id":"req1","pubkey":"$sender","created_at":1700000000,"kind":9734,"tags":[["amount","21000"],["a","$streamAddress"]],"content":"great stream!","sig":"sig"}"""
        val receipt = NostrEvent(
            id = "zap1",
            pubkey = "d".repeat(64),
            createdAt = 1_700_000_010L,
            kind = NostrKinds.ZAP_RECEIPT,
            tags = listOf(
                listOf("a", streamAddress),
                listOf("description", zapReqJson)
            ),
            content = "",
            sig = "sig"
        )
        val parsed = parseLiveChatEvent(receipt, streamAddress, nowSecs = 1_700_000_020L)
        assertNotNull(parsed)
        assertEquals(21L, parsed!!.zapAmountSats)
        assertEquals("great stream!", parsed.content)
        assertEquals(sender, parsed.pubkey)
    }

    @Test
    fun bufferSortsChronologicallyDeduplicatesAndBoundsSize() {
        val buffer = LiveChatBuffer(maxMessages = 3)
        buffer.add(LiveChatMessage("m2", sender, "second", 200L))
        buffer.add(LiveChatMessage("m1", sender, "first", 100L))
        buffer.add(LiveChatMessage("m2", sender, "second-dup", 200L))
        val afterThree = buffer.add(LiveChatMessage("m3", sender, "third", 300L))
        assertEquals(listOf("m1", "m2", "m3"), afterThree.map { it.id })

        val afterFour = buffer.add(LiveChatMessage("m4", sender, "fourth", 400L))
        assertEquals(listOf("m2", "m3", "m4"), afterFour.map { it.id })
    }
}
