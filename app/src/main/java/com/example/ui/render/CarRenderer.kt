package com.example.ui.render

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import com.example.game.AtmosphereProfile
import com.example.game.GraphicsQuality
import com.example.game.vehicle.Vehicle
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * High-detail procedural F1 car renderer with close/far LOD, directional/contact shadow,
 * sculpted aero wings/beam wing/diffuser/sidepods/shark fin/halo/mirrors/wishbones,
 * carbon-fibre accents, clearcoat sheen, race numbers, slick compound tyres,
 * glowing brake discs, night headlights, rear rain light, and cached paths/paints.
 */
object CarRenderer {
    // Reused scratch paths & paints (zero per-frame GC allocation)
    private val bodyPath = Path()
    private val nosePath = Path()
    private val haloPath = Path()
    private val finPath = Path()
    private val glossPath = Path()
    private val leftWingPath = Path()
    private val rightWingPath = Path()

    private val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }

    private val carbonDark = Color(0xFF101319)
    private val carbonWeave = Color(0xFF1D232E)
    private val tyreRubber = Color(0xFF11141B)
    private val tyreTreadSpec = Color(0xFF282E3A)
    private val compoundSoft = Color(0xFFFF2A2A)
    private val compoundMed = Color(0xFFFACC15)
    private val compoundHard = Color(0xFFE2E8F0)
    private val brakeGlowCore = Color(0xFFFFD166)
    private val brakeGlowOuter = Color(0xCCFF3B00)
    private val headLightBeam = Color(0x2EFFF3C4)
    private val clearcoatSpec = Color(0x40FFFFFF)

    private var cachedBonnetHeight = -1f
    private var cachedBonnetBrush: Brush? = null

    fun drawCar(
        scope: DrawScope,
        car: Vehicle,
        proj: SceneProjector,
        alpha: Float,
        atm: AtmosphereProfile,
        quality: GraphicsQuality,
        statsOut: IntArray // [0] = drawOps, [1] = triangles
    ) {
        val wx = car.interpX(alpha); val wy = car.interpY(alpha); val wz = car.interpZ(alpha)
        if (!proj.project(wx, wy + 0.05f, wz)) return
        val distZ = proj.outCamZ
        if (distZ > 280f || distZ < 1.6f) return

        val cx = proj.outX
        val groundY = proj.outY
        val s = proj.outScale
        val carW = (1.98f * s).coerceIn(3f, 400f)
        val carH = (1.04f * s).coerceIn(2f, 230f)
        if (cx < -carW * 1.5f || cx > proj.halfW * 2f + carW * 1.5f) return

        var relH = car.interpHeading(alpha) - atan2(proj.camSin, proj.camCos)
        while (relH > Math.PI) relH -= (2.0 * Math.PI).toFloat()
        while (relH < -Math.PI) relH += (2.0 * Math.PI).toFloat()
        val sinRel = sin(relH)
        val yawShift = sinRel * carW * 0.34f
        val rollPx = car.bodyRoll * carW * 0.06f
        val pitchPx = car.bodyPitch * carH * 0.06f
        val team = Color(car.colorArgb)
        val accent = Color(car.accentArgb)
        val highLod = car.isPlayer || (distZ < quality.lodCarDistance && carW > 22f)
        val compoundCol = when (car.number % 3) {
            0 -> compoundMed
            1 -> compoundSoft
            else -> compoundHard
        }

        with(scope) {
            // Directional sun shadow (soft layered on High/Ultra, offset on Medium, blob on Low)
            val shadowOffX = atm.shadowDirX * carW * 0.35f
            if (quality.shadowMode == 0) {
                drawOval(Color(0x90000000), Offset(cx - carW * 0.62f, groundY - carH * 0.14f), Size(carW * 1.24f, carH * 0.34f))
                statsOut[0] += 1; statsOut[1] += 2
            } else {
                drawOval(
                    Color(0xFF000000).copy(alpha = atm.shadowAlpha * 0.45f),
                    Offset(cx - carW * 0.72f + shadowOffX, groundY - carH * 0.16f),
                    Size(carW * 1.44f, carH * 0.42f)
                )
                drawOval(
                    Color(0xFF000000).copy(alpha = atm.shadowAlpha * 0.85f),
                    Offset(cx - carW * 0.56f + shadowOffX * 0.4f, groundY - carH * 0.12f),
                    Size(carW * 1.12f, carH * 0.28f)
                )
                statsOut[0] += 2; statsOut[1] += 4
            }

            // Night / Sunset headlight glow pools
            if (atm.floodlightsOn && cos(relH) > -0.15f) {
                drawOval(
                    headLightBeam,
                    Offset(cx - carW * 0.95f + yawShift * 0.8f, groundY - carH * 0.44f),
                    Size(carW * 1.9f, carH * 0.52f)
                )
                statsOut[0] += 1; statsOut[1] += 2
            }

            // Simplified far LOD silhouette for distant AI cars
            if (!highLod) {
                drawLowLod(this, cx, groundY, carW, carH, yawShift, team, accent, car, atm)
                statsOut[0] += 6; statsOut[1] += 10
                return
            }

            // 1. Multi-element front wing & endplates glimpsed when cornering / yawing
            val fwAlpha = (abs(sinRel) * 1.8f).coerceIn(0f, 1f)
            if (fwAlpha > 0.18f) {
                val fwy = groundY - carH * 0.18f
                val fwx = cx + yawShift * 1.35f
                drawRoundRect(carbonDark, Offset(fwx - carW * 0.44f, fwy), Size(carW * 0.88f, carH * 0.08f), CornerRadius(2f))
                drawRect(accent.copy(alpha = fwAlpha * 0.85f), Offset(fwx - carW * 0.44f, fwy - carH * 0.06f), Size(carW * 0.07f, carH * 0.16f))
                drawRect(accent.copy(alpha = fwAlpha * 0.85f), Offset(fwx + carW * 0.37f, fwy - carH * 0.06f), Size(carW * 0.07f, carH * 0.16f))
                statsOut[0] += 3; statsOut[1] += 6
            }

            // 2. Suspension wishbones & pushrods linking monocoque to rear wheels
            val tw = carW * 0.22f
            val th = carH * 0.57f
            val lx = cx - carW * 0.53f
            val rx = cx + carW * 0.31f
            val ty = groundY - th
            if (carW > 26f) {
                val wishW = (carW * 0.022f).coerceAtLeast(1.4f)
                drawLine(carbonWeave, Offset(cx - carW * 0.18f, groundY - carH * 0.26f), Offset(lx + tw * 0.82f, ty + th * 0.34f), wishW)
                drawLine(carbonWeave, Offset(cx - carW * 0.18f, groundY - carH * 0.42f), Offset(lx + tw * 0.82f, ty + th * 0.52f), wishW)
                drawLine(carbonWeave, Offset(cx + carW * 0.18f, groundY - carH * 0.26f), Offset(rx + tw * 0.18f, ty + th * 0.34f), wishW)
                drawLine(carbonWeave, Offset(cx + carW * 0.18f, groundY - carH * 0.42f), Offset(rx + tw * 0.18f, ty + th * 0.52f), wishW)
                statsOut[0] += 4; statsOut[1] += 4
            }

            // 3. Detailed wide slick rear tyres with compound colour ring & sidewall gloss
            drawRoundRect(tyreRubber, Offset(lx, ty), Size(tw, th), CornerRadius(tw * 0.24f))
            drawRoundRect(tyreRubber, Offset(rx, ty), Size(tw, th), CornerRadius(tw * 0.24f))
            // Slick specular crown highlight
            drawRect(tyreTreadSpec, Offset(lx + tw * 0.26f, ty + th * 0.08f), Size(tw * 0.22f, th * 0.84f))
            drawRect(tyreTreadSpec, Offset(rx + tw * 0.52f, ty + th * 0.08f), Size(tw * 0.22f, th * 0.84f))
            // Compound ring + subtle sidewall lettering ticks
            val rw = (tw * 0.18f).coerceAtLeast(1.6f)
            drawRect(compoundCol, Offset(lx + 1f, ty + th * 0.14f), Size(rw, th * 0.72f))
            drawRect(compoundCol, Offset(rx + tw - rw - 1f, ty + th * 0.14f), Size(rw, th * 0.72f))
            if (carW > 36f) {
                val spinTick = ((car.wheelSpin * 0.5f) % 1f).let { if (it < 0f) it + 1f else it }
                drawRect(Color(0x99FFFFFF), Offset(lx + rw + 1f, ty + th * (0.18f + spinTick * 0.54f)), Size(1.8f, th * 0.1f))
                drawRect(Color(0x99FFFFFF), Offset(rx + tw - rw - 3f, ty + th * (0.18f + (1f - spinTick) * 0.54f)), Size(1.8f, th * 0.1f))
            }

            // Glowing carbon brake discs under hard braking
            if (car.isBraking && carW > 18f) {
                val glowR = tw * 0.34f
                drawCircle(brakeGlowOuter, radius = glowR * 1.4f, center = Offset(lx + tw * 0.86f, ty + th * 0.54f))
                drawCircle(brakeGlowCore, radius = glowR * 0.6f, center = Offset(lx + tw * 0.86f, ty + th * 0.54f))
                drawCircle(brakeGlowOuter, radius = glowR * 1.4f, center = Offset(rx + tw * 0.14f, ty + th * 0.54f))
                drawCircle(brakeGlowCore, radius = glowR * 0.6f, center = Offset(rx + tw * 0.14f, ty + th * 0.54f))
                statsOut[0] += 4; statsOut[1] += 8
            }

            // 4. Floor edge, carbon diffuser & vertical strakes
            val diffL = cx - carW * 0.36f
            val diffW = carW * 0.72f
            val diffY = groundY - carH * 0.28f
            drawRect(carbonDark, Offset(diffL, diffY), Size(diffW, carH * 0.22f))
            drawRect(carbonWeave, Offset(diffL + diffW * 0.05f, diffY + carH * 0.02f), Size(diffW * 0.9f, carH * 0.04f))
            if (carW > 30f) {
                for (st in 1..4) {
                    val sx = diffL + diffW * (st / 5f)
                    drawLine(Color(0xFF2D3542), Offset(sx, diffY), Offset(sx, diffY + carH * 0.22f), 1.4f)
                }
            }

            // 5. Beam wing above diffuser
            drawRect(carbonWeave, Offset(cx - carW * 0.32f, groundY - carH * 0.40f), Size(carW * 0.64f, carH * 0.06f))

            // 6. Sculpted sidepods, inlets & monocoque engine cover
            bodyPath.reset()
            bodyPath.moveTo(cx - carW * 0.35f, groundY - carH * 0.22f)
            bodyPath.lineTo(cx - carW * 0.32f + rollPx, groundY - carH * 0.56f + pitchPx)
            bodyPath.lineTo(cx - carW * 0.13f + yawShift * 0.35f + rollPx, groundY - carH * 0.80f + pitchPx)
            bodyPath.lineTo(cx + carW * 0.13f + yawShift * 0.35f + rollPx, groundY - carH * 0.80f + pitchPx)
            bodyPath.lineTo(cx + carW * 0.32f + rollPx, groundY - carH * 0.56f + pitchPx)
            bodyPath.lineTo(cx + carW * 0.35f, groundY - carH * 0.22f)
            bodyPath.close()
            drawPath(bodyPath, team)

            // Sidepod dark air inlets & team livery slash
            drawRect(carbonDark, Offset(cx - carW * 0.31f + yawShift * 0.15f + rollPx, groundY - carH * 0.50f + pitchPx), Size(carW * 0.14f, carH * 0.12f))
            drawRect(carbonDark, Offset(cx + carW * 0.17f + yawShift * 0.15f + rollPx, groundY - carH * 0.50f + pitchPx), Size(carW * 0.14f, carH * 0.12f))
            drawRect(accent, Offset(cx - carW * 0.27f + yawShift * 0.2f + rollPx, groundY - carH * 0.47f + pitchPx), Size(carW * 0.54f, carH * 0.085f))

            // Clearcoat specular highlight across top engine cover
            glossPath.reset()
            glossPath.moveTo(cx - carW * 0.18f + yawShift * 0.28f + rollPx, groundY - carH * 0.58f + pitchPx)
            glossPath.lineTo(cx - carW * 0.08f + yawShift * 0.35f + rollPx, groundY - carH * 0.78f + pitchPx)
            glossPath.lineTo(cx + carW * 0.05f + yawShift * 0.35f + rollPx, groundY - carH * 0.78f + pitchPx)
            glossPath.lineTo(cx + carW * 0.02f + yawShift * 0.28f + rollPx, groundY - carH * 0.58f + pitchPx)
            glossPath.close()
            drawPath(glossPath, clearcoatSpec)

            // Shark fin along engine spine
            finPath.reset()
            finPath.moveTo(cx - carW * 0.02f + yawShift * 0.38f + rollPx, groundY - carH * 0.80f + pitchPx)
            finPath.lineTo(cx + yawShift * 0.46f + rollPx, groundY - carH * 0.94f + pitchPx)
            finPath.lineTo(cx + carW * 0.02f + yawShift * 0.38f + rollPx, groundY - carH * 0.80f + pitchPx)
            finPath.close()
            drawPath(finPath, accent)

            // 7. Airbox intake, Halo struts, mirrors & driver helmet
            drawRoundRect(carbonDark, Offset(cx - carW * 0.075f + yawShift * 0.42f + rollPx, groundY - carH * 0.92f + pitchPx), Size(carW * 0.15f, carH * 0.18f), CornerRadius(carW * 0.03f))
            if (carW > 24f) {
                // Helmet
                drawCircle(accent, radius = carW * 0.078f, center = Offset(cx + yawShift * 0.52f + rollPx, groundY - carH * 0.80f + pitchPx))
                // Halo arch & center strut
                haloPath.reset()
                haloPath.moveTo(cx - carW * 0.14f + yawShift * 0.45f + rollPx, groundY - carH * 0.72f + pitchPx)
                haloPath.cubicTo(
                    cx - carW * 0.10f + yawShift * 0.5f + rollPx, groundY - carH * 0.89f + pitchPx,
                    cx + carW * 0.10f + yawShift * 0.5f + rollPx, groundY - carH * 0.89f + pitchPx,
                    cx + carW * 0.14f + yawShift * 0.45f + rollPx, groundY - carH * 0.72f + pitchPx
                )
                drawPath(haloPath, carbonDark, style = Stroke(width = (carW * 0.028f).coerceAtLeast(1.8f)))
                // Side mirrors
                drawRect(team, Offset(cx - carW * 0.34f + yawShift * 0.35f + rollPx, groundY - carH * 0.66f + pitchPx), Size(carW * 0.08f, carH * 0.05f))
                drawRect(team, Offset(cx + carW * 0.26f + yawShift * 0.35f + rollPx, groundY - carH * 0.66f + pitchPx), Size(carW * 0.08f, carH * 0.05f))
                statsOut[0] += 4; statsOut[1] += 6
            }

            // 8. Layered rear wing with endplates, carbon lower plane & animated DRS upper flap
            val rww = carW * 0.76f
            val rwy = groundY - carH * 0.99f + pitchPx
            val rwh = carH * 0.15f
            val rwl = cx - rww * 0.5f + rollPx * 0.6f
            // Rear wing endplates with sponsor stripe
            drawRect(team, Offset(rwl - carW * 0.032f, rwy - carH * 0.04f), Size(carW * 0.064f, carH * 0.42f))
            drawRect(team, Offset(rwl + rww - carW * 0.032f, rwy - carH * 0.04f), Size(carW * 0.064f, carH * 0.42f))
            drawRect(accent, Offset(rwl - carW * 0.032f, rwy + carH * 0.12f), Size(carW * 0.064f, carH * 0.06f))
            drawRect(accent, Offset(rwl + rww - carW * 0.032f, rwy + carH * 0.12f), Size(carW * 0.064f, carH * 0.06f))
            // Carbon main plane
            drawRect(carbonWeave, Offset(rwl, rwy + rwh * 0.62f), Size(rww, rwh * 0.62f))
            // Animated DRS flap
            val flapY = rwy - if (car.drsActive) rwh * 0.62f else 0f
            drawRect(if (car.drsActive) Color(0xFF00E5FF) else accent, Offset(rwl, flapY), Size(rww, rwh * 0.66f))
            if (carW > 38f) {
                // Fictional race number decal on rear wing plane
                numberPaint.textSize = (rwh * 0.95f).coerceIn(8f, 34f)
                numberPaint.color = if (car.drsActive) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawText("${car.number}", cx + rollPx * 0.6f, flapY + rwh * 0.54f, numberPaint)
                }
            }

            // 9. Boost exhaust flame + heat shimmer halo
            if (car.boosting && carW > 10f) {
                drawCircle(Color(0x8800E5FF), radius = carW * 0.22f, center = Offset(cx, groundY - carH * 0.24f))
                drawCircle(Color(0xEE00E5FF), radius = carW * 0.13f, center = Offset(cx, groundY - carH * 0.24f))
                drawCircle(Color(0xFFFFFFFF), radius = carW * 0.065f, center = Offset(cx, groundY - carH * 0.24f))
                statsOut[0] += 3; statsOut[1] += 6
            }

            // 10. Rear rain light / brake light with bloom halo
            val brakeBright = car.isBraking || atm.floodlightsOn
            if (brakeBright) {
                drawCircle(
                    if (car.isBraking) Color(0x66FF1E1E) else Color(0x36FF2A2A),
                    radius = carW * (if (car.isBraking) 0.18f else 0.10f),
                    center = Offset(cx, groundY - carH * 0.26f)
                )
            }
            val lightCol = when {
                car.isBraking -> Color(0xFFFF1E1E)
                atm.floodlightsOn -> Color(0xEEFF2A2A)
                else -> Color(0xFF660000)
            }
            drawRoundRect(lightCol, Offset(cx - carW * 0.048f, groundY - carH * 0.34f), Size(carW * 0.096f, carH * 0.17f), CornerRadius(2f))

            statsOut[0] += 26
            statsOut[1] += 54
        }
    }

    private fun drawLowLod(
        scope: DrawScope,
        cx: Float, groundY: Float, carW: Float, carH: Float,
        yawShift: Float, team: Color, accent: Color,
        car: Vehicle, atm: AtmosphereProfile
    ) {
        with(scope) {
            val tw = carW * 0.22f; val th = carH * 0.54f
            drawRect(tyreRubber, Offset(cx - carW * 0.52f, groundY - th), Size(tw, th))
            drawRect(tyreRubber, Offset(cx + carW * 0.30f, groundY - th), Size(tw, th))
            drawRect(team, Offset(cx - carW * 0.32f, groundY - carH * 0.72f), Size(carW * 0.64f, carH * 0.48f))
            drawRect(accent, Offset(cx - carW * 0.36f + yawShift * 0.2f, groundY - carH * 0.96f), Size(carW * 0.72f, carH * 0.18f))
            val lCol = if (car.isBraking) Color(0xFFFF1E1E) else if (atm.floodlightsOn) Color(0xCCFF2A2A) else Color(0xFF550000)
            drawRect(lCol, Offset(cx - carW * 0.05f, groundY - carH * 0.32f), Size(carW * 0.1f, carH * 0.16f))
        }
    }

    fun drawCockpitBonnet(scope: DrawScope, car: Vehicle) {
        val w = scope.size.width; val h = scope.size.height
        val team = Color(car.colorArgb)
        val accent = Color(car.accentArgb)
        val steerPx = car.steerAngle * w * 0.08f
        if (cachedBonnetHeight != h || cachedBonnetBrush == null) {
            cachedBonnetHeight = h
            cachedBonnetBrush = Brush.verticalGradient(listOf(Color(0x5AFFFFFF), Color.Transparent), h * 0.74f, h)
        }
        val gloss = cachedBonnetBrush!!

        with(scope) {
            // Front wing endplates barely glimpsed at steering extremes
            leftWingPath.reset()
            leftWingPath.moveTo(w * 0.08f - steerPx * 0.3f, h * 0.94f)
            leftWingPath.lineTo(w * 0.28f - steerPx * 0.2f, h * 0.90f)
            leftWingPath.lineTo(w * 0.28f - steerPx * 0.2f, h)
            leftWingPath.lineTo(w * 0.06f - steerPx * 0.3f, h)
            leftWingPath.close()
            drawPath(leftWingPath, carbonDark)

            rightWingPath.reset()
            rightWingPath.moveTo(w * 0.92f - steerPx * 0.3f, h * 0.94f)
            rightWingPath.lineTo(w * 0.72f - steerPx * 0.2f, h * 0.90f)
            rightWingPath.lineTo(w * 0.72f - steerPx * 0.2f, h)
            rightWingPath.lineTo(w * 0.94f - steerPx * 0.3f, h)
            rightWingPath.close()
            drawPath(rightWingPath, carbonDark)

            // Sculpted nose cone with livery stripe & clearcoat highlight
            nosePath.reset()
            nosePath.moveTo(w * 0.35f - steerPx * 0.2f, h)
            nosePath.lineTo(w * 0.44f - steerPx * 0.1f, h * 0.74f)
            nosePath.lineTo(w * 0.56f - steerPx * 0.1f, h * 0.74f)
            nosePath.lineTo(w * 0.65f - steerPx * 0.2f, h)
            nosePath.close()
            drawPath(nosePath, team)
            drawPath(nosePath, gloss)
            drawLine(accent, Offset(w * 0.5f - steerPx * 0.1f, h * 0.75f), Offset(w * 0.5f - steerPx * 0.18f, h), strokeWidth = w * 0.018f)

            // Turning front slick tyres with compound ring
            val tw = w * 0.115f; val th = h * 0.16f
            rotate(car.steerAngle * 18f, pivot = Offset(w * 0.18f, h * 0.85f)) {
                drawRoundRect(tyreRubber, Offset(w * 0.18f - tw * 0.5f, h * 0.85f - th * 0.5f), Size(tw, th), CornerRadius(12f))
                drawRect(compoundSoft, Offset(w * 0.18f + tw * 0.34f, h * 0.85f - th * 0.38f), Size(4f, th * 0.76f))
            }
            rotate(car.steerAngle * 18f, pivot = Offset(w * 0.82f, h * 0.85f)) {
                drawRoundRect(tyreRubber, Offset(w * 0.82f - tw * 0.5f, h * 0.85f - th * 0.5f), Size(tw, th), CornerRadius(12f))
                drawRect(compoundSoft, Offset(w * 0.82f - tw * 0.38f, h * 0.85f - th * 0.38f), Size(4f, th * 0.76f))
            }

            // Cockpit side mirrors
            drawRoundRect(team, Offset(w * 0.22f, h * 0.62f), Size(w * 0.07f, h * 0.04f), CornerRadius(6f))
            drawRoundRect(team, Offset(w * 0.71f, h * 0.62f), Size(w * 0.07f, h * 0.04f), CornerRadius(6f))

            // Carbon Halo arch & center pillar
            haloPath.reset()
            haloPath.moveTo(0f, h * 0.65f)
            haloPath.cubicTo(w * 0.22f, h * 0.29f, w * 0.78f, h * 0.29f, w, h * 0.65f)
            drawPath(haloPath, carbonDark, style = Stroke(w * 0.044f))
            drawPath(haloPath, carbonWeave, style = Stroke(w * 0.012f))
            drawLine(carbonDark, Offset(w * 0.5f, h * 0.35f), Offset(w * 0.5f, h * 0.84f), strokeWidth = w * 0.034f)
        }
    }
}
