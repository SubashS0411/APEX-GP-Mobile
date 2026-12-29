package com.example.ui.hud

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import com.example.game.ReplayCamStyle
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.BgCarbon
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.PanelGlass
import com.example.ui.theme.RacingRed
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * TV-style replay director bar (Phase 6).
 * Supports play/pause, slow-motion speed cycling (1.0x / 0.5x / 0.25x),
 * director camera switching, and timeline scrubbing with zero-allocation engine playback.
 */
@Composable
fun ReplayOverlay(
    camStyle: ReplayCamStyle,
    paused: Boolean,
    speed: Float,
    progress: Float,
    onTogglePause: () -> Unit,
    onCycleSpeed: () -> Unit,
    onCycleCamStyle: () -> Unit,
    onSeek: (Float) -> Unit,
    onExit: () -> Unit
) {
    BackHandler(onBack = onExit)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        // Top-left live replay broadcast pill
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .clip(RoundedCornerShape(10.dp))
                .background(PanelGlass)
                .border(0.75.dp, RacingRed.copy(alpha = 0.75f), RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (paused) TextSecondary else RacingRed)
            )
            Text(
                text = "REPLAY · ${camStyle.label}",
                style = MaterialTheme.typography.labelSmall.copy(
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
            )
            Text(
                text = if (paused) "PAUSED" else String.format(Locale.US, "%.2fx", speed),
                style = MaterialTheme.typography.labelSmall.copy(color = AccentCyan, fontSize = 9.sp)
            )
        }

        // Bottom sleek graphite glass scrubber & director controls (adaptive for narrow windows)
        BoxWithConstraints(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 760.dp)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            val narrow = maxWidth < 460.dp
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(PanelGlass)
                    .border(0.75.dp, HairlineBorder, RoundedCornerShape(14.dp))
                    .then(if (narrow) Modifier.horizontalScroll(rememberScrollState()) else Modifier.fillMaxWidth())
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("replay_play_pause_btn")
                        .clip(RoundedCornerShape(10.dp))
                        .background(BgCarbon)
                        .border(0.75.dp, AccentCyan.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                        .clickable(onClick = onTogglePause),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                        contentDescription = if (paused) "Resume replay" else "Pause replay",
                        tint = AccentCyan,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Slider(
                    value = if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f,
                    onValueChange = onSeek,
                    modifier = (if (narrow) Modifier.width(120.dp) else Modifier.weight(1f))
                        .testTag("replay_scrubber"),
                    colors = SliderDefaults.colors(
                        thumbColor = AccentCyan,
                        activeTrackColor = AccentCyan,
                        inactiveTrackColor = HairlineBorder
                    )
                )

            Box(
                modifier = Modifier
                    .height(48.dp)
                    .testTag("replay_speed_btn")
                    .clip(RoundedCornerShape(10.dp))
                    .background(BgCarbon)
                    .border(0.75.dp, HairlineBorder, RoundedCornerShape(10.dp))
                    .clickable(onClick = onCycleSpeed)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = String.format(Locale.US, "%.2fx", speed),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = if (speed < 0.99f) AccentCyan else TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    )
                )
            }

            Row(
                modifier = Modifier
                    .height(48.dp)
                    .testTag("replay_cam_btn")
                    .clip(RoundedCornerShape(10.dp))
                    .background(BgCarbon)
                    .border(0.75.dp, AccentCyan.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                    .clickable(onClick = onCycleCamStyle)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Filled.Videocam, contentDescription = "Switch replay camera", tint = AccentCyan, modifier = Modifier.size(16.dp))
                Text(
                    text = camStyle.label,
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
                        .testTag("replay_exit_btn")
                        .clip(RoundedCornerShape(10.dp))
                        .background(RacingRed)
                        .clickable(onClick = onExit)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Exit replay", tint = TextPrimary, modifier = Modifier.size(16.dp))
                    Text(
                        text = "EXIT",
                        style = MaterialTheme.typography.labelLarge.copy(
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        )
                    )
                }
            }
        }
    }
}
