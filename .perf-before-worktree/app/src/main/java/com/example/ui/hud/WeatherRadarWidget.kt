package com.example.ui.hud

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.game.GraphicsQuality
import com.example.game.WeatherCondition
import com.example.game.WeatherSnapshot
import com.example.game.track.TrackGenerator
import com.example.game.vehicle.Vehicle
import com.example.ui.render.DopplerRadarModel
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.BgCarbon
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.PanelGlass
import com.example.ui.theme.RadarHeavyOrange
import com.example.ui.theme.RadarLightGreen
import com.example.ui.theme.RadarModYellow
import com.example.ui.theme.RadarStormRed
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Separate, toggleable landscape corner weather radar widget displaying
 * classic Doppler green / yellow / red precipitation cells drifting across all 6 circuits.
 * Strictly presentation-only with pre-allocated model & Path buffers (zero per-frame GC).
 */
@Composable
fun WeatherRadarWidget(
    track: TrackGenerator,
    cars: List<Vehicle>,
    weather: WeatherSnapshot,
    raceTimeSec: Float,
    quality: GraphicsQuality,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    modifier: Modifier = Modifier
) {
    val radarModel = remember { DopplerRadarModel() }
    val alertLevel = when {
        weather.condition == WeatherCondition.HEAVY_RAIN || weather.rainIntensity >= 0.55f -> 2
        weather.condition == WeatherCondition.LIGHT_RAIN || weather.wetness >= 0.2f -> 1
        else -> 0
    }
    if (expanded) {
        SideEffect {
            radarModel.update(
                circuitRound = track.definition.round,
                weather = weather,
                raceTimeSec = raceTimeSec,
                quality = quality
            )
        }
    }

    val alertDotColor = when (alertLevel) {
        2 -> RadarStormRed
        1 -> RadarModYellow
        else -> if (weather.wetness > 0.1f) RadarLightGreen else AccentCyan.copy(alpha = 0.55f)
    }

    if (!expanded) {
        // Compact 48dp touch-target toggle chip
        Row(
            modifier = modifier
                .height(48.dp)
                .testTag("radar_toggle_btn")
                .semantics { contentDescription = "Open weather radar" }
                .clip(RoundedCornerShape(10.dp))
                .background(PanelGlass)
                .border(
                    width = if (alertLevel > 0) 1.25.dp else 0.75.dp,
                    color = if (alertLevel > 0) alertDotColor else HairlineBorder,
                    shape = RoundedCornerShape(10.dp)
                )
                .clickable(onClick = onToggleExpanded)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Radar,
                contentDescription = null,
                tint = if (alertLevel > 0) alertDotColor else AccentCyan,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "RDR",
                style = MaterialTheme.typography.labelSmall.copy(
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp
                )
            )
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(alertDotColor)
            )
        }
        return
    }

    // Expanded Doppler Weather Radar Card
    val bounds = remember(track.definition.id) {
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
        var minZ = Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        for (s in track.samples) {
            if (s.x < minX) minX = s.x; if (s.x > maxX) maxX = s.x
            if (s.z < minZ) minZ = s.z; if (s.z > maxZ) maxZ = s.z
        }
        floatArrayOf(minX, maxX, minZ, maxZ)
    }
    val circuitPath = remember { Path() }
    val arrowPath = remember { Path() }

    val statusText = when (weather.condition) {
        WeatherCondition.HEAVY_RAIN -> "HEAVY"
        WeatherCondition.LIGHT_RAIN -> "SHOWER"
        WeatherCondition.DRYING -> "DRYING"
        WeatherCondition.DRY -> if (alertLevel == 1) "INCOMING" else "CLEAR"
    }

    Column(
        modifier = modifier
            .width(136.dp)
            .testTag("weather_radar_panel")
            .clip(RoundedCornerShape(12.dp))
            .background(PanelGlass)
            .border(
                width = if (alertLevel == 2) 1.25.dp else 0.75.dp,
                color = if (alertLevel == 2) RadarStormRed.copy(alpha = 0.85f) else HairlineBorder,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onToggleExpanded)
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        // Header row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(alertDotColor))
                Text(
                    text = "RADAR",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = AccentCyan,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp,
                        letterSpacing = 0.8.sp
                    )
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = alertDotColor,
                        fontWeight = FontWeight.Bold,
                        fontSize = 8.sp
                    )
                )
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Collapse weather radar",
                    tint = TextSecondary,
                    modifier = Modifier.size(12.dp)
                )
            }
        }

        // Clipped Doppler Radar Scope Canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(BgCarbon)
                .border(0.75.dp, Color(0x3300E5FF), RoundedCornerShape(8.dp))
                .clipToBounds()
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val cx = w * 0.5f
                val cy = h * 0.5f
                val scopeR = minOf(w, h) * 0.48f

                // 1. Subtle radial radar glass vignette on High/Ultra
                if (quality == GraphicsQuality.HIGH || quality == GraphicsQuality.ULTRA) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0xFF152432), BgCarbon),
                            center = Offset(cx, cy),
                            radius = scopeR * 1.45f
                        ),
                        radius = scopeR * 1.45f,
                        center = Offset(cx, cy)
                    )
                }

                // 2. Range rings & crosshairs scaled by quality tier
                val rings = when (quality) {
                    GraphicsQuality.LOW -> 1
                    GraphicsQuality.MEDIUM -> 2
                    else -> 3
                }
                val ringColor = Color(0x2E00E5FF)
                for (ri in 1..rings) {
                    drawCircle(
                        color = ringColor,
                        radius = scopeR * (ri / rings.toFloat()),
                        center = Offset(cx, cy),
                        style = Stroke(width = 1f)
                    )
                }
                if (quality != GraphicsQuality.LOW) {
                    drawLine(ringColor, Offset(0f, cy), Offset(w, cy), strokeWidth = 0.8f)
                    drawLine(ringColor, Offset(cx, 0f), Offset(cx, h), strokeWidth = 0.8f)
                }

                // 3. Classic Doppler precipitation cells (green -> yellow -> orange -> red core)
                val highRes = quality != GraphicsQuality.LOW
                for (i in 0 until DopplerRadarModel.MAX_CELLS) {
                    val cell = radarModel.cells[i]
                    if (!cell.active) continue
                    val px = cx + cell.nx * scopeR
                    val py = cy + cell.ny * scopeR
                    val r = cell.radius * scopeR
                    val a = cell.alpha

                    // Outer light rain band (green)
                    drawCircle(
                        color = RadarLightGreen.copy(alpha = a * 0.42f),
                        radius = r,
                        center = Offset(px, py)
                    )

                    // Moderate shower layer (yellow)
                    if (cell.intensity >= 0.42f) {
                        val yellowScale = if (highRes) 0.68f else 0.58f
                        drawCircle(
                            color = RadarModYellow.copy(alpha = a * (if (highRes) 0.58f else 0.7f)),
                            radius = r * yellowScale,
                            center = Offset(px, py)
                        )
                    }

                    // Heavy storm layer (orange) on Medium+
                    if (highRes && cell.intensity >= 0.66f) {
                        drawCircle(
                            color = RadarHeavyOrange.copy(alpha = a * 0.68f),
                            radius = r * 0.44f,
                            center = Offset(px, py)
                        )
                    }

                    // Intense storm core (racing red)
                    if (cell.intensity >= 0.76f) {
                        drawCircle(
                            color = RadarStormRed.copy(alpha = a * 0.85f),
                            radius = r * (if (highRes) 0.28f else 0.34f),
                            center = Offset(px, py)
                        )
                    }
                }

                // 4. Sweeping radar beam (Medium / High / Ultra)
                if (quality != GraphicsQuality.LOW) {
                    val sweep = radarModel.sweepAngleRad
                    val beamX = cx + cos(sweep) * scopeR * 1.15f
                    val beamY = cy + sin(sweep) * scopeR * 1.15f
                    if (quality == GraphicsQuality.HIGH || quality == GraphicsQuality.ULTRA) {
                        drawArc(
                            color = AccentCyan.copy(alpha = 0.14f),
                            startAngle = Math.toDegrees(sweep.toDouble()).toFloat() - 28f,
                            sweepAngle = 28f,
                            useCenter = true,
                            topLeft = Offset(cx - scopeR * 1.15f, cy - scopeR * 1.15f),
                            size = Size(scopeR * 2.3f, scopeR * 2.3f)
                        )
                    }
                    drawLine(
                        color = AccentCyan.copy(alpha = 0.58f),
                        start = Offset(cx, cy),
                        end = Offset(beamX, beamY),
                        strokeWidth = 1.4f
                    )
                }

                // 5. Active circuit layout silhouette (supports all 6 procedural circuits)
                val minX = bounds[0]; val maxX = bounds[1]
                val minZ = bounds[2]; val maxZ = bounds[3]
                val span = max(1f, max(maxX - minX, maxZ - minZ))
                val scale = (minOf(w, h) - 18f) / span
                val ox = (w - (maxX - minX) * scale) * 0.5f
                val oy = (h - (maxZ - minZ) * scale) * 0.5f

                fun mapX(wx: Float) = ox + (wx - minX) * scale
                fun mapY(wz: Float) = oy + (maxZ - wz) * scale

                circuitPath.reset()
                for (si in track.samples.indices step 6) {
                    val sp = track.samples[si]
                    val sx = mapX(sp.x); val sy = mapY(sp.z)
                    if (si == 0) circuitPath.moveTo(sx, sy) else circuitPath.lineTo(sx, sy)
                }
                circuitPath.close()
                drawPath(circuitPath, Color(0xAA0B0E14), style = Stroke(width = 4.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawPath(circuitPath, Color(0xFFF4F6F9), style = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))

                // 6. Car markers (white triangle for player, dots for rivals)
                for (car in cars) {
                    val mx = mapX(car.x); val my = mapY(car.z)
                    if (car.isPlayer) {
                        val hx = sin(car.heading); val hy = -cos(car.heading)
                        val px = -hy; val py = hx
                        arrowPath.reset()
                        arrowPath.moveTo(mx + hx * 5.5f, my + hy * 5.5f)
                        arrowPath.lineTo(mx - hx * 3.5f + px * 3.2f, my - hy * 3.5f + py * 3.2f)
                        arrowPath.lineTo(mx - hx * 3.5f - px * 3.2f, my - hy * 3.5f - py * 3.2f)
                        arrowPath.close()
                        drawPath(arrowPath, AccentCyan)
                    } else {
                        drawCircle(Color(car.colorArgb), radius = 2.6f, center = Offset(mx, my))
                    }
                }

                // 7. Wind vector arrow in top-left of scope (High / Ultra)
                if (quality == GraphicsQuality.HIGH || quality == GraphicsQuality.ULTRA) {
                    val wx0 = 14f; val wy0 = 14f
                    val wx1 = wx0 + radarModel.windDirX * 11f
                    val wy1 = wy0 + radarModel.windDirY * 11f
                    drawLine(TextPrimary.copy(alpha = 0.8f), Offset(wx0, wy0), Offset(wx1, wy1), strokeWidth = 1.6f)
                    drawCircle(AccentCyan, radius = 2.0f, center = Offset(wx1, wy1))
                }
            }
        }

        // Footer Doppler intensity legend (L / M / H) + wetness %
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                LegendChip("L", RadarLightGreen)
                LegendChip("M", RadarModYellow)
                LegendChip("H", RadarStormRed)
            }
            Text(
                text = "WET ${(weather.wetness * 100).toInt()}%",
                style = MaterialTheme.typography.labelSmall.copy(
                    color = if (weather.wetness > 0.25f) AccentCyan else TextSecondary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 8.sp
                )
            )
        }
    }
}

@Composable
private fun LegendChip(letter: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        Text(letter, style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, fontSize = 7.sp, fontWeight = FontWeight.Bold))
    }
}
