package be.nostu.android.clip

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import be.nostu.android.util.ignoringErrors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

enum class StudioScreen { Camera, Editor, Publish }
enum class EditorMode { Cut, Annotate }

data class ClipToast(val text: String, val action: String? = null, val run: (() -> Unit)? = null, val id: Long = System.nanoTime())

data class ConfirmRequest(val titleKey: String, val text: String, val confirmKey: String, val onConfirm: () -> Unit)

data class CameraSettings(
    val front: Boolean = false,
    val speed: Float = 1f,
    val timer: Int = 0,
    val look: String = "normal",
    val strength: Float = 1f,
    val exposure: Float = 0f,
)

data class ExportState(val progress: Float = 0f)

data class ExportResult(val file: File, val durationSeconds: Double, val width: Int, val height: Int)

/** Session state for the Clip studio: timeline, sources, music, voiceovers, overlays, export. */
@UnstableApi
class ClipStudioViewModel(application: Application) : AndroidViewModel(application) {
    private val context get() = getApplication<Application>()
    private var serial = 0

    var project by mutableStateOf(ClipProject())
        private set
    val sources = mutableStateMapOf<String, ClipSource>()
    val thumbs = mutableStateMapOf<String, List<Bitmap>>()
    val tracks = mutableStateMapOf<String, MusicTrack>()
    val voiceFiles = mutableStateMapOf<String, File>()

    var screen by mutableStateOf(StudioScreen.Camera)
        private set
    var editorMode by mutableStateOf(EditorMode.Cut)
    var selectedElementId by mutableStateOf<String?>(null)
    var camera by mutableStateOf(CameraSettings())
    var toast by mutableStateOf<ClipToast?>(null)
        private set
    var confirm by mutableStateOf<ConfirmRequest?>(null)
    var exporting by mutableStateOf<ExportState?>(null)
        private set
    var freezing by mutableStateOf(false)
        private set
    var result by mutableStateOf<ExportResult?>(null)
        private set
    /** The project state [result] was rendered from; a different state makes the export stale. */
    private var renderedFrom: ClipProject? = null

    /** Playhead inside the active segment's source (Cut) or film seconds (Annotate). */
    var head by mutableStateOf<Double?>(null)
    var seekNonce by mutableStateOf(0)
        private set
    var timelineVersion by mutableStateOf(0)
        private set
    val publish = ClipPublishState()

    private var exportJob: Job? = null

    init {
        ClipOverlays.init(application)
    }

    fun uid(): String = (++serial).toString()
    val remaining: Double get() = MAX_SECONDS - project.filmLength
    val currentTrack: MusicTrack? get() = project.audio.musicId?.let { tracks[it] }

    fun showToast(text: String, action: String? = null, run: (() -> Unit)? = null) { toast = ClipToast(text, action, run) }
    fun clearToast() { toast = null }

    fun goCamera() { screen = StudioScreen.Camera }
    fun goEditor(mode: EditorMode = EditorMode.Cut) {
        if (project.segments.isEmpty()) return goCamera()
        project = project.select(project.segments.first().id)
        editorMode = mode
        selectedElementId = null
        head = null
        timelineVersion++
        seekNonce++
        screen = StudioScreen.Editor
    }

    fun switchEditorMode(mode: EditorMode) {
        editorMode = mode
        selectedElementId = null
        head = null
    }

    private fun commit(next: ClipProject, message: String? = null, reloadPlayer: Boolean = true) {
        if (next.filmLength > MAX_SECONDS + 1e-6 && next.filmLength > project.filmLength) {
            showToast(clipString(context, "editor.tooLong", "max" to MAX_SECONDS.toInt()))
            return
        }
        project = next
        if (selectedElementId != null &&
            project.overlays.none { it.id == selectedElementId } &&
            project.voices.none { it.id == selectedElementId }
        ) {
            selectedElementId = null
        }
        if (reloadPlayer) timelineVersion++
        if (project.segments.isEmpty()) { goCamera(); return }
        if (message != null) showToast(message, clipString(context, "editor.undo")) { undo() }
    }

    // ── Clips & music ────────────────────────────────────────────────────────

    suspend fun addClip(file: File, fit: Fit, mirror: Boolean, speed: Float = 1f, look: String = "normal", strength: Float = 1f, exposure: Float = 0f): Boolean {
        val sourceId = uid()
        val source = ClipMedia.probe(sourceId, file, fit, mirror)
        val room = remaining * speed
        if (room < MIN_CLIP) throw IllegalStateException("full")
        sources[sourceId] = source
        project = project.addSegment(Segment(uid(), sourceId, source.duration, end = minOf(source.duration, room), speed = speed, look = look, strength = strength, exposure = exposure))
        timelineVersion++
        viewModelScope.launch { thumbs[sourceId] = ClipMedia.thumbnails(source) }
        return source.duration > room
    }

    fun importFiles(uris: List<Uri>) {
        viewModelScope.launch {
            val failed = mutableListOf<String>()
            var shortened = false
            var full = false
            for (uri in uris) {
                try {
                    val (file, name) = ClipMedia.copyToCache(context, uri, "import")
                    try {
                        shortened = addClip(file, Fit.Contain, mirror = false) || shortened
                    } catch (e: Exception) {
                        file.delete()
                        if (e is IllegalStateException && e.message == "full") full = true else failed += name
                    }
                } catch (_: Exception) { failed += uri.lastPathSegment ?: "Video" }
            }
            if (project.segments.isNotEmpty()) {
                if (screen == StudioScreen.Editor) { timelineVersion++ } else goEditor()
            }
            if (failed.isNotEmpty()) showToast(clipString(context, "import.unreadable", "names" to failed.joinToString(", ")))
            else if (full || shortened) showToast(clipString(context, "import.tooLong", "max" to MAX_SECONDS.toInt()))
        }
    }

    fun pickMusic(uri: Uri, defaults: AudioSettings, done: (AudioSettings?) -> Unit) {
        viewModelScope.launch {
            try {
                val (file, name) = ClipMedia.copyToCache(context, uri, "music")
                val id = uid()
                tracks[id] = ClipMedia.readMusic(id, file, name.substringBeforeLast('.').ifEmpty { "Song" })
                done(defaults.copy(musicId = id, musicStart = 0.0))
            } catch (_: Exception) {
                showToast(clipString(context, "music.unreadable"))
                done(null)
            }
        }
    }

    fun resetProject() {
        exportJob?.cancel()
        exportFailed = false
        sources.values.forEach { it.file.delete() }
        tracks.values.forEach { it.file.delete() }
        voiceFiles.values.forEach { it.delete() }
        sources.clear(); thumbs.clear(); tracks.clear(); voiceFiles.clear()
        result?.file?.delete()
        result = null
        renderedFrom = null
        project = ClipProject()
        selectedElementId = null
        editorMode = EditorMode.Cut
        head = null
        publish.reset()
        timelineVersion++
    }

    // ── Camera-side edits ────────────────────────────────────────────────────

    fun deleteLast() { project.segments.lastOrNull()?.let { project = project.removeSegment(it.id) } }
    fun setAudio(audio: AudioSettings) { project = project.setAudio(audio); timelineVersion++ }
    fun setAudioCommitted(audio: AudioSettings) = commit(project.setAudio(audio))
    fun removeMusic() = commit(project.setAudio(AudioSettings(original = project.audio.original, voice = project.audio.voice)), clipString(context, "editor.musicRemoved"))

    fun syncBeats() {
        val track = currentTrack ?: return
        val beats = ClipBeats.beatsWithin(track.beats, project.audio.musicStart, project.audio.musicStart + project.filmLength)
        if (beats.isEmpty() || project.segments.size < 2) return
        commit(project.snapCutsToBeats(beats), clipString(context, "music.synced"))
    }

    // ── Undo / Redo / Selection ──────────────────────────────────────────────

    fun undo() {
        if (project.history.isEmpty()) return
        project = project.undo()
        head = null
        timelineVersion++
        if (project.segments.isEmpty()) goCamera()
    }

    fun redo() {
        if (project.future.isEmpty()) return
        project = project.redo()
        head = null
        timelineVersion++
    }

    fun select(id: String) { project = project.select(id); head = null; seekNonce++ }
    fun followPlayback(id: String) { if (project.activeId != id) project = project.select(id) }

    // ── Cut-mode edits ───────────────────────────────────────────────────────

    fun canSplit(segment: Segment): Boolean {
        val h = head ?: return false
        return editorMode == EditorMode.Cut && h > segment.start + MIN_CLIP && h < segment.end - MIN_CLIP
    }

    fun split() {
        val segment = project.active ?: return
        val at = head
        if (at == null || !canSplit(segment)) return showToast(clipString(context, "editor.splitHint"))
        commit(project.splitSegment(segment.id, at, uid()))
        head = at
    }

    fun move(direction: Int) {
        val segment = project.active ?: return
        ignoringErrors { commit(project.moveSegment(segment.id, direction)) }
    }

    fun removeActive() {
        val segment = project.active ?: return
        val index = project.segments.indexOf(segment)
        head = null
        commit(project.removeSegment(segment.id), clipString(context, "editor.deleted", "n" to index + 1))
    }

    fun duplicateActive() {
        val segment = project.active ?: return
        if (remaining < segment.length - 1e-6) return showToast(clipString(context, "editor.tooLong", "max" to MAX_SECONDS.toInt()))
        head = null
        commit(project.duplicateSegment(segment.id, uid()), clipString(context, "editor.duplicated"))
    }

    fun freezeActive() {
        val segment = project.active ?: return
        val source = sources[segment.sourceId] ?: return
        val at = head?.takeIf { it in segment.start..segment.end } ?: segment.start
        val length = minOf(FREEZE_SECONDS, remaining)
        if (length < MIN_CLIP) return showToast(clipString(context, "editor.tooLong", "max" to MAX_SECONDS.toInt()))
        if (freezing) return
        freezing = true
        viewModelScope.launch {
            try {
                val file = ClipMedia.stillClip(context, source, at, FREEZE_SECONDS)
                val sourceId = uid()
                val info = ClipMedia.probe(sourceId, file, source.fit, source.mirror).copy(hasAudio = false)
                sources[sourceId] = info
                thumbs[sourceId] = ClipMedia.thumbnails(info)
                val base = project
                var next = project
                var index = project.segments.indexOf(segment) + 1
                if (at > segment.start + MIN_CLIP && at < segment.end - MIN_CLIP) {
                    next = next.splitSegment(segment.id, at, uid())
                } else if (at <= segment.start + MIN_CLIP) {
                    index -= 1
                }
                next = next.addSegment(
                    Segment(
                        id = uid(), sourceId = sourceId, duration = info.duration, end = minOf(info.duration, length),
                        look = segment.look, strength = segment.strength, exposure = segment.exposure, frame = segment.frame,
                    ),
                    index,
                )
                head = null
                commit(next.squashTo(base), clipString(context, "freeze.added"))
            } catch (_: Exception) {
                showToast(clipString(context, "freeze.failed"))
            } finally {
                freezing = false
            }
        }
    }

    fun changeSpeed(speed: Float) {
        val segment = project.active ?: return
        if (speed == segment.speed) return
        if (project.filmLength - segment.length + (segment.end - segment.start) / speed > MAX_SECONDS + 1e-6) {
            return showToast(clipString(context, "editor.speedTooLong", "speed" to speedLabel(speed), "max" to MAX_SECONDS.toInt()))
        }
        commit(project.setSpeed(segment.id, speed))
    }

    fun commitTrim(segment: Segment, start: Double, end: Double) {
        try { commit(project.trimSegment(segment.id, start, end)) }
        catch (_: Exception) { showToast(clipString(context, "editor.tooShort")); timelineVersion++ }
    }

    fun setStyleForActive(look: String? = null, strength: Float? = null, exposure: Float? = null, motion: String? = null, motionStrength: Float? = null) {
        val segment = project.active ?: return
        commit(project.setStyle(listOf(segment.id), look, strength, exposure, motion, motionStrength))
    }

    fun applyTemplateToActive(templateId: String) {
        val tpl = TEMPLATES.firstOrNull { it.id == templateId } ?: return
        val segment = project.active ?: return
        commit(project.setStyle(listOf(segment.id), look = tpl.look, strength = tpl.strength, exposure = 0f, motion = tpl.motion, motionStrength = tpl.motionStrength))
    }

    fun applyStyleToAll() {
        val segment = project.active ?: return
        commit(
            project.setStyle(project.segments.map { it.id }, segment.look, segment.strength, segment.exposure, segment.motion, segment.motionStrength),
            clipString(context, "editor.styleAll"),
        )
    }

    fun setTransition(segmentId: String, transition: String) {
        commit(project.setTransition(segmentId, transition))
    }

    fun setVolumeForActive(volume: Float) {
        val segment = project.active ?: return
        commit(project.setVolume(listOf(segment.id), volume))
    }

    fun applyVolumeToAll() {
        val segment = project.active ?: return
        commit(project.setVolume(project.segments.map { it.id }, segment.volume), clipString(context, "volume.all"))
    }

    fun setFrameForActive(frame: FrameTransform) {
        val segment = project.active ?: return
        commit(project.setFrame(segment.id, frame))
    }

    // ── Annotate-mode edits: Text, Stickers, Images, Keyframes, Tracking, Voiceover ──

    fun addTextOverlay(
        text: String,
        style: String,
        color: String,
        background: String,
        atTime: Double,
        font: String = "sans",
        blend: String = "normal",
        animation: String = "none",
        align: String = "center",
        opacity: Float = 1f,
    ) {
        val len = project.filmLength
        val start = atTime.coerceIn(0.0, maxOf(0.0, len - MIN_CLIP))
        val end = minOf(len, start + 3.0).coerceAtLeast(start + MIN_CLIP)
        val id = uid()
        commit(
            project.addOverlay(
                ClipOverlay(
                    id = id,
                    kind = OverlayKind.Text,
                    text = text,
                    y = 0.28f,
                    start = start,
                    end = end,
                    style = style,
                    color = color,
                    background = background,
                    font = font,
                    blend = blend,
                    animation = animation,
                    align = align,
                    opacity = opacity,
                ),
            ),
            reloadPlayer = false,
        )
        selectedElementId = id
    }

    fun addStickerOverlay(emoji: String, atTime: Double) {
        val len = project.filmLength
        val start = atTime.coerceIn(0.0, maxOf(0.0, len - MIN_CLIP))
        val end = minOf(len, start + 3.0).coerceAtLeast(start + MIN_CLIP)
        val id = uid()
        commit(project.addOverlay(ClipOverlay(id = id, kind = OverlayKind.Sticker, text = emoji, size = 0.16f, start = start, end = end)), reloadPlayer = false)
        selectedElementId = id
    }

    fun addImageOverlay(uri: Uri, atTime: Double) {
        viewModelScope.launch {
            try {
                val (file, name) = ClipMedia.copyToCache(context, uri, "sticker")
                val len = project.filmLength
                val start = atTime.coerceIn(0.0, maxOf(0.0, len - MIN_CLIP))
                val end = minOf(len, start + 3.0).coerceAtLeast(start + MIN_CLIP)
                val id = uid()
                commit(
                    project.addOverlay(
                        ClipOverlay(
                            id = id,
                            kind = OverlayKind.Image,
                            text = name.substringBeforeLast('.').ifEmpty { "Bild" },
                            size = 0.24f,
                            start = start,
                            end = end,
                            imagePath = file.absolutePath,
                        ),
                    ),
                    reloadPlayer = false,
                )
                selectedElementId = id
            } catch (_: Exception) {
                showToast(clipString(context, "overlay.imageFailed"))
            }
        }
    }

    fun toggleKeyframe(id: String, time: Double) {
        val o = project.overlays.firstOrNull { it.id == id } ?: return
        val clamped = time.coerceIn(o.start, o.end)
        val existingIdx = o.keyframes.indexOfFirst { kotlin.math.abs(it.time - clamped) < 0.08 }
        val nextKfs = if (existingIdx >= 0) {
            o.keyframes.filterIndexed { i, _ -> i != existingIdx }
        } else {
            val tf = o.transformAt(clamped)
            (o.keyframes + OverlayKeyframe(clamped, tf.x, tf.y, tf.size, tf.rotation)).sortedBy { it.time }
        }
        commit(project.updateOverlay(id) { it.copy(keyframes = nextKfs) }, reloadPlayer = false)
    }

    fun clearKeyframes(id: String) {
        val o = project.overlays.firstOrNull { it.id == id } ?: return
        if (o.keyframes.isEmpty()) return
        commit(project.updateOverlay(id) { it.copy(keyframes = emptyList()) }, clipString(context, "keyframe.cleared"), reloadPlayer = false)
    }

    fun updateOverlay(id: String, update: (ClipOverlay) -> ClipOverlay) {
        commit(project.updateOverlay(id, update), reloadPlayer = false)
    }

    fun duplicateOverlay(id: String) {
        val o = project.overlays.firstOrNull { it.id == id } ?: return
        val newId = uid()
        val copy = o.copy(id = newId, x = (o.x + 0.04f).coerceAtMost(0.92f), y = (o.y + 0.04f).coerceAtMost(0.92f))
        commit(project.addOverlay(copy), reloadPlayer = false)
        selectedElementId = newId
    }

    fun moveOverlayLayer(id: String, direction: Int) {
        ignoringErrors { commit(project.moveOverlayLayer(id, direction), reloadPlayer = false) }
    }

    fun removeElement(id: String) {
        when {
            project.overlays.any { it.id == id } -> commit(project.removeOverlay(id), clipString(context, "overlay.removed"), reloadPlayer = false)
            project.voices.any { it.id == id } -> commit(project.removeVoice(id), clipString(context, "voice.removed"), reloadPlayer = false)
        }
        if (selectedElementId == id) selectedElementId = null
    }

    fun addVoiceTake(file: File, atSeconds: Double, durationSeconds: Double) {
        val trackId = uid()
        val id = uid()
        voiceFiles[trackId] = file
        val clampedDur = minOf(durationSeconds, (project.filmLength - atSeconds).coerceAtLeast(MIN_CLIP))
        commit(project.addVoice(VoiceTake(id, trackId, atSeconds, clampedDur, 0.0, durationSeconds)), clipString(context, "voice.added"), reloadPlayer = false)
        selectedElementId = id
    }

    fun trimVoice(id: String, start: Double, end: Double) {
        ignoringErrors { commit(project.trimVoice(id, start, end), reloadPlayer = false) }
    }

    // ── Export ───────────────────────────────────────────────────────────────

    /** Rendering inputs only: undo history and the selected clip don't change the film. */
    private fun ClipProject.renderKey() = copy(activeId = null, history = emptyList(), future = emptyList())

    /** True when [result] still matches the current project (and the music/voice files it used). */
    val resultIsCurrent: Boolean get() = result != null && renderedFrom == project.renderKey()

    /**
     * Opens the publish step and renders in the background so the user can fill in title and tags meanwhile.
     * An earlier render is reused only if the project hasn't changed since.
     */
    fun openPublish() {
        screen = StudioScreen.Publish
        if (!resultIsCurrent) export()
    }

    fun export() {
        if (exportJob?.isActive == true) return
        exporting = ExportState(0f)
        val snapshot = project.renderKey()
        exportJob = viewModelScope.launch {
            try {
                val used = project.segments.map { sources.getValue(it.sourceId) }.distinct()
                val size = ClipComposition.outputSize(used)
                val file = ClipExporter.export(context, project, sources.toMap(), tracks.toMap(), voiceFiles.toMap()) { p -> exporting = ExportState(p) }
                result?.file?.delete()
                result = ExportResult(file, project.filmLength, size.width, size.height)
                renderedFrom = snapshot
                publish.onNewResult()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("ClipExport", "Export failed", e)
                exportFailed = true
            } finally {
                exporting = null
            }
        }
    }

    var exportFailed by mutableStateOf(false)
        private set

    fun retryExport() { exportFailed = false; export() }

    /** Back from publish: stop a render in flight, the user is about to change the film anyway. */
    fun backToEditor() {
        exportJob?.cancel()
        exportFailed = false
        head = null; timelineVersion++; seekNonce++; screen = StudioScreen.Editor
    }
    fun newVideo() { resetProject(); screen = StudioScreen.Camera }

    override fun onCleared() {
        ClipMedia.cacheDir(context).listFiles()?.forEach { it.delete() }
    }
}
