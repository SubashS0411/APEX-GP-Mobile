package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.game.CameraMode
import com.example.game.DriverRaceStanding
import com.example.game.GraphicsQuality
import com.example.career.WeekendPayout
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.BgCarbon
import com.example.ui.theme.FastestPurple
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.PanelGraphite
import com.example.ui.theme.RacingRed
import com.example.ui.theme.SignalGold
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun PauseMenu(
    cameraMode: CameraMode,
    quality: GraphicsQuality,
    muted: Boolean,
    showPerfOverlay: Boolean,
    tiltEnabled: Boolean,
    tiltSupported: Boolean,
    onResume: () -> Unit,
    onRestart: () -> Unit,
    onExit: () -> Unit,
    onCycleCamera: () -> Unit,
    onSelectQuality: (GraphicsQuality) -> Unit,
    onToggleMute: () -> Unit,
    onTogglePerfOverlay: () -> Unit,
    onToggleTilt: () -> Unit
) {
    BackHandler(onBack = onResume)
    Box(
        modifier = Modifier.fillMaxSize().background(Color(0xBC0A0D12)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 370.dp)
                .fillMaxWidth()
                .padding(18.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(PanelGraphite)
                .border(1.dp, HairlineBorder, RoundedCornerShape(18.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("PAUSED", style = MaterialTheme.typography.headlineLarge.copy(color = TextPrimary))
            Text("GRAPHICS QUALITY", style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, letterSpacing = 1.sp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (q in GraphicsQuality.entries) {
                    val active = q == quality
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("pause_gfx_${q.name.lowercase()}")
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) AccentCyan.copy(alpha = 0.22f) else BgCarbon)
                            .border(1.dp, if (active) AccentCyan else HairlineBorder, RoundedCornerShape(10.dp))
                            .clickable { onSelectQuality(q) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (q == GraphicsQuality.MEDIUM) "MED" else q.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = if (active) AccentCyan else TextPrimary,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                            )
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickTile("CAMERA", cameraMode.label, false, "pause_cam_btn", onCycleCamera, Modifier.weight(1f))
                QuickTile("PERF HUD", if (showPerfOverlay) "ON" else "OFF", showPerfOverlay, "pause_perf_btn", onTogglePerfOverlay, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickTile("SOUND", if (muted) "OFF" else "ON", !muted, "pause_mute_btn", onToggleMute, Modifier.weight(1f))
                if (tiltSupported) {
                    QuickTile("STEER", if (tiltEnabled) "TILT" else "TOUCH", tiltEnabled, "pause_tilt_btn", onToggleTilt, Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(2.dp))
            Button(
                onClick = onResume,
                colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = BgCarbon),
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("resume_btn")
            ) { Text("RESUME", fontWeight = FontWeight.Bold) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onRestart, modifier = Modifier.weight(1f).height(48.dp).testTag("restart_btn")) {
                    Text("RESTART", color = TextPrimary)
                }
                OutlinedButton(onClick = onExit, modifier = Modifier.weight(1f).height(48.dp).testTag("exit_race_btn")) {
                    Text("EXIT", color = TextSecondary)
                }
            }
        }
    }
}

@Composable
private fun QuickTile(label: String, value: String, hi: Boolean, tag: String, onClick: () -> Unit, modifier: Modifier) {
    Column(
        modifier = modifier
            .height(52.dp)
            .testTag(tag)
            .clip(RoundedCornerShape(10.dp))
            .background(if (hi) AccentCyan.copy(alpha = 0.16f) else BgCarbon)
            .border(1.dp, if (hi) AccentCyan else HairlineBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary))
        Text(value, style = MaterialTheme.typography.labelLarge.copy(color = if (hi) AccentCyan else TextPrimary))
    }
}

@Composable
fun ResultsScreen(
    circuitName: String,
    leaderboard: List<DriverRaceStanding>,
    fastestLapHolderId: String,
    isCareerRace: Boolean,
    payout: WeekendPayout?,
    onRaceAgain: () -> Unit,
    onContinueToPaddock: () -> Unit
) {
    BackHandler(onBack = onContinueToPaddock)
    val player = leaderboard.firstOrNull { it.isPlayer }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xC20A0D12))
            .safeDrawingPadding()
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(PanelGraphite)
                .border(1.dp, HairlineBorder, RoundedCornerShape(18.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(circuitName.uppercase(), style = MaterialTheme.typography.labelSmall.copy(color = AccentCyan, letterSpacing = 1.2.sp))
                    Text("FINISHED P${player?.position ?: "-"}", style = MaterialTheme.typography.headlineLarge.copy(color = TextPrimary))
                }
                Icon(
                    Icons.Filled.EmojiEvents, contentDescription = "Finish trophy",
                    tint = when (player?.position) { 1 -> SignalGold; 2 -> Color(0xFFE2E8F0); 3 -> Color(0xFFCD7F32); else -> TextSecondary },
                    modifier = Modifier.size(38.dp)
                )
            }

            // Career Weekend Payout Breakdown
            if (isCareerRace && payout != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(BgCarbon)
                        .border(0.75.dp, AccentCyan.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    PayoutPill("+${payout.championshipPoints}", "PTS", AccentCyan)
                    PayoutPill("+$${payout.totalMoney / 1000}K", "EARNED", SignalGreen)
                    PayoutPill("+${payout.rdPoints}", "R&D", SignalGold)
                    PayoutPill("${if (payout.reputationDelta >= 0) "+" else ""}${payout.reputationDelta}", "REP", TextPrimary)
                }
            }

            // 4-car Classification
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                for (row in leaderboard) {
                    val isFl = row.id == fastestLapHolderId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (row.isPlayer) RacingRed.copy(alpha = 0.24f) else BgCarbon)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("P${row.position}", style = MaterialTheme.typography.labelLarge.copy(color = TextPrimary), modifier = Modifier.width(30.dp))
                        Box(Modifier.size(width = 4.dp, height = 16.dp).background(Color(row.colorArgb)))
                        Spacer(Modifier.width(8.dp))
                        Text(row.name, style = MaterialTheme.typography.titleMedium.copy(color = TextPrimary, fontSize = 14.sp), modifier = Modifier.weight(1f))
                        if (isFl) {
                            Text("FL", style = MaterialTheme.typography.labelSmall.copy(color = Color.White, fontWeight = FontWeight.Bold),
                                modifier = Modifier.padding(end = 6.dp).clip(RoundedCornerShape(3.dp)).background(FastestPurple).padding(horizontal = 5.dp, vertical = 1.dp))
                        }
                        Text(
                            if (row.position == 1 && row.finished) formatTime(row.totalTimeSec) else "+%.2fs".format(row.gapSeconds),
                            style = MaterialTheme.typography.labelMedium.copy(color = TextPrimary)
                        )
                    }
                }
            }

            // Player per-lap times
            player?.let { p ->
                if (p.lapTimes.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        p.lapTimes.forEachIndexed { idx, lt ->
                            val isBest = lt == p.bestLapSec
                            Column(
                                modifier = Modifier.weight(1f).clip(RoundedCornerShape(6.dp)).background(if (isBest) FastestPurple.copy(alpha = 0.28f) else BgCarbon).padding(vertical = 5.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text("L${idx + 1}", style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, fontSize = 8.sp))
                                Text(formatTime(lt), style = MaterialTheme.typography.labelSmall.copy(color = TextPrimary, fontWeight = FontWeight.Bold))
                            }
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onRaceAgain, modifier = Modifier.weight(1f).height(48.dp).testTag("race_again_btn")) {
                    Icon(Icons.Filled.Replay, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("AGAIN", color = TextPrimary)
                }
                Button(
                    onClick = onContinueToPaddock,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = BgCarbon),
                    modifier = Modifier.weight(1.4f).height(48.dp).testTag("continue_paddock_btn")
                ) {
                    Text(if (isCareerRace) "TO PADDOCK" else "MAIN MENU", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun PayoutPill(value: String, label: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.labelLarge.copy(color = color))
        Text(label, style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, fontSize = 8.sp))
    }
}

fun formatTime(sec: Float): String {
    if (sec <= 0f) return "--:--.--"
    val m = (sec / 60f).toInt()
    val r = sec - m * 60f
    return "%d:%05.2f".format(m, r)
}
