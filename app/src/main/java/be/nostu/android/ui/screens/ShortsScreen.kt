package be.nostu.android.ui.screens
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import be.nostu.android.R

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import be.nostu.android.core.nostr.ImgproxyUrlBuilder
import be.nostu.android.core.nostr.Nip19
import be.nostu.android.core.nostr.ProfileMetadata
import be.nostu.android.core.nostr.VideoItem
import be.nostu.android.player.MediaCacheProvider
import be.nostu.android.ui.components.CreatorAvatar
import be.nostu.android.ui.components.FloatingHeartBurst
import be.nostu.android.ui.components.FloatingHeartBurstOverlay
import be.nostu.android.ui.components.HeartLikeButton
import be.nostu.android.ui.components.LikeButtonStyle
import be.nostu.android.ui.components.ShortZapRailAction
import be.nostu.android.ui.theme.ArchivalOffWhite
import be.nostu.android.ui.theme.LightningGold
import be.nostu.android.ui.theme.ProjectionVermilion
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import kotlin.math.abs

/**
 * Edge-to-edge vertical Shorts experience for NIP-71 kind 34236 portrait videos.
 * Uses a single recycled Media3 ExoPlayer backed by MediaCacheProvider so swipes
 * snap cleanly with minimal memory pressure and cached instant replays.
 */
@OptIn(UnstableApi::class)
@Composable
fun ShortsScreen(
    shorts: List<VideoItem>,
    profiles: Map<String, ProfileMetadata>,
    subscribedPubkeys: Set<String>,
    likedVideoKeys: Set<String> = emptySet(),
    pendingZapVideoIds: Set<String> = emptySet(),
    zappedVideoIds: Set<String> = emptySet(),
    canLike: Boolean = true,
    isActive: Boolean = true,
    initialPage: Int = 0,
    trustHiddenCount: Int = 0,
    activeSourceTitle: String? = null,
    onDisableTrustFilter: (() -> Unit)? = null,
    onResetSource: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    onChannelClick: (String) -> Unit,
    onToggleSubscribe: (String, Boolean) -> Unit,
    onLike: (VideoItem) -> Unit,
    onZap: (VideoItem) -> Unit,
    onComments: (VideoItem) -> Unit,
    onShare: (VideoItem) -> Unit,
    onPrefetchEngagement: (List<VideoItem>) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    if (shorts.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            if (onBack != null) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .statusBarsPadding()
                        .padding(12.dp)
                        .size(48.dp)
                        .background(Color.Black.copy(alpha = 0.4f), CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.shorts_back),
                        tint = ArchivalOffWhite
                    )
                }
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 32.dp)
            ) {
                if (trustHiddenCount > 0 || activeSourceTitle != null) {
                    Text(
                        text = when {
                            trustHiddenCount > 0 -> pluralStringResource(R.plurals.shorts_hidden, trustHiddenCount, trustHiddenCount)
                            activeSourceTitle != null -> stringResource(R.string.shorts_none_on_source, activeSourceTitle)
                            else -> stringResource(R.string.shorts_none)
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = ArchivalOffWhite
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (trustHiddenCount > 0 && onDisableTrustFilter != null) {
                            OutlinedButton(onClick = onDisableTrustFilter) {
                                Text(stringResource(R.string.shorts_show_all), color = ArchivalOffWhite)
                            }
                        }
                        if (activeSourceTitle != null && onResetSource != null) {
                            OutlinedButton(onClick = onResetSource) {
                                Text(stringResource(R.string.shorts_back_to_feed), color = ArchivalOffWhite)
                            }
                        }
                    }
                } else {
                    CircularProgressIndicator(color = ProjectionVermilion)
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = stringResource(R.string.shorts_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = ArchivalOffWhite
                    )
                }
            }
        }
        return
    }

    val safeInitial = initialPage.coerceIn(0, (shorts.size - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(initialPage = safeInitial, pageCount = { shorts.size })
    var isMuted by remember { mutableStateOf(false) }
    var isPaused by remember { mutableStateOf(false) }
    var firstFrameRendered by remember { mutableStateOf(false) }

    val shortsPlayer = remember {
        ExoPlayer.Builder(context.applicationContext)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(MediaCacheProvider.createCacheDataSourceFactory(context))
            )
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_ONE
                addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() {
                        firstFrameRendered = true
                    }
                })
            }
    }

    DisposableEffect(Unit) {
        onDispose {
            shortsPlayer.release()
        }
    }

    // Strictly pause Shorts player whenever another tab/Watch screen is active
    LaunchedEffect(isActive) {
        if (!isActive) {
            shortsPlayer.pause()
        } else if (!isPaused) {
            shortsPlayer.play()
        }
    }

    // Load active Short whenever the settled video ID/URL changes (avoids restarting playback when likes/zaps update)
    val settledShort = shorts.getOrNull(pagerState.settledPage)
    LaunchedEffect(settledShort?.id, settledShort?.primaryUrl, isActive) {
        val current = settledShort ?: return@LaunchedEffect
        val url = current.primaryUrl ?: return@LaunchedEffect
        isPaused = false
        firstFrameRendered = false
        shortsPlayer.setMediaItem(MediaItem.fromUri(url))
        shortsPlayer.prepare()
        shortsPlayer.playWhenReady = isActive
    }

    // Prefetch likes & zaps for the current Short + next 3 lookahead Shorts (cached with TTL)
    LaunchedEffect(pagerState.settledPage, settledShort?.id, shorts.size, isActive) {
        if (!isActive || shorts.isEmpty()) return@LaunchedEffect
        val start = (pagerState.settledPage - 1).coerceAtLeast(0)
        val end = (pagerState.settledPage + 3).coerceAtMost(shorts.lastIndex)
        if (start <= end) {
            onPrefetchEngagement(shorts.subList(start, end + 1))
        }
    }

    LaunchedEffect(isMuted) {
        shortsPlayer.volume = if (isMuted) 0f else 1f
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Single persistent PlayerView behind the VerticalPager:
        // created ONCE and never torn down/recreated during swipes (eliminating ~45-65ms SurfaceView jank!).
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = shortsPlayer
                    useController = false
                    setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { view ->
                if (view.player !== shortsPlayer) view.player = shortsPlayer
                view.keepScreenOn = isActive && !isPaused
            },
            modifier = Modifier.fillMaxSize()
        )

        // Masks the fixed PlayerView while pages scroll, so the rounded corners and page gap show black, not the old video.
        if (pagerState.isScrollInProgress) {
            Box(Modifier.fillMaxSize().background(Color.Black))
        }

        VerticalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            pageSpacing = 8.dp,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val video = shorts[page]
            val profile = profiles[video.pubkey]
            val isSubscribed = video.pubkey in subscribedPubkeys
            val isCurrent = pagerState.settledPage == page
            val coord = video.dTag?.let { "${video.kind}:${video.pubkey}:$it" }
            val isLiked = (video.id in likedVideoKeys) || (coord != null && coord in likedVideoKeys)

            var likeBurstTick by remember(video.id) { mutableIntStateOf(0) }
            var floatingHeart by remember(video.id) { mutableStateOf<FloatingHeartBurst?>(null) }

            fun spawnFloatingHeart(tapPosition: androidx.compose.ui.geometry.Offset? = null) {
                val tilt = listOf(-14f, -8f, 8f, 14f).random()
                floatingHeart = FloatingHeartBurst(
                    id = System.nanoTime(),
                    position = tapPosition,
                    rotationDeg = tilt
                )
            }

            fun triggerLikeFeedback(tapPosition: androidx.compose.ui.geometry.Offset? = null) {
                spawnFloatingHeart(tapPosition)
                likeBurstTick += 1
                if (!isLiked) {
                    onLike(video)
                }
            }

            val posterUrl = remember(video.id, video.thumbnailUrl) {
                video.thumbnailUrl?.takeIf { it.isNotBlank() }
                    ?: ImgproxyUrlBuilder.resolveVideoThumbnailUrl(
                        rawThumbnailUrl = null,
                        primaryVideoUrl = video.primaryUrl,
                        primaryVideoSha256 = video.sha256,
                        authorPubkey = video.pubkey
                    )
            }
            val posterRequest = remember(posterUrl) {
                posterUrl?.let { url ->
                    ImageRequest.Builder(context)
                        .data(url)
                        .size(720, 1280)
                        .precision(Precision.INEXACT)
                        .crossfade(false)
                        .build()
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    // Rounded corners grow with distance from the settled position and vanish at 0,
                    // so a settled short is edge-to-edge and the PlayerView behind needs no clip.
                    .graphicsLayer {
                        val offset = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                        val t = (abs(offset) * 4f).coerceAtMost(1f)
                        shape = RoundedCornerShape(28.dp.toPx() * t)
                        clip = true
                    }
                    .pointerInput(video.id, isCurrent, isLiked, canLike) {
                        detectTapGestures(
                            onTap = {
                                if (isCurrent) {
                                    if (shortsPlayer.isPlaying) {
                                        shortsPlayer.pause()
                                        isPaused = true
                                    } else {
                                        shortsPlayer.play()
                                        isPaused = false
                                    }
                                }
                            },
                            onDoubleTap = { offset ->
                                if (isCurrent) {
                                    triggerLikeFeedback(tapPosition = offset)
                                }
                            }
                        )
                    }
            ) {
                // Seamless Poster overlay: covers non-settled pages & hides video during swipe drag,
                // then crossfades smoothly in 120ms once ExoPlayer renders the first frame!
                val showVideo = isCurrent && firstFrameRendered && !pagerState.isScrollInProgress
                val posterAlpha by animateFloatAsState(
                    targetValue = if (showVideo) 0f else 1f,
                    animationSpec = tween(durationMillis = 120),
                    label = "shortPosterFade"
                )
                if (posterAlpha > 0.01f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(posterAlpha)
                            .background(Color.Black)
                    ) {
                        if (posterRequest != null) {
                            AsyncImage(
                                model = posterRequest,
                                contentDescription = video.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }

            if (isCurrent && isPaused) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .align(Alignment.Center),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.shorts_paused),
                        tint = ArchivalOffWhite,
                        modifier = Modifier.size(38.dp)
                    )
                }
            }


            // Soft bottom scrim + author + caption (full-screen without bottom nav bar)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))
                        )
                    )
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 80.dp, top = 48.dp, bottom = 20.dp)
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CreatorAvatar(
                            pictureUrl = profile?.picture,
                            name = profile?.bestName ?: Nip19.shortNpub(video.pubkey),
                            size = 36.dp,
                            modifier = Modifier.clickable { onChannelClick(video.pubkey) }
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = profile?.bestName ?: Nip19.shortNpub(video.pubkey),
                            style = MaterialTheme.typography.titleSmall,
                            color = ArchivalOffWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .clickable { onChannelClick(video.pubkey) }
                        )
                        Spacer(Modifier.width(10.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (isSubscribed) Color.White.copy(alpha = 0.2f) else ProjectionVermilion
                                )
                                .clickable { onToggleSubscribe(video.pubkey, isSubscribed) }
                                .padding(horizontal = 12.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = stringResource(if (isSubscribed) R.string.watch_following else R.string.watch_follow),
                                style = MaterialTheme.typography.labelSmall,
                                color = ArchivalOffWhite
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = video.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = ArchivalOffWhite,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Right vertical action rail — Zap sits above Like in a fixed-height slot so
            // hiding Zap when a creator has no lud16/lud06 NEVER shifts Like/Reply/Share.
            val canZap = !profile?.lud16.isNullOrBlank() || !profile?.lud06.isNullOrBlank()
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 10.dp, top = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier.height(74.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (canZap) {
                        val isZapPending = video.id in pendingZapVideoIds
                        val isZapped = (video.id in zappedVideoIds) || (coord != null && coord in zappedVideoIds)
                        var zapBurstTick by remember(video.id) { mutableIntStateOf(0) }
                        LaunchedEffect(isZapped) {
                            if (isZapped) zapBurstTick += 1
                        }
                        ShortZapRailAction(
                            zapTotalSats = video.zapTotalSats,
                            isPending = isZapPending,
                            isZapped = isZapped,
                            burstTrigger = zapBurstTick,
                            onClick = { onZap(video) }
                        )
                    }
                }
                HeartLikeButton(
                    videoId = video.id,
                    isLiked = isLiked,
                    reactionCount = video.reactionCount,
                    canLike = canLike,
                    style = LikeButtonStyle.Rail,
                    externalBurstTrigger = likeBurstTick,
                    onBeforeLikeFeedback = { spawnFloatingHeart(tapPosition = null) },
                    onLike = { onLike(video) }
                )
                ShortRailAction(
                    icon = Icons.AutoMirrored.Rounded.Comment,
                    label = stringResource(R.string.comments_reply),
                    tint = ArchivalOffWhite,
                    onClick = { onComments(video) }
                )
                ShortRailAction(
                    icon = Icons.Rounded.Share,
                    label = stringResource(R.string.watch_share),
                    tint = ArchivalOffWhite,
                    onClick = { onShare(video) }
                )
            }

            // Big glossy floating heart burst on double-tap or Like tap
            FloatingHeartBurstOverlay(
                burst = floatingHeart,
                onFinished = { finishedId ->
                    if (floatingHeart?.id == finishedId) floatingHeart = null
                },
                modifier = Modifier.fillMaxSize()
            )
        }
        }

        // Fixed top controls: stay put above the pager while shorts scroll underneath.
        if (onBack != null) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(12.dp)
                    .size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.shorts_back),
                    tint = Color.White
                )
            }
        }

        IconButton(
            onClick = { isMuted = !isMuted },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(12.dp)
                .size(48.dp)
        ) {
            Icon(
                imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = stringResource(if (isMuted) R.string.shorts_unmute else R.string.shorts_mute),
                tint = Color.White
            )
        }
    }
}

@Composable
private fun ShortRailAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(
            onClick = onClick,
            modifier = Modifier
                .size(48.dp)
                .background(Color.Black.copy(alpha = 0.42f), CircleShape)
        ) {
            Icon(icon, contentDescription = label, tint = tint)
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = ArchivalOffWhite
        )
    }
}
