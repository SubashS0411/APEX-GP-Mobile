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
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.game.CareerTab
import com.example.career.UpgradeDepartment
import com.example.data.CareerProfile
import com.example.data.ContractEntity
import com.example.data.DriverStandingEntity
import com.example.data.RaceResultEntity
import com.example.data.TeamEntity
import com.example.game.CircuitDefinition
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.BgCarbon
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.PanelGlass
import com.example.ui.theme.PanelGraphite
import com.example.ui.theme.SignalGold
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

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
    onClearNegMsg: () -> Unit
) {
    BackHandler(onBack = onBackToIntro)
    var negotiatingContractId by remember { mutableStateOf<String?>(null) }

    val activeTeam = teams.firstOrNull { it.id == profile.activeTeamId } ?: teams.firstOrNull()
    val activeContract = contracts.firstOrNull { it.id == "contract_${profile.activeTeamId}" }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xD80E1116), Color(0xBD0E1116), Color(0xF00E1116))))
            .safeDrawingPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Paddock Telemetry Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(PanelGlass)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBackToIntro, modifier = Modifier.testTag("hub_back_btn")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Main menu", tint = TextPrimary)
                    }
                    Column {
                        Text(
                            text = if (profile.offSeasonOpen) "SEASON ${profile.season} COMPLETE" else "SEASON ${profile.season} · ROUND ${profile.currentRound}/6",
                            style = MaterialTheme.typography.labelMedium.copy(color = AccentCyan, fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "${profile.driverCode} · ${activeTeam?.name ?: ""}",
                            style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary)
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(end = 6.dp)) {
                    MetricPill("$${profile.budget / 1000}K", "BUDGET", AccentCyan)
                    MetricPill("${profile.rdPoints}", "R&D", SignalGold)
                    MetricPill("${profile.reputation}", "REP", TextPrimary)
                }
            }

            // Status toast banner
            statusToast?.let { msg ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(AccentCyan.copy(alpha = 0.2f))
                        .border(1.dp, AccentCyan, RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(msg, style = MaterialTheme.typography.labelMedium.copy(color = AccentCyan))
                }
            }

            // Tab Content
            Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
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

            // Bottom Navigation Bar (48dp+ touch targets)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(PanelGraphite)
                    .border(0.75.dp, HairlineBorder)
                    .padding(vertical = 4.dp, horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                TabButton(Icons.Filled.EmojiEvents, "PADDOCK", activeTab == CareerTab.OVERVIEW, "tab_overview") { onSelectTab(CareerTab.OVERVIEW) }
                TabButton(Icons.Filled.CalendarMonth, "CALENDAR", activeTab == CareerTab.CALENDAR, "tab_calendar") { onSelectTab(CareerTab.CALENDAR) }
                TabButton(Icons.Filled.Build, "R&D", activeTab == CareerTab.GARAGE, "tab_garage") { onSelectTab(CareerTab.GARAGE) }
                TabButton(Icons.Filled.Description, "DEALS", activeTab == CareerTab.CONTRACTS, "tab_contracts") { onSelectTab(CareerTab.CONTRACTS) }
            }
        }

        // Interactive Negotiation Modal Sheet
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
    Column(horizontalAlignment = Alignment.End) {
        Text(value, style = MaterialTheme.typography.labelLarge.copy(color = color, fontSize = 12.sp))
        Text(label, style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, fontSize = 7.sp))
    }
}

@Composable
private fun TabButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .testTag(tag)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) AccentCyan.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(icon, contentDescription = label, tint = if (selected) AccentCyan else TextSecondary, modifier = Modifier.size(20.dp))
        Text(label, style = MaterialTheme.typography.labelSmall.copy(color = if (selected) AccentCyan else TextSecondary, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal))
    }
}
