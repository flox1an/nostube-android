package be.nostu.android.ui.components
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import be.nostu.android.R

import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import be.nostu.android.core.nostr.DefaultNosTubeConfig
import be.nostu.android.core.nostr.Nip71Parser
import be.nostu.android.core.nostr.NwcConnection
import be.nostu.android.core.nostr.ProfileMetadata
import be.nostu.android.core.nostr.RelayPool
import be.nostu.android.core.nostr.SignerManager
import be.nostu.android.core.nostr.VideoItem
import be.nostu.android.core.nostr.ZapManager
import be.nostu.android.player.PlaybackProgress
import be.nostu.android.ui.theme.LightningGold
import be.nostu.android.ui.theme.ObsidianGround
import be.nostu.android.ui.theme.TabularNumeralStyle
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ZapBottomSheet(
    video: VideoItem,
    recipientProfile: ProfileMetadata?,
    zapManager: ZapManager,
    signerManager: SignerManager,
    nwcUri: String = "",
    relayPool: RelayPool? = null,
    relays: List<String>,
    resolveRelays: (suspend () -> List<String>)? = null,
    /** Collected here, so the caller does not recompose with the playback position. */
    progressFlow: StateFlow<PlaybackProgress>,
    isPlayingVideo: Boolean = false,
    onZapInvoiceCreated: (bolt11: String, amountSats: Long, usedRelays: List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val playback by progressFlow.collectAsState()
    val currentTimestampSeconds = if (isPlayingVideo) playback.positionMs / 1000L else null
    var selectedAmount by remember { mutableLongStateOf(100L) }
    var comment by remember { mutableStateOf("") }
    var pinToTimestamp by remember(currentTimestampSeconds) { mutableStateOf(currentTimestampSeconds != null && currentTimestampSeconds > 0L) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var generatedBolt11 by remember { mutableStateOf<String?>(null) }
    var copiedNotice by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Bolt, null, tint = LightningGold, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(
                        text = stringResource(R.string.zap_recipient, recipientProfile?.bestName ?: stringResource(R.string.zap_creator)),
                        style = MaterialTheme.typography.titleLarge
                    )
                    recipientProfile?.lud16?.let { addr ->
                        Text(
                            text = addr,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DefaultNosTubeConfig.ZAP_PRESET_AMOUNTS.forEach { amount ->
                    FilterChip(
                        selected = selectedAmount == amount,
                        onClick = { selectedAmount = amount },
                        label = {
                            Text(
                                text = pluralStringResource(R.plurals.zap_sats, amount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), amount),
                                style = MaterialTheme.typography.labelLarge.merge(TabularNumeralStyle)
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = LightningGold,
                            selectedLabelColor = ObsidianGround
                        )
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            OutlinedTextField(
                value = comment,
                onValueChange = { comment = it },
                label = { Text(stringResource(R.string.zap_note)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (currentTimestampSeconds != null && currentTimestampSeconds > 0L) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.zap_pin_timeline, Nip71Parser.formatDuration(currentTimestampSeconds)),
                        style = MaterialTheme.typography.bodySmall.merge(TabularNumeralStyle),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Switch(checked = pinToTimestamp, onCheckedChange = { pinToTimestamp = it })
                }
            }

            errorMsg?.let { err ->
                Spacer(Modifier.height(10.dp))
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            generatedBolt11?.let { bolt11 ->
                Spacer(Modifier.height(14.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.zap_pending_payment),
                            style = MaterialTheme.typography.labelMedium,
                            color = LightningGold
                        )
                        Text(
                            text = bolt11,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("bolt11", bolt11)))
                                        copiedNotice = true
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(if (copiedNotice) R.string.zap_copied else R.string.zap_copy_invoice))
                            }
                            Button(
                                onClick = { zapManager.openLightningWallet(context, bolt11) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = LightningGold,
                                    contentColor = ObsidianGround
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.zap_open_wallet))
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            Button(
                onClick = {
                    val profile = recipientProfile
                    if (profile == null || profile.lud16.isNullOrBlank()) {
                        errorMsg = context.getString(R.string.zap_no_address)
                        return@Button
                    }
                    isLoading = true
                    errorMsg = null
                    scope.launch {
                        val targetRelays = runCatching { resolveRelays?.invoke() }
                            .getOrNull()
                            ?.takeIf { it.isNotEmpty() }
                            ?: relays
                        val res = zapManager.createZapInvoice(
                            recipientProfile = profile,
                            video = video,
                            amountSats = selectedAmount,
                            comment = comment,
                            relays = targetRelays,
                            signerManager = signerManager,
                            timestampSeconds = if (pinToTimestamp) currentTimestampSeconds else null
                        )
                        res.onSuccess { outcome ->
                            generatedBolt11 = outcome.bolt11
                            onZapInvoiceCreated(outcome.bolt11, selectedAmount, targetRelays)
                            val nwc = NwcConnection.parse(nwcUri)
                            if (nwc != null && relayPool != null) {
                                zapManager.payInvoiceViaNwc(nwcUri, outcome.bolt11, relayPool)
                                    .onSuccess { onDismiss() }
                                    .onFailure { t ->
                                        isLoading = false
                                        errorMsg = t.message ?: context.getString(R.string.zap_failed)
                                    }
                            } else {
                                isLoading = false
                                if (zapManager.openLightningWallet(context, outcome.bolt11)) {
                                    onDismiss()
                                }
                            }
                        }.onFailure { t ->
                            isLoading = false
                            errorMsg = t.message ?: context.getString(R.string.zap_failed)
                        }
                    }
                },
                enabled = !isLoading,
                colors = ButtonDefaults.buttonColors(
                    containerColor = LightningGold,
                    contentColor = ObsidianGround
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), color = ObsidianGround, strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Rounded.Bolt, null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(pluralStringResource(R.plurals.zap_send_sats, selectedAmount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), selectedAmount), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
