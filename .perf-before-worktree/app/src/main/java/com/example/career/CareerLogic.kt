package com.example.career

import com.example.data.CareerProfile
import com.example.data.ContractEntity
import com.example.data.DriverStandingEntity
import com.example.data.TeamEntity
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class UpgradeDepartment(val label: String, val statLabel: String, val effectPerLevel: String) {
    POWER("Power Unit", "Top Speed & Accel", "+6 km/h · +4% accel"),
    AERO("Aerodynamics", "High-Speed Grip", "+6% downforce"),
    CHASSIS("Chassis & Grip", "Cornering Balance", "+5% lateral grip"),
    ERS("ERS System", "Boost Capacity", "+18% energy · +15% regen")
}

data class UpgradeModifiers(
    val topSpeedMult: Float = 1f,
    val accelMult: Float = 1f,
    val downforceMult: Float = 1f,
    val lateralGripMult: Float = 1f,
    val ersCapacityMult: Float = 1f,
    val ersRechargeMult: Float = 1f
) {
    val overallRating: Int
        get() {
            val avg = (topSpeedMult + accelMult + downforceMult + lateralGripMult + ersCapacityMult) / 5f
            return ((avg - 0.88f) / 0.28f * 100f).toInt().coerceIn(55, 99)
        }
}

sealed class NegotiationOutcome {
    data class Accepted(val signedContract: ContractEntity, val message: String) : NegotiationOutcome()
    data class CounterOffer(val counter: ContractEntity, val message: String) : NegotiationOutcome()
    data class Rejected(val rejectedContract: ContractEntity, val message: String) : NegotiationOutcome()
}

data class WeekendPayout(
    val championshipPoints: Int,
    val prizeMoney: Int,
    val contractBonus: Int,
    val totalMoney: Int,
    val rdPoints: Int,
    val reputationDelta: Int,
    val fastestLapBonus: Boolean
)

/**
 * Pure domain logic for R&D physics conversion, upgrade costs, contract offer generation,
 * interactive negotiation evaluation, points scoring, and AI off-season development.
 */
object CareerLogic {
    const val SEASONS_ROUNDS = 6
    val POINTS_TABLE = intArrayOf(25, 18, 15, 12)
    const val FASTEST_LAP_POINT = 1
    const val MAX_UPGRADE_LEVEL = 5

    fun initialTeams(): List<TeamEntity> = listOf(
        TeamEntity(
            id = "velo", name = "Scuderia Velo", shortName = "VELO",
            primaryColorArgb = 0xFFE11D2EL, accentColorArgb = 0xFFF8FAFC,
            aiDriverName = "M. Rossi", aiDriverCode = "ROS", carNumber = 16,
            tier = 4, powerLevel = 4, aeroLevel = 4, chassisLevel = 3, ersLevel = 4,
            baseAiPace = 0.978f
        ),
        TeamEntity(
            id = "aero", name = "Aero Cyan", shortName = "AERO",
            primaryColorArgb = 0xFF00D2E6L, accentColorArgb = 0xFF0F172A,
            aiDriverName = "K. Vance", aiDriverCode = "VAN", carNumber = 27,
            tier = 3, powerLevel = 3, aeroLevel = 4, chassisLevel = 3, ersLevel = 3,
            baseAiPace = 0.958f
        ),
        TeamEntity(
            id = "solaris", name = "Solaris GP", shortName = "SOL",
            primaryColorArgb = 0xFFFACC15L, accentColorArgb = 0xFF1E293B,
            aiDriverName = "L. Moretti", aiDriverCode = "MOR", carNumber = 4,
            tier = 2, powerLevel = 2, aeroLevel = 2, chassisLevel = 3, ersLevel = 2,
            baseAiPace = 0.935f
        ),
        TeamEntity(
            id = "nord", name = "Nord Silver", shortName = "NORD",
            primaryColorArgb = 0xFFCBD5E1L, accentColorArgb = 0xFF0F172A,
            aiDriverName = "E. Lindqvist", aiDriverCode = "LIN", carNumber = 63,
            tier = 1, powerLevel = 1, aeroLevel = 2, chassisLevel = 1, ersLevel = 2,
            baseAiPace = 0.915f
        )
    )

    fun teamOverallRating(team: TeamEntity): Int {
        val avg = (team.powerLevel + team.aeroLevel + team.chassisLevel + team.ersLevel) / 4f
        return (60 + (avg - 1f) * 9.5f).toInt().coerceIn(58, 99)
    }

    /** Converts a team's R&D department levels (1..5) into real live physics multipliers. */
    fun modifiersForTeam(team: TeamEntity): UpgradeModifiers {
        val p = (team.powerLevel - 1).coerceIn(0, 4)
        val a = (team.aeroLevel - 1).coerceIn(0, 4)
        val c = (team.chassisLevel - 1).coerceIn(0, 4)
        val e = (team.ersLevel - 1).coerceIn(0, 4)
        return UpgradeModifiers(
            topSpeedMult = 0.96f + p * 0.022f,     // 0.96 -> 1.048 (~307 -> ~335 km/h)
            accelMult = 0.94f + p * 0.036f,        // 0.94 -> 1.084
            downforceMult = 0.92f + a * 0.055f,    // 0.92 -> 1.14
            lateralGripMult = 0.93f + c * 0.042f,  // 0.93 -> 1.098
            ersCapacityMult = 0.88f + e * 0.14f,   // 0.88 -> 1.44
            ersRechargeMult = 0.90f + e * 0.12f    // 0.90 -> 1.38
        )
    }

    fun upgradeCostMoney(currentLevel: Int): Int = when (currentLevel) {
        1 -> 120_000
        2 -> 240_000
        3 -> 410_000
        4 -> 650_000
        else -> 0
    }

    fun upgradeCostRd(currentLevel: Int): Int = when (currentLevel) {
        1 -> 45
        2 -> 85
        3 -> 140
        4 -> 210
        else -> 0
    }

    fun levelFor(team: TeamEntity, dept: UpgradeDepartment): Int = when (dept) {
        UpgradeDepartment.POWER -> team.powerLevel
        UpgradeDepartment.AERO -> team.aeroLevel
        UpgradeDepartment.CHASSIS -> team.chassisLevel
        UpgradeDepartment.ERS -> team.ersLevel
    }

    fun applyUpgrade(team: TeamEntity, dept: UpgradeDepartment): TeamEntity = when (dept) {
        UpgradeDepartment.POWER -> team.copy(powerLevel = (team.powerLevel + 1).coerceAtMost(MAX_UPGRADE_LEVEL))
        UpgradeDepartment.AERO -> team.copy(aeroLevel = (team.aeroLevel + 1).coerceAtMost(MAX_UPGRADE_LEVEL))
        UpgradeDepartment.CHASSIS -> team.copy(chassisLevel = (team.chassisLevel + 1).coerceAtMost(MAX_UPGRADE_LEVEL))
        UpgradeDepartment.ERS -> team.copy(ersLevel = (team.ersLevel + 1).coerceAtMost(MAX_UPGRADE_LEVEL))
    }

    fun buildStandings(profile: CareerProfile, teams: List<TeamEntity>): List<DriverStandingEntity> {
        val playerTeam = teams.firstOrNull { it.id == profile.activeTeamId } ?: teams.first()
        val list = ArrayList<DriverStandingEntity>(4)
        list.add(
            DriverStandingEntity(
                id = "player",
                displayName = profile.driverName,
                code = profile.driverCode,
                teamId = playerTeam.id,
                colorArgb = playerTeam.primaryColorArgb,
                isPlayer = true
            )
        )
        for (team in teams) {
            if (team.id == playerTeam.id) continue
            list.add(
                DriverStandingEntity(
                    id = team.id,
                    displayName = team.aiDriverName,
                    code = team.aiDriverCode,
                    teamId = team.id,
                    colorArgb = team.primaryColorArgb,
                    isPlayer = false
                )
            )
        }
        return list
    }

    fun createContractOfferForTeam(team: TeamEntity, reputation: Int, status: String = "OFFER"): ContractEntity {
        val repFactor = (reputation / 100f).coerceIn(0.15f, 1.0f)
        val salary = (38_000 + team.tier * 28_000 + (repFactor * 45_000)).toInt()
        val signing = (team.tier * 65_000 + (repFactor * 90_000)).toInt()
        val winBonus = 30_000 + team.tier * 22_000
        val podiumBonus = 15_000 + team.tier * 10_000
        val objRank = when (team.tier) {
            4 -> 1
            3 -> 2
            2 -> 3
            else -> 4
        }
        val minRep = when (team.tier) {
            4 -> 62
            3 -> 42
            2 -> 20
            else -> 0
        }
        return ContractEntity(
            id = "contract_${team.id}",
            teamId = team.id,
            status = status,
            baseSalaryPerRace = salary,
            signingBonus = signing,
            winBonus = winBonus,
            podiumBonus = podiumBonus,
            seasonsTotal = 1,
            seasonsRemaining = 1,
            objectiveRank = objRank,
            teamSatisfaction = 72,
            patience = 100,
            minReputation = minRep
        )
    }

    /**
     * Evaluates a player's counter-offer against the team's valuation & driver reputation.
     */
    fun evaluateNegotiation(
        baseOffer: ContractEntity,
        team: TeamEntity,
        reputation: Int,
        requestedSalary: Int,
        requestedWinBonus: Int,
        requestedSeasons: Int
    ): NegotiationOutcome {
        val fairSalary = 38_000 + team.tier * 28_000 + reputation * 520
        val fairWinBonus = 30_000 + team.tier * 22_000 + reputation * 260
        val repBonus = (reputation - baseOffer.minReputation).coerceAtLeast(-20)

        // How aggressive is the player's ask? 1.0 = fair, >1.25 = steep
        val salaryRatio = requestedSalary.toFloat() / max(1, fairSalary)
        val bonusRatio = requestedWinBonus.toFloat() / max(1, fairWinBonus)
        val demandIndex = salaryRatio * 0.65f + bonusRatio * 0.35f + (if (requestedSeasons == 2) 0.04f else 0f)
        val maxAcceptThreshold = 1.08f + (repBonus * 0.004f).coerceIn(-0.08f, 0.14f)

        return when {
            demandIndex <= maxAcceptThreshold && reputation + 12 >= baseOffer.minReputation -> {
                val signed = baseOffer.copy(
                    status = "ACTIVE",
                    baseSalaryPerRace = requestedSalary,
                    winBonus = requestedWinBonus,
                    seasonsTotal = requestedSeasons.coerceIn(1, 2),
                    seasonsRemaining = requestedSeasons.coerceIn(1, 2),
                    teamSatisfaction = 82
                )
                NegotiationOutcome.Accepted(
                    signed,
                    "${team.name} accepted your terms — welcome aboard!"
                )
            }
            baseOffer.patience <= 34 -> {
                val rejected = baseOffer.copy(status = "REJECTED", patience = 0)
                NegotiationOutcome.Rejected(
                    rejected,
                    "${team.name} ended negotiations. Build reputation or explore other offers."
                )
            }
            else -> {
                val newPatience = max(0, baseOffer.patience - ((abs(demandIndex - maxAcceptThreshold) * 95f).toInt().coerceIn(22, 42)))
                if (newPatience <= 0) {
                    val rejected = baseOffer.copy(status = "REJECTED", patience = 0)
                    return NegotiationOutcome.Rejected(
                        rejected,
                        "${team.name} ended negotiations. Build reputation or explore other offers."
                    )
                }
                val counterSalary = ((requestedSalary + fairSalary) * 0.5f).toInt().coerceAtMost((fairSalary * 1.12f).toInt())
                val counterBonus = ((requestedWinBonus + fairWinBonus) * 0.5f).toInt().coerceAtMost((fairWinBonus * 1.15f).toInt())
                val counter = baseOffer.copy(
                    baseSalaryPerRace = counterSalary,
                    winBonus = counterBonus,
                    seasonsTotal = requestedSeasons.coerceIn(1, 2),
                    seasonsRemaining = requestedSeasons.coerceIn(1, 2),
                    patience = newPatience
                )
                val hint = if (reputation < baseOffer.minReputation) {
                    "${team.name} wants more proven results first. Counter closer to their offer:"
                } else {
                    "${team.name} countered your proposal — patience remaining: $newPatience%."
                }
                NegotiationOutcome.CounterOffer(counter, hint)
            }
        }
    }

    fun calculateWeekendPayout(
        finishPosition: Int,
        gotFastestLap: Boolean,
        contract: ContractEntity?
    ): WeekendPayout {
        val basePts = POINTS_TABLE.getOrElse(finishPosition - 1) { 10 }
        val totalPts = basePts + if (gotFastestLap) FASTEST_LAP_POINT else 0
        val basePrize = when (finishPosition) {
            1 -> 140_000
            2 -> 95_000
            3 -> 68_000
            else -> 42_000
        }
        val salary = contract?.baseSalaryPerRace ?: 30_000
        val bonus = when {
            contract == null -> 0
            finishPosition == 1 -> contract.winBonus + contract.podiumBonus
            finishPosition <= 3 -> contract.podiumBonus
            else -> 0
        }
        val rd = when (finishPosition) {
            1 -> 65
            2 -> 48
            3 -> 36
            else -> 26
        } + if (gotFastestLap) 15 else 0
        val repDelta = when (finishPosition) {
            1 -> 10
            2 -> 6
            3 -> 3
            else -> -2
        } + if (gotFastestLap) 2 else 0

        return WeekendPayout(
            championshipPoints = totalPts,
            prizeMoney = basePrize,
            contractBonus = salary + bonus,
            totalMoney = basePrize + salary + bonus,
            rdPoints = rd,
            reputationDelta = repDelta,
            fastestLapBonus = gotFastestLap
        )
    }

    /** Mild rival AI development between seasons so competition keeps escalating. */
    fun evolveAiTeamsForNewSeason(teams: List<TeamEntity>, playerTeamId: String, season: Int): List<TeamEntity> {
        return teams.mapIndexed { idx, team ->
            if (team.id == playerTeamId) {
                team.copy(constructorPoints = 0)
            } else {
                val bump = if ((idx + season) % 2 == 0) 1 else 0
                team.copy(
                    constructorPoints = 0,
                    powerLevel = min(MAX_UPGRADE_LEVEL, team.powerLevel + bump),
                    aeroLevel = min(MAX_UPGRADE_LEVEL, team.aeroLevel + (1 - bump).coerceAtMost(if (season % 3 == 0) 1 else 0)),
                    baseAiPace = (team.baseAiPace + 0.004f).coerceAtMost(0.992f)
                )
            }
        }
    }
}
