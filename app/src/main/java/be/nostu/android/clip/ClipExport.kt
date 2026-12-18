package be.nostu.android.clip

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.net.Uri
import android.opengl.GLES20
import android.opengl.GLUtils
import android.util.Size as AndroidSize
import java.util.concurrent.atomic.AtomicReference
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val VERTEX = """
attribute vec4 aFramePosition;
varying vec2 v_uv; varying vec2 v_pos;
void main() {
  v_pos = aFramePosition.xy;
  v_uv = aFramePosition.xy * 0.5 + 0.5;
  gl_Position = aFramePosition;
}"""

// 1:1 port of mobile-video-pwa src/looks.js fragment shader:
// 12 colour looks (including RGB-split + duotone), all 17 motion effects, plus incoming transition animation.
private const val FRAGMENT = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 v_uv; varying vec2 v_pos;
uniform sampler2D uTexSampler; uniform mat3 u_m; uniform vec3 u_o; uniform float u_k; uniform float u_vig;
uniform vec3 u_shadow; uniform vec3 u_high; uniform float u_fade; uniform float u_grain; uniform float u_seed; uniform vec2 u_res;
uniform float u_curve; uniform float u_pivot; uniform float u_shift;
uniform float u_motion; uniform float u_amt; uniform float u_phase;
uniform float u_trans; uniform float u_trans_p;
vec3 sigmoid(vec3 x) { return 1.0 / (1.0 + exp(-u_curve * (x - u_pivot))); }
float hash(vec2 p) { vec3 q = fract(vec3(p.xyx) * 0.1031); q += dot(q, q.yzx + 33.33); return fract((q.x + q.y) * q.z); }
vec3 sampleAt(vec2 uv, float s) {
  vec2 cUv = clamp(uv, 0.0, 1.0);
  return s == 0.0 ? texture2D(uTexSampler, cUv).rgb : vec3(
    texture2D(uTexSampler, clamp(uv + vec2(s, 0.0), 0.0, 1.0)).r,
    texture2D(uTexSampler, cUv).g,
    texture2D(uTexSampler, clamp(uv - vec2(s, 0.0), 0.0, 1.0)).b);
}
vec2 turned(vec2 uv, float angle) {
  float ar = u_res.x / u_res.y;
  vec2 q = (uv - 0.5) * vec2(ar, 1.0);
  float s = sin(angle), c = cos(angle);
  return vec2(q.x * c - q.y * s, q.x * s + q.y * c) / vec2(ar, 1.0) + 0.5;
}
vec2 zoomed(vec2 uv, float s) { return 0.5 + (uv - 0.5) / s; }
void main() {
  float p = clamp(u_phase, 0.0, 1.0), a = u_amt, m = u_motion;
  vec2 uv = v_uv;
  float shift = u_shift;

  // Incoming clip transition (first TRANSITION_SECONDS of clip)
  float tp = clamp(u_trans_p, 0.0, 1.0);
  float te = tp * tp * (3.0 - 2.0 * tp);
  if (u_trans > 0.5 && tp < 1.0) {
    if (u_trans == 1.0) uv.x -= (1.0 - te); // whip
    else if (u_trans == 2.0) uv.y -= (1.0 - te); // slide
    else if (u_trans == 3.0) uv = zoomed(uv, 1.0 + 0.5 * (1.0 - te)); // zoom
    else if (u_trans == 6.0) shift += 0.05 * (1.0 - te); // glitch
  }

  // 17 motion effects (indices match MOTIONS in ClipProject.kt)
  if (m == 1.0) uv = zoomed(uv, 1.0 + 0.35 * a * p);
  else if (m == 2.0) uv = zoomed(uv, 1.0 + 0.35 * a * (1.0 - p));
  else if (m == 3.0) uv = zoomed(uv, 1.0 + 0.5 * a * pow(1.0 - p, 3.0));
  else if (m == 4.0) uv = zoomed(uv, 1.0 + 0.18 * a * sin(p * 12.5664));
  else if (m == 5.0) uv.x -= 0.3 * a * pow(1.0 - p, 2.0);
  else if (m == 6.0) uv.y -= 0.25 * a * pow(1.0 - p, 2.0);
  else if (m == 7.0) uv = turned(zoomed(uv, 1.08), 0.06 * a * sin(p * 9.0) * (1.0 - 0.4 * p));
  else if (m == 8.0) uv += vec2(sin(p * 63.0), cos(p * 51.0)) * 0.013 * a;
  else if (m == 9.0) { uv.x += 0.25 * a * pow(1.0 - p, 3.0); uv = zoomed(uv, 1.0 + 0.12 * a * p); }
  else if (m == 11.0) { uv.x += (hash(vec2(floor(p * 16.0), 3.0)) - 0.5) * 0.09 * a; shift += 0.04 * a; }
  else if (m == 12.0) { uv.x += (hash(vec2(floor(p * 40.0), 7.0)) - 0.5) * 0.006 * a; shift += 0.008 * a; }
  else if (m == 13.0) shift += 0.03 * a * sin(p * 6.2832) * (1.0 - p);
  else if (m == 14.0) { float cells = mix(10.0, 140.0, p); uv = (floor(uv * cells) + 0.5) / cells; }

  vec3 c;
  if (m == 10.0) {
    float d = 0.012 * a;
    c = (sampleAt(uv, shift) + sampleAt(uv + vec2(d, 0.0), shift) + sampleAt(uv - vec2(d, 0.0), shift)
      + sampleAt(uv + vec2(0.0, d), shift) + sampleAt(uv - vec2(0.0, d), shift)) * 0.2;
  } else c = sampleAt(uv, shift);

  vec3 f = clamp(u_m * c + u_o, 0.0, 1.0);
  if (u_curve > 0.0) {
    vec3 lo = sigmoid(vec3(0.0)), hi = sigmoid(vec3(1.0));
    f = (sigmoid(f) - lo) / (hi - lo);
  }
  float l = dot(f, vec3(0.2126, 0.7152, 0.0722));
  f = clamp(f + u_shadow * (1.0 - smoothstep(0.0, 0.6, l)) + u_high * smoothstep(0.4, 1.0, l), 0.0, 1.0);
  f = u_fade + (1.0 - u_fade) * f;
  vec2 cell = floor(gl_FragCoord.xy / u_res * vec2(540.0, 960.0));
  float n = hash(cell + u_seed * vec2(37.0, 17.0)) + hash(cell.yx + u_seed * vec2(11.0, 29.0)) - 1.0;
  f += n * u_grain * (1.0 - 0.6 * abs(l * 2.0 - 1.0));
  if (m == 12.0) f *= 0.86 + 0.14 * sin(v_uv.y * 900.0);
  if (m == 15.0) f += (1.0 - f) * 0.9 * a * exp(-p * 9.0);
  if (m == 16.0) f += (1.0 - f) * 0.85 * a * pow(max(0.0, sin(p * 12.5664)), 24.0);
  f *= 1.0 - u_vig * smoothstep(0.6, 1.5, length(v_pos));
  vec3 outColor = mix(c, clamp(f, 0.0, 1.0), u_k);

  if (u_trans > 0.5 && tp < 1.0) {
    if (u_trans == 4.0) outColor *= te; // dissolve fade-in
    else if (u_trans == 5.0) outColor = mix(outColor, vec3(1.0), 0.85 * (1.0 - tp) * (1.0 - tp)); // flash
  }
  gl_FragColor = vec4(outColor, 1.0);
}"""

/** Applies one [Look], motion effect, and optional incoming transition to every frame of a clip. */
@UnstableApi
class LookEffect(
    private val look: Look,
    private val strength: Float,
    private val exposure: Float,
    private val motion: String = "none",
    private val motionStrength: Float = 1f,
    private val clipDurationUs: Long = 1_000_000L,
    private val transition: String = "none",
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        LookShaderProgram(look, strength, exposure, motion, motionStrength, clipDurationUs, transition)
}

@UnstableApi
private class LookShaderProgram(
    private val look: Look,
    private val strength: Float,
    private val exposure: Float,
    private val motion: String,
    private val motionStrength: Float,
    private val clipDurationUs: Long,
    private val transition: String,
) : BaseGlShaderProgram(false, 1) {
    private val program: GlProgram = try {
        GlProgram(VERTEX, FRAGMENT).also {
            it.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
        }
    } catch (e: Exception) {
        throw VideoFrameProcessingException(e)
    }
    private var size = Size(1, 1)
    private var firstPtsUs: Long = C.TIME_UNSET

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        size = Size(inputWidth, inputHeight)
        return size
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            if (firstPtsUs == C.TIME_UNSET) firstPtsUs = presentationTimeUs
            val elapsedUs = (presentationTimeUs - firstPtsUs).coerceAtLeast(0L)
            val phase = if (clipDurationUs > 0L) (elapsedUs.toDouble() / clipDurationUs).toFloat().coerceIn(0f, 1f) else 0f
            val transUs = (TRANSITION_SECONDS * 1_000_000.0).toLong()
            val transP = if (transUs > 0L) (elapsedUs.toDouble() / transUs).toFloat().coerceIn(0f, 1f) else 1f

            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.setFloatsUniform("u_m", look.m.let { floatArrayOf(it[0], it[3], it[6], it[1], it[4], it[7], it[2], it[5], it[8]) })
            program.setFloatsUniform("u_o", look.o)
            program.setFloatUniform("u_k", strength)
            program.setFloatUniform("u_vig", look.vignette)
            program.setFloatsUniform("u_shadow", look.shadow)
            program.setFloatsUniform("u_high", look.high)
            program.setFloatUniform("u_fade", look.fade)
            program.setFloatUniform("u_grain", look.grain)
            program.setFloatUniform("u_seed", ((presentationTimeUs / 1_000_000.0 * 24).toLong() % 997).toFloat())
            program.setFloatsUniform("u_res", floatArrayOf(size.width.toFloat(), size.height.toFloat()))
            program.setFloatUniform("u_curve", look.curve)
            program.setFloatUniform("u_pivot", 0.5f - exposure * 0.3f)
            program.setFloatUniform("u_shift", look.shift * strength)
            program.setFloatUniform("u_motion", motionIndex(motion).toFloat())
            program.setFloatUniform("u_amt", motionStrength)
            program.setFloatUniform("u_phase", phase)
            program.setFloatUniform("u_trans", transitionIndex(transition).toFloat())
            program.setFloatUniform("u_trans_p", transP)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: Exception) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try { program.delete() } catch (_: Exception) { }
    }
}

/** Dynamic overlay state shared between EditorScreen and the preview GLSL shader (only active while playing). */
data class LiveOverlaySnapshot(
    val overlays: List<ClipOverlay> = emptyList(),
    val enabled: Boolean = false,
    val version: Long = 0L,
)

private fun blendModeIndex(blend: String): Int = when (blend) {
    "difference" -> 1
    "exclusion" -> 2
    "overlay" -> 3
    "screen" -> 4
    "multiply" -> 5
    else -> 0
}

private const val OVERLAY_BLEND_FRAGMENT = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 v_uv;
uniform sampler2D uTexSampler;
uniform sampler2D uOverlay0;
uniform sampler2D uOverlay1;
uniform sampler2D uOverlay2;
uniform sampler2D uOverlay3;
uniform int uLayerCount;
uniform int uMode0;
uniform int uMode1;
uniform int uMode2;
uniform int uMode3;

vec3 blendRgb(vec3 base, vec3 src, int mode) {
  if (mode == 1) return abs(base - src);
  if (mode == 2) return base + src - 2.0 * base * src;
  if (mode == 3) return mix(2.0 * base * src, 1.0 - 2.0 * (1.0 - base) * (1.0 - src), step(0.5, base));
  if (mode == 4) return 1.0 - (1.0 - base) * (1.0 - src);
  if (mode == 5) return base * src;
  return src;
}

vec3 compositeLayer(vec3 base, vec4 tex, int mode) {
  float a = clamp(tex.a, 0.0, 1.0);
  if (a <= 0.001) return base;
  vec3 src = clamp(tex.rgb / a, 0.0, 1.0);
  return mix(base, blendRgb(base, src, mode), a);
}

void main() {
  vec4 vid = texture2D(uTexSampler, v_uv);
  vec3 color = vid.rgb;
  vec2 ouv = vec2(v_uv.x, 1.0 - v_uv.y);
  if (uLayerCount >= 1) color = compositeLayer(color, texture2D(uOverlay0, ouv), uMode0);
  if (uLayerCount >= 2) color = compositeLayer(color, texture2D(uOverlay1, ouv), uMode1);
  if (uLayerCount >= 3) color = compositeLayer(color, texture2D(uOverlay2, ouv), uMode2);
  if (uLayerCount >= 4) color = compositeLayer(color, texture2D(uOverlay3, ouv), uMode3);
  gl_FragColor = vec4(clamp(color, 0.0, 1.0), vid.a);
}"""

/**
 * Composites text, sticker, and image overlays directly onto video frames in OpenGL ES 2.0
 * with true per-overlay blend modes (Normal, Difference, Exclusion, Overlay, Screen, Multiply).
 * Used identically for both live preview and MP4 export.
 */
@UnstableApi
class OverlayBlendGlEffect(
    private val staticOverlays: List<ClipOverlay> = emptyList(),
    private val liveState: AtomicReference<LiveOverlaySnapshot>? = null,
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        ClipOverlays.init(context)
        return OverlayBlendShaderProgram(staticOverlays, liveState)
    }
}

@UnstableApi
private class OverlayBlendShaderProgram(
    private val staticOverlays: List<ClipOverlay>,
    private val liveState: AtomicReference<LiveOverlaySnapshot>?,
) : BaseGlShaderProgram(false, 1) {
    private val program: GlProgram = try {
        GlProgram(VERTEX, OVERLAY_BLEND_FRAGMENT).also {
            it.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
        }
    } catch (e: Exception) {
        throw VideoFrameProcessingException(e)
    }

    private var size = Size(1, 1)
    private val maxLayers = 4
    private val texIds = IntArray(maxLayers)
    private var bitmaps: Array<Bitmap?> = arrayOfNulls(maxLayers)
    private var canvases: Array<Canvas?> = arrayOfNulls(maxLayers)
    private var lastRenderKey: String? = null
    private var lastLayerCount = 0
    private val lastModes = IntArray(maxLayers)

    init {
        val emptyPx = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        GLES20.glGenTextures(maxLayers, texIds, 0)
        for (i in 0 until maxLayers) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texIds[i])
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, emptyPx, 0)
        }
        emptyPx.recycle()
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        size = Size(inputWidth, inputHeight)
        lastRenderKey = null
        return size
    }

    private fun ensureBitmap(slot: Int): Pair<Bitmap, Canvas> {
        val w = size.width.coerceAtLeast(2)
        val h = size.height.coerceAtLeast(2)
        val existing = bitmaps[slot]
        if (existing != null && !existing.isRecycled && existing.width == w && existing.height == h) {
            return existing to canvases[slot]!!
        }
        existing?.recycle()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        bitmaps[slot] = bmp
        canvases[slot] = canvas
        return bmp to canvas
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            val time = presentationTimeUs / 1_000_000.0
            val snap = liveState?.get()
            val allOverlays = if (snap != null) {
                if (snap.enabled) snap.overlays else emptyList()
            } else {
                staticOverlays
            }

            val visible = allOverlays.filter { time >= it.start && time < it.end }

            // Build a cache key; if any visible overlay is animated or keyframed, include frame time (quantized to 60fps)
            val dynamic = visible.any { it.animation != "none" || it.keyframes.isNotEmpty() }
            val timeBucket = if (dynamic) (presentationTimeUs / 16_666L) else 0L
            val renderKey = "${snap?.version ?: 0L}:$timeBucket:${visible.joinToString(",") { it.id }}"

            if (renderKey != lastRenderKey) {
                lastRenderKey = renderKey
                // Group contiguous overlays with the same blend mode into up to 4 layers (preserving painter's order)
                val groups = mutableListOf<Pair<Int, MutableList<ClipOverlay>>>()
                for (o in visible) {
                    val mode = blendModeIndex(o.blend)
                    if (groups.isNotEmpty() && groups.last().first == mode) {
                        groups.last().second.add(o)
                    } else if (groups.size < maxLayers) {
                        groups.add(mode to mutableListOf(o))
                    } else {
                        groups.last().second.add(o)
                    }
                }
                lastLayerCount = groups.size
                val w = size.width.toFloat()
                val h = size.height.toFloat()
                for (i in 0 until lastLayerCount) {
                    val (mode, items) = groups[i]
                    lastModes[i] = mode
                    val (bmp, canvas) = ensureBitmap(i)
                    canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                    for (item in items) {
                        val drawTime = if (time >= item.start && time < item.end) time else null
                        ClipOverlays.drawSingle(canvas, item, w, h, drawTime)
                    }
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texIds[i])
                    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
                }
            }

            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.setSamplerTexIdUniform("uOverlay0", texIds[0], 1)
            program.setSamplerTexIdUniform("uOverlay1", texIds[1], 2)
            program.setSamplerTexIdUniform("uOverlay2", texIds[2], 3)
            program.setSamplerTexIdUniform("uOverlay3", texIds[3], 4)
            program.setIntUniform("uLayerCount", lastLayerCount)
            program.setIntUniform("uMode0", lastModes[0])
            program.setIntUniform("uMode1", lastModes[1])
            program.setIntUniform("uMode2", lastModes[2])
            program.setIntUniform("uMode3", lastModes[3])
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: Exception) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try { program.delete() } catch (_: Exception) { }
        try { GLES20.glDeleteTextures(maxLayers, texIds, 0) } catch (_: Exception) { }
        for (i in 0 until maxLayers) {
            bitmaps[i]?.let { if (!it.isRecycled) it.recycle() }
            bitmaps[i] = null
            canvases[i] = null
        }
    }
}

/** Builds the Media3 [Composition] for a project. Used for both editor preview and MP4 export. */
@UnstableApi
object ClipComposition {
    /** Portrait 9:16 at the sharpest short side any source offers, capped at 1080p. Even sizes keep H.264 happy. */
    fun outputSize(sources: Collection<ClipSource>): AndroidSize {
        val shortSide = sources.maxOfOrNull { min(it.width, it.height) } ?: 0
        val width = min(1080, max(720, (shortSide / 2.0).roundToInt() * 2))
        return AndroidSize(width, ((width * 16 / 9.0) / 2).roundToInt() * 2)
    }

    private fun volume(gain: Float): AudioProcessor? {
        if (gain >= 0.999f) return null
        return ChannelMixingAudioProcessor().apply {
            for (channels in 1..2) putChannelMixingMatrix(ChannelMixingMatrix.createForConstantGain(channels, 2).scaleBy(gain))
        }
    }

    fun build(
        project: ClipProject,
        sources: Map<String, ClipSource>,
        tracks: Map<String, MusicTrack>,
        voiceFiles: Map<String, File> = emptyMap(),
        forExport: Boolean = false,
        liveOverlays: AtomicReference<LiveOverlaySnapshot>? = null,
    ): Composition {
        val used = project.segments.map { sources.getValue(it.sourceId) }.distinct()
        val size = outputSize(used)
        val total = project.filmLength
        val original = project.audio.original

        val items = project.segments.mapIndexed { index, segment ->
            val source = sources.getValue(segment.sourceId)
            val frame = segment.frame
            val needsShader = segment.look != "normal" || segment.motion != "none" || (index > 0 && segment.transition != "none")
            val speed = segment.speed
            val speedProvider = if (speed != 1f) object : SpeedProvider {
                override fun getSpeed(timeUs: Long) = speed
                override fun getNextSpeedChangeTimeUs(timeUs: Long) = C.TIME_UNSET
            } else null
            val video = buildList<Effect> {
                if (source.mirror || !frame.isDefault) {
                    val sx = (if (source.mirror) -1f else 1f) * frame.scale
                    val sy = frame.scale
                    add(
                        ScaleAndRotateTransformation.Builder()
                            .setScale(sx, sy)
                            .setRotationDegrees((-frame.rotation * 90f))
                            .build(),
                    )
                }
                add(
                    Presentation.createForWidthAndHeight(
                        size.width,
                        size.height,
                        if (source.fit == Fit.Cover) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP else Presentation.LAYOUT_SCALE_TO_FIT,
                    ),
                )
                if (needsShader) {
                    add(
                        LookEffect(
                            look = lookById(segment.look),
                            strength = segment.strength,
                            exposure = segment.exposure,
                            motion = segment.motion,
                            motionStrength = segment.motionStrength,
                            clipDurationUs = (segment.length * 1_000_000.0).toLong().coerceAtLeast(1L),
                            transition = if (index > 0) segment.transition else "none",
                        ),
                    )
                }
            }
            val clipping = MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs((segment.start * 1000).toLong())
                .setEndPositionMs((segment.end * 1000).toLong())
                .build()
            val item = MediaItem.Builder().setUri(Uri.fromFile(source.file)).setClippingConfiguration(clipping).build()
            val effectiveVol = (original * segment.volume).coerceIn(0f, 1f)
            val audio = listOfNotNull(volume(effectiveVol))
            val editedBuilder = EditedMediaItem.Builder(item)
                .setDurationUs((source.duration * 1_000_000.0).toLong().coerceAtLeast(1L))
                .setRemoveAudio(effectiveVol <= 0f || !source.hasAudio)
                .setEffects(Effects(audio, video))
            if (speedProvider != null) editedBuilder.setSpeed(speedProvider)
            editedBuilder.build()
        }

        val sequences = mutableListOf(
            EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_VIDEO))
                .addItems(items)
                .build()
        )

        // Background music
        val track = project.audio.musicId?.let { tracks[it] }
        if (track != null && project.audio.music > 0f && project.audio.musicStart < track.duration) {
            val start = project.audio.musicStart
            val clipping = MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs((start * 1000).toLong())
                .setEndPositionMs((min(track.duration, start + total) * 1000).toLong())
                .build()
            val item = MediaItem.Builder().setUri(Uri.fromFile(track.file)).setClippingConfiguration(clipping).build()
            val music = EditedMediaItem.Builder(item)
                .setDurationUs((track.duration * 1_000_000.0).toLong().coerceAtLeast(1L))
                .setRemoveVideo(true)
                .setEffects(Effects(listOfNotNull(volume(project.audio.music)), emptyList()))
                .build()
            sequences += EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
                .addItem(music)
                .build()
        }

        // Voiceover tracks (Transformer supports gaps; CompositionPlayer rejects compositions with gaps)
        if (forExport && project.audio.voice > 0f) {
            for (voice in project.voices) {
                val file = voiceFiles[voice.trackId] ?: continue
                if (!file.exists()) continue
                val startMs = (voice.offset * 1000).toLong().coerceAtLeast(0L)
                val endMs = ((voice.offset + voice.duration) * 1000).toLong().coerceAtLeast(startMs + 100L)
                val clipping = MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(startMs)
                    .setEndPositionMs(endMs)
                    .build()
                val item = MediaItem.Builder().setUri(Uri.fromFile(file)).setClippingConfiguration(clipping).build()
                val edited = EditedMediaItem.Builder(item)
                    .setDurationUs((voice.sourceDuration * 1_000_000.0).toLong().coerceAtLeast(1L))
                    .setRemoveVideo(true)
                    .setEffects(Effects(listOfNotNull(volume(project.audio.voice)), emptyList()))
                    .build()
                val seqBuilder = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
                val gapUs = (voice.at * 1_000_000.0).toLong()
                if (gapUs > 0L) seqBuilder.addGap(gapUs)
                seqBuilder.addItem(edited)
                sequences += seqBuilder.build()
            }
        }

        val builder = Composition.Builder(sequences)
        if (forExport && project.overlays.isNotEmpty()) {
            builder.setEffects(Effects(emptyList(), listOf(OverlayBlendGlEffect(staticOverlays = project.overlays))))
        } else if (!forExport && liveOverlays != null) {
            builder.setEffects(Effects(emptyList(), listOf(OverlayBlendGlEffect(liveState = liveOverlays))))
        }
        return builder.build()
    }
}

class ExportFailure(message: String, cause: Throwable? = null) : Exception(message, cause)

@UnstableApi
object ClipExporter {
    suspend fun export(
        context: Context,
        project: ClipProject,
        sources: Map<String, ClipSource>,
        tracks: Map<String, MusicTrack>,
        voiceFiles: Map<String, File> = emptyMap(),
        onProgress: (Float) -> Unit,
    ): File {
        require(project.segments.isNotEmpty()) { "The timeline is empty." }
        val composition = ClipComposition.build(project, sources, tracks, voiceFiles, forExport = true)
        val out = File(ClipMedia.cacheDir(context), "export-${System.currentTimeMillis()}.mp4")
        val encoder = DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(8_000_000).build())
            .build()
        var transformer: Transformer? = null
        try {
            coroutineScope {
                val holder = ProgressHolder()
                val poller = launch {
                    while (true) {
                        delay(200)
                        val t = transformer ?: continue
                        if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress((holder.progress / 100f).coerceIn(0f, 0.99f))
                    }
                }
                try {
                    suspendCancellableCoroutine<Unit> { cont ->
                        val t = Transformer.Builder(context)
                            .setVideoMimeType(MimeTypes.VIDEO_H264)
                            .setAudioMimeType(MimeTypes.AUDIO_AAC)
                            .setEncoderFactory(encoder)
                            .addListener(object : Transformer.Listener {
                                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                    if (cont.isActive) cont.resume(Unit)
                                }

                                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                                    if (cont.isActive) cont.resumeWithException(ExportFailure(exportException.message ?: "Export failed", exportException))
                                }
                            })
                            .build()
                        transformer = t
                        cont.invokeOnCancellation { t.cancel() }
                        t.start(composition, out.absolutePath)
                    }
                } finally {
                    poller.cancel()
                }
            }
        } catch (e: Throwable) {
            out.delete()
            throw e
        }
        onProgress(1f)
        if (!out.exists() || out.length() == 0L) throw ExportFailure("The export is empty.")
        return out
    }
}
