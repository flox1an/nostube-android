package be.nostu.android.core.nostr

import androidx.compose.runtime.Immutable

/** Per-relay delivery outcome for an outgoing signed event. */
@Immutable
sealed interface RelayDeliveryState {
    data object Pending : RelayDeliveryState
    data object Confirmed : RelayDeliveryState
    data class Rejected(val reason: String) : RelayDeliveryState
    data object Timeout : RelayDeliveryState
    data class Failed(val reason: String) : RelayDeliveryState

    fun isConfirmed(): Boolean = this is Confirmed
    fun isPending(): Boolean = this is Pending
}

/** Overall lifecycle phase of a tracked outgoing operation. */
@Immutable
sealed interface OperationPhase {
    data object Signing : OperationPhase
    data object Sending : OperationPhase
    data object Confirmed : OperationPhase
    data object PartialFailure : OperationPhase
    data object Failed : OperationPhase
    data class Rejected(val reason: String) : OperationPhase
    data object Timeout : OperationPhase
    data object Cancelled : OperationPhase

    val isInFlight: Boolean get() = this is Signing || this is Sending
}

/** Typed action category for UI labels and key routing. */
enum class CommunityAction {
    FOLLOW_SET,
    RELAY_LIST,
    MUTE_LIST,
    COMMENT,
    REACTION,
    LIVE_CHAT,
    PLAYLIST,
    DELETION,
    PROFILE,
    VIDEO,
    REPORT,
    OTHER
}

/** Signer failure classification mapped into [OperationPhase]. */
sealed interface SignerFailure {
    data class Rejected(val reason: String) : SignerFailure
    data object Timeout : SignerFailure
    data object Cancelled : SignerFailure
    data object AccountChanged : SignerFailure
    data class PermissionMissing(val permission: String) : SignerFailure
    data object VerificationFailed : SignerFailure

    fun toPhase(): OperationPhase = when (this) {
        is Rejected -> OperationPhase.Rejected(reason)
        Timeout -> OperationPhase.Timeout
        Cancelled, AccountChanged -> OperationPhase.Cancelled
        is PermissionMissing -> OperationPhase.Rejected("missing permission: $permission")
        VerificationFailed -> OperationPhase.Failed
    }
}

@Immutable
data class RelayDeliveryStatus(
    val relayUrl: String,
    val state: RelayDeliveryState,
    val attempts: Int = 1
)

@Immutable
data class DeliveryOperation(
    val key: String,
    val action: CommunityAction,
    val eventId: String? = null,
    val signedEvent: NostrEvent? = null,
    val phase: OperationPhase = OperationPhase.Signing,
    val relays: List<RelayDeliveryStatus> = emptyList(),
    val sessionGeneration: Long = 0L,
    val seq: Long = 0L,
    val confirmedAtMs: Long? = null
) {
    /** True when at least one target relay accepted the event. */
    fun isConfirmed(): Boolean = relays.any { it.state.isConfirmed() }

    /** Target relays that have not yet confirmed this event. */
    fun retryTargets(): List<String> = relays.filter { !it.state.isConfirmed() }.map { it.relayUrl }

    /** Count of relays not yet confirmed. */
    fun unresolvedCount(): Int = relays.count { !it.state.isConfirmed() }

    /** Count of relays that confirmed this event. */
    fun confirmedCount(): Int = relays.count { it.state.isConfirmed() }

    val isInFlight: Boolean get() = phase.isInFlight
}

@Immutable
data class DeliverySummary(
    val inFlight: Int = 0,
    val problems: Int = 0,
    val confirmed: Int = 0
) {
    val isEmpty: Boolean get() = inFlight == 0 && problems == 0 && confirmed == 0
}

/**
 * Deferred completion callback store keyed by `(opKey, eventId)`.
 * When an initial send reaches zero relays, post-publish work is kept here and
 * executed at most once if a later manual retry succeeds for the exact same event ID.
 */
class UnfinishedStore<F> {
    private val entries = LinkedHashMap<String, Pair<String, F>>()

    @Synchronized
    fun keep(key: String, eventId: String, finish: F) {
        entries[key] = eventId to finish
    }

    @Synchronized
    fun take(key: String, eventId: String): F? {
        val current = entries[key] ?: return null
        if (current.first != eventId) return null
        entries.remove(key)
        return current.second
    }

    @Synchronized
    fun forget(key: String) {
        entries.remove(key)
    }

    @Synchronized
    fun clear() {
        entries.clear()
    }
}

/**
 * Pure, UI-independent state machine tracking outgoing signed Nostr operations,
 * per-relay confirmations, explicit retries, and 5-second auto-expiry for fully confirmed items.
 */
class DeliveryTracker(
    private val confirmedExpiryMs: Long = CONFIRMED_EXPIRY_MS
) {
    private val operations = LinkedHashMap<String, DeliveryOperation>()
    private val inFlightKeys = LinkedHashSet<String>()
    private var nextSeq: Long = 0L

    @Synchronized
    fun beginSigning(key: String, action: CommunityAction, sessionGeneration: Long): Boolean {
        if (key in inFlightKeys) return false
        nextSeq += 1L
        inFlightKeys.add(key)
        operations[key] = DeliveryOperation(
            key = key,
            action = action,
            phase = OperationPhase.Signing,
            sessionGeneration = sessionGeneration,
            seq = nextSeq
        )
        return true
    }

    @Synchronized
    fun failSigning(key: String, failure: SignerFailure): DeliveryOperation? {
        inFlightKeys.remove(key)
        val existing = operations[key] ?: return null
        val updated = existing.copy(
            phase = failure.toPhase(),
            confirmedAtMs = null
        )
        operations[key] = updated
        return updated
    }

    /**
     * Attaches a signed event and its deduplicated target relay URLs.
     * Returns false when the operation is missing or [relayUrls] is empty (marking it Failed).
     */
    @Synchronized
    fun attachSigned(key: String, event: NostrEvent, relayUrls: List<String>): Boolean {
        val existing = operations[key] ?: return false
        val uniqueRelays = relayUrls
            .map { it.trim().trimEnd('/') }
            .filter { it.isNotEmpty() }
            .distinct()
        if (uniqueRelays.isEmpty()) {
            inFlightKeys.remove(key)
            operations[key] = existing.copy(
                eventId = event.id,
                signedEvent = event,
                relays = emptyList(),
                phase = OperationPhase.Failed,
                confirmedAtMs = null
            )
            return false
        }
        inFlightKeys.add(key)
        operations[key] = existing.copy(
            eventId = event.id,
            signedEvent = event,
            relays = uniqueRelays.map { RelayDeliveryStatus(it, RelayDeliveryState.Pending, attempts = 1) },
            phase = OperationPhase.Sending,
            confirmedAtMs = null
        )
        return true
    }

    @Synchronized
    fun recordRelayResult(
        key: String,
        relayUrl: String,
        state: RelayDeliveryState,
        nowMs: Long = System.currentTimeMillis()
    ): DeliveryOperation? {
        val existing = operations[key] ?: return null
        val normalized = relayUrl.trim().trimEnd('/')
        var matched = false
        val updatedRelays = existing.relays.map { entry ->
            if (entry.relayUrl == normalized) {
                matched = true
                entry.copy(state = state)
            } else {
                entry
            }
        }
        if (!matched) return existing
        val nextPhase = computePhase(updatedRelays)
        val confirmedAt = if (nextPhase == OperationPhase.Confirmed) {
            existing.confirmedAtMs ?: nowMs
        } else {
            null
        }
        if (updatedRelays.none { it.state.isPending() }) {
            inFlightKeys.remove(key)
        }
        val updated = existing.copy(
            relays = updatedRelays,
            phase = nextPhase,
            confirmedAtMs = confirmedAt
        )
        operations[key] = updated
        return updated
    }

    /**
     * Prepares an explicit manual retry for [key].
     * Reuses the exact signed event, leaves already-confirmed relays untouched,
     * resets only unconfirmed relays to Pending with `attempts + 1`, and locks [key] in flight.
     */
    @Synchronized
    fun prepareRetry(key: String): Pair<NostrEvent, List<String>>? {
        if (key in inFlightKeys) return null
        val existing = operations[key] ?: return null
        val signed = existing.signedEvent ?: return null
        val targets = existing.retryTargets()
        if (targets.isEmpty()) return null

        val updatedRelays = existing.relays.map { entry ->
            if (entry.state.isConfirmed()) entry
            else entry.copy(state = RelayDeliveryState.Pending, attempts = entry.attempts + 1)
        }
        inFlightKeys.add(key)
        operations[key] = existing.copy(
            relays = updatedRelays,
            phase = OperationPhase.Sending,
            confirmedAtMs = null
        )
        return signed to targets
    }

    @Synchronized
    fun dismiss(key: String): Boolean {
        if (key in inFlightKeys) return false
        return operations.remove(key) != null
    }

    @Synchronized
    fun dismissConfirmed(): Boolean {
        val toRemove = operations.values
            .filter { it.key !in inFlightKeys && it.phase == OperationPhase.Confirmed }
            .map { it.key }
        toRemove.forEach { operations.remove(it) }
        return toRemove.isNotEmpty()
    }

    @Synchronized
    fun expireConfirmed(nowMs: Long = System.currentTimeMillis()): Boolean {
        val toRemove = operations.values
            .filter { op ->
                val confirmedAt = op.confirmedAtMs
                op.key !in inFlightKeys &&
                    op.phase == OperationPhase.Confirmed &&
                    confirmedAt != null &&
                    (nowMs - confirmedAt) >= confirmedExpiryMs
            }
            .map { it.key }
        toRemove.forEach { operations.remove(it) }
        return toRemove.isNotEmpty()
    }

    @Synchronized
    fun invalidateGeneration(currentGen: Long): Boolean {
        val stale = operations.values
            .filter { it.sessionGeneration != currentGen }
            .map { it.key }
        stale.forEach { key ->
            operations.remove(key)
            inFlightKeys.remove(key)
        }
        return stale.isNotEmpty()
    }

    @Synchronized
    fun get(key: String): DeliveryOperation? = operations[key]

    @Synchronized
    fun isEmpty(): Boolean = operations.isEmpty()

    @Synchronized
    fun allOperations(): List<DeliveryOperation> =
        operations.values.sortedByDescending { it.seq }

    @Synchronized
    fun unconfirmedOperations(): List<DeliveryOperation> =
        operations.values.filter { !it.isConfirmed() }.sortedByDescending { it.seq }

    @Synchronized
    fun summary(): DeliverySummary {
        var inFlight = 0
        var problems = 0
        var confirmed = 0
        for (op in operations.values) {
            when (op.phase) {
                OperationPhase.Signing, OperationPhase.Sending -> inFlight++
                OperationPhase.Confirmed -> confirmed++
                OperationPhase.PartialFailure,
                OperationPhase.Failed,
                is OperationPhase.Rejected,
                OperationPhase.Timeout,
                OperationPhase.Cancelled -> problems++
            }
        }
        return DeliverySummary(inFlight = inFlight, problems = problems, confirmed = confirmed)
    }

    companion object {
        const val CONFIRMED_EXPIRY_MS = 5_000L

        /** Exact phase computation precedence per OUTGOING_DELIVERY_SPEC §3. */
        fun computePhase(relays: List<RelayDeliveryStatus>): OperationPhase {
            if (relays.isEmpty()) return OperationPhase.Failed
            val confirmed = relays.count { it.state.isConfirmed() }
            if (confirmed == relays.size) return OperationPhase.Confirmed
            val pending = relays.count { it.state.isPending() }
            if (pending > 0) return OperationPhase.Sending
            if (confirmed > 0) return OperationPhase.PartialFailure
            if (relays.all { it.state is RelayDeliveryState.Timeout }) return OperationPhase.Timeout
            if (relays.all { it.state is RelayDeliveryState.Rejected }) {
                val firstReason = (relays.first().state as RelayDeliveryState.Rejected).reason
                return OperationPhase.Rejected(firstReason)
            }
            return OperationPhase.Failed
        }

        fun stripRelayHost(url: String): String =
            url.trim()
                .removePrefix("wss://")
                .removePrefix("ws://")
                .trimEnd('/')
    }
}
