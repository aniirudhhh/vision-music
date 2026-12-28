package com.visionmusic.app.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

data class ArtworkColorPair(
    val primary: Color,
    val secondary: Color,
)

/**
 * Lightweight, zero-dependency artwork color extractor powered by Coil 3.
 * Samples a tiny 24×24 bitmap on IO, weights toward saturated pixels so the
 * top-left Home glow feels rich & harmonious rather than muddy gray.
 */
object ArtworkColorExtractor {
    private val cache = LruCache<String, ArtworkColorPair>(48)
    private val blurCache = LruCache<String, ImageBitmap>(16)

    val Default = ArtworkColorPair(
        primary = Color(0xFF4F46E5),
        secondary = Color(0xFF0EA5E9),
    )

    /** Synchronously returns a pre-blurred backdrop if already cached (frame-1 zero-flash reopen). */
    fun peekBlurredBackdrop(url: String?): ImageBitmap? {
        val clean = url?.trim().orEmpty()
        if (clean.isBlank()) return null
        return blurCache.get(clean)
    }

    /**
     * Loads and pre-blurs a compact 96×96 artwork bitmap once on IO/Default so fullscreen
     * players can render silky 120 FPS ambient backdrops with zero per-frame GPU RenderEffect blur.
     */
    suspend fun loadBlurredBackdrop(context: Context, url: String?): ImageBitmap? {
        val clean = url?.trim().orEmpty()
        if (clean.isBlank()) return null
        blurCache.get(clean)?.let { return it }

        return withContext(Dispatchers.IO) {
            runCatching {
                val request = ImageRequest.Builder(context.applicationContext)
                    .data(clean)
                    .size(96, 96)
                    .allowHardware(false)
                    .build()
                val result = SingletonImageLoader.get(context.applicationContext).execute(request)
                val src = result.image?.toBitmap() ?: return@runCatching null
                val soft = fastBoxBlur(src, radius = 8, passes = 3).asImageBitmap()
                blurCache.put(clean, soft)
                soft
            }.getOrNull()
        }
    }

    private fun fastBoxBlur(source: Bitmap, radius: Int, passes: Int): Bitmap {
        val w = source.width
        val h = source.height
        val srcPixels = IntArray(w * h)
        source.getPixels(srcPixels, 0, w, 0, 0, w, h)
        var cur = srcPixels
        var tmp = IntArray(w * h)
        val span = radius * 2 + 1

        repeat(passes) {
            // Horizontal pass
            for (y in 0 until h) {
                val row = y * w
                var rSum = 0; var gSum = 0; var bSum = 0
                for (dx in -radius..radius) {
                    val c = cur[row + dx.coerceIn(0, w - 1)]
                    rSum += (c shr 16) and 0xFF
                    gSum += (c shr 8) and 0xFF
                    bSum += c and 0xFF
                }
                for (x in 0 until w) {
                    tmp[row + x] = (0xFF shl 24) or ((rSum / span) shl 16) or ((gSum / span) shl 8) or (bSum / span)
                    val outPx = cur[row + (x - radius).coerceIn(0, w - 1)]
                    val inPx = cur[row + (x + radius + 1).coerceIn(0, w - 1)]
                    rSum += ((inPx shr 16) and 0xFF) - ((outPx shr 16) and 0xFF)
                    gSum += ((inPx shr 8) and 0xFF) - ((outPx shr 8) and 0xFF)
                    bSum += (inPx and 0xFF) - (outPx and 0xFF)
                }
            }
            // Vertical pass
            for (x in 0 until w) {
                var rSum = 0; var gSum = 0; var bSum = 0
                for (dy in -radius..radius) {
                    val c = tmp[dy.coerceIn(0, h - 1) * w + x]
                    rSum += (c shr 16) and 0xFF
                    gSum += (c shr 8) and 0xFF
                    bSum += c and 0xFF
                }
                for (y in 0 until h) {
                    cur[y * w + x] = (0xFF shl 24) or ((rSum / span) shl 16) or ((gSum / span) shl 8) or (bSum / span)
                    val outPx = tmp[(y - radius).coerceIn(0, h - 1) * w + x]
                    val inPx = tmp[(y + radius + 1).coerceIn(0, h - 1) * w + x]
                    rSum += ((inPx shr 16) and 0xFF) - ((outPx shr 16) and 0xFF)
                    gSum += ((inPx shr 8) and 0xFF) - ((outPx shr 8) and 0xFF)
                    bSum += (inPx and 0xFF) - (outPx and 0xFF)
                }
            }
        }
        return Bitmap.createBitmap(cur, w, h, Bitmap.Config.ARGB_8888)
    }

    suspend fun extract(context: Context, url: String?): ArtworkColorPair {
        val clean = url?.trim().orEmpty()
        if (clean.isBlank()) return Default
        cache.get(clean)?.let { return it }

        return withContext(Dispatchers.IO) {
            runCatching {
                val request = ImageRequest.Builder(context.applicationContext)
                    .data(clean)
                    .size(24, 24)
                    .allowHardware(false)
                    .build()
                val result = SingletonImageLoader.get(context.applicationContext).execute(request)
                val bitmap = result.image?.toBitmap() ?: return@runCatching Default
                val pair = computeMix(bitmap)
                cache.put(clean, pair)
                pair
            }.getOrDefault(Default)
        }
    }

    private fun computeMix(bitmap: Bitmap): ArtworkColorPair {
        val w = bitmap.width
        val h = bitmap.height
        val hsv = FloatArray(3)

        var r1 = 0.0; var g1 = 0.0; var b1 = 0.0; var w1 = 0.0
        var r2 = 0.0; var g2 = 0.0; var b2 = 0.0; var w2 = 0.0

        for (y in 0 until h) {
            for (x in 0 until w) {
                val px = bitmap.getPixel(x, y)
                if (AndroidColor.alpha(px) < 180) continue
                AndroidColor.colorToHSV(px, hsv)
                val sat = hsv[1]
                val v = hsv[2]
                // Skip near-black and blown-out white pixels
                if (v < 0.12f || (sat < 0.08f && v > 0.88f)) continue
                val weight = 0.25 + sat * 2.2
                // Split into left/top-weighted primary mix and right/bottom secondary mix
                if (x < w / 2 || y < h / 2) {
                    r1 += AndroidColor.red(px) * weight
                    g1 += AndroidColor.green(px) * weight
                    b1 += AndroidColor.blue(px) * weight
                    w1 += weight
                } else {
                    r2 += AndroidColor.red(px) * weight
                    g2 += AndroidColor.green(px) * weight
                    b2 += AndroidColor.blue(px) * weight
                    w2 += weight
                }
            }
        }

        val c1 = if (w1 > 0.0) enrich(r1 / w1, g1 / w1, b1 / w1) else Default.primary
        val c2 = if (w2 > 0.0) enrich(r2 / w2, g2 / w2, b2 / w2) else c1
        return ArtworkColorPair(primary = c1, secondary = c2)
    }

    private fun enrich(r: Double, g: Double, b: Double): Color {
        val hsv = FloatArray(3)
        AndroidColor.RGBToHSV(r.toInt().coerceIn(0, 255), g.toInt().coerceIn(0, 255), b.toInt().coerceIn(0, 255), hsv)
        // Gently boost saturation for a moody rich wash, keep value balanced for crisp white text
        hsv[1] = max(hsv[1], 0.36f).coerceAtMost(0.78f)
        hsv[2] = hsv[2].coerceIn(0.42f, 0.72f)
        return Color(AndroidColor.HSVToColor(hsv))
    }
}
