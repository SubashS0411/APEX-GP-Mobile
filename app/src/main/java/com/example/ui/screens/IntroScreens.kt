package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.career.CareerLogic
import com.example.data.CareerProfile
import com.example.game.GraphicsQuality
import com.example.game.TimeOfDayPreset
import com.example.game.WeatherPreset
import com.example.game.track.CircuitLibrary
import com.example.ui.render.AtmosphereManager
import com.example.ui.render.CarRenderer
import com.example.ui.render.SkyEnvironmentCache
import com.example.ui.theme.AccentCyan
import kotlinx.coroutines.delay
import com.example.ui.theme.BgCarbon
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.PanelGlass
import com.example.ui.theme.PanelGraphite
import com.example.ui.theme.RacingRed
import com.example.ui.theme.SignalGold
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

private val LoadingTips = listOf(
    "TIP: Switch to INTER tyres when the Doppler radar turns yellow or red.",
    "TIP: Hold DRIFT into tight hairpins to rotate faster and build exit speed.",
    "TIP: Stay right on the final straight when told BOX for a 2.5s pit stop.",
    "TIP: Triple-tap the top-left position badge (or F3) for live render stats.",
    "TIP: Use BOOST out of slow corners — it drops the camera for max speed sensation."
)

@Composable
fun LoadingScreen(progress: Float) {
    var tipIndex by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1800)
            tipIndex = (tipIndex + 1) % LoadingTips.size
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BgCarbon)
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.widthIn(max = 460.dp).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("APEX", style = MaterialTheme.typography.displayLarge.copy(color = TextPrimary, fontSize = 40.sp, letterSpacing = 3.sp))
                Box(
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(RacingRed).padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text("GP", style = MaterialTheme.typography.displayLarge.copy(color = TextPrimary, fontSize = 30.sp))
                }
            }
            Text(
                text = "BUILDING PROCEDURAL CIRCUITS & WEATHER SYSTEM",
                style = MaterialTheme.typography.labelSmall.copy(color = AccentCyan, letterSpacing = 1.4.sp)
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
            AnimatedContent(
                targetState = LoadingTips[tipIndex],
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "loading_tip_transition"
            ) { tip ->
                Text(
                    text = tip,
                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary, fontSize = 11.sp),
                    modifier = Modifier.padding(top = 4.dp).testTag("loading_tip_text")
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
    weatherPreset: WeatherPreset,
    heroTeamId: String = "velo",
    heroPrimaryArgb: Long = 0xFF00B4D8L,
    heroSecondaryArgb: Long = 0xFFFFFFFFL,
    heroHelmetArgb: Long = 0xFF00E5FFL,
    heroCarNumber: Int = 7,
    onSelectQuality: (GraphicsQuality) -> Unit,
    onSelectTimeOfDay: (TimeOfDayPreset) -> Unit,
    onSelectWeatherPreset: (WeatherPreset) -> Unit,
    onContinueCareer: () -> Unit,
    onNewCareer: () -> Unit,
    onQuickRace: () -> Unit,
    onOpenShowroom: () -> Unit
) {
    var showControls by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.horizontalGradient(
                    listOf(Color(0xDC0E1116), Color(0x700E1116), Color(0xCC0E1116))
                )
            )
            .safeDrawingPadding()
            .padding(horizontal = 18.dp, vertical = 12.dp)
    ) {
        val isCompact = maxWidth < 600.dp || maxWidth < maxHeight

        val leftHeroPane: @Composable (Modifier) -> Unit = { paneMod ->
            // Brand hero & live environment/weather/quality selectors
            Column(
                modifier = paneMod,
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.Start
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(PanelGlass)
                        .border(0.75.dp, HairlineBorder, RoundedCornerShape(20.dp))
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(AccentCyan))
                    Text(
                        text = "6 CIRCUITS · DYNAMIC RAIN · 2.5s PIT STOPS",
                        style = MaterialTheme.typography.labelSmall.copy(color = TextPrimary, letterSpacing = 1.sp, fontSize = 9.sp)
                    )
                }

                Spacer(Modifier.height(8.dp))

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "APEX",
                        style = MaterialTheme.typography.displayLarge.copy(color = TextPrimary, fontSize = if (isCompact) 36.sp else 46.sp, letterSpacing = 3.sp)
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(RacingRed)
                            .padding(horizontal = 10.dp, vertical = 2.dp)
                    ) {
                        Text("GP", style = MaterialTheme.typography.displayLarge.copy(color = TextPrimary, fontSize = if (isCompact) 28.sp else 36.sp))
                    }
                    if (!isCompact) {
                        Text(
                            "LANDSCAPE EDITION",
                            style = MaterialTheme.typography.labelSmall.copy(color = AccentCyan, letterSpacing = 2.sp),
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Weather selector
                SelectorLabel("WEATHER FORECAST")
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (wp in WeatherPreset.entries) {
                        val accent = when (wp) {
                            WeatherPreset.WET -> Color(0xFF38BDF8)
                            WeatherPreset.DRY -> SignalGold
                            WeatherPreset.DYNAMIC -> AccentCyan
                        }
                        PresetChip(
                            label = wp.label,
                            selected = wp == weatherPreset,
                            accentColor = accent,
                            tag = "weather_${wp.name.lowercase()}",
                            onClick = { onSelectWeatherPreset(wp) }
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))

                // Time-of-Day selector
                SelectorLabel("TIME OF DAY")
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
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

                Spacer(Modifier.height(6.dp))

                // Quality selector
                SelectorLabel("GRAPHICS QUALITY")
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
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
            }
        }

        val rightCtaPane: @Composable (Modifier) -> Unit = { paneMod ->
            // Live 3D Hero Turntable Preview + Primary CTAs
            Column(
                modifier = paneMod
                    .clip(RoundedCornerShape(16.dp))
                    .background(PanelGlass)
                    .border(1.dp, HairlineBorder, RoundedCornerShape(16.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                IntroHeroTurntable(
                    teamId = heroTeamId,
                    primaryArgb = heroPrimaryArgb,
                    secondaryArgb = heroSecondaryArgb,
                    helmetArgb = heroHelmetArgb,
                    carNumber = heroCarNumber,
                    quality = quality,
                    timeOfDay = timeOfDay,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(90.dp)
                )

                if (existingCareer != null) {
                    Button(
                        onClick = onContinueCareer,
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = BgCarbon),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(52.dp).testTag("continue_career_button")
                    ) {
                        Icon(Icons.Filled.EmojiEvents, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (existingCareer.offSeasonOpen) "CONTINUE · S${existingCareer.season} OFF-SEASON"
                            else "CONTINUE · S${existingCareer.season} R${existingCareer.currentRound.coerceAtMost(6)}",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        )
                    }
                    Button(
                        onClick = onQuickRace,
                        colors = ButtonDefaults.buttonColors(containerColor = RacingRed, contentColor = TextPrimary),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("quick_race_button")
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("QUICK 3-LAP RACE", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
                    }
                    OutlinedButton(
                        onClick = onNewCareer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("new_career_button")
                    ) {
                        Text("NEW CAREER", style = MaterialTheme.typography.labelMedium.copy(color = TextPrimary))
                    }
                } else {
                    Button(
                        onClick = onNewCareer,
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = BgCarbon),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(52.dp).testTag("new_career_button")
                    ) {
                        Icon(Icons.Filled.EmojiEvents, contentDescription = null, modifier = Modifier.size(18.dp))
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
                        Text("QUICK 3-LAP RACE", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
                    }
                }

                OutlinedButton(
                    onClick = onOpenShowroom,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("intro_showroom_button")
                ) {
                    Icon(Icons.Filled.DirectionsCar, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("GARAGE SHOWROOM", style = MaterialTheme.typography.labelMedium.copy(color = AccentCyan, fontWeight = FontWeight.Bold))
                }

                OutlinedButton(
                    onClick = { showControls = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("controls_guide_button")
                ) {
                    Icon(Icons.Filled.Tune, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("CONTROLS & PIT GUIDE", style = MaterialTheme.typography.labelMedium.copy(color = TextSecondary))
                }
            }
        }

        if (isCompact) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                leftHeroPane(Modifier.fillMaxWidth())
                rightCtaPane(Modifier.fillMaxWidth().widthIn(max = 420.dp))
            }
        } else {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                leftHeroPane(Modifier.weight(1.25f).fillMaxHeight().verticalScroll(rememberScrollState()))
                rightCtaPane(Modifier.weight(0.78f).widthIn(max = 330.dp).verticalScroll(rememberScrollState()))
            }
        }

        if (showControls) {
            BackHandler { showControls = false }
            Box(
                modifier = Modifier.fillMaxSize().background(Color(0xC80B0D12)).clickable { showControls = false },
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier
                        .widthIn(max = 620.dp)
                        .fillMaxWidth()
                        .padding(16.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(PanelGraphite)
                        .border(1.dp, HairlineBorder, RoundedCornerShape(16.dp))
                        .clickable(enabled = false) {}
                        .padding(18.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("CONTROLS", style = MaterialTheme.typography.headlineMedium.copy(color = TextPrimary))
                        GuideLine("Steer", "◀ / ▶ Buttons or Tilt toggle")
                        GuideLine("Gas / Brake", "Right-hand pedals or AUTO-GAS")
                        GuideLine("Drift", "Hold DRIFT into tight hairpins")
                        GuideLine("Boost / ERS", "Hold BOOST on straights (+41 km/h)")
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("WEATHER & PIT STOPS", style = MaterialTheme.typography.labelLarge.copy(color = AccentCyan))
                        GuideLine("Red Slick (S)", "Fastest dry · slips in rain")
                        GuideLine("Green Inter (I)", "High grip in showers & wet track")
                        GuideLine("Pit Entry", "Keep right along straight when told BOX")
                        GuideLine("2.5s Pit Box", "Tap SLICK or INTER during stop")
                        Spacer(Modifier.height(6.dp))
                        Button(
                            onClick = { showControls = false },
                            colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = BgCarbon),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("controls_close_btn")
                        ) { Text("GOT IT", fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
    }
}

@Composable
private fun IntroHeroTurntable(
    teamId: String,
    primaryArgb: Long,
    secondaryArgb: Long,
    helmetArgb: Long,
    carNumber: Int,
    quality: GraphicsQuality,
    timeOfDay: TimeOfDayPreset,
    modifier: Modifier = Modifier
) {
    var timeSec by remember { mutableFloatStateOf(0f) }
    val stats = remember { IntArray(2) }
    val atm = remember(timeOfDay) {
        AtmosphereManager.resolve(CircuitLibrary.byRound(1).theme, timeOfDay)
    }
    val envCache = remember { SkyEnvironmentCache() }
    DisposableEffect(envCache) {
        onDispose { envCache.dispose() }
    }
    val envSpec = remember(atm, timeOfDay, quality) {
        envCache.ensureReady(atm, timeOfDay, quality)
        envCache.sampleEnv(0.28f)
    }

    LaunchedEffect(Unit) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { ns ->
                val dt = if (lastNs == 0L) 1f / 60f else ((ns - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNs = ns
                timeSec += dt
            }
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.verticalGradient(listOf(Color(0xCC131B29), Color(0xEE0B0E14))))
            .border(0.75.dp, HairlineBorder, RoundedCornerShape(12.dp))
            .testTag("intro_hero_turntable")
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.66f
            drawCircle(
                Brush.radialGradient(
                    listOf(Color(primaryArgb).copy(alpha = 0.24f), Color.Transparent),
                    Offset(cx, cy),
                    size.width * 0.44f
                ),
                radius = size.width * 0.44f,
                center = Offset(cx, cy)
            )
            CarRenderer.drawTurntableCar(
                scope = this,
                teamId = teamId,
                primaryArgb = primaryArgb,
                accentArgb = secondaryArgb,
                number = carNumber,
                compoundArgb = 0xFFFF2A2AL,
                quality = quality,
                atm = atm,
                envSpecArgb = envSpec,
                centerX = cx,
                centerY = cy,
                orbitYaw = 0.55f + timeSec * 0.36f,
                orbitPitch = 0.23f + kotlin.math.sin(timeSec * 0.42f) * 0.04f,
                zoomDist = 5.5f,
                steerAngle = 0.10f,
                wheelSpin = timeSec * 1.4f,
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
            text = "#$carNumber · LIVE GARAGE",
            style = MaterialTheme.typography.labelSmall.copy(
                color = AccentCyan.copy(alpha = 0.85f),
                fontSize = 8.sp,
                letterSpacing = 1.sp,
                fontWeight = FontWeight.Bold
            ),
            modifier = Modifier.align(Alignment.TopStart).padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun SelectorLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, fontSize = 9.sp, letterSpacing = 1.2.sp),
        modifier = Modifier.padding(bottom = 3.dp)
    )
}

@Composable
private fun PresetChip(
    label: String,
    selected: Boolean,
    tag: String,
    accentColor: Color = AccentCyan,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .height(48.dp)
            .testTag(tag)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) accentColor.copy(alpha = 0.24f) else PanelGlass)
            .border(1.dp, if (selected) accentColor else HairlineBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                color = if (selected) accentColor else TextSecondary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                letterSpacing = 0.7.sp
            )
        )
    }
}

@Composable
private fun GuideLine(k: String, v: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(k, style = MaterialTheme.typography.labelMedium.copy(color = AccentCyan, fontSize = 11.sp))
        Text(v, style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary, fontSize = 11.sp))
    }
}

@Composable
fun NewCareerScreen(
    onBack: () -> Unit,
    onConfirm: (
        name: String,
        code: String,
        helmetColor: Long,
        teamId: String,
        primaryColor: Long,
        secondaryColor: Long
    ) -> Unit
) {
    BackHandler(onBack = onBack)
    var name by remember { mutableStateOf("A. Mercer") }
    var code by remember { mutableStateOf("MER") }
    val starterTeams = remember { CareerLogic.initialTeams().filter { it.tier <= 2 } }
    var selectedTeamId by remember { mutableStateOf(starterTeams.first().id) }
    val selectedTeam = starterTeams.firstOrNull { it.id == selectedTeamId } ?: starterTeams.first()

    var customPrimary by remember { mutableLongStateOf(selectedTeam.primaryColorArgb) }
    var customSecondary by remember { mutableLongStateOf(selectedTeam.accentColorArgb) }
    var customHelmet by remember { mutableLongStateOf(0xFF00E5FFL) }
    var hasEditedColors by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xDC0E1116))
            .safeDrawingPadding()
            .imePadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        val isCompact = maxWidth < 600.dp || maxWidth < maxHeight
        val identityPane: @Composable (Modifier) -> Unit = { paneMod ->
            // Driver Identity, Rookie Team Picker & CTAs
            Column(
                modifier = paneMod,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("NEW CAREER DRIVER", style = MaterialTheme.typography.headlineSmall.copy(color = TextPrimary, fontWeight = FontWeight.Bold))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { if (it.length <= 16) name = it },
                        label = { Text("Driver Name") },
                        singleLine = true,
                        modifier = Modifier.weight(1.5f).testTag("driver_name_input")
                    )
                    OutlinedTextField(
                        value = code,
                        onValueChange = { if (it.length <= 3) code = it.uppercase() },
                        label = { Text("Tag") },
                        singleLine = true,
                        modifier = Modifier.weight(0.75f).testTag("driver_code_input")
                    )
                }

                Text("CHOOSE ROOKIE TEAM", style = MaterialTheme.typography.labelSmall.copy(color = AccentCyan, letterSpacing = 1.sp))
                for (team in starterTeams) {
                    val selected = team.id == selectedTeamId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) Color(team.primaryColorArgb).copy(alpha = 0.22f) else BgCarbon)
                            .border(
                                if (selected) 1.5.dp else 0.75.dp,
                                if (selected) Color(team.primaryColorArgb) else HairlineBorder,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable {
                                selectedTeamId = team.id
                                if (!hasEditedColors) {
                                    customPrimary = team.primaryColorArgb
                                    customSecondary = team.accentColorArgb
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("starter_team_${team.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.size(width = 5.dp, height = 24.dp).background(Color(team.primaryColorArgb)))
                            Column {
                                Text(team.name, style = MaterialTheme.typography.titleSmall.copy(color = TextPrimary, fontWeight = FontWeight.Bold))
                                Text(
                                    "Rating ${CareerLogic.teamOverallRating(team)} · Top ${when (team.tier) { 2 -> 3; else -> 4 }}",
                                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary, fontSize = 10.sp)
                                )
                            }
                        }
                        Text("T${team.tier}", style = MaterialTheme.typography.labelLarge.copy(color = Color(team.primaryColorArgb)))
                    }
                }

                Spacer(Modifier.height(2.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onBack,
                        modifier = Modifier.weight(0.9f).height(48.dp).testTag("new_career_back_btn")
                    ) { Text("BACK", color = TextPrimary) }
                    Button(
                        onClick = {
                            onConfirm(
                                name,
                                code,
                                customHelmet,
                                selectedTeamId,
                                if (hasEditedColors) customPrimary else 0L,
                                if (hasEditedColors) customSecondary else 0L
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = BgCarbon),
                        modifier = Modifier.weight(1.4f).height(48.dp).testTag("sign_starter_contract_btn")
                    ) { Text("SIGN & ENTER", fontWeight = FontWeight.Bold) }
                }
            }
        }

        val liveryPane: @Composable (Modifier) -> Unit = { paneMod ->
            LiveryEditorSection(
                teamId = selectedTeam.id,
                carNumber = selectedTeam.carNumber,
                primaryArgb = customPrimary,
                secondaryArgb = customSecondary,
                helmetArgb = customHelmet,
                onSelectPrimary = {
                    customPrimary = it
                    hasEditedColors = true
                },
                onSelectSecondary = {
                    customSecondary = it
                    hasEditedColors = true
                },
                onSelectHelmet = {
                    customHelmet = it
                },
                onResetTeamDefault = {
                    customPrimary = selectedTeam.primaryColorArgb
                    customSecondary = selectedTeam.accentColorArgb
                    customHelmet = 0xFF00E5FFL
                    hasEditedColors = false
                },
                modifier = paneMod
            )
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
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                identityPane(Modifier.fillMaxWidth())
                liveryPane(Modifier.fillMaxWidth())
            }
        } else {
            Row(
                modifier = Modifier
                    .widthIn(max = 860.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(PanelGraphite)
                    .border(1.dp, HairlineBorder, RoundedCornerShape(18.dp))
                    .padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                identityPane(Modifier.weight(0.95f).verticalScroll(rememberScrollState()))
                liveryPane(Modifier.weight(1.05f).verticalScroll(rememberScrollState()))
            }
        }
    }
}
