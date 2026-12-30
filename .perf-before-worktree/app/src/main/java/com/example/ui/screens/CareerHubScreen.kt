package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.EmojiEvents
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.career.UpgradeDepartment
import com.example.data.CareerProfile
import com.example.data.ContractEntity
import com.example.data.DriverStandingEntity
import com.example.data.RaceResultEntity
import com.example.data.TeamEntity
import com.example.game.CareerTab
import com.example.game.CircuitDefinition
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.PanelGlass
import com.example.ui.theme.PanelGraphite
import com.example.ui.theme.SignalGold
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Landscape Career Hub with a left NavigationRail, slim top telemetry header,
 * and spacious two-column content tabs.
 */
@Composable
fun CareerHubScreen(
    profile: CareerProfile,
    teams: List<TeamEntity>,
    contracts: List<ContractEntity>,
    standings: List<DriverStandingEntity>,
    results: List<RaceResultEntity>,
    activeTab: CareerTab,
    statusToast: String?,
    negotiationMessage: String?,
    onSelectTab: (CareerTab) -> Unit,
    onBackToIntro: () -> Unit,
    onRaceNow: (round: Int?) -> Unit,
    onStartNextSeason: () -> Unit,
    onPreviewCircuit: (CircuitDefinition) -> Unit,
    onUpgrade: (UpgradeDepartment) -> Unit,
    onNegotiate: (contractId: String, salary: Int, bonus: Int, seasons: Int) -> Unit,
    onAcceptDirect: (contractId: String) -> Unit,
    onClearNegMsg: () -> Unit,
    onOpenShowroom: () -> Unit
) {
    BackHandler(onBack = onBackToIntro)
    var negotiatingContractId by remember { mutableStateOf<String?>(null) }

    val activeTeam = teams.firstOrNull { it.id == profile.activeTeamId } ?: teams.firstOrNull()
    val activeContract = contracts.firstOrNull { it.id == "contract_${profile.activeTeamId}" && it.status == "ACTIVE" }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.horizontalGradient(listOf(Color(0xE00E1116), Color(0xCC0E1116), Color(0xEC0E1116))))
            .safeDrawingPadding()
    ) {
        val isCompact = maxWidth < 600.dp || maxWidth < maxHeight

        val workspaceContent: @Composable (Modifier) -> Unit = { mod ->
            Column(modifier = mod) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(PanelGlass)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                        if (isCompact) {
                            IconButton(onClick = onBackToIntro, modifier = Modifier.testTag("hub_back_btn")) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Main menu", tint = TextPrimary)
                            }
                        }
                        Text(
                            text = if (profile.offSeasonOpen) "S${profile.season} COMPLETE" else "S${profile.season} · R${profile.currentRound}/6",
                            style = MaterialTheme.typography.labelLarge.copy(color = AccentCyan, fontWeight = FontWeight.Bold)
                        )
                        if (!isCompact) {
                            Text(
                                text = "${profile.driverCode} · ${activeTeam?.name ?: ""}",
                                style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary)
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MetricPill("$${profile.budget / 1000}K", "BUDGET", AccentCyan)
                        MetricPill("${profile.rdPoints}", "R&D", SignalGold)
                        MetricPill("${profile.reputation}", "REP", TextPrimary)
                    }
                }

                statusToast?.let { msg ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(AccentCyan.copy(alpha = 0.2f))
                            .border(1.dp, AccentCyan, RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text(msg, style = MaterialTheme.typography.labelMedium.copy(color = AccentCyan))
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    when (activeTab) {
                        CareerTab.OVERVIEW -> if (activeTeam != null) {
                            PaddockOverviewTab(
                                profile = profile,
                                activeTeam = activeTeam,
                                activeContract = activeContract,
                                standings = standings,
                                teams = teams,
                                onRaceNext = { onRaceNow(null) },
                                onOpenContracts = { onSelectTab(CareerTab.CONTRACTS) },
                                onStartNextSeason = onStartNextSeason
                            )
                        }
                        CareerTab.CALENDAR -> CalendarTab(
                            profile = profile,
                            results = results,
                            onPreview = onPreviewCircuit,
                            onRaceRound = { onRaceNow(it) }
                        )
                        CareerTab.GARAGE -> if (activeTeam != null) {
                            GarageRdTab(
                                profile = profile,
                                team = activeTeam,
                                onUpgrade = onUpgrade
                            )
                        }
                        CareerTab.CONTRACTS -> ContractsTab(
                            profile = profile,
                            teams = teams,
                            contracts = contracts,
                            onOpenNegotiation = { id ->
                                onClearNegMsg()
                                negotiatingContractId = id
                            }
                        )
                    }
                }
            }
        }

        if (isCompact) {
            Column(modifier = Modifier.fillMaxSize()) {
                workspaceContent(Modifier.weight(1f).fillMaxWidth())
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(PanelGraphite)
                        .border(0.75.dp, HairlineBorder)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    RailTabButton(Icons.Filled.EmojiEvents, "PADDOCK", activeTab == CareerTab.OVERVIEW, "tab_overview", Modifier.weight(1f)) { onSelectTab(CareerTab.OVERVIEW) }
                    RailTabButton(Icons.Filled.CalendarMonth, "TRACKS", activeTab == CareerTab.CALENDAR, "tab_calendar", Modifier.weight(1f)) { onSelectTab(CareerTab.CALENDAR) }
                    RailTabButton(Icons.Filled.Build, "R&D", activeTab == CareerTab.GARAGE, "tab_garage", Modifier.weight(1f)) { onSelectTab(CareerTab.GARAGE) }
                    RailTabButton(Icons.Filled.Description, "DEALS", activeTab == CareerTab.CONTRACTS, "tab_contracts", Modifier.weight(1f)) { onSelectTab(CareerTab.CONTRACTS) }
                    IconButton(onClick = onOpenShowroom, modifier = Modifier.testTag("hub_showroom_btn")) {
                        Icon(Icons.Filled.DirectionsCar, contentDescription = "Garage showroom", tint = AccentCyan)
                    }
                }
            }
        } else {
            Row(modifier = Modifier.fillMaxSize()) {
                // LEFT NAVIGATION RAIL (landscape ergonomic thumb zone)
                Column(
                    modifier = Modifier
                        .width(82.dp)
                        .fillMaxHeight()
                        .background(PanelGraphite)
                        .border(0.75.dp, HairlineBorder)
                        .padding(vertical = 6.dp, horizontal = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = onBackToIntro, modifier = Modifier.testTag("hub_back_btn")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Main menu", tint = TextPrimary)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        RailTabButton(Icons.Filled.EmojiEvents, "PADDOCK", activeTab == CareerTab.OVERVIEW, "tab_overview") { onSelectTab(CareerTab.OVERVIEW) }
                        RailTabButton(Icons.Filled.CalendarMonth, "TRACKS", activeTab == CareerTab.CALENDAR, "tab_calendar") { onSelectTab(CareerTab.CALENDAR) }
                        RailTabButton(Icons.Filled.Build, "R&D", activeTab == CareerTab.GARAGE, "tab_garage") { onSelectTab(CareerTab.GARAGE) }
                        RailTabButton(Icons.Filled.Description, "DEALS", activeTab == CareerTab.CONTRACTS, "tab_contracts") { onSelectTab(CareerTab.CONTRACTS) }
                    }
                    IconButton(onClick = onOpenShowroom, modifier = Modifier.testTag("hub_showroom_btn")) {
                        Icon(Icons.Filled.DirectionsCar, contentDescription = "Garage showroom", tint = AccentCyan)
                    }
                }
                workspaceContent(Modifier.weight(1f).fillMaxHeight())
            }
        }

        val negContract = contracts.firstOrNull { it.id == negotiatingContractId }
        val negTeam = negContract?.let { c -> teams.firstOrNull { it.id == c.teamId } }
        if (negContract != null && negTeam != null) {
            NegotiationSheet(
                offer = negContract,
                team = negTeam,
                reputation = profile.reputation,
                feedbackMessage = negotiationMessage,
                onSubmitCounter = { sal, bon, len -> onNegotiate(negContract.id, sal, bon, len) },
                onAcceptOffer = {
                    onAcceptDirect(negContract.id)
                    negotiatingContractId = null
                },
                onClose = { negotiatingContractId = null; onClearNegMsg() }
            )
        }
    }
}

@Composable
private fun MetricPill(value: String, label: String, color: Color) {
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(value, style = MaterialTheme.typography.labelLarge.copy(color = color, fontSize = 12.sp))
        Text(label, style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, fontSize = 8.sp))
    }
}

@Composable
private fun RailTabButton(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    tag: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .height(52.dp)
            .testTag(tag)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) AccentCyan.copy(alpha = 0.18f) else Color.Transparent)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = label, tint = if (selected) AccentCyan else TextSecondary, modifier = Modifier.size(19.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall.copy(
                color = if (selected) AccentCyan else TextSecondary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                fontSize = 8.sp
            )
        )
    }
}
