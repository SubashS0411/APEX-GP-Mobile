package com.example.ui.render

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.example.game.AtmosphereProfile
import com.example.game.GameConfig
import com.example.game.GraphicsQuality
import com.example.game.RacePhase
import com.example.game.track.SceneryKind
import com.example.game.track.SceneryProp
import com.example.game.track.TrackGenerator
import kotlin.math.abs
import kotlin.math.sin

/**
 * Modular native-Canvas renderer for Stage 2 trackside props.
 * Draws all visible props in a segment band directly onto a single shared android.graphics.Canvas
 * with zero per-prop drawIntoCanvas wrappers, zero Brush allocations, and zero steady-state GC.
 */
object TrackPropsRenderer {
    private class NativeState {
        val triPath = Path()
        val flagPath = Path()
        val conePath = Path()
        val ovalRect = RectF()
        val srcRect = Rect()
        val dstRect = Rect()
        val propFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val propStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        val signPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val floodGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = RadialGradient(
                0f,
                0f,
                FLOOD_BRUSH_RADIUS,
                intArrayOf(0xDDFFF8DC.toInt(), 0x44FFE5A3, 0x00000000),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
    }

    private const val FLOOD_BRUSH_RADIUS = 100f
    private val nativeState by lazy { NativeState() }
    private val crowdPaletteRgb = intArrayOf(
        0xE11D2E, 0x00E5FF, 0xFACC15, 0xF8FAFC, 0x22C55E, 0xFB923C, 0x9333EA
    )
    private val crowdPaletteArgb = IntArray(crowdPaletteRgb.size) { (0xFF shl 24) or crowdPaletteRgb[it] }
    private val crowdPaletteAlpha85 = IntArray(crowdPaletteRgb.size) { (0xD9 shl 24) or crowdPaletteRgb[it] }
    private val crowdRowDayInt = 0xFF475569.toInt()
    private val crowdRowNightInt = 0xC6334155.toInt()

    const val FILTER_ALL = 0
    const val FILTER_OUTER_ONLY = 1
    const val FILTER_INNER_OR_OVERHEAD = 2

    /** True when a prop sits safely outside the barrier wall and never spans the road. */
    fun isOuterProp(p: SceneryProp): Boolean =
        p.kind != SceneryKind.BRIDGE &&
            p.kind != SceneryKind.GANTRY &&
            abs(p.lateralOffset) > GameConfig.BARRIER_HALF_WIDTH + 0.5f

    fun drawPropsForSegment(
        scope: DrawScope,
        track: TrackGenerator,
        idx: Int,
        proj: SceneProjector,
        atm: AtmosphereProfile,
        sponsors: List<Long>,
        quality: GraphicsQuality,
        phase: RacePhase,
        lights: Int,
        timeSec: Float,
        leaderLabel: String,
        lapLabel: String,
        statsOut: IntArray,
        fogDensity: Float = 0.0068f,
        filterMode: Int = FILTER_ALL,
        windSpeedMs: Float = 2.4f
    ) {
        val buckets = track.sceneryBySample
        if (idx !in buckets.indices || buckets[idx].isEmpty()) return
        scope.drawIntoCanvas { canvas ->
            drawPropsForSegmentNative(
                nc = canvas.nativeCanvas,
                track = track,
                idx = idx,
                proj = proj,
                atm = atm,
                sponsors = sponsors,
                quality = quality,
                phase = phase,
                lights = lights,
                timeSec = timeSec,
                leaderLabel = leaderLabel,
                lapLabel = lapLabel,
                statsOut = statsOut,
                fogDensity = fogDensity,
                filterMode = filterMode,
                windSpeedMs = windSpeedMs
            )
        }
    }

    fun drawPropsForSegmentNative(
        nc: Canvas,
        track: TrackGenerator,
        idx: Int,
        proj: SceneProjector,
        atm: AtmosphereProfile,
        sponsors: List<Long>,
        quality: GraphicsQuality,
        phase: RacePhase,
        lights: Int,
        timeSec: Float,
        leaderLabel: String,
        lapLabel: String,
        statsOut: IntArray,
        fogDensity: Float = 0.0068f,
        filterMode: Int = FILTER_ALL,
        windSpeedMs: Float = 2.4f
    ) {
        val buckets = track.sceneryBySample
        if (idx !in buckets.indices) return
        val bucket = buckets[idx]
        if (bucket.isEmpty()) return
        val treeStride = quality.treeStride
        val ns = nativeState
        for (pIndex in bucket.indices) {
            val p = bucket[pIndex]
            if (filterMode != FILTER_ALL) {
                val outer = isOuterProp(p)
                if (filterMode == FILTER_OUTER_ONLY && !outer) continue
                if (filterMode == FILTER_INNER_OR_OVERHEAD && outer) continue
            }

            // Quality-based culling
            if (quality == GraphicsQuality.LOW) {
                when (p.kind) {
                    SceneryKind.BUSH, SceneryKind.ROCK, SceneryKind.HAY_BALE, SceneryKind.PARKING_LOT,
                    SceneryKind.CATCH_FENCE, SceneryKind.TV_TOWER, SceneryKind.GARAGE_DOOR -> continue
                    SceneryKind.TREE_PINE, SceneryKind.TREE_OAK, SceneryKind.TREE_CYPRESS ->
                        if ((idx % treeStride) != 0) continue
                    else -> Unit
                }
            } else if (quality == GraphicsQuality.MEDIUM) {
                when (p.kind) {
                    SceneryKind.TREE_PINE, SceneryKind.TREE_OAK, SceneryKind.TREE_CYPRESS ->
                        if ((idx % treeStride) != 0) continue
                    SceneryKind.BUSH -> if ((idx % 2) != 0) continue
                    else -> Unit
                }
            }

            if (!proj.project(p.x, p.y, p.z)) continue
            val s = proj.outScale
            val px = proj.outX
            val py = proj.outY
            val cullMargin = if (p.kind == SceneryKind.BRIDGE || p.kind == SceneryKind.GANTRY) 520f else 320f
            if (px < -cullMargin || px > proj.halfW * 2f + cullMargin) continue

            val fogAmt = SkyEnvironmentCache.expFogFactor(proj.outCamZ, fogDensity)
            drawSinglePropNative(nc, ns, p, px, py, s, atm, sponsors, quality, phase, lights, timeSec, leaderLabel, lapLabel, statsOut, fogAmt, windSpeedMs)
        }
    }

    private fun drawSinglePropNative(
        nc: Canvas, ns: NativeState, p: SceneryProp, px: Float, py: Float, s: Float,
        atm: AtmosphereProfile, sponsors: List<Long>, quality: GraphicsQuality,
        phase: RacePhase, lights: Int, timeSec: Float,
        leaderLabel: String, lapLabel: String, statsOut: IntArray,
        fogAmt: Float,
        windSpeedMs: Float
    ) {
        val windAmp = (0.55f + windSpeedMs * 0.22f).coerceIn(0.55f, 2.8f)
        val windFreq = (1.0f + windSpeedMs * 0.09f).coerceIn(1.0f, 2.2f)
        val triPath = ns.triPath
        val flagPath = ns.flagPath
        val conePath = ns.conePath
        val ovalRect = ns.ovalRect
        val srcRect = ns.srcRect
        val dstRect = ns.dstRect
        val propFillPaint = ns.propFillPaint
        val propStrokePaint = ns.propStrokePaint
        val signPaint = ns.signPaint
        val floodGlowPaint = ns.floodGlowPaint
        when (p.kind) {
            SceneryKind.TREE_PINE -> {
                val h = (9.2f * p.scale * s).coerceIn(4f, 240f)
                val w = h * 0.56f
                val sway = if (quality != GraphicsQuality.LOW && s > 0.35f) sin(timeSec * 1.4f * windFreq + p.sampleIndex) * (w * 0.06f * windAmp) else 0f
                propFillPaint.color = 0x38000000
                ovalRect.set(px - w * 0.5f, py - h * 0.06f, px + w * 0.5f, py + h * 0.08f)
                nc.drawOval(ovalRect, propFillPaint)
                propFillPaint.color = SkyEnvironmentCache.blendWithFog(0xFF423022L, atm.fogArgb, fogAmt).toInt()
                nc.drawRect(px - w * 0.08f, py - h * 0.28f, px + w * 0.08f, py, propFillPaint)
                val c1Raw = if (atm.isNight) 0xFF102A1BL else 0xFF184D28L
                val c2Raw = if (atm.isNight) 0xFF163624L else 0xFF216434L
                triPath.reset()
                triPath.moveTo(px + sway, py - h)
                triPath.lineTo(px - w * 0.45f, py - h * 0.34f)
                triPath.lineTo(px + w * 0.45f, py - h * 0.34f)
                triPath.close()
                propFillPaint.color = SkyEnvironmentCache.blendWithFog(c1Raw, atm.fogArgb, fogAmt).toInt()
                nc.drawPath(triPath, propFillPaint)
                triPath.reset()
                triPath.moveTo(px + sway * 0.7f, py - h * 0.86f)
                triPath.lineTo(px - w * 0.54f, py - h * 0.24f)
                triPath.lineTo(px + w * 0.54f, py - h * 0.24f)
                triPath.close()
                propFillPaint.color = SkyEnvironmentCache.blendWithFog(c2Raw, atm.fogArgb, fogAmt).toInt()
                nc.drawPath(triPath, propFillPaint)
                statsOut[0] += 4; statsOut[1] += 6
            }

            SceneryKind.TREE_OAK -> {
                val h = (7.8f * p.scale * s).coerceIn(4f, 210f)
                val w = h * 0.72f
                val sway = if (quality != GraphicsQuality.LOW && s > 0.35f) sin(timeSec * 1.25f * windFreq + p.sampleIndex * 0.7f) * (w * 0.05f * windAmp) else 0f
                propFillPaint.color = 0x38000000
                ovalRect.set(px - w * 0.48f, py - h * 0.07f, px + w * 0.48f, py + h * 0.09f)
                nc.drawOval(ovalRect, propFillPaint)
                propFillPaint.color = SkyEnvironmentCache.blendWithFog(0xFF4B3728L, atm.fogArgb, fogAmt).toInt()
                nc.drawRect(px - w * 0.09f, py - h * 0.38f, px + w * 0.09f, py, propFillPaint)
                val shadeRaw = if (atm.isNight) 0xFF14311EL else if (p.colorIndex == 0) 0xFF266C36L else 0xFF33783AL
                val hiRaw = if (atm.isNight) 0xFF1D4029L else 0xFF489448L
                propFillPaint.color = SkyEnvironmentCache.blendWithFog(shadeRaw, atm.fogArgb, fogAmt).toInt()
                nc.drawCircle(px + sway, py - h * 0.68f, w * 0.44f, propFillPaint)
                propFillPaint.color = SkyEnvironmentCache.blendWithFog(hiRaw, atm.fogArgb, fogAmt).toInt()
                nc.drawCircle(px - w * 0.18f + sway, py - h * 0.76f, w * 0.32f, propFillPaint)
                statsOut[0] += 4; statsOut[1] += 8
            }

            SceneryKind.TREE_CYPRESS -> {
                val h = (10.5f * p.scale * s).coerceIn(5f, 260f)
                val w = h * 0.24f
                val sway = if (quality != GraphicsQuality.LOW && s > 0.35f) sin(timeSec * 1.6f * windFreq + p.sampleIndex * 1.1f) * (w * 0.16f * windAmp) else 0f
                propFillPaint.color = 0x34000000
                ovalRect.set(px - w * 0.7f, py - h * 0.05f, px + w * 0.7f, py + h * 0.07f)
                nc.drawOval(ovalRect, propFillPaint)
                propFillPaint.color = SkyEnvironmentCache.blendWithFog(0xFF3E2D20L, atm.fogArgb, fogAmt).toInt()
                nc.drawRect(px - w * 0.2f, py - h * 0.18f, px + w * 0.2f, py, propFillPaint)
                val cRaw = if (atm.isNight) 0xFF10281BL else 0xFF1F542EL
                propFillPaint.color = SkyEnvironmentCache.blendWithFog(cRaw, atm.fogArgb, fogAmt).toInt()
                ovalRect.set(px - w * 0.55f + sway, py - h, px + w * 0.55f + sway, py - h * 0.14f)
                nc.drawOval(ovalRect, propFillPaint)
                statsOut[0] += 3; statsOut[1] += 6
            }

            SceneryKind.BUSH -> {
                val r = (1.1f * p.scale * s).coerceIn(2f, 28f)
                val cRaw = if (atm.isNight) 0xFF132D1BL else 0xFF2A6D38L
                propFillPaint.color = SkyEnvironmentCache.blendWithFog(cRaw, atm.fogArgb, fogAmt).toInt()
                ovalRect.set(px - r * 1.3f, py - r * 1.1f, px + r * 1.3f, py)
                nc.drawOval(ovalRect, propFillPaint)
                statsOut[0] += 1; statsOut[1] += 2
            }

            SceneryKind.ROCK -> {
                val r = (1.2f * p.scale * s).coerceIn(2f, 26f)
                val cRaw = if (atm.isNight) 0xFF2A313DL else 0xFF6B7280L
                propFillPaint.color = SkyEnvironmentCache.blendWithFog(cRaw, atm.fogArgb, fogAmt).toInt()
                ovalRect.set(px - r * 1.2f, py - r * 0.8f, px + r * 1.2f, py + r * 0.05f)
                nc.drawOval(ovalRect, propFillPaint)
                statsOut[0] += 1; statsOut[1] += 2
            }

            SceneryKind.HAY_BALE -> {
                val w = (2.2f * s).coerceIn(3f, 44f); val h = (1.1f * s).coerceIn(2f, 22f)
                propFillPaint.color = if (atm.isNight) 0xFF624D22.toInt() else 0xFFD6A844.toInt()
                nc.drawRect(px - w * 0.5f, py - h, px + w * 0.5f, py, propFillPaint)
                propFillPaint.color = 0xFF8C6924.toInt()
                nc.drawRect(px - w * 0.5f, py - h * 0.52f, px + w * 0.5f, py - h * 0.40f, propFillPaint)
                statsOut[0] += 2; statsOut[1] += 4
            }

            SceneryKind.GRANDSTAND -> {
                val gw = (29f * s).coerceIn(10f, 480f)
                val gh = (12.8f * s).coerceIn(5f, 210f)
                val rows = quality.crowdDensity
                val animateCrowd = gw > 140f
                val wave = if (animateCrowd) sin(timeSec * 3.8f + p.sampleIndex) * 2.2f else 0f
                val crowdAlpha = if (atm.isNight) 0.78f else 0.94f
                val sponsorInt = sponsors.getOrElse(p.colorIndex) { 0xFF00E5FFL }.toInt()
                val crowdAInt = (crowdAlpha * 255f).toInt().coerceIn(0, 255)
                val midAInt = (crowdAlpha * 0.65f * 255f).toInt().coerceIn(0, 255)
                val baseStripInt = if (atm.isNight) crowdRowNightInt else crowdRowDayInt
                val colW = (gw * 0.03f).coerceAtLeast(2f)

                propFillPaint.color = 0xFF161C26.toInt()
                nc.drawRect(px - gw * 0.5f, py - gh, px + gw * 0.5f, py, propFillPaint)
                propFillPaint.color = 0xFF232C3B.toInt()
                nc.drawRect(px - gw * 0.5f, py - gh * 0.16f, px + gw * 0.5f, py, propFillPaint)
                propFillPaint.color = 0xFF0E131B.toInt()
                nc.drawRect(px - gw * 0.52f, py - gh * 1.01f, px + gw * 0.52f, py - gh * 0.95f, propFillPaint)
                propFillPaint.color = 0xFFE2E8F0.toInt()
                nc.drawRect(px - gw * 0.54f, py - gh * 1.17f, px + gw * 0.54f, py - gh * 1.01f, propFillPaint)
                propFillPaint.color = sponsorInt
                nc.drawRect(px - gw * 0.54f, py - gh * 1.05f, px + gw * 0.54f, py - gh * 0.995f, propFillPaint)

                if (animateCrowd) {
                    val cols = (gw / (if (quality == GraphicsQuality.ULTRA) 14f else 18f)).toInt().coerceIn(4, 14)
                    val cellW = (gw * 0.92f) / cols
                    val rowH = gh * 0.10f
                    val specW = cellW * 0.72f
                    for (r in 0 until rows) {
                        val ry = py - gh * (0.20f + r * 0.155f)
                        for (c in 0 until cols) {
                            propFillPaint.color = (crowdAInt shl 24) or crowdPaletteRgb[(c * 3 + r * 5 + p.colorIndex) % crowdPaletteRgb.size]
                            val bob = if ((c + r) % 3 == 0) wave * (0.6f + (r % 2) * 0.4f) else 0f
                            val sx = px - gw * 0.46f + c * cellW
                            nc.drawRect(sx, ry + bob, sx + specW, ry + bob + rowH, propFillPaint)
                        }
                    }
                } else {
                    val rowH = gh * 0.10f
                    for (r in 0 until rows) {
                        val ry = py - gh * (0.20f + r * 0.155f)
                        propFillPaint.color = baseStripInt
                        nc.drawRect(px - gw * 0.46f, ry, px + gw * 0.46f, ry + rowH, propFillPaint)
                        propFillPaint.color = (midAInt shl 24) or crowdPaletteRgb[(r * 2 + p.colorIndex) % crowdPaletteRgb.size]
                        nc.drawRect(px - gw * 0.36f, ry, px - gw * 0.08f, ry + rowH, propFillPaint)
                        propFillPaint.color = (midAInt shl 24) or crowdPaletteRgb[(r * 3 + 1 + p.colorIndex) % crowdPaletteRgb.size]
                        nc.drawRect(px + gw * 0.08f, ry, px + gw * 0.36f, ry + rowH, propFillPaint)
                    }
                }

                propFillPaint.color = 0xFF475569.toInt()
                nc.drawRect(px - gw * 0.48f, py - gh * 1.03f, px - gw * 0.48f + colW, py, propFillPaint)
                nc.drawRect(px + gw * 0.45f, py - gh * 1.03f, px + gw * 0.45f + colW, py, propFillPaint)
                if (gw > 56f) {
                    propStrokePaint.color = 0xFF64748B.toInt()
                    propStrokePaint.strokeWidth = 1.6f
                    nc.drawLine(px - gw * 0.48f, py - gh * 0.98f, px - gw * 0.36f, py - gh * 0.68f, propStrokePaint)
                    nc.drawLine(px + gw * 0.48f, py - gh * 0.98f, px + gw * 0.36f, py - gh * 0.68f, propStrokePaint)
                }
                statsOut[0] += 3 + rows; statsOut[1] += 12 + rows * 4
            }

            SceneryKind.GA_BANK -> {
                val gw = (24f * s).coerceIn(8f, 360f); val gh = (5.2f * s).coerceIn(3f, 82f)
                val dots = if (quality == GraphicsQuality.LOW) 4 else 10
                val dotR = (gh * 0.16f).coerceIn(1.5f, 6f)
                propFillPaint.color = if (atm.isNight) 0xFF192B1F.toInt() else 0xFF2E6135.toInt()
                nc.drawRect(px - gw * 0.5f, py - gh, px + gw * 0.5f, py, propFillPaint)
                for (d in 0 until dots) {
                    val dx = px - gw * 0.44f + (d.toFloat() / dots) * gw * 0.88f
                    propFillPaint.color = crowdPaletteArgb[(d + p.colorIndex) % crowdPaletteArgb.size]
                    nc.drawCircle(dx, py - gh * (0.35f + (d % 2) * 0.35f), dotR, propFillPaint)
                }
                statsOut[0] += 2; statsOut[1] += 4
            }

            SceneryKind.PIT_BUILDING -> {
                val bw = (18f * s).coerceIn(8f, 320f); val bh = (9.5f * s).coerceIn(5f, 175f)
                propFillPaint.color = 0xFF1B2330.toInt()
                nc.drawRect(px - bw * 0.5f, py - bh, px + bw * 0.5f, py, propFillPaint)
                propFillPaint.color = if (atm.floodlightsOn) 0xFF3A6B94.toInt() else 0x9460A5FA.toInt()
                nc.drawRect(px - bw * 0.46f, py - bh * 0.84f, px + bw * 0.46f, py - bh * 0.50f, propFillPaint)
                propFillPaint.color = 0xD900E5FF.toInt()
                nc.drawRect(px - bw * 0.5f, py - bh * 0.46f, px + bw * 0.5f, py - bh * 0.41f, propFillPaint)
                propFillPaint.color = 0xFFCBD5E1.toInt()
                nc.drawRect(px - bw * 0.54f, py - bh * 1.08f, px + bw * 0.54f, py - bh * 0.98f, propFillPaint)
                statsOut[0] += 4; statsOut[1] += 8
            }

            SceneryKind.GARAGE_DOOR -> {
                val gw = (6.8f * s).coerceIn(4f, 110f); val gh = (3.8f * s).coerceIn(3f, 68f)
                propFillPaint.color = 0xFF0F141B.toInt()
                nc.drawRect(px - gw * 0.5f, py - gh, px + gw * 0.5f, py, propFillPaint)
                propFillPaint.color = sponsors.getOrElse(p.colorIndex) { 0xFFE11D2EL }.toInt()
                nc.drawRect(px - gw * 0.5f, py - gh * 1.12f, px + gw * 0.5f, py - gh * 0.94f, propFillPaint)
                if (atm.floodlightsOn) {
                    propFillPaint.color = 0x55FFF3C4
                    nc.drawRect(px - gw * 0.38f, py - gh * 0.85f, px + gw * 0.38f, py, propFillPaint)
                }
                statsOut[0] += 3; statsOut[1] += 6
            }

            SceneryKind.RACE_CONTROL -> {
                val w = (10f * s).coerceIn(6f, 180f); val h = (19f * s).coerceIn(10f, 320f)
                propFillPaint.color = 0xFF1F2735.toInt()
                nc.drawRect(px - w * 0.42f, py - h, px + w * 0.42f, py, propFillPaint)
                propFillPaint.color = if (atm.floodlightsOn) 0xCCFFE5A3.toInt() else 0xAA7DD3FC.toInt()
                nc.drawRect(px - w * 0.58f, py - h * 0.88f, px + w * 0.58f, py - h * 0.70f, propFillPaint)
                nc.drawRect(px - w * 0.50f, py - h * 0.62f, px + w * 0.50f, py - h * 0.50f, propFillPaint)
                propFillPaint.color = 0xFFFF2A2A.toInt()
                nc.drawRect(px - w * 0.6f, py - h * 0.94f, px + w * 0.6f, py - h * 0.90f, propFillPaint)
                statsOut[0] += 4; statsOut[1] += 8
            }

            SceneryKind.BRIDGE -> {
                val gw = (19.5f * s).coerceIn(24f, 960f); val gh = (8.2f * s).coerceIn(12f, 300f)
                propFillPaint.color = 0xFF2B3442.toInt()
                nc.drawRect(px - gw * 0.52f, py - gh, px - gw * 0.46f, py, propFillPaint)
                nc.drawRect(px + gw * 0.46f, py - gh, px + gw * 0.52f, py, propFillPaint)
                propFillPaint.color = 0xFFE2E8F0.toInt()
                nc.drawRect(px - gw * 0.54f, py - gh, px + gw * 0.54f, py - gh * 0.78f, propFillPaint)
                propFillPaint.color = 0xFF00E5FF.toInt()
                nc.drawRect(px - gw * 0.54f, py - gh * 0.82f, px + gw * 0.54f, py - gh * 0.77f, propFillPaint)
                statsOut[0] += 4; statsOut[1] += 8
            }

            SceneryKind.LED_SCREEN -> {
                val bw = (9.5f * s).coerceIn(6f, 160f); val bh = (4.8f * s).coerceIn(4f, 88f)
                propFillPaint.color = 0xFF202833.toInt()
                nc.drawRect(px - bw * 0.08f, py - bh * 1.25f, px + bw * 0.08f, py, propFillPaint)
                if (atm.floodlightsOn) {
                    propFillPaint.color = 0x2800E5FF
                    nc.drawRect(px - bw * 0.56f, py - bh * 2.08f, px + bw * 0.56f, py - bh * 0.92f, propFillPaint)
                }
                propFillPaint.color = 0xFF090D14.toInt()
                nc.drawRect(px - bw * 0.5f, py - bh * 2.0f, px + bw * 0.5f, py - bh, propFillPaint)
                val bannerImg = if (bw > 28f) TrackTextureCache.getLedBannerImageBitmap() else null
                val ab = bannerImg?.asAndroidBitmap()
                if (ab != null && !ab.isRecycled) {
                    srcRect.set(0, 0, ab.width, ab.height)
                    val dl = (px - bw * 0.48f).toInt()
                    val dt = (py - bh * 1.96f).toInt()
                    dstRect.set(dl, dt, dl + (bw * 0.96f).toInt().coerceAtLeast(1), dt + (bh * 0.24f).toInt().coerceAtLeast(1))
                    nc.drawBitmap(ab, srcRect, dstRect, null)
                } else {
                    propFillPaint.color = 0xFF00E5FF.toInt()
                    nc.drawRect(px - bw * 0.46f, py - bh * 1.92f, px + bw * 0.46f, py - bh * 1.82f, propFillPaint)
                }
                if (bw > 42f) {
                    signPaint.textSize = (bh * 0.26f).coerceIn(8f, 20f)
                    signPaint.color = android.graphics.Color.WHITE
                    nc.drawText(lapLabel, px, py - bh * 1.46f, signPaint)
                    nc.drawText(leaderLabel, px, py - bh * 1.14f, signPaint)
                }
                statsOut[0] += 4; statsOut[1] += 8
            }

            SceneryKind.PARKING_LOT -> {
                val lw = (24f * s).coerceIn(10f, 280f); val lh = (3.4f * s).coerceIn(2f, 48f)
                propFillPaint.color = 0xFF252A33.toInt()
                nc.drawRect(px - lw * 0.5f, py - lh, px + lw * 0.5f, py, propFillPaint)
                propStrokePaint.color = 0x44FFFFFF
                propStrokePaint.strokeWidth = 1f
                nc.drawLine(px - lw * 0.48f, py - lh * 0.5f, px + lw * 0.48f, py - lh * 0.5f, propStrokePaint)
                val carCount = if (quality == GraphicsQuality.ULTRA) 7 else 5
                for (c in 0 until carCount) {
                    val cx = px - lw * 0.44f + c * (lw * 0.88f / carCount)
                    val idxCol = (c * 2 + p.colorIndex) % crowdPaletteArgb.size
                    propFillPaint.color = crowdPaletteArgb[idxCol]
                    nc.drawRect(cx, py - lh * 0.84f, cx + lw * 0.085f, py - lh * 0.54f, propFillPaint)
                    propFillPaint.color = crowdPaletteAlpha85[idxCol]
                    nc.drawRect(cx + lw * 0.02f, py - lh * 0.40f, cx + lw * 0.105f, py - lh * 0.10f, propFillPaint)
                }
                if (atm.floodlightsOn) {
                    propFillPaint.color = 0x20FFF3C4
                    ovalRect.set(px - lw * 0.5f, py - lh * 1.25f, px + lw * 0.5f, py - lh * 0.05f)
                    nc.drawOval(ovalRect, propFillPaint)
                }
                statsOut[0] += 3; statsOut[1] += 6
            }

            SceneryKind.TYRE_WALL -> {
                val w = (3.4f * s).coerceIn(4f, 68f); val h = (1.35f * s).coerceIn(2f, 26f)
                propFillPaint.color = if (p.colorIndex == 0) 0xFF14181F.toInt() else 0xFFE11D2E.toInt()
                nc.drawRect(px - w * 0.5f, py - h, px + w * 0.5f, py, propFillPaint)
                propFillPaint.color = 0xFF282E3A.toInt()
                nc.drawRect(px - w * 0.5f, py - h * 0.5f, px + w * 0.5f, py - h * 0.36f, propFillPaint)
                statsOut[0] += 2; statsOut[1] += 4
            }

            SceneryKind.CATCH_FENCE -> {
                val fh = (3.8f * s).coerceIn(4f, 74f)
                propStrokePaint.color = 0xBF94A3B8.toInt()
                propStrokePaint.strokeWidth = (s * 0.14f).coerceIn(1f, 3.2f)
                nc.drawLine(px, py, px, py - fh, propStrokePaint)
                propStrokePaint.color = 0x66CBD5E1
                propStrokePaint.strokeWidth = 1f
                nc.drawLine(px - fh * 0.5f, py - fh * 0.85f, px + fh * 0.5f, py - fh * 0.85f, propStrokePaint)
                statsOut[0] += 2; statsOut[1] += 2
            }

            SceneryKind.MARSHAL_POST -> {
                val w = (3.0f * s).coerceIn(3f, 52f); val h = (3.6f * s).coerceIn(4f, 62f)
                propFillPaint.color = 0xFF334155.toInt()
                nc.drawRect(px - w * 0.5f, py - h, px + w * 0.5f, py, propFillPaint)
                propFillPaint.color = 0xFFFACC15.toInt()
                nc.drawRect(px - w * 0.56f, py - h * 1.1f, px + w * 0.56f, py - h * 0.88f, propFillPaint)
                statsOut[0] += 2; statsOut[1] += 4
            }

            SceneryKind.FLAG_POINT -> {
                val h = (4.8f * s).coerceIn(5f, 92f)
                val wave = sin(timeSec * 6.5f + p.sampleIndex) * (h * 0.14f)
                propStrokePaint.color = 0xFFE2E8F0.toInt()
                propStrokePaint.strokeWidth = 2f
                nc.drawLine(px, py, px, py - h, propStrokePaint)
                flagPath.reset()
                flagPath.moveTo(px, py - h)
                flagPath.lineTo(px + h * 0.44f, py - h * 0.88f + wave)
                flagPath.lineTo(px + h * 0.36f, py - h * 0.64f + wave * 0.8f)
                flagPath.lineTo(px, py - h * 0.68f)
                flagPath.close()
                propFillPaint.color = sponsors.getOrElse(p.colorIndex) { 0xFF00E5FFL }.toInt()
                nc.drawPath(flagPath, propFillPaint)
                statsOut[0] += 2; statsOut[1] += 3
            }

            SceneryKind.TV_TOWER -> {
                val h = (8.6f * s).coerceIn(6f, 160f); val w = h * 0.28f
                propStrokePaint.color = 0xFF64748B.toInt()
                propStrokePaint.strokeWidth = 2.4f
                nc.drawLine(px, py, px, py - h, propStrokePaint)
                propFillPaint.color = 0xFF1E293B.toInt()
                nc.drawRect(px - w * 0.6f, py - h, px + w * 0.6f, py - h + w * 0.9f, propFillPaint)
                propFillPaint.color = 0xFFFF2A2A.toInt()
                nc.drawCircle(px + w * 0.35f, py - h + w * 0.3f, (w * 0.14f).coerceIn(1.5f, 4f), propFillPaint)
                statsOut[0] += 3; statsOut[1] += 4
            }

            SceneryKind.DISTANCE_MARKER -> {
                val w = (2.4f * s).coerceIn(4f, 46f); val h = (1.5f * s).coerceIn(3f, 28f)
                propFillPaint.color = 0xFF0F172A.toInt()
                nc.drawRect(px - w * 0.5f, py - h * 1.35f, px + w * 0.5f, py - h * 0.35f, propFillPaint)
                propFillPaint.color = 0xFFF8FAFC.toInt()
                nc.drawRect(px - w * 0.46f, py - h * 1.31f, px + w * 0.46f, py - h * 0.47f, propFillPaint)
                if (w > 18f) {
                    signPaint.textSize = (h * 0.62f).coerceIn(7f, 18f)
                    signPaint.color = android.graphics.Color.BLACK
                    nc.drawText(p.label, px, py - h * 0.68f, signPaint)
                }
                statsOut[0] += 2; statsOut[1] += 4
            }

            SceneryKind.CORNER_SIGN -> {
                val w = (2.8f * s).coerceIn(4f, 52f); val h = (1.6f * s).coerceIn(3f, 30f)
                propFillPaint.color = 0xFFE11D2E.toInt()
                nc.drawRect(px - w * 0.5f, py - h * 1.4f, px + w * 0.5f, py - h * 0.4f, propFillPaint)
                if (w > 18f) {
                    signPaint.textSize = (h * 0.64f).coerceIn(7f, 18f)
                    signPaint.color = android.graphics.Color.WHITE
                    nc.drawText(p.label, px, py - h * 0.72f, signPaint)
                }
                statsOut[0] += 1; statsOut[1] += 2
            }

            SceneryKind.DRS_SIGN -> {
                val w = (3.4f * s).coerceIn(5f, 64f); val h = (1.8f * s).coerceIn(3f, 34f)
                propFillPaint.color = 0xFF22C55E.toInt()
                nc.drawRect(px - w * 0.5f, py - h * 1.55f, px + w * 0.5f, py - h * 0.55f, propFillPaint)
                if (w > 18f) {
                    signPaint.textSize = (h * 0.58f).coerceIn(7f, 18f)
                    signPaint.color = android.graphics.Color.BLACK
                    nc.drawText("DRS", px, py - h * 0.85f, signPaint)
                }
                statsOut[0] += 1; statsOut[1] += 2
            }

            SceneryKind.BILLBOARD -> {
                val bw = (4.8f * s).coerceIn(4f, 82f); val bh = (1.75f * s).coerceIn(2f, 32f)
                val sponsorArgb = sponsors.getOrElse(p.colorIndex) { 0xFF00E5FFL }
                val colInt = sponsorArgb.toInt()
                if (atm.floodlightsOn) {
                    propFillPaint.color = (0x47 shl 24) or (colInt and 0x00FFFFFF)
                    nc.drawRect(px - bw * 0.58f, py - bh * 1.65f, px + bw * 0.58f, py - bh * 0.33f, propFillPaint)
                }
                val bmpImg = if (bw > 24f) TrackTextureCache.getBillboardImageBitmap(p.colorIndex, sponsorArgb) else null
                val ab = bmpImg?.asAndroidBitmap()
                if (ab != null && !ab.isRecycled) {
                    srcRect.set(0, 0, ab.width, ab.height)
                    val dl = (px - bw * 0.5f).toInt()
                    val dt = (py - bh * 1.5f).toInt()
                    dstRect.set(dl, dt, dl + bw.toInt().coerceAtLeast(1), dt + bh.toInt().coerceAtLeast(1))
                    nc.drawBitmap(ab, srcRect, dstRect, null)
                } else {
                    propFillPaint.color = colInt
                    nc.drawRect(px - bw * 0.5f, py - bh * 1.5f, px + bw * 0.5f, py - bh * 0.5f, propFillPaint)
                    propFillPaint.color = 0xDDFFFFFF.toInt()
                    nc.drawRect(px - bw * 0.36f, py - bh * 1.12f, px + bw * 0.36f, py - bh * 0.90f, propFillPaint)
                }
                statsOut[0] += 2; statsOut[1] += 4
            }

            SceneryKind.FLOODLIGHT -> {
                val lh = (15.5f * s).coerceIn(6f, 270f)
                propStrokePaint.color = 0xFF475569.toInt()
                propStrokePaint.strokeWidth = (s * 0.34f).coerceIn(1.5f, 6f)
                nc.drawLine(px, py, px, py - lh, propStrokePaint)
                propFillPaint.color = 0xFFCBD5E1.toInt()
                nc.drawRect(px - lh * 0.2f, py - lh, px + lh * 0.2f, py - lh * 0.89f, propFillPaint)
                if (atm.floodlightsOn) {
                    val dir = if (p.lateralOffset >= 0f) -1f else 1f
                    conePath.reset()
                    conePath.moveTo(px - lh * 0.16f, py - lh * 0.90f)
                    conePath.lineTo(px + lh * 0.16f, py - lh * 0.90f)
                    conePath.lineTo(px + dir * lh * 0.62f, py + lh * 0.04f)
                    conePath.lineTo(px + dir * lh * 0.05f, py + lh * 0.04f)
                    conePath.close()
                    propFillPaint.color = 0x16FFF6D6
                    nc.drawPath(conePath, propFillPaint)
                    propFillPaint.color = 0x18FFF3C4
                    ovalRect.set(px + dir * lh * 0.04f - lh * 0.42f, py - lh * 0.14f, px + dir * lh * 0.04f + lh * 0.42f, py + lh * 0.12f)
                    nc.drawOval(ovalRect, propFillPaint)
                    if (quality.postFxEnabled) {
                        val r = (lh * 0.66f).coerceIn(12f, 165f)
                        val fCy = py - lh * 0.96f
                        val scaleRatio = r / FLOOD_BRUSH_RADIUS
                        nc.save()
                        nc.translate(px, fCy)
                        nc.scale(scaleRatio, scaleRatio)
                        nc.drawCircle(0f, 0f, FLOOD_BRUSH_RADIUS, floodGlowPaint)
                        nc.restore()
                    } else {
                        propFillPaint.color = 0xCCFFF8DC.toInt()
                        nc.drawCircle(px, py - lh * 0.96f, (lh * 0.14f).coerceIn(3f, 16f), propFillPaint)
                    }
                }
                statsOut[0] += 4; statsOut[1] += 7
            }

            SceneryKind.GANTRY -> {
                val gw = (18.0f * s).coerceIn(22f, 940f); val gh = (7.4f * s).coerceIn(12f, 290f)
                propFillPaint.color = 0xFF1F2937.toInt()
                nc.drawRect(px - gw * 0.5f, py - gh, px - gw * 0.44f, py, propFillPaint)
                nc.drawRect(px + gw * 0.44f, py - gh, px + gw * 0.5f, py, propFillPaint)
                propFillPaint.color = 0xFF0E1116.toInt()
                nc.drawRect(px - gw * 0.52f, py - gh, px + gw * 0.52f, py - gh * 0.75f, propFillPaint)
                propFillPaint.color = 0xFFFF2A2A.toInt()
                nc.drawRect(px - gw * 0.52f, py - gh * 0.77f, px + gw * 0.52f, py - gh * 0.72f, propFillPaint)
                for (l in 0..4) {
                    val lx = px - gw * 0.22f + l * (gw * 0.11f)
                    val cInt = when {
                        phase == RacePhase.COUNTDOWN && l < lights -> 0xFFFF1E1E.toInt()
                        phase == RacePhase.GO -> 0xFF22C55E.toInt()
                        else -> 0xFF2A2F3A.toInt()
                    }
                    if ((phase == RacePhase.COUNTDOWN && l < lights) || phase == RacePhase.GO) {
                        propFillPaint.color = (0x59 shl 24) or (cInt and 0x00FFFFFF)
                        nc.drawCircle(lx, py - gh * 0.88f, (gh * 0.11f).coerceIn(4f, 22f), propFillPaint)
                    }
                    propFillPaint.color = cInt
                    nc.drawCircle(lx, py - gh * 0.88f, (gh * 0.065f).coerceIn(2f, 12f), propFillPaint)
                }
                statsOut[0] += 9; statsOut[1] += 18
            }
        }
    }
}
