package com.example.scannix.engine.cv

/**
 * Output of a single frame update from [QuadStabilityTracker].
 */
data class DetectionTrackingState(
    val smoothedQuad: DocumentQuad?,
    val isStable: Boolean,
    val stabilityProgress: Float,  // 0f..1f
    val shouldAutoCapture: Boolean
)

/**
 * Temporally smooths raw document detections and prevents jitter / premature auto-capture.
 *
 * - Smooths corner coordinates via exponential moving average (EMA).
 * - Tolerates brief single-frame dropouts without flashing the overlay violently.
 * - Triggers `shouldAutoCapture = true` strictly once after the detected quadrilateral
 *   remains within [maxCornerDelta] for [requiredStableFrames] consecutive frames,
 *   enforcing [autoCaptureCooldownMs] between automatic captures.
 */
class QuadStabilityTracker(
    private val requiredStableFrames: Int = 8,
    private val maxCornerDelta: Float = 0.028f,
    private val smoothingAlpha: Float = 0.42f,
    private val maxMissedFrames: Int = 3,
    private val autoCaptureCooldownMs: Long = 2400L
) {
    private var smoothed: DocumentQuad? = null
    private var stableCount: Int = 0
    private var missedCount: Int = 0
    private var hasAutoCaptured: Boolean = false
    private var lastAutoCaptureTimeMs: Long = 0L

    fun update(rawQuad: DocumentQuad?, nowMs: Long = System.currentTimeMillis()): DetectionTrackingState {
        if (rawQuad == null) {
            missedCount++
            if (missedCount > maxMissedFrames) {
                smoothed = null
                stableCount = 0
                return DetectionTrackingState(null, isStable = false, stabilityProgress = 0f, shouldAutoCapture = false)
            }
            // Hold last smoothed quad briefly to eliminate flicker
            stableCount = (stableCount - 1).coerceAtLeast(0)
            return DetectionTrackingState(
                smoothedQuad = smoothed,
                isStable = false,
                stabilityProgress = stableCount.toFloat() / requiredStableFrames.coerceAtLeast(1),
                shouldAutoCapture = false
            )
        }

        missedCount = 0
        val current = smoothed
        if (current == null) {
            smoothed = rawQuad
            stableCount = 1
            return DetectionTrackingState(
                smoothedQuad = rawQuad,
                isStable = false,
                stabilityProgress = 1f / requiredStableFrames.coerceAtLeast(1),
                shouldAutoCapture = false
            )
        }

        val delta = current.maxCornerDelta(rawQuad)
        val nextSmoothed = if (delta > 0.14f) {
            // Document moved significantly — snap immediately and reset stability counter
            stableCount = 1
            rawQuad
        } else {
            if (delta <= maxCornerDelta) {
                stableCount = (stableCount + 1).coerceAtMost(requiredStableFrames)
            } else {
                stableCount = (stableCount - 2).coerceAtLeast(0)
            }
            current.lerp(rawQuad, smoothingAlpha)
        }
        smoothed = nextSmoothed

        val isStable = stableCount >= requiredStableFrames
        val cooldownPassed = !hasAutoCaptured || (nowMs - lastAutoCaptureTimeMs) >= autoCaptureCooldownMs
        val shouldCapture = isStable && cooldownPassed
        if (shouldCapture) {
            hasAutoCaptured = true
            lastAutoCaptureTimeMs = nowMs
            stableCount = 0
        }

        return DetectionTrackingState(
            smoothedQuad = nextSmoothed,
            isStable = isStable,
            stabilityProgress = (stableCount.toFloat() / requiredStableFrames.coerceAtLeast(1)).coerceIn(0f, 1f),
            shouldAutoCapture = shouldCapture
        )
    }

    fun markCaptured(nowMs: Long = System.currentTimeMillis()) {
        hasAutoCaptured = true
        lastAutoCaptureTimeMs = nowMs
        stableCount = 0
    }

    fun reset() {
        smoothed = null
        stableCount = 0
        missedCount = 0
    }
}
