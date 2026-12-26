package be.nostu.android.ui.components

import androidx.compose.ui.res.stringResource
import be.nostu.android.R

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import be.nostu.android.core.nostr.ImgproxyUrlBuilder
import be.nostu.android.core.nostr.Nip19
import be.nostu.android.core.nostr.Nip71Parser
import be.nostu.android.core.nostr.ProfileMetadata
import be.nostu.android.core.nostr.VideoItem
import be.nostu.android.ui.theme.ArchivalOffWhite
import be.nostu.android.ui.theme.LightningGold
import be.nostu.android.ui.theme.ObsidianGround
import be.nostu.android.ui.theme.ObsidianSurfaceContainerHigh
import be.nostu.android.ui.theme.ProjectionVermilion
import be.nostu.android.ui.theme.TabularNumeralStyle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision

/**
 * Criterion Screening Room 16:9 video feed item.
 * Edge-to-edge full-bleed on phones (0dp corner radius) or rounded 12dp in tablet multi-column grids.
 * Locked 16:9 aspect ratio eliminates feed layout shift during image hydration.
 */
@Composable
fun VideoFeedItem(
    video: VideoItem,
    profile: ProfileMetadata?,
    watchProgressFraction: Float = 0f,
    isGridItem: Boolean = false,
    showAuthor: Boolean = true,
    blurNsfwPreview: Boolean = false,
    onClick: () -> Unit,
    onChannelClick: (String) -> Unit,
    onWatchLater: () -> Unit,
    onDownload: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var menuExpanded by remember { mutableStateOf(false) }
    var nsfwRevealed by remember(video.id) { mutableStateOf(false) }
    var thumbLoaded by remember(video.id) { mutableStateOf(false) }
    var thumbFailed by remember(video.id) { mutableStateOf(false) }
    val blurBitmap by produceState(
        initialValue = BlurHashDecoder.getCached(video.blurhash),
        key1 = video.blurhash
    ) {
        if (value == null && !video.blurhash.isNullOrBlank()) {
            value = BlurHashDecoder.decodeCached(video.blurhash)
        }
    }
    val creatorPubkey = video.creatorPubkey
    val creatorName = remember(creatorPubkey, profile?.displayName, profile?.name) {
        profile?.bestName ?: Nip19.shortNpub(creatorPubkey)
    }
    val durationText = remember(video.durationSeconds) {
        if (video.durationSeconds > 0L) Nip71Parser.formatDuration(video.durationSeconds) else null
    }
    val relativeTimeText = remember(video.publishedAt) {
        Nip71Parser.formatRelativeTime(video.publishedAt)
    }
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
    val imageRequest = remember(resolvedThumbUrl, isGridItem) {
        resolvedThumbUrl?.let { url ->
            val targetW = if (isGridItem) 480 else 720
            val targetH = if (isGridItem) 270 else 405
            ImageRequest.Builder(context)
                .data(url)
                .size(targetW, targetH)
                .precision(Precision.INEXACT)
                .crossfade(false)
                .build()
        }
    }
    val cornerRadius: Dp = if (isGridItem) 12.dp else 0.dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(bottom = 18.dp)
    ) {
        // Strict 16:9 media frame
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(cornerRadius))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        ) {
            // Remove BlurHash layer once thumbnail finishes loading (zero double overdraw!)
            if (!thumbLoaded) {
                blurBitmap?.let { bmp ->
                    Image(
                        bitmap = bmp,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            if (imageRequest != null) {
                AsyncImage(
                    model = imageRequest,
                    contentDescription = video.title,
                    contentScale = ContentScale.Crop,
                    onSuccess = { thumbLoaded = true },
                    onError = {
                        if (!thumbFailed && !video.thumbnailUrl.isNullOrBlank()) {
                            thumbFailed = true
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else if (blurBitmap == null) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier
                        .size(44.dp)
                        .align(Alignment.Center)
                )
            }

            // NSFW WARNING-mode gate: only blurs when user explicitly chose WARNING mode (not SHOW!)
            if (blurNsfwPreview && video.contentWarning != null && !nsfwRevealed) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(ObsidianGround.copy(alpha = 0.92f))
                        .clickable { nsfwRevealed = true },
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = video.contentWarning,
                            style = MaterialTheme.typography.labelLarge,
                            color = ProjectionVermilion
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.card_reveal_preview),
                            style = MaterialTheme.typography.bodySmall,
                            color = ArchivalOffWhite.copy(alpha = 0.8f)
                        )
                    }
                }
            }

            // LIVE badge or tabular duration pill bottom-right
            if (video.isLive) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp)
                        .background(ProjectionVermilion, RoundedCornerShape(4.dp))
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = stringResource(R.string.live_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                }
            } else if (durationText != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp)
                        .background(ObsidianGround.copy(alpha = 0.86f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = durationText,
                        style = MaterialTheme.typography.labelSmall.merge(TabularNumeralStyle),
                        color = ArchivalOffWhite
                    )
                }
            }

            // Criterion Vermilion watch-progress cue at bottom edge
            if (watchProgressFraction > 0.02f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color.White.copy(alpha = 0.2f))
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

        // Metadata row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = if (isGridItem) 4.dp else 14.dp,
                    end = 4.dp,
                    top = 12.dp
                ),
            verticalAlignment = Alignment.Top
        ) {
            if (showAuthor) {
                CreatorAvatar(
                    pictureUrl = profile?.picture,
                    name = creatorName,
                    size = 38.dp,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .clickable { onChannelClick(creatorPubkey) }
                )

                Spacer(Modifier.width(12.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = video.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (showAuthor) {
                        Text(
                            text = creatorName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                    Text(
                        text = if (showAuthor) "· $relativeTimeText" else relativeTimeText,
                        style = MaterialTheme.typography.bodySmall.merge(TabularNumeralStyle),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                    if (video.zapTotalSats > 0L) {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = null,
                            tint = LightningGold,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = Nip71Parser.formatSats(video.zapTotalSats),
                            style = MaterialTheme.typography.labelSmall.merge(TabularNumeralStyle),
                            color = LightningGold,
                            maxLines = 1
                        )
                    }
                }
            }

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.card_more_options),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (menuExpanded) {
                    DropdownMenu(
                        expanded = true,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        if (!video.isLive) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.card_watch_later)) },
                                leadingIcon = { Icon(Icons.Rounded.BookmarkBorder, null) },
                                onClick = {
                                    menuExpanded = false
                                    onWatchLater()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.card_download)) },
                                leadingIcon = { Icon(Icons.Rounded.Download, null) },
                                onClick = {
                                    menuExpanded = false
                                    onDownload()
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.card_share)) },
                            leadingIcon = { Icon(Icons.Rounded.Share, null) },
                            onClick = {
                                menuExpanded = false
                                onShare()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CreatorAvatar(
    pictureUrl: String?,
    name: String,
    size: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(ObsidianSurfaceContainerHigh),
        contentAlignment = Alignment.Center
    ) {
        val context = LocalContext.current
        val avatarRequest = remember(pictureUrl) {
            ImgproxyUrlBuilder.resolveAvatarUrl(pictureUrl)?.takeIf { it.isNotBlank() }?.let { url ->
                ImageRequest.Builder(context)
                    .data(url)
                    .size(128, 128)
                    .precision(Precision.INEXACT)
                    .crossfade(false)
                    .build()
            }
        }
        if (avatarRequest != null) {
            AsyncImage(
                model = avatarRequest,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = name.trim().take(1).uppercase().ifBlank { "N" },
                style = MaterialTheme.typography.labelLarge,
                color = ArchivalOffWhite
            )
        }
    }
}

@Composable
fun VideoCardSkeleton(modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth().padding(bottom = 18.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        )
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            )
            Spacer(Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.82f)
                        .height(14.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.48f)
                        .height(11.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                )
            }
        }
    }
}
