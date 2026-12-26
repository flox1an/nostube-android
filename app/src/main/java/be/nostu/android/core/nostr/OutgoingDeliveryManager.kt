package be.nostu.android.core.nostr

import be.nostu.android.util.ignoringErrors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/**
 * Session-scoped coordinator for [DeliveryTracker], [UnfinishedStore], parallel per-relay publishing,
 * explicit user retries, account-switch invalidation, and 5-second auto-expiry of confirmed items.
 */
class OutgoingDeliveryManager(
    private val relayPool: RelayPool,
    private val signerManager: SignerManager,
    private val scope: CoroutineScope,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    private val tracker = DeliveryTracker()
    private val unfinished = UnfinishedStore<suspend (NostrEvent) -> Unit>()
    private val sessionGen = AtomicLong(1L)
    private var expiryJob: Job? = null

    private val _operations = MutableStateFlow<List<DeliveryOperation>>(emptyList())
    val operations: StateFlow<List<DeliveryOperation>> = _operations.asStateFlow()

    private val _summary = MutableStateFlow(DeliverySummary())
    val summary: StateFlow<DeliverySummary> = _summary.asStateFlow()

    init {
        scope.launch {
            signerManager.account
                .map { it.pubkeyHex to it.mode }
                .distinctUntilChanged()
                .collect {
                    val nextGen = sessionGen.incrementAndGet()
                    unfinished.clear()
                    if (tracker.invalidateGeneration(nextGen)) {
                        publishSnapshot()
                    }
                }
        }
    }

    /**
     * Signs [unsignedEvent] and broadcasts it in parallel to [targetRelays] while updating
     * live per-relay status.
     * - Duplicate clicks for an in-flight [key] are ignored cleanly.
     * - If >= 1 relay confirms, [onConfirmed] runs immediately.
     * - If 0 relays confirm, [onConfirmed] is kept in [UnfinishedStore] and runs exactly once
     *   if a later manual [retry] reaches at least one relay.
     */
    suspend fun dispatch(
        key: String,
        action: CommunityAction,
        unsignedEvent: UnsignedNostrEvent,
        targetRelays: List<String>,
        onConfirmed: suspend (NostrEvent) -> Unit = {}
    ): Result<NostrEvent> = withContext(Dispatchers.IO) {
        val gen = sessionGen.get()
        if (!tracker.beginSigning(key, action, gen)) {
            return@withContext Result.failure(IllegalStateException("Action already in progress"))
        }
        unfinished.forget(key)
        publishSnapshot()

        val signed = runCatching { signerManager.signEvent(unsignedEvent) }.getOrElse { err ->
            tracker.failSigning(key, SignerFailure.Rejected(err.message ?: "Signing failed"))
            publishSnapshot()
            return@withContext Result.failure(err)
        }

        if (sessionGen.get() != gen) {
            tracker.failSigning(key, SignerFailure.AccountChanged)
            publishSnapshot()
            return@withContext Result.failure(IllegalStateException("Account changed during signing"))
        }

        if (signed == null) {
            tracker.failSigning(key, SignerFailure.Rejected("Signing rejected or cancelled"))
            publishSnapshot()
            return@withContext Result.failure(IllegalStateException("Could not sign event"))
        }

        val normalizedTargets = targetRelays
            .mapNotNull { OutboxRouter.normalizeRelayUrl(it, allowLocalWs = true) }
            .distinct()

        if (!tracker.attachSigned(key, signed, normalizedTargets)) {
            publishSnapshot()
            return@withContext Result.failure(IllegalStateException("No target relays configured"))
        }
        publishSnapshot()

        relayPool.publishEventPerRelay(signed, normalizedTargets) { relayUrl, relayState ->
            if (sessionGen.get() == gen) {
                tracker.recordRelayResult(key, relayUrl, relayState, nowMs())
                publishSnapshot()
            }
        }

        val op = tracker.get(key)
        if (sessionGen.get() == gen && op != null && op.isConfirmed()) {
            ignoringErrors { onConfirmed(signed) }
            Result.success(signed)
        } else {
            if (sessionGen.get() == gen) {
                unfinished.keep(key, signed.id, onConfirmed)
            }
            val reason = when (val phase = op?.phase) {
                is OperationPhase.Rejected -> phase.reason
                OperationPhase.Timeout -> "Timed out waiting for relay confirmation"
                else -> "Could not deliver to any relay — retry from Activity"
            }
            Result.failure(IllegalStateException(reason))
        }
    }

    /** Same as [dispatch] when the caller does not need the signed event back; throws on failure. */
    suspend fun dispatchOrThrow(
        key: String,
        action: CommunityAction,
        unsignedEvent: UnsignedNostrEvent,
        targetRelays: List<String>,
        onConfirmed: suspend (NostrEvent) -> Unit = {}
    ) {
        val failure = dispatch(key, action, unsignedEvent, targetRelays, onConfirmed).exceptionOrNull()
        if (failure != null) throw failure
    }

    /**
     * Explicitly retries an unconfirmed or partially delivered operation,
     * reusing the exact signed event and sending ONLY to unconfirmed relays.
     */
    fun retry(key: String) {
        val gen = sessionGen.get()
        val prepared = tracker.prepareRetry(key) ?: return
        val (signedEvent, retryTargets) = prepared
        publishSnapshot()

        scope.launch(Dispatchers.IO) {
            relayPool.publishEventPerRelay(signedEvent, retryTargets) { relayUrl, relayState ->
                if (sessionGen.get() == gen) {
                    tracker.recordRelayResult(key, relayUrl, relayState, nowMs())
                    publishSnapshot()
                }
            }
            if (sessionGen.get() != gen) return@launch
            val op = tracker.get(key)
            if (op != null && op.eventId == signedEvent.id && op.isConfirmed()) {
                unfinished.take(key, signedEvent.id)?.let { finish ->
                    ignoringErrors { finish(signedEvent) }
                }
            }
        }
    }

    fun dismiss(key: String) {
        if (tracker.dismiss(key)) {
            unfinished.forget(key)
            publishSnapshot()
        }
    }

    fun dismissConfirmed() {
        if (tracker.dismissConfirmed()) {
            publishSnapshot()
        }
    }

    private fun publishSnapshot() {
        val ops = tracker.allOperations()
        val sum = tracker.summary()
        _operations.value = ops
        _summary.value = sum
        ensureExpiryLoop(hasConfirmed = sum.confirmed > 0)
    }

    private fun ensureExpiryLoop(hasConfirmed: Boolean) {
        if (!hasConfirmed) {
            expiryJob?.cancel()
            expiryJob = null
            return
        }
        if (expiryJob?.isActive == true) return
        expiryJob = scope.launch {
            while (true) {
                delay(1_000L)
                if (tracker.expireConfirmed(nowMs())) {
                    val ops = tracker.allOperations()
                    val sum = tracker.summary()
                    _operations.value = ops
                    _summary.value = sum
                    if (sum.confirmed == 0) break
                } else if (tracker.summary().confirmed == 0) {
                    break
                }
            }
            expiryJob = null
        }
    }
}
