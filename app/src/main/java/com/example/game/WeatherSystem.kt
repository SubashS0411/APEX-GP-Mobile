package com.example.game

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Simulates dynamic race weather with sudden mid-race rain showers in DYNAMIC mode,
 * smooth track wetness buildup/drying, racing-line water clearing, asphalt rubbering-in,
 * air/track temperature, air density, and deterministic wind gusts.
 */
class WeatherSystem {
    var preset: WeatherPreset = WeatherPreset.DYNAMIC
        private set
    var condition: WeatherCondition = WeatherCondition.DRY
        private set
    var rainIntensity: Float = 0f      // 0..1
        private set
    var wetness: Float = 0f            // 0..1 (off-line / ambient track wetness)
        private set
    var racingLineWetness: Float = 0f  // 0..1 (dries faster as cars sweep water off the line)
        private set
    var airTempC: Float = 24f
        private set
    var trackTempC: Float = 36f
        private set
    var windSpeedMs: Float = 2.4f
        private set
    var windDirRad: Float = 0.6f
        private set
    var airDensity: Float = GameConfig.AIR_DENSITY
        private set
    var rubberLevel: Float = 0.35f     // 0..1 (green track -> rubbered-in; washed out in rain)
        private set
    var forecastText: String = "CLEAR"
        private set

    // Dynamic timeline trigger times (seconds into race)
    private var showerStartSec = 36f
    private var heavyStartSec = 52f
    private var dryingStartSec = 98f
    private var wetDryOutSec = 75f
    private var baseWindMs = 2.6f
    private var baseWindDir = 0.6f
    private var baseAirTempC = 24f
    private var baseTrackTempC = 38f

    fun reset(selectedPreset: WeatherPreset, circuitRound: Int = 1, raceSeed: Int = 0) {
        preset = selectedPreset
        // Vary shower timing, wind & temperature deterministically per circuit/race
        val seedHash = (circuitRound * 17 + raceSeed * 31) and 0x7FFF
        val jitter = (seedHash % 14).toFloat()
        showerStartSec = 28f + jitter          // ~mid Lap 1 to early Lap 2
        heavyStartSec = showerStartSec + 14f
        dryingStartSec = heavyStartSec + 46f
        wetDryOutSec = 68f + jitter

        baseWindMs = 2.0f + (seedHash % 5) * 0.85f // 2.0..5.4 m/s base breeze
        baseWindDir = ((seedHash % 360) * PI.toFloat() / 180f)
        baseAirTempC = 21f + (seedHash % 9).toFloat() // 21..29 C dry ambient
        baseTrackTempC = baseAirTempC + 12f + (seedHash % 5).toFloat()
        windSpeedMs = baseWindMs
        windDirRad = baseWindDir
        rubberLevel = 0.32f

        when (preset) {
            WeatherPreset.DRY -> {
                condition = WeatherCondition.DRY
                rainIntensity = 0f
                wetness = 0f
                racingLineWetness = 0f
                airTempC = baseAirTempC
                trackTempC = baseTrackTempC
                forecastText = "DRY SKIES"
            }
            WeatherPreset.WET -> {
                condition = WeatherCondition.HEAVY_RAIN
                rainIntensity = 0.85f
                wetness = 0.78f
                racingLineWetness = 0.64f
                airTempC = baseAirTempC - 6f
                trackTempC = airTempC + 2.5f
                rubberLevel = 0.16f
                windSpeedMs = baseWindMs + 3.4f
                forecastText = "HEAVY RAIN"
            }
            WeatherPreset.DYNAMIC -> {
                condition = WeatherCondition.DRY
                rainIntensity = 0f
                wetness = 0f
                racingLineWetness = 0f
                airTempC = baseAirTempC
                trackTempC = baseTrackTempC
                forecastText = "RAIN IN ${showerStartSec.toInt()}s"
            }
        }
        airDensity = computeAirDensity(airTempC)
    }

    fun step(raceTimeSec: Float, dt: Float) {
        val safeDt = dt.coerceIn(0f, 0.25f)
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
        rainIntensity += (targetRain - rainIntensity) * min(1f, 0.45f * safeDt)
        if (abs(rainIntensity - targetRain) < 0.005f) rainIntensity = targetRain

        // Track wetness rises quickly during showers; racing line clears noticeably faster when drying
        if (rainIntensity > 0.15f) {
            val buildRate = 0.042f + rainIntensity * 0.055f
            wetness = min(1f, wetness + buildRate * safeDt)
            racingLineWetness = min(1f, racingLineWetness + buildRate * 0.88f * safeDt)
        } else {
            wetness = max(0f, wetness - 0.018f * safeDt)
            // Cars sweeping water off the racing line dry it ~1.9x faster than off-line marbles
            racingLineWetness = max(0f, racingLineWetness - 0.036f * safeDt)
        }
        racingLineWetness = racingLineWetness.coerceAtMost(wetness)

        // Ambient & track temperature cool smoothly during cloud cover and rain
        val targetAir = baseAirTempC - rainIntensity * 6.5f - wetness * 1.5f
        val targetTrack = if (rainIntensity > 0.25f) {
            targetAir + 2.2f
        } else {
            baseTrackTempC - wetness * 11.5f + sin(raceTimeSec * 0.035f) * 1.2f
        }
        val tBlend = min(1f, 0.12f * safeDt)
        airTempC += (targetAir - airTempC) * tBlend
        trackTempC += (targetTrack - trackTempC) * tBlend
        airDensity = computeAirDensity(airTempC)

        // Deterministic swirling gusts (stronger & gustier during storms)
        val gustWave = sin(raceTimeSec * 0.41f) * 0.55f + sin(raceTimeSec * 0.97f + 1.3f) * 0.45f
        val stormBoost = rainIntensity * 4.4f
        val targetWind = (baseWindMs + stormBoost + gustWave * (1.4f + rainIntensity * 2.2f)).coerceIn(0.6f, 12.5f)
        windSpeedMs += (targetWind - windSpeedMs) * min(1f, 0.8f * safeDt)
        windDirRad = baseWindDir + sin(raceTimeSec * 0.13f) * 0.28f

        // Dry running lays rubber down slowly; heavy rain washes the rubber grip off the asphalt
        rubberLevel = if (wetness > 0.35f || rainIntensity > 0.3f) {
            max(0.12f, rubberLevel - (0.012f + rainIntensity * 0.018f) * safeDt)
        } else {
            min(0.95f, rubberLevel + 0.0085f * safeDt)
        }
    }

    private fun computeAirDensity(tempC: Float): Float =
        (GameConfig.AIR_DENSITY * (288.15f / (tempC + 273.15f))).coerceIn(1.12f, 1.30f)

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
        recommendedCompound = recommendedCompound(),
        airTempC = airTempC,
        trackTempC = trackTempC,
        windSpeedMs = windSpeedMs,
        windDirRad = windDirRad,
        airDensity = airDensity,
        rubberLevel = rubberLevel,
        racingLineWetness = racingLineWetness
    )
}
