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
    var dynamicScale: Float = 1.0f
        private set
    var textureMemoryBytes: Long = 0L
    var envMapSize: Int = 256
    var autoDetectedQuality: GraphicsQuality? = null
    var fpsLimit: FpsLimit = FpsLimit.AUTO
    var batterySaverActive: Boolean = false
    var thermalStepDownTriggered: Boolean = false
        private set

    val effectiveFpsCap: Int
        get() = if (batterySaverActive || fpsLimit == FpsLimit.CAP_30) 30 else 60

    private var scaleAdjustAccum = 0f
    private var lowFpsDurationSec = 0f
    private var thermalLowFpsSec = 0f
    private var thermalCooldownSec = 0f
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

        // Dynamic resolution / detail scale governor (0.60 .. 1.00)
        if (isRacing) {
            scaleAdjustAccum += dt
            if (scaleAdjustAccum >= SCALE_STEP_INTERVAL_SEC) {
                scaleAdjustAccum = 0f
                if (currentFps < SCALE_DOWN_FPS && dynamicScale > MIN_DYNAMIC_SCALE) {
                    dynamicScale = (dynamicScale - SCALE_STEP).coerceAtLeast(MIN_DYNAMIC_SCALE)
                } else if (currentFps >= SCALE_UP_FPS && dynamicScale < MAX_DYNAMIC_SCALE) {
                    dynamicScale = (dynamicScale + SCALE_STEP * 0.6f).coerceAtMost(MAX_DYNAMIC_SCALE)
                }
            }
        }

        if (isRacing && currentQuality.lowerTier() != null && dismissedForQuality != currentQuality) {
            if (currentFps < LOW_FPS_THRESHOLD) {
                lowFpsDurationSec += dt
            } else {
                lowFpsDurationSec = (lowFpsDurationSec - dt * 0.5f).coerceAtLeast(0f)
            }
        } else {
            lowFpsDurationSec = 0f
        }

        // Thermal governor: sustained very low FPS triggers automatic step-down with cooldown
        if (thermalCooldownSec > 0f) {
            thermalCooldownSec = (thermalCooldownSec - dt).coerceAtLeast(0f)
            thermalLowFpsSec = 0f
        } else if (isRacing && currentQuality.lowerTier() != null && !batterySaverActive) {
            if (currentFps < THERMAL_LOW_FPS) {
                thermalLowFpsSec += dt
            } else {
                thermalLowFpsSec = (thermalLowFpsSec - dt * 0.4f).coerceAtLeast(0f)
            }
        } else {
            thermalLowFpsSec = 0f
        }
    }

    /** Returns a lower tier once if sustained low FPS crosses the thermal threshold. */
    fun consumeThermalStepDown(currentQuality: GraphicsQuality): GraphicsQuality? {
        if (thermalLowFpsSec < THERMAL_TRIGGER_SEC) return null
        val lower = currentQuality.lowerTier() ?: return null
        thermalLowFpsSec = 0f
        thermalCooldownSec = THERMAL_COOLDOWN_SEC
        thermalStepDownTriggered = true
        return lower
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
        dynamicScale = 1.0f
        scaleAdjustAccum = 0f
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
        dynamicScale = 1.0f
        scaleAdjustAccum = 0f
        lowFpsDurationSec = 0f
        thermalLowFpsSec = 0f
        thermalCooldownSec = 0f
        thermalStepDownTriggered = false
    }

    fun snapshot(currentQuality: GraphicsQuality): PerfSnapshot = PerfSnapshot(
        fps = currentFps,
        drawOps = drawOps,
        triangles = triangles,
        activeParticles = activeParticles,
        dynamicScale = dynamicScale,
        textureMemoryBytes = textureMemoryBytes,
        envMapSize = envMapSize,
        autoDetectedQuality = autoDetectedQuality,
        suggestedLowerQuality = suggestedLowerQuality(currentQuality),
        effectiveFpsCap = effectiveFpsCap,
        batterySaverActive = batterySaverActive,
        thermalStepDown = thermalStepDownTriggered,
        fpsLimit = fpsLimit
    )

    companion object {
        const val LOW_FPS_THRESHOLD = 40
        const val LOW_FPS_TRIGGER_SEC = 5.0f
        const val THERMAL_LOW_FPS = 26
        const val THERMAL_TRIGGER_SEC = 7.0f
        const val THERMAL_COOLDOWN_SEC = 15.0f
        const val MIN_DYNAMIC_SCALE = 0.60f
        const val MAX_DYNAMIC_SCALE = 1.00f
        const val SCALE_STEP = 0.08f
        const val SCALE_DOWN_FPS = 36
        const val SCALE_UP_FPS = 52
        const val SCALE_STEP_INTERVAL_SEC = 0.75f
    }
}
