package be.nostu.android.ui.components
import androidx.compose.ui.res.stringResource
import be.nostu.android.R

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ClosedCaptionOff
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import be.nostu.android.core.nostr.Nip19
import be.nostu.android.core.nostr.Nip71Parser
import be.nostu.android.core.nostr.ProfileMetadata
import be.nostu.android.core.nostr.TimelineZap
import be.nostu.android.player.PlaybackProgress
import be.nostu.android.player.PlayerUiState
import be.nostu.android.ui.theme.ArchivalOffWhite
import be.nostu.android.ui.theme.LightningGold
import be.nostu.android.ui.theme.ObsidianGround
import be.nostu.android.ui.theme.ProjectionVermilion
import be.nostu.android.ui.theme.TabularNumeralStyle
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay

/**
 * Custom hardware-accelerated Media3 ExoPlayer surface with gesture-rich Criterion controls:
 * - Single tap toggles overlay (auto-hides after 3.2s while playing)
 * - Double-tap left/right half seeks -10s / +10s with instant visual feedback
 * - Vermilion scrubber bar with tabular timecode display
 * - Blossom mirror failover status pill
 * - PiP, Captions, Quality/Speed settings, Fullscreen & Minimize triggers
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerSurface(
    exoPlayer: ExoPlayer,
    state: PlayerUiState,
    progress: PlaybackProgress,
    timelineZaps: List<TimelineZap> = emptyList(),
    profiles: Map<String, ProfileMetadata> = emptyMap(),
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeekToLiveEdge: () -> Unit = {
        exoPlayer.seekToDefaultPosition()
        if (!exoPlayer.isPlaying) exoPlayer.play()
    },
    onMinimize: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onEnterPip: () -> Unit,
    onToggleCaptions: () -> Unit,
    onOpenSettings: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    var controlsVisible by remember { mutableStateOf(true) }
    var seekFeedback by remember { mutableStateOf<String?>(null) }
    val seekBackFeedback = stringResource(R.string.player_seek_back_feedback)
    val seekForwardFeedback = stringResource(R.string.player_seek_forward_feedback)
    var showFailoverPill by remember { mutableStateOf(false) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(state.failoverNotice) {
        if (state.failoverNotice != null) {
            showFailoverPill = true
            delay(3000)
            showFailoverPill = false
        } else {
            showFailoverPill = false
        }
    }

    LaunchedEffect(controlsVisible, state.isPlaying) {
        if (controlsVisible && state.isPlaying) {
            delay(3200)
            controlsVisible = false
        }
    }

    LaunchedEffect(seekFeedback) {
        if (seekFeedback != null) {
            delay(700)
            seekFeedback = null
        }
    }

    val durationMs = progress.durationMs.coerceAtLeast(1L)
    val currentSec = progress.positionMs / 1000L
    val currentFraction = if (isScrubbing) scrubFraction else (progress.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    val activeChapter = remember(state.activeVideo?.chapters, currentSec) {
        state.activeVideo?.chapters?.lastOrNull { it.startSeconds <= currentSec }
    }
    val activeTimelineZap = remember(timelineZaps, currentSec) {
        timelineZaps.firstOrNull { zap ->
            val ts = zap.timestampSeconds ?: return@firstOrNull false
            kotlin.math.abs(currentSec - ts) <= 2L
        }
    }

    Box(
        modifier = modifier
            .background(Color.Black)
            .pointerInput(Unit) {
                detectVerticalDragGestures { _, dragAmount ->
                    if (dragAmount > 36f) onMinimize()
                }
            }
            .pointerInput(seekBackFeedback, seekForwardFeedback) {
                detectTapGestures(
                    onTap = { controlsVisible = !controlsVisible },
                    onDoubleTap = { offset ->
                        if (offset.x < size.width / 2f) {
                            onSeekBy(-10_000L)
                            seekFeedback = seekBackFeedback
                        } else {
                            onSeekBy(10_000L)
                            seekFeedback = seekForwardFeedback
                        }
                    }
                )
            }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { view ->
                if (view.player !== exoPlayer) view.player = exoPlayer
                view.keepScreenOn = state.isPlaying
            },
            modifier = Modifier.fillMaxSize()
        )

        // Seamless Poster thumbnail shown immediately until the first video frame renders
        val posterAlpha by animateFloatAsState(
            targetValue = if (state.firstFrameRendered) 0f else 1f,
            animationSpec = tween(durationMillis = 120),
            label = "watchPosterFade"
        )
        val thumbUrl = state.activeVideo?.thumbnailUrl
        if (!thumbUrl.isNullOrBlank() && posterAlpha > 0.01f && state.errorMessage == null) {
            AsyncImage(
                model = thumbUrl,
                contentDescription = state.activeVideo.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(posterAlpha)
            )
        }

        // Buffering spinner
        if (state.isBuffering && state.errorMessage == null) {
            CircularProgressIndicator(
                color = ProjectionVermilion,
                strokeWidth = 3.dp,
                modifier = Modifier
                    .size(44.dp)
                    .align(Alignment.Center)
            )
        }

        // Double-tap seek feedback badge
        AnimatedVisibility(
            visible = seekFeedback != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Box(
                modifier = Modifier
                    .background(ObsidianGround.copy(alpha = 0.8f), RoundedCornerShape(24.dp))
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                Text(
                    text = seekFeedback.orEmpty(),
                    style = MaterialTheme.typography.titleMedium.merge(TabularNumeralStyle),
                    color = ArchivalOffWhite
                )
            }
        }

        // Live Timeline Zap floating pill as playback crosses a timestamped zap
        AnimatedVisibility(
            visible = activeTimelineZap != null && state.errorMessage == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 12.dp, top = 54.dp)
        ) {
            activeTimelineZap?.let { zap ->
                val sender = profiles[zap.senderPubkey]?.bestName ?: Nip19.shortNpub(zap.senderPubkey)
                Row(
                    modifier = Modifier
                        .background(ObsidianGround.copy(alpha = 0.86f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "⚡ ${Nip71Parser.formatSats(zap.amountSats)}",
                        style = MaterialTheme.typography.labelSmall.merge(TabularNumeralStyle),
                        color = LightningGold
                    )
                    Text(
                        text = if (zap.comment.isNotBlank()) "$sender: ${zap.comment}" else sender,
                        style = MaterialTheme.typography.labelSmall,
                        color = ArchivalOffWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Blossom failover / mirror notice pill — auto-fades out cleanly after 3 seconds
        AnimatedVisibility(
            visible = showFailoverPill && state.failoverNotice != null && state.errorMessage == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
        ) {
            Box(
                modifier = Modifier
                    .background(ObsidianGround.copy(alpha = 0.85f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            ) {
                Text(
                    text = state.failoverNotice.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = LightningGold
                )
            }
        }

        // Error recovery overlay — ALWAYS includes Back/Minimize so user can never get stuck!
        if (state.errorMessage != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ObsidianGround.copy(alpha = 0.90f))
            ) {
                IconButton(
                    onClick = onMinimize,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(4.dp)
                        .size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.player_back_to_feed),
                        tint = ArchivalOffWhite
                    )
                }
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = state.errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = ArchivalOffWhite
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onRetry,
                            colors = ButtonDefaults.buttonColors(containerColor = ProjectionVermilion)
                        ) {
                            Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.player_retry))
                        }
                        Button(
                            onClick = onMinimize,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = ArchivalOffWhite
                            )
                        ) {
                            Text(stringResource(R.string.player_back_to_feed_button))
                        }
                    }
                }
            }
        }

        // Gesture controls overlay
        AnimatedVisibility(
            visible = controlsVisible && state.errorMessage == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Black.copy(alpha = 0.65f),
                                Color.Black.copy(alpha = 0.2f),
                                Color.Black.copy(alpha = 0.78f)
                            )
                        )
                    )
            ) {
                // Top bar: Minimize + Host pill + Captions + PiP + Settings
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onMinimize, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.player_minimize), tint = ArchivalOffWhite)
                    }
                    state.activeUrlHost?.let { host ->
                        Box(
                            modifier = Modifier
                                .background(ObsidianGround.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = host,
                                style = MaterialTheme.typography.labelSmall,
                                color = ArchivalOffWhite.copy(alpha = 0.85f)
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (state.activeVideo?.subtitles?.isNotEmpty() == true) {
                        IconButton(onClick = onToggleCaptions, modifier = Modifier.size(48.dp)) {
                            Icon(
                                imageVector = if (state.captionsEnabled) Icons.Rounded.ClosedCaption else Icons.Rounded.ClosedCaptionOff,
                                contentDescription = stringResource(R.string.player_subtitles),
                                tint = if (state.captionsEnabled) ProjectionVermilion else ArchivalOffWhite
                            )
                        }
                    }
                    IconButton(onClick = onEnterPip, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.PictureInPictureAlt, stringResource(R.string.player_picture_in_picture), tint = ArchivalOffWhite)
                    }
                    val showSettingsButton = state.activeVideo?.isLive != true || state.activeVideo.variants.size > 1
                    if (showSettingsButton) {
                        IconButton(onClick = onOpenSettings, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Rounded.Tune, stringResource(R.string.player_quality_and_speed), tint = ArchivalOffWhite)
                        }
                    }
                }

                // Center transport controls: -10s, Play/Pause, +10s
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { onSeekBy(-10_000L) },
                        modifier = Modifier
                            .size(48.dp)
                            .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                    ) {
                        Icon(Icons.Rounded.Replay10, stringResource(R.string.player_back_10_seconds), tint = ArchivalOffWhite)
                    }
                    IconButton(
                        onClick = onTogglePlayPause,
                        modifier = Modifier
                            .size(58.dp)
                            .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                    ) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(if (state.isPlaying) R.string.player_pause else R.string.player_play),
                            tint = ArchivalOffWhite,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    IconButton(
                        onClick = { onSeekBy(10_000L) },
                        modifier = Modifier
                            .size(48.dp)
                            .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                    ) {
                        Icon(Icons.Rounded.Forward10, stringResource(R.string.player_forward_10_seconds), tint = ArchivalOffWhite)
                    }
                }

                // Bottom bar: LIVE jump pill + Fullscreen (live) OR Timecode + Scrubber + Fullscreen (VOD)
                val isLive = state.activeVideo?.isLive == true
                if (isLive) {
                    val isBehindLiveEdge = progress.durationMs > 0L &&
                        (progress.durationMs - progress.positionMs) > 12_000L
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .padding(start = 12.dp, end = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (isBehindLiveEdge) ObsidianGround.copy(alpha = 0.78f)
                                    else ProjectionVermilion
                                )
                                .clickable(onClick = onSeekToLiveEdge)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (isBehindLiveEdge) ArchivalOffWhite.copy(alpha = 0.6f) else Color.White)
                            )
                            Text(
                                text = stringResource(R.string.live_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = onToggleFullscreen, modifier = Modifier.size(48.dp)) {
                            Icon(
                                imageVector = if (state.isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                contentDescription = stringResource(R.string.player_toggle_fullscreen),
                                tint = ArchivalOffWhite
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val displayPos = if (isScrubbing) (scrubFraction * durationMs).toLong() else progress.positionMs
                            Text(
                                text = "${Nip71Parser.formatDuration(displayPos / 1000)} / ${Nip71Parser.formatDuration(progress.durationMs / 1000)}",
                                style = MaterialTheme.typography.labelMedium.merge(TabularNumeralStyle),
                                color = ArchivalOffWhite
                            )
                            if (activeChapter != null) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "· ${activeChapter.title}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ArchivalOffWhite.copy(alpha = 0.82f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                            }
                            if (state.playbackSpeed != 1.0f) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "${state.playbackSpeed}x",
                                    style = MaterialTheme.typography.labelSmall.merge(TabularNumeralStyle),
                                    color = ProjectionVermilion
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = onToggleFullscreen, modifier = Modifier.size(48.dp)) {
                                Icon(
                                    imageVector = if (state.isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                    contentDescription = stringResource(R.string.player_toggle_fullscreen),
                                    tint = ArchivalOffWhite
                                )
                            }
                        }

                        // Scrubber with Timeline Zap dots
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(30.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            val durSec = (durationMs / 1000f).coerceAtLeast(1f)
                            if (timelineZaps.isNotEmpty()) {
                                Canvas(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp)
                                        .height(16.dp)
                                ) {
                                    val cy = size.height / 2f
                                    timelineZaps.forEach { zap ->
                                        val ts = zap.timestampSeconds ?: return@forEach
                                        val x = (ts / durSec).coerceIn(0f, 1f) * size.width
                                        drawCircle(
                                            color = LightningGold,
                                            radius = 3.5.dp.toPx(),
                                            center = Offset(x, cy)
                                        )
                                    }
                                }
                            }

                            NostubeSlider(
                                value = currentFraction,
                                onValueChange = { frac ->
                                    isScrubbing = true
                                    scrubFraction = frac
                                },
                                onValueChangeFinished = {
                                    onSeekTo((scrubFraction * durationMs).toLong())
                                    isScrubbing = false
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = ProjectionVermilion,
                                    activeTrackColor = ProjectionVermilion,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.28f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(28.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
