package be.nostu.android.clip

import kotlin.math.abs
import kotlin.math.min

/**
 * Non-destructive timeline, a 1:1 port of mobile-video-pwa (Clip v0.1.10) src/project.js.
 * Source media are managed separately and never mutated. Times are seconds.
 */
const val MAX_SECONDS = 60.0
const val MIN_CLIP = 0.3
const val HOLD_MS = 350L
const val FREEZE_SECONDS = 2.0
const val TRANSITION_SECONDS = 0.3

val SPEEDS = listOf(0.5f, 1f, 1.5f, 2f, 3f)
val TRANSITIONS = listOf("none", "whip", "slide", "zoom", "dissolve", "flash", "glitch")
val MOTIONS = listOf(
    "none", "zoomin", "zoomout", "punch", "pulse", "slide", "drop", "swing",
    "shake", "whip", "blur", "glitch", "vhs", "chroma", "pixelate", "flash", "strobe",
)
val OVERLAY_STYLES = listOf("plain", "box", "highlighter", "outline", "neon", "frosted")
val OVERLAY_FONTS = listOf("sans", "jakarta", "anton", "playfair", "mono", "caveat", "fredoka", "syne")
val OVERLAY_BLENDS = listOf("normal", "difference", "exclusion", "overlay", "screen", "multiply")
val OVERLAY_ANIMATIONS = listOf("none", "pop", "fade", "slide_up", "typewriter")
val OVERLAY_ALIGNS = listOf("left", "center", "right")

data class FrameTransform(
    val scale: Float = 1f,
    val x: Float = 0f,
    val y: Float = 0f,
    val rotation: Int = 0, // quarter turns clockwise: 0..3
) {
    val isDefault: Boolean get() = scale == 1f && x == 0f && y == 0f && rotation == 0
}

val DEFAULT_FRAME = FrameTransform()

data class Segment(
    val id: String,
    val sourceId: String,
    val duration: Double,
    val min: Double = 0.0,
    val max: Double = duration,
    val start: Double = 0.0,
    val end: Double = duration,
    val speed: Float = 1f,
    val look: String = "normal",
    val strength: Float = 1f,
    val exposure: Float = 0f,
    val motion: String = "none",
    val motionStrength: Float = 1f,
    val transition: String = "none",
    val volume: Float = 1f,
    val frame: FrameTransform = DEFAULT_FRAME,
) {
    /** Film seconds this segment occupies after its speed is applied. */
    val length: Double get() = (end - start) / speed
}

data class AudioSettings(
    val musicId: String? = null,
    val musicStart: Double = 0.0,
    val original: Float = 1f,
    val music: Float = 1f,
    val voice: Float = 1f,
)

enum class OverlayKind { Text, Sticker, Image }

data class OverlayKeyframe(
    val time: Double,
    val x: Float,
    val y: Float,
    val size: Float? = null,
    val rotation: Float? = null,
)

data class OverlayTransform(
    val x: Float,
    val y: Float,
    val size: Float,
    val rotation: Float,
)

/**
 * Text, stickers, and image overlays sit on the film (not on a clip): start and end are film seconds,
 * x and y the centre as a share of the frame (0..1), size the height as a share of frame width,
 * rotation in radians. Optional [keyframes] interpolate position/scale/rotation over time.
 */
data class ClipOverlay(
    val id: String,
    val kind: OverlayKind,
    val text: String,
    val x: Float = 0.5f,
    val y: Float = 0.4f,
    val size: Float = 0.085f,
    val rotation: Float = 0f,
    val start: Double = 0.0,
    val end: Double = 3.0,
    val style: String = "plain",
    val color: String = "#ffffff",
    val background: String = "#000000",
    val font: String = "sans",
    val blend: String = "normal",
    val animation: String = "none",
    val align: String = "center",
    val opacity: Float = 1f,
    val imagePath: String? = null,
    val keyframes: List<OverlayKeyframe> = emptyList(),
) {
    fun transformAt(time: Double): OverlayTransform {
        if (keyframes.isEmpty()) return OverlayTransform(x, y, size, rotation)
        val sorted = keyframes.sortedBy { it.time }
        if (time <= sorted.first().time) {
            val k = sorted.first()
            return OverlayTransform(k.x, k.y, k.size ?: size, k.rotation ?: rotation)
        }
        if (time >= sorted.last().time) {
            val k = sorted.last()
            return OverlayTransform(k.x, k.y, k.size ?: size, k.rotation ?: rotation)
        }
        for (i in 0 until sorted.size - 1) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (time >= a.time && time <= b.time) {
                val span = (b.time - a.time).coerceAtLeast(1e-6)
                val f = ((time - a.time) / span).toFloat().coerceIn(0f, 1f)
                val sA = a.size ?: size
                val sB = b.size ?: size
                val rA = a.rotation ?: rotation
                val rB = b.rotation ?: rotation
                return OverlayTransform(
                    x = a.x + (b.x - a.x) * f,
                    y = a.y + (b.y - a.y) * f,
                    size = sA + (sB - sA) * f,
                    rotation = rA + (rB - rA) * f,
                )
            }
        }
        return OverlayTransform(x, y, size, rotation)
    }
}

data class VoiceTake(
    val id: String,
    val trackId: String,
    val at: Double,
    val duration: Double,
    val offset: Double = 0.0,
    val sourceDuration: Double = duration,
)

data class Snapshot(
    val segments: List<Segment>,
    val activeId: String?,
    val audio: AudioSettings,
    val overlays: List<ClipOverlay>,
    val voices: List<VoiceTake>,
)

data class ClipProject(
    val segments: List<Segment> = emptyList(),
    val activeId: String? = null,
    val audio: AudioSettings = AudioSettings(),
    val overlays: List<ClipOverlay> = emptyList(),
    val voices: List<VoiceTake> = emptyList(),
    val history: List<Snapshot> = emptyList(),
    val future: List<Snapshot> = emptyList(),
) {
    val filmLength: Double
        get() {
            val count = segments.size
            if (count == 0) return 0.0
            val s = starts(segments)
            return s[count - 1] + segments[count - 1].length
        }

    val active: Segment? get() = segments.firstOrNull { it.id == activeId } ?: segments.firstOrNull()

    private fun snapshot() = Snapshot(segments, activeId, audio, overlays, voices)

    private fun edit(block: (MutableList<Segment>, Snapshot) -> Snapshot): ClipProject {
        val list = segments.toMutableList()
        val next = block(list, snapshot())
        return ClipProject(next.segments, next.activeId, next.audio, next.overlays, next.voices, history + snapshot(), emptyList())
    }

    /** Several edits made as one user gesture undo as one. */
    fun squashTo(base: ClipProject): ClipProject = copy(history = history.take(base.history.size + 1))

    private fun indexOf(id: String): Int {
        val i = segments.indexOfFirst { it.id == id }
        require(i >= 0) { "Unknown segment" }
        return i
    }

    fun addSegment(segment: Segment, index: Int = segments.size): ClipProject {
        require(segment.id.isNotEmpty() && segment.sourceId.isNotEmpty() && segments.none { it.id == segment.id }) { "Invalid or duplicate segment ID" }
        validateTrim(segment.start, segment.end, segment.duration)
        validateSpeed(segment.speed)
        validateStyle(segment.look, segment.strength, segment.exposure, segment.motion, segment.motionStrength)
        validateFrame(segment.frame)
        require(segment.transition in TRANSITIONS && segment.volume in 0f..1f && index in 0..segments.size) { "Invalid segment" }
        return edit { list, s -> list.add(index, segment); s.copy(segments = list, activeId = segment.id) }
    }

    fun duplicateSegment(id: String, newId: String): ClipProject {
        val index = indexOf(id)
        require(newId.isNotEmpty() && segments.none { it.id == newId }) { "Invalid or duplicate segment ID" }
        return edit { list, s ->
            list.add(index + 1, list[index].copy(id = newId, transition = "none"))
            s.copy(segments = list, activeId = newId)
        }
    }

    /** Trims stay within the segment's own part of the source [min, max], so split halves never overlap. */
    fun trimSegment(id: String, start: Double, end: Double): ClipProject {
        val segment = segments[indexOf(id)]
        validateTrim(start - segment.min, end - segment.min, segment.max - segment.min)
        return edit { list, s -> list[indexOf(id)] = segment.copy(start = start, end = end); s.copy(segments = list) }
    }

    fun setSpeed(id: String, speed: Float): ClipProject {
        val i = indexOf(id)
        validateSpeed(speed)
        return edit { list, s -> list[i] = list[i].copy(speed = speed); s.copy(segments = list) }
    }

    fun setLook(ids: List<String>, look: String, strength: Float = 1f, exposure: Float = 0f): ClipProject =
        setStyle(ids, look = look, strength = strength, exposure = exposure)

    fun setStyle(
        ids: List<String>,
        look: String? = null,
        strength: Float? = null,
        exposure: Float? = null,
        motion: String? = null,
        motionStrength: Float? = null,
    ): ClipProject {
        ids.forEach { indexOf(it) }
        return edit { list, s ->
            for (id in ids) {
                val i = list.indexOfFirst { it.id == id }
                val cur = list[i]
                val updated = cur.copy(
                    look = look ?: cur.look,
                    strength = strength ?: cur.strength,
                    exposure = exposure ?: cur.exposure,
                    motion = motion ?: cur.motion,
                    motionStrength = motionStrength ?: cur.motionStrength,
                )
                validateStyle(updated.look, updated.strength, updated.exposure, updated.motion, updated.motionStrength)
                list[i] = updated
            }
            s.copy(segments = list)
        }
    }

    fun setTransition(id: String, transition: String): ClipProject {
        val i = indexOf(id)
        require(transition in TRANSITIONS) { "Invalid transition" }
        return edit { list, s -> list[i] = list[i].copy(transition = transition); s.copy(segments = list) }
    }

    fun setVolume(ids: List<String>, volume: Float): ClipProject {
        ids.forEach { indexOf(it) }
        require(volume in 0f..1f) { "Invalid volume" }
        return edit { list, s ->
            for (id in ids) { val i = list.indexOfFirst { it.id == id }; list[i] = list[i].copy(volume = volume) }
            s.copy(segments = list)
        }
    }

    fun setFrame(id: String, frame: FrameTransform): ClipProject {
        val i = indexOf(id)
        validateFrame(frame)
        return edit { list, s -> list[i] = list[i].copy(frame = frame); s.copy(segments = list) }
    }

    fun setAudio(audio: AudioSettings): ClipProject {
        require(
            audio.musicStart >= 0 &&
                audio.original in 0f..1f &&
                audio.music in 0f..1f &&
                audio.voice in 0f..1f &&
                (audio.musicId == null || audio.musicId.isNotEmpty()),
        ) { "Invalid audio settings" }
        return edit { _, s -> s.copy(audio = audio) }
    }

    fun addOverlay(overlay: ClipOverlay): ClipProject {
        require(overlays.none { it.id == overlay.id }) { "Duplicate overlay" }
        validateOverlay(overlay)
        return edit { _, s -> s.copy(overlays = overlays + overlay) }
    }

    fun updateOverlay(id: String, update: (ClipOverlay) -> ClipOverlay): ClipProject {
        val index = overlays.indexOfFirst { it.id == id }
        require(index >= 0) { "Unknown overlay" }
        val updated = update(overlays[index]).copy(id = id)
        validateOverlay(updated)
        return edit { _, s ->
            val list = overlays.toMutableList()
            list[index] = updated
            s.copy(overlays = list)
        }
    }

    fun removeOverlay(id: String): ClipProject {
        require(overlays.any { it.id == id }) { "Unknown overlay" }
        return edit { _, s -> s.copy(overlays = overlays.filterNot { it.id == id }) }
    }

    /** Moves an overlay one step up (+1 = closer to front) or down (-1 = closer to back) in z-order. */
    fun moveOverlayLayer(id: String, direction: Int): ClipProject {
        val index = overlays.indexOfFirst { it.id == id }
        require(index >= 0) { "Unknown overlay" }
        val target = index + direction
        require((direction == 1 || direction == -1) && target in overlays.indices) { "Invalid layer move" }
        return edit { _, s ->
            val list = overlays.toMutableList()
            val item = list.removeAt(index)
            list.add(target, item)
            s.copy(overlays = list)
        }
    }

    fun addVoice(voice: VoiceTake): ClipProject {
        require(voice.id.isNotEmpty() && voice.trackId.isNotEmpty() && voice.at >= 0 && voice.duration > 0 && voices.none { it.id == voice.id }) { "Invalid voiceover" }
        return edit { _, s -> s.copy(voices = voices + voice) }
    }

    fun trimVoice(id: String, start: Double, end: Double): ClipProject {
        val voice = voices.firstOrNull { it.id == id } ?: throw IllegalArgumentException("Unknown voiceover")
        val origin = voice.at - voice.offset
        require(start >= 0) { "Invalid voiceover start" }
        validateTrim(start - origin, end - origin, voice.sourceDuration)
        return edit { _, s ->
            s.copy(voices = voices.map { if (it.id == id) it.copy(at = start, offset = start - origin, duration = end - start) else it })
        }
    }

    fun removeVoice(id: String): ClipProject {
        require(voices.any { it.id == id }) { "Unknown voiceover" }
        return edit { _, s -> s.copy(voices = voices.filterNot { it.id == id }) }
    }

    /** Moves every cut onto the beat nearest to it (beats in film seconds). */
    fun snapCutsToBeats(beats: List<Double>, minLength: Double = MIN_CLIP): ClipProject {
        if (beats.isEmpty() || segments.size < 2) return this
        return edit { list, s ->
            for (i in 0 until list.size - 1) {
                val seg = list[i]
                val begin = starts(list)[i]
                val overlap = overlapBefore(list, i + 1)
                val cut = begin + seg.length - overlap
                fun endAt(beat: Double) = seg.start + (beat - begin + overlap) * seg.speed
                val reachable = beats.filter { beat -> endAt(beat) - seg.start >= minLength * seg.speed && endAt(beat) <= seg.max + 1e-9 }
                if (reachable.isEmpty()) continue
                val best = reachable.minBy { abs(it - cut) }
                list[i] = seg.copy(end = min(seg.max, endAt(best)))
            }
            s.copy(segments = list)
        }
    }

    /** Each half becomes a clip of its own: its trim range ends (or starts) at the cut. */
    fun splitSegment(id: String, at: Double, newId: String): ClipProject {
        val segment = segments[indexOf(id)]
        require(newId.isNotEmpty() && segments.none { it.id == newId } && at.isFinite() && at > segment.start && at < segment.end) { "Invalid split" }
        return edit { list, s ->
            val i = list.indexOfFirst { it.id == id }
            list.removeAt(i)
            list.add(i, segment.copy(end = at, max = at))
            list.add(i + 1, segment.copy(id = newId, start = at, min = at, transition = "none"))
            s.copy(segments = list, activeId = newId)
        }
    }

    fun moveSegment(id: String, direction: Int): ClipProject {
        val index = indexOf(id)
        val target = index + direction
        require((direction == 1 || direction == -1) && target in segments.indices) { "Invalid move" }
        return edit { list, s -> val seg = list.removeAt(index); list.add(target, seg); s.copy(segments = list) }
    }

    fun removeSegment(id: String): ClipProject {
        val index = indexOf(id)
        return edit { list, s ->
            list.removeAt(index)
            s.copy(segments = list, activeId = list.getOrNull(minOf(index, list.size - 1))?.id)
        }
    }

    fun undo(): ClipProject {
        val last = history.lastOrNull() ?: return this
        return ClipProject(last.segments, last.activeId, last.audio, last.overlays, last.voices, history.dropLast(1), future + snapshot())
    }

    fun redo(): ClipProject {
        val next = future.lastOrNull() ?: return this
        return ClipProject(next.segments, next.activeId, next.audio, next.overlays, next.voices, history + snapshot(), future.dropLast(1))
    }

    fun select(id: String?): ClipProject = copy(activeId = id)

    companion object {
        private val HEX = Regex("^#[0-9a-fA-F]{6}$")

        fun overlapBefore(segments: List<Segment>, i: Int): Double {
            val seg = segments.getOrNull(i) ?: return 0.0
            val prev = segments.getOrNull(i - 1) ?: return 0.0
            if (seg.transition == "none" || seg.transition !in TRANSITIONS) return 0.0
            return minOf(TRANSITION_SECONDS, prev.length / 2.0, seg.length / 2.0)
        }

        fun starts(segments: List<Segment>): List<Double> {
            val times = ArrayList<Double>(segments.size)
            var offset = 0.0
            segments.forEachIndexed { i, seg ->
                times.add(offset)
                offset += seg.length - (if (i + 1 < segments.size) overlapBefore(segments, i + 1) else 0.0)
            }
            return times
        }

        fun validateTrim(start: Double, end: Double, duration: Double) {
            require(start.isFinite() && end.isFinite() && duration.isFinite() && duration > 0) { "Invalid media duration or trim bounds" }
            require(start >= -1e-9 && end <= duration + 1e-9 && start < end) { "Trim selection must lie within the clip and have positive duration" }
        }

        fun validateSpeed(speed: Float) = require(speed in SPEEDS) { "Invalid speed" }

        fun validateStyle(look: String, strength: Float, exposure: Float, motion: String, motionStrength: Float) {
            require(look.isNotEmpty() && strength in 0f..1f && exposure in -1f..1f) { "Invalid look" }
            require(motion in MOTIONS && motionStrength in 0f..1f) { "Invalid motion" }
        }

        fun validateFrame(frame: FrameTransform) {
            require(frame.scale in 0.5f..4f && abs(frame.x) <= 1f && abs(frame.y) <= 1f && frame.rotation in 0..3) { "Invalid frame" }
        }

        fun validateOverlay(o: ClipOverlay) {
            val placed = o.x in 0f..1f && o.y in 0f..1f && o.size > 0f && o.size <= 3f && o.rotation.isFinite() && o.start >= 0.0 && o.end > o.start
            val commonOk = o.blend in OVERLAY_BLENDS && o.animation in OVERLAY_ANIMATIONS && o.opacity in 0.05f..1f
            val kindOk = when (o.kind) {
                OverlayKind.Text -> o.text.trim().isNotEmpty() && o.style in OVERLAY_STYLES && o.font in OVERLAY_FONTS && o.align in OVERLAY_ALIGNS && HEX.matches(o.color) && HEX.matches(o.background)
                OverlayKind.Sticker -> o.text.trim().isNotEmpty()
                OverlayKind.Image -> !o.imagePath.isNullOrBlank()
            }
            require(o.id.isNotEmpty() && placed && commonOk && kindOk) { "Invalid overlay" }
        }
    }
}

fun formatDuration(seconds: Double): String {
    if (!seconds.isFinite() || seconds < 0) return "--:--"
    val whole = seconds.toInt()
    return "%02d:%02d".format(whole / 60, whole % 60)
}
