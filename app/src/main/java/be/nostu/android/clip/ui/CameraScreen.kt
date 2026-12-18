package be.nostu.android.clip.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recording
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.camera.view.video.AudioConfig
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlipCameraAndroid
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import be.nostu.android.clip.AudioSettings
import be.nostu.android.clip.ClipMedia
import be.nostu.android.clip.ClipStudioViewModel
import be.nostu.android.clip.Fit
import be.nostu.android.clip.HOLD_MS
import be.nostu.android.clip.LOOKS
import be.nostu.android.clip.MAX_SECONDS
import be.nostu.android.clip.MIN_CLIP
import be.nostu.android.clip.MusicPlayer
import be.nostu.android.clip.SPEEDS
import be.nostu.android.clip.Segment
import be.nostu.android.clip.clipString
import be.nostu.android.clip.ct
import be.nostu.android.clip.formatDuration
import be.nostu.android.clip.lookById
import be.nostu.android.clip.secondsLabel
import be.nostu.android.clip.speedLabel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs

private enum class CameraPanel { None, Look, Music }

@UnstableApi
@SuppressLint("MissingPermission")
@Composable
fun CameraScreen(
    vm: ClipStudioViewModel,
    pickVideos: () -> Unit,
    pickMusic: (AudioSettings, (AudioSettings?) -> Unit) -> Unit,
    onExit: () -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val settings = vm.camera
    val project = vm.project

    // ── Permissions & camera ──
    fun hasPermissions() = listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        .all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
    var granted by remember { mutableStateOf(hasPermissions()) }
    var denied by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = hasPermissions()
        denied = !granted
    }
    LaunchedEffect(Unit) { if (!granted) permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) }

    val controller = remember {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.VIDEO_CAPTURE)
            isTapToFocusEnabled = false
            isPinchToZoomEnabled = false
            videoCaptureQualitySelector = QualitySelector.from(Quality.FHD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))
        }
    }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var cameraFailed by remember { mutableStateOf(false) }
    DisposableEffect(granted, settings.front) {
        if (granted) {
            controller.cameraSelector = if (settings.front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            cameraFailed = !runCatching { controller.bindToLifecycle(lifecycleOwner) }.isSuccess
        }
        onDispose { controller.unbind() }
    }

    // ── Take state ──
    var recording by remember { mutableStateOf<Recording?>(null) }
    var saving by remember { mutableStateOf(false) }
    var startedAt by remember { mutableLongStateOf(0L) }
    var pressAt by remember { mutableLongStateOf(0L) }
    // Read only inside TakeProgressBar/TakeTimer: a per-frame read in this body would recompose the whole camera screen.
    val takeSeconds = remember { mutableDoubleStateOf(0.0) }
    var countdown by remember { mutableStateOf<Int?>(null) }
    var countdownJob by remember { mutableStateOf<Job?>(null) }
    var panel by remember { mutableStateOf(CameraPanel.None) }
    var speedOpen by remember { mutableStateOf(false) }
    var lookFrame by remember { mutableStateOf<Bitmap?>(null) }
    var lookFlash by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var focus by remember { mutableStateOf<Pair<Long, Offset>?>(null) }
    var zoomLabel by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var exposureIndex by remember { mutableFloatStateOf(0f) }

    val track = vm.currentTrack
    val monitor = remember(track?.id) { track?.let { runCatching { MusicPlayer(it.file) }.getOrNull() } }
    DisposableEffect(monitor) { onDispose { monitor?.release() } }

    fun startMusic() {
        val t = track ?: return
        val at = project.audio.musicStart + project.filmLength
        if (at < t.duration) monitor?.play(at, 1f / settings.speed)
    }

    fun finishTake(file: File, snapshot: be.nostu.android.clip.CameraSettings, failed: Boolean) {
        scope.launch {
            try {
                if (failed && file.length() == 0L) throw IllegalStateException("empty")
                vm.addClip(file, Fit.Cover, snapshot.front, snapshot.speed, snapshot.look, snapshot.strength, snapshot.exposure)
            } catch (_: Exception) {
                file.delete()
                vm.showToast(clipString(context, "camera.saveFailed"))
            }
            saving = false
            if (vm.screen == be.nostu.android.clip.StudioScreen.Camera && vm.remaining < MIN_CLIP) vm.goEditor()
        }
    }

    fun stopTake() {
        val rec = recording ?: return
        recording = null
        saving = true
        monitor?.pause()
        rec.stop()
    }

    fun startTake() {
        if (!granted || recording != null || saving || vm.remaining < MIN_CLIP) return
        val file = File(ClipMedia.cacheDir(context), "take-${System.nanoTime()}.mp4")
        val snapshot = vm.camera
        try {
            recording = controller.startRecording(FileOutputOptions.Builder(file).build(), AudioConfig.create(true), ContextCompat.getMainExecutor(context)) { event ->
                if (event is VideoRecordEvent.Finalize) finishTake(file, snapshot, event.hasError())
            }
        } catch (_: Exception) {
            vm.showToast(clipString(context, "camera.startFailed"))
            return
        }
        startedAt = SystemClock.elapsedRealtime()
        takeSeconds.value = 0.0
        panel = CameraPanel.None
        speedOpen = false
        startMusic()
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun cancelCountdown() { countdownJob?.cancel(); countdownJob = null; countdown = null }

    fun startCountdown() {
        if (!granted || saving || vm.remaining < MIN_CLIP) return
        speedOpen = false
        panel = CameraPanel.None
        countdownJob = scope.launch {
            var left = vm.camera.timer
            while (left > 0) { countdown = left--; delay(1000) }
            countdown = null
            countdownJob = null
            startTake()
        }
    }

    LaunchedEffect(recording) {
        if (recording == null) return@LaunchedEffect
        while (recording != null) {
            withFrameNanosCompat()
            takeSeconds.value = (SystemClock.elapsedRealtime() - startedAt) / 1000.0 / vm.camera.speed
            if (vm.remaining - takeSeconds.value <= 0) { stopTake(); break }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            countdownJob?.cancel()
            recording?.let { it.stop(); recording = null }
        }
    }

    fun setCameraLook(id: String) {
        if (id != vm.camera.look) vm.camera = vm.camera.copy(look = id, strength = 1f, exposure = 0f) else vm.camera = vm.camera.copy(look = id)
        lookFlash = System.nanoTime() to id
    }

    // ── UI ──
    val lookDef = lookById(settings.look)
    val used = project.filmLength
    val state = when { recording != null -> "recording"; countdown != null -> "countdown"; saving -> "saving"; else -> "idle" }
    val hasTakes = project.segments.isNotEmpty()

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (granted && !cameraFailed) {
            AndroidView(
                factory = { ctx ->
                    PreviewView(ctx).apply {
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        this.controller = controller
                        previewView = this
                    }
                },
                modifier = Modifier.fillMaxSize().lookFilter(lookDef, settings.strength).lookVignette(lookDef, settings.strength),
            )
        } else {
            Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.CameraAlt, null, tint = Color.White, modifier = Modifier.size(44.dp))
                Text(ct("camera.unavailable"), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(ct(if (denied) "camera.denied" else "camera.failed"), color = Muted, textAlign = TextAlign.Center)
                Pill(ct("camera.retry")) {
                    if (hasPermissions()) { granted = true; cameraFailed = false }
                    else permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
                }
            }
        }

        // Gestures on the viewfinder: swipe for looks, tap to focus, pinch to zoom.
        val swipeThreshold = with(density) { 50.dp.toPx() }
        val tapSlop = with(density) { 12.dp.toPx() }
        Box(
            Modifier.fillMaxSize().pointerInput(granted) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val start = down.position
                    var pinching = false
                    var startDistance = 1f
                    var startZoom = 1f
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.size >= 2) {
                            val distance = (pressed[0].position - pressed[1].position).getDistance().coerceAtLeast(1f)
                            val zoom = controller.zoomState.value
                            if (!pinching) { pinching = true; startDistance = distance; startZoom = zoom?.zoomRatio ?: 1f }
                            else if (zoom != null) {
                                val next = (startZoom * distance / startDistance).coerceIn(zoom.minZoomRatio, zoom.maxZoomRatio)
                                controller.setZoomRatio(next)
                                zoomLabel = System.nanoTime() to "${be.nostu.android.clip.formatNumber((next / zoom.minZoomRatio).toDouble(), 1, 1)}×"
                            }
                            event.changes.forEach { it.consume() }
                        } else if (pressed.isEmpty()) {
                            val delta = event.changes.first().position - start
                            if (!pinching) {
                                if (abs(delta.x) > swipeThreshold && abs(delta.x) > abs(delta.y)) {
                                    if (recording == null && countdown == null) {
                                        val i = LOOKS.indexOfFirst { it.id == vm.camera.look }
                                        setCameraLook(LOOKS[(i + (if (delta.x < 0) 1 else -1) + LOOKS.size) % LOOKS.size].id)
                                    }
                                } else if (delta.getDistance() < tapSlop) {
                                    previewView?.let { view ->
                                        val point = view.meteringPointFactory.createPoint(start.x, start.y)
                                        controller.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
                                        focus = System.nanoTime() to start
                                    }
                                }
                            }
                            break
                        }
                    }
                }
            },
        )

        // Countdown / look name
        countdown?.let { Text("$it", color = Color.White, fontSize = 96.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center), style = labelStyle.copy(fontSize = 96.sp)) }
        lookFlash?.let { (id, look) ->
            LaunchedEffect(id) { delay(1100); if (lookFlash?.first == id) lookFlash = null }
            Text(ct("look.$look"), color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, style = labelStyle.copy(fontSize = 28.sp), modifier = Modifier.align(Alignment.Center))
        }
        zoomLabel?.let { (id, text) ->
            LaunchedEffect(id) { delay(900); if (zoomLabel?.first == id) zoomLabel = null }
            Text(text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 190.dp).clip(RoundedCornerShape(999.dp)).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 12.dp, vertical = 4.dp))
        }
        focus?.let { (id, at) ->
            LaunchedEffect(id) { delay(3000); if (focus?.first == id) focus = null }
            FocusRing(at, controller, exposureIndex) { exposureIndex = it; focus = System.nanoTime() to at }
        }

        // Top: take bar + controls
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TakeProgressBar(project.segments, used, recording != null, takeSeconds, MAX_SECONDS)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                GlyphButton(Icons.Rounded.Close, ct("camera.restart"), enabled = recording == null) {
                    if (hasTakes) {
                        vm.confirm = be.nostu.android.clip.ConfirmRequest("camera.restartTitle", clipString(context, "camera.restartText"), "discard") { vm.resetProject() }
                    } else {
                        onExit()
                    }
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Row(
                        Modifier.clip(RoundedCornerShape(999.dp)).background(Color.Black.copy(alpha = 0.35f)).clickable(enabled = recording == null) {
                            speedOpen = false
                            if (vm.currentTrack == null) {
                                pickMusic(AudioSettings(original = 0.3f, music = 1f)) { audio -> if (audio != null) { vm.setAudio(audio); panel = CameraPanel.Music } }
                            } else panel = CameraPanel.Music
                        }.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Rounded.MusicNote, null, tint = if (track != null) RecordRed else Color.White, modifier = Modifier.size(18.dp))
                        Text(track?.name ?: ct("music.add"), style = labelStyle.copy(fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp))
                    }
                }
                TakeTimer(used, recording != null, takeSeconds, labelStyle.copy(fontSize = 15.sp), Modifier.padding(end = 8.dp))
            }
        }

        // Right rail
        Column(
            Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 96.dp, end = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ToolButton(Icons.Rounded.FlipCameraAndroid, ct("camera.flip"), enabled = granted && recording == null) { vm.camera = vm.camera.copy(front = !vm.camera.front) }
            ToolButton(Icons.Rounded.Speed, if (settings.speed == 1f) ct("speed") else speedLabel(settings.speed), on = settings.speed != 1f) { speedOpen = !speedOpen }
            ToolButton(Icons.Rounded.AutoAwesome, if (settings.look == "normal") ct("filter") else ct("look.${settings.look}"), on = settings.look != "normal") {
                speedOpen = false
                lookFrame = previewView?.bitmap?.let { Bitmap.createScaledBitmap(it, 108, (108f * it.height / it.width).toInt().coerceAtLeast(1), true) }
                panel = CameraPanel.Look
            }
            ToolButton(Icons.Rounded.Timer, if (settings.timer > 0) "${settings.timer} s" else ct("timer"), on = settings.timer > 0) {
                val next = mapOf(0 to 3, 3 to 10, 10 to 0)[vm.camera.timer] ?: 0
                vm.camera = vm.camera.copy(timer = next)
                vm.showToast(if (next > 0) clipString(context, "camera.timerOn", "n" to next) else clipString(context, "camera.timerOff"))
            }
        }
        if (speedOpen) {
            Row(
                Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 168.dp, end = 76.dp).clip(RoundedCornerShape(999.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                SPEEDS.forEach { s ->
                    Text(
                        speedLabel(s), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                        modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(if (s == settings.speed) RecordRed else Color.Transparent)
                            .clickable { vm.camera = vm.camera.copy(speed = s); speedOpen = false }.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
        }

        // Bottom: upload, shutter, take actions
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (recording == null) Column(Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = pickVideos).padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).border(2.dp, Color.White, RoundedCornerShape(8.dp)).background(Veil), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.PhotoLibrary, null, tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                        Text(ct("camera.upload"), style = labelStyle)
                    }
                }
                Shutter(
                    recording = recording != null, enabled = granted && !saving && vm.remaining >= MIN_CLIP, description = ct(if (recording != null) "camera.stop" else if (countdown != null) "camera.cancelCountdown" else "camera.record"),
                    onPress = {
                        pressAt = SystemClock.elapsedRealtime()
                        when {
                            recording != null -> stopTake()
                            countdown != null -> cancelCountdown()
                            vm.camera.timer > 0 -> startCountdown()
                            else -> startTake()
                        }
                    },
                    onRelease = {
                        val now = SystemClock.elapsedRealtime()
                        if (recording != null && now - pressAt > HOLD_MS && now - startedAt > HOLD_MS) stopTake()
                    },
                )
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    if (hasTakes && recording == null && state != "countdown") Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlyphButton(Icons.AutoMirrored.Rounded.Backspace, ct("camera.deleteLast"), enabled = !saving) {
                            val last = project.segments.last()
                            vm.confirm = be.nostu.android.clip.ConfirmRequest("camera.deleteLastTitle", clipString(context, "camera.deleteLastText", "length" to secondsLabel(last.length)), "delete") { vm.deleteLast() }
                        }
                        Box(Modifier.size(48.dp).clip(CircleShape).background(RecordRed).clickable(enabled = !saving) { vm.goEditor() }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Check, ct("camera.toEditor"), tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                    }
                }
            }
            Text(ct("camera.hint"), style = labelStyle.copy(color = Muted, fontSize = 12.sp), modifier = Modifier.alpha(if (recording == null) 1f else 0f))
        }

        when (panel) {
            CameraPanel.Look -> LookPanel(
                title = ct("filter"), look = settings.look, strength = settings.strength, exposure = settings.exposure, frame = lookFrame,
                onPick = { setCameraLook(it) },
                onChange = { s, e, _ -> vm.camera = vm.camera.copy(strength = s, exposure = e) },
                onAll = null, onClose = { panel = CameraPanel.None },
            )
            CameraPanel.Music -> MusicPanel(
                track = vm.currentTrack, audio = project.audio, window = maxOf(15.0, used), tip = ct("camera.musicTip"),
                onPick = { pickMusic(AudioSettings(original = if (project.audio.musicId != null) project.audio.original else 0.3f, music = project.audio.music)) { audio -> if (audio != null) vm.setAudio(audio) } },
                onRemove = { vm.removeMusic(); monitor?.pause() },
                onChange = { audio, final -> if (final) vm.setAudio(audio) },
                onClose = { panel = CameraPanel.None },
            )
            CameraPanel.None -> {}
        }
    }
}

private suspend fun withFrameNanosCompat() = androidx.compose.runtime.withFrameNanos { }

@Composable
private fun Shutter(recording: Boolean, enabled: Boolean, description: String, onPress: () -> Unit, onRelease: () -> Unit) {
    val ring by animateFloatAsState(if (recording) 1.2f else 1f, tween(250), label = "ring")
    val disc by animateDpAsState(if (recording) 28.dp else 64.dp, tween(250), label = "disc")
    val corner by animateDpAsState(if (recording) 8.dp else 32.dp, tween(250), label = "corner")
    val pressHandler by rememberUpdatedState(onPress)
    val releaseHandler by rememberUpdatedState(onRelease)
    Box(
        Modifier.size(96.dp).alpha(if (enabled || recording) 1f else 0.4f).pointerInput(enabled || recording) {
            if (!(enabled || recording)) return@pointerInput
            detectTapGestures(onPress = { pressHandler(); tryAwaitRelease(); releaseHandler() })
        },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(84.dp).scale(ring).clip(CircleShape).background(RecordRed.copy(alpha = 0.3f)))
        Box(Modifier.size(disc).clip(RoundedCornerShape(corner)).background(RecordRed))
    }
}

/** Focus ring with a vertical exposure slider beside it, shown after a tap when the camera supports it. */
@Composable
private fun FocusRing(at: Offset, controller: LifecycleCameraController, value: Float, onValue: (Float) -> Unit) {
    val density = LocalDensity.current
    val range = controller.cameraInfo?.exposureState?.exposureCompensationRange
    val supported = controller.cameraInfo?.exposureState?.isExposureCompensationSupported == true && range != null && range.upper > range.lower
    Box(Modifier.offset { androidx.compose.ui.unit.IntOffset((at.x - with(density) { 36.dp.toPx() }).toInt(), (at.y - with(density) { 36.dp.toPx() }).toInt()) }) {
        Box(Modifier.size(72.dp).border(2.dp, Color.White, CircleShape))
        if (supported) {
            val trackHeight = 120.dp
            Box(
                Modifier.offset(x = 90.dp, y = (-24).dp).size(36.dp, trackHeight + 36.dp).pointerInput(range) {
                    detectVerticalDragCompat { fraction ->
                        val v = range.lower + (1f - fraction) * (range.upper - range.lower)
                        controller.cameraControl?.setExposureCompensationIndex(v.toInt().coerceIn(range.lower, range.upper))
                        onValue(1f - fraction)
                    }
                },
                contentAlignment = Alignment.TopCenter,
            ) {
                Box(Modifier.padding(top = 18.dp).width(2.dp).height(trackHeight).background(Color.White.copy(alpha = 0.7f)))
                Icon(Icons.Rounded.WbSunny, null, tint = Color.White, modifier = Modifier.offset(y = (18.dp + trackHeight * (1f - value.coerceIn(0f, 1f))) - 11.dp).size(22.dp))
            }
        }
    }
}

private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.detectVerticalDragCompat(onFraction: (Float) -> Unit) {
    detectVerticalDragGestures(onDragStart = {}, onDragEnd = {}, onDragCancel = {}) { change, _ ->
        change.consume()
        onFraction((change.position.y / size.height).coerceIn(0f, 1f))
    }
}

/** Take bar: reads the per-frame take clock here, so only this row recomposes while recording. */
@Composable
private fun TakeProgressBar(
    segments: List<Segment>,
    used: Double,
    recording: Boolean,
    takeSeconds: State<Double>,
    maxSeconds: Double,
) {
    val liveTake = if (recording) takeSeconds.value else 0.0
    Row(Modifier.fillMaxWidth().height(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        segments.forEach { s ->
            Box(Modifier.weight((s.length / maxSeconds).toFloat().coerceAtLeast(0.001f)).fillMaxSize().clip(CircleShape).background(RecordRed))
        }
        if (recording) {
            Box(Modifier.weight((liveTake / maxSeconds).toFloat().coerceAtLeast(0.001f)).fillMaxSize().clip(CircleShape).background(RecordRed))
        }
        val rest = (1f - ((used + liveTake) / maxSeconds).toFloat()).coerceAtLeast(0.0001f)
        Box(Modifier.weight(rest).fillMaxSize().clip(CircleShape).background(Veil))
    }
}

/** Film length plus the running take, formatted once per frame inside this leaf only. */
@Composable
private fun TakeTimer(
    used: Double,
    recording: Boolean,
    takeSeconds: State<Double>,
    style: TextStyle,
    modifier: Modifier = Modifier,
) {
    val liveTake = if (recording) takeSeconds.value else 0.0
    Text(formatDuration(used + liveTake), style = style, modifier = modifier)
}
