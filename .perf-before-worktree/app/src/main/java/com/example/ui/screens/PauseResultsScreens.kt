package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import com.example.career.WeekendPayout
import com.example.game.AssistLevel
import com.example.game.CameraMode
import com.example.game.DriverRaceStanding
import com.example.game.FpsLimit
import com.example.game.GraphicsQuality
import com.example.game.HandlingPreset
import com.example.game.SteerControlMode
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
    assistLevel: AssistLevel,
    autoThrottle: Boolean,
    muted: Boolean,
    showPerfOverlay: Boolean,
    tiltEnabled: Boolean,
    tiltSupported: Boolean,
    onResume: () -> Unit,
    onRestart: () -> Unit,
    onExit: () -> Unit,
    onCycleCamera: () -> Unit,
    onSelectQuality: (GraphicsQuality) -> Unit,
    onSelectAssist: (AssistLevel) -> Unit,
    onToggleAutoThrottle: () -> Unit,
    onToggleMute: () -> Unit,
    onTogglePerfOverlay: () -> Unit,
    onToggleTilt: () -> Unit,
    onOpenPhotoMode: () -> Unit,
    fpsLimit: FpsLimit = FpsLimit.AUTO,
    batterySaverActive: Boolean = false,
    onCycleFpsLimit: () -> Unit = {},
    handlingPreset: HandlingPreset = HandlingPreset.BALANCED,
    steerControlMode: SteerControlMode = SteerControlMode.BUTTONS,
    onCycleHandlingPreset: () -> Unit = {},
    onCycleSteerControlMode: () -> Unit = {},
    onStartBenchmark: () -> Unit = {}
) {
    BackHandler(onBack = onResume)
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(Color(0xC20A0D12)).safeDrawingPadding().padding(14.dp),
        contentAlignment = Alignment.Center
    ) {
        val isCompact = maxWidth < 600.dp || maxWidth < maxHeight

        val leftSettings: @Composable (Modifier) -> Unit = { mod ->
            Column(modifier = mod, verticalArrangement = Arrangement.spacedBy(8.dp)) {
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

                Text("DRIVING ASSISTS", style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, letterSpacing = 1.sp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (a in AssistLevel.entries) {
                        val active = a == assistLevel
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("pause_assist_${a.name.lowercase()}")
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) SignalGreen.copy(alpha = 0.22f) else BgCarbon)
                                .border(1.dp, if (active) SignalGreen else HairlineBorder, RoundedCornerShape(10.dp))
                                .clickable { onSelectAssist(a) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = a.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = if (active) SignalGreen else TextPrimary,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                                )
                            )
                        }
                    }
                }
            }
        }

        val rightActions: @Composable (Modifier) -> Unit = { mod ->
            Column(modifier = mod, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuickTile("CAMERA", cameraMode.label, false, "pause_cam_btn", onCycleCamera, Modifier.weight(1f))
                    QuickTile("AUTO-GAS", if (autoThrottle) "ON" else "OFF", autoThrottle, "pause_auto_gas_btn", onToggleAutoThrottle, Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuickTile("PERF HUD", if (showPerfOverlay) "ON" else "OFF", showPerfOverlay, "pause_perf_btn", onTogglePerfOverlay, Modifier.weight(1f))
                    QuickTile("SOUND", if (muted) "OFF" else "ON", !muted, "pause_mute_btn", onToggleMute, Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuickTile("PHOTO", "ORBIT", false, "pause_photo_btn", onOpenPhotoMode, Modifier.weight(1f))
                    QuickTile(
                        label = if (batterySaverActive) "BAT SAVER" else "FPS CAP",
                        value = if (batterySaverActive) "30 CAP" else fpsLimit.label,
                        hi = batterySaverActive || fpsLimit == FpsLimit.LOCK_60,
                        tag = "pause_fps_btn",
                        onClick = onCycleFpsLimit,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuickTile("HANDLING", handlingPreset.label, handlingPreset != HandlingPreset.BALANCED, "pause_handling_btn", onCycleHandlingPreset, Modifier.weight(1f))
                    QuickTile("CONTROLS", steerControlMode.label, steerControlMode == SteerControlMode.ANALOG_TOUCH, "pause_steer_mode_btn", onCycleSteerControlMode, Modifier.weight(1f))
                }
                if (tiltSupported) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        QuickTile("STEERING", if (tiltEnabled) "TILT" else "TOUCH", tiltEnabled, "pause_tilt_btn", onToggleTilt, Modifier.weight(1f))
                        QuickTile("3-MIN BENCH", "AUTO RUN", false, "pause_bench_btn", onStartBenchmark, Modifier.weight(1f))
                    }
                } else {
                    QuickTile("3-MIN BENCH", "AUTO RUN", false, "pause_bench_btn", onStartBenchmark, Modifier.fillMaxWidth())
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

        if (isCompact) {
            Column(
                modifier = Modifier
                    .widthIn(max = 460.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(PanelGraphite)
                    .border(1.dp, HairlineBorder, RoundedCornerShape(18.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                leftSettings(Modifier.fillMaxWidth())
                rightActions(Modifier.fillMaxWidth())
            }
        } else {
            Row(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(PanelGraphite)
                    .border(1.dp, HairlineBorder, RoundedCornerShape(18.dp))
                    .padding(18.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                leftSettings(Modifier.weight(1.1f).verticalScroll(rememberScrollState()))
                rightActions(Modifier.weight(0.95f).verticalScroll(rememberScrollState()))
            }
        }
    }
}

@Composable
private fun QuickTile(label: String, value: String, hi: Boolean, tag: String, onClick: () -> Unit, modifier: Modifier) {
    Column(
        modifier = modifier
            .height(48.dp)
            .testTag(tag)
            .clip(RoundedCornerShape(10.dp))
            .background(if (hi) AccentCyan.copy(alpha = 0.16f) else BgCarbon)
            .border(1.dp, if (hi) AccentCyan else HairlineBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, fontSize = 8.sp))
        Text(value, style = MaterialTheme.typography.labelLarge.copy(color = if (hi) AccentCyan else TextPrimary, fontSize = 12.sp))
    }
}

@Composable
fun ResultsScreen(
    circuitName: String,
    leaderboard: List<DriverRaceStanding>,
    fastestLapHolderId: String,
    isCareerRace: Boolean,
    payout: WeekendPayout?,
    onRaceAgain: (() -> Unit)?,
    onContinueToPaddock: () -> Unit,
    onWatchReplay: (() -> Unit)? = null
) {
    BackHandler(onBack = onContinueToPaddock)
    val player = leaderboard.firstOrNull { it.isPlayer }
    val isPodium = (player?.position ?: 99) <= 3
    var startedCountUp by remember { mutableStateOf(false) }
    var confettiTime by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(payout) {
        startedCountUp = true
    }
    LaunchedEffect(isPodium) {
        if (!isPodium) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { ns ->
                val dt = if (lastNs == 0L) 1f / 60f else ((ns - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNs = ns
                confettiTime += dt
            }
        }
    }

    val animPts by animateIntAsState(
        targetValue = if (startedCountUp) (payout?.championshipPoints ?: 0) else 0,
        animationSpec = tween(700, easing = FastOutSlowInEasing),
        label = "res_pts"
    )
    val animMoneyK by animateIntAsState(
        targetValue = if (startedCountUp) ((payout?.totalMoney ?: 0) / 1000) else 0,
        animationSpec = tween(850, easing = FastOutSlowInEasing),
        label = "res_money"
    )
    val animRd by animateIntAsState(
        targetValue = if (startedCountUp) (payout?.rdPoints ?: 0) else 0,
        animationSpec = tween(750, easing = FastOutSlowInEasing),
        label = "res_rd"
    )
    val animRep by animateIntAsState(
        targetValue = if (startedCountUp) (payout?.reputationDelta ?: 0) else 0,
        animationSpec = tween(700, easing = FastOutSlowInEasing),
        label = "res_rep"
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xC60A0D12))
            .safeDrawingPadding()
            .padding(14.dp),
        contentAlignment = Alignment.Center
    ) {
        val isCompact = maxWidth < 600.dp || maxWidth < maxHeight
        if (isPodium) {
            PodiumConfettiCanvas(
                timeSecProvider = { confettiTime },
                modifier = Modifier.fillMaxSize()
            )
        }
        val summaryPane: @Composable (Modifier) -> Unit = { mod ->
            Column(modifier = mod, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Filled.Flag, contentDescription = "Chequered flag", tint = if (isPodium) SignalGold else AccentCyan, modifier = Modifier.size(13.dp))
                            Text(
                                text = if (isPodium) "PODIUM · ${circuitName.uppercase()}" else "CHEQUERED FLAG · ${circuitName.uppercase()}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = if (isPodium) SignalGold else AccentCyan,
                                    letterSpacing = 1.1.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }
                        Text("FINISHED P${player?.position ?: "-"}", style = MaterialTheme.typography.headlineLarge.copy(color = TextPrimary))
                    }
                    Icon(
                        Icons.Filled.EmojiEvents, contentDescription = "Finish trophy",
                        tint = when (player?.position) { 1 -> SignalGold; 2 -> Color(0xFFE2E8F0); 3 -> Color(0xFFCD7F32); else -> TextSecondary },
                        modifier = Modifier.size(36.dp)
                    )
                }

                if (isCareerRace && payout != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(BgCarbon)
                            .border(0.75.dp, AccentCyan.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        PayoutPill("+$animPts", "PTS", AccentCyan)
                        PayoutPill("+$${animMoneyK}K", "EARNED", SignalGreen)
                        PayoutPill("+$animRd", "R&D", SignalGold)
                        PayoutPill("${if (animRep >= 0) "+" else ""}$animRep", "REP", TextPrimary)
                    }
                }

                player?.let { p ->
                    if (p.lapTimes.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            p.lapTimes.forEachIndexed { idx, lt ->
                                val isBest = lt == p.bestLapSec
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (isBest) FastestPurple.copy(alpha = 0.28f) else BgCarbon)
                                        .padding(vertical = 5.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text("L${idx + 1}", style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, fontSize = 8.sp))
                                    Text(formatTime(lt), style = MaterialTheme.typography.labelSmall.copy(color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 10.sp))
                                }
                            }
                        }
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onWatchReplay != null) {
                        OutlinedButton(onClick = onWatchReplay, modifier = Modifier.weight(1f).height(48.dp).testTag("watch_replay_btn")) {
                            Icon(Icons.Filled.Videocam, contentDescription = "Watch replay", tint = AccentCyan, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("REPLAY", color = AccentCyan, fontSize = 11.sp)
                        }
                    }
                    if (onRaceAgain != null) {
                        OutlinedButton(onClick = onRaceAgain, modifier = Modifier.weight(1f).height(48.dp).testTag("race_again_btn")) {
                            Icon(Icons.Filled.Replay, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("AGAIN", color = TextPrimary, fontSize = 11.sp)
                        }
                    }
                    Button(
                        onClick = onContinueToPaddock,
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = BgCarbon),
                        modifier = Modifier.weight(1.3f).height(48.dp).testTag("continue_paddock_btn")
                    ) {
                        Text(if (isCareerRace) "PADDOCK" else "MENU", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        }

        val classificationPane: @Composable (Modifier) -> Unit = { mod ->
            Column(modifier = mod, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("CLASSIFICATION", style = MaterialTheme.typography.labelSmall.copy(color = AccentCyan, letterSpacing = 1.sp))
                for (row in leaderboard) {
                    val isFl = row.id == fastestLapHolderId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (row.isPlayer) RacingRed.copy(alpha = 0.24f) else BgCarbon)
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("P${row.position}", style = MaterialTheme.typography.labelLarge.copy(color = TextPrimary), modifier = Modifier.width(28.dp))
                        Box(Modifier.size(width = 4.dp, height = 16.dp).background(Color(row.colorArgb)))
                        Spacer(Modifier.width(8.dp))
                        Text(row.name, style = MaterialTheme.typography.labelLarge.copy(color = TextPrimary), modifier = Modifier.weight(1f))
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(Color(row.tyreCompound.colorArgb))
                        )
                        Text(
                            " ${row.pitStops}P",
                            style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, fontSize = 9.sp),
                            modifier = Modifier.padding(end = 6.dp)
                        )
                        if (isFl) {
                            Text(
                                "FL",
                                style = MaterialTheme.typography.labelSmall.copy(color = Color.White, fontWeight = FontWeight.Bold, fontSize = 8.sp),
                                modifier = Modifier
                                    .padding(end = 6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(FastestPurple)
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                        Text(
                            if (row.position == 1 && row.finished) formatTime(row.totalTimeSec) else String.format(Locale.US, "+%.2fs", row.gapSeconds),
                            style = MaterialTheme.typography.labelMedium.copy(color = TextPrimary)
                        )
                    }
                }
            }
        }

        if (isCompact) {
            Column(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(PanelGraphite)
                    .border(1.dp, HairlineBorder, RoundedCornerShape(18.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                summaryPane(Modifier.fillMaxWidth())
                classificationPane(Modifier.fillMaxWidth())
            }
        } else {
            Row(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(PanelGraphite)
                    .border(1.dp, HairlineBorder, RoundedCornerShape(18.dp))
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                summaryPane(Modifier.weight(0.95f))
                classificationPane(Modifier.weight(1.05f))
            }
        }
    }
}

@Composable
private fun PodiumConfettiCanvas(timeSecProvider: () -> Float, modifier: Modifier = Modifier) {
    val palette = remember {
        arrayOf(AccentCyan, SignalGold, RacingRed, Color.White, SignalGreen, FastestPurple)
    }
    Canvas(modifier = modifier) {
        val timeSec = timeSecProvider()
        val w = size.width
        val h = size.height
        val count = 42
        for (i in 0 until count) {
            val seed = (i * 0.6180339f) % 1f
            val speed = 0.14f + (i % 5) * 0.04f
            val yFrac = (seed * 0.7f + timeSec * speed) % 1.1f
            val xBase = ((i * 0.273f + 0.08f) % 1f) * w
            val sway = sin(timeSec * (1.8f + (i % 4) * 0.4f) + i) * 26f
            val cx = xBase + sway
            val cy = yFrac * h
            val col = palette[i % palette.size].copy(alpha = 0.72f)
            val cw = 6f + (i % 3) * 3f
            val ch = 4f + (i % 2) * 4f
            drawRect(color = col, topLeft = Offset(cx, cy), size = Size(cw, ch))
        }
        // Subtle twin fireworks sparks in upper corners
        val burst = (timeSec * 0.65f) % 1f
        val alpha = (1f - burst).coerceIn(0f, 0.75f)
        if (alpha > 0.05f) {
            val centers = arrayOf(Offset(w * 0.14f, h * 0.18f), Offset(w * 0.86f, h * 0.20f))
            centers.forEachIndexed { cIdx, ctr ->
                val radius = burst * 85f
                val cColor = if (cIdx == 0) SignalGold.copy(alpha = alpha) else AccentCyan.copy(alpha = alpha)
                for (r in 0 until 10) {
                    val ang = r * (6.28318f / 10f)
                    drawCircle(
                        color = cColor,
                        radius = 3f,
                        center = Offset(ctr.x + cos(ang) * radius, ctr.y + sin(ang) * radius)
                    )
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
    if (sec <= 0f || !sec.isFinite()) return "--:--.--"
    val m = (sec / 60f).toInt()
    val r = sec - m * 60f
    return String.format(Locale.US, "%d:%05.2f", m, r)
}
