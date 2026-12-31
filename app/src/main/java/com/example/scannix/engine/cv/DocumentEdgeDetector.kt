package com.example.scannix.engine.cv

import android.graphics.Bitmap
import android.graphics.Color
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure-Kotlin offline document boundary & 4-corner detector.
 *
 * Works identically on:
 * - CameraX `ImageAnalysis` Y-plane luminance buffers (zero Bitmap allocation)
 * - Static `Bitmap` images (for Perspective Crop auto-detection & tests)
 *
 * Strategy:
 * 1. Downscale to a compact grayscale buffer and apply a 3×3 box blur to suppress sensor noise.
 * 2. Early-reject uniform/low-contrast scenes (avoids false positives on walls/blank frames).
 * 3. Path A (Bright Paper Segmentation): Otsu thresholding -> morphological opening ->
 *    largest connected bright component -> boundary contour -> convex hull -> best 4-corner quad.
 * 4. Path B (Gradient Boundary Fallback): Sobel magnitude -> high-percentile threshold ->
 *    morphological closing -> largest connected edge component -> convex hull -> best 4-corner quad.
 * 5. Verify convexity, area bounds, edge lengths, interior angles, AND actual perpendicular
 *    contrast/edge gradient along all 4 sides. Returns `null` when no credible document is found.
 */
object DocumentEdgeDetector {

    private const val CAMERA_MAX_DIM = 180
    private const val BITMAP_MAX_DIM = 384
    private const val MIN_CONFIDENCE = 0.28f

    /**
     * Detects a document quadrilateral directly from a CameraX `ImageProxy` luminance plane.
     * Returned quad coordinates are normalized to the **display-oriented** frame
     * (after applying [rotationDegrees]).
     */
    fun detectFromLumaPlane(
        yBuffer: ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int,
        rotationDegrees: Int = 0,
        maxDim: Int = CAMERA_MAX_DIM
    ): DocumentQuad? {
        if (width < 32 || height < 32 || rowStride < width) return null
        val scale = (maxDim.toFloat() / max(width, height).toFloat()).coerceAtMost(1f)
        val sw = (width * scale).roundToInt().coerceAtLeast(24)
        val sh = (height * scale).roundToInt().coerceAtLeast(24)
        val gray = IntArray(sw * sh)
        val buf = yBuffer.duplicate()
        val limit = buf.limit()

        for (y in 0 until sh) {
            val srcY = (y * height) / sh
            val rowOffset = srcY * rowStride
            val outOffset = y * sw
            for (x in 0 until sw) {
                val srcX = (x * width) / sw
                val idx = rowOffset + srcX * pixelStride
                gray[outOffset + x] = if (idx in 0 until limit) buf.get(idx).toInt() and 0xFF else 0
            }
        }
        val rawQuad = detectFromGrayscale(gray, sw, sh) ?: return null
        return if (rotationDegrees % 360 != 0) rawQuad.rotatedClockwise(rotationDegrees) else rawQuad
    }

    /**
     * Detects a document quadrilateral from a static [Bitmap].
     * Returns `null` if no reliable document boundary exists.
     */
    fun detectFromBitmap(bitmap: Bitmap, maxDim: Int = BITMAP_MAX_DIM): DocumentQuad? {
        if (bitmap.width < 32 || bitmap.height < 32) return null
        val scale = (maxDim.toFloat() / max(bitmap.width, bitmap.height).toFloat()).coerceAtMost(1f)
        val sw = (bitmap.width * scale).roundToInt().coerceAtLeast(24)
        val sh = (bitmap.height * scale).roundToInt().coerceAtLeast(24)
        val scaled = if (sw != bitmap.width || sh != bitmap.height) {
            Bitmap.createScaledBitmap(bitmap, sw, sh, true)
        } else {
            bitmap
        }
        try {
            val pixels = IntArray(sw * sh)
            scaled.getPixels(pixels, 0, sw, 0, 0, sw, sh)
            val gray = IntArray(sw * sh) { i ->
                val p = pixels[i]
                ((Color.red(p) * 299) + (Color.green(p) * 587) + (Color.blue(p) * 114)) / 1000
            }
            return detectFromGrayscale(gray, sw, sh)
        } finally {
            if (scaled !== bitmap && !scaled.isRecycled) scaled.recycle()
        }
    }

    /**
     * Core pure-Kotlin grayscale pipeline (directly testable on JVM without Bitmap).
     */
    internal fun detectFromGrayscale(rawGray: IntArray, width: Int, height: Int): DocumentQuad? {
        if (width < 20 || height < 20 || rawGray.size != width * height) return null

        // 1. Box blur 3×3 to suppress noise & fine text strokes
        val blurred = boxBlur3x3(rawGray, width, height)

        // 2. Contrast sanity check (reject blank walls / lens-covered frames)
        val stats = computeStats(blurred)
        if (stats.range < 26 || stats.stdDev < 10.5f) return null

        // 3. Path A: Otsu bright-document region segmentation (+ relaxed threshold for shadowed paper corners)
        val otsu = computeOtsuThreshold(blurred)
        val regionQuadA = detectViaBrightRegion(blurred, width, height, otsu)
        val relaxedOtsu = (otsu * 0.85f).roundToInt().coerceIn(32, 235)
        val regionQuadB = if (relaxedOtsu < otsu - 6) {
            detectViaBrightRegion(blurred, width, height, relaxedOtsu)
        } else null

        // 4. Path B: Sobel gradient contour fallback
        val sobel = computeSobelMagnitude(blurred, width, height)
        val edgeQuad = detectViaEdgeMap(sobel, blurred, width, height)

        // 5. Pick best validated candidate exceeding minimum confidence threshold
        val best = listOfNotNull(regionQuadA, regionQuadB, edgeQuad).maxByOrNull { it.confidence } ?: return null
        return if (best.confidence >= MIN_CONFIDENCE) best else null
    }

    private fun detectViaBrightRegion(
        blurred: IntArray,
        w: Int,
        h: Int,
        otsuThreshold: Int
    ): DocumentQuad? {
        val total = w * h
        val mask = BooleanArray(total)
        var fgCount = 0
        for (i in 0 until total) {
            if (blurred[i] >= otsuThreshold) {
                mask[i] = true
                fgCount++
            }
        }
        val fgRatio = fgCount.toFloat() / total.toFloat()
        if (fgRatio < 0.06f || fgRatio > 0.90f) return null

        // Check that foreground is genuinely brighter than background (paper vs desk)
        var borderBright = 0
        var borderTotal = 0
        for (x in 0 until w) {
            if (mask[x]) borderBright++
            if (mask[(h - 1) * w + x]) borderBright++
            borderTotal += 2
        }
        for (y in 0 until h) {
            if (mask[y * w]) borderBright++
            if (mask[y * w + (w - 1)]) borderBright++
            borderTotal += 2
        }
        // If > 75% of the entire frame border is marked bright, likely background is white (skip Path A)
        if (borderBright.toFloat() / borderTotal.coerceAtLeast(1) > 0.75f) return null

        // Morphological opening (erode then dilate) to drop speckles and thin bridges
        val cleaned = dilate3x3(erode3x3(mask, w, h), w, h)
        val boundary = findLargestComponentBoundary(cleaned, w, h, minAreaPixels = (total * 0.06f).toInt())
        if (boundary.size < 16) return null

        return fitAndScoreQuad(boundary, blurred, w, h, isRegionSource = true)
    }

    private fun detectViaEdgeMap(
        sobel: IntArray,
        blurred: IntArray,
        w: Int,
        h: Int
    ): DocumentQuad? {
        val total = w * h
        // Threshold at strong edge magnitude (adaptive percentile-like cutoff)
        val hist = IntArray(256)
        for (v in sobel) hist[v.coerceIn(0, 255)]++
        val targetTop = (total * 0.09f).toInt().coerceAtLeast(20)
        var acc = 0
        var cutoff = 48
        for (i in 255 downTo 0) {
            acc += hist[i]
            if (acc >= targetTop) {
                cutoff = i
                break
            }
        }
        cutoff = cutoff.coerceIn(28, 180)

        val edges = BooleanArray(total) { sobel[it] >= cutoff }
        // First pass: light closing for clean edges
        val closedLight = erode3x3(dilate3x3(edges, w, h), w, h)
        val lightBoundary = findLargestComponentBoundary(closedLight, w, h, minAreaPixels = (total * 0.025f).toInt())
        val lightQuad = if (lightBoundary.size >= 16) fitAndScoreQuad(lightBoundary, blurred, w, h, isRegionSource = false) else null
        if (lightQuad != null && lightQuad.confidence >= MIN_CONFIDENCE) return lightQuad

        // Second pass: stronger closing to bridge small gaps on printed/shadowed document borders
        val closedStrong = erode3x3(erode3x3(dilate3x3(dilate3x3(edges, w, h), w, h), w, h), w, h)
        val strongBoundary = findLargestComponentBoundary(closedStrong, w, h, minAreaPixels = (total * 0.025f).toInt())
        if (strongBoundary.size < 16) return lightQuad
        return fitAndScoreQuad(strongBoundary, blurred, w, h, isRegionSource = false) ?: lightQuad
    }

    private fun fitAndScoreQuad(
        boundaryPixels: List<Point2D>,
        blurred: IntArray,
        w: Int,
        h: Int,
        isRegionSource: Boolean
    ): DocumentQuad? {
        val hull = convexHull(boundaryPixels)
        if (hull.size < 4) return null

        val quadPts = extractBestFourCorners(hull) ?: return null
        val quad = DocumentQuad.fromUnordered(quadPts, confidence = 0f).clamped()

        // Strict geometry validation to eliminate skinny strips, triangles, and full-frame false locks
        if (!quad.isValid(
                minArea = 0.07f,
                maxArea = 0.96f,
                minEdge = 0.14f,
                minAngleDeg = 42f,
                maxAngleDeg = 138f
            )
        ) return null

        // Measure actual boundary luminance contrast along all 4 sides
        val edgeScore = measureBoundaryContrastScore(quad, blurred, w, h)
        if (edgeScore < 0.16f) return null

        // Mild preference for quads filling a healthy middle proportion of the viewfinder
        val area = quad.area()
        val areaBonus = when {
            area in 0.16f..0.82f -> 0.12f
            area in 0.10f..0.90f -> 0.06f
            else -> 0f
        }
        // Check rectangularity (convex hull area vs quad area)
        val hullArea = polygonArea(hull).coerceAtLeast(1e-4f)
        val fitRatio = (area / hullArea).coerceIn(0f, 1f)
        if (fitRatio < 0.72f) return null

        // Penalize quads whose sides almost entirely hug the outer frame border (likely false frame lock)
        val borderHits = quad.corners.count { it.x < 0.02f || it.x > 0.98f || it.y < 0.02f || it.y > 0.98f }
        val borderPenalty = if (borderHits >= 4) 0.35f else if (borderHits == 3) 0.12f else 0f

        val rawConfidence = (edgeScore * 0.78f + fitRatio * 0.24f + areaBonus + (if (isRegionSource) 0.08f else 0f)) - borderPenalty
        val conf = rawConfidence.coerceIn(0f, 1f)
        return quad.copy(confidence = conf)
    }

    /**
     * Samples interior vs exterior luminance across the 4 edges of [quad].
     * A real paper sheet shows consistent contrast on all 4 sides; noise/clutter does not.
     */
    private fun measureBoundaryContrastScore(quad: DocumentQuad, gray: IntArray, w: Int, h: Int): Float {
        val pts = quad.corners
        val cx = pts.map { it.x }.average().toFloat()
        val cy = pts.map { it.y }.average().toFloat()
        val sideScores = FloatArray(4)

        for (s in 0 until 4) {
            val a = pts[s]
            val b = pts[(s + 1) % 4]
            val dx = b.x - a.x
            val dy = b.y - a.y
            val len = hypot(dx, dy).coerceAtLeast(1e-4f)
            // Unit normal pointing toward centroid (inside document)
            var nx = -dy / len
            var ny = dx / len
            val midX = (a.x + b.x) * 0.5f
            val midY = (a.y + b.y) * 0.5f
            if (nx * (cx - midX) + ny * (cy - midY) < 0f) {
                nx = -nx
                ny = -ny
            }
            val offset = 0.032f
            val samples = 14
            var strongHits = 0
            var totalDiff = 0f
            var validSamples = 0
            for (k in 1 until samples) {
                val t = k.toFloat() / samples.toFloat()
                val px = a.x + dx * t
                val py = a.y + dy * t
                val inX = ((px + nx * offset) * (w - 1)).roundToInt()
                val inY = ((py + ny * offset) * (h - 1)).roundToInt()
                val outX = ((px - nx * offset) * (w - 1)).roundToInt()
                val outY = ((py - ny * offset) * (h - 1)).roundToInt()
                if (inX in 0 until w && inY in 0 until h && outX in 0 until w && outY in 0 until h) {
                    val diff = abs(gray[inY * w + inX] - gray[outY * w + outX]).toFloat()
                    totalDiff += diff
                    if (diff >= 18f) strongHits++
                    validSamples++
                }
            }
            sideScores[s] = if (validSamples == 0) {
                0f
            } else {
                val avgNorm = (totalDiff / validSamples) / 90f
                val hitFrac = strongHits.toFloat() / validSamples
                (avgNorm * 0.55f + hitFrac * 0.45f).coerceIn(0f, 1f)
            }
        }

        // Require every side to have at least minimal support (reject 3-sided / open clutter)
        val minSide = sideScores.minOrNull() ?: 0f
        val avgSide = sideScores.average().toFloat()
        return if (minSide < 0.08f) minSide else avgSide * 0.7f + minSide * 0.3f
    }

    /**
     * Simplifies a convex hull polygon into the best 4 vertices maximizing enclosed area.
     */
    private fun extractBestFourCorners(hull: List<Point2D>): List<Point2D>? {
        if (hull.size < 4) return null
        if (hull.size == 4) return hull

        // Subsample hull to at most 18 well-spaced vertices for O(k^4) worst case (~3k ops, <0.2 ms)
        val reduced = if (hull.size > 18) simplifyHullByPerimeter(hull, 18) else hull
        val n = reduced.size
        if (n < 4) return null

        var bestArea = 0f
        var bestQuad: List<Point2D>? = null

        // If reduced <= 16, exact maximum-area inscribed quad is super fast and rock solid
        if (n <= 16) {
            for (a in 0 until n - 3) {
                for (b in a + 1 until n - 2) {
                    for (c in b + 1 until n - 1) {
                        for (d in c + 1 until n) {
                            val area = quadAreaFast(reduced[a], reduced[b], reduced[c], reduced[d])
                            if (area > bestArea) {
                                bestArea = area
                                bestQuad = listOf(reduced[a], reduced[b], reduced[c], reduced[d])
                            }
                        }
                    }
                }
            }
        } else {
            // Greedy farthest-triangle + rotating vertex refinement
            val start = reduced.indices.minByOrNull { reduced[it].x + reduced[it].y } ?: 0
            val p1 = reduced[start]
            val p3 = reduced.maxBy { it.distanceTo(p1) }
            val p2 = reduced.maxBy { pointToSegmentDist(it, p1, p3) }
            val p4 = reduced.maxBy { pt ->
                min(pointToSegmentDist(pt, p1, p2), pointToSegmentDist(pt, p2, p3))
            }
            bestQuad = listOf(p1, p2, p3, p4)
        }
        return bestQuad
    }

    private fun simplifyHullByPerimeter(hull: List<Point2D>, maxPts: Int): List<Point2D> {
        val pts = hull.toMutableList()
        while (pts.size > maxPts) {
            var minContrib = Float.MAX_VALUE
            var removeIdx = 0
            for (i in pts.indices) {
                val prev = pts[(i + pts.size - 1) % pts.size]
                val curr = pts[i]
                val next = pts[(i + 1) % pts.size]
                val triArea = abs((curr.x - prev.x) * (next.y - prev.y) - (curr.y - prev.y) * (next.x - prev.x))
                if (triArea < minContrib) {
                    minContrib = triArea
                    removeIdx = i
                }
            }
            pts.removeAt(removeIdx)
        }
        return pts
    }

    private fun findLargestComponentBoundary(
        mask: BooleanArray,
        w: Int,
        h: Int,
        minAreaPixels: Int
    ): List<Point2D> {
        val visited = BooleanArray(mask.size)
        val queue = IntArray(mask.size)
        var bestBoundary = emptyList<Point2D>()
        var bestSize = 0
        val invW = 1f / (w - 1).coerceAtLeast(1)
        val invH = 1f / (h - 1).coerceAtLeast(1)

        for (i in mask.indices) {
            if (!mask[i] || visited[i]) continue
            var head = 0
            var tail = 0
            queue[tail++] = i
            visited[i] = true
            val compBoundary = ArrayList<Point2D>(256)

            while (head < tail) {
                val idx = queue[head++]
                val x = idx % w
                val y = idx / w
                var isEdge = (x == 0 || y == 0 || x == w - 1 || y == h - 1)

                if (x > 0) {
                    val n = idx - 1
                    if (mask[n]) { if (!visited[n]) { visited[n] = true; queue[tail++] = n } } else isEdge = true
                }
                if (x < w - 1) {
                    val n = idx + 1
                    if (mask[n]) { if (!visited[n]) { visited[n] = true; queue[tail++] = n } } else isEdge = true
                }
                if (y > 0) {
                    val n = idx - w
                    if (mask[n]) { if (!visited[n]) { visited[n] = true; queue[tail++] = n } } else isEdge = true
                }
                if (y < h - 1) {
                    val n = idx + w
                    if (mask[n]) { if (!visited[n]) { visited[n] = true; queue[tail++] = n } } else isEdge = true
                }

                if (isEdge) {
                    compBoundary.add(Point2D(x * invW, y * invH))
                }
            }

            if (tail >= minAreaPixels && tail > bestSize) {
                bestSize = tail
                bestBoundary = compBoundary
            }
        }
        return bestBoundary
    }

    /** Andrew's monotone chain convex hull. */
    private fun convexHull(points: List<Point2D>): List<Point2D> {
        if (points.size <= 3) return points
        val sorted = points.sortedWith(compareBy({ it.x }, { it.y }))
        val lower = ArrayList<Point2D>(sorted.size / 2)
        for (p in sorted) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower[lower.size - 1], p) <= 0f) {
                lower.removeAt(lower.lastIndex)
            }
            lower.add(p)
        }
        val upper = ArrayList<Point2D>(sorted.size / 2)
        for (i in sorted.indices.reversed()) {
            val p = sorted[i]
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper[upper.size - 1], p) <= 0f) {
                upper.removeAt(upper.lastIndex)
            }
            upper.add(p)
        }
        if (lower.isNotEmpty()) lower.removeAt(lower.lastIndex)
        if (upper.isNotEmpty()) upper.removeAt(upper.lastIndex)
        lower.addAll(upper)
        return lower
    }

    private fun cross(o: Point2D, a: Point2D, b: Point2D): Float =
        (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)

    private fun quadAreaFast(a: Point2D, b: Point2D, c: Point2D, d: Point2D): Float {
        val s = (a.x * b.y - b.x * a.y) +
            (b.x * c.y - c.x * b.y) +
            (c.x * d.y - d.x * c.y) +
            (d.x * a.y - a.x * d.y)
        return abs(s) * 0.5f
    }

    private fun polygonArea(pts: List<Point2D>): Float {
        var s = 0f
        for (i in pts.indices) {
            val a = pts[i]
            val b = pts[(i + 1) % pts.size]
            s += a.x * b.y - b.x * a.y
        }
        return abs(s) * 0.5f
    }

    private fun pointToSegmentDist(p: Point2D, a: Point2D, b: Point2D): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val lenSq = dx * dx + dy * dy
        if (lenSq < 1e-8f) return p.distanceTo(a)
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / lenSq).coerceIn(0f, 1f)
        return hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy))
    }

    private fun boxBlur3x3(src: IntArray, w: Int, h: Int): IntArray {
        val tmp = IntArray(w * h)
        val dst = IntArray(w * h)
        // Horizontal pass
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val l = src[row + (x - 1).coerceAtLeast(0)]
                val c = src[row + x]
                val r = src[row + (x + 1).coerceAtMost(w - 1)]
                tmp[row + x] = (l + c + r) / 3
            }
        }
        // Vertical pass
        for (y in 0 until h) {
            val uRow = (y - 1).coerceAtLeast(0) * w
            val cRow = y * w
            val dRow = (y + 1).coerceAtMost(h - 1) * w
            for (x in 0 until w) {
                dst[cRow + x] = (tmp[uRow + x] + tmp[cRow + x] + tmp[dRow + x]) / 3
            }
        }
        return dst
    }

    private fun computeSobelMagnitude(gray: IntArray, w: Int, h: Int): IntArray {
        val out = IntArray(w * h)
        for (y in 1 until h - 1) {
            val up = (y - 1) * w
            val mid = y * w
            val dn = (y + 1) * w
            for (x in 1 until w - 1) {
                val tl = gray[up + x - 1]
                val tc = gray[up + x]
                val tr = gray[up + x + 1]
                val ml = gray[mid + x - 1]
                val mr = gray[mid + x + 1]
                val bl = gray[dn + x - 1]
                val bc = gray[dn + x]
                val br = gray[dn + x + 1]
                val gx = -tl + tr - 2 * ml + 2 * mr - bl + br
                val gy = -tl - 2 * tc - tr + bl + 2 * bc + br
                out[mid + x] = (abs(gx) + abs(gy)).coerceAtMost(255)
            }
        }
        return out
    }

    private fun erode3x3(src: BooleanArray, w: Int, h: Int): BooleanArray {
        val out = BooleanArray(src.size)
        for (y in 1 until h - 1) {
            val up = (y - 1) * w
            val mid = y * w
            val dn = (y + 1) * w
            for (x in 1 until w - 1) {
                out[mid + x] = src[up + x] && src[dn + x] && src[mid + x] && src[mid + x - 1] && src[mid + x + 1]
            }
        }
        return out
    }

    private fun dilate3x3(src: BooleanArray, w: Int, h: Int): BooleanArray {
        val out = BooleanArray(src.size)
        for (y in 1 until h - 1) {
            val up = (y - 1) * w
            val mid = y * w
            val dn = (y + 1) * w
            for (x in 1 until w - 1) {
                out[mid + x] = src[mid + x] || src[up + x] || src[dn + x] || src[mid + x - 1] || src[mid + x + 1]
            }
        }
        return out
    }

    private fun computeOtsuThreshold(gray: IntArray): Int {
        val hist = IntArray(256)
        for (v in gray) hist[v.coerceIn(0, 255)]++
        val total = gray.size.toDouble()
        var sumTotal = 0.0
        for (i in 0..255) sumTotal += i * hist[i]

        var sumB = 0.0
        var wB = 0.0
        var maxVar = 0.0
        var threshold = 128

        for (t in 0..255) {
            wB += hist[t]
            if (wB == 0.0) continue
            val wF = total - wB
            if (wF == 0.0) break
            sumB += t * hist[t]
            val mB = sumB / wB
            val mF = (sumTotal - sumB) / wF
            val between = wB * wF * (mB - mF) * (mB - mF)
            if (between > maxVar) {
                maxVar = between
                threshold = t
            }
        }
        return threshold
    }

    private data class LumaStats(val min: Int, val max: Int, val stdDev: Float) {
        val range: Int get() = max - min
    }

    private fun computeStats(gray: IntArray): LumaStats {
        var minV = 255
        var maxV = 0
        var sum = 0.0
        for (v in gray) {
            if (v < minV) minV = v
            if (v > maxV) maxV = v
            sum += v
        }
        val mean = sum / gray.size.coerceAtLeast(1)
        var varSum = 0.0
        for (v in gray) {
            val d = v - mean
            varSum += d * d
        }
        return LumaStats(minV, maxV, sqrt(varSum / gray.size.coerceAtLeast(1)).toFloat())
    }
}
