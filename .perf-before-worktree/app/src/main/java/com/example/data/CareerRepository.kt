package com.example.data

import androidx.room.withTransaction
import com.example.career.CareerLogic
import com.example.career.NegotiationOutcome
import com.example.career.UpgradeDepartment
import com.example.career.WeekendPayout
import kotlinx.coroutines.flow.Flow

/**
 * Clean Repository abstracting Room DAO operations from ViewModels and UI.
 */
class CareerRepository(private val db: CareerDatabase) {
    private val dao: CareerDao = db.careerDao()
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
    ) = db.withTransaction {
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

    suspend fun purchaseUpgrade(dept: UpgradeDepartment): Boolean = db.withTransaction {
        val profile = dao.getProfile() ?: return@withTransaction false
        val teams = dao.getTeams()
        val team = teams.firstOrNull { it.id == profile.activeTeamId } ?: return@withTransaction false
        val curLevel = CareerLogic.levelFor(team, dept)
        if (curLevel >= CareerLogic.MAX_UPGRADE_LEVEL) return@withTransaction false

        val moneyCost = CareerLogic.upgradeCostMoney(curLevel)
        val rdCost = CareerLogic.upgradeCostRd(curLevel)
        if (profile.budget < moneyCost || profile.rdPoints < rdCost) return@withTransaction false

        dao.updateTeam(CareerLogic.applyUpgrade(team, dept))
        dao.upsertProfile(profile.copy(budget = profile.budget - moneyCost, rdPoints = profile.rdPoints - rdCost))
        true
    }

    suspend fun negotiateOffer(
        contractId: String,
        requestedSalary: Int,
        requestedWinBonus: Int,
        requestedSeasons: Int
    ): NegotiationOutcome? = db.withTransaction {
        val profile = dao.getProfile() ?: return@withTransaction null
        val contracts = dao.getContracts()
        val offer = contracts.firstOrNull { it.id == contractId } ?: return@withTransaction null
        if (offer.status != "OFFER") return@withTransaction null
        val team = dao.getTeams().firstOrNull { it.id == offer.teamId } ?: return@withTransaction null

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
        outcome
    }

    suspend fun acceptOfferDirectly(contractId: String): Boolean = db.withTransaction {
        val profile = dao.getProfile() ?: return@withTransaction false
        val contracts = dao.getContracts()
        val offer = contracts.firstOrNull { it.id == contractId } ?: return@withTransaction false
        if (offer.status != "OFFER") return@withTransaction false
        signContract(offer.copy(status = "ACTIVE"), profile, contracts)
        true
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

        // Keep finished-season standings intact during off-season (rebuilt on startNextSeason).
        // For mid-season switches, swap driver seat affiliations without wiping accumulated points.
        if (!profile.offSeasonOpen && signed.teamId != profile.activeTeamId) {
            val teams = dao.getTeams()
            val oldTeam = teams.firstOrNull { it.id == profile.activeTeamId }
            val newTeam = teams.firstOrNull { it.id == signed.teamId }
            if (oldTeam != null && newTeam != null) {
                val updatedStandings = dao.getStandings().map { row ->
                    when {
                        row.isPlayer -> row.copy(teamId = newTeam.id, colorArgb = newTeam.primaryColorArgb)
                        row.id == newTeam.id -> DriverStandingEntity(
                            id = oldTeam.id,
                            displayName = oldTeam.aiDriverName,
                            code = oldTeam.aiDriverCode,
                            teamId = oldTeam.id,
                            colorArgb = oldTeam.primaryColorArgb,
                            isPlayer = false
                        )
                        else -> row
                    }
                }
                dao.clearStandings()
                dao.upsertStandings(updatedStandings)
            }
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
    ): WeekendPayout? = db.withTransaction {
        val profile = dao.getProfile() ?: return@withTransaction null
        if (profile.offSeasonOpen || dao.countResultsForRound(profile.season, profile.currentRound) > 0) {
            return@withTransaction null
        }
        val teams = dao.getTeams()
        val standings = dao.getStandings()
        val contracts = dao.getContracts()
        val activeContract = contracts.firstOrNull {
            it.id == "contract_${profile.activeTeamId}" && it.status == "ACTIVE"
        }

        val rawPlayerIdx = raceOrderIds.indexOf("player")
        val playerPos = if (rawPlayerIdx < 0) 4 else (rawPlayerIdx + 1).coerceIn(1, 4)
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
            compareByDescending<DriverStandingEntity> { it.points }
                .thenByDescending { it.wins }
                .thenByDescending { it.podiums }
        )
        val playerChampRank = sortedFinal.indexOfFirst { it.isPlayer } + 1
        val wonTitle = seasonFinished && playerChampRank == 1

        // Update contract satisfaction and remaining seasons
        val updatedActiveContract = activeContract?.let { c ->
            val satDelta = when {
                playerPos <= c.objectiveRank -> 8
                playerPos == c.objectiveRank + 1 -> 1
                else -> -8
            }
            c.copy(
                teamSatisfaction = (c.teamSatisfaction + satDelta).coerceIn(10, 100),
                seasonsRemaining = if (seasonFinished) (c.seasonsRemaining - 1).coerceAtLeast(0) else c.seasonsRemaining
            )
        }
        if (updatedActiveContract != null) {
            dao.upsertContract(updatedActiveContract)
        }

        val newRep = (profile.reputation + payout.reputationDelta).coerceIn(5, 100)
        dao.upsertProfile(
            profile.copy(
                currentRound = if (seasonFinished) CareerLogic.SEASONS_ROUNDS + 1 else profile.currentRound + 1,
                budget = profile.budget + payout.totalMoney,
                rdPoints = profile.rdPoints + payout.rdPoints,
                reputation = newRep,
                totalWins = profile.totalWins + if (playerPos == 1) 1 else 0,
                totalPodiums = profile.totalPodiums + if (playerPos <= 3) 1 else 0,
                totalFastestLaps = profile.totalFastestLaps + if (playerGotFl) 1 else 0,
                championships = profile.championships + if (wonTitle) 1 else 0,
                careerRaces = profile.careerRaces + 1,
                offSeasonOpen = seasonFinished
            )
        )

        if (seasonFinished) {
            // Preserve negotiated multi-season active contracts; refresh expired & rival offers
            val refreshedOffers = updatedTeams.map { team ->
                val isCurrent = team.id == profile.activeTeamId
                if (isCurrent && updatedActiveContract != null && updatedActiveContract.seasonsRemaining >= 1) {
                    updatedActiveContract
                } else {
                    CareerLogic.createContractOfferForTeam(team, newRep, "OFFER")
                }
            }
            dao.upsertContracts(refreshedOffers)
        }
        payout
    }

    suspend fun startNextSeason() = db.withTransaction {
        val profile = dao.getProfile() ?: return@withTransaction
        if (!profile.offSeasonOpen) return@withTransaction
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
