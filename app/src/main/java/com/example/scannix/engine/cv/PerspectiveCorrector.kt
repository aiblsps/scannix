package com.example.scannix.engine.cv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import com.example.scannix.core.common.AppResult

/**
 * Pure-Android offline perspective transformation engine.
 *
 * Accepts 4 arbitrary normalized corner coordinates, automatically orders them
 * clockwise (TL, TR, BR, BL), rejects degenerate/self-intersecting quads,
 * computes natural portrait/landscape output dimensions, and warps the document
 * into a crisp rectangular Bitmap without modifying the source Bitmap.
 */
object PerspectiveCorrector {

    /**
     * Warps [source] using the 4 normalized corners in [quad].
     * Always preserves [source] intact (never recycles or mutates it).
     */
    fun warp(
        source: Bitmap,
        quad: DocumentQuad,
        maxOutputDimension: Int = 2400
    ): AppResult<Bitmap> {
        if (source.isRecycled || source.width < 16 || source.height < 16) {
            return AppResult.Error("Source image is invalid or too small for perspective correction.")
        }

        val ordered = try {
            DocumentQuad.fromUnordered(quad.corners.map { it.clamped() }, quad.confidence)
        } catch (e: Exception) {
            return AppResult.Error("Invalid corner coordinates: ${e.message}", e)
        }

        if (!ordered.isValid(
                minArea = 0.015f,
                maxArea = 1.0f,
                minEdge = 0.05f,
                minAngleDeg = 18f,
                maxAngleDeg = 162f
            )
        ) {
            return AppResult.Error(
                "Selected corners form a degenerate or self-intersecting shape. Adjust corners so they enclose a valid four-sided document."
            )
        }

        val (outW, outH) = ordered.estimateOutputDimensions(
            srcWidth = source.width,
            srcHeight = source.height,
            maxDimension = maxOutputDimension
        )

        val srcPts = ordered.toPixelPoints(source.width, source.height)
        val dstPts = floatArrayOf(
            0f, 0f,
            outW.toFloat(), 0f,
            outW.toFloat(), outH.toFloat(),
            0f, outH.toFloat()
        )

        val matrix = Matrix()
        val polyOk = matrix.setPolyToPoly(srcPts, 0, dstPts, 0, 4)

        return try {
            val output = if (polyOk) {
                Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888).also { bmp ->
                    val canvas = Canvas(bmp)
                    canvas.drawColor(Color.WHITE)
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                    canvas.drawBitmap(source, matrix, paint)
                }
            } else {
                // Exact pure-Kotlin projective homography + bilinear resampling fallback
                warpWithHomography(source, srcPts, outW, outH)
                    ?: return AppResult.Error("Could not compute a valid perspective transform for these corners.")
            }
            AppResult.Success(output)
        } catch (oom: OutOfMemoryError) {
            AppResult.Error("Not enough memory to apply perspective transform at this resolution.", oom)
        } catch (e: Exception) {
            AppResult.Error("Perspective transformation failed: ${e.message ?: "unknown error"}", e)
        }
    }

    /**
     * Solves the 3x3 projective homography mapping destination rectangle -> source quadrilateral
     * using Gaussian elimination with partial pivoting, then resamples with bilinear filtering.
     */
    private fun warpWithHomography(
        source: Bitmap,
        srcQuad: FloatArray,
        outW: Int,
        outH: Int
    ): Bitmap? {
        val dstQuad = floatArrayOf(
            0f, 0f,
            (outW - 1).coerceAtLeast(1).toFloat(), 0f,
            (outW - 1).coerceAtLeast(1).toFloat(), (outH - 1).coerceAtLeast(1).toFloat(),
            0f, (outH - 1).coerceAtLeast(1).toFloat()
        )
        val h = solveHomography(dstQuad, srcQuad) ?: return null

        val sw = source.width
        val sh = source.height
        val srcPixels = IntArray(sw * sh)
        source.getPixels(srcPixels, 0, sw, 0, 0, sw, sh)
        val dstPixels = IntArray(outW * outH)

        val h0 = h[0]; val h1 = h[1]; val h2 = h[2]
        val h3 = h[3]; val h4 = h[4]; val h5 = h[5]
        val h6 = h[6]; val h7 = h[7]

        for (y in 0 until outH) {
            val rowOff = y * outW
            val yd = y.toDouble()
            for (x in 0 until outW) {
                val xd = x.toDouble()
                val denom = h6 * xd + h7 * yd + 1.0
                if (kotlin.math.abs(denom) < 1e-8) {
                    dstPixels[rowOff + x] = Color.WHITE
                    continue
                }
                val sx = ((h0 * xd + h1 * yd + h2) / denom).toFloat()
                val sy = ((h3 * xd + h4 * yd + h5) / denom).toFloat()

                val x0 = sx.toInt().coerceIn(0, sw - 1)
                val y0 = sy.toInt().coerceIn(0, sh - 1)
                val x1 = (x0 + 1).coerceAtMost(sw - 1)
                val y1 = (y0 + 1).coerceAtMost(sh - 1)
                val fx = (sx - x0).coerceIn(0f, 1f)
                val fy = (sy - y0).coerceIn(0f, 1f)

                val p00 = srcPixels[y0 * sw + x0]
                val p10 = srcPixels[y0 * sw + x1]
                val p01 = srcPixels[y1 * sw + x0]
                val p11 = srcPixels[y1 * sw + x1]

                val w00 = (1f - fx) * (1f - fy)
                val w10 = fx * (1f - fy)
                val w01 = (1f - fx) * fy
                val w11 = fx * fy

                val r = (Color.red(p00) * w00 + Color.red(p10) * w10 + Color.red(p01) * w01 + Color.red(p11) * w11).toInt().coerceIn(0, 255)
                val g = (Color.green(p00) * w00 + Color.green(p10) * w10 + Color.green(p01) * w01 + Color.green(p11) * w11).toInt().coerceIn(0, 255)
                val b = (Color.blue(p00) * w00 + Color.blue(p10) * w10 + Color.blue(p01) * w01 + Color.blue(p11) * w11).toInt().coerceIn(0, 255)
                dstPixels[rowOff + x] = Color.argb(255, r, g, b)
            }
        }
        return Bitmap.createBitmap(dstPixels, outW, outH, Bitmap.Config.ARGB_8888)
    }

    /**
     * Solves 8×8 linear system A * h = b for projective homography coefficients
     * [h0, h1, h2, h3, h4, h5, h6, h7] with h8 = 1.
     */
    private fun solveHomography(fromPts: FloatArray, toPts: FloatArray): DoubleArray? {
        val a = Array(8) { DoubleArray(9) }
        for (i in 0 until 4) {
            val x = fromPts[i * 2].toDouble()
            val y = fromPts[i * 2 + 1].toDouble()
            val u = toPts[i * 2].toDouble()
            val v = toPts[i * 2 + 1].toDouble()
            val r1 = i * 2
            a[r1][0] = x; a[r1][1] = y; a[r1][2] = 1.0
            a[r1][6] = -u * x; a[r1][7] = -u * y; a[r1][8] = u
            val r2 = r1 + 1
            a[r2][3] = x; a[r2][4] = y; a[r2][5] = 1.0
            a[r2][6] = -v * x; a[r2][7] = -v * y; a[r2][8] = v
        }
        for (col in 0 until 8) {
            var pivotRow = col
            var maxAbs = kotlin.math.abs(a[col][col])
            for (r in col + 1 until 8) {
                val cand = kotlin.math.abs(a[r][col])
                if (cand > maxAbs) {
                    maxAbs = cand
                    pivotRow = r
                }
            }
            if (maxAbs < 1e-10) return null
            if (pivotRow != col) {
                val tmp = a[col]; a[col] = a[pivotRow]; a[pivotRow] = tmp
            }
            val pivot = a[col][col]
            for (c in col..8) a[col][c] /= pivot
            for (r in 0 until 8) {
                if (r == col) continue
                val factor = a[r][col]
                for (c in col..8) a[r][c] -= factor * a[col][c]
            }
        }
        return DoubleArray(8) { a[it][8] }
    }
}
