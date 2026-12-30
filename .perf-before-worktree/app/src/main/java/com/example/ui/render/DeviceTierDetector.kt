package com.example.ui.render

import com.example.game.GraphicsQuality
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * Pure-Kotlin hardware capability classifier + ~1-second synthetic math micro-benchmark
 * choosing a sensible starting GraphicsQuality (LOW / MEDIUM / HIGH) automatically on launch.
 * Pure presentation/tuning helper — never modifies physics, AI, or saved formats.
 */
object DeviceTierDetector {

    data class DetectionResult(
        val recommendedQuality: GraphicsQuality,
        val totalRamMb: Long,
        val cpuCores: Int,
        val benchScoreMs: Float
    )

    /** Pure threshold classifier so unit tests can verify every tier deterministically. */
    fun classify(totalRamMb: Long, cpuCores: Int, benchScoreMs: Float): GraphicsQuality {
        val ramScore = when {
            totalRamMb >= 6000L -> 2
            totalRamMb >= 3600L -> 1
            else -> 0
        }
        val cpuScore = when {
            cpuCores >= 8 -> 2
            cpuCores >= 6 -> 1
            else -> 0
        }
        val perfScore = when {
            benchScoreMs <= 12f -> 2
            benchScoreMs <= 28f -> 1
            else -> 0
        }
        val total = ramScore + cpuScore + perfScore
        return when {
            total >= 5 -> GraphicsQuality.HIGH
            total >= 3 -> GraphicsQuality.MEDIUM
            else -> GraphicsQuality.LOW
        }
    }

    /**
     * Runs a bounded synthetic rendering-math benchmark (capped strictly well under 1 s)
     * simulating projection, ACES tone curve, and fog evaluation.
     */
    fun runMiniBenchmark(iterations: Int = 24_000): Float {
        val t0 = System.nanoTime()
        var acc = 0.0
        val step = 0.0001f
        for (i in 0 until iterations) {
            val x = (i and 1023) * step
            val s = sin(x)
            val c = cos(x)
            val fog = 1f - exp(-x * 1.4f)
            acc += (s * c + fog).toDouble()
        }
        // Prevent dead-code elimination while returning elapsed milliseconds
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000f
        return if (acc.isNaN()) elapsedMs + 50f else elapsedMs
    }

    fun detect(totalRamMb: Long): DetectionResult {
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val benchMs = runMiniBenchmark()
        val tier = classify(totalRamMb, cores, benchMs)
        return DetectionResult(
            recommendedQuality = tier,
            totalRamMb = totalRamMb,
            cpuCores = cores,
            benchScoreMs = benchMs
        )
    }

    /** Per-tier pixel/density scale cap matching Phase 1 budgets (Low 1.0, Med 1.25, High 1.5). */
    fun pixelRatioCap(quality: GraphicsQuality): Float = when (quality) {
        GraphicsQuality.LOW -> 1.0f
        GraphicsQuality.MEDIUM -> 1.25f
        GraphicsQuality.HIGH -> 1.5f
        GraphicsQuality.ULTRA -> 1.5f
    }

    /** Per-tier prefiltered sky environment strip sample size (128 / 256 / 512). */
    fun envMapSize(quality: GraphicsQuality): Int = when (quality) {
        GraphicsQuality.LOW -> 128
        GraphicsQuality.MEDIUM -> 256
        GraphicsQuality.HIGH -> 512
        GraphicsQuality.ULTRA -> 512
    }
}
