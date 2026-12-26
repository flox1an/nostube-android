package be.nostu.android.ui.components
import androidx.compose.ui.res.stringResource
import be.nostu.android.R

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import be.nostu.android.core.nostr.ChatImages
import be.nostu.android.core.nostr.Nip19
import be.nostu.android.core.nostr.Nip71Parser
import be.nostu.android.core.nostr.NostrEntity
import be.nostu.android.core.nostr.ProfileMetadata
import be.nostu.android.core.nostr.TrustScoreDetail
import be.nostu.android.core.nostr.VideoComment
import be.nostu.android.core.nostr.VideoItem
import be.nostu.android.ui.theme.NostubeViolet

data class ThreadedCommentRow(
    val comment: VideoComment,
    val isReply: Boolean
)

fun buildThreadedComments(comments: List<VideoComment>): List<ThreadedCommentRow> {
    val byId = comments.associateBy { it.id }
    val repliesByRoot = LinkedHashMap<String, MutableList<VideoComment>>()
    val topLevel = mutableListOf<VideoComment>()

    fun findRootParent(c: VideoComment): String? {
        var parentId = c.replyToId ?: return null
        var depth = 0
        while (depth < 8) {
            val parent = byId[parentId] ?: return null
            val grandParent = parent.replyToId
            if (grandParent == null || !byId.containsKey(grandParent)) return parent.id
            parentId = grandParent
            depth++
        }
        return parentId
    }

    for (comment in comments) {
        val rootId = findRootParent(comment)
        if (rootId != null) {
            repliesByRoot.getOrPut(rootId) { mutableListOf() }.add(comment)
        } else {
            topLevel.add(comment)
        }
    }

    val out = ArrayList<ThreadedCommentRow>(comments.size)
    for (root in topLevel.sortedByDescending { it.createdAt }) {
        out.add(ThreadedCommentRow(root, isReply = false))
        val replies = repliesByRoot[root.id]?.sortedBy { it.createdAt }.orEmpty()
        for (reply in replies) {
            out.add(ThreadedCommentRow(reply, isReply = true))
        }
    }
    return out
}

@Composable
fun CommentComposerBar(
    draft: String,
    onDraftChange: (String) -> Unit,
    replyTarget: VideoComment?,
    onCancelReply: () -> Unit,
    profiles: Map<String, ProfileMetadata>,
    canComment: Boolean,
    onPostComment: (text: String, replyTo: VideoComment?) -> Unit,
    onRequestSignIn: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (canComment) {
            replyTarget?.let { target ->
                val targetName = profiles[target.pubkey]?.bestName ?: Nip19.shortNpub(target.pubkey)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(NostubeViolet.copy(alpha = 0.14f))
                        .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Reply,
                        contentDescription = null,
                        tint = NostubeViolet,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.comments_replying_to, targetName),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                        color = NostubeViolet,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onCancelReply,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.comments_cancel_reply),
                            tint = NostubeViolet,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val replyName = replyTarget?.let {
                    profiles[it.pubkey]?.bestName ?: Nip19.shortNpub(it.pubkey)
                }
                OutlinedTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    placeholder = {
                        Text(if (replyName != null) stringResource(R.string.comments_reply_to, replyName) else stringResource(R.string.comments_write))
                    },
                    maxLines = 3,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = {
                        if (draft.isNotBlank()) {
                            onPostComment(draft, replyTarget)
                            onDraftChange("")
                            onCancelReply()
                        }
                    },
                    enabled = draft.isNotBlank(),
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = stringResource(R.string.comments_send),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        } else {
            Button(
                onClick = onRequestSignIn,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
            ) {
                Text(stringResource(R.string.comments_sign_in))
            }
        }
    }
}

@Composable
fun CommentRowItem(
    row: ThreadedCommentRow,
    profiles: Map<String, ProfileMetadata>,
    trustDetails: Map<String, TrustScoreDetail> = emptyMap(),
    videosById: Map<String, VideoItem> = emptyMap(),
    videosByCoord: Map<String, VideoItem> = emptyMap(),
    viewerPubkey: String? = null,
    hostPubkey: String? = null,
    followedPubkeys: Set<String> = emptySet(),
    chatImages: ChatImages = ChatImages.TRUSTED,
    canComment: Boolean,
    onReply: (VideoComment) -> Unit,
    onProfileClick: (String) -> Unit,
    onContentEntityClick: (NostrEntity) -> Unit,
    onRequestProfile: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val comment = row.comment
    val author = profiles[comment.pubkey]
    val authorName = author?.bestName ?: Nip19.shortNpub(comment.pubkey)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = if (row.isReply) 26.dp else 0.dp),
        verticalAlignment = Alignment.Top
    ) {
        if (row.isReply) {
            Box(
                modifier = Modifier
                    .padding(top = 4.dp, end = 8.dp)
                    .width(2.dp)
                    .height(34.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(NostubeViolet.copy(alpha = 0.45f))
            )
        }
        CreatorAvatar(
            pictureUrl = author?.picture,
            name = authorName,
            size = if (row.isReply) 28.dp else 34.dp,
            modifier = Modifier.clickable { onProfileClick(comment.pubkey) }
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = authorName,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .clickable { onProfileClick(comment.pubkey) }
                )
                TrustBadge(detail = trustDetails[comment.pubkey])
                Text(
                    text = Nip71Parser.formatRelativeTime(comment.createdAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            val commentText = remember(comment.content, chatImages) {
                chatMessageText(comment.content, chatImages)
            }
            if (commentText.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                NostrRichText(
                    text = commentText,
                    profiles = profiles,
                    videosById = videosById,
                    videosByCoord = videosByCoord,
                    onProfileClick = onProfileClick,
                    onContentEntityClick = onContentEntityClick,
                    onRequestProfile = onRequestProfile,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            ChatPictures(
                content = comment.content,
                authorPubkey = comment.pubkey,
                viewerPubkey = viewerPubkey,
                hostPubkey = hostPubkey,
                followedPubkeys = followedPubkeys,
                trustScore = trustDetails[comment.pubkey]?.score,
                setting = chatImages,
                modifier = Modifier.padding(top = 4.dp)
            )
            if (canComment) {
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onReply(comment) }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Reply,
                        contentDescription = stringResource(R.string.comments_reply),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = stringResource(R.string.comments_reply),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * Full-height Comments ModalBottomSheet (skipPartiallyExpanded = true) with:
 * - Threaded replies (NIP-22) with clear "Replying to @Author" indicator
 * - Rich Nostr text rendering (resolved `@DisplayName` mentions + clickable content links)
 * - Top-pinned composer so the Android IME keyboard never obscures input
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsBottomSheet(
    comments: List<VideoComment>,
    profiles: Map<String, ProfileMetadata>,
    trustDetails: Map<String, TrustScoreDetail> = emptyMap(),
    videosById: Map<String, VideoItem> = emptyMap(),
    videosByCoord: Map<String, VideoItem> = emptyMap(),
    viewerPubkey: String? = null,
    hostPubkey: String? = null,
    followedPubkeys: Set<String> = emptySet(),
    chatImages: ChatImages = ChatImages.TRUSTED,
    canComment: Boolean,
    onPostComment: (text: String, replyTo: VideoComment?) -> Unit,
    onProfileClick: (String) -> Unit,
    onContentEntityClick: (NostrEntity) -> Unit,
    onRequestProfile: (String) -> Unit,
    onRequestSignIn: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )
    var draft by remember { mutableStateOf("") }
    var replyTarget by remember { mutableStateOf<VideoComment?>(null) }

    val threadedRows = remember(comments) { buildThreadedComments(comments) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.78f)
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            Text(
                text = stringResource(R.string.watch_comments_count, comments.size),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(bottom = 10.dp)
            )

            // Composer pinned at the top — always visible immediately & never obscured by IME keyboard
            CommentComposerBar(
                draft = draft,
                onDraftChange = { draft = it },
                replyTarget = replyTarget,
                onCancelReply = { replyTarget = null },
                profiles = profiles,
                canComment = canComment,
                onPostComment = onPostComment,
                onRequestSignIn = onRequestSignIn
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (threadedRows.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.comments_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 20.dp)
                        )
                    }
                } else {
                    items(threadedRows, key = { it.comment.id }) { row ->
                        CommentRowItem(
                            row = row,
                            profiles = profiles,
                            trustDetails = trustDetails,
                            videosById = videosById,
                            videosByCoord = videosByCoord,
                            viewerPubkey = viewerPubkey,
                            hostPubkey = hostPubkey,
                            followedPubkeys = followedPubkeys,
                            chatImages = chatImages,
                            canComment = canComment,
                            onReply = { replyTarget = it },
                            onProfileClick = onProfileClick,
                            onContentEntityClick = onContentEntityClick,
                            onRequestProfile = onRequestProfile
                        )
                    }
                }
            }
        }
    }
}
