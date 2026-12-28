package com.example.ui.render

import com.example.game.GraphicsQuality
import com.example.game.WeatherCondition
import com.example.game.WeatherPreset
import com.example.game.WeatherSnapshot
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure-Kotlin, zero-allocation Doppler weather radar model.
 * Reads only read-only WeatherSnapshot + circuit round + elapsed race time
 * to drift classic green / yellow / red precipitation cells across all 6 circuit layouts.
 */
class DopplerRadarModel {

    class RadarCell {
        var nx = 0f          // Normalized radar X (-1..1 centered on track)
        var ny = 0f          // Normalized radar Y (-1..1 centered on track)
        var radius = 0.2f    // Normalized radius relative to radar half-size
        var intensity = 0f   // 0..1 (0.15-0.45 green, 0.45-0.75 yellow, 0.75-1.0 red core)
        var alpha = 0f
        var active = false
    }

    val cells: Array<RadarCell> = Array(MAX_CELLS) { RadarCell() }

    var windDirX = 0.86f
        private set
    var windDirY = 0.50f
        private set
    var sweepAngleRad = 0f
        private set
    var activeCellCount = 0
        private set
    var stormFrontOffset = 1.6f
        private set
    var alertLevel = 0 // 0 = clear, 1 = incoming/light, 2 = heavy storm
        private set

    // Deterministic per-cell base cluster shape (multi-lobe storm band)
    private val baseAlong = floatArrayOf(0.0f, -0.18f, 0.22f, -0.06f, 0.14f, -0.32f, 0.34f, -0.22f, 0.08f, 0.28f)
    private val baseCross = floatArrayOf(0.0f, 0.28f, -0.24f, -0.34f, 0.32f, 0.05f, 0.04f, -0.18f, 0.16f, -0.42f)
    private val baseRadius = floatArrayOf(0.46f, 0.36f, 0.38f, 0.28f, 0.30f, 0.26f, 0.25f, 0.22f, 0.20f, 0.22f)
    private val basePeak = floatArrayOf(1.00f, 0.72f, 0.76f, 0.52f, 0.56f, 0.44f, 0.46f, 0.62f, 0.84f, 0.38f)

    fun update(
        circuitRound: Int,
        weather: WeatherSnapshot,
        raceTimeSec: Float,
        quality: GraphicsQuality
    ) {
        val roundSafe = circuitRound.coerceIn(1, 6)
        val windAngle = 0.32f + (roundSafe - 1) * 0.56f
        windDirX = cos(windAngle)
        windDirY = sin(windAngle)
        val perpX = -windDirY
        val perpY = windDirX

        sweepAngleRad = (raceTimeSec * 1.15f) % TWO_PI

        val maxForTier = when (quality) {
            GraphicsQuality.LOW -> 4
            GraphicsQuality.MEDIUM -> 7
            GraphicsQuality.HIGH -> 10
            GraphicsQuality.ULTRA -> 10
        }

        val rain = weather.rainIntensity.coerceIn(0f, 1f)
        val wet = weather.wetness.coerceIn(0f, 1f)

        // Compute front position along wind vector strictly from WeatherSnapshot (no physics changes)
        val targetOffset: Float
        val strengthScale: Float
        when {
            weather.preset == WeatherPreset.DRY -> {
                targetOffset = 1.95f
                strengthScale = 0f
                alertLevel = 0
            }
            weather.condition == WeatherCondition.DRY -> {
                val secAway = parseEtaSeconds(weather.forecastText)
                // Smoothly glide storm front from edge (1.25) toward track perimeter (0.36) as ETA approaches 0
                val normAway = (secAway / 42f).coerceIn(0f, 1f)
                targetOffset = -0.36f - normAway * 0.96f
                strengthScale = (0.58f + (1f - normAway) * 0.32f)
                alertLevel = if (secAway <= 14f) 1 else 0
            }
            weather.condition == WeatherCondition.LIGHT_RAIN -> {
                targetOffset = -0.18f + rain * 0.24f
                strengthScale = (0.62f + rain * 0.28f).coerceIn(0.4f, 0.95f)
                alertLevel = 1
            }
            weather.condition == WeatherCondition.HEAVY_RAIN -> {
                targetOffset = 0.04f * sin(raceTimeSec * 0.25f)
                strengthScale = (0.85f + rain * 0.25f).coerceIn(0.75f, 1.08f)
                alertLevel = 2
            }
            else -> { // DRYING
                targetOffset = 0.68f + (1f - wet) * 0.62f
                strengthScale = (0.36f + wet * 0.32f).coerceIn(0.2f, 0.72f)
                alertLevel = if (wet > 0.3f) 1 else 0
            }
        }
        stormFrontOffset = targetOffset

        var count = 0
        for (i in 0 until MAX_CELLS) {
            val c = cells[i]
            if (i >= maxForTier || strengthScale <= 0.01f) {
                c.active = false
                c.alpha = 0f
                c.intensity = 0f
                continue
            }

            // Gentle internal storm breathing & cross-wind shimmer
            val wobble = sin(raceTimeSec * (0.45f + i * 0.07f) + i * 1.9f + roundSafe) * 0.045f
            val along = stormFrontOffset + baseAlong[i] + wobble
            val cross = baseCross[i] + cos(raceTimeSec * 0.31f + i * 1.3f) * 0.035f

            c.nx = windDirX * along + perpX * cross
            c.ny = windDirY * along + perpY * cross
            c.radius = baseRadius[i] * (0.78f + strengthScale * 0.34f)
            c.intensity = (basePeak[i] * strengthScale).coerceIn(0f, 1f)
            c.alpha = (strengthScale * (0.42f + (1f - i / 14f) * 0.26f)).coerceIn(0f, 0.82f)
            c.active = true
            count++
        }
        activeCellCount = count
    }

    /** Zero-allocation parser for forecast strings like "RAIN IN 12s · BOX!" */
    private fun parseEtaSeconds(text: String): Float {
        var started = false
        var acc = 0
        for (ch in text) {
            if (ch in '0'..'9') {
                started = true
                acc = acc * 10 + (ch - '0')
            } else if (started) {
                break
            }
        }
        return if (started) acc.toFloat() else 36f
    }

    companion object {
        const val MAX_CELLS = 10
        private const val TWO_PI = (Math.PI * 2.0).toFloat()
    }
}
