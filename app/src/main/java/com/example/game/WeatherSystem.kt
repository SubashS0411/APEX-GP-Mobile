package com.example.game

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Simulates dynamic race weather with sudden mid-race rain showers in DYNAMIC mode,
 * smooth track wetness buildup/drying, and live forecast text for the HUD & pit strategy.
 */
class WeatherSystem {
    var preset: WeatherPreset = WeatherPreset.DYNAMIC
        private set
    var condition: WeatherCondition = WeatherCondition.DRY
        private set
    var rainIntensity: Float = 0f      // 0..1
        private set
    var wetness: Float = 0f            // 0..1
        private set
    var forecastText: String = "CLEAR"
        private set

    // Dynamic timeline trigger times (seconds into race)
    private var showerStartSec = 36f
    private var heavyStartSec = 52f
    private var dryingStartSec = 98f
    private var wetDryOutSec = 75f

    fun reset(selectedPreset: WeatherPreset, circuitRound: Int = 1, raceSeed: Int = 0) {
        preset = selectedPreset
        // Vary shower timing deterministically per circuit/race so every weekend feels alive
        val jitter = (((circuitRound * 17 + raceSeed * 31) and 0x7FFF) % 14).toFloat()
        showerStartSec = 28f + jitter          // ~mid Lap 1 to early Lap 2
        heavyStartSec = showerStartSec + 14f
        dryingStartSec = heavyStartSec + 46f
        wetDryOutSec = 68f + jitter

        when (preset) {
            WeatherPreset.DRY -> {
                condition = WeatherCondition.DRY
                rainIntensity = 0f
                wetness = 0f
                forecastText = "DRY SKIES"
            }
            WeatherPreset.WET -> {
                condition = WeatherCondition.HEAVY_RAIN
                rainIntensity = 0.85f
                wetness = 0.78f
                forecastText = "HEAVY RAIN"
            }
            WeatherPreset.DYNAMIC -> {
                condition = WeatherCondition.DRY
                rainIntensity = 0f
                wetness = 0f
                forecastText = "RAIN IN ${showerStartSec.toInt()}s"
            }
        }
    }

    fun step(raceTimeSec: Float, dt: Float) {
        val targetRain: Float
        when (preset) {
            WeatherPreset.DRY -> {
                condition = WeatherCondition.DRY
                targetRain = 0f
                forecastText = "DRY SKIES"
            }
            WeatherPreset.WET -> {
                if (raceTimeSec < wetDryOutSec) {
                    condition = WeatherCondition.HEAVY_RAIN
                    targetRain = 0.88f
                    val rem = max(0, (wetDryOutSec - raceTimeSec).toInt())
                    forecastText = if (rem <= 15) "EASING IN ${rem}s" else "HEAVY RAIN"
                } else {
                    condition = WeatherCondition.LIGHT_RAIN
                    targetRain = 0.42f
                    forecastText = "LIGHT RAIN"
                }
            }
            WeatherPreset.DYNAMIC -> {
                when {
                    raceTimeSec < showerStartSec -> {
                        condition = WeatherCondition.DRY
                        targetRain = 0f
                        val rem = max(0, (showerStartSec - raceTimeSec).toInt())
                        forecastText = if (rem <= 12) "RAIN IN ${rem}s · BOX!" else "RAIN IN ${rem}s"
                    }
                    raceTimeSec < heavyStartSec -> {
                        condition = WeatherCondition.LIGHT_RAIN
                        targetRain = 0.48f
                        forecastText = "SHOWER ARRIVING"
                    }
                    raceTimeSec < dryingStartSec -> {
                        condition = WeatherCondition.HEAVY_RAIN
                        targetRain = 0.92f
                        forecastText = "HEAVY RAIN"
                    }
                    else -> {
                        condition = WeatherCondition.DRYING
                        targetRain = 0.08f
                        forecastText = "TRACK DRYING"
                    }
                }
            }
        }

        // Smooth rain fade
        rainIntensity += (targetRain - rainIntensity) * min(1f, 0.45f * dt)
        if (abs(rainIntensity - targetRain) < 0.005f) rainIntensity = targetRain

        // Track wetness rises quickly during showers and dries more gradually
        wetness = if (rainIntensity > 0.15f) {
            min(1f, wetness + (0.042f + rainIntensity * 0.055f) * dt)
        } else {
            max(0f, wetness - 0.022f * dt)
        }
    }

    fun recommendedCompound(): TyreCompound {
        return if (wetness >= GameConfig.WET_CROSSOVER_THRESHOLD || rainIntensity >= 0.35f) {
            TyreCompound.INTERMEDIATE
        } else {
            TyreCompound.SLICK
        }
    }

    fun snapshot(): WeatherSnapshot = WeatherSnapshot(
        preset = preset,
        condition = condition,
        rainIntensity = rainIntensity,
        wetness = wetness,
        forecastText = forecastText,
        recommendedCompound = recommendedCompound()
    )
}
