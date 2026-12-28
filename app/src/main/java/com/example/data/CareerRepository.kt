package com.example.data

import com.example.career.CareerLogic
import com.example.career.NegotiationOutcome
import com.example.career.UpgradeDepartment
import com.example.career.WeekendPayout
import kotlinx.coroutines.flow.Flow

/**
 * Clean Repository abstracting Room DAO operations from ViewModels and UI.
 */
class CareerRepository(private val dao: CareerDao) {
    val profileFlow: Flow<CareerProfile?> = dao.observeProfile()
    val teamsFlow: Flow<List<TeamEntity>> = dao.observeTeams()
    val contractsFlow: Flow<List<ContractEntity>> = dao.observeContracts()
    val standingsFlow: Flow<List<DriverStandingEntity>> = dao.observeStandings()
    val resultsFlow: Flow<List<RaceResultEntity>> = dao.observeResults()

    suspend fun startNewCareer(
        driverName: String,
        driverCode: String,
        helmetColorArgb: Long,
        starterTeamId: String
    ) {
        dao.clearProfile()
        dao.clearTeams()
        dao.clearContracts()
        dao.clearStandings()
        dao.clearResults()

        val teams = CareerLogic.initialTeams()
        val chosenTeam = teams.firstOrNull { it.id == starterTeamId } ?: teams.last()
        val profile = CareerProfile(
            id = 1,
            driverName = driverName.trim().ifBlank { "A. Mercer" },
            driverCode = driverCode.trim().uppercase().take(3).ifBlank { "MER" },
            helmetColorArgb = helmetColorArgb,
            season = 1,
            currentRound = 1,
            budget = 160_000,
            rdPoints = 50,
            reputation = 28,
            activeTeamId = chosenTeam.id
        )

        val contracts = teams.map { team ->
            val status = if (team.id == chosenTeam.id) "ACTIVE" else "OFFER"
            CareerLogic.createContractOfferForTeam(team, profile.reputation, status)
        }

        dao.upsertTeams(teams)
        dao.upsertProfile(profile)
        dao.upsertContracts(contracts)
        dao.upsertStandings(CareerLogic.buildStandings(profile, teams))
    }

    suspend fun purchaseUpgrade(dept: UpgradeDepartment): Boolean {
        val profile = dao.getProfile() ?: return false
        val teams = dao.getTeams()
        val team = teams.firstOrNull { it.id == profile.activeTeamId } ?: return false
        val curLevel = CareerLogic.levelFor(team, dept)
        if (curLevel >= CareerLogic.MAX_UPGRADE_LEVEL) return false

        val moneyCost = CareerLogic.upgradeCostMoney(curLevel)
        val rdCost = CareerLogic.upgradeCostRd(curLevel)
        if (profile.budget < moneyCost || profile.rdPoints < rdCost) return false

        dao.updateTeam(CareerLogic.applyUpgrade(team, dept))
        dao.upsertProfile(profile.copy(budget = profile.budget - moneyCost, rdPoints = profile.rdPoints - rdCost))
        return true
    }

    suspend fun negotiateOffer(
        contractId: String,
        requestedSalary: Int,
        requestedWinBonus: Int,
        requestedSeasons: Int
    ): NegotiationOutcome? {
        val profile = dao.getProfile() ?: return null
        val contracts = dao.getContracts()
        val offer = contracts.firstOrNull { it.id == contractId } ?: return null
        val team = dao.getTeams().firstOrNull { it.id == offer.teamId } ?: return null

        val outcome = CareerLogic.evaluateNegotiation(
            baseOffer = offer,
            team = team,
            reputation = profile.reputation,
            requestedSalary = requestedSalary,
            requestedWinBonus = requestedWinBonus,
            requestedSeasons = requestedSeasons
        )

        when (outcome) {
            is NegotiationOutcome.Accepted -> {
                signContract(outcome.signedContract, profile, contracts)
            }
            is NegotiationOutcome.CounterOffer -> {
                dao.upsertContract(outcome.counter)
            }
            is NegotiationOutcome.Rejected -> {
                dao.upsertContract(outcome.rejectedContract)
            }
        }
        return outcome
    }

    suspend fun acceptOfferDirectly(contractId: String): Boolean {
        val profile = dao.getProfile() ?: return false
        val contracts = dao.getContracts()
        val offer = contracts.firstOrNull { it.id == contractId } ?: return false
        if (offer.status == "REJECTED") return false
        signContract(offer.copy(status = "ACTIVE"), profile, contracts)
        return true
    }

    private suspend fun signContract(
        signed: ContractEntity,
        profile: CareerProfile,
        allContracts: List<ContractEntity>
    ) {
        val updatedContracts = allContracts.map {
            when {
                it.id == signed.id -> signed.copy(status = "ACTIVE")
                it.status == "ACTIVE" -> it.copy(status = "OFFER")
                else -> it
            }
        }
        dao.upsertContracts(updatedContracts)
        val bonus = if (signed.teamId != profile.activeTeamId) signed.signingBonus else signed.signingBonus / 2
        val newProfile = profile.copy(
            activeTeamId = signed.teamId,
            budget = profile.budget + bonus
        )
        dao.upsertProfile(newProfile)

        // Rebuild driver standings if switching teams during off-season
        if (profile.offSeasonOpen) {
            val teams = dao.getTeams()
            dao.clearStandings()
            dao.upsertStandings(CareerLogic.buildStandings(newProfile, teams))
        }
    }

    /**
     * Records a completed career race weekend, updates driver & team standings,
     * awards payout/R&D/reputation, and advances round (or opens Off-Season after Round 6).
     */
    suspend fun recordRaceWeekend(
        circuitId: String,
        circuitName: String,
        raceOrderIds: List<String>,  // "player" or teamId, ordered P1..P4
        playerTotalTimeSec: Float,
        playerBestLapSec: Float,
        fastestLapHolderId: String
    ): WeekendPayout? {
        val profile = dao.getProfile() ?: return null
        val teams = dao.getTeams()
        val standings = dao.getStandings()
        val contracts = dao.getContracts()
        val activeContract = contracts.firstOrNull { it.id == "contract_${profile.activeTeamId}" }

        val playerPos = (raceOrderIds.indexOf("player") + 1).coerceIn(1, 4)
        val playerGotFl = fastestLapHolderId == "player"
        val payout = CareerLogic.calculateWeekendPayout(playerPos, playerGotFl, activeContract)

        // Update Driver Standings
        val updatedStandings = standings.map { row ->
            val pos = raceOrderIds.indexOf(row.id)
            if (pos < 0) row else {
                val basePts = CareerLogic.POINTS_TABLE.getOrElse(pos) { 10 }
                val fl = if (row.id == fastestLapHolderId) CareerLogic.FASTEST_LAP_POINT else 0
                row.copy(
                    points = row.points + basePts + fl,
                    wins = row.wins + if (pos == 0) 1 else 0,
                    podiums = row.podiums + if (pos <= 2) 1 else 0,
                    fastestLaps = row.fastestLaps + if (row.id == fastestLapHolderId) 1 else 0
                )
            }
        }
        dao.upsertStandings(updatedStandings)

        // Update Team Constructor Points
        val updatedTeams = teams.map { team ->
            val driverKey = if (team.id == profile.activeTeamId) "player" else team.id
            val pos = raceOrderIds.indexOf(driverKey)
            if (pos < 0) team else {
                val pts = CareerLogic.POINTS_TABLE.getOrElse(pos) { 10 } +
                    if (driverKey == fastestLapHolderId) CareerLogic.FASTEST_LAP_POINT else 0
                team.copy(constructorPoints = team.constructorPoints + pts)
            }
        }
        dao.upsertTeams(updatedTeams)

        // Persist RaceResult history
        dao.insertResult(
            RaceResultEntity(
                season = profile.season,
                round = profile.currentRound,
                circuitId = circuitId,
                circuitName = circuitName,
                teamId = profile.activeTeamId,
                finishPosition = playerPos,
                totalTimeSec = playerTotalTimeSec,
                bestLapSec = playerBestLapSec,
                gotFastestLap = playerGotFl,
                prizeEarned = payout.totalMoney,
                rdEarned = payout.rdPoints,
                repDelta = payout.reputationDelta
            )
        )

        val seasonFinished = profile.currentRound >= CareerLogic.SEASONS_ROUNDS
        val sortedFinal = updatedStandings.sortedWith(
            compareByDescending<DriverStandingEntity> { it.points }.thenByDescending { it.wins }
        )
        val playerChampRank = sortedFinal.indexOfFirst { it.isPlayer } + 1
        val wonTitle = seasonFinished && playerChampRank == 1

        // Update contract satisfaction
        activeContract?.let { c ->
            val satDelta = when {
                playerPos <= c.objectiveRank -> 8
                playerPos == c.objectiveRank + 1 -> 1
                else -> -8
            }
            dao.upsertContract(
                c.copy(
                    teamSatisfaction = (c.teamSatisfaction + satDelta).coerceIn(10, 100),
                    seasonsRemaining = if (seasonFinished) (c.seasonsRemaining - 1).coerceAtLeast(0) else c.seasonsRemaining
                )
            )
        }

        dao.upsertProfile(
            profile.copy(
                currentRound = if (seasonFinished) CareerLogic.SEASONS_ROUNDS + 1 else profile.currentRound + 1,
                budget = profile.budget + payout.totalMoney,
                rdPoints = profile.rdPoints + payout.rdPoints,
                reputation = (profile.reputation + payout.reputationDelta).coerceIn(5, 100),
                totalWins = profile.totalWins + if (playerPos == 1) 1 else 0,
                totalPodiums = profile.totalPodiums + if (playerPos <= 3) 1 else 0,
                totalFastestLaps = profile.totalFastestLaps + if (playerGotFl) 1 else 0,
                championships = profile.championships + if (wonTitle) 1 else 0,
                careerRaces = profile.careerRaces + 1,
                offSeasonOpen = seasonFinished
            )
        )

        if (seasonFinished) {
            // Refresh competing off-season contract offers using updated reputation
            val newRep = (profile.reputation + payout.reputationDelta).coerceIn(5, 100)
            val refreshedOffers = updatedTeams.map { team ->
                val isCurrent = team.id == profile.activeTeamId
                val cur = activeContract
                val status = if (isCurrent && (cur?.seasonsRemaining ?: 0) > 1) "ACTIVE" else "OFFER"
                CareerLogic.createContractOfferForTeam(team, newRep, status)
            }
            dao.upsertContracts(refreshedOffers)
        }
        return payout
    }

    suspend fun startNextSeason() {
        val profile = dao.getProfile() ?: return
        val nextSeason = profile.season + 1
        val evolvedTeams = CareerLogic.evolveAiTeamsForNewSeason(dao.getTeams(), profile.activeTeamId, nextSeason)
        val newProfile = profile.copy(
            season = nextSeason,
            currentRound = 1,
            offSeasonOpen = false
        )
        dao.upsertTeams(evolvedTeams)
        dao.upsertProfile(newProfile)
        dao.clearStandings()
        dao.upsertStandings(CareerLogic.buildStandings(newProfile, evolvedTeams))
    }
}
