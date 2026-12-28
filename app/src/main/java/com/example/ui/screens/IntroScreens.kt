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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import com.example.career.CareerLogic
import com.example.data.CareerProfile
import com.example.game.GraphicsQuality
import com.example.game.TimeOfDayPreset
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.BgCarbon
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.PanelGlass
import com.example.ui.theme.PanelGraphite
import com.example.ui.theme.RacingRed
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun LoadingScreen(progress: Float) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BgCarbon)
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.widthIn(max = 320.dp).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "APEX GRAND PRIX",
                style = MaterialTheme.typography.headlineLarge.copy(color = TextPrimary, letterSpacing = 3.sp)
            )
            Text(
                text = "BUILDING PROCEDURAL CIRCUITS",
                style = MaterialTheme.typography.labelSmall.copy(color = AccentCyan, letterSpacing = 1.5.sp)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(PanelGraphite)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .background(AccentCyan)
                )
            }
        }
    }
}

@Composable
fun IntroScreen(
    existingCareer: CareerProfile?,
    quality: GraphicsQuality,
    timeOfDay: TimeOfDayPreset,
    onSelectQuality: (GraphicsQuality) -> Unit,
    onSelectTimeOfDay: (TimeOfDayPreset) -> Unit,
    onContinueCareer: () -> Unit,
    onNewCareer: () -> Unit,
    onQuickRace: () -> Unit
) {
    var showControls by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0x660E1116), Color(0x1E0E1116), Color(0xE00E1116))))
            .safeDrawingPadding()
            .padding(horizontal = 24.dp, vertical = 20.dp)
    ) {
        // Top minimal telemetry pill
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .clip(RoundedCornerShape(20.dp))
                .background(PanelGlass)
                .border(0.75.dp, HairlineBorder, RoundedCornerShape(20.dp))
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(AccentCyan))
            Text(
                text = "6 CIRCUITS · MULTI-SEASON CAREER · 3 LAPS",
                style = MaterialTheme.typography.labelSmall.copy(color = TextPrimary, letterSpacing = 1.sp)
            )
        }

        // Bottom hero & clean primary CTAs
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 500.dp)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("APEX", style = MaterialTheme.typography.displayLarge.copy(color = TextPrimary, fontSize = 50.sp, letterSpacing = 3.sp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(RacingRed)
                        .padding(horizontal = 10.dp, vertical = 2.dp)
                ) {
                    Text("GP", style = MaterialTheme.typography.displayLarge.copy(color = TextPrimary, fontSize = 38.sp))
                }
            }
            Text(
                text = "CAREER EDITION",
                style = MaterialTheme.typography.labelMedium.copy(color = AccentCyan, letterSpacing = 4.sp)
            )
            // Compact live Time-of-Day & Graphics Quality selectors (48dp touch targets)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
            ) {
                for (preset in TimeOfDayPreset.entries) {
                    PresetChip(
                        label = preset.label,
                        selected = preset == timeOfDay,
                        tag = "tod_${preset.name.lowercase()}",
                        onClick = { onSelectTimeOfDay(preset) }
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
            ) {
                for (q in GraphicsQuality.entries) {
                    PresetChip(
                        label = q.label,
                        selected = q == quality,
                        tag = "intro_gfx_${q.name.lowercase()}",
                        onClick = { onSelectQuality(q) }
                    )
                }
            }
            Spacer(Modifier.height(2.dp))

            if (existingCareer != null) {
                Button(
                    onClick = onContinueCareer,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = BgCarbon),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(54.dp).testTag("continue_career_button")
                ) {
                    Icon(Icons.Filled.EmojiEvents, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "CONTINUE CAREER · S${existingCareer.season} R${existingCareer.currentRound.coerceAtMost(6)}",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onNewCareer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f).height(48.dp).testTag("new_career_button")
                    ) {
                        Text("NEW CAREER", style = MaterialTheme.typography.labelMedium.copy(color = TextPrimary))
                    }
                    Button(
                        onClick = onQuickRace,
                        colors = ButtonDefaults.buttonColors(containerColor = RacingRed, contentColor = TextPrimary),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f).height(48.dp).testTag("quick_race_button")
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("QUICK RACE", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                    }
                }
            } else {
                Button(
                    onClick = onNewCareer,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = BgCarbon),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(54.dp).testTag("new_career_button")
                ) {
                    Icon(Icons.Filled.EmojiEvents, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("START CAREER", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                }
                Button(
                    onClick = onQuickRace,
                    colors = ButtonDefaults.buttonColors(containerColor = RacingRed, contentColor = TextPrimary),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("quick_race_button")
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("QUICK 3-LAP RACE", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                }
            }

            OutlinedButton(
                onClick = { showControls = true },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("controls_guide_button")
            ) {
                Icon(Icons.Filled.Tune, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("CONTROLS", style = MaterialTheme.typography.labelMedium.copy(color = TextSecondary))
            }
        }

        if (showControls) {
            BackHandler { showControls = false }
            Box(
                modifier = Modifier.fillMaxSize().background(Color(0xC00B0D12)).clickable { showControls = false },
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 380.dp)
                        .fillMaxWidth()
                        .padding(16.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(PanelGraphite)
                        .border(1.dp, HairlineBorder, RoundedCornerShape(16.dp))
                        .clickable(enabled = false) {}
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("CONTROLS", style = MaterialTheme.typography.headlineMedium.copy(color = TextPrimary))
                    GuideLine("Steer", "◀ / ▶ Buttons or Tilt toggle")
                    GuideLine("Gas / Brake", "Right-hand pedals (multi-touch)")
                    GuideLine("Drift", "Hold DRIFT into hairpins for smoke")
                    GuideLine("Boost / ERS", "Hold BOOST on straights (+41 km/h)")
                    GuideLine("Camera / Quality", "Top-right icons & Pause menu")
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = { showControls = false },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = BgCarbon),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("controls_close_btn")
                    ) { Text("CLOSE", fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}

@Composable
private fun PresetChip(label: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(48.dp)
            .testTag(tag)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) AccentCyan.copy(alpha = 0.24f) else PanelGlass)
            .border(1.dp, if (selected) AccentCyan else HairlineBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                color = if (selected) AccentCyan else TextSecondary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                letterSpacing = 0.8.sp
            )
        )
    }
}

@Composable
private fun GuideLine(k: String, v: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(k, style = MaterialTheme.typography.labelMedium.copy(color = AccentCyan))
        Text(v, style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary))
    }
}

@Composable
fun NewCareerScreen(
    onBack: () -> Unit,
    onConfirm: (name: String, code: String, helmetColor: Long, teamId: String) -> Unit
) {
    BackHandler(onBack = onBack)
    var name by remember { mutableStateOf("A. Mercer") }
    var code by remember { mutableStateOf("MER") }
    val starterTeams = remember { CareerLogic.initialTeams().filter { it.tier <= 2 } }
    var selectedTeamId by remember { mutableStateOf(starterTeams.first().id) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xD90E1116))
            .safeDrawingPadding()
            .padding(18.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(PanelGraphite)
                .border(1.dp, HairlineBorder, RoundedCornerShape(18.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("NEW CAREER DRIVER", style = MaterialTheme.typography.headlineMedium.copy(color = TextPrimary))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 16) name = it },
                    label = { Text("Driver Name") },
                    singleLine = true,
                    modifier = Modifier.weight(2f).testTag("driver_name_input")
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = { if (it.length <= 3) code = it.uppercase() },
                    label = { Text("Tag") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("driver_code_input")
                )
            }

            Text("CHOOSE ROOKIE TEAM", style = MaterialTheme.typography.labelMedium.copy(color = AccentCyan))
            for (team in starterTeams) {
                val selected = team.id == selectedTeamId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) Color(team.primaryColorArgb).copy(alpha = 0.22f) else BgCarbon)
                        .border(if (selected) 1.5.dp else 0.75.dp, if (selected) Color(team.primaryColorArgb) else HairlineBorder, RoundedCornerShape(10.dp))
                        .clickable { selectedTeamId = team.id }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(width = 6.dp, height = 28.dp).background(Color(team.primaryColorArgb)))
                        Column {
                            Text(team.name, style = MaterialTheme.typography.titleMedium.copy(color = TextPrimary, fontWeight = FontWeight.Bold))
                            Text(
                                "Car Rating ${CareerLogic.teamOverallRating(team)} · Objective Top ${when (team.tier) { 2 -> 3; else -> 4 }}",
                                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary)
                            )
                        }
                    }
                    Text("TIER ${team.tier}", style = MaterialTheme.typography.labelSmall.copy(color = Color(team.primaryColorArgb), fontWeight = FontWeight.Bold))
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onBack,
                    modifier = Modifier.weight(1f).height(48.dp).testTag("new_career_back_btn")
                ) { Text("BACK", color = TextPrimary) }
                Button(
                    onClick = { onConfirm(name, code, 0xFF00E5FFL, selectedTeamId) },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = BgCarbon),
                    modifier = Modifier.weight(1.4f).height(48.dp).testTag("sign_starter_contract_btn")
                ) { Text("SIGN & ENTER PADDOCK", fontWeight = FontWeight.Bold) }
            }
        }
    }
}
