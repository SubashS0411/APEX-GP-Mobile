package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.game.GraphicsQuality
import com.example.game.TimeOfDayPreset
import com.example.game.TyreCompound
import com.example.game.track.CircuitLibrary
import com.example.ui.render.AtmosphereManager
import com.example.ui.render.CarRenderer
import com.example.ui.render.CarTextureAtlas
import com.example.ui.render.SkyEnvironmentCache
import com.example.ui.render.gl.ApexGLRenderer
import com.example.ui.render.gl.ApexGLView
import com.example.ui.render.gl.supportsGlEs3
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.BgCarbon
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.PanelGlass
import com.example.ui.theme.RacingRed
import com.example.ui.theme.SignalGold
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.PI
import kotlin.math.sin

/**
 * Interactive Garage Turntable Showroom showcasing the detailed Phase 2 3D procedural car,
 * all 4 fictional team liveries, cached 1024x512 livery atlas, quality-tier comparison,
 * and live animation switches (DRS flap, brake glow, wheel spin/blur, steering, tyre compound).
 */
@Composable
fun GarageShowroomScreen(
    initialTeamId: String,
    initialQuality: GraphicsQuality,
    onSelectQuality: (GraphicsQuality) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val liveries = CarTextureAtlas.teamLiveries
    var selectedTeamIdx by remember(initialTeamId) {
        mutableIntStateOf(liveries.indexOfFirst { it.teamId == initialTeamId }.coerceAtLeast(0))
    }
    var quality by remember(initialQuality) { mutableStateOf(initialQuality) }
    var compound by remember { mutableStateOf(TyreCompound.SLICK) }
    var autoSpin by remember { mutableStateOf(true) }
    var drsOpenTarget by remember { mutableStateOf(false) }
    var brakeOn by remember { mutableStateOf(false) }
    var wheelSpinOn by remember { mutableStateOf(false) }
    var steerDemoOn by remember { mutableStateOf(false) }
    var rainLightOn by remember { mutableStateOf(false) }
    var wireframeOn by remember { mutableStateOf(false) }
    var showTriReadout by remember { mutableStateOf(true) }
    var activePreset by remember { mutableStateOf("ORBIT") }

    var orbitYaw by remember { mutableFloatStateOf(0.64f) } // Hero front 3/4 angle
    var orbitPitch by remember { mutableFloatStateOf(0.22f) }
    var zoomDist by remember { mutableFloatStateOf(5.8f) }
    var targetYaw by remember { mutableFloatStateOf(0.64f) }
    var targetPitch by remember { mutableFloatStateOf(0.22f) }
    var targetZoom by remember { mutableFloatStateOf(5.8f) }

    var frameNanos by remember { mutableLongStateOf(0L) }
    var drsAnim by remember { mutableFloatStateOf(0f) }
    var brakeAnim by remember { mutableFloatStateOf(0f) }
    var spinPhase by remember { mutableFloatStateOf(0f) }
    var drawOps by remember { mutableIntStateOf(0) }
    var triCount by remember { mutableIntStateOf(0) }

    val skyEnv = remember { SkyEnvironmentCache() }
    DisposableEffect(skyEnv) {
        onDispose { skyEnv.dispose() }
    }
    val statsOut = remember { IntArray(2) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val useGl3 = remember(ctx) { supportsGlEs3(ctx) }
    val srGlRenderer = remember(useGl3) { if (useGl3) ApexGLRenderer(isShowroom = true) else null }
    val goldenAtm = remember {
        AtmosphereManager.resolve(CircuitLibrary.byRound(1).theme, TimeOfDayPreset.GOLDEN_HOUR)
    }

    val activeMeta = liveries[selectedTeamIdx]
    val cacheGen = CarTextureAtlas.cacheGeneration
    val liveryBitmap = remember(activeMeta.teamId, activeMeta.primaryArgb, activeMeta.accentArgb, activeMeta.number, quality, cacheGen) {
        CarTextureAtlas.getLiveryAtlas(
            teamId = activeMeta.teamId,
            primaryArgb = activeMeta.primaryArgb,
            accentArgb = activeMeta.accentArgb,
            number = activeMeta.number
        )?.takeIf { !it.isRecycled }?.asImageBitmap()
    }

    LaunchedEffect(Unit) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { ns ->
                if (lastNs != 0L && (ns - lastNs) < 12_000_000L) return@withFrameNanos
                val dt = if (lastNs == 0L) 1f / 60f else ((ns - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNs = ns
                var dirty = false
                if (autoSpin) {
                    orbitYaw = (orbitYaw + dt * 0.36f) % (2f * PI.toFloat())
                    targetYaw = orbitYaw
                    dirty = true
                } else if (activePreset != "ORBIT") {
                    val blend = (dt * 7.5f).coerceAtMost(1f)
                    var dYaw = (targetYaw - orbitYaw) % (2f * PI.toFloat())
                    if (dYaw > PI) dYaw -= 2f * PI.toFloat()
                    if (dYaw < -PI) dYaw += 2f * PI.toFloat()
                    orbitYaw += dYaw * blend
                    orbitPitch += (targetPitch - orbitPitch) * blend
                    zoomDist += (targetZoom - zoomDist) * blend
                    dirty = kotlin.math.abs(dYaw) > 0.002f || kotlin.math.abs(targetPitch - orbitPitch) > 0.002f || kotlin.math.abs(targetZoom - zoomDist) > 0.005f
                }
                val drsTgt = if (drsOpenTarget) 1f else 0f
                if (kotlin.math.abs(drsTgt - drsAnim) > 0.003f) {
                    drsAnim += (drsTgt - drsAnim) * (dt * 7f).coerceAtMost(1f)
                    dirty = true
                }
                val brkTgt = if (brakeOn) 1f else 0f
                if (kotlin.math.abs(brkTgt - brakeAnim) > 0.003f) {
                    brakeAnim += (brkTgt - brakeAnim) * (dt * 6f).coerceAtMost(1f)
                    dirty = true
                }
                if (wheelSpinOn) {
                    spinPhase += dt * 16f
                    dirty = true
                }
                if (dirty || steerDemoOn || rainLightOn || frameNanos == 0L) {
                    frameNanos = ns
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0A0D12), Color(0xFF131924), Color(0xFF0B0E14))
                )
            )
            .pointerInput(Unit) {
                detectDragGestures { change, drag ->
                    change.consume()
                    autoSpin = false
                    activePreset = "ORBIT"
                    orbitYaw -= drag.x * 0.009f
                    orbitPitch = (orbitPitch + drag.y * 0.0055f).coerceIn(0.06f, 0.85f)
                    targetYaw = orbitYaw
                    targetPitch = orbitPitch
                    targetZoom = zoomDist
                }
            }
            .safeDrawingPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        // Full-screen Studio Turntable (OpenGL ES 3.0 PBR by default, Canvas wireframe/fallback when toggled)
        val steerVal = if (steerDemoOn) sin((frameNanos / 1_000_000_000f) * 2.1f) * 0.42f else 0f
        if (srGlRenderer != null && !wireframeOn) {
            val tickReadout = frameNanos
            androidx.compose.runtime.SideEffect {
                srGlRenderer.srTeamId = activeMeta.teamId
                srGlRenderer.srPrimaryArgb = activeMeta.primaryArgb
                srGlRenderer.srAccentArgb = activeMeta.accentArgb
                srGlRenderer.srHelmetArgb = activeMeta.helmetArgb
                srGlRenderer.srCompoundArgb = compound.colorArgb
                srGlRenderer.srOrbitYaw = orbitYaw
                srGlRenderer.srOrbitPitch = orbitPitch
                srGlRenderer.srZoomDist = zoomDist
                srGlRenderer.srDrsOpen = drsAnim
                srGlRenderer.srBrakeHeat = brakeAnim
                srGlRenderer.srIsBraking = brakeOn
                srGlRenderer.srWheelSpin = spinPhase
                srGlRenderer.srSteerAngle = steerVal
                srGlRenderer.srRainBlink = rainLightOn
                srGlRenderer.srQuality = quality
                if (tickReadout >= 0L) {
                    if (srGlRenderer.srDrawOpsOut > 0 && drawOps != srGlRenderer.srDrawOpsOut) drawOps = srGlRenderer.srDrawOpsOut
                    if (srGlRenderer.srTriCountOut > 0 && triCount != srGlRenderer.srTriCountOut) triCount = srGlRenderer.srTriCountOut
                }
            }
            ApexGLView(renderer = srGlRenderer, modifier = Modifier.fillMaxSize())
        } else Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w * 0.5f
            val cy = h * 0.54f
            val timeSec = frameNanos / 1_000_000_000f
            val teamCol = Color(activeMeta.primaryArgb)
            val rig = skyEnv.ensureReady(goldenAtm, TimeOfDayPreset.GOLDEN_HOUR, quality)
            val envSpec = skyEnv.sampleEnv(0.28f)

            // Studio overhead softbox light strips
            val stripW = w * 0.56f
            drawRect(
                Brush.horizontalGradient(listOf(Color.Transparent, Color(0x36FFFFFF), Color.Transparent), cx - stripW * 0.5f, cx + stripW * 0.5f),
                topLeft = Offset(cx - stripW * 0.5f, h * 0.08f),
                size = Size(stripW, 10f)
            )
            drawRect(
                Brush.horizontalGradient(listOf(Color.Transparent, Color(0x1E38BDF8), Color.Transparent), cx - stripW * 0.65f, cx + stripW * 0.65f),
                topLeft = Offset(cx - stripW * 0.65f, h * 0.13f),
                size = Size(stripW * 1.3f, 6f)
            )

            // Ambient radial studio floor glow
            drawOval(
                Brush.radialGradient(
                    listOf(teamCol.copy(alpha = 0.20f), Color(0xFF151C28).copy(alpha = 0.6f), Color.Transparent),
                    center = Offset(cx, cy + h * 0.09f),
                    radius = w * 0.42f
                ),
                topLeft = Offset(cx - w * 0.42f, cy - h * 0.14f),
                size = Size(w * 0.84f, h * 0.46f)
            )

            // Concentric machined turntable rings
            val rx = minOf(w * 0.36f, 340f)
            val ry = rx * 0.30f
            val ringCenter = Offset(cx, cy + h * 0.075f)
            drawOval(
                color = Color(0xFF1E2634),
                topLeft = Offset(ringCenter.x - rx, ringCenter.y - ry),
                size = Size(rx * 2f, ry * 2f)
            )
            drawOval(
                color = teamCol.copy(alpha = 0.55f),
                topLeft = Offset(ringCenter.x - rx, ringCenter.y - ry),
                size = Size(rx * 2f, ry * 2f),
                style = Stroke(width = 3f)
            )
            drawOval(
                color = AccentCyan.copy(alpha = 0.35f),
                topLeft = Offset(ringCenter.x - rx * 0.82f, ringCenter.y - ry * 0.82f),
                size = Size(rx * 1.64f, ry * 1.64f),
                style = Stroke(width = 1.5f)
            )

            // Draw the hero 3D procedural car
            val steer = if (steerDemoOn) sin(timeSec * 2.1f) * 0.42f else 0f
            val demoSpeed = if (wheelSpinOn) 38f else 0f
            CarRenderer.drawTurntableCar(
                scope = this,
                teamId = activeMeta.teamId,
                primaryArgb = activeMeta.primaryArgb,
                accentArgb = activeMeta.accentArgb,
                number = activeMeta.number,
                compoundArgb = compound.colorArgb,
                quality = quality,
                atm = goldenAtm,
                envSpecArgb = envSpec,
                centerX = cx,
                centerY = cy,
                orbitYaw = orbitYaw,
                orbitPitch = orbitPitch,
                zoomDist = zoomDist,
                steerAngle = steer,
                wheelSpin = spinPhase,
                speed = demoSpeed,
                drsOpen = drsAnim,
                brakeHeat = brakeAnim,
                isBraking = brakeOn,
                rainBlink = rainLightOn,
                timeSec = timeSec,
                statsOut = statsOut,
                useShowroomMesh = true,
                wireframe = wireframeOn
            )
            // Keep Kotlin happy regarding unused rig reference while guaranteeing exposure ready
            if (rig.exposure < -99f) return@Canvas
            if (drawOps != statsOut[0]) drawOps = statsOut[0]
            if (triCount != statsOut[1]) triCount = statsOut[1]

            // Livery atlas mini preview swatch inside top-right corner when canvas is wide enough
            if (liveryBitmap != null && w >= 520f) {
                val sw = 108f; val sh = 54f
                val sx = w - sw - 8f; val sy = 64f
                drawRoundRect(Color(0xFF0A0D12), Offset(sx - 2f, sy - 2f), Size(sw + 4f, sh + 4f), androidx.compose.ui.geometry.CornerRadius(6f))
                drawImage(
                    image = liveryBitmap,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(liveryBitmap.width, liveryBitmap.height),
                    dstOffset = IntOffset(sx.toInt(), sy.toInt()),
                    dstSize = IntSize(sw.toInt(), sh.toInt())
                )
            }
        }

        // TOP HEADER: Back + Active Team Badge + Live Budget Telemetry
        Row(
            modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(PanelGlass)
                    .border(0.75.dp, HairlineBorder, RoundedCornerShape(12.dp))
                    .padding(end = 12.dp)
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("showroom_back_btn")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                }
                Box(Modifier.size(10.dp).clip(CircleShape).background(Color(activeMeta.primaryArgb)))
                Column {
                    Text(
                        "${activeMeta.teamName.uppercase()}  #${activeMeta.number}",
                        style = MaterialTheme.typography.labelLarge.copy(color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    )
                    Text(
                        "${activeMeta.sponsorMain} · ${activeMeta.sponsorSub} · DRAG TO ORBIT",
                        style = MaterialTheme.typography.labelSmall.copy(color = AccentCyan, fontSize = 8.sp, letterSpacing = 0.8.sp)
                    )
                }
            }

            if (showTriReadout) {
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(PanelGlass)
                        .border(0.75.dp, HairlineBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.End
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("DRW $drawOps", style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, fontSize = 9.sp, fontFeatureSettings = "tnum"))
                        Text("TRI $triCount", style = MaterialTheme.typography.labelSmall.copy(color = SignalGreen, fontWeight = FontWeight.Bold, fontSize = 9.sp, fontFeatureSettings = "tnum"))
                        Text(quality.label, style = MaterialTheme.typography.labelSmall.copy(color = AccentCyan, fontWeight = FontWeight.Bold, fontSize = 9.sp))
                    }
                    Text(
                        "5.60×2.00×0.95m · WB 3.50m · LOD0 SR",
                        style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, fontSize = 8.sp, fontFeatureSettings = "tnum")
                    )
                }
            }
        }

        // BOTTOM CONTROL BAR: 4 Team Liveries + Live Dynamics Toggles + Camera/Tier Controls
        Column(
            modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Row 1: Camera Presets (Chase / Close-Up / Side) + 4 fictional team livery selector chips
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ToggleChip("CHASE", activePreset == "CHASE", AccentCyan, "showroom_preset_chase") {
                    autoSpin = false; activePreset = "CHASE"
                    targetYaw = PI.toFloat(); targetPitch = 0.24f; targetZoom = 8.4f
                }
                ToggleChip("CLOSE-UP", activePreset == "CLOSEUP", AccentCyan, "showroom_preset_closeup") {
                    autoSpin = false; activePreset = "CLOSEUP"
                    targetYaw = 0.64f; targetPitch = 0.22f; targetZoom = 4.9f
                }
                ToggleChip("SIDE", activePreset == "SIDE", AccentCyan, "showroom_preset_side") {
                    autoSpin = false; activePreset = "SIDE"
                    targetYaw = (PI * 0.5).toFloat(); targetPitch = 0.08f; targetZoom = 8.2f
                }
                Spacer(Modifier.width(4.dp))
                liveries.forEachIndexed { idx, meta ->
                    val active = idx == selectedTeamIdx
                    Row(
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("showroom_team_${meta.teamId}")
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) Color(meta.primaryArgb).copy(alpha = 0.25f) else PanelGlass)
                            .border(if (active) 1.5.dp else 0.75.dp, if (active) Color(meta.primaryArgb) else HairlineBorder, RoundedCornerShape(10.dp))
                            .clickable { selectedTeamIdx = idx }
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(Color(meta.primaryArgb)))
                        Text(
                            "${meta.shortName} #${meta.number}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = if (active) TextPrimary else TextSecondary,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                            )
                        )
                    }
                }
            }

            // Row 2: Inspection toggles (Wireframe / Tri Count) + Dynamics + Zoom/Spin + Tier cycle
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(PanelGlass)
                    .border(0.75.dp, HairlineBorder, RoundedCornerShape(14.dp))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconBtnBox("showroom_zoom_in", {
                    activePreset = "ORBIT"
                    zoomDist = (zoomDist - 0.8f).coerceIn(3.6f, 9.5f)
                    targetZoom = zoomDist
                }) {
                    Icon(Icons.Filled.Add, contentDescription = "Zoom in", tint = TextPrimary, modifier = Modifier.size(18.dp))
                }
                IconBtnBox("showroom_zoom_out", {
                    activePreset = "ORBIT"
                    zoomDist = (zoomDist + 0.8f).coerceIn(3.6f, 9.5f)
                    targetZoom = zoomDist
                }) {
                    Icon(Icons.Filled.Remove, contentDescription = "Zoom out", tint = TextPrimary, modifier = Modifier.size(18.dp))
                }
                IconBtnBox("showroom_spin_btn", {
                    autoSpin = !autoSpin
                    if (autoSpin) activePreset = "ORBIT"
                }, active = autoSpin) {
                    Icon(Icons.Filled.Autorenew, contentDescription = "Toggle turntable spin", tint = if (autoSpin) AccentCyan else TextSecondary, modifier = Modifier.size(18.dp))
                }
                ToggleChip("WIRE", wireframeOn, AccentCyan, "showroom_wireframe_btn") { wireframeOn = !wireframeOn }
                ToggleChip("TRI", showTriReadout, SignalGreen, "showroom_tri_toggle_btn") { showTriReadout = !showTriReadout }
                ToggleChip("DRS", drsOpenTarget, AccentCyan, "showroom_drs_btn") { drsOpenTarget = !drsOpenTarget }
                ToggleChip("BRAKE", brakeOn, RacingRed, "showroom_brake_btn") { brakeOn = !brakeOn }
                ToggleChip("SPIN", wheelSpinOn, SignalGreen, "showroom_wheel_spin_btn") { wheelSpinOn = !wheelSpinOn }
                ToggleChip("STEER", steerDemoOn, SignalGold, "showroom_steer_btn") { steerDemoOn = !steerDemoOn }
                ToggleChip("RAIN LT", rainLightOn, Color(0xFFFF3B30), "showroom_rain_btn") { rainLightOn = !rainLightOn }
                ToggleChip(
                    label = if (compound == TyreCompound.SLICK) "SLK" else "INT",
                    active = true,
                    accent = Color(compound.colorArgb),
                    tag = "showroom_tyre_btn"
                ) {
                    compound = if (compound == TyreCompound.SLICK) TyreCompound.INTERMEDIATE else TyreCompound.SLICK
                }
                Spacer(Modifier.width(2.dp))
                ToggleChip(quality.label, true, AccentCyan, "showroom_tier_btn") {
                    val all = GraphicsQuality.entries
                    val next = all[(quality.ordinal + 1) % all.size]
                    quality = next
                    onSelectQuality(next)
                }
            }
        }
    }
}

@Composable
private fun IconBtnBox(tag: String, onClick: () -> Unit, active: Boolean = false, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .testTag(tag)
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) AccentCyan.copy(alpha = 0.2f) else BgCarbon)
            .border(0.75.dp, if (active) AccentCyan else HairlineBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
private fun ToggleChip(label: String, active: Boolean, accent: Color, tag: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(48.dp)
            .testTag(tag)
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) accent.copy(alpha = 0.22f) else BgCarbon)
            .border(1.dp, if (active) accent else HairlineBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                color = if (active) accent else TextSecondary,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                fontSize = 10.sp
            )
        )
    }
}
