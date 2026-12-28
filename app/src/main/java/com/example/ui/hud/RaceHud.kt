package com.example.ui.hud

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.game.GraphicsQuality
import com.example.game.HudSnapshot
import com.example.game.RacePhase
import com.example.game.track.TrackGenerator
import com.example.game.vehicle.Vehicle
import com.example.ui.screens.formatTime
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.BgCarbon
import com.example.ui.theme.FastestPurple
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.PanelGlass
import com.example.ui.theme.RacingRed
import com.example.ui.theme.SignalGold
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

@Composable
fun RaceHud(
    hud: HudSnapshot,
    track: TrackGenerator,
    cars: List<Vehicle>,
    onSteerLeft: (Boolean) -> Unit,
    onSteerRight: (Boolean) -> Unit,
    onThrottle: (Boolean) -> Unit,
    onBrake: (Boolean) -> Unit,
    onHandbrake: (Boolean) -> Unit,
    onBoost: (Boolean) -> Unit,
    onCycleCamera: () -> Unit,
    onResetTrack: () -> Unit,
    onToggleMute: () -> Unit,
    onPause: () -> Unit,
    onAcceptLowerQuality: (GraphicsQuality) -> Unit,
    onDismissLowerQuality: () -> Unit
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        val isWide = maxWidth >= 600.dp

        // Top-Left: Position badge + 4-driver leaderboard tower
        Column(
            modifier = Modifier.align(Alignment.TopStart),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(PanelGlass)
                    .border(0.75.dp, HairlineBorder, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "P${hud.position}",
                    style = MaterialTheme.typography.headlineMedium.copy(
                        color = if (hud.position == 1) SignalGold else TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                )
                Text(
                    text = "/4",
                    style = MaterialTheme.typography.labelMedium.copy(color = TextSecondary),
                    modifier = Modifier.padding(bottom = 3.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = hud.circuitName.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(color = AccentCyan, letterSpacing = 0.8.sp),
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            }

            // Compact 4-car timing tower
            Column(
                modifier = Modifier
                    .width(if (isWide) 168.dp else 138.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(PanelGlass)
                    .border(0.75.dp, HairlineBorder, RoundedCornerShape(10.dp))
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                for (row in hud.leaderboard) {
                    val isFl = row.id == hud.fastestLapHolderId && hud.fastestLapSec > 0f
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (row.isPlayer) RacingRed.copy(alpha = 0.28f) else Color.Transparent)
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${row.position}",
                            style = MaterialTheme.typography.labelSmall.copy(color = TextPrimary, fontWeight = FontWeight.Bold),
                            modifier = Modifier.width(12.dp)
                        )
                        Box(Modifier.size(width = 3.dp, height = 11.dp).background(Color(row.colorArgb)))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = row.code,
                            style = MaterialTheme.typography.labelSmall.copy(color = TextPrimary, fontWeight = if (row.isPlayer) FontWeight.Bold else FontWeight.Normal),
                            modifier = Modifier.weight(1f)
                        )
                        if (isFl) {
                            Text(
                                text = "FL",
                                style = MaterialTheme.typography.labelSmall.copy(color = Color.White, fontSize = 7.sp, fontWeight = FontWeight.Bold),
                                modifier = Modifier
                                    .padding(end = 4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(FastestPurple)
                                    .padding(horizontal = 3.dp)
                            )
                        }
                        Text(
                            text = if (row.position == 1) "LEAD" else "+%.1f".format(row.gapSeconds),
                            style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, fontSize = 9.sp)
                        )
                    }
                }
            }

            if (isWide) {
                TrackMinimap(
                    track = track,
                    cars = cars,
                    snapshotKey = hud.raceTimeSec,
                    modifier = Modifier.size(116.dp)
                )
            }
        }

        // Top-Right: Utility IconButtons (48dp touch targets) + Lap Timing Card
        Column(
            modifier = Modifier.align(Alignment.TopEnd),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(PanelGlass)
                    .border(0.75.dp, HairlineBorder, RoundedCornerShape(12.dp)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onCycleCamera, modifier = Modifier.testTag("hud_camera_btn")) {
                    Icon(Icons.Filled.Videocam, contentDescription = "Switch camera", tint = TextPrimary, modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = onResetTrack, modifier = Modifier.testTag("hud_reset_btn")) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Reset car to track", tint = TextPrimary, modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = onToggleMute, modifier = Modifier.testTag("hud_mute_btn")) {
                    Icon(
                        if (hud.muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = "Toggle audio",
                        tint = if (hud.muted) TextSecondary else AccentCyan,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onPause, modifier = Modifier.testTag("hud_pause_btn")) {
                    Icon(Icons.Filled.Pause, contentDescription = "Pause race", tint = TextPrimary, modifier = Modifier.size(22.dp))
                }
            }

            // Lap & Delta Telemetry Card
            Column(
                modifier = Modifier
                    .width(if (isWide) 158.dp else 136.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(PanelGlass)
                    .border(0.75.dp, HairlineBorder, RoundedCornerShape(10.dp))
                    .padding(horizontal = 9.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("LAP ${hud.lap}/${hud.totalLaps}", style = MaterialTheme.typography.labelLarge.copy(color = AccentCyan, fontSize = 12.sp))
                    Text(formatTime(hud.raceTimeSec), style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary))
                }
                TimingRow("CUR", formatTime(hud.currentLapSec), TextPrimary)
                if (hud.lastLapSec > 0f) {
                    TimingRow("LAST", formatTime(hud.lastLapSec), TextSecondary)
                }
                if (hud.bestLapSec > 0f) {
                    TimingRow("BEST", formatTime(hud.bestLapSec), FastestPurple)
                }
                if (hud.lap > 1 && hud.bestLapSec > 0f) {
                    val deltaStr = "%+.2fs".format(hud.lapDeltaSec)
                    val deltaCol = if (hud.lapDeltaSec <= 0f) SignalGreen else RacingRed
                    TimingRow("DELTA", deltaStr, deltaCol)
                }
            }

            if (!isWide) {
                TrackMinimap(
                    track = track,
                    cars = cars,
                    snapshotKey = hud.raceTimeSec,
                    modifier = Modifier.size(96.dp)
                )
            }
        }

        // Center Start Lights / Warnings / Banners / Perf Overlay / Auto-Lower Quality Prompt
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = if (isWide) 8.dp else 124.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (hud.showPerfOverlay) {
                Row(
                    modifier = Modifier
                        .testTag("perf_overlay_chip")
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xCC0A0E14))
                        .border(0.75.dp, AccentCyan.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${hud.perf.fps} FPS",
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = if (hud.perf.fps >= 50) SignalGreen else if (hud.perf.fps >= 38) SignalGold else RacingRed,
                            fontWeight = FontWeight.Bold
                        )
                    )
                    Text("DRW ${hud.perf.drawOps}", style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, fontSize = 9.sp))
                    Text("TRI ${hud.perf.triangles}", style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, fontSize = 9.sp))
                    Text(hud.quality.label, style = MaterialTheme.typography.labelSmall.copy(color = AccentCyan, fontSize = 9.sp))
                }
            }

            hud.perf.suggestedLowerQuality?.let { lower ->
                Row(
                    modifier = Modifier
                        .testTag("auto_lower_banner")
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xE6141923))
                        .border(1.dp, SignalGold, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "LOW FPS · TRY ${lower.label}",
                        style = MaterialTheme.typography.labelSmall.copy(color = SignalGold, fontWeight = FontWeight.Bold)
                    )
                    Box(
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("auto_lower_accept_btn")
                            .clip(RoundedCornerShape(8.dp))
                            .background(SignalGold)
                            .clickable { onAcceptLowerQuality(lower) }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("APPLY", style = MaterialTheme.typography.labelSmall.copy(color = BgCarbon, fontWeight = FontWeight.Bold))
                    }
                    Box(
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("auto_lower_dismiss_btn")
                            .clip(RoundedCornerShape(8.dp))
                            .border(0.75.dp, HairlineBorder, RoundedCornerShape(8.dp))
                            .clickable(onClick = onDismissLowerQuality)
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("OK", style = MaterialTheme.typography.labelSmall.copy(color = TextPrimary))
                    }
                }
            }

            if (hud.phase == RacePhase.COUNTDOWN || hud.phase == RacePhase.GO) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xD80B0E14))
                        .border(1.dp, HairlineBorder, RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (i in 1..5) {
                        val lit = hud.phase == RacePhase.COUNTDOWN && i <= hud.countdownLights
                        val go = hud.phase == RacePhase.GO
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        go -> SignalGreen
                                        lit -> RacingRed
                                        else -> Color(0xFF232A36)
                                    }
                                )
                                .border(1.dp, Color(0x44FFFFFF), CircleShape)
                        )
                    }
                }
                if (hud.phase == RacePhase.GO) {
                    Text(
                        text = "GO!",
                        style = MaterialTheme.typography.displayLarge.copy(color = SignalGreen, fontSize = 42.sp, letterSpacing = 3.sp)
                    )
                }
            }

            if (hud.wrongWay) {
                WarningBadge("WRONG WAY", RacingRed)
            } else if (hud.offTrack) {
                WarningBadge("OFF TRACK", SignalGold)
            }

            hud.centerBanner?.let { banner ->
                val bg = if (hud.centerBannerPurple) FastestPurple else PanelGlass
                val border = if (hud.centerBannerPurple) Color.White.copy(alpha = 0.7f) else AccentCyan
                Text(
                    text = banner,
                    style = MaterialTheme.typography.titleMedium.copy(
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.6.sp
                    ),
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(bg)
                        .border(1.dp, border, RoundedCornerShape(10.dp))
                        .padding(horizontal = 16.dp, vertical = 7.dp)
                )
            }
        }

        // Bottom-Center: Speedometer, Gear, 15 RPM shift LEDs, Boost bar & DRS/DRIFT badges
        TelemetryCluster(
            hud = hud,
            isWide = isWide,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = if (isWide) 6.dp else 138.dp)
        )

        // Bottom-Left: Multi-touch Steering + Drift
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.Start
        ) {
            HoldControlButton(
                label = "DRIFT",
                accent = SignalGold,
                width = 92.dp,
                height = 48.dp,
                tag = "btn_drift",
                onPressChange = onHandbrake
            )
            if (hud.tiltEnabled) {
                Box(
                    modifier = Modifier
                        .width(156.dp)
                        .height(64.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(PanelGlass)
                        .border(1.dp, AccentCyan, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("TILT STEER ON", style = MaterialTheme.typography.labelLarge.copy(color = AccentCyan, letterSpacing = 1.sp))
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HoldControlButton(
                        label = "◀",
                        accent = AccentCyan,
                        width = 76.dp,
                        height = 68.dp,
                        tag = "btn_steer_left",
                        onPressChange = onSteerLeft
                    )
                    HoldControlButton(
                        label = "▶",
                        accent = AccentCyan,
                        width = 76.dp,
                        height = 68.dp,
                        tag = "btn_steer_right",
                        onPressChange = onSteerRight
                    )
                }
            }
        }

        // Bottom-Right: Multi-touch Boost, Brake & Gas
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.End
        ) {
            HoldControlButton(
                label = "BOOST ${(hud.boostEnergy * 100).toInt()}%",
                accent = AccentCyan,
                width = 112.dp,
                height = 48.dp,
                tag = "btn_boost",
                onPressChange = onBoost
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HoldControlButton(
                    label = "BRK",
                    accent = RacingRed,
                    width = 72.dp,
                    height = 68.dp,
                    tag = "btn_brake",
                    onPressChange = onBrake
                )
                HoldControlButton(
                    label = "GAS",
                    accent = SignalGreen,
                    width = 86.dp,
                    height = 68.dp,
                    tag = "btn_gas",
                    onPressChange = onThrottle
                )
            }
        }
    }
}

@Composable
private fun TelemetryCluster(hud: HudSnapshot, isWide: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .width(if (isWide) 256.dp else 214.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(PanelGlass)
            .border(0.75.dp, HairlineBorder, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        // 15 segmented RPM shift LEDs (cyan -> gold -> racing red)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            val activeCount = (hud.rpmFraction * 15f).toInt().coerceIn(0, 15)
            for (i in 0 until 15) {
                val ledColor = when {
                    i < 7 -> AccentCyan
                    i < 11 -> SignalGold
                    else -> RacingRed
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(6.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (i < activeCount) ledColor else Color(0xFF1F2733))
                )
            }
        }

        // Speed + Gear + Status pills
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(horizontalAlignment = Alignment.Start, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                StatusChip("DRS", hud.drsActive, SignalGreen)
                StatusChip("DRIFT", hud.handbrake, SignalGold)
            }

            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "${hud.speedKmh}",
                    style = MaterialTheme.typography.headlineLarge.copy(
                        color = if (hud.boosting) AccentCyan else TextPrimary,
                        fontSize = if (isWide) 38.sp else 32.sp,
                        fontWeight = FontWeight.Bold
                    )
                )
                Text(
                    text = "KM/H",
                    style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, fontSize = 9.sp),
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(BgCarbon)
                    .border(1.dp, if (hud.rpmFraction > 0.9f) RacingRed else AccentCyan, RoundedCornerShape(9.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "${hud.gear}",
                    style = MaterialTheme.typography.headlineMedium.copy(color = TextPrimary, fontWeight = FontWeight.Bold)
                )
            }
        }

        // Boost energy bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(BgCarbon)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(hud.boostEnergy.coerceIn(0f, 1f))
                    .height(6.dp)
                    .background(if (hud.boosting) Color.White else AccentCyan)
            )
        }
    }
}

@Composable
private fun StatusChip(text: String, active: Boolean, activeColor: Color) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(
            color = if (active) BgCarbon else TextSecondary,
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold
        ),
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(if (active) activeColor else BgCarbon)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

@Composable
private fun TimingRow(label: String, value: String, color: Color) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, fontSize = 8.sp))
        Text(value, style = MaterialTheme.typography.labelSmall.copy(color = color, fontWeight = FontWeight.Bold, fontSize = 10.sp))
    }
}

@Composable
private fun WarningBadge(text: String, color: Color) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium.copy(
            color = BgCarbon,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.6.sp
        ),
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color)
            .padding(horizontal = 16.dp, vertical = 5.dp)
    )
}

@Composable
private fun TrackMinimap(
    track: TrackGenerator,
    cars: List<Vehicle>,
    snapshotKey: Float,
    modifier: Modifier = Modifier
) {
    val bounds = remember(track.definition.id) {
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
        var minZ = Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        for (s in track.samples) {
            if (s.x < minX) minX = s.x; if (s.x > maxX) maxX = s.x
            if (s.z < minZ) minZ = s.z; if (s.z > maxZ) maxZ = s.z
        }
        floatArrayOf(minX, maxX, minZ, maxZ)
    }

    val minimapPath = remember { Path() }
    val triPath = remember { Path() }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(PanelGlass)
            .border(0.75.dp, HairlineBorder, RoundedCornerShape(12.dp))
            .padding(7.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Reference snapshotKey so minimap updates at HUD cadence (12 Hz)
            if (snapshotKey < 0f) return@Canvas
            val minX = bounds[0]; val maxX = bounds[1]
            val minZ = bounds[2]; val maxZ = bounds[3]
            val span = max(1f, max(maxX - minX, maxZ - minZ))
            val scale = (minOf(size.width, size.height) - 8f) / span
            val ox = (size.width - (maxX - minX) * scale) * 0.5f
            val oy = (size.height - (maxZ - minZ) * scale) * 0.5f

            fun mapX(wx: Float) = ox + (wx - minX) * scale
            fun mapY(wz: Float) = oy + (maxZ - wz) * scale

            minimapPath.reset()
            val step = 6
            for (i in track.samples.indices step step) {
                val sp = track.samples[i]
                val px = mapX(sp.x); val py = mapY(sp.z)
                if (i == 0) minimapPath.moveTo(px, py) else minimapPath.lineTo(px, py)
            }
            minimapPath.close()
            drawPath(
                path = minimapPath,
                color = Color(0xFF475569),
                style = Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = minimapPath,
                color = Color(0xFFCBD5E1),
                style = Stroke(width = 1.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // Start/finish dot
            val s0 = track.samples.firstOrNull()
            if (s0 != null) {
                drawCircle(Color.White, radius = 3.2f, center = Offset(mapX(s0.x), mapY(s0.z)))
            }

            // Car dots + player heading arrow
            for (car in cars) {
                val cx = mapX(car.x)
                val cy = mapY(car.z)
                if (car.isPlayer) {
                    val hx = sin(car.heading)
                    val hy = -cos(car.heading)
                    val px = -hy
                    val py = hx
                    triPath.reset()
                    triPath.moveTo(cx + hx * 7f, cy + hy * 7f)
                    triPath.lineTo(cx - hx * 4.5f + px * 4.2f, cy - hy * 4.5f + py * 4.2f)
                    triPath.lineTo(cx - hx * 4.5f - px * 4.2f, cy - hy * 4.5f - py * 4.2f)
                    triPath.close()
                    drawCircle(AccentCyan.copy(alpha = 0.35f), radius = 8f, center = Offset(cx, cy))
                    drawPath(triPath, color = Color.White)
                } else {
                    drawCircle(Color(car.colorArgb), radius = 3.8f, center = Offset(cx, cy))
                }
            }
        }
    }
}

@Composable
private fun HoldControlButton(
    label: String,
    accent: Color,
    width: Dp,
    height: Dp,
    tag: String,
    onPressChange: (Boolean) -> Unit
) {
    var pressed by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .width(width)
            .height(height)
            .testTag(tag)
            .clip(RoundedCornerShape(14.dp))
            .background(if (pressed) accent.copy(alpha = 0.38f) else PanelGlass)
            .border(
                width = if (pressed) 2.dp else 1.dp,
                color = if (pressed) accent else accent.copy(alpha = 0.55f),
                shape = RoundedCornerShape(14.dp)
            )
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    onPressChange(true)
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val stillDown = event.changes.any { it.id == down.id && it.pressed }
                            if (!stillDown) break
                        }
                    } finally {
                        pressed = false
                        onPressChange(false)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium.copy(
                color = if (pressed) Color.White else accent,
                fontWeight = FontWeight.Bold,
                fontSize = if (label.length > 5) 12.sp else 16.sp
            )
        )
    }
}
