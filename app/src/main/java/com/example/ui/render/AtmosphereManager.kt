package com.example.ui.render

import com.example.game.AtmosphereProfile
import com.example.game.CircuitTheme
import com.example.game.TimeOfDayPreset

/**
 * Resolves a circuit's signature theme with an optional user-selected Time-of-Day override
 * (Midday, Golden Hour, Sunset, Night) into one consistent AtmosphereProfile.
 */
object AtmosphereManager {
    fun resolve(circuitTheme: CircuitTheme, preset: TimeOfDayPreset): AtmosphereProfile {
        return when (preset) {
            TimeOfDayPreset.AUTO -> {
                if (circuitTheme.isNight) {
                    AtmosphereProfile(
                        skyTopArgb = circuitTheme.skyTopArgb,
                        skyBottomArgb = circuitTheme.skyBottomArgb,
                        fogArgb = circuitTheme.skyBottomArgb,
                        fogAlpha = 0.28f,
                        hillFarArgb = circuitTheme.hillFarArgb,
                        hillNearArgb = circuitTheme.hillNearArgb,
                        groundArgb = circuitTheme.groundArgb,
                        groundStripeArgb = darken(circuitTheme.groundArgb, 0.86f),
                        asphaltAArgb = circuitTheme.asphaltAArgb,
                        asphaltBArgb = circuitTheme.asphaltBArgb,
                        sunColorArgb = circuitTheme.sunColorArgb,
                        sunPosY = circuitTheme.sunPosY,
                        sunFlareAlpha = 0.32f,
                        isNight = true,
                        floodlightsOn = true,
                        exposureOverlayArgb = 0x16091224L,
                        starAlpha = 0.85f,
                        cloudArgb = 0xFF28344AL,
                        shadowDirX = 0.16f,
                        shadowAlpha = 0.48f
                    )
                } else {
                    // Golden-hour sports broadcast default: warm amber sun, cool twilight shadows, rich livery contrast
                    AtmosphereProfile(
                        skyTopArgb = 0xFF28416EL,
                        skyBottomArgb = 0xFFEDA965L,
                        fogArgb = 0xFFE6A56EL,
                        fogAlpha = 0.28f,
                        hillFarArgb = blendColor(circuitTheme.hillFarArgb, 0xFF544B66L, 0.55f),
                        hillNearArgb = blendColor(circuitTheme.hillNearArgb, 0xFF3A4935L, 0.45f),
                        groundArgb = blendColor(circuitTheme.groundArgb, 0xFF304E2EL, 0.35f),
                        groundStripeArgb = darken(blendColor(circuitTheme.groundArgb, 0xFF304E2EL, 0.35f), 0.86f),
                        asphaltAArgb = blendColor(circuitTheme.asphaltAArgb, 0xFF2E323CL, 0.4f),
                        asphaltBArgb = blendColor(circuitTheme.asphaltBArgb, 0xFF252933L, 0.4f),
                        sunColorArgb = 0xFFFFCA68L,
                        sunPosY = 0.50f,
                        sunFlareAlpha = 0.58f,
                        isNight = false,
                        floodlightsOn = false,
                        exposureOverlayArgb = 0x12FFAA44L,
                        starAlpha = 0f,
                        cloudArgb = 0xFFFFDFBAL,
                        shadowDirX = 0.42f,
                        shadowAlpha = 0.48f
                    )
                }
            }
            TimeOfDayPreset.MIDDAY -> AtmosphereProfile(
                skyTopArgb = 0xFF1A6BB5L,
                skyBottomArgb = 0xFF9AD9F6L,
                fogArgb = 0xFFB8E2F4L,
                fogAlpha = 0.20f,
                hillFarArgb = 0xFF4C7288L,
                hillNearArgb = 0xFF336143L,
                groundArgb = 0xFF2D6B3BL,
                groundStripeArgb = 0xFF265C32L,
                asphaltAArgb = 0xFF333944L,
                asphaltBArgb = 0xFF2B313BL,
                sunColorArgb = 0xFFFFFCE0L,
                sunPosY = 0.16f,
                sunFlareAlpha = 0.36f,
                isNight = false,
                floodlightsOn = false,
                exposureOverlayArgb = 0x0AFFFFFFL,
                starAlpha = 0f,
                cloudArgb = 0xFFFFFFFFL,
                shadowDirX = 0.08f,
                shadowAlpha = 0.46f
            )
            TimeOfDayPreset.GOLDEN_HOUR -> AtmosphereProfile(
                skyTopArgb = 0xFF2C4574L,
                skyBottomArgb = 0xFFF0AD68L,
                fogArgb = 0xFFE9A971L,
                fogAlpha = 0.30f,
                hillFarArgb = 0xFF5D536BL,
                hillNearArgb = 0xFF3F4C36L,
                groundArgb = 0xFF335230L,
                groundStripeArgb = 0xFF294327L,
                asphaltAArgb = 0xFF2F323BL,
                asphaltBArgb = 0xFF262932L,
                sunColorArgb = 0xFFFFCA68L,
                sunPosY = 0.52f,
                sunFlareAlpha = 0.62f,
                isNight = false,
                floodlightsOn = false,
                exposureOverlayArgb = 0x16FFAA44L,
                starAlpha = 0f,
                cloudArgb = 0xFFFFDFBAL,
                shadowDirX = 0.44f,
                shadowAlpha = 0.50f
            )
            TimeOfDayPreset.SUNSET -> AtmosphereProfile(
                skyTopArgb = 0xFF1D1A44L,
                skyBottomArgb = 0xFFE05948L,
                fogArgb = 0xFFD96452L,
                fogAlpha = 0.34f,
                hillFarArgb = 0xFF382747L,
                hillNearArgb = 0xFF262C33L,
                groundArgb = 0xFF20312EL,
                groundStripeArgb = 0xFF1A2825L,
                asphaltAArgb = 0xFF252831L,
                asphaltBArgb = 0xFF1D2029L,
                sunColorArgb = 0xFFFF6E4BL,
                sunPosY = 0.80f,
                sunFlareAlpha = 0.72f,
                isNight = false,
                floodlightsOn = true,
                exposureOverlayArgb = 0x1EFF4A2EL,
                starAlpha = 0.38f,
                cloudArgb = 0xFFE99684L,
                shadowDirX = 0.62f,
                shadowAlpha = 0.54f
            )
            TimeOfDayPreset.NIGHT -> AtmosphereProfile(
                skyTopArgb = 0xFF040710L,
                skyBottomArgb = 0xFF0F1E3CL,
                fogArgb = 0xFF0E1B34L,
                fogAlpha = 0.36f,
                hillFarArgb = 0xFF121826L,
                hillNearArgb = 0xFF1A2029L,
                groundArgb = 0xFF18221BL,
                groundStripeArgb = 0xFF131B16L,
                asphaltAArgb = 0xFF1B2029L,
                asphaltBArgb = 0xFF141820L,
                sunColorArgb = 0xFFD8E8FFL,
                sunPosY = 0.25f,
                sunFlareAlpha = 0.28f,
                isNight = true,
                floodlightsOn = true,
                exposureOverlayArgb = 0x18071022L,
                starAlpha = 0.92f,
                cloudArgb = 0xFF223048L,
                shadowDirX = 0.14f,
                shadowAlpha = 0.58f
            )
        }
    }

    private fun darken(argb: Long, factor: Float): Long {
        val a = (argb ushr 24) and 0xFF
        val r = (((argb ushr 16) and 0xFF) * factor).toLong().coerceIn(0, 255)
        val g = (((argb ushr 8) and 0xFF) * factor).toLong().coerceIn(0, 255)
        val b = ((argb and 0xFF) * factor).toLong().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun blendColor(a: Long, b: Long, t: Float): Long {
        val inv = 1f - t
        val al = (a ushr 24) and 0xFF
        val r = (((a ushr 16) and 0xFF) * inv + ((b ushr 16) and 0xFF) * t).toLong().coerceIn(0, 255)
        val g = (((a ushr 8) and 0xFF) * inv + ((b ushr 8) and 0xFF) * t).toLong().coerceIn(0, 255)
        val bl = ((a and 0xFF) * inv + (b and 0xFF) * t).toLong().coerceIn(0, 255)
        return (al shl 24) or (r shl 16) or (g shl 8) or bl
    }
}
