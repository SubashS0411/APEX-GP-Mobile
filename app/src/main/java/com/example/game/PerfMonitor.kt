package com.example.game

/**
 * Tracks rolling frame rate, renderer draw-op / triangle estimates, active particle counts,
 * and flags a lower GraphicsQuality suggestion if average FPS stays under 40 for 5 seconds.
 */
class PerfMonitor {
    private val window = FloatArray(30)
    private var cursor = 0
    private var filled = 0
    private var sumFps = 0f

    var currentFps: Int = 60
        private set
    var drawOps: Int = 0
    var triangles: Int = 0
    var activeParticles: Int = 0

    private var lowFpsDurationSec = 0f
    private var dismissedForQuality: GraphicsQuality? = null

    fun recordFrame(dt: Float, currentQuality: GraphicsQuality, isRacing: Boolean) {
        if (dt <= 0.0005f || dt > 0.25f) return
        val instFps = (1f / dt).coerceIn(5f, 120f)
        if (filled == window.size) {
            sumFps -= window[cursor]
        } else {
            filled++
        }
        window[cursor] = instFps
        sumFps += instFps
        cursor = (cursor + 1) % window.size
        currentFps = (sumFps / filled).toInt()

        if (isRacing && currentQuality.lowerTier() != null && dismissedForQuality != currentQuality) {
            if (currentFps < LOW_FPS_THRESHOLD) {
                lowFpsDurationSec += dt
            } else {
                lowFpsDurationSec = (lowFpsDurationSec - dt * 0.5f).coerceAtLeast(0f)
            }
        } else {
            lowFpsDurationSec = 0f
        }
    }

    fun suggestedLowerQuality(currentQuality: GraphicsQuality): GraphicsQuality? {
        if (dismissedForQuality == currentQuality) return null
        return if (lowFpsDurationSec >= LOW_FPS_TRIGGER_SEC) currentQuality.lowerTier() else null
    }

    fun dismissSuggestion(currentQuality: GraphicsQuality) {
        dismissedForQuality = currentQuality
        lowFpsDurationSec = 0f
    }

    fun onQualityChanged(newQuality: GraphicsQuality) {
        lowFpsDurationSec = 0f
        if (dismissedForQuality != newQuality) {
            dismissedForQuality = null
        }
    }

    fun reset() {
        window.fill(60f)
        cursor = 0
        filled = 0
        sumFps = 0f
        currentFps = 60
        lowFpsDurationSec = 0f
    }

    fun snapshot(currentQuality: GraphicsQuality): PerfSnapshot = PerfSnapshot(
        fps = currentFps,
        drawOps = drawOps,
        triangles = triangles,
        activeParticles = activeParticles,
        suggestedLowerQuality = suggestedLowerQuality(currentQuality)
    )

    companion object {
        const val LOW_FPS_THRESHOLD = 40
        const val LOW_FPS_TRIGGER_SEC = 5.0f
    }
}
