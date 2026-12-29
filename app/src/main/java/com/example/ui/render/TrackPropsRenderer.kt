package com.example.ui.render

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.example.game.AtmosphereProfile
import com.example.game.GraphicsQuality
import com.example.game.RacePhase
import com.example.game.track.SceneryKind
import com.example.game.track.SceneryProp
import com.example.game.track.TrackGenerator
import kotlin.math.sin

/**
 * Modular renderer for Stage 2 trackside props: pit building & glass facade, race control tower,
 * garage doors, overhead bridges, multi-tier grandstands with animated crowd, waving flags,
 * LED screens, marshal posts, TV towers, 100/50 braking markers, corner & DRS signs,
 * tyre walls, catch fences, parking lots, hay bales, rocks, bushes, and 3 tree variants.
 */
object TrackPropsRenderer {
    private val triPath = Path()
    private val flagPath = Path()
    private val conePath = Path()
    private val crowdPalette = arrayOf(
        Color(0xFFE11D2E), Color(0xFF00E5FF), Color(0xFFFACC15),
        Color(0xFFF8FAFC), Color(0xFF22C55E), Color(0xFFFB923C), Color(0xFF9333EA)
    )
    private val crowdPaletteRgb = intArrayOf(
        0xE11D2E, 0x00E5FF, 0xFACC15, 0xF8FAFC, 0x22C55E, 0xFB923C, 0x9333EA
    )
    private val propFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val signPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val floodColorStops = listOf(Color(0xDDFFF8DC), Color(0x44FFE5A3), Color.Transparent)
    private var cachedFloodGlow: Brush? = null
    private var cachedFloodRadius = -1f
    private var cachedFloodCx = Float.NaN
    private var cachedFloodCy = Float.NaN
    private val crowdRowDayInt = 0xFF475569.toInt()
    private val crowdRowNightInt = 0xC6334155.toInt()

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
        fogDensity: Float = 0.0068f
    ) {
        val buckets = track.sceneryBySample
        if (idx !in buckets.indices) return
        val bucket = buckets[idx]
        if (bucket.isEmpty()) return
        val treeStride = quality.treeStride
        for (pIndex in bucket.indices) {
            val p = bucket[pIndex]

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
            drawSingleProp(scope, p, px, py, s, atm, sponsors, quality, phase, lights, timeSec, leaderLabel, lapLabel, statsOut, fogAmt)
        }
    }

    private fun drawSingleProp(
        scope: DrawScope, p: SceneryProp, px: Float, py: Float, s: Float,
        atm: AtmosphereProfile, sponsors: List<Long>, quality: GraphicsQuality,
        phase: RacePhase, lights: Int, timeSec: Float,
        leaderLabel: String, lapLabel: String, statsOut: IntArray,
        fogAmt: Float
    ) {
        with(scope) {
            when (p.kind) {
                SceneryKind.TREE_PINE -> {
                    val h = (9.2f * p.scale * s).coerceIn(4f, 240f)
                    val w = h * 0.56f
                    val sway = if (quality != GraphicsQuality.LOW && s > 0.35f) sin(timeSec * 1.4f + p.sampleIndex) * (w * 0.06f) else 0f
                    drawOval(Color(0x38000000), Offset(px - w * 0.5f, py - h * 0.06f), Size(w, h * 0.14f))
                    drawRect(Color(SkyEnvironmentCache.blendWithFog(0xFF423022L, atm.fogArgb, fogAmt)), Offset(px - w * 0.08f, py - h * 0.28f), Size(w * 0.16f, h * 0.28f))
                    val c1Raw = if (atm.isNight) 0xFF102A1BL else 0xFF184D28L
                    val c2Raw = if (atm.isNight) 0xFF163624L else 0xFF216434L
                    val c1 = Color(SkyEnvironmentCache.blendWithFog(c1Raw, atm.fogArgb, fogAmt))
                    val c2 = Color(SkyEnvironmentCache.blendWithFog(c2Raw, atm.fogArgb, fogAmt))
                    triPath.reset()
                    triPath.moveTo(px + sway, py - h)
                    triPath.lineTo(px - w * 0.45f, py - h * 0.34f)
                    triPath.lineTo(px + w * 0.45f, py - h * 0.34f)
                    triPath.close()
                    drawPath(triPath, c1)
                    triPath.reset()
                    triPath.moveTo(px + sway * 0.7f, py - h * 0.86f)
                    triPath.lineTo(px - w * 0.54f, py - h * 0.24f)
                    triPath.lineTo(px + w * 0.54f, py - h * 0.24f)
                    triPath.close()
                    drawPath(triPath, c2)
                    statsOut[0] += 4; statsOut[1] += 6
                }

                SceneryKind.TREE_OAK -> {
                    val h = (7.8f * p.scale * s).coerceIn(4f, 210f)
                    val w = h * 0.72f
                    val sway = if (quality != GraphicsQuality.LOW && s > 0.35f) sin(timeSec * 1.25f + p.sampleIndex * 0.7f) * (w * 0.05f) else 0f
                    drawOval(Color(0x38000000), Offset(px - w * 0.48f, py - h * 0.07f), Size(w * 0.96f, h * 0.16f))
                    drawRect(Color(SkyEnvironmentCache.blendWithFog(0xFF4B3728L, atm.fogArgb, fogAmt)), Offset(px - w * 0.09f, py - h * 0.38f), Size(w * 0.18f, h * 0.38f))
                    val shadeRaw = if (atm.isNight) 0xFF14311EL else if (p.colorIndex == 0) 0xFF266C36L else 0xFF33783AL
                    val hiRaw = if (atm.isNight) 0xFF1D4029L else 0xFF489448L
                    val shade = Color(SkyEnvironmentCache.blendWithFog(shadeRaw, atm.fogArgb, fogAmt))
                    val hi = Color(SkyEnvironmentCache.blendWithFog(hiRaw, atm.fogArgb, fogAmt))
                    drawCircle(shade, w * 0.44f, Offset(px + sway, py - h * 0.68f))
                    drawCircle(hi, w * 0.32f, Offset(px - w * 0.18f + sway, py - h * 0.76f))
                    statsOut[0] += 4; statsOut[1] += 8
                }

                SceneryKind.TREE_CYPRESS -> {
                    val h = (10.5f * p.scale * s).coerceIn(5f, 260f)
                    val w = h * 0.24f
                    val sway = if (quality != GraphicsQuality.LOW && s > 0.35f) sin(timeSec * 1.6f + p.sampleIndex * 1.1f) * (w * 0.16f) else 0f
                    drawOval(Color(0x34000000), Offset(px - w * 0.7f, py - h * 0.05f), Size(w * 1.4f, h * 0.12f))
                    drawRect(Color(SkyEnvironmentCache.blendWithFog(0xFF3E2D20L, atm.fogArgb, fogAmt)), Offset(px - w * 0.2f, py - h * 0.18f), Size(w * 0.4f, h * 0.18f))
                    val cRaw = if (atm.isNight) 0xFF10281BL else 0xFF1F542EL
                    drawOval(Color(SkyEnvironmentCache.blendWithFog(cRaw, atm.fogArgb, fogAmt)), Offset(px - w * 0.55f + sway, py - h), Size(w * 1.1f, h * 0.86f))
                    statsOut[0] += 3; statsOut[1] += 6
                }

                SceneryKind.BUSH -> {
                    val r = (1.1f * p.scale * s).coerceIn(2f, 28f)
                    val cRaw = if (atm.isNight) 0xFF132D1BL else 0xFF2A6D38L
                    drawOval(Color(SkyEnvironmentCache.blendWithFog(cRaw, atm.fogArgb, fogAmt)), Offset(px - r * 1.3f, py - r * 1.1f), Size(r * 2.6f, r * 1.1f))
                    statsOut[0] += 1; statsOut[1] += 2
                }

                SceneryKind.ROCK -> {
                    val r = (1.2f * p.scale * s).coerceIn(2f, 26f)
                    val cRaw = if (atm.isNight) 0xFF2A313DL else 0xFF6B7280L
                    drawOval(Color(SkyEnvironmentCache.blendWithFog(cRaw, atm.fogArgb, fogAmt)), Offset(px - r * 1.2f, py - r * 0.8f), Size(r * 2.4f, r * 0.85f))
                    statsOut[0] += 1; statsOut[1] += 2
                }

                SceneryKind.HAY_BALE -> {
                    val w = (2.2f * s).coerceIn(3f, 44f); val h = (1.1f * s).coerceIn(2f, 22f)
                    drawRect(if (atm.isNight) Color(0xFF624D22) else Color(0xFFD6A844), Offset(px - w * 0.5f, py - h), Size(w, h))
                    drawRect(Color(0xFF8C6924), Offset(px - w * 0.5f, py - h * 0.52f), Size(w, h * 0.12f))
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

                    drawIntoCanvas { canvas ->
                        val nc = canvas.nativeCanvas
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
                    }
                    if (gw > 56f) {
                        drawLine(Color(0xFF64748B), Offset(px - gw * 0.48f, py - gh * 0.98f), Offset(px - gw * 0.36f, py - gh * 0.68f), 1.6f)
                        drawLine(Color(0xFF64748B), Offset(px + gw * 0.48f, py - gh * 0.98f), Offset(px + gw * 0.36f, py - gh * 0.68f), 1.6f)
                    }
                    statsOut[0] += 3 + rows; statsOut[1] += 12 + rows * 4
                }

                SceneryKind.GA_BANK -> {
                    val gw = (24f * s).coerceIn(8f, 360f); val gh = (5.2f * s).coerceIn(3f, 82f)
                    val dots = if (quality == GraphicsQuality.LOW) 4 else 10
                    val dotR = (gh * 0.16f).coerceIn(1.5f, 6f)
                    drawIntoCanvas { canvas ->
                        val nc = canvas.nativeCanvas
                        propFillPaint.color = if (atm.isNight) 0xFF192B1F.toInt() else 0xFF2E6135.toInt()
                        nc.drawRect(px - gw * 0.5f, py - gh, px + gw * 0.5f, py, propFillPaint)
                        for (d in 0 until dots) {
                            val dx = px - gw * 0.44f + (d.toFloat() / dots) * gw * 0.88f
                            propFillPaint.color = (0xFF shl 24) or crowdPaletteRgb[(d + p.colorIndex) % crowdPaletteRgb.size]
                            nc.drawCircle(dx, py - gh * (0.35f + (d % 2) * 0.35f), dotR, propFillPaint)
                        }
                    }
                    statsOut[0] += 2; statsOut[1] += 4
                }

                SceneryKind.PIT_BUILDING -> {
                    val bw = (18f * s).coerceIn(8f, 320f); val bh = (9.5f * s).coerceIn(5f, 175f)
                    drawRect(Color(0xFF1B2330), Offset(px - bw * 0.5f, py - bh), Size(bw, bh))
                    // Upper glass hospitality facade
                    val glassCol = if (atm.floodlightsOn) Color(0xFF3A6B94) else Color(0xFF60A5FA).copy(alpha = 0.58f)
                    drawRect(glassCol, Offset(px - bw * 0.46f, py - bh * 0.84f), Size(bw * 0.92f, bh * 0.34f))
                    // Glowing horizontal telemetry stripe
                    drawRect(Color(0xFF00E5FF).copy(alpha = 0.85f), Offset(px - bw * 0.5f, py - bh * 0.46f), Size(bw, bh * 0.05f))
                    // Roof terrace overhang
                    drawRect(Color(0xFFCBD5E1), Offset(px - bw * 0.54f, py - bh * 1.08f), Size(bw * 1.08f, bh * 0.1f))
                    statsOut[0] += 4; statsOut[1] += 8
                }

                SceneryKind.GARAGE_DOOR -> {
                    val gw = (6.8f * s).coerceIn(4f, 110f); val gh = (3.8f * s).coerceIn(3f, 68f)
                    drawRect(Color(0xFF0F141B), Offset(px - gw * 0.5f, py - gh), Size(gw, gh))
                    drawRect(Color(sponsors.getOrElse(p.colorIndex) { 0xFFE11D2EL }), Offset(px - gw * 0.5f, py - gh * 1.12f), Size(gw, gh * 0.18f))
                    if (atm.floodlightsOn) {
                        drawRect(Color(0x55FFF3C4), Offset(px - gw * 0.38f, py - gh * 0.85f), Size(gw * 0.76f, gh * 0.85f))
                    }
                    statsOut[0] += 3; statsOut[1] += 6
                }

                SceneryKind.RACE_CONTROL -> {
                    val w = (10f * s).coerceIn(6f, 180f); val h = (19f * s).coerceIn(10f, 320f)
                    drawRect(Color(0xFF1F2735), Offset(px - w * 0.42f, py - h), Size(w * 0.84f, h))
                    val winCol = if (atm.floodlightsOn) Color(0xCCFFE5A3) else Color(0xAA7DD3FC)
                    drawRect(winCol, Offset(px - w * 0.58f, py - h * 0.88f), Size(w * 1.16f, h * 0.18f))
                    drawRect(winCol, Offset(px - w * 0.50f, py - h * 0.62f), Size(w, h * 0.12f))
                    drawRect(Color(0xFFFF2A2A), Offset(px - w * 0.6f, py - h * 0.94f), Size(w * 1.2f, h * 0.04f))
                    statsOut[0] += 4; statsOut[1] += 8
                }

                SceneryKind.BRIDGE -> {
                    val gw = (19.5f * s).coerceIn(24f, 960f); val gh = (8.2f * s).coerceIn(12f, 300f)
                    drawRect(Color(0xFF2B3442), Offset(px - gw * 0.52f, py - gh), Size(gw * 0.06f, gh))
                    drawRect(Color(0xFF2B3442), Offset(px + gw * 0.46f, py - gh), Size(gw * 0.06f, gh))
                    drawRect(Color(0xFFE2E8F0), Offset(px - gw * 0.54f, py - gh), Size(gw * 1.08f, gh * 0.22f))
                    drawRect(Color(0xFF00E5FF), Offset(px - gw * 0.54f, py - gh * 0.82f), Size(gw * 1.08f, gh * 0.05f))
                    statsOut[0] += 4; statsOut[1] += 8
                }

                SceneryKind.LED_SCREEN -> {
                    val bw = (9.5f * s).coerceIn(6f, 160f); val bh = (4.8f * s).coerceIn(4f, 88f)
                    drawRect(Color(0xFF202833), Offset(px - bw * 0.08f, py - bh * 1.25f), Size(bw * 0.16f, bh * 1.25f))
                    if (atm.floodlightsOn) {
                        drawRect(Color(0x2800E5FF), Offset(px - bw * 0.56f, py - bh * 2.08f), Size(bw * 1.12f, bh * 1.16f))
                    }
                    drawRect(Color(0xFF090D14), Offset(px - bw * 0.5f, py - bh * 2.0f), Size(bw, bh))
                    val bannerImg = if (bw > 28f) TrackTextureCache.getLedBannerImageBitmap() else null
                    if (bannerImg != null) {
                        drawImage(
                            image = bannerImg,
                            srcOffset = IntOffset.Zero,
                            srcSize = IntSize(bannerImg.width, bannerImg.height),
                            dstOffset = IntOffset((px - bw * 0.48f).toInt(), (py - bh * 1.96f).toInt()),
                            dstSize = IntSize((bw * 0.96f).toInt().coerceAtLeast(1), (bh * 0.24f).toInt().coerceAtLeast(1))
                        )
                    } else {
                        drawRect(Color(0xFF00E5FF), Offset(px - bw * 0.46f, py - bh * 1.92f), Size(bw * 0.92f, bh * 0.10f))
                    }
                    if (bw > 42f) {
                        signPaint.textSize = (bh * 0.26f).coerceIn(8f, 20f)
                        signPaint.color = android.graphics.Color.WHITE
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.drawText(lapLabel, px, py - bh * 1.46f, signPaint)
                            canvas.nativeCanvas.drawText(leaderLabel, px, py - bh * 1.14f, signPaint)
                        }
                    }
                    statsOut[0] += 4; statsOut[1] += 8
                }

                SceneryKind.PARKING_LOT -> {
                    val lw = (24f * s).coerceIn(10f, 280f); val lh = (3.4f * s).coerceIn(2f, 48f)
                    drawRect(Color(0xFF252A33), Offset(px - lw * 0.5f, py - lh), Size(lw, lh))
                    drawLine(Color(0x44FFFFFF), Offset(px - lw * 0.48f, py - lh * 0.5f), Offset(px + lw * 0.48f, py - lh * 0.5f), 1f)
                    val carCount = if (quality == GraphicsQuality.ULTRA) 7 else 5
                    for (c in 0 until carCount) {
                        val cx = px - lw * 0.44f + c * (lw * 0.88f / carCount)
                        val bodyCol = crowdPalette[(c * 2 + p.colorIndex) % crowdPalette.size]
                        drawRect(bodyCol, Offset(cx, py - lh * 0.84f), Size(lw * 0.085f, lh * 0.30f))
                        drawRect(bodyCol.copy(alpha = 0.85f), Offset(cx + lw * 0.02f, py - lh * 0.40f), Size(lw * 0.085f, lh * 0.30f))
                    }
                    if (atm.floodlightsOn) {
                        drawOval(Color(0x20FFF3C4), Offset(px - lw * 0.5f, py - lh * 1.25f), Size(lw, lh * 1.2f))
                    }
                    statsOut[0] += 3; statsOut[1] += 6
                }

                SceneryKind.TYRE_WALL -> {
                    val w = (3.4f * s).coerceIn(4f, 68f); val h = (1.35f * s).coerceIn(2f, 26f)
                    val col = if (p.colorIndex == 0) Color(0xFF14181F) else Color(0xFFE11D2E)
                    drawRect(col, Offset(px - w * 0.5f, py - h), Size(w, h))
                    drawRect(Color(0xFF282E3A), Offset(px - w * 0.5f, py - h * 0.5f), Size(w, h * 0.14f))
                    statsOut[0] += 2; statsOut[1] += 4
                }

                SceneryKind.CATCH_FENCE -> {
                    val fh = (3.8f * s).coerceIn(4f, 74f)
                    drawLine(Color(0xFF94A3B8).copy(alpha = 0.75f), Offset(px, py), Offset(px, py - fh), strokeWidth = (s * 0.14f).coerceIn(1f, 3.2f))
                    drawLine(Color(0x66CBD5E1), Offset(px - fh * 0.5f, py - fh * 0.85f), Offset(px + fh * 0.5f, py - fh * 0.85f), strokeWidth = 1f)
                    statsOut[0] += 2; statsOut[1] += 2
                }

                SceneryKind.MARSHAL_POST -> {
                    val w = (3.0f * s).coerceIn(3f, 52f); val h = (3.6f * s).coerceIn(4f, 62f)
                    drawRect(Color(0xFF334155), Offset(px - w * 0.5f, py - h), Size(w, h))
                    drawRect(Color(0xFFFACC15), Offset(px - w * 0.56f, py - h * 1.1f), Size(w * 1.12f, h * 0.22f))
                    statsOut[0] += 2; statsOut[1] += 4
                }

                SceneryKind.FLAG_POINT -> {
                    val h = (4.8f * s).coerceIn(5f, 92f)
                    val wave = sin(timeSec * 6.5f + p.sampleIndex) * (h * 0.14f)
                    drawLine(Color(0xFFE2E8F0), Offset(px, py), Offset(px, py - h), strokeWidth = 2f)
                    flagPath.reset()
                    flagPath.moveTo(px, py - h)
                    flagPath.lineTo(px + h * 0.44f, py - h * 0.88f + wave)
                    flagPath.lineTo(px + h * 0.36f, py - h * 0.64f + wave * 0.8f)
                    flagPath.lineTo(px, py - h * 0.68f)
                    flagPath.close()
                    drawPath(flagPath, Color(sponsors.getOrElse(p.colorIndex) { 0xFF00E5FFL }))
                    statsOut[0] += 2; statsOut[1] += 3
                }

                SceneryKind.TV_TOWER -> {
                    val h = (8.6f * s).coerceIn(6f, 160f); val w = h * 0.28f
                    drawLine(Color(0xFF64748B), Offset(px, py), Offset(px, py - h), strokeWidth = 2.4f)
                    drawRect(Color(0xFF1E293B), Offset(px - w * 0.6f, py - h), Size(w * 1.2f, w * 0.9f))
                    drawCircle(Color(0xFFFF2A2A), (w * 0.14f).coerceIn(1.5f, 4f), Offset(px + w * 0.35f, py - h + w * 0.3f))
                    statsOut[0] += 3; statsOut[1] += 4
                }

                SceneryKind.DISTANCE_MARKER -> {
                    val w = (2.4f * s).coerceIn(4f, 46f); val h = (1.5f * s).coerceIn(3f, 28f)
                    drawRect(Color(0xFF0F172A), Offset(px - w * 0.5f, py - h * 1.35f), Size(w, h))
                    drawRect(Color(0xFFF8FAFC), Offset(px - w * 0.46f, py - h * 1.31f), Size(w * 0.92f, h * 0.84f))
                    if (w > 18f) {
                        signPaint.textSize = (h * 0.62f).coerceIn(7f, 18f)
                        signPaint.color = android.graphics.Color.BLACK
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.drawText(p.label, px, py - h * 0.68f, signPaint)
                        }
                    }
                    statsOut[0] += 2; statsOut[1] += 4
                }

                SceneryKind.CORNER_SIGN -> {
                    val w = (2.8f * s).coerceIn(4f, 52f); val h = (1.6f * s).coerceIn(3f, 30f)
                    drawRect(Color(0xFFE11D2E), Offset(px - w * 0.5f, py - h * 1.4f), Size(w, h))
                    if (w > 18f) {
                        signPaint.textSize = (h * 0.64f).coerceIn(7f, 18f)
                        signPaint.color = android.graphics.Color.WHITE
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.drawText(p.label, px, py - h * 0.72f, signPaint)
                        }
                    }
                    statsOut[0] += 1; statsOut[1] += 2
                }

                SceneryKind.DRS_SIGN -> {
                    val w = (3.4f * s).coerceIn(5f, 64f); val h = (1.8f * s).coerceIn(3f, 34f)
                    drawRect(Color(0xFF22C55E), Offset(px - w * 0.5f, py - h * 1.55f), Size(w, h))
                    if (w > 18f) {
                        signPaint.textSize = (h * 0.58f).coerceIn(7f, 18f)
                        signPaint.color = android.graphics.Color.BLACK
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.drawText("DRS", px, py - h * 0.85f, signPaint)
                        }
                    }
                    statsOut[0] += 1; statsOut[1] += 2
                }

                SceneryKind.BILLBOARD -> {
                    val bw = (4.8f * s).coerceIn(4f, 82f); val bh = (1.75f * s).coerceIn(2f, 32f)
                    val sponsorArgb = sponsors.getOrElse(p.colorIndex) { 0xFF00E5FFL }
                    val col = Color(sponsorArgb)
                    if (atm.floodlightsOn) {
                        drawRect(col.copy(alpha = 0.28f), Offset(px - bw * 0.58f, py - bh * 1.65f), Size(bw * 1.16f, bh * 1.32f))
                    }
                    val bmpImg = if (bw > 24f) TrackTextureCache.getBillboardImageBitmap(p.colorIndex, sponsorArgb) else null
                    if (bmpImg != null) {
                        drawImage(
                            image = bmpImg,
                            srcOffset = IntOffset.Zero,
                            srcSize = IntSize(bmpImg.width, bmpImg.height),
                            dstOffset = IntOffset((px - bw * 0.5f).toInt(), (py - bh * 1.5f).toInt()),
                            dstSize = IntSize(bw.toInt().coerceAtLeast(1), bh.toInt().coerceAtLeast(1))
                        )
                    } else {
                        drawRect(col, Offset(px - bw * 0.5f, py - bh * 1.5f), Size(bw, bh))
                        drawRect(Color(0xDDFFFFFF), Offset(px - bw * 0.36f, py - bh * 1.12f), Size(bw * 0.72f, bh * 0.22f))
                    }
                    statsOut[0] += 2; statsOut[1] += 4
                }

                SceneryKind.FLOODLIGHT -> {
                    val lh = (15.5f * s).coerceIn(6f, 270f)
                    drawLine(Color(0xFF475569), Offset(px, py), Offset(px, py - lh), strokeWidth = (s * 0.34f).coerceIn(1.5f, 6f))
                    drawRect(Color(0xFFCBD5E1), Offset(px - lh * 0.2f, py - lh), Size(lh * 0.4f, lh * 0.11f))
                    if (atm.floodlightsOn) {
                        // Diagonal volumetric additive light cone sweeping toward asphalt (no real-time dynamic lights)
                        val dir = if (p.lateralOffset >= 0f) -1f else 1f
                        conePath.reset()
                        conePath.moveTo(px - lh * 0.16f, py - lh * 0.90f)
                        conePath.lineTo(px + lh * 0.16f, py - lh * 0.90f)
                        conePath.lineTo(px + dir * lh * 0.62f, py + lh * 0.04f)
                        conePath.lineTo(px + dir * lh * 0.05f, py + lh * 0.04f)
                        conePath.close()
                        drawPath(conePath, Color(0x16FFF6D6))
                        // Ground pool glow
                        drawOval(Color(0x18FFF3C4), Offset(px + dir * lh * 0.04f - lh * 0.42f, py - lh * 0.14f), Size(lh * 0.84f, lh * 0.26f))
                        // Soft bloom glare halo ONLY on High / Ultra
                        if (quality.postFxEnabled) {
                            val r = (lh * 0.66f).coerceIn(12f, 165f)
                            val fCy = py - lh * 0.96f
                            if (cachedFloodGlow == null || kotlin.math.abs(cachedFloodRadius - r) > 4f ||
                                kotlin.math.abs(cachedFloodCx - px) > 3f || kotlin.math.abs(cachedFloodCy - fCy) > 3f
                            ) {
                                cachedFloodRadius = r
                                cachedFloodCx = px
                                cachedFloodCy = fCy
                                cachedFloodGlow = Brush.radialGradient(floodColorStops, Offset(px, fCy), r)
                            }
                            drawCircle(cachedFloodGlow!!, r, Offset(px, fCy))
                        } else {
                            drawCircle(Color(0xCCFFF8DC), (lh * 0.14f).coerceIn(3f, 16f), Offset(px, py - lh * 0.96f))
                        }
                    }
                    statsOut[0] += 4; statsOut[1] += 7
                }

                SceneryKind.GANTRY -> {
                    val gw = (18.0f * s).coerceIn(22f, 940f); val gh = (7.4f * s).coerceIn(12f, 290f)
                    drawRect(Color(0xFF1F2937), Offset(px - gw * 0.5f, py - gh), Size(gw * 0.06f, gh))
                    drawRect(Color(0xFF1F2937), Offset(px + gw * 0.44f, py - gh), Size(gw * 0.06f, gh))
                    drawRect(Color(0xFF0E1116), Offset(px - gw * 0.52f, py - gh), Size(gw * 1.04f, gh * 0.25f))
                    drawRect(Color(0xFFFF2A2A), Offset(px - gw * 0.52f, py - gh * 0.77f), Size(gw * 1.04f, gh * 0.05f))
                    for (l in 0..4) {
                        val lx = px - gw * 0.22f + l * (gw * 0.11f)
                        val c = when {
                            phase == RacePhase.COUNTDOWN && l < lights -> Color(0xFFFF1E1E)
                            phase == RacePhase.GO -> Color(0xFF22C55E)
                            else -> Color(0xFF2A2F3A)
                        }
                        if ((phase == RacePhase.COUNTDOWN && l < lights) || phase == RacePhase.GO) {
                            drawCircle(c.copy(alpha = 0.35f), (gh * 0.11f).coerceIn(4f, 22f), Offset(lx, py - gh * 0.88f))
                        }
                        drawCircle(c, (gh * 0.065f).coerceIn(2f, 12f), Offset(lx, py - gh * 0.88f))
                    }
                    statsOut[0] += 9; statsOut[1] += 18
                }
            }
        }
    }
}
