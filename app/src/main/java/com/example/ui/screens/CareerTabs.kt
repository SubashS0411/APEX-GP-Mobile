package com.example.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Upgrade
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.career.CareerLogic
import com.example.career.UpgradeDepartment
import com.example.data.CareerProfile
import com.example.data.ContractEntity
import com.example.data.DriverStandingEntity
import com.example.data.RaceResultEntity
import com.example.data.TeamEntity
import com.example.game.CircuitDefinition
import com.example.game.track.CircuitLibrary
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.BgCarbon
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.PanelGraphite
import com.example.ui.theme.RacingRed
import com.example.ui.theme.SignalGold
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun PaddockOverviewTab(
    profile: CareerProfile,
    activeTeam: TeamEntity,
    activeContract: ContractEntity?,
    standings: List<DriverStandingEntity>,
    teams: List<TeamEntity>,
    onRaceNext: () -> Unit,
    onOpenContracts: () -> Unit,
    onStartNextSeason: () -> Unit
) {
    val nextCircuit = CircuitLibrary.byRound(profile.currentRound.coerceIn(1, 6))
    val teamColor = Color(activeTeam.primaryColorArgb)

    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            // Hero Next-Race or Season-Finale Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(PanelGraphite)
                    .border(1.dp, teamColor.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (profile.offSeasonOpen) {
                    val champWinner = standings.firstOrNull()
                    Text("OFF-SEASON CONTRACT MARKET", style = MaterialTheme.typography.labelSmall.copy(color = SignalGold, letterSpacing = 1.2.sp))
                    Text(
                        text = if (champWinner?.isPlayer == true) "WORLD CHAMPION!" else "CHAMPION: ${champWinner?.displayName ?: "-"}",
                        style = MaterialTheme.typography.headlineMedium.copy(color = TextPrimary)
                    )
                    Text(
                        "Review rival contract offers before advancing to Season ${profile.season + 1}.",
                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = onOpenContracts, modifier = Modifier.weight(1f).height(48.dp)) {
                            Text("NEGOTIATE", color = AccentCyan, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = onStartNextSeason,
                            colors = ButtonDefaults.buttonColors(containerColor = RacingRed),
                            modifier = Modifier.weight(1.2f).height(48.dp).testTag("start_next_season_btn")
                        ) { Text("SEASON ${profile.season + 1}", fontWeight = FontWeight.Bold) }
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text("NEXT GRAND PRIX · ROUND ${profile.currentRound}/6", style = MaterialTheme.typography.labelSmall.copy(color = AccentCyan))
                            Text(nextCircuit.name, style = MaterialTheme.typography.headlineMedium.copy(color = TextPrimary))
                            Text("${nextCircuit.location} · ${nextCircuit.styleTag}", style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary))
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("CAR ${CareerLogic.teamOverallRating(activeTeam)}", style = MaterialTheme.typography.labelLarge.copy(color = teamColor))
                            Text("OBJ P≤${activeContract?.objectiveRank ?: 4}", style = MaterialTheme.typography.labelSmall.copy(color = SignalGold))
                        }
                    }
                    Button(
                        onClick = onRaceNext,
                        colors = ButtonDefaults.buttonColors(containerColor = RacingRed),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("race_next_weekend_btn")
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("START 3-LAP RACE WEEKEND", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                    }
                }
            }
        }

        item {
            // Compact Career Trophy Row
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CareerStatTile("TITLES", "${profile.championships}", SignalGold, Modifier.weight(1f))
                CareerStatTile("WINS", "${profile.totalWins}", AccentCyan, Modifier.weight(1f))
                CareerStatTile("PODIUMS", "${profile.totalPodiums}", SignalGreen, Modifier.weight(1f))
                CareerStatTile("RACES", "${profile.careerRaces}", TextPrimary, Modifier.weight(1f))
            }
        }

        item {
            Text("DRIVERS CHAMPIONSHIP", style = MaterialTheme.typography.labelMedium.copy(color = AccentCyan), modifier = Modifier.padding(top = 4.dp))
        }
        items(standings, key = { it.id }) { row ->
            val rank = standings.indexOf(row) + 1
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (row.isPlayer) RacingRed.copy(alpha = 0.22f) else PanelGraphite)
                    .border(0.75.dp, HairlineBorder, RoundedCornerShape(9.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("P$rank", style = MaterialTheme.typography.labelLarge.copy(color = TextPrimary), modifier = Modifier.width(30.dp))
                Box(Modifier.size(width = 4.dp, height = 18.dp).background(Color(row.colorArgb)))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(row.displayName, style = MaterialTheme.typography.titleMedium.copy(color = TextPrimary, fontSize = 14.sp))
                    Text("${row.wins}W · ${row.podiums}P · ${row.fastestLaps} FL", style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary))
                }
                Text("${row.points} PTS", style = MaterialTheme.typography.labelLarge.copy(color = AccentCyan))
            }
        }

        item {
            Text("CONSTRUCTORS", style = MaterialTheme.typography.labelMedium.copy(color = AccentCyan), modifier = Modifier.padding(top = 6.dp))
        }
        val sortedTeams = teams.sortedByDescending { it.constructorPoints }
        items(sortedTeams, key = { it.id }) { t ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(9.dp))
                    .background(PanelGraphite)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(width = 4.dp, height = 16.dp).background(Color(t.primaryColorArgb)))
                Spacer(Modifier.width(8.dp))
                Text(t.name, style = MaterialTheme.typography.titleMedium.copy(color = TextPrimary, fontSize = 13.sp), modifier = Modifier.weight(1f))
                Text("OVR ${CareerLogic.teamOverallRating(t)}", style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary), modifier = Modifier.padding(end = 10.dp))
                Text("${t.constructorPoints} PTS", style = MaterialTheme.typography.labelLarge.copy(color = TextPrimary))
            }
        }
        item { Spacer(Modifier.height(6.dp)) }
    }
}

@Composable
fun CalendarTab(
    profile: CareerProfile,
    results: List<RaceResultEntity>,
    onPreview: (CircuitDefinition) -> Unit,
    onRaceRound: (Int) -> Unit
) {
    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("SEASON ${profile.season} CALENDAR · 6 CIRCUITS", style = MaterialTheme.typography.labelMedium.copy(color = AccentCyan))
        }
        items(CircuitLibrary.circuits, key = { it.id }) { circuit ->
            val pastResult = results.firstOrNull { it.season == profile.season && it.round == circuit.round }
            val isNext = !profile.offSeasonOpen && circuit.round == profile.currentRound
            val themeCol = Color(circuit.theme.kerbAArgb)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isNext) PanelGraphite else BgCarbon.copy(alpha = 0.85f))
                    .border(if (isNext) 1.5.dp else 0.75.dp, if (isNext) AccentCyan else HairlineBorder, RoundedCornerShape(12.dp))
                    .clickable { onPreview(circuit) }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(themeCol.copy(alpha = 0.25f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("R${circuit.round}", style = MaterialTheme.typography.labelLarge.copy(color = themeCol))
                    }
                    Column {
                        Text(circuit.name, style = MaterialTheme.typography.titleMedium.copy(color = TextPrimary, fontWeight = FontWeight.Bold))
                        Text("${circuit.location} · ${circuit.styleTag}", style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary))
                    }
                }
                when {
                    pastResult != null -> {
                        Text("P${pastResult.finishPosition}", style = MaterialTheme.typography.labelLarge.copy(color = if (pastResult.finishPosition == 1) SignalGold else SignalGreen))
                    }
                    isNext -> {
                        Button(
                            onClick = { onRaceRound(circuit.round) },
                            colors = ButtonDefaults.buttonColors(containerColor = RacingRed),
                            modifier = Modifier.height(48.dp).testTag("calendar_race_btn")
                        ) {
                            Icon(Icons.Filled.Flag, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("RACE")
                        }
                    }
                    else -> Text("UPCOMING", style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary))
                }
            }
        }
    }
}

@Composable
fun GarageRdTab(
    profile: CareerProfile,
    team: TeamEntity,
    onUpgrade: (UpgradeDepartment) -> Unit
) {
    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("${team.name.uppercase()} R&D GARAGE", style = MaterialTheme.typography.labelMedium.copy(color = AccentCyan))
                    Text("Car Rating: ${CareerLogic.teamOverallRating(team)} / 99", style = MaterialTheme.typography.titleMedium.copy(color = TextPrimary))
                }
                Text("Upgrades boost live physics", style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary))
            }
        }

        items(UpgradeDepartment.entries) { dept ->
            val level = CareerLogic.levelFor(team, dept)
            val maxed = level >= CareerLogic.MAX_UPGRADE_LEVEL
            val costMoney = CareerLogic.upgradeCostMoney(level)
            val costRd = CareerLogic.upgradeCostRd(level)
            val canAfford = !maxed && profile.budget >= costMoney && profile.rdPoints >= costRd

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(PanelGraphite)
                    .border(0.75.dp, HairlineBorder, RoundedCornerShape(12.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text(dept.label, style = MaterialTheme.typography.titleMedium.copy(color = TextPrimary, fontWeight = FontWeight.Bold))
                        Text("${dept.statLabel} · ${dept.effectPerLevel}", style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary))
                    }
                    Text("LVL $level/5", style = MaterialTheme.typography.labelLarge.copy(color = if (maxed) SignalGold else AccentCyan))
                }

                // 5-segment upgrade bar
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                    for (i in 1..5) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(if (i <= level) AccentCyan else BgCarbon)
                        )
                    }
                }

                if (maxed) {
                    Text("MAXED OUT", style = MaterialTheme.typography.labelMedium.copy(color = SignalGold))
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "$${costMoney / 1000}K  +  $costRd R&D",
                            style = MaterialTheme.typography.labelMedium.copy(color = if (canAfford) TextPrimary else RacingRed)
                        )
                        Button(
                            onClick = { onUpgrade(dept) },
                            enabled = canAfford,
                            colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = BgCarbon),
                            modifier = Modifier.height(48.dp).testTag("upgrade_${dept.name.lowercase()}_btn")
                        ) {
                            Icon(Icons.Filled.Upgrade, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("DEVELOP", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ContractsTab(
    profile: CareerProfile,
    teams: List<TeamEntity>,
    contracts: List<ContractEntity>,
    onOpenNegotiation: (String) -> Unit
) {
    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(
                if (profile.offSeasonOpen) "OFF-SEASON OFFERS OPEN" else "ACTIVE CONTRACT & RIVAL INTEREST",
                style = MaterialTheme.typography.labelMedium.copy(color = AccentCyan)
            )
        }
        items(contracts, key = { it.id }) { c ->
            val team = teams.firstOrNull { it.id == c.teamId } ?: return@items
            val isActive = c.status == "ACTIVE"
            val isRejected = c.status == "REJECTED"
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(PanelGraphite)
                    .border(if (isActive) 1.5.dp else 0.75.dp, if (isActive) Color(team.primaryColorArgb) else HairlineBorder, RoundedCornerShape(12.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(width = 5.dp, height = 22.dp).background(Color(team.primaryColorArgb)))
                        Column {
                            Text(team.name, style = MaterialTheme.typography.titleMedium.copy(color = TextPrimary, fontWeight = FontWeight.Bold))
                            Text("Tier ${team.tier} · Car OVR ${CareerLogic.teamOverallRating(team)}", style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary))
                        }
                    }
                    Text(
                        text = if (isActive) "SIGNED" else if (isRejected) "WALKED" else "OFFER",
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = if (isActive) SignalGreen else if (isRejected) RacingRed else SignalGold,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("$${c.baseSalaryPerRace / 1000}K/race · $${c.winBonus / 1000}K win", style = MaterialTheme.typography.labelMedium.copy(color = TextPrimary))
                    Text("OBJ P≤${c.objectiveRank} · ${c.seasonsRemaining}Y", style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary))
                }

                if (isActive) {
                    Text("Team Satisfaction: ${c.teamSatisfaction}%", style = MaterialTheme.typography.labelSmall.copy(color = SignalGreen))
                } else if (!isRejected) {
                    val repMet = profile.reputation >= c.minReputation
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (repMet) "Eligible · Bonus $${c.signingBonus / 1000}K" else "Needs Rep ${c.minReputation}+",
                            style = MaterialTheme.typography.labelSmall.copy(color = if (repMet) SignalGreen else TextSecondary)
                        )
                        Button(
                            onClick = { onOpenNegotiation(c.id) },
                            colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = BgCarbon),
                            modifier = Modifier.height(48.dp).testTag("negotiate_${team.id}_btn")
                        ) { Text("NEGOTIATE", fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CareerStatTile(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(PanelGraphite)
            .border(0.75.dp, HairlineBorder, RoundedCornerShape(10.dp))
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, style = MaterialTheme.typography.headlineMedium.copy(color = color, fontWeight = FontWeight.Bold))
        Text(label, style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary, fontSize = 8.sp))
    }
}
