package com.example.game

import java.util.Locale
import kotlin.math.ceil

data class PresentedFrameBenchmarkStats(
    val totalFrames: Int,
    val avgFps: Int,
    val avgFrameMs: Float,
    val p95FrameMs: Float,
    val worstFrameMs: Float,
    val framesOver33ms: Int,
    val framesOver50ms: Int,
    val avgDrawOps: Int,
    val avgTriangles: Int
)

/**
 * High-precision frame-time profiler & thermal governor.
 * Tracks rolling FPS, average & 95th-percentile frame time, worst frame in the last 10 s,
 * per-stage nanosecond timings (input, physics, AI, race logic, render submit, HUD/Compose,
 * particles/effects, ambient actors), draw ops/triangles, texture/geometry counts, JVM heap,
 * pixel ratio, render resolution, and dynamic scale (0.60 .. 1.00).
 */
class PerfMonitor {
    private val windowDtSec = FloatArray(30)
    private var cursor = 0
    private var filled = 0
    private var sumDtSec = 0f

    // Rolling 10-second frame-time ring buffer (zero-allocation scratch sort for p95)
    private val frameRingMs = FloatArray(RING_CAPACITY)
    private val frameRingAgeSec = FloatArray(RING_CAPACITY)
    private val sortScratch = FloatArray(RING_CAPACITY)
    private var ringCursor = 0
    private var ringFilled = 0
    private var elapsedClockSec = 0f
    private var statsRefreshAccum = 0f
    private val frameStageNs = LongArray(PerfStage.entries.size)
    private var frameStageSampleOpen = false
    @Volatile var hudMeasuredByWindowFrames: Boolean = false
    private val frameTimedStages = arrayOf(
        PerfStage.INPUT,
        PerfStage.PHYSICS,
        PerfStage.AI,
        PerfStage.RACE_LOGIC,
        PerfStage.HUD_COMPOSE,
        PerfStage.PARTICLES
    )

    // Actual renderer callback cadence. The game-loop clock can stay on schedule while the GL
    // surface misses frames, so the overlay reports these samples whenever rendering is active.
    private val presentedFrameRingMs = FloatArray(RING_CAPACITY)
    private val presentedFrameRingAgeSec = FloatArray(RING_CAPACITY)
    private val presentedSortScratch = FloatArray(RING_CAPACITY)
    private var presentedRingCursor = 0
    private var presentedRingFilled = 0
    private var presentedElapsedSec = 0f
    private var presentedRefreshAccum = 0f
    private var presentedWindowCount = 0
    private val presentationBenchmarkSamplesMs = FloatArray(BENCH_FRAME_CAPACITY)
    private var presentationBenchmarkActive = false
    private var presentationBenchmarkCount = 0
    private var presentationBenchmarkSumMs = 0.0
    private var presentationBenchmarkWorstMs = 0f
    private var presentationBenchmarkOver33 = 0
    private var presentationBenchmarkOver50 = 0
    private var presentationBenchmarkDrawSum = 0L
    private var presentationBenchmarkTriangleSum = 0L
    @Volatile var presentedFps: Int = 0
        private set
    @Volatile private var presentedAvgMs: Float = 16.7f
    @Volatile private var presentedP95Ms: Float = 16.7f
    @Volatile private var presentedWorst10sMs: Float = 16.7f

    // Smoothed per-stage timings (ms)
    var inputMs: Float = 0f
        private set
    var physicsMs: Float = 0f
        private set
    var aiMs: Float = 0f
        private set
    var raceLogicMs: Float = 0f
        private set
    var renderSubmitMs: Float = 0f
        private set
    var hudComposeMs: Float = 0f
        private set
    var particlesMs: Float = 0f
        private set
    var ambientActorsMs: Float = 0f
        private set

    // Summary stats computed lazily from the last 10 s window
    var currentFps: Int = 60
        private set
    var avgFrameMs: Float = 16.7f
        private set
    var p95FrameMs: Float = 16.7f
        private set
    var worstFrame10sMs: Float = 16.7f
        private set

    // Render / memory counters
    var drawOps: Int = 0
    var triangles: Int = 0
    var geometriesCount: Int = 3
    var texturesCount: Int = 0
    var heapUsedMb: Int = 0
        private set
    var heapMaxMb: Int = 0
        private set
    var pixelRatio: Float = 1f
    var renderWidthPx: Int = 0
    var renderHeightPx: Int = 0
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

    fun recordStage(stage: PerfStage, elapsedNs: Long) {
        val ms = elapsedNs * 1e-6f
        val blend = 0.18f
        when (stage) {
            PerfStage.INPUT -> inputMs += (ms - inputMs) * blend
            PerfStage.PHYSICS -> physicsMs += (ms - physicsMs) * blend
            PerfStage.AI -> aiMs += (ms - aiMs) * blend
            PerfStage.RACE_LOGIC -> raceLogicMs += (ms - raceLogicMs) * blend
            PerfStage.RENDER_SUBMIT -> renderSubmitMs += (ms - renderSubmitMs) * blend
            PerfStage.HUD_COMPOSE -> hudComposeMs += (ms - hudComposeMs) * blend
            PerfStage.PARTICLES -> particlesMs += (ms - particlesMs) * blend
            PerfStage.AMBIENT_ACTORS -> ambientActorsMs += (ms - ambientActorsMs) * blend
        }
    }

    /** Starts one display-frame sample; fixed-step work is summed until endFrameStageSample(). */
    fun beginFrameStageSample() {
        frameStageNs.fill(0L)
        frameStageSampleOpen = true
    }

    /** Adds a substep or once-per-frame CPU slice to this display-frame's measured cost. */
    fun accumulateFrameStage(stage: PerfStage, elapsedNs: Long) {
        if (elapsedNs <= 0L) return
        if (frameStageSampleOpen) frameStageNs[stage.ordinal] += elapsedNs else recordStage(stage, elapsedNs)
    }

    /** Smooths summed frame costs, including zero-cost frames between 30 Hz AI/10 Hz HUD work. */
    fun endFrameStageSample() {
        if (!frameStageSampleOpen) return
        frameStageSampleOpen = false
        for (stage in frameTimedStages) {
            if (stage != PerfStage.HUD_COMPOSE || !hudMeasuredByWindowFrames) {
                recordStage(stage, frameStageNs[stage.ordinal])
            }
        }
    }

    fun recordStageRaw(stage: PerfStage, elapsedMs: Float) {
        when (stage) {
            PerfStage.INPUT -> inputMs = elapsedMs
            PerfStage.PHYSICS -> physicsMs = elapsedMs
            PerfStage.AI -> aiMs = elapsedMs
            PerfStage.RACE_LOGIC -> raceLogicMs = elapsedMs
            PerfStage.RENDER_SUBMIT -> renderSubmitMs = elapsedMs
            PerfStage.HUD_COMPOSE -> hudComposeMs = elapsedMs
            PerfStage.PARTICLES -> particlesMs = elapsedMs
            PerfStage.AMBIENT_ACTORS -> ambientActorsMs = elapsedMs
        }
    }

    /** Records an actual Canvas/GL renderer callback interval for the visible frame statistics. */
    fun recordPresentedFrame(dtSec: Float) {
        if (dtSec <= 0.0005f) return
        presentedElapsedSec += dtSec
        presentedFrameRingMs[presentedRingCursor] = dtSec * 1000f
        presentedFrameRingAgeSec[presentedRingCursor] = presentedElapsedSec
        presentedRingCursor = (presentedRingCursor + 1) % RING_CAPACITY
        if (presentedRingFilled < RING_CAPACITY) presentedRingFilled++
        presentedRefreshAccum += dtSec
        if (presentationBenchmarkActive && presentationBenchmarkCount < presentationBenchmarkSamplesMs.size) {
            val frameMs = dtSec * 1000f
            presentationBenchmarkSamplesMs[presentationBenchmarkCount++] = frameMs
            presentationBenchmarkSumMs += frameMs
            if (frameMs > presentationBenchmarkWorstMs) presentationBenchmarkWorstMs = frameMs
            if (frameMs > 33.33f) presentationBenchmarkOver33++
            if (frameMs > 50f) presentationBenchmarkOver50++
            presentationBenchmarkDrawSum += drawOps.toLong()
            presentationBenchmarkTriangleSum += triangles.toLong()
        }
        if (presentedRefreshAccum >= 0.25f) {
            presentedRefreshAccum = 0f
            recomputePresentedWindowStats()
        }
    }

    fun beginPresentationBenchmark() {
        presentationBenchmarkActive = true
        presentationBenchmarkCount = 0
        presentationBenchmarkSumMs = 0.0
        presentationBenchmarkWorstMs = 0f
        presentationBenchmarkOver33 = 0
        presentationBenchmarkOver50 = 0
        presentationBenchmarkDrawSum = 0L
        presentationBenchmarkTriangleSum = 0L
    }

    fun endPresentationBenchmark(): PresentedFrameBenchmarkStats? {
        if (!presentationBenchmarkActive) return null
        presentationBenchmarkActive = false
        val count = presentationBenchmarkCount
        if (count == 0) return null
        presentationBenchmarkSamplesMs.sort(0, count)
        val avgMs = (presentationBenchmarkSumMs / count).toFloat()
        val p95Index = (ceil(count * 0.95).toInt() - 1).coerceIn(0, count - 1)
        return PresentedFrameBenchmarkStats(
            totalFrames = count,
            avgFps = if (presentationBenchmarkSumMs > 0.01) (count * 1000.0 / presentationBenchmarkSumMs).toInt().coerceIn(1, 240) else 60,
            avgFrameMs = avgMs,
            p95FrameMs = presentationBenchmarkSamplesMs[p95Index],
            worstFrameMs = presentationBenchmarkWorstMs,
            framesOver33ms = presentationBenchmarkOver33,
            framesOver50ms = presentationBenchmarkOver50,
            avgDrawOps = (presentationBenchmarkDrawSum / count).toInt(),
            avgTriangles = (presentationBenchmarkTriangleSum / count).toInt()
        )
    }

    private fun recomputePresentedWindowStats() {
        val cutoff = presentedElapsedSec - WORST_WINDOW_SEC
        var count = 0
        var sum = 0f
        var worst = 0f
        for (i in 0 until presentedRingFilled) {
            if (presentedFrameRingAgeSec[i] >= cutoff) {
                val value = presentedFrameRingMs[i]
                presentedSortScratch[count++] = value
                sum += value
                if (value > worst) worst = value
            }
        }
        if (count == 0) return
        presentedWindowCount = count
        presentedFps = if (sum > 0.0001f) (count * 1000f / sum).toInt().coerceIn(1, 240) else 60
        presentedAvgMs = sum / count
        presentedWorst10sMs = worst
        shellSort(presentedSortScratch, count)
        val p95Idx = (ceil(count * 0.95).toInt() - 1).coerceIn(0, count - 1)
        presentedP95Ms = presentedSortScratch[p95Idx]
    }

    fun recordFrame(dt: Float, currentQuality: GraphicsQuality, isRacing: Boolean) {
        if (dt <= 0.0005f || dt > 0.25f) return
        val dtMs = dt * 1000f
        elapsedClockSec += dt

        // Harmonic-mean FPS (filled / sumDtSec) avoids overestimating FPS under frame-time jitter
        if (filled == windowDtSec.size) {
            sumDtSec -= windowDtSec[cursor]
        } else {
            filled++
        }
        windowDtSec[cursor] = dt
        sumDtSec += dt
        cursor = (cursor + 1) % windowDtSec.size
        currentFps = if (sumDtSec > 0.0001f) (filled / sumDtSec).toInt().coerceIn(5, 120) else 60

        frameRingMs[ringCursor] = dtMs
        frameRingAgeSec[ringCursor] = elapsedClockSec
        ringCursor = (ringCursor + 1) % RING_CAPACITY
        if (ringFilled < RING_CAPACITY) ringFilled++

        statsRefreshAccum += dt
        if (statsRefreshAccum >= 0.25f) {
            statsRefreshAccum = 0f
            recomputeWindowStats()
            updateHeapStats()
        }

        // Dynamic resolution / detail scale governor (0.60 .. 1.00)
        if (isRacing) {
            scaleAdjustAccum += dt
            if (scaleAdjustAccum >= SCALE_STEP_INTERVAL_SEC) {
                scaleAdjustAccum = 0f
                val governorFps = if (presentedFps > 0) minOf(currentFps, presentedFps) else currentFps
                val downTarget = if (fpsLimit == FpsLimit.CAP_30 || batterySaverActive) 26 else SCALE_DOWN_FPS
                val upTarget = if (fpsLimit == FpsLimit.CAP_30 || batterySaverActive) 29 else SCALE_UP_FPS
                if (governorFps < downTarget && dynamicScale > MIN_DYNAMIC_SCALE) {
                    dynamicScale = (dynamicScale - SCALE_STEP).coerceAtLeast(MIN_DYNAMIC_SCALE)
                } else if (governorFps >= upTarget && dynamicScale < MAX_DYNAMIC_SCALE) {
                    dynamicScale = (dynamicScale + SCALE_STEP * 0.6f).coerceAtMost(MAX_DYNAMIC_SCALE)
                }
            }
        }

        val governorFps = if (presentedFps > 0) minOf(currentFps, presentedFps) else currentFps
        if (isRacing && currentQuality.lowerTier() != null && dismissedForQuality != currentQuality) {
            if (governorFps < LOW_FPS_THRESHOLD) {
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
            if (governorFps < THERMAL_LOW_FPS) {
                thermalLowFpsSec += dt
            } else {
                thermalLowFpsSec = (thermalLowFpsSec - dt * 0.4f).coerceAtLeast(0f)
            }
        } else {
            thermalLowFpsSec = 0f
        }
    }

    private fun recomputeWindowStats() {
        val cutoff = elapsedClockSec - WORST_WINDOW_SEC
        var count = 0
        var sum = 0f
        var worst = 0f
        for (i in 0 until ringFilled) {
            if (frameRingAgeSec[i] >= cutoff) {
                val v = frameRingMs[i]
                sortScratch[count++] = v
                sum += v
                if (v > worst) worst = v
            }
        }
        if (count == 0) return
        avgFrameMs = sum / count
        worstFrame10sMs = worst
        // Insertion/shell sort subset in place for exact p95 without allocating
        shellSort(sortScratch, count)
        val p95Idx = (ceil(count * 0.95).toInt() - 1).coerceIn(0, count - 1)
        p95FrameMs = sortScratch[p95Idx]
    }

    private fun updateHeapStats() {
        val rt = Runtime.getRuntime()
        val usedBytes = rt.totalMemory() - rt.freeMemory()
        heapUsedMb = (usedBytes / 1_048_576L).toInt()
        heapMaxMb = (rt.maxMemory() / 1_048_576L).toInt()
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
        thermalLowFpsSec = 0f
        dynamicScale = 1.0f
        scaleAdjustAccum = 0f
        if (dismissedForQuality != newQuality) {
            dismissedForQuality = null
        }
    }

    fun reset() {
        windowDtSec.fill(1f / 60f)
        cursor = 0
        filled = 0
        sumDtSec = 0f
        frameRingMs.fill(0f)
        frameRingAgeSec.fill(0f)
        ringCursor = 0
        ringFilled = 0
        elapsedClockSec = 0f
        statsRefreshAccum = 0f
        frameStageNs.fill(0L)
        frameStageSampleOpen = false
        presentedFrameRingMs.fill(0f)
        presentedFrameRingAgeSec.fill(0f)
        presentedRingCursor = 0
        presentedRingFilled = 0
        presentedElapsedSec = 0f
        presentedRefreshAccum = 0f
        presentedWindowCount = 0
        presentationBenchmarkActive = false
        presentationBenchmarkCount = 0
        presentationBenchmarkSumMs = 0.0
        presentationBenchmarkWorstMs = 0f
        presentationBenchmarkOver33 = 0
        presentationBenchmarkOver50 = 0
        presentationBenchmarkDrawSum = 0L
        presentationBenchmarkTriangleSum = 0L
        presentedFps = 0
        presentedAvgMs = 16.7f
        presentedP95Ms = 16.7f
        presentedWorst10sMs = 16.7f
        currentFps = 60
        avgFrameMs = 16.7f
        p95FrameMs = 16.7f
        worstFrame10sMs = 16.7f
        inputMs = 0f
        physicsMs = 0f
        aiMs = 0f
        raceLogicMs = 0f
        renderSubmitMs = 0f
        hudComposeMs = 0f
        particlesMs = 0f
        ambientActorsMs = 0f
        dynamicScale = 1.0f
        scaleAdjustAccum = 0f
        lowFpsDurationSec = 0f
        thermalLowFpsSec = 0f
        thermalCooldownSec = 0f
        thermalStepDownTriggered = false
    }

    fun topBottleneckSummary(): List<String> {
        val stages = arrayOf(
            "Render Submit" to renderSubmitMs,
            "Physics" to physicsMs,
            "AI" to aiMs,
            "HUD/Compose" to hudComposeMs,
            "Particles/FX" to particlesMs,
            "Race Logic" to raceLogicMs,
            "Ambient Actors" to ambientActorsMs,
            "Input" to inputMs
        )
        stages.sortByDescending { it.second }
        return stages.take(5).map { (name, ms) -> "$name: %.2f us/frame".format(Locale.US, ms * 1000f) }
    }

    fun snapshot(currentQuality: GraphicsQuality): PerfSnapshot = PerfSnapshot(
        fps = if (presentedWindowCount > 0) presentedFps else currentFps,
        avgFrameMs = if (presentedWindowCount > 0) presentedAvgMs else avgFrameMs,
        p95FrameMs = if (presentedWindowCount > 0) presentedP95Ms else p95FrameMs,
        worstFrame10sMs = if (presentedWindowCount > 0) presentedWorst10sMs else worstFrame10sMs,
        inputMs = inputMs,
        physicsMs = physicsMs,
        aiMs = aiMs,
        raceLogicMs = raceLogicMs,
        renderSubmitMs = renderSubmitMs,
        hudComposeMs = hudComposeMs,
        particlesMs = particlesMs,
        ambientActorsMs = ambientActorsMs,
        drawOps = drawOps,
        triangles = triangles,
        geometriesCount = geometriesCount,
        texturesCount = texturesCount,
        heapUsedMb = heapUsedMb,
        heapMaxMb = heapMaxMb,
        pixelRatio = pixelRatio,
        renderWidthPx = renderWidthPx,
        renderHeightPx = renderHeightPx,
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

    private fun shellSort(arr: FloatArray, len: Int) {
        var gap = len / 2
        while (gap > 0) {
            for (i in gap until len) {
                val tmp = arr[i]
                var j = i
                while (j >= gap && arr[j - gap] > tmp) {
                    arr[j] = arr[j - gap]
                    j -= gap
                }
                arr[j] = tmp
            }
            gap /= 2
        }
    }

    enum class PerfStage {
        INPUT,
        PHYSICS,
        AI,
        RACE_LOGIC,
        RENDER_SUBMIT,
        HUD_COMPOSE,
        PARTICLES,
        AMBIENT_ACTORS
    }

    companion object {
        private const val RING_CAPACITY = 1200
        private const val BENCH_FRAME_CAPACITY = 24_000
        private const val WORST_WINDOW_SEC = 10.0f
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
