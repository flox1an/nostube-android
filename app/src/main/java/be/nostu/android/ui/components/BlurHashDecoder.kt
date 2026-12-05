package be.nostu.android.ui.components

import android.graphics.Bitmap
import android.graphics.Color
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.withSign

/**
 * Pure Kotlin BlurHash decoder with LRU memory cache & background decoding (`Dispatchers.Default`)
 * so scrolling fast through feeds NEVER blocks the main UI thread.
 */
object BlurHashDecoder {
    private val cache = LruCache<String, ImageBitmap>(180)
    private val CHARS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz#$%*+,-.:;=?@[]^_{|}~"
    private val CHAR_MAP = IntArray(128) { -1 }.apply {
        CHARS.forEachIndexed { idx, c -> this[c.code] = idx }
    }

    fun getCached(blurHash: String?): ImageBitmap? =
        blurHash?.let { cache.get(it) }

    suspend fun decodeCached(blurHash: String?): ImageBitmap? {
        if (blurHash == null || blurHash.length < 6) return null
        cache.get(blurHash)?.let { return it }
        return withContext(Dispatchers.Default) {
            decode(blurHash)?.asImageBitmap()?.also { cache.put(blurHash, it) }
        }
    }

    fun decode(blurHash: String?, width: Int = 32, height: Int = 18): Bitmap? {
        if (blurHash == null || blurHash.length < 6) return null
        val sizeFlag = decode83(blurHash, 0, 1)
        val numY = (sizeFlag / 9) + 1
        val numX = (sizeFlag % 9) + 1
        if (blurHash.length != 4 + 2 * numX * numY) return null

        val quantisedMaxValue = decode83(blurHash, 1, 2)
        val maxValue = (quantisedMaxValue + 1) / 166f

        val colors = Array(numX * numY) { i ->
            if (i == 0) {
                decodeDc(decode83(blurHash, 2, 6))
            } else {
                decodeAc(decode83(blurHash, 4 + i * 2, 6 + i * 2), maxValue)
            }
        }

        val pixels = IntArray(width * height)
        val cosinesX = FloatArray(width * numX) { idx ->
            val x = idx / numX
            val i = idx % numX
            cos(PI * x * i / width).toFloat()
        }
        val cosinesY = FloatArray(height * numY) { idx ->
            val y = idx / numY
            val j = idx % numY
            cos(PI * y * j / height).toFloat()
        }

        for (y in 0 until height) {
            for (x in 0 until width) {
                var r = 0f
                var g = 0f
                var b = 0f
                for (j in 0 until numY) {
                    val cy = cosinesY[y * numY + j]
                    for (i in 0 until numX) {
                        val basis = cosinesX[x * numX + i] * cy
                        val color = colors[j * numX + i]
                        r += color[0] * basis
                        g += color[1] * basis
                        b += color[2] * basis
                    }
                }
                pixels[y * width + x] = Color.rgb(linearToSrgb(r), linearToSrgb(g), linearToSrgb(b))
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun decode83(str: String, from: Int, to: Int): Int {
        var result = 0
        for (i in from until to) {
            val code = str[i].code
            val digit = if (code < 128) CHAR_MAP[code] else -1
            if (digit == -1) return 0
            result = result * 83 + digit
        }
        return result
    }

    private fun decodeDc(value: Int): FloatArray = floatArrayOf(
        srgbToLinear(value shr 16),
        srgbToLinear((value shr 8) and 255),
        srgbToLinear(value and 255)
    )

    private fun decodeAc(value: Int, maxValue: Float): FloatArray {
        val quantR = value / (19 * 19)
        val quantG = (value / 19) % 19
        val quantB = value % 19
        return floatArrayOf(
            signPow((quantR - 9f) / 9f, 2f) * maxValue,
            signPow((quantG - 9f) / 9f, 2f) * maxValue,
            signPow((quantB - 9f) / 9f, 2f) * maxValue
        )
    }

    private fun srgbToLinear(v: Int): Float {
        val f = v / 255f
        return if (f <= 0.04045f) f / 12.92f else ((f + 0.055f) / 1.055f).pow(2.4f)
    }

    private fun linearToSrgb(v: Float): Int {
        val clamped = v.coerceIn(0f, 1f)
        val srgb = if (clamped <= 0.0031308f) clamped * 12.92f else 1.055f * clamped.pow(1f / 2.4f) - 0.055f
        return (srgb * 255f + 0.5f).toInt().coerceIn(0, 255)
    }

    private fun signPow(value: Float, exp: Float): Float =
        kotlin.math.abs(value).pow(exp).withSign(value)
}
