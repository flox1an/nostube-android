package be.nostu.android.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import be.nostu.android.R
import be.nostu.android.core.nostr.ChatImages
import be.nostu.android.core.nostr.LiveChatManager
import be.nostu.android.core.nostr.LiveChatMessage
import be.nostu.android.core.nostr.MuteListSnapshot
import be.nostu.android.core.nostr.Nip19
import be.nostu.android.core.nostr.Nip71Parser
import be.nostu.android.core.nostr.NostrEntity
import be.nostu.android.core.nostr.ProfileMetadata
import be.nostu.android.core.nostr.TrustScoreDetail
import be.nostu.android.core.nostr.VideoItem
import be.nostu.android.ui.theme.LightningGold
import be.nostu.android.ui.theme.TabularNumeralStyle
import kotlinx.coroutines.launch

@Composable
fun LiveChatPanel(
    liveChatManager: LiveChatManager,
    streamAddress: String,
    streamRelays: List<String>,
    profiles: Map<String, ProfileMetadata>,
    trustDetails: Map<String, TrustScoreDetail>,
    videosById: Map<String, VideoItem> = emptyMap(),
    videosByCoord: Map<String, VideoItem> = emptyMap(),
    viewerPubkey: String?,
    hostPubkey: String?,
    followedPubkeys: Set<String>,
    chatImages: ChatImages,
    muteList: MuteListSnapshot = MuteListSnapshot.EMPTY,
    canChat: Boolean,
    onProfileClick: (String) -> Unit,
    onContentEntityClick: (NostrEntity) -> Unit = {},
    onRequestProfile: (String) -> Unit,
    onRequestSignIn: () -> Unit,
    modifier: Modifier = Modifier
) {
    val rawMessages by produceState(initialValue = emptyList<LiveChatMessage>(), streamAddress, streamRelays) {
        liveChatManager.observeMessages(streamAddress, streamRelays).collect { value = it }
    }
    val messages = remember(rawMessages, muteList) {
        if (muteList.isEmpty) rawMessages else rawMessages.filterNot { muteList.isLiveChatMessageMuted(it) }
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var draft by remember(streamAddress) { mutableStateOf("") }
    var errorMsg by remember(streamAddress) { mutableStateOf<String?>(null) }
    var sending by remember(streamAddress) { mutableStateOf(false) }
    var hasUnseenNewMessages by remember(streamAddress) { mutableStateOf(false) }
    val requestedProfiles = remember(streamAddress) { mutableSetOf<String>() }
    val sendFailed = stringResource(R.string.live_chat_failed)
    val reversedMessages = remember(messages) { messages.asReversed() }
    val latestMessageId = messages.lastOrNull()?.id
    val isAtBottom by remember { derivedStateOf { listState.firstVisibleItemIndex <= 1 } }

    LaunchedEffect(isAtBottom) {
        if (isAtBottom) hasUnseenNewMessages = false
    }

    // Keep pinned to the newest message at the bottom unless the user scrolled up to read history.
    LaunchedEffect(latestMessageId) {
        if (reversedMessages.isEmpty()) return@LaunchedEffect
        if (listState.firstVisibleItemIndex <= 1) {
            listState.scrollToItem(0)
            hasUnseenNewMessages = false
        } else {
            hasUnseenNewMessages = true
        }
    }
    LaunchedEffect(messages.size, latestMessageId) {
        messages.asSequence()
            .map { it.pubkey }
            .filter { it !in profiles && requestedProfiles.add(it) }
            .forEach(onRequestProfile)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.live_chat_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
        if (reversedMessages.isEmpty()) {
            Text(
                text = stringResource(R.string.live_chat_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
            )
            Spacer(Modifier.weight(1f))
        } else {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                LazyColumn(
                    state = listState,
                    reverseLayout = true,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(reversedMessages, key = { it.id }) { message ->
                        LiveChatMessageRow(
                            message = message,
                            profiles = profiles,
                            trustDetails = trustDetails,
                            videosById = videosById,
                            videosByCoord = videosByCoord,
                            viewerPubkey = viewerPubkey,
                            hostPubkey = hostPubkey,
                            followedPubkeys = followedPubkeys,
                            chatImages = chatImages,
                            onProfileClick = onProfileClick,
                            onContentEntityClick = onContentEntityClick,
                            onRequestProfile = onRequestProfile
                        )
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = hasUnseenNewMessages && !isAtBottom,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp)
                ) {
                    Surface(
                        onClick = {
                            hasUnseenNewMessages = false
                            scope.launch { listState.animateScrollToItem(0) }
                        },
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        tonalElevation = 4.dp,
                        shadowElevation = 4.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowDownward,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = stringResource(R.string.live_chat_new_messages),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }

        errorMsg?.let { error ->
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        if (canChat) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = { Text(stringResource(R.string.live_chat_placeholder)) },
                    maxLines = 3,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = {
                        val text = draft
                        if (text.isBlank() || sending) return@IconButton
                        sending = true
                        errorMsg = null
                        scope.launch {
                            liveChatManager.sendMessage(streamAddress, text, streamRelays)
                                .onSuccess {
                                    draft = ""
                                    sending = false
                                    if (reversedMessages.isNotEmpty()) {
                                        listState.animateScrollToItem(0)
                                    }
                                }
                                .onFailure { t ->
                                    sending = false
                                    errorMsg = t.message ?: sendFailed
                                }
                        }
                    },
                    enabled = draft.isNotBlank() && !sending,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = stringResource(R.string.live_chat_send),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        } else {
            Button(
                onClick = onRequestSignIn,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(stringResource(R.string.live_chat_sign_in))
            }
        }
    }
}

@Composable
private fun LiveChatMessageRow(
    message: LiveChatMessage,
    profiles: Map<String, ProfileMetadata>,
    trustDetails: Map<String, TrustScoreDetail>,
    videosById: Map<String, VideoItem>,
    videosByCoord: Map<String, VideoItem>,
    viewerPubkey: String?,
    hostPubkey: String?,
    followedPubkeys: Set<String>,
    chatImages: ChatImages,
    onProfileClick: (String) -> Unit,
    onContentEntityClick: (NostrEntity) -> Unit,
    onRequestProfile: (String) -> Unit
) {
    val authorName = profiles[message.pubkey]?.bestName ?: Nip19.shortNpub(message.pubkey)
    val isZap = message.zapAmountSats != null
    val rowModifier = if (isZap) {
        val shape = RoundedCornerShape(10.dp)
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(LightningGold.copy(alpha = 0.12f))
            .border(1.dp, LightningGold.copy(alpha = 0.45f), shape)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    } else {
        Modifier.fillMaxWidth()
    }

    Column(modifier = rowModifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = authorName,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { onProfileClick(message.pubkey) }
            )
            TrustBadge(detail = trustDetails[message.pubkey])
            message.zapAmountSats?.let { sats ->
                Text(
                    text = "⚡ ${stringResource(R.string.live_chat_zap, sats)}",
                    style = MaterialTheme.typography.labelSmall.merge(TabularNumeralStyle),
                    fontWeight = FontWeight.SemiBold,
                    color = LightningGold
                )
            }
            Text(
                text = Nip71Parser.formatRelativeTime(message.createdAt),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (message.content.isNotBlank()) {
            val bodyText = remember(message.content, chatImages) {
                chatMessageText(message.content, chatImages)
            }
            if (bodyText.isNotBlank()) {
                NostrRichText(
                    text = bodyText,
                    profiles = profiles,
                    videosById = videosById,
                    videosByCoord = videosByCoord,
                    onProfileClick = onProfileClick,
                    onContentEntityClick = onContentEntityClick,
                    onRequestProfile = onRequestProfile,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            ChatPictures(
                content = message.content,
                authorPubkey = message.pubkey,
                viewerPubkey = viewerPubkey,
                hostPubkey = hostPubkey,
                followedPubkeys = followedPubkeys,
                trustScore = trustDetails[message.pubkey]?.score,
                setting = chatImages,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}
