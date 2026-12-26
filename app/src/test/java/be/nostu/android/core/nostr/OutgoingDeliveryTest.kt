package be.nostu.android.core.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OutgoingDeliveryTest {
    private val pubkey = "a".repeat(64)

    private fun signedEvent(id: String = "ev1") = NostrEvent(
        id = id,
        pubkey = pubkey,
        createdAt = 1_700_000_000L,
        kind = NostrKinds.COMMENT,
        tags = emptyList(),
        content = "hi",
        sig = "sig"
    )

    @Test
    fun partialFailureAndExactEventReuseOnRetry() {
        val tracker = DeliveryTracker()
        val key = "comment:vid1"
        val ev = signedEvent("ev-123")
        assertTrue(tracker.beginSigning(key, CommunityAction.COMMENT, sessionGeneration = 1L))
        // Duplicate in-flight click is rejected
        assertFalse(tracker.beginSigning(key, CommunityAction.COMMENT, sessionGeneration = 1L))

        assertTrue(
            tracker.attachSigned(
                key,
                ev,
                listOf("wss://r1.example/", "wss://r2.example", "wss://r3.example", "wss://r1.example")
            )
        )
        assertEquals(3, tracker.get(key)!!.relays.size)
        assertEquals(OperationPhase.Sending, tracker.get(key)!!.phase)

        tracker.recordRelayResult(key, "wss://r1.example", RelayDeliveryState.Confirmed, nowMs = 1000L)
        tracker.recordRelayResult(key, "wss://r2.example", RelayDeliveryState.Failed("reset"), nowMs = 1100L)
        val afterAll = tracker.recordRelayResult(key, "wss://r3.example", RelayDeliveryState.Timeout, nowMs = 1200L)!!

        assertTrue(afterAll.isConfirmed())
        assertEquals(OperationPhase.PartialFailure, afterAll.phase)
        assertEquals(listOf("wss://r2.example", "wss://r3.example"), afterAll.retryTargets())
        assertEquals(2, afterAll.unresolvedCount())
        assertNull(afterAll.confirmedAtMs)

        // Prepare explicit retry: exact same event, confirmed relay untouched, others attempts=2 & Pending
        val retry = tracker.prepareRetry(key)
        assertNotNull(retry)
        assertEquals("ev-123", retry!!.first.id)
        assertEquals(listOf("wss://r2.example", "wss://r3.example"), retry.second)

        val duringRetry = tracker.get(key)!!
        assertEquals(OperationPhase.Sending, duringRetry.phase)
        assertEquals(1, duringRetry.relays.first { it.relayUrl == "wss://r1.example" }.attempts)
        assertEquals(RelayDeliveryState.Confirmed, duringRetry.relays.first { it.relayUrl == "wss://r1.example" }.state)
        assertEquals(2, duringRetry.relays.first { it.relayUrl == "wss://r2.example" }.attempts)
        assertEquals(RelayDeliveryState.Pending, duringRetry.relays.first { it.relayUrl == "wss://r2.example" }.state)

        // Confirm remaining two relays → transitions to Confirmed and stamps confirmedAtMs
        tracker.recordRelayResult(key, "wss://r2.example", RelayDeliveryState.Confirmed, nowMs = 2000L)
        val done = tracker.recordRelayResult(key, "wss://r3.example", RelayDeliveryState.Confirmed, nowMs = 2500L)!!
        assertEquals(OperationPhase.Confirmed, done.phase)
        assertEquals(2500L, done.confirmedAtMs)
        assertTrue(done.retryTargets().isEmpty())
    }

    @Test
    fun signerFailuresSetExpectedPhasesAndReleaseInFlightLock() {
        val tracker = DeliveryTracker()
        val cases = listOf(
            "k1" to SignerFailure.Rejected("user denied") to OperationPhase.Rejected("user denied"),
            "k2" to SignerFailure.Timeout to OperationPhase.Timeout,
            "k3" to SignerFailure.Cancelled to OperationPhase.Cancelled,
            "k4" to SignerFailure.AccountChanged to OperationPhase.Cancelled,
            "k5" to SignerFailure.PermissionMissing("sign_event") to OperationPhase.Rejected("missing permission: sign_event"),
            "k6" to SignerFailure.VerificationFailed to OperationPhase.Failed
        )
        for ((pair, expectedPhase) in cases) {
            val (key, failure) = pair
            assertTrue(tracker.beginSigning(key, CommunityAction.REACTION, 1L))
            val failed = tracker.failSigning(key, failure)!!
            assertEquals(expectedPhase, failed.phase)
            // Lock was released so a new signing attempt succeeds
            assertTrue(tracker.beginSigning(key, CommunityAction.REACTION, 1L))
        }
    }

    @Test
    fun allRelaysFailedOrRejectedOrTimeoutComputeExactPhaseAndStayRetryable() {
        val tracker = DeliveryTracker()

        tracker.beginSigning("all-timeout", CommunityAction.LIVE_CHAT, 1L)
        tracker.attachSigned("all-timeout", signedEvent("e-t"), listOf("wss://a.example", "wss://b.example"))
        tracker.recordRelayResult("all-timeout", "wss://a.example", RelayDeliveryState.Timeout)
        tracker.recordRelayResult("all-timeout", "wss://b.example", RelayDeliveryState.Timeout)
        assertEquals(OperationPhase.Timeout, tracker.get("all-timeout")!!.phase)
        assertFalse(tracker.get("all-timeout")!!.isConfirmed())

        tracker.beginSigning("all-rejected", CommunityAction.COMMENT, 1L)
        tracker.attachSigned("all-rejected", signedEvent("e-r"), listOf("wss://a.example", "wss://b.example"))
        tracker.recordRelayResult("all-rejected", "wss://a.example", RelayDeliveryState.Rejected("blocked: spam"))
        tracker.recordRelayResult("all-rejected", "wss://b.example", RelayDeliveryState.Rejected("rate limited"))
        assertEquals(OperationPhase.Rejected("blocked: spam"), tracker.get("all-rejected")!!.phase)

        assertEquals(2, tracker.unconfirmedOperations().size)
        assertNotNull(tracker.prepareRetry("all-timeout"))
    }

    @Test
    fun expiryDismissSummaryGenerationInvalidationAndNewestFirstOrdering() {
        val tracker = DeliveryTracker(confirmedExpiryMs = 5_000L)

        tracker.beginSigning("op1", CommunityAction.FOLLOW_SET, sessionGeneration = 1L)
        tracker.attachSigned("op1", signedEvent("e1"), listOf("wss://r1.example"))
        tracker.recordRelayResult("op1", "wss://r1.example", RelayDeliveryState.Confirmed, nowMs = 10_000L)

        tracker.beginSigning("op2", CommunityAction.MUTE_LIST, sessionGeneration = 1L)
        tracker.attachSigned("op2", signedEvent("e2"), listOf("wss://r1.example", "wss://r2.example"))
        tracker.recordRelayResult("op2", "wss://r1.example", RelayDeliveryState.Confirmed, nowMs = 10_500L)
        tracker.recordRelayResult("op2", "wss://r2.example", RelayDeliveryState.Timeout, nowMs = 10_500L)

        tracker.beginSigning("op3", CommunityAction.COMMENT, sessionGeneration = 1L)

        // Newest-first by seq
        assertEquals(listOf("op3", "op2", "op1"), tracker.allOperations().map { it.key })
        // Summary counts accurately
        assertEquals(DeliverySummary(inFlight = 1, problems = 1, confirmed = 1), tracker.summary())
        // Dismiss refuses in-flight op3
        assertFalse(tracker.dismiss("op3"))

        // Auto-expiry removes only fully Confirmed op1 after 5s, leaving PartialFailure op2 intact
        assertFalse(tracker.expireConfirmed(nowMs = 14_999L))
        assertTrue(tracker.expireConfirmed(nowMs = 15_000L))
        assertNull(tracker.get("op1"))
        assertNotNull(tracker.get("op2"))

        // Session generation switch invalidates stale operations and unlocks stale keys
        assertTrue(tracker.invalidateGeneration(currentGen = 2L))
        assertTrue(tracker.isEmpty())
        assertTrue(tracker.beginSigning("op3", CommunityAction.COMMENT, sessionGeneration = 2L))
    }

    @Test
    fun dismissConfirmedRemovesOnlyFullyConfirmedItems() {
        val tracker = DeliveryTracker()
        tracker.beginSigning("done", CommunityAction.REACTION, 1L)
        tracker.attachSigned("done", signedEvent("e1"), listOf("wss://r1.example"))
        tracker.recordRelayResult("done", "wss://r1.example", RelayDeliveryState.Confirmed, nowMs = 1000L)

        tracker.beginSigning("partial", CommunityAction.COMMENT, 1L)
        tracker.attachSigned("partial", signedEvent("e2"), listOf("wss://r1.example", "wss://r2.example"))
        tracker.recordRelayResult("partial", "wss://r1.example", RelayDeliveryState.Confirmed, nowMs = 1000L)
        tracker.recordRelayResult("partial", "wss://r2.example", RelayDeliveryState.Failed("err"), nowMs = 1000L)

        assertTrue(tracker.dismissConfirmed())
        assertNull(tracker.get("done"))
        assertNotNull(tracker.get("partial"))
        assertTrue(tracker.dismiss("partial"))
        assertTrue(tracker.isEmpty())
    }

    @Test
    fun unfinishedStoreExecutesOnceForExactEventIdAndRespectsForget() {
        val store = UnfinishedStore<() -> Unit>()
        var ran = 0
        store.keep("comment:v1", "ev1") { ran++ }

        // Wrong event ID does not consume
        assertNull(store.take("comment:v1", "ev-other"))
        // Matching event ID consumes once
        store.take("comment:v1", "ev1")!!.invoke()
        assertEquals(1, ran)
        assertNull(store.take("comment:v1", "ev1"))

        // forget clears stored callback
        store.keep("comment:v1", "ev2") { ran++ }
        store.forget("comment:v1")
        assertNull(store.take("comment:v1", "ev2"))
        assertEquals(1, ran)
    }
}
