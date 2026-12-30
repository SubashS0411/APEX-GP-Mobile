package com.example.ui.hud

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.game.BenchSummary
import com.example.game.GameEngine
import com.example.game.GraphicsQuality
import com.example.game.PerfSnapshot
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.BgCarbon
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.PanelGraphite
import com.example.ui.theme.RacingRed
import com.example.ui.theme.SignalGold
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Compact flat-translucent telemetry profiler overlay (zero blur/shadow layers over Canvas).
 * Shows FPS, avg/p95/worst-10s frame times, 8 stage timings, draw ops/tris, geometries,
 * textures, JVM heap MB, pixel ratio, render resolution, and dynamic scale.
 */
@Composable
fun PerfOverlayPanel(
    perf: PerfSnapshot,
    quality: GraphicsQuality,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val fpsColor = when {
        perf.fps >= 50 -> SignalGreen
        perf.fps >= 30 -> SignalGold
        else -> RacingRed
    }
    val p95Color = when {
        perf.p95FrameMs <= 33.3f -> SignalGreen
        perf.p95FrameMs <= 50.0f -> SignalGold
        else -> RacingRed
    }
    val worstColor = when {
        perf.worstFrame10sMs <= 33.3f -> SignalGreen
        perf.worstFrame10sMs <= 50.0f -> SignalGold
        else -> RacingRed
    }
    val texMemLabel = if (perf.textureMemoryBytes >= 1_048_576L) {
        "%.2fMB".format(perf.textureMemoryBytes / 1_048_576f)
    } else {
        "${perf.textureMemoryBytes / 1024L}KB"
    }
    val tierTag = when {
        perf.batterySaverActive -> "30 BAT"
        perf.effectiveFpsCap == 30 -> "30 CAP"
        perf.autoDetectedQuality == quality -> "${quality.label} AUTO"
        else -> quality.label
    }

    Column(
        modifier = modifier
            .testTag("perf_overlay_chip")
            .widthIn(max = 360.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xD90A0E14))
            .border(0.75.dp, AccentCyan.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
            .padding(start = 8.dp, top = 2.dp, bottom = 6.dp, end = 2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MonoText("${perf.fps} FPS", fpsColor, bold = true, size = 10)
                MonoText("AVG %.1f".format(perf.avgFrameMs), TextPrimary, size = 9)
                MonoText("P95 %.1f".format(perf.p95FrameMs), p95Color, bold = true, size = 9)
                MonoText("10S %.1f".format(perf.worstFrame10sMs), worstColor, bold = true, size = 9)
                MonoText(tierTag, AccentCyan, bold = true, size = 8)
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("perf_dismiss_btn")
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Close profiler overlay",
                    tint = TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        // Per-stage timings (microseconds per displayed frame)
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            MonoText("INP %.1fus".format(perf.inputMs * 1000f), TextSecondary)
            MonoText("PHY %.1fus".format(perf.physicsMs * 1000f), TextSecondary)
            MonoText("AI %.1fus".format(perf.aiMs * 1000f), TextSecondary)
            MonoText("RAC %.1fus".format(perf.raceLogicMs * 1000f), TextSecondary)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            MonoText("RND %.1fus".format(perf.renderSubmitMs * 1000f), AccentCyan)
            MonoText("HUD %.1fus".format(perf.hudComposeMs * 1000f), TextSecondary)
            MonoText("FX %.1fus".format(perf.particlesMs * 1000f), TextSecondary)
            MonoText("AMB %.1fus".format(perf.ambientActorsMs * 1000f), TextSecondary)
        }
        // Draw / cache / memory / resolution line
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            MonoText("DRW ${perf.drawOps}", TextPrimary)
            MonoText("TRI ${perf.triangles}", TextSecondary)
            MonoText("GEO ${perf.geometriesCount}", TextSecondary)
            MonoText("TEX ${perf.texturesCount}", TextSecondary)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            MonoText("HEAP ${perf.heapUsedMb}/${perf.heapMaxMb}MB", TextPrimary)
            MonoText("TMEM $texMemLabel", TextSecondary)
            MonoText("DPR %.2f".format(perf.pixelRatio), TextSecondary)
            MonoText("${perf.renderWidthPx}x${perf.renderHeightPx} %.2fx".format(perf.dynamicScale), AccentCyan)
        }
    }
}

@Composable
fun BenchRunningPill(
    elapsedSec: Float,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .testTag("bench_running_pill")
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xE60B1220))
            .border(1.dp, AccentCyan, RoundedCornerShape(10.dp))
            .padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MonoText(
            "BENCH ${elapsedSec.toInt()}s / ${GameEngine.BENCH_DURATION_SEC.toInt()}s",
            AccentCyan,
            bold = true,
            size = 10
        )
        Box(
            modifier = Modifier
                .height(48.dp)
                .testTag("bench_cancel_btn")
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onCancel)
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "CANCEL",
                style = MaterialTheme.typography.labelSmall.copy(
                    color = RacingRed,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp
                )
            )
        }
    }
}

@Composable
fun BenchSummaryDialog(
    summary: BenchSummary,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val passBudget = summary.p95FrameMs <= 33.33f && summary.framesOver50ms == 0
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xC60A0D12))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .safeDrawingPadding()
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .testTag("bench_summary_dialog")
                .clip(RoundedCornerShape(16.dp))
                .background(PanelGraphite)
                .border(1.dp, if (passBudget) SignalGreen else SignalGold, RoundedCornerShape(16.dp))
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "3-MIN BENCHMARK",
                    style = MaterialTheme.typography.titleMedium.copy(color = TextPrimary, fontWeight = FontWeight.Bold)
                )
                Text(
                    if (passBudget) "PASS TARGET" else "NEEDS TUNING",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = if (passBudget) SignalGreen else SignalGold,
                        fontWeight = FontWeight.Bold
                    )
                )
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MetricCell("AVG FPS", "${summary.avgFps}", AccentCyan, Modifier.weight(1f))
                MetricCell("AVG MS", "%.1f".format(summary.avgFrameMs), TextPrimary, Modifier.weight(1f))
                MetricCell("P95 MS", "%.1f".format(summary.p95FrameMs), if (summary.p95FrameMs <= 33.3f) SignalGreen else RacingRed, Modifier.weight(1f))
                MetricCell("WORST", "%.1f".format(summary.worstFrameMs), if (summary.worstFrameMs <= 50f) SignalGreen else RacingRed, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MetricCell(">33MS", "${summary.framesOver33ms}", SignalGold, Modifier.weight(1f))
                MetricCell(">50MS", "${summary.framesOver50ms}", if (summary.framesOver50ms == 0) SignalGreen else RacingRed, Modifier.weight(1f))
                MetricCell("DRAW", "${summary.avgDrawOps}", TextPrimary, Modifier.weight(1f))
                MetricCell("HEAP", "${summary.peakHeapMb}MB", TextSecondary, Modifier.weight(1f))
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(BgCarbon)
                    .border(0.75.dp, HairlineBorder, RoundedCornerShape(8.dp))
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    "TOP BOTTLENECKS (BY MEASURED TIME)",
                    style = MaterialTheme.typography.labelSmall.copy(color = AccentCyan, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                )
                summary.topBottlenecks.forEachIndexed { idx, line ->
                    MonoText("${idx + 1}. $line", TextPrimary, size = 9)
                }
            }

            Spacer(Modifier.height(2.dp))
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = BgCarbon),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("bench_summary_done_btn")
            ) {
                Text("DONE", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun MetricCell(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, fontSize = 8.sp))
        Text(
            value,
            style = MaterialTheme.typography.labelLarge.copy(
                color = color,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
            )
        )
    }
}

@Composable
private fun MonoText(text: String, color: Color, bold: Boolean = false, size: Int = 8) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(
            color = color,
            fontFamily = FontFamily.Monospace,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            fontSize = size.sp
        )
    )
}
