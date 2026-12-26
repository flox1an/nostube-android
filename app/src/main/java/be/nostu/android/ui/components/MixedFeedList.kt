package be.nostu.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import be.nostu.android.core.nostr.ImgproxyUrlBuilder
import be.nostu.android.core.nostr.MixedFeedPlan
import be.nostu.android.core.nostr.MixedFeedRow
import be.nostu.android.core.nostr.Nip19
import be.nostu.android.core.nostr.Nip71Parser
import be.nostu.android.core.nostr.ProfileMetadata
import be.nostu.android.core.nostr.VideoItem
import be.nostu.android.ui.theme.NostubeViolet
import be.nostu.android.ui.theme.ProjectionVermilion
import be.nostu.android.ui.theme.TabularNumeralStyle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision

private val SHORT_SCRIM_BRUSH = Brush.verticalGradient(
    listOf(
        Color.Transparent,
        Color.Black.copy(alpha = 0.55f),
        Color.Black.copy(alpha = 0.88f)
    )
)

/**
 * Vertical 9:16 portrait Short card for mixed feeds (Subscriptions, Search, Library).
 * Displays the full portrait thumbnail without 16:9 cropping, plus creator attribution and duration.
 */
@Composable
fun ShortFeedCard(
    video: VideoItem,
    profile: ProfileMetadata?,
    watchProgressFraction: Float = 0f,
    showAuthor: Boolean = true,
    onClick: () -> Unit,
    onChannelClick: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val creatorName = remember(video.pubkey, profile?.displayName, profile?.name) {
        profile?.bestName ?: Nip19.shortNpub(video.pubkey)
    }
    val durationText = remember(video.durationSeconds) {
        if (video.durationSeconds > 0L) Nip71Parser.formatDuration(video.durationSeconds) else null
    }
    var thumbFailed by remember(video.id) { mutableStateOf(false) }
    val resolvedThumbUrl = remember(video.id, video.thumbnailUrl, thumbFailed) {
        if (!thumbFailed && !video.thumbnailUrl.isNullOrBlank()) {
            video.thumbnailUrl
        } else {
            ImgproxyUrlBuilder.resolveVideoThumbnailUrl(
                rawThumbnailUrl = null,
                primaryVideoUrl = video.primaryUrl,
                primaryVideoSha256 = video.sha256,
                authorPubkey = video.pubkey
            )
        }
    }
    val thumbRequest = remember(resolvedThumbUrl) {
        resolvedThumbUrl?.takeIf { it.isNotBlank() }?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .size(360, 640)
                .precision(Precision.INEXACT)
                .crossfade(false)
                .build()
        }
    }
    Box(
        modifier = modifier
            .aspectRatio(9f / 16f)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
    ) {
        if (thumbRequest != null) {
            AsyncImage(
                model = thumbRequest,
                contentDescription = video.title,
                contentScale = ContentScale.Crop,
                onError = {
                    if (!thumbFailed && !video.thumbnailUrl.isNullOrBlank()) {
                        thumbFailed = true
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Top-right duration badge
        if (durationText != null) {
            Text(
                text = durationText,
                style = MaterialTheme.typography.labelSmall.merge(TabularNumeralStyle),
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.68f))
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            )
        }

        // Bottom scrim with title + creator row
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(SHORT_SCRIM_BRUSH)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = video.title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (showAuthor) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = if (onChannelClick != null) {
                        Modifier.clickable { onChannelClick(video.pubkey) }
                    } else Modifier
                ) {
                    CreatorAvatar(
                        pictureUrl = profile?.picture,
                        name = creatorName,
                        size = 18.dp
                    )
                    Text(
                        text = creatorName,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Optional watch progress bar at very bottom
        if (watchProgressFraction > 0.01f) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color.White.copy(alpha = 0.25f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(watchProgressFraction.coerceIn(0f, 1f))
                        .height(3.dp)
                        .background(ProjectionVermilion)
                )
            }
        }
    }
}

/**
 * Emits interleaved 16:9 landscape rows and 9:16 portrait Short grid blocks into a [LazyColumn].
 * Clicking a landscape card invokes [onVideoClick]; clicking any portrait Short card invokes
 * [onShortClick] with the full contextual shorts list and the tapped short's index.
 */
fun LazyListScope.mixedFeedItems(
    plan: MixedFeedPlan,
    profiles: Map<String, ProfileMetadata>,
    shortColumns: Int = 2,
    watchProgressMap: Map<String, Float> = emptyMap(),
    showAuthor: Boolean = true,
    blurNsfwPreview: Boolean = false,
    onVideoClick: (VideoItem) -> Unit,
    onShortClick: (List<VideoItem>, Int) -> Unit,
    onChannelClick: (String) -> Unit,
    onWatchLater: (VideoItem) -> Unit,
    onDownload: (VideoItem) -> Unit,
    onShare: (VideoItem) -> Unit
) {
    items(
        items = plan.rows,
        key = { it.key },
        contentType = { row ->
            when (row) {
                is MixedFeedRow.LandscapeRow -> "mixed_landscape"
                is MixedFeedRow.ShortsRow -> "mixed_shorts"
            }
        }
    ) { row ->
        when (row) {
            is MixedFeedRow.LandscapeRow -> {
                if (row.videos.size == 1) {
                    val video = row.videos.first()
                    VideoFeedItem(
                        video = video,
                        profile = profiles[video.creatorPubkey],
                        watchProgressFraction = watchProgressMap[video.id] ?: 0f,
                        isGridItem = false,
                        showAuthor = showAuthor,
                        blurNsfwPreview = blurNsfwPreview,
                        onClick = { onVideoClick(video) },
                        onChannelClick = onChannelClick,
                        onWatchLater = { onWatchLater(video) },
                        onDownload = { onDownload(video) },
                        onShare = { onShare(video) }
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        row.videos.forEach { video ->
                            Box(modifier = Modifier.weight(1f)) {
                                VideoFeedItem(
                                    video = video,
                                    profile = profiles[video.creatorPubkey],
                                    watchProgressFraction = watchProgressMap[video.id] ?: 0f,
                                    isGridItem = true,
                                    showAuthor = showAuthor,
                                    blurNsfwPreview = blurNsfwPreview,
                                    onClick = { onVideoClick(video) },
                                    onChannelClick = onChannelClick,
                                    onWatchLater = { onWatchLater(video) },
                                    onDownload = { onDownload(video) },
                                    onShare = { onShare(video) }
                                )
                            }
                        }
                    }
                }
            }

            is MixedFeedRow.ShortsRow -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = 10.dp,
                            end = 10.dp,
                            top = if (row.isFirstInBlock) 6.dp else 4.dp,
                            bottom = if (row.isLastInBlock) 14.dp else 4.dp
                        ),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    row.shorts.forEachIndexed { colIdx, shortVideo ->
                        ShortFeedCard(
                            video = shortVideo,
                            profile = profiles[shortVideo.pubkey],
                            watchProgressFraction = watchProgressMap[shortVideo.id] ?: 0f,
                            showAuthor = showAuthor,
                            onClick = {
                                onShortClick(plan.allShorts, row.startIndexInAllShorts + colIdx)
                            },
                            onChannelClick = if (showAuthor) onChannelClick else null,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    // Pad trailing columns so a single short doesn't stretch to full width
                    val missingCols = (shortColumns - row.shorts.size).coerceAtLeast(0)
                    repeat(missingCols) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
