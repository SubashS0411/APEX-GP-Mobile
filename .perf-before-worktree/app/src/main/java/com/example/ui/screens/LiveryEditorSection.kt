package com.example.ui.screens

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.game.GraphicsQuality
import com.example.game.TimeOfDayPreset
import com.example.game.track.CircuitLibrary
import com.example.ui.render.AtmosphereManager
import com.example.ui.render.CarRenderer
import com.example.ui.render.SkyEnvironmentCache
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.BgCarbon
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Curated motorsport livery & helmet palettes (pure fictional broadcast colors).
 */
object LiveryPalette {
    val primarySwatches: List<Long> = listOf(
        0xFFE11D2EL, // Racing Crimson
        0xFF00B4D8L, // Aero Cyan
        0xFFF59E0BL, // Solar Amber
        0xFF10B981L, // Apex Emerald
        0xFF6366F1L, // Cobalt Indigo
        0xFFF1F5F9L, // Nordic Pearl
        0xFF1E293BL  // Stealth Graphite
    )

    val secondarySwatches: List<Long> = listOf(
        0xFFFFFFFFL, // Pure White
        0xFF00E5FFL, // Electric Cyan
        0xFFFACC15L, // Signal Gold
        0xFFFF2A2AL, // Racing Red
        0xFF0F172AL, // Carbon Black
        0xFFA855F7L, // Ultraviolet
        0xFF22C55EL  // Inter Green
    )

    val helmetSwatches: List<Long> = listOf(
        0xFF00E5FFL, // Cyan Visor
        0xFFFACC15L, // Gold Champion
        0xFFFF2A2AL, // Crimson Flash
        0xFFFFFFFFL, // Pearl White
        0xFF22C55EL, // Viper Green
        0xFFFB923CL, // Sunset Orange
        0xFFA855F7L  // Night Violet
    )
}

@Composable
fun LiveryEditorSection(
    teamId: String,
    carNumber: Int,
    primaryArgb: Long,
    secondaryArgb: Long,
    helmetArgb: Long,
    onSelectPrimary: (Long) -> Unit,
    onSelectSecondary: (Long) -> Unit,
    onSelectHelmet: (Long) -> Unit,
    onResetTeamDefault: () -> Unit,
    modifier: Modifier = Modifier
) {
    var yaw by remember { mutableFloatStateOf(0.58f) }
    var pitch by remember { mutableFloatStateOf(0.26f) }
    var dragging by remember { mutableFloatStateOf(0f) }
    var timeSec by remember { mutableFloatStateOf(0f) }

    val stats = remember { IntArray(2) }
    val atm = remember {
        AtmosphereManager.resolve(CircuitLibrary.byRound(1).theme, TimeOfDayPreset.GOLDEN_HOUR)
    }
    val envCache = remember { SkyEnvironmentCache() }
    DisposableEffect(envCache) {
        onDispose { envCache.dispose() }
    }
    val envSpec = remember(atm) {
        envCache.ensureReady(atm, TimeOfDayPreset.GOLDEN_HOUR, GraphicsQuality.HIGH)
        envCache.sampleEnv(0.28f)
    }

    LaunchedEffect(Unit) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { ns ->
                val dt = if (lastNs == 0L) 1f / 60f else ((ns - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNs = ns
                timeSec += dt
                if (dragging <= 0f) yaw += dt * 0.34f
                else dragging = (dragging - dt).coerceAtLeast(0f)
            }
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "CUSTOM LIVERY EDITOR",
                style = MaterialTheme.typography.labelMedium.copy(color = AccentCyan, letterSpacing = 1.sp)
            )
            Box(
                modifier = Modifier
                    .height(48.dp)
                    .testTag("livery_reset_btn")
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onResetTeamDefault)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "TEAM DEFAULT",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = TextSecondary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp
                    )
                )
            }
        }

        // Interactive 3D Car Turntable Preview
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(118.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    Brush.verticalGradient(listOf(Color(0xFF172030), Color(0xFF0C1018)))
                )
                .border(1.dp, HairlineBorder, RoundedCornerShape(12.dp))
                .pointerInput(Unit) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        yaw -= drag.x * 0.012f
                        pitch = (pitch + drag.y * 0.006f).coerceIn(0.10f, 0.65f)
                        dragging = 2.0f
                    }
                }
                .testTag("livery_preview_canvas")
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width * 0.5f
                val cy = size.height * 0.64f
                drawCircle(
                    Brush.radialGradient(
                        listOf(Color(primaryArgb).copy(alpha = 0.22f), Color.Transparent),
                        Offset(cx, cy),
                        size.width * 0.42f
                    ),
                    radius = size.width * 0.42f,
                    center = Offset(cx, cy)
                )
                CarRenderer.drawTurntableCar(
                    scope = this,
                    teamId = teamId,
                    primaryArgb = primaryArgb,
                    accentArgb = secondaryArgb,
                    number = carNumber,
                    compoundArgb = 0xFFFF2A2AL,
                    quality = GraphicsQuality.HIGH,
                    atm = atm,
                    envSpecArgb = envSpec,
                    centerX = cx,
                    centerY = cy,
                    orbitYaw = yaw,
                    orbitPitch = pitch,
                    zoomDist = 5.4f,
                    steerAngle = 0.14f,
                    wheelSpin = timeSec * 1.6f,
                    speed = 0f,
                    drsOpen = 0f,
                    brakeHeat = 0f,
                    isBraking = false,
                    rainBlink = false,
                    timeSec = timeSec,
                    statsOut = stats,
                    helmetArgb = helmetArgb
                )
            }
            Text(
                "DRAG TO ROTATE",
                style = MaterialTheme.typography.labelSmall.copy(
                    color = TextSecondary.copy(alpha = 0.7f),
                    fontSize = 8.sp,
                    letterSpacing = 1.sp
                ),
                modifier = Modifier.align(Alignment.BottomEnd).padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }

        ColorSwatchRow(
            label = "PRIMARY",
            swatches = LiveryPalette.primarySwatches,
            selectedArgb = primaryArgb,
            tagPrefix = "livery_primary",
            onSelect = onSelectPrimary
        )
        ColorSwatchRow(
            label = "SECONDARY",
            swatches = LiveryPalette.secondarySwatches,
            selectedArgb = secondaryArgb,
            tagPrefix = "livery_secondary",
            onSelect = onSelectSecondary
        )
        ColorSwatchRow(
            label = "HELMET",
            swatches = LiveryPalette.helmetSwatches,
            selectedArgb = helmetArgb,
            tagPrefix = "livery_helmet",
            onSelect = onSelectHelmet
        )
    }
}

@Composable
private fun ColorSwatchRow(
    label: String,
    swatches: List<Long>,
    selectedArgb: Long,
    tagPrefix: String,
    onSelect: (Long) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall.copy(
                color = TextSecondary,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            ),
            modifier = Modifier.size(width = 66.dp, height = 16.dp)
        )
        Row(
            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            swatches.forEachIndexed { idx, argb ->
                val isSelected = argb == selectedArgb
                // Full 48dp touch target around crisp inner circular swatch
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable { onSelect(argb) }
                        .testTag("${tagPrefix}_$idx"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (isSelected) 28.dp else 22.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .border(
                                width = if (isSelected) 2.5.dp else 1.dp,
                                color = if (isSelected) AccentCyan else HairlineBorder,
                                shape = CircleShape
                            )
                    ) {
                        if (isSelected) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(if (argb == 0xFFFFFFFFL || argb == 0xFFF1F5F9L || argb == 0xFFFACC15L) BgCarbon else TextPrimary)
                                    .align(Alignment.Center)
                            )
                        }
                    }
                }
            }
        }
    }
}
