package com.example.ui.hud

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import com.example.game.TelemetrySnapshot
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.BgCarbon
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.PanelGlass
import com.example.ui.theme.RacingRed
import com.example.ui.theme.SignalGold
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Relative touch-drag steering zone: drag anywhere inside left pad relative to touch-down point
 * for smooth analog steering (-1..+1), springing cleanly back to center on release.
 */
@Composable
fun AnalogSteerPad(
    onAnalogSteer: (steer: Float, active: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var dragging by remember { mutableStateOf(false) }
    var steerNorm by remember { mutableFloatStateOf(0f) }
    val latestAnalogSteer by rememberUpdatedState(onAnalogSteer)

    Box(
        modifier = modifier
            .width(168.dp)
            .height(72.dp)
            .testTag("analog_steer_zone")
            .clip(RoundedCornerShape(16.dp))
            .background(if (dragging) AccentCyan.copy(alpha = 0.20f) else PanelGlass)
            .border(
                width = if (dragging) 2.dp else 1.dp,
                color = if (dragging) AccentCyan else AccentCyan.copy(alpha = 0.55f),
                shape = RoundedCornerShape(16.dp)
            )
            .pointerInput(Unit) {
                val maxRangePx = 76.dp.toPx().coerceAtLeast(1f)
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val startX = down.position.x
                    dragging = true
                    steerNorm = 0f
                    latestAnalogSteer(0f, true)
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val ch = event.changes.firstOrNull { it.id == down.id }
                            if (ch == null || !ch.pressed) break
                            val dx = ch.position.x - startX
                            val value = (dx / maxRangePx).coerceIn(-1f, 1f)
                            steerNorm = value
                            latestAnalogSteer(value, true)
                            ch.consume()
                        }
                    } finally {
                        dragging = false
                        steerNorm = 0f
                        latestAnalogSteer(0f, false)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(42.dp).padding(horizontal = 14.dp)) {
            val midY = size.height * 0.5f
            val midX = size.width * 0.5f
            val thumbX = midX + steerNorm * (size.width * 0.42f)
            drawLine(
                color = HairlineBorder,
                start = Offset(0f, midY),
                end = Offset(size.width, midY),
                strokeWidth = 4f,
                cap = StrokeCap.Round
            )
            drawLine(
                color = AccentCyan.copy(alpha = 0.75f),
                start = Offset(midX, midY),
                end = Offset(thumbX, midY),
                strokeWidth = 6f,
                cap = StrokeCap.Round
            )
            drawCircle(
                color = if (dragging) Color.White else AccentCyan,
                radius = if (dragging) 12f else 9f,
                center = Offset(thumbX, midY)
            )
        }
        Text(
            text = if (dragging) "STEER ${(steerNorm * 100).toInt()}%" else "DRAG STEER",
            style = MaterialTheme.typography.labelSmall.copy(
                color = if (dragging) Color.White else AccentCyan,
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            ),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp)
        )
    }
}

/**
 * Compact Physics Debug Card toggled alongside the triple-tap / F3 perf overlay.
 * Shows live lateral/longitudinal g, body slip, grip-usage bar, lock-up indicator,
 * and per-wheel slip angles + tyre force vectors.
 */
@Composable
fun PhysicsDebugCard(
    telemetry: TelemetrySnapshot,
    modifier: Modifier = Modifier
) {
    val gripFrac = (telemetry.gripUsagePct / 100f).coerceIn(0f, 1f)
    val gripColor = when {
        gripFrac >= 0.96f -> RacingRed
        gripFrac >= 0.82f -> SignalGold
        else -> SignalGreen
    }

    Row(
        modifier = modifier
            .testTag("physics_debug_card")
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xD40A0E14))
            .border(0.75.dp, HairlineBorder, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Mini 4-wheel force-vector diagram
        Canvas(modifier = Modifier.size(width = 48.dp, height = 56.dp)) {
            val w = size.width
            val h = size.height
            // Chassis outline
            drawRect(
                color = Color(0xFF334155),
                topLeft = Offset(w * 0.30f, h * 0.14f),
                size = Size(w * 0.40f, h * 0.72f),
                style = Stroke(width = 1.5f)
            )
            val centers = arrayOf(
                Offset(w * 0.18f, h * 0.24f), // FL
                Offset(w * 0.82f, h * 0.24f), // FR
                Offset(w * 0.18f, h * 0.76f), // RL
                Offset(w * 0.82f, h * 0.76f)  // RR
            )
            val latN = floatArrayOf(telemetry.flLatN, telemetry.frLatN, telemetry.rlLatN, telemetry.rrLatN)
            val lonN = floatArrayOf(telemetry.flLongN, telemetry.frLongN, telemetry.rlLongN, telemetry.rrLongN)
            val slips = floatArrayOf(telemetry.flSlipDeg, telemetry.frSlipDeg, telemetry.rlSlipDeg, telemetry.rrSlipDeg)
            val forceScale = 1f / 900f // ~9 kN -> ~10 px vector

            for (i in 0 until 4) {
                val c = centers[i]
                val sCol = if (kotlin.math.abs(slips[i]) > 10f) RacingRed else AccentCyan
                drawRect(
                    color = sCol.copy(alpha = 0.75f),
                    topLeft = Offset(c.x - 3.5f, c.y - 6f),
                    size = Size(7f, 12f)
                )
                val vx = (latN[i] * forceScale).coerceIn(-14f, 14f)
                val vy = (-lonN[i] * forceScale).coerceIn(-14f, 14f)
                drawLine(
                    color = SignalGold,
                    start = c,
                    end = Offset(c.x + vx, c.y + vy),
                    strokeWidth = 2f,
                    cap = StrokeCap.Round
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    String.format(Locale.US, "LAT %+.1fg", telemetry.latG),
                    style = MaterialTheme.typography.labelSmall.copy(color = AccentCyan, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                )
                Text(
                    String.format(Locale.US, "LON %+.1fg", telemetry.longG),
                    style = MaterialTheme.typography.labelSmall.copy(color = TextPrimary, fontSize = 8.sp)
                )
                if (telemetry.anyLocked) {
                    Text(
                        "LOCK",
                        style = MaterialTheme.typography.labelSmall.copy(color = RacingRed, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                    )
                }
            }
            Text(
                String.format(
                    Locale.US,
                    "SLIP %+.1f° · F %.1f/%.1f · R %.1f/%.1f",
                    telemetry.bodySlipDeg,
                    telemetry.flSlipDeg,
                    telemetry.frSlipDeg,
                    telemetry.rlSlipDeg,
                    telemetry.rrSlipDeg
                ),
                style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, fontSize = 7.sp)
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("GRIP", style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, fontSize = 7.sp))
                Box(Modifier.width(86.dp).height(5.dp).clip(RoundedCornerShape(2.dp)).background(BgCarbon)) {
                    Box(Modifier.fillMaxWidth(gripFrac).height(5.dp).background(gripColor))
                }
                Text("${telemetry.gripUsagePct}%", style = MaterialTheme.typography.labelSmall.copy(color = gripColor, fontSize = 7.sp, fontWeight = FontWeight.Bold))
            }
        }
    }
}
