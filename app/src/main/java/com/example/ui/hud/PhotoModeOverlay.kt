package com.example.ui.hud

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import com.example.game.GraphicsQuality
import com.example.game.TimeOfDayPreset
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.BgCarbon
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.PanelGlass
import com.example.ui.theme.RacingRed
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Interactive freeze-and-orbit Photo Mode overlay (native replacement for ?photo=1).
 * Drag anywhere to orbit around the player car; use bottom bar to zoom, reset,
 * compare Time-of-Day presets & quality tiers, or exit cleanly back into the race.
 */
@Composable
fun PhotoModeOverlay(
    timeOfDay: TimeOfDayPreset,
    quality: GraphicsQuality,
    distance: Float,
    onOrbitDrag: (dx: Float, dy: Float) -> Unit,
    onZoomDelta: (delta: Float) -> Unit,
    onResetView: () -> Unit,
    onCycleTimeOfDay: () -> Unit,
    onCycleQuality: () -> Unit,
    onExit: () -> Unit,
    saveStatus: String? = null,
    onSaveSnapshot: () -> Unit = {}
) {
    BackHandler(onBack = onExit)
    val latestOrbitDrag by rememberUpdatedState(onOrbitDrag)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    latestOrbitDrag(dragAmount.x, dragAmount.y)
                }
            }
            .safeDrawingPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        // Minimal top-left Photo Mode badge
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .clip(RoundedCornerShape(10.dp))
                .background(PanelGlass)
                .border(0.75.dp, AccentCyan.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.Filled.PhotoCamera, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(16.dp))
            Text(
                "PHOTO MODE · DRAG TO ORBIT",
                style = MaterialTheme.typography.labelSmall.copy(color = TextPrimary, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
            )
            Text(
                String.format(Locale.US, "%.1fm", distance),
                style = MaterialTheme.typography.labelSmall.copy(color = AccentCyan, fontSize = 9.sp)
            )
        }

        saveStatus?.let { status ->
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .testTag("photo_save_status")
                    .clip(RoundedCornerShape(10.dp))
                    .background(PanelGlass)
                    .border(0.75.dp, AccentCyan.copy(alpha = 0.8f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = AccentCyan,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                )
            }
        }

        // Bottom sleek comparison & camera controls (48dp min touch targets)
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .clip(RoundedCornerShape(14.dp))
                .background(PanelGlass)
                .border(0.75.dp, HairlineBorder, RoundedCornerShape(14.dp))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PhotoActionBtn(
                tag = "photo_zoom_in_btn",
                onClick = { onZoomDelta(-2.0f) }
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Zoom in", tint = TextPrimary, modifier = Modifier.size(18.dp))
            }
            PhotoActionBtn(
                tag = "photo_zoom_out_btn",
                onClick = { onZoomDelta(2.0f) }
            ) {
                Icon(Icons.Filled.Remove, contentDescription = "Zoom out", tint = TextPrimary, modifier = Modifier.size(18.dp))
            }
            PhotoActionBtn(
                tag = "photo_reset_btn",
                onClick = onResetView
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = "Reset orbit camera", tint = TextSecondary, modifier = Modifier.size(18.dp))
            }
            PhotoChipBtn(label = timeOfDay.label, tag = "photo_tod_btn", onClick = onCycleTimeOfDay)
            PhotoChipBtn(label = quality.label, tag = "photo_tier_btn", onClick = onCycleQuality)
            Row(
                modifier = Modifier
                    .height(48.dp)
                    .testTag("photo_save_btn")
                    .clip(RoundedCornerShape(10.dp))
                    .background(AccentCyan.copy(alpha = 0.2f))
                    .border(0.75.dp, AccentCyan, RoundedCornerShape(10.dp))
                    .clickable(onClick = onSaveSnapshot)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Filled.Share, contentDescription = "Save snapshot", tint = AccentCyan, modifier = Modifier.size(16.dp))
                Text(
                    "SAVE",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = AccentCyan,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    )
                )
            }
            Row(
                modifier = Modifier
                    .height(48.dp)
                    .testTag("photo_exit_btn")
                    .clip(RoundedCornerShape(10.dp))
                    .background(RacingRed)
                    .clickable(onClick = onExit)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Filled.Close, contentDescription = "Exit photo mode", tint = TextPrimary, modifier = Modifier.size(16.dp))
                Text("EXIT", style = MaterialTheme.typography.labelLarge.copy(color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 11.sp))
            }
        }
    }
}

@Composable
private fun PhotoActionBtn(tag: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .testTag(tag)
            .clip(RoundedCornerShape(10.dp))
            .background(BgCarbon)
            .border(0.75.dp, HairlineBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
private fun PhotoChipBtn(label: String, tag: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(48.dp)
            .testTag(tag)
            .clip(RoundedCornerShape(10.dp))
            .background(BgCarbon)
            .border(0.75.dp, AccentCyan.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(color = AccentCyan, fontWeight = FontWeight.Bold, fontSize = 10.sp)
        )
    }
}
