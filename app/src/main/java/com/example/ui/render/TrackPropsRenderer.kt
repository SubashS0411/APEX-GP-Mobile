package com.example.ui.render

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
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
    private val crowdPalette = arrayOf(
        Color(0xFFE11D2E), Color(0xFF00E5FF), Color(0xFFFACC15),
        Color(0xFFF8FAFC), Color(0xFF22C55E), Color(0xFFFB923C), Color(0xFF9333EA)
    )
    private val signPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }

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
        statsOut: IntArray
    ) {
        val list = track.scenery
        val treeStride = quality.treeStride
        for (pIndex in list.indices) {
            val p = list[pIndex]
            if (p.sampleIndex != idx) continue

            // Quality-based culling
            if (quality == GraphicsQuality.LOW) {
                when (p.kind) {
                    SceneryKind.BUSH, SceneryKind.ROCK, SceneryKind.HAY_BALE, SceneryKind.PARKING_LOT,
                    SceneryKind.CATCH_FENCE, SceneryKind.TV_TOWER, SceneryKind.GARAGE_DOOR -> continue
                    SceneryKind.TREE_PINE, SceneryKind.TREE_OAK, SceneryKind.TREE_CYPRESS ->
                        if ((pIndex % treeStride) != 0) continue
                    else -> Unit
                }
            } else if (quality == GraphicsQuality.MEDIUM) {
                when (p.kind) {
                    SceneryKind.TREE_PINE, SceneryKind.TREE_OAK, SceneryKind.TREE_CYPRESS ->
                        if ((pIndex % treeStride) != 0) continue
                    SceneryKind.BUSH -> if ((pIndex % 2) != 0) continue
                    else -> Unit
                }
            }

            if (!proj.project(p.x, p.y, p.z)) continue
            val s = proj.outScale
            val px = proj.outX
            val py = proj.outY
            if (px < -320f || px > proj.halfW * 2f + 320f) continue

            drawSingleProp(scope, p, px, py, s, atm, sponsors, quality, phase, lights, timeSec, leaderLabel, lapLabel, statsOut)
        }
    }

    private fun drawSingleProp(
        scope: DrawScope, p: SceneryProp, px: Float, py: Float, s: Float,
        atm: AtmosphereProfile, sponsors: List<Long>, quality: GraphicsQuality,
        phase: RacePhase, lights: Int, timeSec: Float,
        leaderLabel: String, lapLabel: String, statsOut: IntArray
    ) {
        with(scope) {
            when (p.kind) {
                SceneryKind.TREE_PINE -> {
                    val h = (9.2f * p.scale * s).coerceIn(4f, 240f)
                    val w = h * 0.56f
                    drawRect(Color(0xFF423022), Offset(px - w * 0.08f, py - h * 0.28f), Size(w * 0.16f, h * 0.28f))
                    val c1 = if (atm.isNight) Color(0xFF102A1B) else Color(0xFF184D28)
                    val c2 = if (atm.isNight) Color(0xFF163624) else Color(0xFF216434)
                    triPath.reset()
                    triPath.moveTo(px, py - h)
                    triPath.lineTo(px - w * 0.45f, py - h * 0.34f)
                    triPath.lineTo(px + w * 0.45f, py - h * 0.34f)
                    triPath.close()
                    drawPath(triPath, c1)
                    triPath.reset()
                    triPath.moveTo(px, py - h * 0.86f)
                    triPath.lineTo(px - w * 0.54f, py - h * 0.24f)
                    triPath.lineTo(px + w * 0.54f, py - h * 0.24f)
                    triPath.close()
                    drawPath(triPath, c2)
                    statsOut[0] += 3; statsOut[1] += 4
                }

                SceneryKind.TREE_OAK -> {
                    val h = (7.8f * p.scale * s).coerceIn(4f, 210f)
                    val w = h * 0.72f
                    drawRect(Color(0xFF4B3728), Offset(px - w * 0.09f, py - h * 0.38f), Size(w * 0.18f, h * 0.38f))
                    val shade = if (atm.isNight) Color(0xFF14311E) else if (p.colorIndex == 0) Color(0xFF266C36) else Color(0xFF33783A)
                    val hi = if (atm.isNight) Color(0xFF1D4029) else Color(0xFF448B44)
                    drawCircle(shade, w * 0.44f, Offset(px, py - h * 0.68f))
                    drawCircle(hi, w * 0.32f, Offset(px - w * 0.18f, py - h * 0.76f))
                    statsOut[0] += 3; statsOut[1] += 6
                }

                SceneryKind.TREE_CYPRESS -> {
                    val h = (10.5f * p.scale * s).coerceIn(5f, 260f)
                    val w = h * 0.24f
                    drawRect(Color(0xFF3E2D20), Offset(px - w * 0.2f, py - h * 0.18f), Size(w * 0.4f, h * 0.18f))
                    val c = if (atm.isNight) Color(0xFF10281B) else Color(0xFF1F542E)
                    drawOval(c, Offset(px - w * 0.55f, py - h), Size(w * 1.1f, h * 0.86f))
                    statsOut[0] += 2; statsOut[1] += 4
                }

                SceneryKind.BUSH -> {
                    val r = (1.1f * p.scale * s).coerceIn(2f, 28f)
                    val c = if (atm.isNight) Color(0xFF132D1B) else Color(0xFF2A6D38)
                    drawOval(c, Offset(px - r * 1.3f, py - r * 1.1f), Size(r * 2.6f, r * 1.1f))
                    statsOut[0] += 1; statsOut[1] += 2
                }

                SceneryKind.ROCK -> {
                    val r = (1.2f * p.scale * s).coerceIn(2f, 26f)
                    drawOval(if (atm.isNight) Color(0xFF2A313D) else Color(0xFF6B7280), Offset(px - r * 1.2f, py - r * 0.8f), Size(r * 2.4f, r * 0.85f))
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
                    // Steel support structure
                    drawRect(Color(0xFF181E29), Offset(px - gw * 0.5f, py - gh), Size(gw, gh))
                    // Roof canopy with angled overhang
                    drawRect(Color(0xFFE2E8F0), Offset(px - gw * 0.54f, py - gh * 1.16f), Size(gw * 1.08f, gh * 0.16f))
                    drawRect(Color(sponsors.getOrElse(p.colorIndex) { 0xFF00E5FFL }), Offset(px - gw * 0.54f, py - gh * 1.04f), Size(gw * 1.08f, gh * 0.05f))
                    // Animated tiered crowd rows (scaled by quality)
                    val rows = quality.crowdDensity
                    val wave = if (gw > 65f) sin(timeSec * 3.8f + p.sampleIndex) * 2.1f else 0f
                    for (r in 0 until rows) {
                        val ry = py - gh * (0.18f + r * 0.16f)
                        val cols = (gw / (if (quality == GraphicsQuality.ULTRA) 7f else 10f)).toInt().coerceIn(3, 28)
                        val cellW = (gw * 0.92f) / cols
                        for (c in 0 until cols) {
                            val col = crowdPalette[(c * 3 + r * 5 + p.colorIndex) % crowdPalette.size]
                            val bob = if (r == rows - 1 && (c % 3 == 0)) wave else 0f
                            drawRect(col.copy(alpha = if (atm.isNight) 0.72f else 0.92f), Offset(px - gw * 0.46f + c * cellW, ry + bob), Size(cellW * 0.72f, gh * 0.10f))
                        }
                    }
                    // Support columns
                    drawRect(Color(0xFF475569), Offset(px - gw * 0.48f, py - gh * 1.02f), Size((gw * 0.03f).coerceAtLeast(2f), gh * 1.02f))
                    drawRect(Color(0xFF475569), Offset(px + gw * 0.45f, py - gh * 1.02f), Size((gw * 0.03f).coerceAtLeast(2f), gh * 1.02f))
                    statsOut[0] += 6 + rows; statsOut[1] += 12 + rows * 6
                }

                SceneryKind.GA_BANK -> {
                    val gw = (24f * s).coerceIn(8f, 360f); val gh = (5.2f * s).coerceIn(3f, 82f)
                    drawRect(if (atm.isNight) Color(0xFF192B1F) else Color(0xFF2E6135), Offset(px - gw * 0.5f, py - gh), Size(gw, gh))
                    val dots = if (quality == GraphicsQuality.LOW) 4 else 12
                    for (d in 0 until dots) {
                        val dx = px - gw * 0.44f + (d.toFloat() / dots) * gw * 0.88f
                        drawCircle(crowdPalette[(d + p.colorIndex) % crowdPalette.size], (gh * 0.16f).coerceIn(1.5f, 6f), Offset(dx, py - gh * (0.35f + (d % 2) * 0.35f)))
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
                    drawRect(Color(0xFF090D14), Offset(px - bw * 0.5f, py - bh * 2.0f), Size(bw, bh))
                    drawRect(Color(0xFF00E5FF), Offset(px - bw * 0.46f, py - bh * 1.92f), Size(bw * 0.92f, bh * 0.10f))
                    if (bw > 42f) {
                        signPaint.textSize = (bh * 0.28f).coerceIn(8f, 22f)
                        signPaint.color = android.graphics.Color.WHITE
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.drawText(lapLabel, px, py - bh * 1.54f, signPaint)
                            canvas.nativeCanvas.drawText(leaderLabel, px, py - bh * 1.20f, signPaint)
                        }
                    }
                    statsOut[0] += 3; statsOut[1] += 6
                }

                SceneryKind.PARKING_LOT -> {
                    val lw = (24f * s).coerceIn(10f, 280f); val lh = (2.8f * s).coerceIn(2f, 42f)
                    drawRect(Color(0xFF2A2F38), Offset(px - lw * 0.5f, py - lh), Size(lw, lh))
                    for (c in 0..5) {
                        val cx = px - lw * 0.44f + c * (lw * 0.17f)
                        drawRect(crowdPalette[(c + p.colorIndex) % crowdPalette.size], Offset(cx, py - lh * 0.72f), Size(lw * 0.09f, lh * 0.45f))
                    }
                    statsOut[0] += 2; statsOut[1] += 4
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
                    val col = Color(sponsors.getOrElse(p.colorIndex) { 0xFF00E5FFL })
                    drawRect(col, Offset(px - bw * 0.5f, py - bh * 1.5f), Size(bw, bh))
                    if (atm.floodlightsOn) {
                        drawRect(col.copy(alpha = 0.25f), Offset(px - bw * 0.58f, py - bh * 1.65f), Size(bw * 1.16f, bh * 1.3f))
                    }
                    drawRect(Color(0xDDFFFFFF), Offset(px - bw * 0.36f, py - bh * 1.12f), Size(bw * 0.72f, bh * 0.22f))
                    statsOut[0] += 2; statsOut[1] += 4
                }

                SceneryKind.FLOODLIGHT -> {
                    val lh = (15.5f * s).coerceIn(6f, 270f)
                    drawLine(Color(0xFF475569), Offset(px, py), Offset(px, py - lh), strokeWidth = (s * 0.34f).coerceIn(1.5f, 6f))
                    drawRect(Color(0xFFCBD5E1), Offset(px - lh * 0.2f, py - lh), Size(lh * 0.4f, lh * 0.11f))
                    if (atm.floodlightsOn) {
                        // Fake light cone & bright fixture glow sprite (no costly dynamic lights)
                        val r = (lh * 0.62f).coerceIn(10f, 160f)
                        drawCircle(
                            Brush.radialGradient(listOf(Color(0xCCFFF8DC), Color.Transparent), Offset(px, py - lh * 0.96f), r),
                            r, Offset(px, py - lh * 0.96f)
                        )
                        drawOval(Color(0x16FFF3C4), Offset(px - lh * 0.5f, py - lh * 0.15f), Size(lh, lh * 0.26f))
                    }
                    statsOut[0] += 3; statsOut[1] += 6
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
