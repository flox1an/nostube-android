package be.nostu.android.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import be.nostu.android.R
import be.nostu.android.core.nostr.CommunityAction
import be.nostu.android.core.nostr.DeliveryOperation
import be.nostu.android.core.nostr.DeliverySummary
import be.nostu.android.core.nostr.DeliveryTracker
import be.nostu.android.core.nostr.OperationPhase
import be.nostu.android.core.nostr.RelayDeliveryState
import be.nostu.android.ui.theme.LiveCrimson
import be.nostu.android.ui.theme.NostubeViolet
import be.nostu.android.ui.theme.RelayAmber
import be.nostu.android.ui.theme.RelayEmerald
import be.nostu.android.ui.theme.TabularNumeralStyle

/**
 * Compact top-bar Activity pill showing outgoing relay delivery status (per OUTGOING_DELIVERY_SPEC §6.1).
 * Precedence: inFlight (accent) → problems (red) → confirmed (green check).
 */
@Composable
fun OutgoingDeliveryPill(
    summary: DeliverySummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = !summary.isEmpty,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        val (accentColor, count, isConfirmedCheck) = when {
            summary.inFlight > 0 -> Triple(NostubeViolet, summary.inFlight, false)
            summary.problems > 0 -> Triple(LiveCrimson, summary.problems, false)
            else -> Triple(RelayEmerald, summary.confirmed, true)
        }
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f),
            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f)),
            tonalElevation = 4.dp,
            shadowElevation = 4.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isConfirmedCheck) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = stringResource(R.string.delivery_queue_title),
                        tint = accentColor,
                        modifier = Modifier.size(14.dp)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                }
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelMedium.merge(TabularNumeralStyle),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

/**
 * Activity overlay showing all tracked outgoing operations, per-relay confirmation status,
 * explicit Retry buttons for failed/partial relays, and Dismiss / Clear Done actions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OutgoingDeliverySheet(
    operations: List<DeliveryOperation>,
    summary: DeliverySummary,
    onRetry: (String) -> Unit,
    onDismissOperation: (String) -> Unit,
    onDismissConfirmed: () -> Unit,
    onClose: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onClose,
        containerColor = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.delivery_queue_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (summary.confirmed > 0) {
                    TextButton(onClick = onDismissConfirmed) {
                        Text(stringResource(R.string.delivery_clear_done))
                    }
                }
                IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = null)
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(10.dp))

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(operations, key = { "${it.key}:${it.seq}" }) { op ->
                    DeliveryOperationCard(
                        operation = op,
                        onRetry = { onRetry(op.key) },
                        onDismiss = { onDismissOperation(op.key) }
                    )
                }
            }
        }
    }
}

@Composable
private fun DeliveryOperationCard(
    operation: DeliveryOperation,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    val actionLabel = stringResource(
        when (operation.action) {
            CommunityAction.FOLLOW_SET -> R.string.delivery_action_follow
            CommunityAction.RELAY_LIST -> R.string.delivery_action_relay_list
            CommunityAction.MUTE_LIST -> R.string.delivery_action_mute_list
            CommunityAction.COMMENT -> R.string.delivery_action_comment
            CommunityAction.REACTION -> R.string.delivery_action_reaction
            CommunityAction.LIVE_CHAT -> R.string.delivery_action_live_chat
            CommunityAction.PLAYLIST -> R.string.delivery_action_playlist
            CommunityAction.DELETION -> R.string.delivery_action_deletion
            CommunityAction.PROFILE -> R.string.delivery_action_profile
            CommunityAction.VIDEO -> R.string.delivery_action_video
            CommunityAction.REPORT -> R.string.delivery_action_report
            CommunityAction.OTHER -> R.string.delivery_action_other
        }
    )

    val (phaseLabel, phaseColor) = when (operation.phase) {
        OperationPhase.Signing -> stringResource(R.string.delivery_signing) to NostubeViolet
        OperationPhase.Sending -> stringResource(R.string.delivery_sending) to NostubeViolet
        OperationPhase.Confirmed -> stringResource(R.string.delivery_confirmed) to RelayEmerald
        OperationPhase.PartialFailure -> stringResource(R.string.delivery_partial) to RelayAmber
        OperationPhase.Failed -> stringResource(R.string.delivery_failed) to LiveCrimson
        is OperationPhase.Rejected -> stringResource(R.string.delivery_rejected) to LiveCrimson
        OperationPhase.Timeout -> stringResource(R.string.delivery_timeout) to LiveCrimson
        OperationPhase.Cancelled -> stringResource(R.string.delivery_cancelled) to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(phaseColor.copy(alpha = 0.16f))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = phaseLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = phaseColor
                    )
                }
                Spacer(Modifier.weight(1f))
                if (operation.unresolvedCount() > 0 && operation.signedEvent != null && !operation.isInFlight) {
                    OutlinedButton(
                        onClick = onRetry,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.delivery_retry),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
                if (!operation.isInFlight) {
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            if (operation.relays.isNotEmpty()) {
                Text(
                    text = stringResource(
                        R.string.delivery_relays_confirmed,
                        operation.confirmedCount(),
                        operation.relays.size
                    ),
                    style = MaterialTheme.typography.labelSmall.merge(TabularNumeralStyle),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    operation.relays.forEach { relay ->
                        val (dotColor, outcomeText) = when (val st = relay.state) {
                            RelayDeliveryState.Pending -> NostubeViolet to "…"
                            RelayDeliveryState.Confirmed -> RelayEmerald to "OK"
                            RelayDeliveryState.Timeout -> LiveCrimson to stringResource(R.string.delivery_timeout)
                            is RelayDeliveryState.Rejected -> LiveCrimson to truncateOutcome(st.reason)
                            is RelayDeliveryState.Failed -> LiveCrimson to truncateOutcome(st.reason)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                            Text(
                                text = DeliveryTracker.stripRelayHost(relay.relayUrl),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = outcomeText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (relay.state.isConfirmed()) RelayEmerald
                                else if (relay.state.isPending()) MaterialTheme.colorScheme.onSurfaceVariant
                                else LiveCrimson,
                                maxLines = 1
                            )
                        }
                    }
                }
            } else if (operation.phase is OperationPhase.Rejected) {
                Text(
                    text = operation.phase.reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = LiveCrimson,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun truncateOutcome(raw: String, maxChars: Int = 28): String {
    val clean = raw.trim()
    return if (clean.length <= maxChars) clean else clean.take(maxChars - 1) + "…"
}
