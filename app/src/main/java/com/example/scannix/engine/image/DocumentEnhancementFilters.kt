package com.example.scannix.engine.image

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure-Kotlin offline document image enhancement filters.
 *
 * Designed specifically for scanned paper documents without external native dependencies:
 * - Fast edge-preserving noise reduction (bilateral-lite 3×3)
 * - Integral-image illumination normalization (shadow reduction)
 * - Paper background whitening (preserves dark text ink strokes)
 * - Bradley-Roth integral-image local adaptive thresholding (handles uneven lighting)
 */
object DocumentEnhancementFilters {

    /**
     * Fast edge-preserving 3×3 denoise: averages only neighbors whose luminance is close
     * to the center pixel, cleaning ISO grain/speckle while keeping text strokes razor sharp.
     */
    fun applyEdgePreservingDenoise(source: Bitmap, strength: Float): Bitmap {
        val s = strength.coerceIn(0f, 1f)
        if (s <= 0.02f || source.width < 3 || source.height < 3) return source
        val w = source.width
        val h = source.height
        val src = IntArray(w * h)
        val dst = IntArray(w * h)
        source.getPixels(src, 0, w, 0, 0, w, h)
        System.arraycopy(src, 0, dst, 0, src.size)

        val luma = IntArray(w * h) { i -> luminance(src[i]) }
        val maxDiff = (12 + (s * 34f)).roundToInt() // similarity tolerance
        val blend = (s * 0.65f).coerceIn(0f, 0.7f)

        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val idx = row + x
                val c = src[idx]
                val cL = luma[idx]
                var sumR = Color.red(c)
                var sumG = Color.green(c)
                var sumB = Color.blue(c)
                var count = 1

                for (dy in -1..1) {
                    val nRow = (y + dy) * w
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nIdx = nRow + (x + dx)
                        if (abs(luma[nIdx] - cL) <= maxDiff) {
                            val np = src[nIdx]
                            sumR += Color.red(np)
                            sumG += Color.green(np)
                            sumB += Color.blue(np)
                            count++
                        }
                    }
                }
                if (count > 1) {
                    val avgR = sumR / count
                    val avgG = sumG / count
                    val avgB = sumB / count
                    val outR = (Color.red(c) + (avgR - Color.red(c)) * blend).roundToInt().coerceIn(0, 255)
                    val outG = (Color.green(c) + (avgG - Color.green(c)) * blend).roundToInt().coerceIn(0, 255)
                    val outB = (Color.blue(c) + (avgB - Color.blue(c)) * blend).roundToInt().coerceIn(0, 255)
                    dst[idx] = Color.argb(255, outR, outG, outB)
                }
            }
        }
        return Bitmap.createBitmap(dst, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Integral-image shadow reduction: estimates the slow local illumination field across
     * the page and normalizes each pixel against it so cast shadows from hands/phones lift
     * smoothly while ink remains dark.
     */
    fun applyShadowReduction(source: Bitmap, strength: Float): Bitmap {
        val s = strength.coerceIn(0f, 1f)
        if (s <= 0.02f || source.width < 12 || source.height < 12) return source
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val luma = IntArray(w * h) { luminance(pixels[it]) }
        val integral = buildIntegralImage(luma, w, h)

        // Large window (~1/6 of min dimension) approximates background illumination envelope
        val radius = (min(w, h) / 6).coerceIn(10, 120)
        // Compute a bright percentile reference so we lift shadows instead of darkening bright areas
        val targetBg = estimateHighPercentileLuma(luma, 0.88f).coerceIn(170, 248)

        for (y in 0 until h) {
            val y1 = max(0, y - radius)
            val y2 = min(h - 1, y + radius)
            val row = y * w
            for (x in 0 until w) {
                val x1 = max(0, x - radius)
                val x2 = min(w - 1, x + radius)
                val localMean = rectMean(integral, w, x1, y1, x2, y2).coerceAtLeast(32f)
                val gainRaw = (targetBg / localMean).coerceIn(0.85f, 2.35f)
                val gain = 1f + (gainRaw - 1f) * s

                val idx = row + x
                val p = pixels[idx]
                val r = (Color.red(p) * gain).roundToInt().coerceIn(0, 255)
                val g = (Color.green(p) * gain).roundToInt().coerceIn(0, 255)
                val b = (Color.blue(p) * gain).roundToInt().coerceIn(0, 255)
                pixels[idx] = Color.argb(255, r, g, b)
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Background whitening: lifts off-white / gray paper backgrounds cleanly toward pure white
     * using a soft S-curve roll-off anchored below the estimated paper white-point.
     */
    fun applyBackgroundWhitening(source: Bitmap, strength: Float): Bitmap {
        val s = strength.coerceIn(0f, 1f)
        if (s <= 0.02f || source.width < 4 || source.height < 4) return source
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val luma = IntArray(w * h) { luminance(pixels[it]) }
        val paperPoint = estimateHighPercentileLuma(luma, 0.86f).coerceIn(145, 245).toFloat()
        // Pixels brighter than whiteStart are gently pulled toward 255
        val whiteStart = (paperPoint * (0.86f - 0.14f * s)).coerceIn(95f, paperPoint - 12f)
        val range = (paperPoint - whiteStart).coerceAtLeast(10f)

        for (i in pixels.indices) {
            val p = pixels[i]
            val l = luma[i].toFloat()
            if (l > whiteStart) {
                val t = ((l - whiteStart) / range).coerceIn(0f, 1f)
                val pull = t * t * s // quadratic ease-in preserves dark/mid ink tones
                val r = (Color.red(p) + (255 - Color.red(p)) * pull).roundToInt().coerceIn(0, 255)
                val g = (Color.green(p) + (255 - Color.green(p)) * pull).roundToInt().coerceIn(0, 255)
                val b = (Color.blue(p) + (255 - Color.blue(p)) * pull).roundToInt().coerceIn(0, 255)
                pixels[i] = Color.argb(255, r, g, b)
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Bradley-Roth integral-image local adaptive thresholding.
     * Handles strong shadows and uneven lighting across scanned text pages.
     */
    fun applyAdaptiveBlackAndWhiteThreshold(source: Bitmap, sensitivity: Float = 0.14f): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val luma = IntArray(w * h) { luminance(pixels[it]) }
        val integral = buildIntegralImage(luma, w, h)

        val radius = (min(w, h) / 18).coerceIn(8, 48)
        val t = sensitivity.coerceIn(0.05f, 0.30f)
        val factor = 1f - t
        val inkColor = Color.rgb(16, 20, 18)

        for (y in 0 until h) {
            val y1 = max(0, y - radius)
            val y2 = min(h - 1, y + radius)
            val row = y * w
            for (x in 0 until w) {
                val x1 = max(0, x - radius)
                val x2 = min(w - 1, x + radius)
                val localMean = rectMean(integral, w, x1, y1, x2, y2)
                val idx = row + x
                val isForegroundDark = luma[idx] < localMean * factor
                pixels[idx] = if (isForegroundDark) inkColor else Color.WHITE
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun luminance(color: Int): Int =
        ((Color.red(color) * 299) + (Color.green(color) * 587) + (Color.blue(color) * 114)) / 1000

    private fun buildIntegralImage(luma: IntArray, w: Int, h: Int): LongArray {
        val stride = w + 1
        val integral = LongArray((w + 1) * (h + 1))
        for (y in 1..h) {
            var rowSum = 0L
            val srcOffset = (y - 1) * w
            val dstOffset = y * stride
            val prevOffset = (y - 1) * stride
            for (x in 1..w) {
                rowSum += luma[srcOffset + (x - 1)]
                integral[dstOffset + x] = integral[prevOffset + x] + rowSum
            }
        }
        return integral
    }

    private fun rectMean(integral: LongArray, w: Int, x1: Int, y1: Int, x2: Int, y2: Int): Float {
        val stride = w + 1
        val area = ((x2 - x1 + 1) * (y2 - y1 + 1)).coerceAtLeast(1)
        val sum = integral[(y2 + 1) * stride + (x2 + 1)] -
            integral[y1 * stride + (x2 + 1)] -
            integral[(y2 + 1) * stride + x1] +
            integral[y1 * stride + x1]
        return sum.toFloat() / area.toFloat()
    }

    private fun estimateHighPercentileLuma(luma: IntArray, percentile: Float): Int {
        val hist = IntArray(256)
        for (v in luma) hist[v.coerceIn(0, 255)]++
        val target = (luma.size * percentile.coerceIn(0.5f, 0.99f)).roundToInt()
        var acc = 0
        for (i in 0..255) {
            acc += hist[i]
            if (acc >= target) return i
        }
        return 220
    }
}
