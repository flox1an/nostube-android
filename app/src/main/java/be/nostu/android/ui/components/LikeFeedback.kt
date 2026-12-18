package be.nostu.android.ui.components
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import be.nostu.android.R

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import be.nostu.android.ui.theme.ArchivalOffWhite
import be.nostu.android.ui.theme.LightningGold
import be.nostu.android.ui.theme.ObsidianGround
import be.nostu.android.ui.theme.TabularNumeralStyle
import be.nostu.android.util.ignoringErrors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

val LoveRed = Color(0xFFFF2D55)
val LovePink = Color(0xFFFF6B8B)

/**
 * Synthesizes a warm, soft two-note "love pop + chime" sound effect (~190ms) using PCM AudioTrack.
 * Zero external assets, zero latency, never interrupts ExoPlayer audio focus.
 */
object LikeSoundPlayer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private const val SAMPLE_RATE = 44100

    private val lovePopPcm: ShortArray by lazy {
        val durationSec = 0.21
        val totalSamples = (SAMPLE_RATE * durationSec).toInt()
        val pcm = ShortArray(totalSamples)

        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE

            // Note 1: warm rising "plop" (0ms..95ms) — sweeps gently from 392Hz (G4) to 587Hz (D5)
            val env1 = if (t < 0.005) t / 0.005 else exp(-(t - 0.005) * 28.0)
            val freq1 = 392.0 + 195.0 * (1.0 - exp(-t * 32.0))
            val note1 = sin(2.0 * PI * freq1 * t) * env1 * 0.55

            // Note 2: bright loving harmonic chime starting at 48ms — 784Hz (G5) + soft 1175Hz (D6)
            val t2 = t - 0.048
            val note2 = if (t2 > 0.0) {
                val env2 = if (t2 < 0.006) t2 / 0.006 else exp(-(t2 - 0.006) * 16.0)
                val fundamental = sin(2.0 * PI * 784.0 * t2)
                val overtone = sin(2.0 * PI * 1174.66 * t2) * 0.35
                (fundamental + overtone) * env2 * 0.45
            } else 0.0

            val mixed = ((note1 + note2) * 0.52).coerceIn(-1.0, 1.0)
            pcm[i] = (mixed * Short.MAX_VALUE).toInt().toShort()
        }
        pcm
    }

    fun playLovePop() {
        scope.launch {
            ignoringErrors {
                val samples = lovePopPcm
                val bufferSizeBytes = samples.size * 2
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val format = AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
                val track = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(bufferSizeBytes)
                    .build()
                track.write(samples, 0, samples.size)
                track.play()
                delay(260)
                ignoringErrors {
                    track.stop()
                    track.release()
                }
            }
        }
    }
}

/**
 * Animated Heart icon with a double-heartbeat scale pulse, expanding glow ring,
 * radial sparkle burst, haptic feedback, and love pop sound on [burstTrigger].
 */
@Composable
fun AnimatedHeartBurstIcon(
    isLiked: Boolean,
    burstTrigger: Int,
    unlikedTint: Color = ArchivalOffWhite,
    iconSize: Dp = 27.dp,
    burstRadius: Dp = 37.dp,
    badgeColor: Color? = null,
    badgeSize: Dp = 48.dp,
    contentDescription: String = stringResource(R.string.like_label),
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val heartScale = remember { Animatable(1f) }
    val burstProgress = remember { Animatable(1f) }

    val heartColor by animateColorAsState(
        targetValue = if (isLiked) LoveRed else unlikedTint,
        animationSpec = tween(durationMillis = 220),
        label = "heartColor"
    )

    LaunchedEffect(burstTrigger) {
        if (burstTrigger > 0) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            LikeSoundPlayer.playLovePop()

            // Launch radial particle burst in parallel with the double-heartbeat pulse
            launch {
                burstProgress.snapTo(0f)
                burstProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 560, easing = FastOutSlowInEasing)
                )
            }
            // Lub-dub heartbeat pulse!
            heartScale.snapTo(0.75f)
            heartScale.animateTo(1.48f, tween(durationMillis = 120, easing = FastOutSlowInEasing))
            heartScale.animateTo(0.88f, tween(durationMillis = 90))
            heartScale.animateTo(1.24f, tween(durationMillis = 110, easing = FastOutSlowInEasing))
            heartScale.animateTo(1.0f, tween(durationMillis = 130))
        }
    }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        val progress = burstProgress.value
        if (progress < 0.99f) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val fade = (1f - progress).coerceIn(0f, 1f)
                val maxRadiusPx = burstRadius.toPx()

                // Expanding crimson ring
                val ringRadius = maxRadiusPx * (0.36f + 0.64f * progress)
                drawCircle(
                    color = LoveRed.copy(alpha = fade * 0.7f),
                    radius = ringRadius,
                    center = center,
                    style = Stroke(width = (3.5.dp.toPx() * fade).coerceAtLeast(1f))
                )

                // 6 orbiting sparkle dots
                val particleColors = listOf(LoveRed, LovePink, LightningGold, LoveRed, LovePink, Color.White)
                for (i in 0 until 6) {
                    val angleRad = (i * 60.0 - 15.0) * PI / 180.0
                    val dist = maxRadiusPx * (0.33f + 0.67f * progress)
                    val px = center.x + (cos(angleRad) * dist).toFloat()
                    val py = center.y + (sin(angleRad) * dist).toFloat()
                    val dotRadius = (3.6.dp.toPx() * (1f - progress * 0.7f)).coerceAtLeast(1f)
                    drawCircle(
                        color = particleColors[i].copy(alpha = fade),
                        radius = dotRadius,
                        center = Offset(px, py)
                    )
                }
            }
        }

        val iconContent: @Composable () -> Unit = {
            Icon(
                imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription = contentDescription,
                tint = heartColor,
                modifier = Modifier
                    .size(iconSize)
                    .scale(heartScale.value)
            )
        }

        if (badgeColor != null) {
            Box(
                modifier = Modifier
                    .size(badgeSize)
                    .background(badgeColor, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                iconContent()
            }
        } else {
            iconContent()
        }
    }
}

enum class LikeButtonStyle {
    /** Compact horizontal row for video detail action bars (22dp icon + count). */
    Inline,
    /** Vertical action rail item for Shorts (48dp circular badge + 27dp icon + label below). */
    Rail
}

/**
 * Reusable animated Heart like button shared by WatchScreen (`Inline`) and ShortsScreen (`Rail`).
 * Encapsulates optimistic local like state, burst trigger, count display, and reaction dispatch.
 */
@Composable
fun HeartLikeButton(
    videoId: String,
    isLiked: Boolean,
    reactionCount: Int,
    onLike: () -> Unit,
    modifier: Modifier = Modifier,
    canLike: Boolean = true,
    style: LikeButtonStyle = LikeButtonStyle.Inline,
    externalBurstTrigger: Int = 0,
    onBeforeLikeFeedback: (() -> Unit)? = null
) {
    var localLiked by remember(videoId) { mutableStateOf(false) }
    val effectivelyLiked = isLiked || localLiked
    var localBurstTick by remember(videoId) { mutableIntStateOf(0) }

    LaunchedEffect(externalBurstTrigger) {
        if (externalBurstTrigger > 0 && canLike) {
            localLiked = true
        }
    }

    val burstTrigger = localBurstTick + externalBurstTrigger
    val displayedCount = if (effectivelyLiked && reactionCount == 0) 1 else reactionCount

    val handleClick = {
        onBeforeLikeFeedback?.invoke()
        localBurstTick += 1
        if (canLike) {
            localLiked = true
        }
        if (!isLiked) {
            onLike()
        }
    }

    val interactionSource = remember { MutableInteractionSource() }

    when (style) {
        LikeButtonStyle.Inline -> {
            Row(
                modifier = modifier
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = handleClick
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                AnimatedHeartBurstIcon(
                    isLiked = effectivelyLiked,
                    burstTrigger = burstTrigger,
                    unlikedTint = MaterialTheme.colorScheme.onSurface,
                    iconSize = 22.dp,
                    burstRadius = 24.dp,
                    contentDescription = stringResource(R.string.like_label),
                    modifier = Modifier.size(22.dp)
                )
                if (displayedCount > 0) {
                    Text(
                        text = displayedCount.toString(),
                        style = MaterialTheme.typography.labelMedium.merge(TabularNumeralStyle),
                        color = if (effectivelyLiked) LoveRed else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        LikeButtonStyle.Rail -> {
            val badgeBgColor by animateColorAsState(
                targetValue = if (effectivelyLiked) LoveRed.copy(alpha = 0.24f) else Color.Black.copy(alpha = 0.42f),
                animationSpec = tween(durationMillis = 240),
                label = "heartBg"
            )
            val label = if (displayedCount > 0) displayedCount.toString() else stringResource(R.string.like_label)

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = modifier.clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = handleClick
                )
            ) {
                AnimatedHeartBurstIcon(
                    isLiked = effectivelyLiked,
                    burstTrigger = burstTrigger,
                    unlikedTint = ArchivalOffWhite,
                    iconSize = 27.dp,
                    burstRadius = 37.dp,
                    badgeColor = badgeBgColor,
                    badgeSize = 48.dp,
                    contentDescription = label,
                    modifier = Modifier.size(56.dp)
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (effectivelyLiked) LovePink else ArchivalOffWhite
                )
            }
        }
    }
}

data class FloatingHeartBurst(
    val id: Long,
    val position: Offset?, // null = center of screen
    val rotationDeg: Float
)

/**
 * Big glossy red heart pop overlay triggered when double-tapping a Short or tapping Like.
 */
@Composable
fun FloatingHeartBurstOverlay(
    burst: FloatingHeartBurst?,
    onFinished: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    if (burst == null) return

    val progress = remember(burst.id) { Animatable(0f) }
    val density = LocalDensity.current

    LaunchedEffect(burst.id) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 950, easing = FastOutSlowInEasing)
        )
        onFinished(burst.id)
    }

    val p = progress.value
    // Pop in punchily (0..0.24), hold & gently float up (0.24..0.66), dissolve smoothly (0.66..1.0)
    val scale = when {
        p < 0.20f -> 0.32f + (p / 0.20f) * 1.04f // 0.32 -> 1.36
        p < 0.34f -> 1.36f - ((p - 0.20f) / 0.14f) * 0.22f // 1.36 -> 1.14
        else -> 1.14f + ((p - 0.34f) / 0.66f) * 0.20f
    }
    val alpha = when {
        p < 0.12f -> p / 0.12f
        p < 0.66f -> 1f
        else -> (1f - (p - 0.66f) / 0.34f).coerceIn(0f, 1f)
    }
    val floatUpPx = with(density) { (-62.dp.toPx() * p).roundToInt() }
    val heartSizePx = with(density) { 148.dp.toPx() }

    Box(modifier = modifier.fillMaxSize()) {
        val placementMod = if (burst.position != null) {
            Modifier.offset {
                IntOffset(
                    x = (burst.position.x - heartSizePx / 2f).roundToInt(),
                    y = (burst.position.y - heartSizePx / 2f).roundToInt() + floatUpPx
                )
            }
        } else {
            Modifier
                .align(Alignment.Center)
                .offset { IntOffset(0, floatUpPx) }
        }

        Box(
            modifier = placementMod
                .size(148.dp)
                .scale(scale)
                .rotate(burst.rotationDeg)
                .alpha(alpha),
            contentAlignment = Alignment.Center
        ) {
            // Soft radial glow behind the heart
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                drawCircle(
                    color = LoveRed.copy(alpha = 0.36f * (1f - p * 0.55f)),
                    radius = size.minDimension * (0.38f + 0.18f * p),
                    center = center
                )
                for (i in 0 until 8) {
                    val angle = (i * 45.0) * PI / 180.0
                    val dist = size.minDimension * (0.30f + 0.30f * p)
                    drawCircle(
                        color = (if (i % 2 == 0) LovePink else LightningGold).copy(alpha = (1f - p).coerceIn(0f, 1f)),
                        radius = 4.4.dp.toPx() * (1f - p * 0.5f),
                        center = Offset(
                            center.x + (cos(angle) * dist).toFloat(),
                            center.y + (sin(angle) * dist).toFloat()
                        )
                    )
                }
            }
            Icon(
                imageVector = Icons.Rounded.Favorite,
                contentDescription = null,
                tint = LoveRed,
                modifier = Modifier.size(116.dp)
            )
        }
    }
}

val ElectricYellow = Color(0xFFFFD60A)
val ZapAmberGlow = Color(0xFFFFB703)

/**
 * Synthesizes an energetic, warm ascending golden Lightning chime (~320ms) when a NIP-57 Zap Receipt confirms.
 * Crisp electric attack + shimmering E-major triad (E5 -> G#5 -> B5 -> E6).
 */
object ZapSoundPlayer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private const val SAMPLE_RATE = 44100

    private val zapChimePcm: ShortArray by lazy {
        val durationSec = 0.34
        val totalSamples = (SAMPLE_RATE * durationSec).toInt()
        val pcm = ShortArray(totalSamples)
        // Ascending E-major triad shimmer (Hz, startSec, decayRate, amp)
        val notes = listOf(
            Triple(659.25, 0.000, 0.38),  // E5
            Triple(830.61, 0.042, 0.36),  // G#5
            Triple(987.77, 0.084, 0.38),  // B5
            Triple(1318.51, 0.126, 0.44), // E6
        )
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE
            var sum = 0.0
            for ((freq, start, amp) in notes) {
                val dt = t - start
                if (dt > 0.0) {
                    val env = if (dt < 0.004) dt / 0.004 else exp(-(dt - 0.004) * 14.0)
                    val fundamental = sin(2.0 * PI * freq * dt)
                    val shimmer = sin(2.0 * PI * freq * 2.0 * dt) * 0.28
                    sum += (fundamental + shimmer) * env * amp
                }
            }
            val clamped = (sum * 0.55).coerceIn(-1.0, 1.0)
            pcm[i] = (clamped * Short.MAX_VALUE).toInt().toShort()
        }
        pcm
    }

    fun playZapConfirmed() {
        scope.launch {
            ignoringErrors {
                val samples = zapChimePcm
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val format = AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
                val track = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(samples.size * 2)
                    .build()
                track.write(samples, 0, samples.size)
                track.play()
                delay(400)
                ignoringErrors {
                    track.stop()
                    track.release()
                }
            }
        }
    }
}

/**
 * Radiant, electric Zap button for Shorts:
 * - Pending: soft breathing golden halo while awaiting Lightning receipt
 * - Confirmed: stays glowing electric gold with golden halo ring + electric burst on receipt!
 */
@Composable
fun ShortZapRailAction(
    zapTotalSats: Long,
    isPending: Boolean,
    isZapped: Boolean,
    burstTrigger: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val boltScale = remember { Animatable(1f) }
    val burstProgress = remember { Animatable(1f) }

    val pendingTransition = rememberInfiniteTransition(label = "zapPending")
    val pendingPulse by pendingTransition.animateFloat(
        initialValue = 0.72f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(650, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "zapPendingAlpha"
    )

    val boltColor by animateColorAsState(
        targetValue = when {
            isZapped -> ElectricYellow
            isPending -> LightningGold.copy(alpha = pendingPulse)
            else -> LightningGold
        },
        animationSpec = tween(220),
        label = "zapBoltColor"
    )
    val badgeBg by animateColorAsState(
        targetValue = when {
            isZapped -> LightningGold.copy(alpha = 0.28f)
            isPending -> LightningGold.copy(alpha = 0.16f)
            else -> Color.Black.copy(alpha = 0.42f)
        },
        animationSpec = tween(240),
        label = "zapBg"
    )

    LaunchedEffect(burstTrigger) {
        if (burstTrigger > 0) {
            launch {
                burstProgress.snapTo(0f)
                burstProgress.animateTo(1f, tween(620, easing = FastOutSlowInEasing))
            }
            boltScale.snapTo(0.7f)
            boltScale.animateTo(1.58f, tween(110, easing = FastOutSlowInEasing))
            boltScale.animateTo(0.86f, tween(85))
            boltScale.animateTo(1.26f, tween(110, easing = FastOutSlowInEasing))
            boltScale.animateTo(1.0f, tween(130))
        }
    }

    val label = when {
        isPending -> stringResource(R.string.zap_pending)
        zapTotalSats > 0 -> "$zapTotalSats"
        else -> stringResource(R.string.watch_zap)
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick
        )
    ) {
        Box(
            modifier = Modifier.size(56.dp),
            contentAlignment = Alignment.Center
        ) {
            val progress = burstProgress.value
            if (progress < 0.99f) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val fade = (1f - progress).coerceIn(0f, 1f)
                    val r1 = (size.minDimension * 0.24f) + (size.minDimension * 0.46f * progress)
                    drawCircle(
                        color = ElectricYellow.copy(alpha = fade * 0.85f),
                        radius = r1,
                        center = center,
                        style = Stroke(width = (3.5.dp.toPx() * fade).coerceAtLeast(1f))
                    )
                    for (i in 0 until 8) {
                        val angleRad = (i * 45.0) * PI / 180.0
                        val inner = (size.minDimension * 0.24f) + (size.minDimension * 0.26f * progress)
                        val outer = inner + (8.dp.toPx() * fade)
                        drawLine(
                            color = (if (i % 2 == 0) ElectricYellow else Color.White).copy(alpha = fade),
                            start = Offset(center.x + (cos(angleRad) * inner).toFloat(), center.y + (sin(angleRad) * inner).toFloat()),
                            end = Offset(center.x + (cos(angleRad) * outer).toFloat(), center.y + (sin(angleRad) * outer).toFloat()),
                            strokeWidth = 2.4.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(badgeBg, CircleShape)
                    .then(
                        if (isZapped) {
                            Modifier.border(1.5.dp, ElectricYellow.copy(alpha = 0.85f), CircleShape)
                        } else if (isPending) {
                            Modifier.border(1.5.dp, LightningGold.copy(alpha = pendingPulse * 0.7f), CircleShape)
                        } else Modifier
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Bolt,
                    contentDescription = label,
                    tint = boltColor,
                    modifier = Modifier
                        .size(28.dp)
                        .scale(if (isPending) (0.94f + 0.12f * pendingPulse) else boltScale.value)
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.merge(TabularNumeralStyle),
            color = if (isZapped) ElectricYellow else LightningGold
        )
    }
}

data class ZapConfirmationEvent(
    val id: Long,
    val videoId: String,
    val amountSats: Long
)

/**
 * Full-screen golden Lightning celebration overlay triggered when a real NIP-57 `kind 9735`
 * Zap Receipt is confirmed on Nostr relays: glowing golden shockwave, electric rays,
 * bouncing luminous bolt, haptic thump, ascending chime sound, and `+X sats ⚡` badge.
 */
@Composable
fun ZapCelebrationOverlay(
    event: ZapConfirmationEvent?,
    onFinished: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    if (event == null) return

    val haptic = LocalHapticFeedback.current
    val progress = remember(event.id) { Animatable(0f) }
    val density = LocalDensity.current

    LaunchedEffect(event.id) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        ZapSoundPlayer.playZapConfirmed()
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 1150, easing = FastOutSlowInEasing)
        )
        onFinished(event.id)
    }

    val p = progress.value
    val scale = when {
        p < 0.16f -> 0.25f + (p / 0.16f) * 1.15f // 0.25 -> 1.40
        p < 0.28f -> 1.40f - ((p - 0.16f) / 0.12f) * 0.28f // 1.40 -> 1.12
        p < 0.40f -> 1.12f + ((p - 0.28f) / 0.12f) * 0.10f // subtle second surge
        else -> 1.22f - ((p - 0.40f) / 0.60f) * 0.12f
    }
    val alpha = when {
        p < 0.12f -> p / 0.12f
        p < 0.68f -> 1f
        else -> (1f - (p - 0.68f) / 0.32f).coerceIn(0f, 1f)
    }
    val floatUpPx = with(density) { (-48.dp.toPx() * p).roundToInt() }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .offset { IntOffset(0, floatUpPx) }
                .alpha(alpha)
        ) {
            Box(
                modifier = Modifier
                    .size(164.dp)
                    .scale(scale),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val glowFade = (1f - p * 0.55f).coerceIn(0f, 1f)

                    // Warm golden radial aura
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                ElectricYellow.copy(alpha = 0.52f * glowFade),
                                ZapAmberGlow.copy(alpha = 0.22f * glowFade),
                                Color.Transparent
                            ),
                            center = center,
                            radius = size.minDimension * 0.55f
                        ),
                        radius = size.minDimension * 0.55f,
                        center = center
                    )

                    // Expanding golden shockwave ring
                    val ringRadius = size.minDimension * (0.20f + 0.38f * p)
                    drawCircle(
                        color = ElectricYellow.copy(alpha = (1f - p).coerceIn(0f, 1f) * 0.85f),
                        radius = ringRadius,
                        center = center,
                        style = Stroke(width = (4.dp.toPx() * (1f - p)).coerceAtLeast(1f))
                    )

                    // 12 electric rays & golden sparks radiating outward
                    for (i in 0 until 12) {
                        val angle = (i * 30.0) * PI / 180.0
                        val rayFade = (1f - p).coerceIn(0f, 1f)
                        val startDist = size.minDimension * (0.22f + 0.18f * p)
                        val endDist = startDist + (if (i % 2 == 0) 16.dp.toPx() else 10.dp.toPx()) * rayFade
                        drawLine(
                            color = (if (i % 2 == 0) ElectricYellow else Color.White).copy(alpha = rayFade),
                            start = Offset(center.x + (cos(angle) * startDist).toFloat(), center.y + (sin(angle) * startDist).toFloat()),
                            end = Offset(center.x + (cos(angle) * endDist).toFloat(), center.y + (sin(angle) * endDist).toFloat()),
                            strokeWidth = if (i % 2 == 0) 3.dp.toPx() else 2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }

                Icon(
                    imageVector = Icons.Rounded.Bolt,
                    contentDescription = stringResource(R.string.zap_confirmed),
                    tint = ElectricYellow,
                    modifier = Modifier.size(96.dp)
                )
            }

            // Confirmed satoshi pill
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        Brush.horizontalGradient(listOf(ZapAmberGlow, ElectricYellow))
                    )
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Text(
                    text = pluralStringResource(R.plurals.zap_received_sats, event.amountSats.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), event.amountSats),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold).merge(TabularNumeralStyle),
                    color = ObsidianGround
                )
            }
        }
    }
}
