package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.career.CareerLogic
import com.example.career.NegotiationOutcome
import com.example.career.UpgradeDepartment
import com.example.data.CareerDatabase
import com.example.data.CareerRepository
import com.example.data.SettingsStore
import com.example.game.AssistLevel
import com.example.game.FpsLimit
import com.example.game.GraphicsQuality
import com.example.game.HandlingPreset
import com.example.game.SteerControlMode
import com.example.game.TimeOfDayPreset
import com.example.game.WeatherPreset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PersistenceRepositoryTest {

    private lateinit var context: Context
    private lateinit var db: CareerDatabase
    private lateinit var repo: CareerRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, CareerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = CareerRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun startNewCareerAndUpgradeWorkAtomically() = runTest {
        repo.startNewCareer("L. Driver", "DRV", 0xFF00E5FFL, "nord")
        val profile = db.careerDao().getProfile()
        assertNotNull(profile)
        assertEquals("nord", profile!!.activeTeamId)
        assertEquals(4, db.careerDao().getTeams().size)
        assertEquals(4, db.careerDao().getContracts().size)
        assertEquals(1, db.careerDao().getContracts().count { it.status == "ACTIVE" })
        assertEquals(4, db.careerDao().getStandings().size)

        // Upgrade POWER (cost: 120K + 45 R&D; starter budget 160K + 50 R&D)
        assertTrue(repo.purchaseUpgrade(UpgradeDepartment.POWER))
        val after = db.careerDao().getProfile()!!
        assertEquals(40_000, after.budget)
        assertEquals(5, after.rdPoints)
        assertEquals(2, db.careerDao().getTeams().first { it.id == "nord" }.powerLevel)

        // Second upgrade must fail cleanly with no budget deduction
        assertFalse(repo.purchaseUpgrade(UpgradeDepartment.AERO))
        val afterFail = db.careerDao().getProfile()!!
        assertEquals(40_000, afterFail.budget)
        assertEquals(5, afterFail.rdPoints)
    }

    @Test
    fun activeContractCannotBeResignedForInfiniteBonus() = runTest {
        repo.startNewCareer("A. Mercer", "MER", 0xFF00E5FFL, "nord")
        val activeBefore = db.careerDao().getContracts().first { it.status == "ACTIVE" }
        val budgetBefore = db.careerDao().getProfile()!!.budget

        assertFalse(repo.acceptOfferDirectly(activeBefore.id))
        assertNull(
            repo.negotiateOffer(
                contractId = activeBefore.id,
                requestedSalary = activeBefore.baseSalaryPerRace,
                requestedWinBonus = activeBefore.winBonus,
                requestedSeasons = 1
            )
        )
        assertEquals(budgetBefore, db.careerDao().getProfile()!!.budget)

        // Accept rival offer once -> succeeds; repeating it must fail and not double-credit bonus
        val rival = db.careerDao().getContracts().first { it.teamId == "solaris" }
        assertTrue(repo.acceptOfferDirectly(rival.id))
        val budgetAfterFirst = db.careerDao().getProfile()!!.budget
        assertTrue(budgetAfterFirst > budgetBefore)
        assertFalse(repo.acceptOfferDirectly(rival.id))
        assertEquals(budgetAfterFirst, db.careerDao().getProfile()!!.budget)
    }

    @Test
    fun midSeasonSwitchSwapsSeatAndPreservesPlayerPoints() = runTest {
        repo.startNewCareer("A. Mercer", "MER", 0xFF00E5FFL, "nord")
        val payout = repo.recordRaceWeekend(
            circuitId = "riviera",
            circuitName = "Riviera Coast",
            raceOrderIds = listOf("player", "velo", "aero", "solaris"),
            playerTotalTimeSec = 180f,
            playerBestLapSec = 58f,
            fastestLapHolderId = "player"
        )
        assertNotNull(payout)
        val ptsBefore = db.careerDao().getStandings().first { it.isPlayer }.points
        assertEquals(26, ptsBefore)

        assertTrue(repo.acceptOfferDirectly("contract_solaris"))
        val standingsAfter = db.careerDao().getStandings()
        val playerRow = standingsAfter.first { it.isPlayer }
        assertEquals("solaris", playerRow.teamId)
        assertEquals(26, playerRow.points)
        assertTrue("Old team AI should replace new team AI seat", standingsAfter.any { it.id == "nord" })
        assertFalse(standingsAfter.any { it.id == "solaris" })
    }

    @Test
    fun seasonRolloverPreservesMultiSeasonContractAndOffSeasonStandingsAndBlocksDuplicates() = runTest {
        repo.startNewCareer("A. Mercer", "MER", 0xFF00E5FFL, "nord")
        // Give player enough rep via winning 5 races; sign 2-season deal before Round 6
        val order = listOf("player", "velo", "aero", "solaris")
        repeat(5) { r ->
            assertNotNull(
                repo.recordRaceWeekend("c$r", "Circuit $r", order, 180f, 59f, "player")
            )
        }
        val rival = db.careerDao().getContracts().first { it.teamId == "solaris" }
        val customSalary = rival.baseSalaryPerRace - 10_000
        val customBonus = rival.winBonus - 5_000
        val outcome = repo.negotiateOffer(rival.id, customSalary, customBonus, requestedSeasons = 2)
        assertTrue("Expected Accepted 2-season deal, got $outcome", outcome is NegotiationOutcome.Accepted)

        // Complete Round 6 -> opens off-season, decrements 2 -> 1 and keeps negotiated salary/bonus
        val r6 = repo.recordRaceWeekend("tempio", "Tempio", order, 175f, 56f, "player")
        assertNotNull(r6)
        val pOff = db.careerDao().getProfile()!!
        assertTrue(pOff.offSeasonOpen)
        assertEquals(1, pOff.championships)
        val kept = db.careerDao().getContracts().first { it.teamId == "solaris" }
        assertEquals("ACTIVE", kept.status)
        assertEquals(1, kept.seasonsRemaining)
        assertEquals(customSalary, kept.baseSalaryPerRace)
        assertEquals(customBonus, kept.winBonus)

        // Duplicate / off-season record must return null
        assertNull(repo.recordRaceWeekend("tempio", "Tempio", order, 175f, 56f, "player"))

        // Off-season team switch must NOT wipe finished-season standings
        val ptsBeforeSwitch = db.careerDao().getStandings().first { it.isPlayer }.points
        assertTrue(repo.acceptOfferDirectly("contract_velo"))
        assertEquals(ptsBeforeSwitch, db.careerDao().getStandings().first { it.isPlayer }.points)

        // Advance to Season 2 once; second call before off-season must be no-op
        repo.startNextSeason()
        val s2 = db.careerDao().getProfile()!!
        assertEquals(2, s2.season)
        assertEquals(1, s2.currentRound)
        assertFalse(s2.offSeasonOpen)
        repo.startNextSeason()
        assertEquals(2, db.careerDao().getProfile()!!.season)
    }

    @Test
    fun championshipTieBreaksByPodiumsExactTie() = runTest {
        repo.startNewCareer("A. Mercer", "MER", 0xFF00E5FFL, "nord")
        val dao = db.careerDao()
        val seeded = dao.getStandings().map { row ->
            when {
                row.isPlayer -> row.copy(points = 97, wins = 2, podiums = 2)
                row.id == "velo" -> row.copy(points = 100, wins = 2, podiums = 4)
                else -> row
            }
        }
        dao.upsertStandings(seeded)
        dao.upsertProfile(dao.getProfile()!!.copy(currentRound = CareerLogic.SEASONS_ROUNDS))
        // After race: player 97+15=112 (2W, 3P), velo 100+12=112 (2W, 4P) -> velo wins on podiums!
        repo.recordRaceWeekend(
            circuitId = "tempio",
            circuitName = "Tempio",
            raceOrderIds = listOf("aero", "solaris", "player", "velo"),
            playerTotalTimeSec = 180f,
            playerBestLapSec = 58f,
            fastestLapHolderId = "aero"
        )
        assertEquals(0, dao.getProfile()!!.championships)
    }

    @Test
    fun settingsStorePersistsAllPreferences() = runTest {
        val store = SettingsStore(context)
        store.setQuality(GraphicsQuality.MEDIUM)
        store.setTimeOfDay(TimeOfDayPreset.NIGHT)
        store.setWeatherPreset(WeatherPreset.WET)
        store.setAssistLevel(AssistLevel.PRO)
        store.setAutoThrottle(true)
        store.setShowPerfOverlay(true)
        store.setCustomLivery(0xFF112233L, 0xFF445566L, 0xFF778899L)
        store.setFpsLimit(FpsLimit.CAP_30)
        store.setHandlingPreset(HandlingPreset.SIM)
        store.setSteerControlMode(SteerControlMode.ANALOG_TOUCH)

        assertTrue(store.hasSavedQuality())
        val saved = store.settingsFlow.first()
        assertEquals(GraphicsQuality.MEDIUM, saved.quality)
        assertEquals(TimeOfDayPreset.NIGHT, saved.timeOfDay)
        assertEquals(WeatherPreset.WET, saved.weatherPreset)
        assertEquals(AssistLevel.PRO, saved.assistLevel)
        assertTrue(saved.autoThrottle)
        assertTrue(saved.showPerfOverlay)
        assertEquals(0xFF112233L, saved.customPrimaryArgb)
        assertEquals(0xFF445566L, saved.customSecondaryArgb)
        assertEquals(0xFF778899L, saved.customHelmetArgb)
        assertEquals(FpsLimit.CAP_30, saved.fpsLimit)
        assertEquals(HandlingPreset.SIM, saved.handlingPreset)
        assertEquals(SteerControlMode.ANALOG_TOUCH, saved.steerControlMode)
    }
}
