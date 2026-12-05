package be.nostu.android.clip

/**
 * Colour looks as one affine sRGB transform (3×3 matrix + offset) plus split toning, fade, grain, vignette,
 * RGB channel shift, and an optional S-curve. Port of mobile-video-pwa src/looks.js (12 looks + 4 templates).
 */
data class Look(
    val id: String,
    val m: FloatArray,
    val o: FloatArray,
    val vignette: Float = 0f,
    val shadow: FloatArray = floatArrayOf(0f, 0f, 0f),
    val high: FloatArray = floatArrayOf(0f, 0f, 0f),
    val fade: Float = 0f,
    val grain: Float = 0f,
    val curve: Float = 0f,
    val shift: Float = 0f,
)

data class StyleTemplate(
    val id: String,
    val look: String,
    val strength: Float,
    val motion: String,
    val motionStrength: Float,
)

private class Op(val m: FloatArray, val o: FloatArray = floatArrayOf(0f, 0f, 0f))

private val IDENTITY = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
private val LUMA = floatArrayOf(0.2126f, 0.7152f, 0.0722f)

private fun diag(r: Float, g: Float, b: Float) = floatArrayOf(r, 0f, 0f, 0f, g, 0f, 0f, 0f, b)

private fun matMul(a: FloatArray, b: FloatArray) = FloatArray(9) { i ->
    val r = i / 3
    val c = i % 3
    a[r * 3] * b[c] + a[r * 3 + 1] * b[3 + c] + a[r * 3 + 2] * b[6 + c]
}

private fun matVec(m: FloatArray, v: FloatArray) = FloatArray(3) { r -> m[r * 3] * v[0] + m[r * 3 + 1] * v[1] + m[r * 3 + 2] * v[2] }

private fun chain(vararg steps: Op): Op = steps.fold(Op(IDENTITY)) { acc, s ->
    val moved = matVec(s.m, acc.o)
    Op(matMul(s.m, acc.m), FloatArray(3) { moved[it] + s.o[it] })
}

private fun saturate(s: Float) = Op(FloatArray(9) { i -> (1 - s) * LUMA[i % 3] + (if (i % 4 == 0) s else 0f) })
private fun contrast(c: Float) = Op(diag(c, c, c), FloatArray(3) { 0.5f * (1 - c) })
private fun brightness(b: Float) = Op(diag(b, b, b))
private fun tint(r: Float, g: Float, b: Float) = Op(diag(r, g, b))
private fun lift(v: Float) = Op(IDENTITY, floatArrayOf(v, v, v))
private fun sepia(k: Float): Op {
    val s = floatArrayOf(0.393f, 0.769f, 0.189f, 0.349f, 0.686f, 0.168f, 0.272f, 0.534f, 0.131f)
    return Op(FloatArray(9) { k * s[it] + (1 - k) * IDENTITY[it] })
}
private fun duotone(shadow: FloatArray, high: FloatArray): Op = Op(
    FloatArray(9) { i ->
        val channel = i / 3
        val l = LUMA[i % 3]
        (high[channel] - shadow[channel]) * l
    },
    shadow.copyOf(),
)

private fun look(
    id: String, op: Op, vignette: Float = 0f, shadow: FloatArray = floatArrayOf(0f, 0f, 0f), high: FloatArray = floatArrayOf(0f, 0f, 0f),
    fade: Float = 0f, grain: Float = 0f, curve: Float = 0f, shift: Float = 0f,
) = Look(id, op.m, op.o, vignette, shadow, high, fade, grain, curve, shift)

val LOOKS: List<Look> = listOf(
    look("normal", chain()),
    look("vivid", chain(saturate(1.4f), contrast(1.08f))),
    look("dusk", chain(contrast(1.08f), saturate(1.1f)), shadow = floatArrayOf(0.08f, -0.03f, 0.15f), high = floatArrayOf(0.09f, 0.06f, -0.11f)),
    look("warm", chain(tint(1.08f, 1f, 0.86f), saturate(1.12f), brightness(1.03f))),
    look("cool", chain(tint(0.9f, 0.99f, 1.12f), saturate(0.94f), contrast(1.04f))),
    look("pastel", chain(saturate(0.78f), contrast(0.9f), lift(0.05f), tint(1.04f, 0.99f, 1.03f))),
    look("film", chain(saturate(0.85f), contrast(1.12f), tint(1.03f, 1f, 0.94f), lift(0.03f)), vignette = 0.35f, grain = 0.035f),
    look("retro", chain(sepia(0.55f), contrast(1.06f), lift(0.02f)), vignette = 0.45f),
    look("mono", chain(saturate(0f), contrast(1.12f)), grain = 0.075f),
    look("noir", chain(saturate(0f), brightness(0.94f)), curve = 6f, vignette = 0.55f, fade = 0.08f),
    look("split", chain(saturate(1.15f), contrast(1.05f)), shift = 0.012f),
    look("duotone", chain(contrast(1.1f), duotone(floatArrayOf(0.02f, 0.03f, 0.16f), floatArrayOf(0.85f, 0.07f, 0.16f)))),
)

val TEMPLATES: List<StyleTemplate> = listOf(
    StyleTemplate("clean", look = "warm", strength = 0.5f, motion = "none", motionStrength = 1f),
    StyleTemplate("flash", look = "vivid", strength = 0.9f, motion = "flash", motionStrength = 0.7f),
    StyleTemplate("whip", look = "dusk", strength = 0.8f, motion = "whip", motionStrength = 0.8f),
    StyleTemplate("shake", look = "split", strength = 0.7f, motion = "shake", motionStrength = 0.5f),
)

fun lookById(id: String): Look = LOOKS.firstOrNull { it.id == id } ?: LOOKS[0]
fun motionIndex(id: String): Int = MOTIONS.indexOf(id).coerceAtLeast(0)
fun transitionIndex(id: String): Int = TRANSITIONS.indexOf(id).coerceAtLeast(0)
