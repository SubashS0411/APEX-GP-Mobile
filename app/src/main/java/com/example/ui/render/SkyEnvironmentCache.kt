package com.example.ui.render

import com.example.game.AtmosphereProfile
import com.example.game.GraphicsQuality
import com.example.game.TimeOfDayPreset
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Unified Phase 1 lighting rig, ACES filmic tone mapping (with per-time-of-day exposure),
 * warm/cool broadcast color grading, exponential horizon fog helper, and once-cached
 * procedural sky environment reflection strip (128 / 256 / 512 samples by tier).
 */
class SkyEnvironmentCache {

    data class LightingRig(
        val sunColorArgb: Long,
        val sunDirX: Float,
        val sunDirY: Float,
        val hemiSkyArgb: Long,
        val hemiGroundArgb: Long,
        val fillColorArgb: Long,
        val exposure: Float,
        val fogDensity: Float,
        val gradeWarmth: Float,
        val gradeContrast: Float
    )

    private var cachedKey: Long = 0L
    private var envStripArgb: LongArray = LongArray(0)
    var envSize: Int = 0
        private set
    var cachedRig: LightingRig = defaultRig()
        private set

    /** Estimated memory footprint of the cached sky env strip + LUTs in bytes for debug HUD. */
    val memoryBytes: Long
        get() = (envStripArgb.size.toLong() * 8L) + 16_384L // strip + cached brushes/paths overhead

    fun ensureReady(
        atm: AtmosphereProfile,
        preset: TimeOfDayPreset,
        quality: GraphicsQuality
    ): LightingRig {
        val targetSize = DeviceTierDetector.envMapSize(quality)
        var key = atm.skyTopArgb
        key = key * 31L + atm.skyBottomArgb
        key = key * 31L + atm.sunColorArgb
        key = key * 31L + atm.fogArgb
        key = key * 31L + atm.groundArgb
        key = key * 31L + atm.shadowDirX.toBits().toLong()
        key = key * 31L + atm.sunPosY.toBits().toLong()
        key = key * 31L + (if (atm.isNight) 1L else 0L)
        key = key * 31L + preset.ordinal.toLong()
        key = key * 31L + quality.ordinal.toLong()
        key = key * 31L + targetSize.toLong()
        if (key == cachedKey && envStripArgb.size == targetSize) {
            return cachedRig
        }

        cachedKey = key
        envSize = targetSize
        val exposure = exposureFor(preset, atm.isNight)
        val fogDensity = when {
            atm.isNight -> 0.0085f
            preset == TimeOfDayPreset.GOLDEN_HOUR || preset == TimeOfDayPreset.AUTO -> 0.0068f
            preset == TimeOfDayPreset.SUNSET -> 0.0076f
            else -> 0.0052f
        }
        val warmth = when {
            atm.isNight -> -0.14f
            preset == TimeOfDayPreset.GOLDEN_HOUR || preset == TimeOfDayPreset.AUTO -> 0.16f
            preset == TimeOfDayPreset.SUNSET -> 0.22f
            else -> 0.02f
        }
        val contrast = when (quality) {
            GraphicsQuality.LOW -> 1.0f // baked into palette
            GraphicsQuality.MEDIUM -> 1.02f
            GraphicsQuality.HIGH, GraphicsQuality.ULTRA -> 1.06f
        }

        val rig = LightingRig(
            sunColorArgb = applyAcesToneAndGrade(atm.sunColorArgb, exposure, warmth, contrast),
            sunDirX = atm.shadowDirX,
            sunDirY = (1f - atm.sunPosY * 0.6f).coerceIn(0.25f, 0.95f),
            hemiSkyArgb = atm.skyTopArgb,
            hemiGroundArgb = atm.groundArgb,
            fillColorArgb = if (atm.isNight) 0xFF28466CL else 0xFF5D7896L,
            exposure = exposure,
            fogDensity = fogDensity,
            gradeWarmth = warmth,
            gradeContrast = contrast
        )
        cachedRig = rig

        // Generate prefiltered sky reflection strip ONCE for all reflective car/asphalt surfaces
        if (envStripArgb.size != targetSize) {
            envStripArgb = LongArray(targetSize)
        }
        for (i in 0 until targetSize) {
            val u = i / max(1, targetSize - 1).toFloat() // 0 = zenith, 1 = ground bounce
            val raw = when {
                u < 0.55f -> lerpArgb(atm.skyTopArgb, atm.skyBottomArgb, u / 0.55f)
                u < 0.65f -> lerpArgb(atm.skyBottomArgb, atm.sunColorArgb, (u - 0.55f) / 0.10f * 0.35f)
                else -> lerpArgb(atm.fogArgb, atm.groundArgb, (u - 0.65f) / 0.35f)
            }
            envStripArgb[i] = applyAcesToneAndGrade(raw, exposure, warmth, contrast)
        }
        return rig
    }

    /** Samples the cached prefiltered sky environment reflection strip (0=top sky, 1=ground). */
    fun sampleEnv(verticalT: Float): Long {
        if (envStripArgb.isEmpty()) return 0xFF8899AAL
        val idx = (verticalT.coerceIn(0f, 1f) * (envStripArgb.size - 1)).toInt()
        return envStripArgb[idx]
    }

    fun dispose() {
        cachedKey = 0L
        envSize = 0
        envStripArgb = LongArray(0)
    }

    companion object {
        /** ACES filmic tone curve (Narkowicz approximation) safe for all positive/negative inputs. */
        fun acesFilmic(linear: Float): Float {
            val x = max(0f, linear)
            val a = 2.51f
            val b = 0.03f
            val c = 2.43f
            val d = 0.59f
            val e = 0.14f
            return ((x * (a * x + b)) / (x * (c * x + d) + e)).coerceIn(0f, 1f)
        }

        fun exposureFor(preset: TimeOfDayPreset, isNight: Boolean): Float = when {
            isNight || preset == TimeOfDayPreset.NIGHT -> 1.18f
            preset == TimeOfDayPreset.SUNSET -> 1.08f
            preset == TimeOfDayPreset.GOLDEN_HOUR || preset == TimeOfDayPreset.AUTO -> 1.04f
            else -> 0.96f // MIDDAY bright control
        }

        /** Exponential horizon fog factor (0 = crisp foreground, 1 = completely dissolved into horizon). */
        fun expFogFactor(distanceMeters: Float, density: Float): Float {
            if (distanceMeters <= 12f) return 0f
            return (1f - exp(-(distanceMeters - 12f) * density)).coerceIn(0f, 0.88f)
        }

        /** Applies ACES highlight roll-off, warm/cool broadcast split grade, and mild contrast. */
        fun applyAcesToneAndGrade(argb: Long, exposure: Float, warmth: Float, contrast: Float): Long {
            val a = (argb ushr 24) and 0xFF
            var r = ((argb ushr 16) and 0xFF) / 255f
            var g = ((argb ushr 8) and 0xFF) / 255f
            var b = (argb and 0xFF) / 255f

            // Approximate sRGB -> linear -> ACES * exposure -> sRGB
            r = acesFilmic((r * r) * exposure)
            g = acesFilmic((g * g) * exposure)
            b = acesFilmic((b * b) * exposure)

            // Warm/cool split tint
            r = (r + warmth * 0.08f).coerceIn(0f, 1f)
            b = (b - warmth * 0.07f).coerceIn(0f, 1f)

            // Mild broadcast contrast around mid-grey
            r = ((r - 0.5f) * contrast + 0.5f).coerceIn(0f, 1f)
            g = ((g - 0.5f) * contrast + 0.5f).coerceIn(0f, 1f)
            b = ((b - 0.5f) * contrast + 0.5f).coerceIn(0f, 1f)

            // Back to sRGB gamma (sqrt fast approximation)
            val ri = (kotlin.math.sqrt(r) * 255f).toLong().coerceIn(0, 255)
            val gi = (kotlin.math.sqrt(g) * 255f).toLong().coerceIn(0, 255)
            val bi = (kotlin.math.sqrt(b) * 255f).toLong().coerceIn(0, 255)
            return (a shl 24) or (ri shl 16) or (gi shl 8) or bi
        }

        /** Fades and desaturates a color toward the horizon fog tint based on exponential distance factor. */
        fun blendWithFog(argb: Long, fogArgb: Long, fogAmount: Float): Long {
            val t = fogAmount.coerceIn(0f, 0.9f)
            if (t <= 0.01f) return argb
            val a = (argb ushr 24) and 0xFF
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            // Slight desaturation toward luminance before blending into horizon fog
            val lum = (r * 0.299f + g * 0.587f + b * 0.114f)
            val desat = t * 0.45f
            val dr = r + (lum - r) * desat
            val dg = g + (lum - g) * desat
            val db = b + (lum - b) * desat

            val fr = (fogArgb ushr 16) and 0xFF
            val fg = (fogArgb ushr 8) and 0xFF
            val fb = fogArgb and 0xFF
            val outR = (dr + (fr - dr) * t).toLong().coerceIn(0, 255)
            val outG = (dg + (fg - dg) * t).toLong().coerceIn(0, 255)
            val outB = (db + (fb - db) * t).toLong().coerceIn(0, 255)
            return (a shl 24) or (outR shl 16) or (outG shl 8) or outB
        }

        fun lerpArgb(a: Long, b: Long, tRaw: Float): Long {
            val t = if (tRaw.isFinite()) min(1f, max(0f, tRaw)) else 0f
            val inv = 1f - t
            val al = (a ushr 24) and 0xFF
            val r = (((a ushr 16) and 0xFF) * inv + ((b ushr 16) and 0xFF) * t).toLong().coerceIn(0, 255)
            val g = (((a ushr 8) and 0xFF) * inv + ((b ushr 8) and 0xFF) * t).toLong().coerceIn(0, 255)
            val bl = ((a and 0xFF) * inv + (b and 0xFF) * t).toLong().coerceIn(0, 255)
            return (al shl 24) or (r shl 16) or (g shl 8) or bl
        }

        private fun defaultRig() = LightingRig(
            sunColorArgb = 0xFFFFCA68L,
            sunDirX = 0.42f,
            sunDirY = 0.7f,
            hemiSkyArgb = 0xFF28416EL,
            hemiGroundArgb = 0xFF304E2EL,
            fillColorArgb = 0xFF5D7896L,
            exposure = 1.04f,
            fogDensity = 0.0068f,
            gradeWarmth = 0.16f,
            gradeContrast = 1.06f
        )
    }
}
