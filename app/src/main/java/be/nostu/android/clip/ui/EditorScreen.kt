package be.nostu.android.clip.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.FlipToBack
import androidx.compose.material.icons.rounded.FlipToFront
import androidx.compose.material.icons.rounded.FormatShapes
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Rotate90DegreesCw
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.CompositionPlayer
import be.nostu.android.clip.AudioSettings
import be.nostu.android.clip.ClipComposition
import be.nostu.android.clip.ClipMedia
import be.nostu.android.clip.ClipOverlay
import be.nostu.android.clip.ClipOverlays
import be.nostu.android.clip.ClipProject
import be.nostu.android.clip.ClipSource
import be.nostu.android.clip.ClipStudioViewModel
import be.nostu.android.clip.DEFAULT_FRAME
import be.nostu.android.clip.EditorMode
import be.nostu.android.clip.Fit
import be.nostu.android.clip.LiveOverlaySnapshot
import be.nostu.android.clip.MAX_SECONDS
import be.nostu.android.clip.MIN_CLIP
import be.nostu.android.clip.OverlayKeyframe
import be.nostu.android.clip.OverlayKind
import be.nostu.android.clip.SPEEDS
import be.nostu.android.clip.Segment
import be.nostu.android.clip.VoiceRecorder
import be.nostu.android.clip.VoiceTake
import be.nostu.android.clip.clipString
import be.nostu.android.clip.ct
import be.nostu.android.clip.formatDuration
import be.nostu.android.clip.formatNumber
import be.nostu.android.clip.secondsLabel
import be.nostu.android.clip.speedLabel
import be.nostu.android.ui.components.NostubeSlider
import be.nostu.android.util.ignoringErrors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private enum class EditorPanel { None, Style, Music, Transition, Text, Sticker, OverlayEffects }
private enum class EditorTray { None, Speed, Volume, Frame }

@UnstableApi
@Composable
fun EditorScreen(
    vm: ClipStudioViewModel,
    pickVideos: () -> Unit,
    pickMusic: (AudioSettings, (AudioSettings?) -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val project = vm.project
    val active = project.active ?: return
    val annotating = vm.editorMode == EditorMode.Annotate

    var panel by remember { mutableStateOf(EditorPanel.None) }
    var textInitialTab by remember { mutableStateOf(TextEditorTab.Font) }
    var tray by remember { mutableStateOf(EditorTray.None) }
    var transitionSegmentId by remember { mutableStateOf<String?>(null) }
    var editingOverlayId by remember { mutableStateOf<String?>(null) }
    var textPreview by remember { mutableStateOf<ClipOverlay?>(null) }
    var liveLookPreview by remember { mutableStateOf<Pair<String, Float>?>(null) }
    var autoPlayOnReady by remember { mutableStateOf(false) }
    var previewSeekSeconds by remember { mutableStateOf<Double?>(null) }
    var lookFrame by remember { mutableStateOf<Bitmap?>(null) }

    val liveOverlays = remember { AtomicReference(LiveOverlaySnapshot()) }
    var liveOverlayVersion by remember { mutableStateOf(0L) }

    // Read only in leaves, effects, draw lambdas and click handlers: a read in this body recomposes the whole editor 20x/s while playing.
    val filmTime = remember { mutableDoubleStateOf(0.0) }
    val imageStickerPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.addImageOverlay(uri, filmTime.value)
    }

    // ── Voiceover recorder ──
    val voiceRecorder = remember { VoiceRecorder(context) }
    var recordingVoice by remember { mutableStateOf(false) }
    var voiceStartFilmTime by remember { mutableDoubleStateOf(0.0) }
    var pendingVoiceStart by remember { mutableStateOf(false) }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && pendingVoiceStart) {
            pendingVoiceStart = false
            runCatching { voiceRecorder.start() }.onSuccess { recordingVoice = true }
                .onFailure { vm.showToast(clipString(context, "voice.failed")) }
        } else if (!granted) {
            pendingVoiceStart = false
            vm.showToast(clipString(context, "voice.denied"))
        }
    }
    DisposableEffect(Unit) { onDispose { voiceRecorder.stop() } }

    // ── Player: same Composition the exporter renders; recreated per timelineVersion or surface recreation ──
    var playerResetNonce by remember { mutableStateOf(0) }
    val player = remember(vm.timelineVersion, playerResetNonce) { CompositionPlayer.Builder(context).build() }
    var surface by remember { mutableStateOf<SurfaceView?>(null) }
    var surfaceResizeNonce by remember { mutableStateOf(0) }
    var hadSurfaceDestroyed by remember { mutableStateOf(false) }
    var playing by remember(player) { mutableStateOf(false) }
    var playerReady by remember(player) { mutableStateOf(false) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) { vm.showToast(clipString(context, "export.clipUnreadable")) }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener); player.release() }
    }
    LaunchedEffect(player, surface) { surface?.let { player.setVideoSurfaceView(it) } }
    // Redraw current frame when the SurfaceView resizes while paused (without clearing the surface!)
    LaunchedEffect(surfaceResizeNonce, annotating, playerReady) {
        if (!playerReady || playing) return@LaunchedEffect
        delay(40)
        val sv = surface ?: return@LaunchedEffect
        ignoringErrors {
            player.setVideoSurfaceView(sv)
            val ms = (filmTime.value * 1000).toLong().coerceAtLeast(0L)
            player.seekTo(ms)
        }
    }

    fun offsetOf(segment: Segment): Double {
        val idx = project.segments.indexOfFirst { it.id == segment.id }
        if (idx < 0) return 0.0
        return ClipProject.starts(project.segments)[idx]
    }
    fun seekFilm(seconds: Double) {
        val clamped = seconds.coerceIn(0.0, max(0.0, project.filmLength - 0.01))
        filmTime.value = clamped
        if (playerReady) ignoringErrors { player.seekTo((clamped * 1000).toLong()) }
    }
    fun seekToHead() {
        if (annotating) {
            vm.head?.let { seekFilm(it) }
            return
        }
        val seg = project.active ?: return
        val h = vm.head
        seekFilm(offsetOf(seg) + if (h != null) (h.coerceIn(seg.start, seg.end) - seg.start) / seg.speed else 0.0)
    }

    LaunchedEffect(player) {
        val ok = runCatching {
            player.setComposition(
                ClipComposition.build(
                    vm.project,
                    vm.sources.toMap(),
                    vm.tracks.toMap(),
                    vm.voiceFiles.toMap(),
                    forExport = false,
                    liveOverlays = liveOverlays,
                ),
            )
            surface?.let { player.setVideoSurfaceView(it) }
            player.prepare()
        }.onFailure {
            android.util.Log.e("ClipEditor", "CompositionPlayer failed", it)
            vm.showToast(clipString(context, "export.clipUnreadable"))
        }.isSuccess
        playerReady = ok
        if (ok) {
            val target = previewSeekSeconds
            previewSeekSeconds = null
            if (target != null) seekFilm(target) else seekToHead()
            if (autoPlayOnReady) {
                autoPlayOnReady = false
                player.play()
            }
        }
    }
    LaunchedEffect(vm.seekNonce, playerReady) { if (playerReady) seekToHead() }
    LaunchedEffect(annotating) {
        if (annotating && vm.head == null) {
            vm.head = filmTime.value
        }
    }
    LaunchedEffect(playing) {
        while (playing) {
            val pos = player.currentPosition / 1000.0
            filmTime.value = pos
            if (panel == EditorPanel.Style) {
                val seg = vm.project.active
                if (seg != null) {
                    val segStart = offsetOf(seg)
                    val segEnd = segStart + seg.length
                    if (pos >= segEnd - 0.05) seekFilm(segStart)
                }
            } else if (annotating) {
                vm.head = pos
                if (recordingVoice && pos >= vm.project.filmLength - 0.08) {
                    recordingVoice = false
                    player.pause()
                    voiceRecorder.stop()?.let { (file, dur) -> vm.addVoiceTake(file, voiceStartFilmTime, dur) }
                }
            } else {
                val p = vm.project
                val starts = ClipProject.starts(p.segments)
                val idx = p.segments.indices.lastOrNull { pos >= starts[it] } ?: 0
                val seg = p.segments.getOrNull(idx)
                if (seg != null) {
                    vm.followPlayback(seg.id)
                    vm.head = (seg.start + (pos - starts[idx]).coerceAtLeast(0.0) * seg.speed).coerceIn(seg.start, seg.end)
                }
            }
            delay(50)
        }
    }

    fun togglePlay() {
        if (!playerReady) return
        if (player.isPlaying) { player.pause(); return }
        if (player.playbackState == Player.STATE_ENDED || filmTime.value >= project.filmLength - 0.05) seekFilm(0.0)
        player.play()
    }

    fun toggleVoice() {
        if (recordingVoice) {
            recordingVoice = false
            player.pause()
            voiceRecorder.stop()?.let { (file, dur) -> vm.addVoiceTake(file, voiceStartFilmTime, dur) }
            return
        }
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        voiceStartFilmTime = filmTime.value
        if (!granted) {
            pendingVoiceStart = true
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        runCatching { voiceRecorder.start() }.onSuccess {
            recordingVoice = true
            if (playerReady) player.play()
        }.onFailure {
            vm.showToast(clipString(context, "voice.failed"))
        }
    }

    // Frame peek while dragging clip trim handles
    var peekHead by remember { mutableStateOf<Double?>(null) }
    var peek by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(peekHead, active.sourceId) {
        val h = peekHead
        if (h == null) { peek = null; return@LaunchedEffect }
        val source = vm.sources[active.sourceId] ?: return@LaunchedEffect
        peek = withContext(Dispatchers.IO) { ClipMedia.frameAt(source.file, h, 540) }
    }

    fun openStyle() {
        player.pause()
        tray = EditorTray.None
        val source = vm.sources[active.sourceId]
        val at = vm.head ?: active.start
        lookFrame = source?.let { ClipMedia.frameAt(it.file, at, 192) }
        panel = EditorPanel.Style
    }

    fun openTransition(segId: String) {
        player.pause()
        tray = EditorTray.None
        transitionSegmentId = segId
        val seg = project.segments.firstOrNull { it.id == segId }
        val source = seg?.let { vm.sources[it.sourceId] }
        lookFrame = source?.let { ClipMedia.frameAt(it.file, seg.start, 192) }
        panel = EditorPanel.Transition
    }

    val selectedOverlay = vm.selectedElementId?.let { id -> project.overlays.firstOrNull { it.id == id } }
    val selectedVoice = vm.selectedElementId?.let { id -> project.voices.firstOrNull { it.id == id } }
    var dragOverlay by remember { mutableStateOf<ClipOverlay?>(null) }
    var snapCenterX by remember { mutableStateOf(false) }
    var snapCenterY by remember { mutableStateOf(false) }
    LaunchedEffect(selectedOverlay?.id, annotating, playing) {
        dragOverlay = null
        snapCenterX = false
        snapCenterY = false
    }

    // Paused video frame for instant 60fps Blend Mode preview in Compose Canvas when paused
    var pausedFrame by remember { mutableStateOf<Pair<Bitmap, be.nostu.android.clip.ClipSource>?>(null) }
    val hasBlendedOverlay = remember(project.overlays, textPreview) {
        project.overlays.any { it.blend != "normal" } || (textPreview?.blend != null && textPreview?.blend != "normal")
    }
    PausedFrameEffect(playing, annotating, hasBlendedOverlay, project.segments, vm.sources, filmTime) { pausedFrame = it }

    // Only activate GLSL overlay shader in preview while actively PLAYING with blended overlays;
    // Compose Canvas is the single source of truth for all paused/editing/normal overlays!
    LaunchedEffect(project.overlays, annotating, playing, hasBlendedOverlay) {
        liveOverlayVersion += 1L
        val activeGl = annotating && playing && hasBlendedOverlay
        liveOverlays.set(
            LiveOverlaySnapshot(
                overlays = if (activeGl) project.overlays else emptyList(),
                enabled = activeGl,
                version = liveOverlayVersion,
            ),
        )
    }

    // Release drag state shortly after gesture settles
    LaunchedEffect(dragOverlay) {
        val cur = dragOverlay ?: return@LaunchedEffect
        delay(120)
        if (dragOverlay == cur) {
            dragOverlay = null
            snapCenterX = false
            snapCenterY = false
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            // ── Top bar (hidden when inline TextPanel takes over the header) ──
            Row(
                Modifier.fillMaxWidth()
                    .alpha(if (panel == EditorPanel.Text) 0f else 1f)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlyphButton(Icons.AutoMirrored.Rounded.ArrowBack, ct(if (annotating) "result.back" else "editor.moreClips")) {
                    player.pause()
                    if (annotating) vm.switchEditorMode(EditorMode.Cut) else vm.goCamera()
                }
                GlyphButton(Icons.AutoMirrored.Rounded.Undo, ct("editor.undo"), enabled = project.history.isNotEmpty(), size = 38.dp, iconSize = 22.dp) { vm.undo() }
                GlyphButton(Icons.AutoMirrored.Rounded.Redo, ct("editor.redo"), enabled = project.future.isNotEmpty(), size = 38.dp, iconSize = 22.dp) { vm.redo() }

                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (annotating) {
                        Text(ct("annotation.title"), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    } else {
                        val track = vm.currentTrack
                        Row(
                            Modifier.clip(RoundedCornerShape(999.dp)).background(Veil).clickable {
                                player.pause()
                                if (track == null) pickMusic(AudioSettings(original = project.audio.original, music = 1f, voice = project.audio.voice)) { audio -> if (audio != null) { vm.setAudioCommitted(audio); panel = EditorPanel.Music } }
                                else panel = EditorPanel.Music
                            }.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(Icons.Rounded.MusicNote, null, tint = if (track != null) RecordRed else Color.White, modifier = Modifier.size(16.dp))
                            Text(track?.name ?: ct("music"), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 110.dp))
                        }
                    }
                }
                Pill(ct("editor.next"), primary = true) {
                    player.pause()
                    tray = EditorTray.None
                    if (annotating) vm.openPublish() else vm.switchEditorMode(EditorMode.Annotate)
                }
            }

            // ── Stage (9:16 video + interactive overlays + Annotate right rail) ──
            Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.fillMaxHeight().aspectRatio(9f / 16f, matchHeightConstraintsFirst = true).clip(RoundedCornerShape(10.dp)).background(Color(0xFF0A0A0A))
                        .clickable(enabled = !annotating || selectedOverlay == null, onClickLabel = ct(if (playing) "editor.pause" else "editor.play")) { togglePlay() },
                ) {
                    AndroidView(
                        factory = { ctx ->
                            SurfaceView(ctx).also { v ->
                                v.holder.addCallback(object : SurfaceHolder.Callback {
                                    override fun surfaceCreated(holder: SurfaceHolder) {
                                        if (hadSurfaceDestroyed) {
                                            hadSurfaceDestroyed = false
                                            previewSeekSeconds = filmTime.value
                                            playerResetNonce++
                                        } else {
                                            surfaceResizeNonce++
                                        }
                                    }
                                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                                        surfaceResizeNonce++
                                    }
                                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                                        hadSurfaceDestroyed = true
                                    }
                                })
                                surface = v
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                    peek?.let { Image(it.asImageBitmap(), null, contentScale = if (vm.sources[active.sourceId]?.fit == Fit.Cover) ContentScale.Crop else ContentScale.Fit, modifier = Modifier.fillMaxSize().background(Color.Black)) }
                    // Instant colour-slider preview while dragging strength in StylePanel
                    val sliderPreview = liveLookPreview
                    val previewBmp = lookFrame
                    if (sliderPreview != null && previewBmp != null) {
                        val l = be.nostu.android.clip.lookById(sliderPreview.first)
                        Image(
                            previewBmp.asImageBitmap(), null,
                            contentScale = if (vm.sources[active.sourceId]?.fit == Fit.Cover) ContentScale.Crop else ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().background(Color.Black).lookFilter(l, sliderPreview.second).lookVignette(l, sliderPreview.second),
                        )
                    }

                    // Interactive selection box, drag preview, snap guides & safe-zone overlay
                    // (Actual overlay pixels & blend modes are rendered directly in OpenGL via OverlayBlendGlEffect!)
                    val currentOverlays by rememberUpdatedState(project.overlays)
                    val currentTime by rememberUpdatedState(filmTime)
                    val currentSelected by rememberUpdatedState(selectedOverlay)

                    Canvas(
                        Modifier.fillMaxSize()
                            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                            .then(
                                if (annotating) {
                                    Modifier
                                        .pointerInput(Unit) {
                                            var lastTapTime = 0L
                                            var lastTapId: String? = null
                                            awaitEachGesture {
                                                val down = awaitFirstDown(requireUnconsumed = false)
                                                val startPos = down.position
                                                while (true) {
                                                    val ev = awaitPointerEvent()
                                                    if (ev.changes.none { it.pressed }) {
                                                        val endPos = ev.changes.first().position
                                                        if ((endPos - startPos).getDistance() < 16f) {
                                                            val hit = ClipOverlays.overlayAt(currentOverlays, currentTime.value, size.width.toFloat(), size.height.toFloat(), startPos.x, startPos.y)
                                                            if (hit != null) {
                                                                player.pause()
                                                                val now = System.currentTimeMillis()
                                                                if (hit.kind == OverlayKind.Text && lastTapId == hit.id && now - lastTapTime < 340L) {
                                                                    editingOverlayId = hit.id
                                                                    textInitialTab = TextEditorTab.Font
                                                                    panel = EditorPanel.Text
                                                                    lastTapId = null
                                                                } else {
                                                                    vm.selectedElementId = hit.id
                                                                    lastTapId = hit.id
                                                                    lastTapTime = now
                                                                }
                                                            } else if (currentSelected != null) {
                                                                vm.selectedElementId = null
                                                                lastTapId = null
                                                            } else {
                                                                togglePlay()
                                                            }
                                                        }
                                                        break
                                                    }
                                                }
                                            }
                                        }
                                        .pointerInput(selectedOverlay?.id) {
                                            val sel = selectedOverlay ?: return@pointerInput
                                            var cur = sel
                                            detectTransformGestures { _, pan, zoom, rotationDeg ->
                                                val tf = cur.transformAt(currentTime.value)
                                                var nx = (tf.x + pan.x / size.width).coerceIn(0.05f, 0.95f)
                                                var ny = (tf.y + pan.y / size.height).coerceIn(0.05f, 0.95f)
                                                val snappedX = abs(nx - 0.5f) < 0.02f
                                                val snappedY = abs(ny - 0.5f) < 0.02f
                                                if (snappedX) nx = 0.5f
                                                if (snappedY) ny = 0.5f
                                                snapCenterX = snappedX
                                                snapCenterY = snappedY

                                                val maxSize = if (cur.kind == OverlayKind.Image) 2.5f else 0.95f
                                                val nSize = (tf.size * zoom).coerceIn(0.04f, maxSize)
                                                val nRot = tf.rotation + Math.toRadians(rotationDeg.toDouble()).toFloat()

                                                val next = if (cur.keyframes.isNotEmpty()) {
                                                    val t = currentTime.value.coerceIn(cur.start, cur.end)
                                                    val kfs = cur.keyframes.filterNot { abs(it.time - t) < 0.08 } +
                                                        OverlayKeyframe(t, nx, ny, nSize, nRot)
                                                    cur.copy(x = nx, y = ny, size = nSize, rotation = nRot, keyframes = kfs.sortedBy { it.time })
                                                } else {
                                                    cur.copy(x = nx, y = ny, size = nSize, rotation = nRot)
                                                }
                                                cur = next
                                                dragOverlay = next
                                                vm.updateOverlay(sel.id) { next }
                                            }
                                        }
                                } else Modifier,
                            ),
                    ) {
                        val dragging = dragOverlay
                        val displayOverlays = run {
                            var list = project.overlays
                            dragging?.let { d -> list = list.map { if (it.id == d.id) d else it } }
                            textPreview?.let { tp ->
                                list = if (list.any { it.id == tp.id }) list.map { if (it.id == tp.id) tp else it } else list + tp
                            }
                            list
                        }

                        // Single source of truth for overlay rendering in Annotate mode only
                        // (Cut mode stays clean video without overlays!)
                        val glHandlesPlayback = playing && hasBlendedOverlay
                        if (annotating && !glHandlesPlayback) {
                            drawIntoCanvas { canvas ->
                                val nc = canvas.nativeCanvas
                                val pf = pausedFrame
                                if (!playing && hasBlendedOverlay && pf != null && !pf.first.isRecycled) {
                                    val (bmp, src) = pf
                                    val rw = bmp.width.toFloat().coerceAtLeast(1f)
                                    val rh = bmp.height.toFloat().coerceAtLeast(1f)
                                    val sc = if (src.fit == Fit.Cover) max(size.width / rw, size.height / rh) else min(size.width / rw, size.height / rh)
                                    val m = android.graphics.Matrix().apply {
                                        postTranslate(-rw / 2f, -rh / 2f)
                                        postScale(if (src.mirror) -sc else sc, sc)
                                        postTranslate(size.width / 2f, size.height / 2f)
                                    }
                                    nc.drawColor(android.graphics.Color.BLACK)
                                    nc.drawBitmap(bmp, m, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                                }

                                for (o in displayOverlays) {
                                    val inRange = filmTime.value >= o.start - 0.001 && filmTime.value <= o.end + 0.001
                                    val isTypingPreview = o.id == textPreview?.id
                                    if (inRange || isTypingPreview) {
                                        val drawTime = if (o.id == dragging?.id || isTypingPreview) null else filmTime.value
                                        if (!playing && hasBlendedOverlay) {
                                            ClipOverlays.drawSingleBlended(nc, o, size.width, size.height, drawTime)
                                        } else {
                                            ClipOverlays.drawSingle(nc, o, size.width, size.height, drawTime)
                                        }
                                    }
                                }
                            }
                        }

                        if (dragging != null) {
                            // Shorts safe-zone guide while positioning
                            val safeStroke = Stroke(width = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f)))
                            drawRect(
                                color = Color.White.copy(alpha = 0.22f),
                                topLeft = Offset(size.width * 0.06f, size.height * 0.10f),
                                size = androidx.compose.ui.geometry.Size(size.width * 0.78f, size.height * 0.70f),
                                style = safeStroke,
                            )
                            // Magnetic center snap lines
                            if (snapCenterX) {
                                drawLine(Color(0xFFF5A623), Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), strokeWidth = 2.5f)
                            }
                            if (snapCenterY) {
                                drawLine(Color(0xFFF5A623), Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), strokeWidth = 2.5f)
                            }
                        }

                        val shown = dragging ?: selectedOverlay
                        val shownVisible = shown != null && (shown.id == dragging?.id || (filmTime.value >= shown.start - 0.001 && filmTime.value <= shown.end + 0.001))
                        if (shown != null && shownVisible && textPreview == null && annotating) {
                            val tf = if (dragging != null) be.nostu.android.clip.OverlayTransform(dragging.x, dragging.y, dragging.size, dragging.rotation) else shown.transformAt(filmTime.value)
                            val box = ClipOverlays.measure(shown, size.width, sizeOverride = tf.size)
                            val pad = size.width * 0.02f
                            drawIntoCanvas { canvas ->
                                canvas.nativeCanvas.save()
                                canvas.nativeCanvas.translate(tf.x * size.width, tf.y * size.height)
                                canvas.nativeCanvas.rotate(Math.toDegrees(tf.rotation.toDouble()).toFloat())
                                drawRect(
                                    color = Color.White,
                                    topLeft = Offset(-box.w / 2f - pad, -box.h / 2f - pad),
                                    size = androidx.compose.ui.geometry.Size(box.w + pad * 2f, box.h + pad * 2f),
                                    style = Stroke(width = 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))),
                                )
                                canvas.nativeCanvas.restore()
                            }
                        }
                    }

                    if (recordingVoice) {
                        Row(
                            Modifier.align(Alignment.TopCenter).padding(top = 10.dp).clip(RoundedCornerShape(999.dp)).background(RecordRed).clickable { toggleVoice() }.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(Color.White))
                            Text(ct("voice.recording"), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (!annotating) {
                        FilmClockText(filmTime, project.filmLength, Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp), style = labelStyle.copy(fontSize = 12.sp))
                    }
                }
            }

            // ── Bottom area: fixed height across Cut & Annotate so the 9:16 SurfaceView NEVER resizes or shifts ──
            Column(
                Modifier.fillMaxWidth().height(228.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
            if (annotating) {
                // Compact transport scrubber
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlyphButton(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, ct(if (playing) "editor.play" else "editor.pause"), size = 36.dp) { togglePlay() }
                    FilmScrubber(
                        filmTime = filmTime,
                        filmLength = project.filmLength,
                        onSeek = { player.pause(); seekFilm(it); vm.head = it },
                        modifier = Modifier.weight(1f).height(32.dp).systemGestureExclusion(),
                    )
                    FilmClockText(filmTime, project.filmLength, Modifier.padding(start = 6.dp), color = Muted, fontSize = 11.sp)
                }

                // Contextual bottom dock: Selected Overlay / Selected Voice / Idle (Mini-Timeline + 4 Add Tools)
                if (selectedOverlay != null) {
                    val sortedKfs = remember(selectedOverlay.keyframes) { selectedOverlay.keyframes.sortedBy { it.time } }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "${ct(when (selectedOverlay.kind) { OverlayKind.Text -> "text"; OverlayKind.Sticker -> "sticker"; OverlayKind.Image -> "overlay.image" })} · ${formatDuration(selectedOverlay.start)}–${formatDuration(selectedOverlay.end)}",
                            style = labelStyle.copy(fontSize = 12.sp),
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        KeyframeNav(
                            keyframes = sortedKfs,
                            filmTime = filmTime,
                            onSeekTo = { player.pause(); seekFilm(it) },
                            onClearAll = { vm.clearKeyframes(selectedOverlay.id) },
                        )
                        TextButton(
                            onClick = { vm.selectedElementId = null },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        ) {
                            Text(ct("done"), color = RecordRedText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    ElementTimingBar(
                        start = selectedOverlay.start,
                        end = selectedOverlay.end,
                        filmLength = project.filmLength,
                        head = filmTime,
                        keyframeTimes = sortedKfs.map { it.time },
                        onSeek = { player.pause(); seekFilm(it) },
                        onCommit = { s, e -> vm.updateOverlay(selectedOverlay.id) { it.copy(start = s, end = e) } },
                    )
                    val layerIdx = project.overlays.indexOfFirst { it.id == selectedOverlay.id }
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (selectedOverlay.kind == OverlayKind.Text) {
                            ToolButton(Icons.Rounded.Edit, ct("text.edit")) {
                                player.pause()
                                editingOverlayId = selectedOverlay.id
                                textInitialTab = TextEditorTab.Font
                                panel = EditorPanel.Text
                            }
                            ToolButton(Icons.Rounded.FormatShapes, ct("text.tabStyle"), on = selectedOverlay.style != "plain") {
                                player.pause()
                                editingOverlayId = selectedOverlay.id
                                textInitialTab = TextEditorTab.Style
                                panel = EditorPanel.Text
                            }
                            ToolButton(Icons.Rounded.Contrast, ct("text.tabBlend"), on = selectedOverlay.blend != "normal") {
                                player.pause()
                                editingOverlayId = selectedOverlay.id
                                textInitialTab = TextEditorTab.Blend
                                panel = EditorPanel.Text
                            }
                            ToolButton(Icons.Rounded.AutoAwesome, ct("text.tabMotion"), on = selectedOverlay.animation != "none") {
                                player.pause()
                                editingOverlayId = selectedOverlay.id
                                textInitialTab = TextEditorTab.Motion
                                panel = EditorPanel.Text
                            }
                        } else {
                            ToolButton(Icons.Rounded.Tune, ct("overlay.effects"), on = selectedOverlay.blend != "normal" || selectedOverlay.animation != "none" || selectedOverlay.opacity < 0.99f) {
                                player.pause()
                                panel = EditorPanel.OverlayEffects
                            }
                        }
                        KeyframeToggle(sortedKfs, filmTime) {
                            player.pause()
                            vm.toggleKeyframe(selectedOverlay.id, filmTime.value)
                        }
                        if (project.overlays.size >= 2) {
                            ToolButton(Icons.Rounded.FlipToFront, ct("layer.forward"), enabled = layerIdx in 0 until project.overlays.lastIndex) {
                                vm.moveOverlayLayer(selectedOverlay.id, +1)
                            }
                            ToolButton(Icons.Rounded.FlipToBack, ct("layer.backward"), enabled = layerIdx > 0) {
                                vm.moveOverlayLayer(selectedOverlay.id, -1)
                            }
                        }
                        ToolButton(Icons.Rounded.ContentCopy, ct("duplicate")) { vm.duplicateOverlay(selectedOverlay.id) }
                        ToolButton(Icons.Rounded.Delete, ct("delete"), danger = true) { vm.removeElement(selectedOverlay.id) }
                    }
                } else if (selectedVoice != null) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "${ct("voice")} · ${formatDuration(selectedVoice.at)}–${formatDuration(selectedVoice.at + selectedVoice.duration)}",
                            style = labelStyle.copy(fontSize = 12.sp),
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { vm.selectedElementId = null }) {
                            Text(ct("done"), color = RecordRedText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    ElementTimingBar(
                        start = selectedVoice.at,
                        end = selectedVoice.at + selectedVoice.duration,
                        filmLength = project.filmLength,
                        head = filmTime,
                        lower = max(0.0, selectedVoice.at - selectedVoice.offset),
                        upper = min(project.filmLength, selectedVoice.at - selectedVoice.offset + selectedVoice.sourceDuration),
                        onSeek = { player.pause(); seekFilm(it) },
                        onCommit = { s, e -> vm.trimVoice(selectedVoice.id, s, e) },
                    )
                    var vVol by remember(project.audio.voice) { mutableFloatStateOf(project.audio.voice) }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            SliderRow(
                                ct("volume"), vVol * 100f, 0f..100f, "${(vVol * 100).toInt()}",
                                { vVol = it / 100f },
                                { vm.setAudioCommitted(project.audio.copy(voice = vVol)) },
                            )
                        }
                        GlyphButton(Icons.Rounded.Delete, ct("delete"), tint = RecordRedText) { vm.removeElement(selectedVoice.id) }
                    }
                } else {
                    // Compact Mini-Timeline showing all overlays & voices as tappable colored tracks
                    MiniOverlayTimeline(
                        overlays = project.overlays,
                        voices = project.voices,
                        filmLength = project.filmLength,
                        head = filmTime,
                        onSelectOverlay = { o ->
                            player.pause()
                            vm.selectedElementId = o.id
                            seekFilm(o.start)
                        },
                        onSelectVoice = { v ->
                            player.pause()
                            vm.selectedElementId = v.id
                            seekFilm(v.at)
                        },
                    )

                    // Clean 4-item bottom dock
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ToolButton(Icons.Rounded.Title, ct("text")) {
                            player.pause()
                            editingOverlayId = null
                            textInitialTab = TextEditorTab.Font
                            panel = EditorPanel.Text
                        }
                        ToolButton(Icons.Rounded.EmojiEmotions, ct("sticker")) {
                            player.pause()
                            panel = EditorPanel.Sticker
                        }
                        ToolButton(Icons.Rounded.Image, ct("overlay.image")) {
                            player.pause()
                            vm.head = filmTime.value
                            imageStickerPicker.launch(arrayOf("image/*"))
                        }
                        ToolButton(Icons.Rounded.Mic, ct("voice"), on = recordingVoice) { toggleVoice() }
                    }
                }
            } else {
                // ── Cut mode: Clip strip with transition joins + Trim bar + 8 tools ──
                val listState = rememberLazyListState()
                LazyRow(Modifier.fillMaxWidth().padding(vertical = 6.dp), state = listState, contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    itemsIndexed(project.segments, key = { _, s -> s.id }) { i, s ->
                        if (i > 0) {
                            Box(
                                Modifier.size(28.dp).clip(CircleShape)
                                    .background(if (s.transition != "none") RecordRed else Veil)
                                    .clickable { openTransition(s.id) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.SwapHoriz, ct("transition.title"), tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                        }
                        val urls = vm.thumbs[s.sourceId].orEmpty()
                        val thumb = urls.getOrNull(min(urls.size - 1, ((s.start / s.duration) * urls.size).toInt()))
                        Box(
                            Modifier.size(46.dp, 66.dp).clip(RoundedCornerShape(7.dp)).background(Raised)
                                .border(if (s.id == active.id) 2.dp else 0.dp, if (s.id == active.id) RecordRed else Color.Transparent, RoundedCornerShape(7.dp))
                                .clickable { player.pause(); tray = EditorTray.None; vm.select(s.id) },
                        ) {
                            if (thumb != null) Image(thumb.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().then(if (vm.sources[s.sourceId]?.mirror == true) Modifier.scale(-1f, 1f) else Modifier))
                            if (s.volume == 0f) Icon(Icons.AutoMirrored.Rounded.VolumeOff, null, tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(3.dp).size(14.dp))
                            Text(secondsLabel(s.length), style = labelStyle.copy(fontSize = 10.sp), modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp))
                        }
                    }
                    item {
                        Box(
                            Modifier.size(46.dp, 66.dp).clip(RoundedCornerShape(7.dp)).background(Veil).alpha(if (vm.remaining < MIN_CLIP) 0.35f else 1f)
                                .clickable(enabled = vm.remaining >= MIN_CLIP, onClickLabel = ct("editor.addFromGallery")) { player.pause(); pickVideos() },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Add, ct("editor.addFromGallery"), tint = Color.White) }
                    }
                }
                LaunchedEffect(active.id) { project.segments.indexOfFirst { it.id == active.id }.takeIf { it >= 0 }?.let { listState.animateScrollToItem(it) } }

                // Trim label with Earlier/Later arrows
                val index = project.segments.indexOf(active)
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlyphButton(Icons.Rounded.ChevronLeft, ct("editor.earlier"), enabled = index > 0, size = 34.dp, iconSize = 22.dp) { vm.move(-1) }
                    Text(
                        "${ct("editor.clipOf", "n" to index + 1, "count" to project.segments.size)} · ${secondsLabel(active.length)}${if (active.speed != 1f) " · ${speedLabel(active.speed)}" else ""}",
                        style = labelStyle.copy(fontSize = 13.sp),
                        modifier = Modifier.weight(1f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    GlyphButton(Icons.Rounded.ChevronRight, ct("editor.later"), enabled = index < project.segments.size - 1, size = 34.dp, iconSize = 22.dp) { vm.move(1) }
                }

                TrimBar(
                    vm = vm,
                    segment = active,
                    onPeek = { peekHead = it },
                    onPreviewHead = { if (it != null) player.pause() },
                    // Leave the paused player on the scrubbed frame instead of where it was before.
                    onScrubEnd = { seekToHead() },
                    onCommit = { start, end -> player.pause(); vm.commitTrim(active, start, end) },
                )

                // Inline trays (Speed / Volume / Frame) or 8-tool bar
                when (tray) {
                    EditorTray.Speed -> {
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.Center) {
                            Row(Modifier.clip(RoundedCornerShape(999.dp)).background(Veil).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                SPEEDS.forEach { s ->
                                    Text(
                                        speedLabel(s), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                                        modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(if (s == active.speed) RecordRed else Color.Transparent)
                                            .clickable { tray = EditorTray.None; vm.changeSpeed(s) }.padding(horizontal = 20.dp, vertical = 9.dp),
                                    )
                                }
                            }
                        }
                    }

                    EditorTray.Volume -> {
                        var liveVol by remember(active.id, active.volume) { mutableFloatStateOf(active.volume) }
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            GlyphButton(if (liveVol == 0f) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, ct(if (liveVol == 0f) "volume.unmute" else "volume.mute")) {
                                liveVol = if (liveVol == 0f) 1f else 0f
                                vm.setVolumeForActive(liveVol)
                            }
                            NostubeSlider(
                                value = liveVol * 100f,
                                onValueChange = { liveVol = it / 100f },
                                onValueChangeFinished = { vm.setVolumeForActive(liveVol) },
                                valueRange = 0f..100f,
                                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = RecordRed, inactiveTrackColor = Veil),
                                modifier = Modifier.weight(1f).systemGestureExclusion(),
                            )
                            Text("${(liveVol * 100).toInt()}", color = Muted, fontSize = 12.sp, modifier = Modifier.width(30.dp))
                            TextButton(onClick = { vm.applyVolumeToAll() }) { Text(ct("panel.all"), color = RecordRedText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                            GlyphButton(Icons.Rounded.Check, ct("done"), tint = RecordRed) { tray = EditorTray.None }
                        }
                    }

                    EditorTray.Frame -> {
                        var liveScale by remember(active.id, active.frame.scale) { mutableFloatStateOf(active.frame.scale) }
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            GlyphButton(Icons.Rounded.Rotate90DegreesCw, ct("frame.rotate")) {
                                vm.setFrameForActive(active.frame.copy(rotation = (active.frame.rotation + 1) % 4))
                            }
                            NostubeSlider(
                                value = liveScale * 100f,
                                onValueChange = { liveScale = it / 100f },
                                onValueChangeFinished = { vm.setFrameForActive(active.frame.copy(scale = liveScale)) },
                                valueRange = 100f..300f,
                                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = RecordRed, inactiveTrackColor = Veil),
                                modifier = Modifier.weight(1f).systemGestureExclusion(),
                            )
                            Text("${formatNumber(liveScale.toDouble(), 1)}×", color = Muted, fontSize = 12.sp, modifier = Modifier.width(34.dp))
                            TextButton(onClick = { liveScale = 1f; vm.setFrameForActive(DEFAULT_FRAME) }) { Text(ct("frame.reset"), color = RecordRedText, fontSize = 12.sp) }
                            GlyphButton(Icons.Rounded.Check, ct("done"), tint = RecordRed) { tray = EditorTray.None }
                        }
                    }

                    EditorTray.None -> {
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            ToolButton(Icons.Rounded.ContentCut, ct("editor.split"), enabled = vm.canSplit(active)) { player.pause(); vm.split() }
                            ToolButton(Icons.Rounded.Speed, if (active.speed == 1f) ct("speed") else speedLabel(active.speed), on = active.speed != 1f) { tray = EditorTray.Speed }
                            ToolButton(Icons.Rounded.AutoAwesome, ct("style"), on = active.look != "normal" || active.motion != "none") { openStyle() }
                            ToolButton(if (active.volume == 0f) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, ct("volume"), on = active.volume != 1f) { tray = EditorTray.Volume }
                            ToolButton(Icons.Rounded.CropFree, ct("frame"), on = !active.frame.isDefault) { tray = EditorTray.Frame }
                            ToolButton(Icons.Rounded.AcUnit, ct("freeze"), enabled = !vm.freezing && vm.remaining >= MIN_CLIP) { player.pause(); vm.freezeActive() }
                            ToolButton(Icons.Rounded.ContentCopy, ct("duplicate"), enabled = vm.remaining >= active.length - 1e-6) { player.pause(); vm.duplicateActive() }
                            ToolButton(Icons.Rounded.Delete, ct("delete"), danger = true) { player.pause(); vm.removeActive() }
                        }
                    }
                }
            }
            }
        }

        // ── Bottom panels ──
        when (panel) {
            EditorPanel.Style -> StylePanel(
                title = ct("editor.styleTitle", "n" to project.segments.indexOf(active) + 1),
                look = active.look,
                strength = active.strength,
                exposure = active.exposure,
                motion = active.motion,
                motionStrength = active.motionStrength,
                frame = lookFrame,
                onPickLook = { id ->
                    if (id != active.look) {
                        liveLookPreview = null
                        previewSeekSeconds = offsetOf(active)
                        autoPlayOnReady = true
                        vm.setStyleForActive(look = id, strength = 1f, exposure = 0f)
                    }
                },
                onPickMotion = { m ->
                    if (m != active.motion) {
                        liveLookPreview = null
                        previewSeekSeconds = offsetOf(active)
                        autoPlayOnReady = true
                        vm.setStyleForActive(motion = m, motionStrength = 1f)
                    }
                },
                onPickTemplate = { tpl ->
                    liveLookPreview = null
                    previewSeekSeconds = offsetOf(active)
                    autoPlayOnReady = true
                    vm.applyTemplateToActive(tpl)
                },
                onChange = { s, e, ms, final ->
                    if (!final && s != null) {
                        liveLookPreview = active.look to s
                    } else if (final) {
                        liveLookPreview = null
                        previewSeekSeconds = offsetOf(active)
                        autoPlayOnReady = true
                        vm.setStyleForActive(strength = s, exposure = e, motionStrength = ms)
                    }
                },
                onAll = { vm.applyStyleToAll() },
                onClose = { liveLookPreview = null; player.pause(); panel = EditorPanel.None },
            )

            EditorPanel.Transition -> {
                val seg = transitionSegmentId?.let { id -> project.segments.firstOrNull { it.id == id } }
                if (seg != null) {
                    TransitionPanel(
                        current = seg.transition,
                        frame = lookFrame,
                        onPick = { kind ->
                            previewSeekSeconds = (offsetOf(seg) - 0.35).coerceAtLeast(0.0)
                            autoPlayOnReady = true
                            vm.setTransition(seg.id, kind)
                        },
                        onClose = { player.pause(); panel = EditorPanel.None },
                    )
                }
            }

            EditorPanel.Music -> MusicPanel(
                track = vm.currentTrack,
                audio = project.audio,
                window = project.filmLength,
                tip = null,
                voices = project.voices,
                onSyncBeats = if (project.segments.size >= 2) ({ vm.syncBeats() }) else null,
                onRemoveVoice = { vm.removeElement(it) },
                onPick = { pickMusic(AudioSettings(original = project.audio.original, music = project.audio.music, voice = project.audio.voice)) { audio -> if (audio != null) vm.setAudioCommitted(audio) } },
                onRemove = { vm.removeMusic() },
                onChange = { audio, final -> if (final) vm.setAudioCommitted(audio) },
                onClose = { panel = EditorPanel.None },
            )

            EditorPanel.Text -> {
                val existing = editingOverlayId?.let { id -> project.overlays.firstOrNull { it.id == id } }
                TextPanel(
                    initial = TextDraft(
                        text = existing?.text ?: "",
                        style = existing?.style ?: "plain",
                        color = existing?.color ?: "#ffffff",
                        background = existing?.background ?: "#000000",
                        font = existing?.font ?: "sans",
                        blend = existing?.blend ?: "normal",
                        animation = existing?.animation ?: "none",
                        align = existing?.align ?: "center",
                        opacity = existing?.opacity ?: 1f,
                    ),
                    initialTab = textInitialTab,
                    isNew = existing == null,
                    onPreview = { d ->
                        val shownText = d.text.ifEmpty { "Aa" }
                        textPreview = (existing ?: ClipOverlay(
                            id = "__preview__",
                            kind = OverlayKind.Text,
                            text = shownText,
                            x = 0.5f,
                            y = 0.28f,
                            start = 0.0,
                            end = max(1.0, project.filmLength),
                        )).copy(
                            text = shownText,
                            style = d.style,
                            color = d.color,
                            background = d.background,
                            font = d.font,
                            blend = d.blend,
                            animation = d.animation,
                            align = d.align,
                            opacity = d.opacity,
                        )
                    },
                    onSave = { d ->
                        textPreview = null
                        if (existing != null) {
                            vm.updateOverlay(existing.id) {
                                it.copy(
                                    text = d.text,
                                    style = d.style,
                                    color = d.color,
                                    background = d.background,
                                    font = d.font,
                                    blend = d.blend,
                                    animation = d.animation,
                                    align = d.align,
                                    opacity = d.opacity,
                                )
                            }
                        } else {
                            vm.addTextOverlay(
                                text = d.text,
                                style = d.style,
                                color = d.color,
                                background = d.background,
                                atTime = filmTime.value,
                                font = d.font,
                                blend = d.blend,
                                animation = d.animation,
                                align = d.align,
                                opacity = d.opacity,
                            )
                        }
                    },
                    onRemove = { textPreview = null; existing?.let { vm.removeElement(it.id) } },
                    onClose = { textPreview = null; panel = EditorPanel.None },
                )
            }

            EditorPanel.OverlayEffects -> {
                val target = selectedOverlay
                if (target != null) {
                    OverlayEffectsPanel(
                        blend = target.blend,
                        animation = target.animation,
                        opacity = target.opacity,
                        onChange = { b, a, op ->
                            vm.updateOverlay(target.id) { it.copy(blend = b, animation = a, opacity = op) }
                        },
                        onClose = { panel = EditorPanel.None },
                    )
                }
            }

            EditorPanel.Sticker -> StickerPanel(
                onPick = { emoji -> vm.addStickerOverlay(emoji, filmTime.value) },
                onClose = { panel = EditorPanel.None },
            )

            EditorPanel.None -> {}
        }

        ClipToastHost(vm, Modifier.align(Alignment.TopCenter))
    }
}

/** Compact multi-track visual overview of overlays & voices along the film timeline. */
@Composable
private fun MiniOverlayTimeline(
    overlays: List<ClipOverlay>,
    voices: List<VoiceTake>,
    filmLength: Double,
    head: State<Double>,
    onSelectOverlay: (ClipOverlay) -> Unit,
    onSelectVoice: (VoiceTake) -> Unit,
) {
    if (overlays.isEmpty() && voices.isEmpty()) return
    val total = max(0.1, filmLength)
    val density = LocalDensity.current
    Column(
        Modifier.fillMaxWidth().heightIn(max = 68.dp).padding(horizontal = 16.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        overlays.take(3).forEach { o ->
            val trackColor = when (o.kind) {
                OverlayKind.Text -> Color(0xFFE5482B)
                OverlayKind.Sticker -> Color(0xFFF5A623)
                OverlayKind.Image -> Color(0xFF0A84FF)
            }
            val label = when (o.kind) {
                OverlayKind.Text -> "T ${o.text.replace('\n', ' ').take(18)}"
                OverlayKind.Sticker -> o.text
                OverlayKind.Image -> "🖼 ${o.text.take(14)}"
            }
            MiniTrackBar(
                start = o.start,
                end = o.end,
                total = total,
                head = head,
                color = trackColor,
                label = label,
                hasKeyframes = o.keyframes.isNotEmpty(),
                onClick = { onSelectOverlay(o) },
            )
        }
        voices.take(1).forEach { v ->
            MiniTrackBar(
                start = v.at,
                end = v.at + v.duration,
                total = total,
                head = head,
                color = Color(0xFF34D399),
                label = "🎤 ${ct("voice")}",
                hasKeyframes = false,
                onClick = { onSelectVoice(v) },
            )
        }
    }
}

@Composable
private fun MiniTrackBar(
    start: Double,
    end: Double,
    total: Double,
    head: State<Double>,
    color: Color,
    label: String,
    hasKeyframes: Boolean,
    onClick: () -> Unit,
) {
    val density = LocalDensity.current
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(18.dp).clip(RoundedCornerShape(4.dp)).background(Raised).clickable(onClick = onClick),
    ) {
        val wPx = with(density) { maxWidth.toPx() }
        val sx = ((start / total).coerceIn(0.0, 1.0) * wPx).toFloat()
        val ex = ((end / total).coerceIn(0.0, 1.0) * wPx).toFloat()
        val barW = max(24f, ex - sx)
        Row(
            Modifier.offset { IntOffset(sx.toInt(), 0) }
                .width(with(density) { barW.toDp() })
                .fillMaxHeight()
                .clip(RoundedCornerShape(4.dp))
                .background(color.copy(alpha = 0.35f))
                .border(1.dp, color, RoundedCornerShape(4.dp))
                .padding(horizontal = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (hasKeyframes) Text("◆", color = Color(0xFFF5A623), fontSize = 9.sp)
            Text(label, color = Color.White, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val hx = ((head.value / total).coerceIn(0.0, 1.0) * wPx).toFloat()
        Box(Modifier.offset { IntOffset(hx.toInt(), 0) }.width(2.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.85f)))
    }
}

/** Source filmstrip with draggable start/end handles bounded by segment.min..segment.max (split halves stay independent). */
@Composable
private fun TrimBar(
    vm: ClipStudioViewModel,
    segment: Segment,
    onPeek: (Double?) -> Unit,
    onPreviewHead: (Double?) -> Unit,
    onScrubEnd: () -> Unit,
    onCommit: (Double, Double) -> Unit,
) {
    val density = LocalDensity.current
    val frames = vm.thumbs[segment.sourceId].orEmpty()
    val mirror = vm.sources[segment.sourceId]?.mirror == true
    var dStart by remember(segment) { mutableDoubleStateOf(segment.start) }
    var dEnd by remember(segment) { mutableDoubleStateOf(segment.end) }
    val currentSegment by rememberUpdatedState(segment)
    val handleWidth = 14.dp
    val span = (segment.max - segment.min).coerceAtLeast(0.01)

    // Trim handles sit at the screen edge; exclude the bar from the system back swipe so dragging them doesn't navigate away.
    BoxWithConstraints(Modifier.fillMaxWidth().height(56.dp).systemGestureExclusion().padding(horizontal = 16.dp)) {
        val trackWidth = maxWidth - handleWidth * 2
        val trackPx = with(density) { trackWidth.toPx() }
        val handlePx = with(density) { handleWidth.toPx() }
        fun xOf(t: Double) = (((t - segment.min) / span).coerceIn(0.0, 1.0) * trackPx).toFloat()
        val head = vm.head?.takeIf { it >= dStart && it <= dEnd }

        Row(Modifier.offset(x = handleWidth).width(trackWidth).fillMaxHeight().padding(vertical = 4.dp).clip(RoundedCornerShape(4.dp)).background(Raised)) {
            frames.forEach { f ->
                Image(f.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.weight(1f).fillMaxHeight().then(if (mirror) Modifier.scale(-1f, 1f) else Modifier))
            }
        }
        Box(Modifier.offset(x = handleWidth).width(with(density) { xOf(dStart).toDp() }).fillMaxHeight().padding(vertical = 4.dp).background(Color.Black.copy(alpha = 0.65f)))
        Box(Modifier.offset { IntOffset((handlePx + xOf(dEnd)).toInt(), 0) }.width(with(density) { (trackPx - xOf(dEnd)).toDp() }).fillMaxHeight().padding(vertical = 4.dp).background(Color.Black.copy(alpha = 0.65f)))
        Box(
            Modifier.offset { IntOffset(xOf(dStart).toInt(), 0) }.width(with(density) { (xOf(dEnd) - xOf(dStart)).toDp() } + handleWidth * 2).fillMaxHeight()
                .border(width = 3.dp, color = RecordRed, shape = RoundedCornerShape(6.dp)),
        )
        TrimHandle(Modifier.offset { IntOffset(xOf(dStart).toInt(), 0) }, handleWidth, RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp))
        TrimHandle(Modifier.offset { IntOffset((xOf(dEnd) + handlePx).toInt(), 0) }, handleWidth, RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp))
        if (head != null) Box(Modifier.offset { IntOffset((handlePx + xOf(head) - 1.5f * density.density).toInt(), 0) }.width(3.dp).fillMaxHeight().background(Color.White))

        Box(
            Modifier.fillMaxSize().pointerInput(segment.id, segment.min, segment.max, trackPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val seg = currentSegment
                    val grab = with(density) { 30.dp.toPx() }
                    val toStart = abs(down.position.x - (xOf(dStart) + handlePx / 2))
                    val toEnd = abs(down.position.x - (xOf(dEnd) + handlePx * 1.5f))
                    val kind = when {
                        toStart < grab && toStart <= toEnd -> 0
                        toEnd < grab -> 1
                        else -> 2
                    }
                    fun timeAt(x: Float) = seg.min + ((x - handlePx) / trackPx).coerceIn(0f, 1f) * (seg.max - seg.min)
                    fun update(x: Float) {
                        val t = timeAt(x)
                        if (kind == 0) dStart = max(seg.min, min(t, dEnd - MIN_CLIP))
                        else if (kind == 1) dEnd = min(seg.max, max(t, dStart + MIN_CLIP))
                        if (kind == 2) vm.head = t.coerceIn(dStart, dEnd)
                        else {
                            val others = vm.project.filmLength - seg.length
                            if (others + (dEnd - dStart) / seg.speed > MAX_SECONDS) {
                                if (kind == 0) dStart = dEnd - (MAX_SECONDS - others) * seg.speed else dEnd = dStart + (MAX_SECONDS - others) * seg.speed
                            }
                            vm.head = if (kind == 0) dStart else dEnd
                        }
                        onPreviewHead(vm.head)
                        // Show the frame under the finger for handles and the playhead alike.
                        onPeek(vm.head)
                    }
                    update(down.position.x)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.first()
                        if (change.position != change.previousPosition) { update(change.position.x); change.consume() }
                        if (!change.pressed) break
                    }
                    onPeek(null)
                    if (kind != 2 && (dStart != seg.start || dEnd != seg.end)) onCommit(dStart, dEnd)
                    else if (kind == 2) onScrubEnd()
                }
            },
        )
    }
}

/** Film-wide timing bar for a selected Text, Sticker, Image, or Voiceover element in Annotate mode. */
@Composable
private fun ElementTimingBar(
    start: Double,
    end: Double,
    filmLength: Double,
    head: State<Double>,
    lower: Double = 0.0,
    upper: Double = filmLength,
    keyframeTimes: List<Double> = emptyList(),
    onSeek: (Double) -> Unit,
    onCommit: (Double, Double) -> Unit,
) {
    val density = LocalDensity.current
    val total = max(0.1, filmLength)
    var dStart by remember(start, end) { mutableDoubleStateOf(start) }
    var dEnd by remember(start, end) { mutableDoubleStateOf(end) }
    val handleWidth = 14.dp

    BoxWithConstraints(Modifier.fillMaxWidth().height(42.dp).systemGestureExclusion().padding(horizontal = 16.dp)) {
        val trackWidth = maxWidth - handleWidth * 2
        val trackPx = with(density) { trackWidth.toPx() }
        val handlePx = with(density) { handleWidth.toPx() }
        fun xOf(t: Double) = ((t / total).coerceIn(0.0, 1.0) * trackPx).toFloat()

        Box(Modifier.offset(x = handleWidth).width(trackWidth).fillMaxHeight().padding(vertical = 4.dp).clip(RoundedCornerShape(4.dp)).background(Raised))
        Box(
            Modifier.offset { IntOffset(xOf(dStart).toInt(), 0) }.width(with(density) { (xOf(dEnd) - xOf(dStart)).toDp() } + handleWidth * 2).fillMaxHeight()
                .background(RecordRed.copy(alpha = 0.25f), RoundedCornerShape(6.dp))
                .border(width = 2.dp, color = RecordRed, shape = RoundedCornerShape(6.dp)),
        )
        // Keyframe markers along the timing bar (active keyframe under playhead highlighted in white/gold)
        keyframeTimes.forEach { kt ->
            if (kt in dStart..dEnd) {
                val activeKf = abs(kt - head.value) < 0.08
                val dotSize = if (activeKf) 10.dp else 8.dp
                val halfPx = with(density) { (dotSize / 2).toPx() }
                Box(
                    Modifier.offset { IntOffset((handlePx + xOf(kt) - halfPx).toInt(), (16f * density.density - if (activeKf) density.density else 0f).toInt()) }
                        .size(dotSize)
                        .clip(CircleShape)
                        .background(if (activeKf) Color.White else Color(0xFFF5A623))
                        .border(if (activeKf) 2.dp else 0.dp, Color(0xFFF5A623), CircleShape),
                )
            }
        }
        TrimHandle(Modifier.offset { IntOffset(xOf(dStart).toInt(), 0) }, handleWidth, RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp))
        TrimHandle(Modifier.offset { IntOffset((xOf(dEnd) + handlePx).toInt(), 0) }, handleWidth, RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp))
        Box(Modifier.offset { IntOffset((handlePx + xOf(head.value) - 1.5f * density.density).toInt(), 0) }.width(3.dp).fillMaxHeight().background(Color.White))

        Box(
            Modifier.fillMaxSize().pointerInput(start, end, total, trackPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val grab = with(density) { 30.dp.toPx() }
                    val toStart = abs(down.position.x - (xOf(dStart) + handlePx / 2))
                    val toEnd = abs(down.position.x - (xOf(dEnd) + handlePx * 1.5f))
                    val kind = when {
                        toStart < grab && toStart <= toEnd -> 0
                        toEnd < grab -> 1
                        else -> 2
                    }
                    fun timeAt(x: Float) = ((x - handlePx) / trackPx).coerceIn(0f, 1f) * total
                    fun update(x: Float) {
                        val t = timeAt(x)
                        when (kind) {
                            0 -> { dStart = max(lower, min(t, dEnd - MIN_CLIP)); onSeek(dStart) }
                            1 -> { dEnd = min(upper, max(t, dStart + MIN_CLIP)); onSeek(dEnd) }
                            else -> onSeek(t)
                        }
                    }
                    update(down.position.x)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.first()
                        if (change.position != change.previousPosition) { update(change.position.x); change.consume() }
                        if (!change.pressed) break
                    }
                    if (kind != 2 && (dStart != start || dEnd != end)) onCommit(dStart, dEnd)
                }
            },
        )
    }
}

@Composable
private fun TrimHandle(modifier: Modifier, width: Dp, shape: androidx.compose.ui.graphics.Shape) {
    Box(modifier.width(width).fillMaxHeight().clip(shape).background(RecordRed), contentAlignment = Alignment.Center) {
        Box(Modifier.width(2.dp).height(18.dp).clip(shape).background(Color.White))
    }
}

// ── Leaves that read the film clock: the editor body itself never does, so it does not recompose 20x/s while playing ──

@Composable
private fun FilmClockText(
    filmTime: State<Double>,
    total: Double,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    style: TextStyle = TextStyle.Default,
) {
    Text(
        text = "${formatDuration(filmTime.value)} / ${formatDuration(total)}",
        modifier = modifier,
        color = color,
        fontSize = fontSize,
        style = style,
    )
}

@Composable
private fun FilmScrubber(
    filmTime: State<Double>,
    filmLength: Double,
    onSeek: (Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    NostubeSlider(
        value = filmTime.value.toFloat().coerceIn(0f, max(0.01f, filmLength.toFloat())),
        onValueChange = { onSeek(it.toDouble()) },
        valueRange = 0f..max(0.01f, filmLength.toFloat()),
        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = RecordRed, inactiveTrackColor = Veil),
        modifier = modifier,
    )
}

@Composable
private fun KeyframeNav(
    keyframes: List<OverlayKeyframe>,
    filmTime: State<Double>,
    onSeekTo: (Double) -> Unit,
    onClearAll: () -> Unit,
) {
    if (keyframes.isEmpty()) return
    val now = filmTime.value
    val prevKf = keyframes.lastOrNull { it.time < now - 0.08 }
    val nextKf = keyframes.firstOrNull { it.time > now + 0.08 }
    Row(
        Modifier.clip(RoundedCornerShape(999.dp)).background(Veil).padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        GlyphButton(Icons.Rounded.ChevronLeft, ct("keyframe.prev"), enabled = prevKf != null, size = 26.dp, iconSize = 18.dp, tint = Color(0xFFF5A623)) {
            prevKf?.let { onSeekTo(it.time) }
        }
        Text("◆ ${keyframes.size}", color = Color(0xFFF5A623), fontSize = 11.sp, fontWeight = FontWeight.Bold)
        GlyphButton(Icons.Rounded.ChevronRight, ct("keyframe.next"), enabled = nextKf != null, size = 26.dp, iconSize = 18.dp, tint = Color(0xFFF5A623)) {
            nextKf?.let { onSeekTo(it.time) }
        }
        GlyphButton(Icons.Rounded.Close, ct("keyframe.clearAll"), size = 26.dp, iconSize = 16.dp, tint = RecordRedText) {
            onClearAll()
        }
    }
}

@Composable
private fun KeyframeToggle(
    keyframes: List<OverlayKeyframe>,
    filmTime: State<Double>,
    onToggle: () -> Unit,
) {
    val hasKfHere = keyframes.any { abs(it.time - filmTime.value) < 0.08 }
    ToolButton(Icons.Rounded.Diamond, ct(if (hasKfHere) "keyframe.remove" else "keyframe.add"), on = hasKfHere) { onToggle() }
}

/** Paused preview frame for blended overlays; re-runs whenever the film clock moved by 100 ms. */
@Composable
private fun PausedFrameEffect(
    playing: Boolean,
    annotating: Boolean,
    hasBlendedOverlay: Boolean,
    segments: List<Segment>,
    sources: Map<String, ClipSource>,
    filmTime: State<Double>,
    onFrame: (Pair<Bitmap, ClipSource>?) -> Unit,
) {
    val quantizedFilmMs = (filmTime.value * 10.0).toLong()
    LaunchedEffect(playing, annotating, hasBlendedOverlay, quantizedFilmMs, segments) {
        if (playing || !annotating || !hasBlendedOverlay) {
            if (playing || !hasBlendedOverlay) onFrame(null)
            return@LaunchedEffect
        }
        if (segments.isEmpty()) return@LaunchedEffect
        val starts = ClipProject.starts(segments)
        val now = filmTime.value
        val idx = segments.indices.lastOrNull { now >= starts[it] } ?: 0
        val seg = segments[idx]
        val source = sources[seg.sourceId] ?: return@LaunchedEffect
        val srcTime = (seg.start + (now - starts[idx]).coerceAtLeast(0.0) * seg.speed).coerceIn(seg.start, seg.end)
        val bmp = withContext(Dispatchers.IO) { ClipMedia.frameAt(source.file, srcTime, 540) }
        if (bmp != null) onFrame(bmp to source)
    }
}
