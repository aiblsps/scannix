package com.example.scannix.engine.cv

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Normalized 2D point where x, y are in [0f, 1f] relative to image dimensions.
 */
data class Point2D(
    val x: Float,
    val y: Float
) {
    fun clamped(): Point2D = Point2D(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))

    fun distanceTo(other: Point2D): Float = hypot(x - other.x, y - other.y)

    fun isFinite(): Boolean = x.isFinite() && y.isFinite()
}

/**
 * Represents a document quadrilateral in clockwise order:
 * topLeft -> topRight -> bottomRight -> bottomLeft.
 */
data class DocumentQuad(
    val topLeft: Point2D,
    val topRight: Point2D,
    val bottomRight: Point2D,
    val bottomLeft: Point2D,
    val confidence: Float = 1f
) {
    val corners: List<Point2D>
        get() = listOf(topLeft, topRight, bottomRight, bottomLeft)

    fun clamped(): DocumentQuad = DocumentQuad(
        topLeft = topLeft.clamped(),
        topRight = topRight.clamped(),
        bottomRight = bottomRight.clamped(),
        bottomLeft = bottomLeft.clamped(),
        confidence = confidence.coerceIn(0f, 1f)
    )

    /**
     * Unsigned normalized polygon area via the shoelace formula (in [0, 1]).
     */
    fun area(): Float {
        val pts = corners
        var sum = 0f
        for (i in 0 until 4) {
            val a = pts[i]
            val b = pts[(i + 1) % 4]
            sum += (a.x * b.y) - (b.x * a.y)
        }
        return abs(sum) * 0.5f
    }

    /**
     * Returns true if the 4 vertices form a strictly convex non-self-intersecting quadrilateral.
     */
    fun isConvex(): Boolean {
        val pts = corners
        if (pts.any { !it.isFinite() }) return false
        var sign = 0
        for (i in 0 until 4) {
            val a = pts[i]
            val b = pts[(i + 1) % 4]
            val c = pts[(i + 2) % 4]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            if (abs(cross) < 1e-6f) return false
            val currentSign = if (cross > 0f) 1 else -1
            if (sign == 0) {
                sign = currentSign
            } else if (sign != currentSign) {
                return false
            }
        }
        return true
    }

    /**
     * Minimum normalized edge length across the 4 sides.
     */
    fun minEdgeLength(): Float = minOf(
        topLeft.distanceTo(topRight),
        topRight.distanceTo(bottomRight),
        bottomRight.distanceTo(bottomLeft),
        bottomLeft.distanceTo(topLeft)
    )

    /**
     * Interior angles in degrees at each corner [TL, TR, BR, BL].
     */
    fun interiorAnglesDeg(): List<Float> {
        val pts = corners
        return List(4) { i ->
            val prev = pts[(i + 3) % 4]
            val curr = pts[i]
            val next = pts[(i + 1) % 4]
            val v1x = prev.x - curr.x
            val v1y = prev.y - curr.y
            val v2x = next.x - curr.x
            val v2y = next.y - curr.y
            val d1 = hypot(v1x, v1y)
            val d2 = hypot(v2x, v2y)
            if (d1 < 1e-6f || d2 < 1e-6f) 0f
            else {
                val cos = ((v1x * v2x + v1y * v2y) / (d1 * d2)).coerceIn(-1f, 1f)
                Math.toDegrees(acos(cos.toDouble())).toFloat()
            }
        }
    }

    /**
     * Validates that this quadrilateral is suitable for document detection or warping.
     */
    fun isValid(
        minArea: Float = 0.04f,
        maxArea: Float = 0.99f,
        minEdge: Float = 0.08f,
        minAngleDeg: Float = 30f,
        maxAngleDeg: Float = 150f
    ): Boolean {
        if (corners.any { !it.isFinite() }) return false
        if (!isConvex()) return false
        val a = area()
        if (a < minArea || a > maxArea) return false
        if (minEdgeLength() < minEdge) return false
        val angles = interiorAnglesDeg()
        return angles.all { it in minAngleDeg..maxAngleDeg }
    }

    /**
     * Maximum Euclidean displacement between corresponding corners of two quads.
     */
    fun maxCornerDelta(other: DocumentQuad): Float = maxOf(
        topLeft.distanceTo(other.topLeft),
        topRight.distanceTo(other.topRight),
        bottomRight.distanceTo(other.bottomRight),
        bottomLeft.distanceTo(other.bottomLeft)
    )

    /**
     * Linearly interpolates this quad toward [target] by [alpha] in [0..1].
     */
    fun lerp(target: DocumentQuad, alpha: Float): DocumentQuad {
        val t = alpha.coerceIn(0f, 1f)
        fun lerpPt(a: Point2D, b: Point2D) = Point2D(
            x = a.x + (b.x - a.x) * t,
            y = a.y + (b.y - a.y) * t
        )
        return DocumentQuad(
            topLeft = lerpPt(topLeft, target.topLeft),
            topRight = lerpPt(topRight, target.topRight),
            bottomRight = lerpPt(bottomRight, target.bottomRight),
            bottomLeft = lerpPt(bottomLeft, target.bottomLeft),
            confidence = confidence + (target.confidence - confidence) * t
        )
    }

    /**
     * Rotates normalized image coordinates clockwise by [rotationDegrees] (0, 90, 180, 270).
     */
    fun rotatedClockwise(rotationDegrees: Int): DocumentQuad {
        val norm = ((rotationDegrees % 360) + 360) % 360
        fun rot(p: Point2D): Point2D = when (norm) {
            90 -> Point2D(1f - p.y, p.x)
            180 -> Point2D(1f - p.x, 1f - p.y)
            270 -> Point2D(p.y, 1f - p.x)
            else -> p
        }
        return fromUnordered(corners.map(::rot), confidence)
    }

    /**
     * Returns pixel-space corners inside an image of size ([width] x [height]).
     */
    fun toPixelPoints(width: Int, height: Int): FloatArray = floatArrayOf(
        topLeft.x * width, topLeft.y * height,
        topRight.x * width, topRight.y * height,
        bottomRight.x * width, bottomRight.y * height,
        bottomLeft.x * width, bottomLeft.y * height
    )

    /**
     * Maps normalized corners (already oriented to display rotation) into a PreviewView
     * configured with [ScaleType.FILL_CENTER].
     */
    fun mapToFillCenterView(
        viewWidth: Float,
        viewHeight: Float,
        orientedImageWidth: Int,
        orientedImageHeight: Int
    ): List<Point2D> {
        if (viewWidth <= 0f || viewHeight <= 0f || orientedImageWidth <= 0 || orientedImageHeight <= 0) {
            return corners.map { Point2D(it.x * viewWidth, it.y * viewHeight) }
        }
        val imgAspect = orientedImageWidth.toFloat() / orientedImageHeight.toFloat()
        val viewAspect = viewWidth / viewHeight
        val scale: Float
        val offsetX: Float
        val offsetY: Float
        if (imgAspect > viewAspect) {
            // Image is wider than view — height fills, left/right cropped
            scale = viewHeight / orientedImageHeight.toFloat()
            val scaledW = orientedImageWidth * scale
            offsetX = (viewWidth - scaledW) * 0.5f
            offsetY = 0f
        } else {
            // Image is taller than view — width fills, top/bottom cropped
            scale = viewWidth / orientedImageWidth.toFloat()
            val scaledH = orientedImageHeight * scale
            offsetX = 0f
            offsetY = (viewHeight - scaledH) * 0.5f
        }
        return corners.map { pt ->
            Point2D(
                x = pt.x * orientedImageWidth * scale + offsetX,
                y = pt.y * orientedImageHeight * scale + offsetY
            )
        }
    }

    /**
     * Computes natural output dimensions for perspective-warped image,
     * preserving portrait or landscape proportions of the physical document.
     */
    fun estimateOutputDimensions(
        srcWidth: Int,
        srcHeight: Int,
        maxDimension: Int = 2400,
        minDimension: Int = 120
    ): Pair<Int, Int> {
        val tlx = topLeft.x * srcWidth
        val tly = topLeft.y * srcHeight
        val trx = topRight.x * srcWidth
        val tryY = topRight.y * srcHeight
        val brx = bottomRight.x * srcWidth
        val bry = bottomRight.y * srcHeight
        val blx = bottomLeft.x * srcWidth
        val bly = bottomLeft.y * srcHeight

        val topW = hypot(trx - tlx, tryY - tly)
        val bottomW = hypot(brx - blx, bry - bly)
        val leftH = hypot(blx - tlx, bly - tly)
        val rightH = hypot(brx - trx, bry - tryY)

        var outW = max(topW, bottomW).coerceAtLeast(1f)
        var outH = max(leftH, rightH).coerceAtLeast(1f)

        val longest = max(outW, outH)
        if (longest > maxDimension) {
            val scale = maxDimension / longest
            outW *= scale
            outH *= scale
        } else if (longest < minDimension) {
            val scale = minDimension / longest
            outW *= scale
            outH *= scale
        }
        return outW.toInt().coerceAtLeast(16) to outH.toInt().coerceAtLeast(16)
    }

    companion object {
        fun fullFrame(inset: Float = 0f): DocumentQuad {
            val i = inset.coerceIn(0f, 0.25f)
            return DocumentQuad(
                topLeft = Point2D(i, i),
                topRight = Point2D(1f - i, i),
                bottomRight = Point2D(1f - i, 1f - i),
                bottomLeft = Point2D(i, 1f - i),
                confidence = 1f
            )
        }

        /**
         * Reliably orders any 4 arbitrary corner points into clockwise TL, TR, BR, BL order.
         * Handles heavily tilted/rotated quads by falling back to centroid angular sorting
         * if sum/diff extrema collide on the same vertex.
         */
        fun fromUnordered(points: List<Point2D>, confidence: Float = 1f): DocumentQuad {
            require(points.size == 4) { "Exactly 4 corner points are required." }
            val tlBySum = points.minBy { it.x + it.y }
            val brBySum = points.maxBy { it.x + it.y }
            val trByDiff = points.maxBy { it.x - it.y }
            val blByDiff = points.minBy { it.x - it.y }
            val distinct = setOf(tlBySum, trByDiff, brBySum, blByDiff)
            if (distinct.size == 4) {
                return DocumentQuad(
                    topLeft = tlBySum,
                    topRight = trByDiff,
                    bottomRight = brBySum,
                    bottomLeft = blByDiff,
                    confidence = confidence
                )
            }
            // Fallback for 45-degree rotated diamonds / near-collinear sums
            val cx = points.map { it.x }.average().toFloat()
            val cy = points.map { it.y }.average().toFloat()
            val sortedCw = points.sortedBy { atan2((it.y - cy).toDouble(), (it.x - cx).toDouble()) }
            // Shift so that the vertex closest to origin (top-left) comes first
            val startIdx = sortedCw.indices.minByOrNull { i ->
                val p = sortedCw[i]
                p.x + p.y
            } ?: 0
            val shifted = List(4) { i -> sortedCw[(startIdx + i) % 4] }
            // Ensure clockwise winding in screen coordinates (y points down)
            val areaSigned = run {
                var s = 0f
                for (i in 0 until 4) {
                    val a = shifted[i]
                    val b = shifted[(i + 1) % 4]
                    s += a.x * b.y - b.x * a.y
                }
                s
            }
            val finalOrder = if (areaSigned >= 0f) shifted else listOf(shifted[0], shifted[3], shifted[2], shifted[1])
            return DocumentQuad(
                topLeft = finalOrder[0],
                topRight = finalOrder[1],
                bottomRight = finalOrder[2],
                bottomLeft = finalOrder[3],
                confidence = confidence
            )
        }

        fun fromNormalized(
            tl: Point2D,
            tr: Point2D,
            br: Point2D,
            bl: Point2D,
            confidence: Float = 1f
        ): DocumentQuad = DocumentQuad(tl, tr, br, bl, confidence)

        fun insetFromRect(left: Float, top: Float, right: Float, bottom: Float): DocumentQuad =
            DocumentQuad(
                topLeft = Point2D(min(left, right), min(top, bottom)),
                topRight = Point2D(max(left, right), min(top, bottom)),
                bottomRight = Point2D(max(left, right), max(top, bottom)),
                bottomLeft = Point2D(min(left, right), max(top, bottom)),
                confidence = 1f
            )
    }
}
