package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.ContractEntity
import com.example.data.TeamEntity
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.BgCarbon
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.PanelGraphite
import com.example.ui.theme.RacingRed
import com.example.ui.theme.SignalGold
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Interactive contract negotiation sheet with Salary, Win Bonus, and Length steppers
 * plus a live Team Patience meter.
 */
@Composable
fun NegotiationSheet(
    offer: ContractEntity,
    team: TeamEntity,
    reputation: Int,
    feedbackMessage: String?,
    onSubmitCounter: (salary: Int, winBonus: Int, seasons: Int) -> Unit,
    onAcceptOffer: () -> Unit,
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)
    var reqSalary by remember(offer.baseSalaryPerRace) { mutableIntStateOf(offer.baseSalaryPerRace) }
    var reqBonus by remember(offer.winBonus) { mutableIntStateOf(offer.winBonus) }
    var reqSeasons by remember(offer.seasonsTotal) { mutableIntStateOf(offer.seasonsTotal) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xC8090B10))
            .clickable(onClick = onClose),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 440.dp)
                .fillMaxWidth()
                .padding(16.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(PanelGraphite)
                .border(1.dp, Color(team.primaryColorArgb), RoundedCornerShape(18.dp))
                .clickable(enabled = false) {}
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(team.name.uppercase(), style = MaterialTheme.typography.headlineMedium.copy(color = Color(team.primaryColorArgb)))
                    Text("Objective: Finish P≤${offer.objectiveRank} · Min Rep ${offer.minReputation}", style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary))
                }
                Text("REP $reputation", style = MaterialTheme.typography.labelLarge.copy(color = AccentCyan))
            }

            // Team Patience bar
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("TEAM PATIENCE", style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary))
                    Text("${offer.patience}%", style = MaterialTheme.typography.labelSmall.copy(color = if (offer.patience > 45) SignalGreen else RacingRed))
                }
                Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(BgCarbon)) {
                    Box(
                        Modifier
                            .fillMaxWidth((offer.patience / 100f).coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .background(if (offer.patience > 45) SignalGreen else RacingRed)
                    )
                }
            }

            StepperRow(
                label = "Salary / Race",
                valueText = "$${reqSalary / 1000}K",
                onMinus = { reqSalary = (reqSalary - 10_000).coerceAtLeast(25_000) },
                onPlus = { reqSalary = (reqSalary + 10_000).coerceAtMost(320_000) }
            )
            StepperRow(
                label = "Win Bonus",
                valueText = "$${reqBonus / 1000}K",
                onMinus = { reqBonus = (reqBonus - 10_000).coerceAtLeast(15_000) },
                onPlus = { reqBonus = (reqBonus + 10_000).coerceAtMost(240_000) }
            )
            StepperRow(
                label = "Contract Length",
                valueText = "$reqSeasons Season${if (reqSeasons > 1) "s" else ""}",
                onMinus = { reqSeasons = 1 },
                onPlus = { reqSeasons = 2 }
            )

            feedbackMessage?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall.copy(color = SignalGold, fontWeight = FontWeight.SemiBold),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(BgCarbon)
                        .padding(10.dp)
                )
            }

            if (offer.status == "OFFER") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onSubmitCounter(reqSalary, reqBonus, reqSeasons) },
                        modifier = Modifier.weight(1f).height(48.dp).testTag("submit_counter_btn")
                    ) { Text("COUNTER", color = AccentCyan, fontWeight = FontWeight.Bold) }
                    Button(
                        onClick = onAcceptOffer,
                        colors = ButtonDefaults.buttonColors(containerColor = SignalGreen, contentColor = BgCarbon),
                        modifier = Modifier.weight(1f).height(48.dp).testTag("accept_offer_btn")
                    ) { Text("SIGN DEAL", fontWeight = FontWeight.Bold) }
                }
            }
            OutlinedButton(
                onClick = onClose,
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("close_negotiation_btn")
            ) { Text("CLOSE", color = TextPrimary) }
        }
    }
}

@Composable
private fun StepperRow(label: String, valueText: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(BgCarbon)
            .border(0.75.dp, HairlineBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium.copy(color = TextSecondary))
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onMinus) {
                Icon(Icons.Filled.Remove, contentDescription = "Decrease $label", tint = TextPrimary)
            }
            Text(valueText, style = MaterialTheme.typography.labelLarge.copy(color = TextPrimary))
            IconButton(onClick = onPlus) {
                Icon(Icons.Filled.Add, contentDescription = "Increase $label", tint = AccentCyan)
            }
        }
    }
}
