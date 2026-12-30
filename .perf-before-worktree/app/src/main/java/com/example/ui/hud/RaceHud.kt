package com.example.ui.hud

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import android.os.SystemClock
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.delay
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
import com.example.game.FastHudState
import com.example.game.GameConfig
import com.example.game.GraphicsQuality
import com.example.game.HudSnapshot
import com.example.game.PitState
import com.example.game.RacePhase
import com.example.game.SteerControlMode
import com.example.game.TyreCompound
import com.example.game.WeatherCondition
import com.example.game.WeatherSnapshot
import com.example.game.track.TrackGenerator
import com.example.game.vehicle.Vehicle
import kotlinx.coroutines.flow.StateFlow
import com.example.ui.screens.formatTime
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.BgCarbon
import com.example.ui.theme.FastestPurple
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.PanelGlass
import com.example.ui.theme.PanelGraphite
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
    fastHudState: StateFlow<FastHudState>,
    track: TrackGenerator,
    cars: List<Vehicle>,
    onSteerLeft: (Boolean) -> Unit,
    onSteerRight: (Boolean) -> Unit,
    onAnalogSteer: (Float, Boolean) -> Unit = { _, _ -> },
    onThrottle: (Boolean) -> Unit,
    onBrake: (Boolean) -> Unit,
    onHandbrake: (Boolean) -> Unit,
    onBoost: (Boolean) -> Unit,
    onToggleAutoThrottle: () -> Unit,
    onSelectPitCompound: (TyreCompound) -> Unit,
    onCycleCamera: () -> Unit,
    onResetTrack: () -> Unit,
    onToggleMute: () -> Unit,
    onPause: () -> Unit,
    onOpenPhotoMode: () -> Unit,
    onTogglePerfOverlay: () -> Unit,
    onAcceptLowerQuality: (GraphicsQuality) -> Unit,
    onDismissLowerQuality: () -> Unit,
    benchActive: Boolean = false,
    benchElapsedSec: Float = 0f,
    onCancelBenchmark: () -> Unit = {}
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        val isWide = maxWidth >= 760.dp
        val isExtraWide = maxWidth >= 900.dp
        var radarExpanded by remember { mutableStateOf(false) }
        var headerTapCount by remember { mutableIntStateOf(0) }
        var headerLastTapMs by remember { mutableLongStateOf(0L) }
        var lastPos by remember { mutableIntStateOf(hud.position) }
        var posPopTarget by remember { mutableFloatStateOf(1f) }
        LaunchedEffect(hud.position) {
            if (hud.position != lastPos) {
                lastPos = hud.position
                posPopTarget = 1.24f
                delay(180)
                posPopTarget = 1f
            }
        }
        val posScale by animateFloatAsState(
            targetValue = posPopTarget,
            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
            label = "hud_position_pop"
        )

        // Top-Left: Position badge (triple-tap toggles debug overlay) + 4-driver leaderboard tower + inline minimap
        Row(
            modifier = Modifier.align(Alignment.TopStart),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Top
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("perf_triple_tap_header")
                        .clip(RoundedCornerShape(10.dp))
                        .background(PanelGlass)
                        .border(0.75.dp, HairlineBorder, RoundedCornerShape(10.dp))
                        .clickable {
                            val now = SystemClock.uptimeMillis()
                            headerTapCount = if (now - headerLastTapMs <= 650L) headerTapCount + 1 else 1
                            headerLastTapMs = now
                            if (headerTapCount >= 3) {
                                headerTapCount = 0
                                onTogglePerfOverlay()
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "P${hud.position}",
                        style = MaterialTheme.typography.headlineMedium.copy(
                            color = if (hud.position == 1) SignalGold else TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 22.sp
                        ),
                        modifier = Modifier.graphicsLayer {
                            scaleX = posScale
                            scaleY = posScale
                        }
                    )
                    Text("/4", style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary), modifier = Modifier.padding(bottom = 3.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = hud.circuitName.uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(color = AccentCyan, letterSpacing = 0.6.sp, fontSize = 9.sp),
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
                }

                // Compact 4-car timing tower with live tyre dot & PIT badge
                Column(
                    modifier = Modifier
                        .width(172.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(PanelGlass)
                        .border(0.75.dp, HairlineBorder, RoundedCornerShape(10.dp))
                        .padding(5.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    for (row in hud.leaderboard) {
                        val isFl = row.id == hud.fastestLapHolderId && hud.fastestLapSec > 0f
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (row.isPlayer) RacingRed.copy(alpha = 0.28f) else Color.Transparent)
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${row.position}",
                                style = MaterialTheme.typography.labelSmall.copy(color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 9.sp),
                                modifier = Modifier.width(12.dp)
                            )
                            Box(Modifier.size(width = 3.dp, height = 10.dp).background(Color(row.colorArgb)))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                row.code,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = TextPrimary,
                                    fontWeight = if (row.isPlayer) FontWeight.Bold else FontWeight.Normal,
                                    fontSize = 10.sp
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            // Tyre compound dot
                            Box(
                                modifier = Modifier
                                    .padding(end = 3.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(Color(row.tyreCompound.colorArgb))
                            )
                            if (row.inPit) {
                                Text(
                                    "PIT",
                                    style = MaterialTheme.typography.labelSmall.copy(color = BgCarbon, fontSize = 7.sp, fontWeight = FontWeight.Bold),
                                    modifier = Modifier
                                        .padding(end = 3.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(SignalGold)
                                        .padding(horizontal = 3.dp)
                                )
                            } else if (isFl) {
                                Text(
                                    "FL",
                                    style = MaterialTheme.typography.labelSmall.copy(color = Color.White, fontSize = 7.sp, fontWeight = FontWeight.Bold),
                                    modifier = Modifier
                                        .padding(end = 3.dp)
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
            }

            if (isWide && (!radarExpanded || isExtraWide)) {
                TrackMinimapLeaf(
                    track = track,
                    cars = cars,
                    fastHudState = fastHudState,
                    modifier = Modifier.size(92.dp)
                )
            }
        }

        // Top-Right: Separate toggleable Doppler Weather Radar + Utility/Lap/Tyre Cluster
        Row(
            modifier = Modifier.align(Alignment.TopEnd),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Top
        ) {
            WeatherRadarLeaf(
                track = track,
                cars = cars,
                weather = hud.weather,
                quality = hud.quality,
                expanded = radarExpanded,
                onToggleExpanded = { radarExpanded = !radarExpanded },
                fastHudState = fastHudState
            )
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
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
                IconButton(onClick = onOpenPhotoMode, modifier = Modifier.testTag("hud_photo_btn")) {
                    Icon(Icons.Filled.PhotoCamera, contentDescription = "Open photo mode", tint = TextPrimary, modifier = Modifier.size(20.dp))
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
                    Icon(Icons.Filled.Pause, contentDescription = "Pause race", tint = TextPrimary, modifier = Modifier.size(20.dp))
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
                TyreWearBadgeLeaf(
                    tyreCompound = hud.tyreCompound,
                    fastHudState = fastHudState
                )
                LapTimerLeaf(
                    lap = hud.lap,
                    totalLaps = hud.totalLaps,
                    bestLapSec = hud.bestLapSec,
                    fastHudState = fastHudState
                )
            }
            }
        }

        // Top-Center: Weather & Wetness pill, Start lights, Alerts, Pit Limiter, Perf HUD
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Live Weather / Forecast Pill
            val w = hud.weather
            val isRaining = w.rainIntensity > 0.12f || w.condition == WeatherCondition.LIGHT_RAIN || w.condition == WeatherCondition.HEAVY_RAIN
            Row(
                modifier = Modifier
                    .testTag("weather_pill")
                    .clip(RoundedCornerShape(10.dp))
                    .background(PanelGlass)
                    .border(
                        0.75.dp,
                        if (isRaining) Color(0xFF38BDF8) else HairlineBorder,
                        RoundedCornerShape(10.dp)
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = if (isRaining) Icons.Filled.WaterDrop else Icons.Filled.WbSunny,
                    contentDescription = "Weather condition",
                    tint = if (isRaining) Color(0xFF38BDF8) else SignalGold,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = w.forecastText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = if (isRaining) Color(0xFFBAE6FD) else TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp
                    )
                )
                if (w.wetness > 0.05f) {
                    Text(
                        text = "${(w.wetness * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall.copy(color = Color(0xFF38BDF8), fontSize = 9.sp)
                    )
                }
            }

            if (benchActive) {
                BenchRunningPill(
                    elapsedSec = benchElapsedSec,
                    onCancel = onCancelBenchmark
                )
            }

            if (hud.showPerfOverlay) {
                PerfOverlayPanel(
                    perf = hud.perf,
                    quality = hud.quality,
                    onDismiss = onTogglePerfOverlay
                )
                PhysicsDebugCard(telemetry = hud.telemetry)
            }

            hud.perf.suggestedLowerQuality?.let { lower ->
                Row(
                    modifier = Modifier
                        .testTag("auto_lower_banner")
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xE6141923))
                        .border(1.dp, SignalGold, RoundedCornerShape(10.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("LOW FPS · ${lower.label}", style = MaterialTheme.typography.labelSmall.copy(color = SignalGold, fontWeight = FontWeight.Bold))
                    Box(
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("auto_lower_accept_btn")
                            .clip(RoundedCornerShape(8.dp))
                            .background(SignalGold)
                            .clickable { onAcceptLowerQuality(lower) }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) { Text("APPLY", style = MaterialTheme.typography.labelSmall.copy(color = BgCarbon, fontWeight = FontWeight.Bold)) }
                    Box(
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("auto_lower_dismiss_btn")
                            .clip(RoundedCornerShape(8.dp))
                            .border(0.75.dp, HairlineBorder, RoundedCornerShape(8.dp))
                            .clickable(onClick = onDismissLowerQuality)
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) { Text("OK", style = MaterialTheme.typography.labelSmall.copy(color = TextPrimary)) }
                }
            }

            if (hud.phase == RacePhase.COUNTDOWN || hud.phase == RacePhase.GO) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xD80B0E14))
                        .border(1.dp, HairlineBorder, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (i in 1..5) {
                        val lit = hud.phase == RacePhase.COUNTDOWN && i <= hud.countdownLights
                        val go = hud.phase == RacePhase.GO
                        Box(
                            modifier = Modifier
                                .size(18.dp)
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
                        style = MaterialTheme.typography.displayLarge.copy(color = SignalGreen, fontSize = 36.sp, letterSpacing = 3.sp)
                    )
                }
            }

            when {
                hud.wrongWay -> WarningBadge("WRONG WAY", RacingRed)
                hud.pitState == PitState.IN_LANE || hud.pitState == PitState.EXITING -> WarningBadge("PIT LIMITER · 80 KM/H", SignalGold)
                hud.boxRecommended -> WarningBadge(
                    "BOX THIS LAP · ${hud.weather.recommendedCompound.label}",
                    Color(hud.weather.recommendedCompound.colorArgb)
                )
                hud.offTrack -> WarningBadge("OFF TRACK", SignalGold)
            }

            hud.centerBanner?.let { banner ->
                val bg = if (hud.centerBannerPurple) FastestPurple else PanelGlass
                val border = if (hud.centerBannerPurple) Color.White.copy(alpha = 0.7f) else AccentCyan
                Text(
                    text = banner,
                    style = MaterialTheme.typography.labelLarge.copy(
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp
                    ),
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(bg)
                        .border(1.dp, border, RoundedCornerShape(9.dp))
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }

        // CENTER INTERACTIVE 2.5s PIT BOX MODAL
        if (hud.pitState == PitState.BOXED) {
            PitBoxTimerLeaf(
                fastHudState = fastHudState,
                selected = hud.pitTargetCompound,
                recommended = hud.weather.recommendedCompound,
                onSelect = onSelectPitCompound,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // Bottom-Center: Compact Horizontal Telemetry Cluster (leaf StateFlow prevents RaceHud churn)
        TelemetryClusterLeaf(
            fastHudState = fastHudState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 2.dp)
        )

        // Bottom-Left: Multi-touch Steering + Drift
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(bottom = 2.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.Start
        ) {
            HoldControlButton(
                label = "DRIFT",
                accent = SignalGold,
                width = 88.dp,
                height = 48.dp,
                tag = "btn_drift",
                onPressChange = onHandbrake
            )
            if (hud.tiltEnabled) {
                Box(
                    modifier = Modifier
                        .width(152.dp)
                        .height(62.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(PanelGlass)
                        .border(1.dp, AccentCyan, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("TILT STEER ON", style = MaterialTheme.typography.labelLarge.copy(color = AccentCyan, letterSpacing = 1.sp))
                }
            } else if (hud.steerControlMode == SteerControlMode.ANALOG_TOUCH) {
                AnalogSteerPad(onAnalogSteer = onAnalogSteer)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HoldControlButton(
                        label = "◀",
                        accent = AccentCyan,
                        width = 76.dp,
                        height = 66.dp,
                        tag = "btn_steer_left",
                        onPressChange = onSteerLeft
                    )
                    HoldControlButton(
                        label = "▶",
                        accent = AccentCyan,
                        width = 76.dp,
                        height = 66.dp,
                        tag = "btn_steer_right",
                        onPressChange = onSteerRight
                    )
                }
            }
        }

        // Bottom-Right: Auto-Gas toggle + Boost + Brake/Gas Pedals
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(bottom = 2.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.End
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("btn_auto_gas")
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (hud.autoThrottle) SignalGreen.copy(alpha = 0.28f) else PanelGlass)
                        .border(1.dp, if (hud.autoThrottle) SignalGreen else HairlineBorder, RoundedCornerShape(12.dp))
                        .clickable(onClick = onToggleAutoThrottle)
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (hud.autoThrottle) "AUTO ON" else "AUTO",
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = if (hud.autoThrottle) SignalGreen else TextSecondary,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
                BoostButtonLeaf(
                    fastHudState = fastHudState,
                    onBoost = onBoost
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HoldControlButton(
                    label = "BRK",
                    accent = RacingRed,
                    width = 74.dp,
                    height = 66.dp,
                    tag = "btn_brake",
                    onPressChange = onBrake
                )
                HoldControlButton(
                    label = "GAS",
                    accent = SignalGreen,
                    width = 86.dp,
                    height = 66.dp,
                    tag = "btn_gas",
                    onPressChange = onThrottle
                )
            }
        }
    }
}

@Composable
private fun WeatherRadarLeaf(
    track: TrackGenerator,
    cars: List<Vehicle>,
    weather: WeatherSnapshot,
    quality: GraphicsQuality,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    fastHudState: StateFlow<FastHudState>
) {
    val fast by fastHudState.collectAsStateWithLifecycle()
    WeatherRadarWidget(
        track = track,
        cars = cars,
        weather = weather,
        raceTimeSec = fast.raceTimeSec,
        quality = quality,
        expanded = expanded,
        onToggleExpanded = onToggleExpanded
    )
}

@Composable
private fun TyreWearBadgeLeaf(
    tyreCompound: TyreCompound,
    fastHudState: StateFlow<FastHudState>
) {
    val fast by fastHudState.collectAsStateWithLifecycle()
    Column(
        modifier = Modifier
            .width(68.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(PanelGlass)
            .border(1.dp, Color(tyreCompound.colorArgb).copy(alpha = 0.7f), RoundedCornerShape(10.dp))
            .padding(horizontal = 6.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = if (tyreCompound == TyreCompound.SLICK) "SLK" else "INT",
            style = MaterialTheme.typography.labelLarge.copy(
                color = Color(tyreCompound.colorArgb),
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp
            )
        )
        val health = (1f - fast.tyreWear).coerceIn(0f, 1f)
        Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(2.dp)).background(BgCarbon)) {
            Box(
                Modifier
                    .fillMaxWidth(health)
                    .height(5.dp)
                    .background(if (health > 0.45f) Color(tyreCompound.colorArgb) else RacingRed)
            )
        }
        Text("${(health * 100).toInt()}%", style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, fontSize = 8.sp))
    }
}

@Composable
private fun LapTimerLeaf(
    lap: Int,
    totalLaps: Int,
    bestLapSec: Float,
    fastHudState: StateFlow<FastHudState>
) {
    val fast by fastHudState.collectAsStateWithLifecycle()
    Column(
        modifier = Modifier
            .width(134.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(PanelGlass)
            .border(0.75.dp, HairlineBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("L$lap/$totalLaps", style = MaterialTheme.typography.labelLarge.copy(color = AccentCyan, fontSize = 11.sp))
            Text(formatTime(fast.currentLapSec), style = MaterialTheme.typography.labelSmall.copy(color = TextPrimary, fontSize = 9.sp))
        }
        if (bestLapSec > 0f) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(4.dp))
                    .background(FastestPurple.copy(alpha = 0.24f))
                    .border(0.75.dp, FastestPurple.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("BEST", style = MaterialTheme.typography.labelSmall.copy(color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold))
                Text(formatTime(bestLapSec), style = MaterialTheme.typography.labelSmall.copy(color = Color(0xFFE9D5FF), fontWeight = FontWeight.Bold, fontSize = 9.sp))
            }
        }
        if (lap > 1 && bestLapSec > 0f) {
            val deltaStr = "%+.2fs".format(fast.lapDeltaSec)
            val deltaCol = if (fast.lapDeltaSec <= 0f) SignalGreen else RacingRed
            TimingRow("DELTA", deltaStr, deltaCol)
        }
    }
}

@Composable
private fun BoostButtonLeaf(
    fastHudState: StateFlow<FastHudState>,
    onBoost: (Boolean) -> Unit
) {
    val fast by fastHudState.collectAsStateWithLifecycle()
    HoldControlButton(
        label = "BOOST ${(fast.boostEnergy * 100).toInt()}%",
        accent = AccentCyan,
        width = 108.dp,
        height = 48.dp,
        tag = "btn_boost",
        onPressChange = onBoost
    )
}

@Composable
private fun PitBoxTimerLeaf(
    fastHudState: StateFlow<FastHudState>,
    selected: TyreCompound,
    recommended: TyreCompound,
    onSelect: (TyreCompound) -> Unit,
    modifier: Modifier = Modifier
) {
    val fast by fastHudState.collectAsStateWithLifecycle()
    PitBoxOverlay(
        timerSec = fast.pitTimerSec,
        selected = selected,
        recommended = recommended,
        onSelect = onSelect,
        modifier = modifier
    )
}

@Composable
private fun TrackMinimapLeaf(
    track: TrackGenerator,
    cars: List<Vehicle>,
    fastHudState: StateFlow<FastHudState>,
    modifier: Modifier = Modifier
) {
    val fast by fastHudState.collectAsStateWithLifecycle()
    TrackMinimap(
        track = track,
        cars = cars,
        snapshotKey = fast.raceTimeSec,
        modifier = modifier
    )
}

@Composable
private fun PitBoxOverlay(
    timerSec: Float,
    selected: TyreCompound,
    recommended: TyreCompound,
    onSelect: (TyreCompound) -> Unit,
    modifier: Modifier = Modifier
) {
    val progress = (1f - (timerSec / GameConfig.PIT_STOP_DURATION_SEC)).coerceIn(0f, 1f)
    Column(
        modifier = modifier
            .width(340.dp)
            .testTag("pit_box_overlay")
            .clip(RoundedCornerShape(16.dp))
            .background(PanelGraphite.copy(alpha = 0.94f))
            .border(1.5.dp, SignalGold, RoundedCornerShape(16.dp))
            .padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Build, contentDescription = "Pit service", tint = SignalGold, modifier = Modifier.size(18.dp))
            Text(
                "PIT STOP · %.1fs".format(timerSec.coerceAtLeast(0f)),
                style = MaterialTheme.typography.titleMedium.copy(color = SignalGold, fontWeight = FontWeight.Bold)
            )
        }
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(BgCarbon)) {
            Box(Modifier.fillMaxWidth(progress).height(8.dp).background(SignalGold))
        }
        Text("TAP TYRE COMPOUND", style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, letterSpacing = 1.sp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (c in TyreCompound.entries) {
                val active = c == selected
                val isRec = c == recommended
                val col = Color(c.colorArgb)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                        .testTag("pit_select_${c.name.lowercase()}")
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) col.copy(alpha = 0.25f) else BgCarbon)
                        .border(if (active) 2.dp else 1.dp, if (active) col else HairlineBorder, RoundedCornerShape(10.dp))
                        .clickable { onSelect(c) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(c.label, style = MaterialTheme.typography.labelLarge.copy(color = col, fontWeight = FontWeight.Bold))
                    Text(
                        if (isRec) "OPTIMAL" else if (c == TyreCompound.SLICK) "DRY" else "WET",
                        style = MaterialTheme.typography.labelSmall.copy(color = if (isRec) SignalGreen else TextSecondary, fontSize = 8.sp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TelemetryClusterLeaf(fastHudState: StateFlow<FastHudState>, modifier: Modifier = Modifier) {
    val hud by fastHudState.collectAsStateWithLifecycle()
    Column(
        modifier = modifier
            .width(244.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(PanelGlass)
            .border(0.75.dp, HairlineBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        // 15 segmented RPM shift LEDs
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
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
                        .height(5.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (i < activeCount) ledColor else Color(0xFF1F2733))
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(horizontalAlignment = Alignment.Start, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                StatusChip("DRS", hud.drsActive, SignalGreen)
                StatusChip(
                    if (hud.pitState != PitState.ON_TRACK) "PIT" else "DRFT",
                    hud.handbrake || hud.pitState != PitState.ON_TRACK,
                    SignalGold
                )
            }

            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "${hud.speedKmh}",
                    style = MaterialTheme.typography.headlineLarge.copy(
                        color = if (hud.boosting) AccentCyan else TextPrimary,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold
                    )
                )
                Text(
                    text = "KM/H",
                    style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, fontSize = 8.sp),
                    modifier = Modifier.padding(bottom = 5.dp)
                )
            }

            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(BgCarbon)
                    .border(1.dp, if (hud.rpmFraction > 0.9f) RacingRed else AccentCyan, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text("${hud.gear}", style = MaterialTheme.typography.headlineMedium.copy(color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 20.sp))
            }
        }

        Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(BgCarbon)) {
            Box(Modifier.fillMaxWidth(hud.boostEnergy.coerceIn(0f, 1f)).height(5.dp).background(if (hud.boosting) Color.White else AccentCyan))
        }
    }
}

@Composable
private fun StatusChip(text: String, active: Boolean, activeColor: Color) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(
            color = if (active) BgCarbon else TextSecondary,
            fontSize = 7.sp,
            fontWeight = FontWeight.Bold
        ),
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(if (active) activeColor else BgCarbon)
            .padding(horizontal = 5.dp, vertical = 1.dp)
    )
}

@Composable
private fun TimingRow(label: String, value: String, color: Color) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, fontSize = 8.sp))
        Text(value, style = MaterialTheme.typography.labelSmall.copy(color = color, fontWeight = FontWeight.Bold, fontSize = 9.sp))
    }
}

@Composable
private fun WarningBadge(text: String, color: Color) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge.copy(
            color = BgCarbon,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp,
            fontSize = 11.sp
        ),
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color)
            .padding(horizontal = 12.dp, vertical = 4.dp)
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
            .clip(RoundedCornerShape(10.dp))
            .background(PanelGlass)
            .border(0.75.dp, HairlineBorder, RoundedCornerShape(10.dp))
            .padding(6.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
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
            for (i in track.samples.indices step 6) {
                val sp = track.samples[i]
                val px = mapX(sp.x); val py = mapY(sp.z)
                if (i == 0) minimapPath.moveTo(px, py) else minimapPath.lineTo(px, py)
            }
            minimapPath.close()
            drawPath(minimapPath, Color(0xFF475569), style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(minimapPath, Color(0xFFCBD5E1), style = Stroke(width = 1.4f, cap = StrokeCap.Round, join = StrokeJoin.Round))

            val s0 = track.samples.firstOrNull()
            if (s0 != null) drawCircle(Color.White, radius = 3f, center = Offset(mapX(s0.x), mapY(s0.z)))

            for (car in cars) {
                val cx = mapX(car.x); val cy = mapY(car.z)
                if (car.isPlayer) {
                    val hx = sin(car.heading); val hy = -cos(car.heading)
                    val px = -hy; val py = hx
                    triPath.reset()
                    triPath.moveTo(cx + hx * 6.5f, cy + hy * 6.5f)
                    triPath.lineTo(cx - hx * 4f + px * 3.8f, cy - hy * 4f + py * 3.8f)
                    triPath.lineTo(cx - hx * 4f - px * 3.8f, cy - hy * 4f - py * 3.8f)
                    triPath.close()
                    drawCircle(AccentCyan.copy(alpha = 0.35f), radius = 7f, center = Offset(cx, cy))
                    drawPath(triPath, color = Color.White)
                } else {
                    drawCircle(Color(car.colorArgb), radius = 3.5f, center = Offset(cx, cy))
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
    val latestPressChange by androidx.compose.runtime.rememberUpdatedState(onPressChange)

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
                    down.consume()
                    pressed = true
                    latestPressChange(true)
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val ch = event.changes.firstOrNull { it.id == down.id }
                            if (ch == null || !ch.pressed) break
                            ch.consume()
                        }
                    } finally {
                        pressed = false
                        latestPressChange(false)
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
                fontSize = if (label.length > 5) 11.sp else 15.sp
            )
        )
    }
}
