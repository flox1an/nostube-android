package be.nostu.android.ui.screens
import androidx.compose.ui.res.stringResource
import be.nostu.android.R

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.ExoPlayer
import be.nostu.android.core.nostr.Nip19
import be.nostu.android.core.nostr.Nip71Parser
import be.nostu.android.core.nostr.NostrEntity
import be.nostu.android.core.nostr.ProfileMetadata
import be.nostu.android.core.nostr.TimelineZap
import be.nostu.android.core.nostr.TrustScoreDetail
import be.nostu.android.core.nostr.ChatImages
import be.nostu.android.core.nostr.MuteListSnapshot
import be.nostu.android.core.nostr.VideoComment
import be.nostu.android.core.nostr.VideoItem
import be.nostu.android.player.PlaybackProgress
import be.nostu.android.player.PlayerUiState
import be.nostu.android.ui.components.CommentComposerBar
import be.nostu.android.core.nostr.LiveChatManager
import be.nostu.android.ui.components.CommentRowItem
import be.nostu.android.ui.components.LiveChatPanel
import be.nostu.android.ui.components.CreatorAvatar
import be.nostu.android.ui.components.HeartLikeButton
import be.nostu.android.ui.components.LikeButtonStyle
import be.nostu.android.ui.components.NosTubeScrollableTabRow
import be.nostu.android.ui.components.NosTubeTab
import be.nostu.android.ui.components.NosTubeTabRow
import be.nostu.android.ui.components.ThreadedCommentRow
import be.nostu.android.ui.components.TrustBadge
import be.nostu.android.ui.components.VideoPlayerSurface
import be.nostu.android.ui.components.buildThreadedComments
import be.nostu.android.ui.theme.LightningGold
import be.nostu.android.ui.theme.ObsidianGround
import be.nostu.android.ui.theme.ProjectionVermilion
import be.nostu.android.ui.theme.TabularNumeralStyle
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.StateFlow

private enum class WatchTab { UP_NEXT, COMMENTS, CHAPTERS, INFO }

/**
 * Watch experience for NosTube Android.
 * Adapts to Phone (16:9 top player + compact header + tabbed Up Next / Comments / Chapters / Info),
 * Landscape Fullscreen (edge-to-edge player), and Tablet (2-column split layout).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchScreen(
    exoPlayer: ExoPlayer,
    state: PlayerUiState,
    progressFlow: StateFlow<PlaybackProgress>,
    profiles: Map<String, ProfileMetadata>,
    trustDetails: Map<String, TrustScoreDetail> = emptyMap(),
    videosById: Map<String, VideoItem> = emptyMap(),
    videosByCoord: Map<String, VideoItem> = emptyMap(),
    relatedVideos: List<VideoItem>,
    timelineZaps: List<TimelineZap> = emptyList(),
    comments: List<VideoComment> = emptyList(),
    viewerPubkey: String? = null,
    followedPubkeys: Set<String> = emptySet(),
    chatImages: ChatImages = ChatImages.TRUSTED,
    muteList: MuteListSnapshot = MuteListSnapshot.EMPTY,
    liveChatManager: LiveChatManager? = null,
    canComment: Boolean = false,
    isLiked: Boolean = false,
    canLike: Boolean = true,
    isSubscribed: Boolean,
    isWatchLater: Boolean,
    isDownloaded: Boolean,
    isTablet: Boolean,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeekToLiveEdge: () -> Unit = {},
    onMinimize: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onEnterPip: () -> Unit,
    onToggleCaptions: () -> Unit,
    onSelectVariant: (Int) -> Unit,
    onSetSpeed: (Float) -> Unit,
    onRetry: () -> Unit,
    onChannelClick: (String) -> Unit,
    onToggleSubscribe: () -> Unit,
    onLike: () -> Unit,
    onOpenZap: () -> Unit,
    onPostComment: (text: String, replyTo: VideoComment?) -> Unit = { _, _ -> },
    onContentEntityClick: (NostrEntity) -> Unit = {},
    onRequestProfile: (String) -> Unit = {},
    onRequestSignIn: () -> Unit = {},
    onToggleWatchLater: () -> Unit,
    onDownload: () -> Unit,
    onShare: () -> Unit,
    /** The signed-in user is the author of the playing video. */
    canDelete: Boolean = false,
    onDelete: (deleteBlobs: Boolean) -> Unit = {},
    onSelectRelated: (VideoItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val video = state.activeVideo ?: return
    val progress by progressFlow.collectAsStateWithLifecycle()
    val creatorPubkey = video.creatorPubkey
    val creator = profiles[creatorPubkey]
    var showQualitySheet by remember { mutableStateOf(false) }

    val pinnedZaps = remember(timelineZaps) { timelineZaps.filter { it.timestampSeconds != null } }
    val threadedComments = remember(comments) { buildThreadedComments(comments) }
    var commentDraft by remember(video.id) { mutableStateOf("") }
    var replyTarget by remember(video.id) { mutableStateOf<VideoComment?>(null) }

    val hasInfo = video.description.isNotBlank() || video.hashtags.isNotEmpty() || pinnedZaps.isNotEmpty()
    val availableTabs = buildList {
        if (!isTablet) add(WatchTab.UP_NEXT to stringResource(R.string.watch_up_next))
        add(WatchTab.COMMENTS to if (comments.isNotEmpty()) stringResource(R.string.watch_comments_count, comments.size) else stringResource(R.string.watch_comments))
        if (video.chapters.isNotEmpty()) add(WatchTab.CHAPTERS to stringResource(R.string.watch_chapters))
        if (hasInfo) add(WatchTab.INFO to stringResource(R.string.watch_info))
    }

    var selectedTab by remember(video.id) { mutableStateOf<WatchTab?>(null) }
    val activeTab = selectedTab?.takeIf { t -> availableTabs.any { it.first == t } }
        ?: availableTabs.firstOrNull()?.first
        ?: WatchTab.COMMENTS

    val currentPosSec = progress.positionMs / 1000L

    if (state.isFullscreen) {
        VideoPlayerSurface(
            exoPlayer = exoPlayer,
            state = state,
            progress = progress,
            timelineZaps = timelineZaps,
            profiles = profiles,
            onTogglePlayPause = onTogglePlayPause,
            onSeekTo = onSeekTo,
            onSeekBy = onSeekBy,
            onSeekToLiveEdge = onSeekToLiveEdge,
            onMinimize = onMinimize,
            onToggleFullscreen = onToggleFullscreen,
            onEnterPip = onEnterPip,
            onToggleCaptions = onToggleCaptions,
            onOpenSettings = { showQualitySheet = true },
            onRetry = onRetry,
            modifier = modifier.fillMaxSize()
        )
    } else {
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            if (isTablet) {
                Row(modifier = Modifier.fillMaxSize()) {
                    Column(modifier = Modifier.weight(0.64f).fillMaxHeight()) {
                        VideoPlayerSurface(
                            exoPlayer = exoPlayer,
                            state = state,
                            progress = progress,
                            timelineZaps = timelineZaps,
                            profiles = profiles,
                            onTogglePlayPause = onTogglePlayPause,
                            onSeekTo = onSeekTo,
                            onSeekBy = onSeekBy,
                            onSeekToLiveEdge = onSeekToLiveEdge,
                            onMinimize = onMinimize,
                            onToggleFullscreen = onToggleFullscreen,
                            onEnterPip = onEnterPip,
                            onToggleCaptions = onToggleCaptions,
                            onOpenSettings = { showQualitySheet = true },
                            onRetry = onRetry,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                        )
                        WatchBodyContent(
                            video = video,
                            creatorPubkey = creatorPubkey,
                            creator = creator,
                            currentPosSec = currentPosSec,
                            availableTabs = availableTabs,
                            activeTab = activeTab,
                            onSelectTab = { selectedTab = it },
                            relatedVideos = relatedVideos,
                            pinnedZaps = pinnedZaps,
                            threadedComments = threadedComments,
                            profiles = profiles,
                            trustDetails = trustDetails,
                            videosById = videosById,
                            videosByCoord = videosByCoord,
                            viewerPubkey = viewerPubkey,
                            followedPubkeys = followedPubkeys,
                            chatImages = chatImages,
                            muteList = muteList,
                            liveChatManager = liveChatManager,
                            canComment = canComment,
                            isLiked = isLiked,
                            canLike = canLike,
                            isSubscribed = isSubscribed,
                            isWatchLater = isWatchLater,
                            isDownloaded = isDownloaded,
                            commentDraft = commentDraft,
                            onCommentDraftChange = { commentDraft = it },
                            replyTarget = replyTarget,
                            onReplyTargetChange = { replyTarget = it },
                            onChannelClick = onChannelClick,
                            onToggleSubscribe = onToggleSubscribe,
                            onLike = onLike,
                            onOpenZap = onOpenZap,
                            onToggleWatchLater = onToggleWatchLater,
                            onDownload = onDownload,
                            onShare = onShare,
                            canDelete = canDelete,
                            onDelete = onDelete,
                            onPostComment = onPostComment,
                            onRequestSignIn = onRequestSignIn,
                            onContentEntityClick = onContentEntityClick,
                            onRequestProfile = onRequestProfile,
                            onSeekToSeconds = { sec -> onSeekTo(sec * 1000L) },
                            onSelectRelated = onSelectRelated,
                            modifier = Modifier.weight(1f).imePadding()
                        )
                    }
                    // Tablet right pane: Up Next
                    LazyColumn(
                        contentPadding = PaddingValues(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .weight(0.36f)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    ) {
                        item {
                            Text(stringResource(R.string.watch_up_next), style = MaterialTheme.typography.titleMedium)
                        }
                        items(relatedVideos, key = { it.id }) { related ->
                            CompactRelatedVideoRow(
                                video = related,
                                profile = profiles[related.creatorPubkey],
                                onClick = { onSelectRelated(related) }
                            )
                        }
                    }
                }
            } else {
                // Phone layout: pinned 16:9 player at top + compact header + clean tabs below
                Column(modifier = Modifier.fillMaxSize()) {
                    VideoPlayerSurface(
                        exoPlayer = exoPlayer,
                        state = state,
                        progress = progress,
                        timelineZaps = timelineZaps,
                        profiles = profiles,
                        onTogglePlayPause = onTogglePlayPause,
                        onSeekTo = onSeekTo,
                        onSeekBy = onSeekBy,
                        onSeekToLiveEdge = onSeekToLiveEdge,
                        onMinimize = onMinimize,
                        onToggleFullscreen = onToggleFullscreen,
                        onEnterPip = onEnterPip,
                        onToggleCaptions = onToggleCaptions,
                        onOpenSettings = { showQualitySheet = true },
                        onRetry = onRetry,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                    )
                    WatchBodyContent(
                        video = video,
                        creatorPubkey = creatorPubkey,
                        creator = creator,
                        currentPosSec = currentPosSec,
                        availableTabs = availableTabs,
                        activeTab = activeTab,
                        onSelectTab = { selectedTab = it },
                        relatedVideos = relatedVideos,
                        pinnedZaps = pinnedZaps,
                        threadedComments = threadedComments,
                        profiles = profiles,
                        trustDetails = trustDetails,
                        videosById = videosById,
                        videosByCoord = videosByCoord,
                        viewerPubkey = viewerPubkey,
                        followedPubkeys = followedPubkeys,
                        chatImages = chatImages,
                        muteList = muteList,
                        liveChatManager = liveChatManager,
                        canComment = canComment,
                        isLiked = isLiked,
                        canLike = canLike,
                        isSubscribed = isSubscribed,
                        isWatchLater = isWatchLater,
                        isDownloaded = isDownloaded,
                        commentDraft = commentDraft,
                        onCommentDraftChange = { commentDraft = it },
                        replyTarget = replyTarget,
                        onReplyTargetChange = { replyTarget = it },
                        onChannelClick = onChannelClick,
                        onToggleSubscribe = onToggleSubscribe,
                        onLike = onLike,
                        onOpenZap = onOpenZap,
                        onToggleWatchLater = onToggleWatchLater,
                        onDownload = onDownload,
                        onShare = onShare,
                        canDelete = canDelete,
                        onDelete = onDelete,
                        onPostComment = onPostComment,
                        onRequestSignIn = onRequestSignIn,
                        onContentEntityClick = onContentEntityClick,
                        onRequestProfile = onRequestProfile,
                        onSeekToSeconds = { sec -> onSeekTo(sec * 1000L) },
                        onSelectRelated = onSelectRelated,
                        modifier = Modifier.weight(1f).imePadding()
                    )
                }
            }
        }
    }

    // Quality & Playback Speed Modal Sheet
    if (showQualitySheet) {
        ModalBottomSheet(
            onDismissRequest = { showQualitySheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
            ) {
                Text(stringResource(R.string.watch_playback_quality), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                video.variants.forEachIndexed { idx, variant ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                onSelectVariant(idx)
                                showQualitySheet = false
                            }
                            .padding(vertical = 12.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (variant.isHls) stringResource(R.string.watch_adaptive_hls, variant.qualityLabel) else variant.qualityLabel,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        if (idx == state.selectedVariantIndex) {
                            Icon(Icons.Rounded.Check, null, tint = ProjectionVermilion)
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(stringResource(R.string.watch_playback_speed), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)) { speed ->
                        val active = state.playbackSpeed == speed
                        AssistChip(
                            onClick = {
                                onSetSpeed(speed)
                                showQualitySheet = false
                            },
                            label = {
                                Text(
                                    text = "${speed}x",
                                    color = if (active) ProjectionVermilion else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchBodyContent(
    video: VideoItem,
    creatorPubkey: String,
    creator: ProfileMetadata?,
    currentPosSec: Long,
    availableTabs: List<Pair<WatchTab, String>>,
    activeTab: WatchTab,
    onSelectTab: (WatchTab) -> Unit,
    relatedVideos: List<VideoItem>,
    pinnedZaps: List<TimelineZap>,
    threadedComments: List<ThreadedCommentRow>,
    profiles: Map<String, ProfileMetadata>,
    trustDetails: Map<String, TrustScoreDetail>,
    videosById: Map<String, VideoItem>,
    videosByCoord: Map<String, VideoItem>,
    viewerPubkey: String?,
    followedPubkeys: Set<String>,
    chatImages: ChatImages,
    muteList: MuteListSnapshot,
    liveChatManager: LiveChatManager?,
    canComment: Boolean,
    isLiked: Boolean,
    canLike: Boolean,
    isSubscribed: Boolean,
    isWatchLater: Boolean,
    isDownloaded: Boolean,
    commentDraft: String,
    onCommentDraftChange: (String) -> Unit,
    replyTarget: VideoComment?,
    onReplyTargetChange: (VideoComment?) -> Unit,
    onChannelClick: (String) -> Unit,
    onToggleSubscribe: () -> Unit,
    onLike: () -> Unit,
    onOpenZap: () -> Unit,
    onToggleWatchLater: () -> Unit,
    onDownload: () -> Unit,
    onShare: () -> Unit,
    canDelete: Boolean,
    onDelete: (deleteBlobs: Boolean) -> Unit,
    onPostComment: (text: String, replyTo: VideoComment?) -> Unit,
    onRequestSignIn: () -> Unit,
    onContentEntityClick: (NostrEntity) -> Unit,
    onRequestProfile: (String) -> Unit,
    onSeekToSeconds: (Long) -> Unit,
    onSelectRelated: (VideoItem) -> Unit,
    modifier: Modifier = Modifier
) {
    if (video.liveStreamAddress != null && liveChatManager != null) {
        Column(modifier = modifier) {
            LiveStreamHeaderSection(
                video = video,
                creatorPubkey = creatorPubkey,
                creator = creator,
                creatorTrustDetail = trustDetails[creatorPubkey],
                isSubscribed = isSubscribed,
                onChannelClick = { onChannelClick(creatorPubkey) },
                onToggleSubscribe = onToggleSubscribe,
                onOpenZap = onOpenZap,
                onShare = onShare
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            LiveChatPanel(
                liveChatManager = liveChatManager,
                streamAddress = video.liveStreamAddress,
                streamRelays = video.liveRelays,
                profiles = profiles,
                trustDetails = trustDetails,
                videosById = videosById,
                videosByCoord = videosByCoord,
                viewerPubkey = viewerPubkey,
                hostPubkey = creatorPubkey,
                followedPubkeys = followedPubkeys,
                chatImages = chatImages,
                muteList = muteList,
                canChat = canComment,
                onProfileClick = onChannelClick,
                onContentEntityClick = onContentEntityClick,
                onRequestProfile = onRequestProfile,
                onRequestSignIn = onRequestSignIn,
                modifier = Modifier.weight(1f)
            )
        }
    } else {
        LazyColumn(
            modifier = modifier,
            contentPadding = PaddingValues(bottom = 32.dp)
        ) {
            item {
                WatchHeaderSection(
                    video = video,
                    creator = creator,
                    creatorTrustDetail = trustDetails[creatorPubkey],
                    isLiked = isLiked,
                    canLike = canLike,
                    isSubscribed = isSubscribed,
                    isWatchLater = isWatchLater,
                    isDownloaded = isDownloaded,
                    onChannelClick = { onChannelClick(creatorPubkey) },
                    onToggleSubscribe = onToggleSubscribe,
                    onLike = onLike,
                    onOpenZap = onOpenZap,
                    onToggleWatchLater = onToggleWatchLater,
                    onDownload = onDownload,
                    onShare = onShare,
                    canDelete = canDelete,
                    onDelete = onDelete
                )
            }
            item {
                WatchTabsBar(
                    availableTabs = availableTabs,
                    activeTab = activeTab,
                    onSelectTab = onSelectTab
                )
            }
            watchTabContent(
                activeTab = activeTab,
                video = video,
                currentPosSec = currentPosSec,
                relatedVideos = relatedVideos,
                pinnedZaps = pinnedZaps,
                threadedComments = threadedComments,
                profiles = profiles,
                trustDetails = trustDetails,
                videosById = videosById,
                videosByCoord = videosByCoord,
                viewerPubkey = viewerPubkey,
                followedPubkeys = followedPubkeys,
                chatImages = chatImages,
                canComment = canComment,
                commentDraft = commentDraft,
                onCommentDraftChange = onCommentDraftChange,
                replyTarget = replyTarget,
                onReplyTargetChange = onReplyTargetChange,
                onPostComment = onPostComment,
                onRequestSignIn = onRequestSignIn,
                onChannelClick = onChannelClick,
                onContentEntityClick = onContentEntityClick,
                onRequestProfile = onRequestProfile,
                onSeekToSeconds = onSeekToSeconds,
                onSelectRelated = onSelectRelated
            )
        }
    }
}

@Composable
private fun LiveStreamHeaderSection(
    video: VideoItem,
    creatorPubkey: String,
    creator: ProfileMetadata?,
    creatorTrustDetail: TrustScoreDetail?,
    isSubscribed: Boolean,
    onChannelClick: () -> Unit,
    onToggleSubscribe: () -> Unit,
    onOpenZap: () -> Unit,
    onShare: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .background(ProjectionVermilion, RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = stringResource(R.string.live_badge),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White
                )
            }
            Text(
                text = video.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onChannelClick),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CreatorAvatar(
                    pictureUrl = creator?.picture,
                    name = creator?.bestName ?: Nip19.shortNpub(creatorPubkey),
                    size = 30.dp
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = creator?.bestName ?: Nip19.shortNpub(creatorPubkey),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.width(4.dp))
                TrustBadge(detail = creatorTrustDetail)
            }
            Button(
                onClick = onToggleSubscribe,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isSubscribed) MaterialTheme.colorScheme.surfaceContainerHigh else ProjectionVermilion,
                    contentColor = if (isSubscribed) MaterialTheme.colorScheme.onSurface else Color.White
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Text(
                    stringResource(if (isSubscribed) R.string.watch_following else R.string.watch_follow),
                    style = MaterialTheme.typography.labelMedium
                )
            }
            IconButton(onClick = onOpenZap, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.Bolt, contentDescription = stringResource(R.string.watch_zap))
            }
            IconButton(onClick = onShare, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.watch_share))
            }
        }
    }
}

@Composable
private fun WatchHeaderSection(
    video: VideoItem,
    creator: ProfileMetadata?,
    creatorTrustDetail: TrustScoreDetail? = null,
    isLiked: Boolean,
    canLike: Boolean,
    isSubscribed: Boolean,
    isWatchLater: Boolean,
    isDownloaded: Boolean,
    onChannelClick: () -> Unit,
    onToggleSubscribe: () -> Unit,
    onLike: () -> Unit,
    onOpenZap: () -> Unit,
    onToggleWatchLater: () -> Unit,
    onDownload: () -> Unit,
    onShare: () -> Unit,
    canDelete: Boolean,
    onDelete: (deleteBlobs: Boolean) -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var deleteBlobs by remember { mutableStateOf(true) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)
    ) {
        Text(
            text = video.title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(4.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = Nip71Parser.formatRelativeTime(video.publishedAt),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (video.zapTotalSats > 0L) {
                Text(
                    text = "· ⚡ ${Nip71Parser.formatSats(video.zapTotalSats)}",
                    style = MaterialTheme.typography.labelSmall.merge(TabularNumeralStyle),
                    color = LightningGold
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // Creator row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onChannelClick),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CreatorAvatar(
                    pictureUrl = creator?.picture,
                    name = creator?.bestName ?: Nip19.shortNpub(video.pubkey),
                    size = 38.dp
                )
                Spacer(Modifier.width(10.dp))
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = creator?.bestName ?: Nip19.shortNpub(video.pubkey),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        TrustBadge(detail = creatorTrustDetail)
                    }
                    creator?.nip05?.let { nip05 ->
                        Text(
                            text = nip05,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = onToggleSubscribe,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isSubscribed) MaterialTheme.colorScheme.surfaceContainerHigh else ProjectionVermilion,
                    contentColor = if (isSubscribed) MaterialTheme.colorScheme.onSurface else Color.White
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Text(stringResource(if (isSubscribed) R.string.watch_following else R.string.watch_follow), style = MaterialTheme.typography.labelLarge)
            }
            if (canDelete) {
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.watch_more_options))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.watch_delete_video)) },
                            leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                confirmDelete = true
                            }
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Clean icon-only action bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            HeartLikeButton(
                videoId = video.id,
                isLiked = isLiked,
                reactionCount = video.reactionCount,
                canLike = canLike,
                style = LikeButtonStyle.Inline,
                onLike = onLike
            )
            WatchActionIconButton(
                icon = Icons.Rounded.Bolt,
                contentDescription = stringResource(R.string.watch_zap),
                onClick = onOpenZap
            )
            WatchActionIconButton(
                icon = Icons.Rounded.Share,
                contentDescription = stringResource(R.string.watch_share),
                onClick = onShare
            )
            WatchActionIconButton(
                icon = if (isWatchLater) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                contentDescription = stringResource(if (isWatchLater) R.string.watch_saved else R.string.watch_save),
                active = isWatchLater,
                onClick = onToggleWatchLater
            )
            WatchActionIconButton(
                icon = if (isDownloaded) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                contentDescription = stringResource(if (isDownloaded) R.string.watch_offline else R.string.watch_download),
                active = isDownloaded,
                onClick = onDownload
            )
        }

        if (confirmDelete) {
            AlertDialog(
                onDismissRequest = { confirmDelete = false },
                title = { Text(stringResource(R.string.watch_delete_title, video.title)) },
                text = {
                    Column {
                        Text(stringResource(R.string.watch_delete_hint))
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = deleteBlobs, onCheckedChange = { deleteBlobs = it })
                            Text(stringResource(R.string.watch_delete_blobs), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        confirmDelete = false
                        onDelete(deleteBlobs)
                    }) {
                        Text(stringResource(R.string.watch_delete_confirm), color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmDelete = false }) {
                        Text(stringResource(R.string.settings_cancel))
                    }
                }
            )
        }
    }
}

@Composable
private fun WatchActionIconButton(
    icon: ImageVector,
    contentDescription: String,
    badgeText: String? = null,
    active: Boolean = false,
    onClick: () -> Unit
) {
    val tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        if (!badgeText.isNullOrBlank()) {
            Text(
                text = badgeText,
                style = MaterialTheme.typography.labelMedium.merge(TabularNumeralStyle),
                color = tint
            )
        }
    }
}

@Composable
private fun WatchTabsBar(
    availableTabs: List<Pair<WatchTab, String>>,
    activeTab: WatchTab,
    onSelectTab: (WatchTab) -> Unit
) {
    if (availableTabs.isEmpty()) return
    val selectedIndex = availableTabs.indexOfFirst { it.first == activeTab }.coerceAtLeast(0)
    if (availableTabs.size <= 3) {
        NosTubeTabRow(selectedTabIndex = selectedIndex) {
            availableTabs.forEach { (tab, label) ->
                NosTubeTab(
                    selected = tab == activeTab,
                    onClick = { onSelectTab(tab) },
                    text = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
            }
        }
    } else {
        NosTubeScrollableTabRow(selectedTabIndex = selectedIndex, edgePadding = 8.dp) {
            availableTabs.forEach { (tab, label) ->
                NosTubeTab(
                    selected = tab == activeTab,
                    onClick = { onSelectTab(tab) },
                    text = { Text(label, maxLines = 1) }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
private fun LazyListScope.watchTabContent(
    activeTab: WatchTab,
    video: VideoItem,
    currentPosSec: Long,
    relatedVideos: List<VideoItem>,
    pinnedZaps: List<TimelineZap>,
    threadedComments: List<ThreadedCommentRow>,
    profiles: Map<String, ProfileMetadata>,
    trustDetails: Map<String, TrustScoreDetail>,
    videosById: Map<String, VideoItem>,
    videosByCoord: Map<String, VideoItem>,
    viewerPubkey: String?,
    followedPubkeys: Set<String>,
    chatImages: ChatImages,
    canComment: Boolean,
    commentDraft: String,
    onCommentDraftChange: (String) -> Unit,
    replyTarget: VideoComment?,
    onReplyTargetChange: (VideoComment?) -> Unit,
    onPostComment: (text: String, replyTo: VideoComment?) -> Unit,
    onRequestSignIn: () -> Unit,
    onChannelClick: (String) -> Unit,
    onContentEntityClick: (NostrEntity) -> Unit,
    onRequestProfile: (String) -> Unit,
    onSeekToSeconds: (Long) -> Unit,
    onSelectRelated: (VideoItem) -> Unit
) {
    when (activeTab) {
        WatchTab.UP_NEXT -> {
            item { Spacer(Modifier.height(10.dp)) }
            items(relatedVideos.take(20), key = { it.id }) { related ->
                CompactRelatedVideoRow(
                    video = related,
                    profile = profiles[related.creatorPubkey],
                    onClick = { onSelectRelated(related) },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp)
                )
            }
        }

        WatchTab.COMMENTS -> {
            item {
                CommentComposerBar(
                    draft = commentDraft,
                    onDraftChange = onCommentDraftChange,
                    replyTarget = replyTarget,
                    onCancelReply = { onReplyTargetChange(null) },
                    profiles = profiles,
                    canComment = canComment,
                    onPostComment = onPostComment,
                    onRequestSignIn = onRequestSignIn,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp)
                )
            }
            if (threadedComments.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.comments_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp)
                    )
                }
            } else {
                items(threadedComments, key = { it.comment.id }) { row ->
                    CommentRowItem(
                        row = row,
                        profiles = profiles,
                        trustDetails = trustDetails,
                        videosById = videosById,
                        videosByCoord = videosByCoord,
                        viewerPubkey = viewerPubkey,
                        hostPubkey = video.creatorPubkey,
                        followedPubkeys = followedPubkeys,
                        chatImages = chatImages,
                        canComment = canComment,
                        onReply = { onReplyTargetChange(it) },
                        onProfileClick = onChannelClick,
                        onContentEntityClick = onContentEntityClick,
                        onRequestProfile = onRequestProfile,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }
            }
        }

        WatchTab.CHAPTERS -> {
            item { Spacer(Modifier.height(8.dp)) }
            val activeChapterIndex = video.chapters.indexOfLast { it.startSeconds <= currentPosSec }
            items(video.chapters.size, key = { idx -> "${video.chapters[idx].startSeconds}_$idx" }) { idx ->
                val chapter = video.chapters[idx]
                val isCurrent = idx == activeChapterIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 2.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isCurrent) MaterialTheme.colorScheme.surfaceContainerHigh
                            else Color.Transparent
                        )
                        .clickable { onSeekToSeconds(chapter.startSeconds) }
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = Nip71Parser.formatDuration(chapter.startSeconds),
                        style = MaterialTheme.typography.labelMedium.merge(TabularNumeralStyle),
                        color = if (isCurrent) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.width(52.dp)
                    )
                    Text(
                        text = chapter.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = if (isCurrent) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        WatchTab.INFO -> {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = video.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (video.description.isNotBlank()) {
                        Text(
                            text = video.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (video.hashtags.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            video.hashtags.forEach { tag ->
                                Text(
                                    text = "#$tag",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    if (pinnedZaps.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.watch_timeline_zaps, pinnedZaps.size),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(pinnedZaps.take(20), key = { it.id }) { zap ->
                                val ts = zap.timestampSeconds ?: 0L
                                val sender = profiles[zap.senderPubkey]?.bestName ?: Nip19.shortNpub(zap.senderPubkey)
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.clickable { onSeekToSeconds(ts) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "⚡ ${Nip71Parser.formatSats(zap.amountSats)}",
                                            style = MaterialTheme.typography.labelMedium.merge(TabularNumeralStyle),
                                            color = LightningGold
                                        )
                                        Text(
                                            text = "@ ${Nip71Parser.formatDuration(ts)}",
                                            style = MaterialTheme.typography.labelSmall.merge(TabularNumeralStyle),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = sender,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactRelatedVideoRow(
    video: VideoItem,
    profile: ProfileMetadata?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .width(148.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        ) {
            if (!video.thumbnailUrl.isNullOrBlank()) {
                AsyncImage(
                    model = video.thumbnailUrl,
                    contentDescription = video.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            if (video.isLive) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(5.dp)
                        .background(ProjectionVermilion, RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = stringResource(R.string.live_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                }
            } else if (video.durationSeconds > 0L) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(5.dp)
                        .background(ObsidianGround.copy(alpha = 0.84f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = Nip71Parser.formatDuration(video.durationSeconds),
                        style = MaterialTheme.typography.labelSmall.merge(TabularNumeralStyle),
                        color = Color.White
                    )
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = video.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = profile?.bestName ?: Nip19.shortNpub(video.creatorPubkey),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = Nip71Parser.formatRelativeTime(video.publishedAt),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
