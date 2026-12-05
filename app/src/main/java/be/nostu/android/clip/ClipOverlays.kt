package be.nostu.android.clip

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlendMode as AndroidBlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.core.content.res.ResourcesCompat
import be.nostu.android.R
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Text, emoji stickers, and image overlays over the film.
 * Both the editor preview canvas and the GLSL shader export/preview draw with [drawOverlays] / [drawSingle],
 * so overlays sit in the export at the exact pixel where they sat on screen.
 */
object ClipOverlays {
    private const val LINE_HEIGHT = 1.18f
    private const val ANIM_IN_SECONDS = 0.35
    private const val ANIM_OUT_SECONDS = 0.25

    val TEXT_COLORS = listOf(
        "#ffffff", "#000000", "#fe2c55", "#ffd60a",
        "#30d158", "#0a84ff", "#bf5af2", "#ff9f0a",
    )

    val STICKERS = listOf(
        "🔥", "😂", "😍", "🥳", "😎", "🤯", "👀", "💯",
        "✨", "❤️", "👍", "🙌", "🎉", "⭐", "⚡", "🌈",
        "☀️", "🌙", "🍕", "☕", "🎵", "📍", "✅", "❗",
    )

    data class FontSpec(val id: String, val label: String, val resId: Int?)

    val FONTS = listOf(
        FontSpec("sans", "Classic", null),
        FontSpec("jakarta", "Modern", R.font.font_jakarta),
        FontSpec("anton", "Impact", R.font.font_anton),
        FontSpec("playfair", "Cinema", R.font.font_playfair_italic),
        FontSpec("mono", "Mono", R.font.font_jetbrains_mono),
        FontSpec("caveat", "Hand", R.font.font_caveat),
        FontSpec("fredoka", "Pop", R.font.font_fredoka),
        FontSpec("syne", "Bold", R.font.font_syne),
    )

    private val typefaceCache = ConcurrentHashMap<String, Typeface>()
    private val imageCache = ConcurrentHashMap<String, Bitmap>()
    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
        }
    }

    fun typefaceFor(fontId: String): Typeface {
        typefaceCache[fontId]?.let { return it }
        val spec = FONTS.firstOrNull { it.id == fontId }
        val ctx = appContext
        val tf = if (spec?.resId != null && ctx != null) {
            runCatching { ResourcesCompat.getFont(ctx, spec.resId) }.getOrNull()
        } else {
            null
        } ?: Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        typefaceCache[fontId] = tf
        return tf
    }

    fun composeFontFamily(fontId: String): FontFamily {
        val spec = FONTS.firstOrNull { it.id == fontId }
        return if (spec?.resId != null) FontFamily(Font(spec.resId)) else FontFamily.SansSerif
    }

    fun loadImageBitmap(path: String?): Bitmap? {
        if (path.isNullOrBlank()) return null
        imageCache[path]?.let { if (!it.isRecycled) return it }
        val file = File(path)
        if (!file.exists()) return null
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, opts)
        val maxDim = max(opts.outWidth, opts.outHeight)
        var sample = 1
        while (maxDim / sample > 768) sample *= 2
        val bmp = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        imageCache[path] = bmp
        return bmp
    }

    data class Box(val size: Float, val lines: List<String>, val w: Float, val h: Float)

    private fun textPaint(size: Float, fontId: String = "sans", align: String = "center"): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            typeface = typefaceFor(fontId)
            textAlign = when (align) {
                "left" -> Paint.Align.LEFT
                "right" -> Paint.Align.RIGHT
                else -> Paint.Align.CENTER
            }
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }

    fun visibleAt(overlays: List<ClipOverlay>, time: Double): List<ClipOverlay> =
        overlays.filter { time >= it.start && time < it.end }

    fun measure(overlay: ClipOverlay, width: Float, sizeOverride: Float? = null): Box {
        val size = (sizeOverride ?: overlay.size) * width
        if (overlay.kind == OverlayKind.Image) {
            val bmp = loadImageBitmap(overlay.imagePath)
            val aspect = if (bmp != null && bmp.height > 0) bmp.width.toFloat() / bmp.height.toFloat() else 1f
            val h = size * 1.4f
            val w = h * aspect
            return Box(size = size, lines = emptyList(), w = w, h = h)
        }
        val lines = overlay.text.split("\n")
        val paint = textPaint(size, if (overlay.kind == OverlayKind.Text) overlay.font else "sans", overlay.align)
        val textWidth = lines.maxOfOrNull { paint.measureText(it) } ?: 0f
        val hasPad = overlay.kind == OverlayKind.Text && (overlay.style == "box" || overlay.style == "frosted" || overlay.style == "highlighter")
        val pad = if (hasPad) size * 0.35f else 0f
        return Box(
            size = size,
            lines = lines,
            w = max(size * 0.6f, textWidth + pad * 2f),
            h = lines.size * size * LINE_HEIGHT + pad * 2f * 0.6f,
        )
    }

    fun drawOverlays(canvas: Canvas, overlays: List<ClipOverlay>, time: Double, width: Float, height: Float) {
        for (overlay in visibleAt(overlays, time)) {
            drawSingle(canvas, overlay, width, height, time)
        }
    }

    /**
     * Draws a single overlay into [canvas] applying its [ClipOverlay.blend] mode against
     * the pixels already drawn on [canvas] (used for live paused/editing preview).
     */
    fun drawSingleBlended(canvas: Canvas, overlay: ClipOverlay, width: Float, height: Float, time: Double? = null) {
        if (overlay.blend == "normal") {
            drawSingle(canvas, overlay, width, height, time)
            return
        }
        val layerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                blendMode = when (overlay.blend) {
                    "difference" -> AndroidBlendMode.DIFFERENCE
                    "exclusion" -> AndroidBlendMode.EXCLUSION
                    "overlay" -> AndroidBlendMode.OVERLAY
                    "screen" -> AndroidBlendMode.SCREEN
                    "multiply" -> AndroidBlendMode.MULTIPLY
                    else -> AndroidBlendMode.SRC_OVER
                }
            } else {
                xfermode = when (overlay.blend) {
                    "overlay" -> PorterDuffXfermode(PorterDuff.Mode.OVERLAY)
                    "screen" -> PorterDuffXfermode(PorterDuff.Mode.SCREEN)
                    "multiply" -> PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
                    else -> null
                }
            }
        }
        val save = canvas.saveLayer(0f, 0f, width, height, layerPaint)
        drawSingle(canvas, overlay, width, height, time)
        canvas.restoreToCount(save)
    }

    /** Draws a single overlay at [time] (or static at its base transform when [time] is null). */
    fun drawSingle(canvas: Canvas, overlay: ClipOverlay, width: Float, height: Float, time: Double? = null) {
        val tf = if (time != null) overlay.transformAt(time) else OverlayTransform(overlay.x, overlay.y, overlay.size, overlay.rotation)
        val box = measure(overlay, width, sizeOverride = tf.size)

        // Compute animation modifiers
        var animScale = 1f
        var animAlpha = overlay.opacity.coerceIn(0.05f, 1f)
        var animOffsetY = 0f
        var visibleChars = Int.MAX_VALUE

        if (time != null && overlay.animation != "none") {
            val elapsed = (time - overlay.start).coerceAtLeast(0.0)
            val remaining = (overlay.end - time).coerceAtLeast(0.0)
            val pIn = (elapsed / ANIM_IN_SECONDS).coerceIn(0.0, 1.0).toFloat()
            val pOut = (remaining / ANIM_OUT_SECONDS).coerceIn(0.0, 1.0).toFloat()
            when (overlay.animation) {
                "pop" -> {
                    // Spring overshoot ease-out
                    val t = pIn - 1f
                    val c1 = 1.70158f
                    val c3 = c1 + 1f
                    animScale = (1f + c3 * t * t * t + c1 * t * t).coerceAtLeast(0.01f)
                    if (pOut < 1f) animAlpha *= pOut
                }
                "fade" -> {
                    animAlpha *= min(pIn, pOut)
                }
                "slide_up" -> {
                    val ease = 1f - (1f - pIn).pow(3)
                    animOffsetY = (1f - ease) * box.size * 1.4f
                    animAlpha *= min(pIn, pOut)
                }
                "typewriter" -> {
                    val totalChars = overlay.text.length.coerceAtLeast(1)
                    val revealDur = min(1.0, max(0.35, (overlay.end - overlay.start) * 0.55))
                    val frac = (elapsed / revealDur).coerceIn(0.0, 1.0)
                    visibleChars = max(1, (totalChars * frac).roundToInt())
                }
            }
        }

        val alphaInt = (animAlpha * 255f).roundToInt().coerceIn(0, 255)
        if (alphaInt == 0) return

        canvas.save()
        canvas.translate(tf.x * width, tf.y * height + animOffsetY)
        canvas.rotate(Math.toDegrees(tf.rotation.toDouble()).toFloat())
        if (animScale != 1f) canvas.scale(animScale, animScale)

        if (overlay.kind == OverlayKind.Image) {
            val bmp = loadImageBitmap(overlay.imagePath)
            if (bmp != null) {
                val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { alpha = alphaInt }
                val dst = RectF(-box.w / 2f, -box.h / 2f, box.w / 2f, box.h / 2f)
                canvas.drawBitmap(bmp, null, dst, imgPaint)
            }
            canvas.restore()
            return
        }

        val fontId = if (overlay.kind == OverlayKind.Text) overlay.font else "sans"
        val align = if (overlay.kind == OverlayKind.Text) overlay.align else "center"
        val paint = textPaint(box.size, fontId, align)
        val fm = paint.fontMetrics
        val baselineOffset = -(fm.ascent + fm.descent) / 2f

        val pad = if (overlay.kind == OverlayKind.Text && (overlay.style == "box" || overlay.style == "frosted" || overlay.style == "highlighter")) {
            box.size * 0.35f
        } else 0f

        val textOriginX = when (align) {
            "left" -> -box.w / 2f + pad
            "right" -> box.w / 2f - pad
            else -> 0f
        }

        // Full-block background for "box" or "frosted"
        if (overlay.kind == OverlayKind.Text && (overlay.style == "box" || overlay.style == "frosted")) {
            val baseBg = parseColorSafe(overlay.background, Color.BLACK)
            val bgAlpha = if (overlay.style == "frosted") (alphaInt * 0.56f).roundToInt() else alphaInt
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = applyAlpha(baseBg, bgAlpha)
            }
            val r = box.size * 0.28f
            val rect = RectF(-box.w / 2f, -box.h / 2f, box.w / 2f, box.h / 2f)
            canvas.drawRoundRect(rect, r, r, bgPaint)
            if (overlay.style == "frosted") {
                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = max(1.5f, box.size * 0.04f)
                    color = applyAlpha(Color.WHITE, (alphaInt * 0.28f).roundToInt())
                }
                canvas.drawRoundRect(rect, r, r, borderPaint)
            }
        }

        // Prepare lines (trimmed if typewriter animation is active)
        val drawnLines = if (visibleChars < Int.MAX_VALUE) {
            var left = visibleChars
            box.lines.map { line ->
                val take = min(line.length, left)
                left = (left - line.length - 1).coerceAtLeast(0)
                line.substring(0, take)
            }
        } else {
            box.lines
        }

        drawnLines.forEachIndexed { i, line ->
            if (line.isEmpty()) return@forEachIndexed
            val centerY = (i - (box.lines.size - 1) / 2f) * box.size * LINE_HEIGHT
            val y = centerY + baselineOffset

            if (overlay.kind == OverlayKind.Sticker) {
                paint.style = Paint.Style.FILL
                paint.alpha = alphaInt
                paint.clearShadowLayer()
                canvas.drawText(line, 0f, y, paint)
            } else {
                // Per-line pill background for "highlighter"
                if (overlay.style == "highlighter") {
                    val lineW = paint.measureText(line)
                    val hPad = box.size * 0.26f
                    val vPad = box.size * 0.12f
                    val leftX = when (align) {
                        "left" -> textOriginX - hPad
                        "right" -> textOriginX - lineW - hPad
                        else -> -lineW / 2f - hPad
                    }
                    val rightX = leftX + lineW + hPad * 2f
                    val topY = centerY - box.size * 0.56f - vPad
                    val botY = centerY + box.size * 0.56f + vPad
                    val hlPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.FILL
                        color = applyAlpha(parseColorSafe(overlay.background, Color.BLACK), alphaInt)
                    }
                    canvas.drawRoundRect(RectF(leftX, topY, rightX, botY), box.size * 0.22f, box.size * 0.22f, hlPaint)
                }

                val fgColor = parseColorSafe(overlay.color, Color.WHITE)
                val bgColor = parseColorSafe(overlay.background, Color.BLACK)

                when (overlay.style) {
                    "outline" -> {
                        paint.style = Paint.Style.STROKE
                        paint.strokeWidth = box.size * 0.16f
                        paint.color = applyAlpha(bgColor, alphaInt)
                        paint.clearShadowLayer()
                        canvas.drawText(line, textOriginX, y, paint)
                        paint.style = Paint.Style.FILL
                        paint.color = applyAlpha(fgColor, alphaInt)
                        canvas.drawText(line, textOriginX, y, paint)
                    }
                    "neon" -> {
                        val glowColor = if (fgColor == Color.WHITE) parseColorSafe("#fe2c55", Color.MAGENTA) else fgColor
                        paint.style = Paint.Style.FILL
                        paint.color = applyAlpha(glowColor, alphaInt)
                        paint.setShadowLayer(max(4f, box.size * 0.42f), 0f, 0f, applyAlpha(glowColor, alphaInt))
                        canvas.drawText(line, textOriginX, y, paint)
                        // Second tighter bloom pass
                        paint.setShadowLayer(max(2f, box.size * 0.18f), 0f, 0f, applyAlpha(glowColor, alphaInt))
                        canvas.drawText(line, textOriginX, y, paint)
                        // Bright white-tinted inner core
                        paint.clearShadowLayer()
                        paint.color = applyAlpha(blendTowardWhite(fgColor, 0.72f), alphaInt)
                        canvas.drawText(line, textOriginX, y, paint)
                    }
                    "plain" -> {
                        paint.style = Paint.Style.FILL
                        paint.setShadowLayer(max(1f, box.size * 0.18f), 0f, box.size * 0.04f, Color.argb((alphaInt * 0.45f).roundToInt(), 0, 0, 0))
                        paint.color = applyAlpha(fgColor, alphaInt)
                        canvas.drawText(line, textOriginX, y, paint)
                        paint.clearShadowLayer()
                    }
                    else -> {
                        paint.style = Paint.Style.FILL
                        paint.clearShadowLayer()
                        paint.color = applyAlpha(fgColor, alphaInt)
                        canvas.drawText(line, textOriginX, y, paint)
                    }
                }
            }
        }
        canvas.restore()
    }

    /** Topmost overlay under a point (canvas pixels), honouring rotation & keyframes; null when none. */
    fun overlayAt(overlays: List<ClipOverlay>, time: Double, width: Float, height: Float, px: Float, py: Float): ClipOverlay? {
        val slack = width * 0.03f
        for (overlay in visibleAt(overlays, time).asReversed()) {
            val tf = overlay.transformAt(time)
            val box = measure(overlay, width, sizeOverride = tf.size)
            val dx = px - tf.x * width
            val dy = py - tf.y * height
            val c = cos(-tf.rotation.toDouble()).toFloat()
            val s = sin(-tf.rotation.toDouble()).toFloat()
            val lx = dx * c - dy * s
            val ly = dx * s + dy * c
            if (abs(lx) <= box.w / 2f + slack && abs(ly) <= box.h / 2f + slack) return overlay
        }
        return null
    }

    fun parseColorSafe(hex: String, fallback: Int): Int =
        runCatching { Color.parseColor(hex) }.getOrDefault(fallback)

    private fun applyAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun blendTowardWhite(color: Int, amount: Float): Int {
        val r = (Color.red(color) + (255 - Color.red(color)) * amount).roundToInt().coerceIn(0, 255)
        val g = (Color.green(color) + (255 - Color.green(color)) * amount).roundToInt().coerceIn(0, 255)
        val b = (Color.blue(color) + (255 - Color.blue(color)) * amount).roundToInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }
}
