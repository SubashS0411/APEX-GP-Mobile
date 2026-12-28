package com.example.ui.screens

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.game.AppScreen
import com.example.game.CareerTab
import com.example.career.CareerLogic
import com.example.career.NegotiationOutcome
import com.example.career.UpgradeDepartment
import com.example.career.WeekendPayout
import com.example.data.CareerDatabase
import com.example.data.CareerProfile
import com.example.data.CareerRepository
import com.example.data.ContractEntity
import com.example.data.DriverStandingEntity
import com.example.data.RaceResultEntity
import com.example.data.SettingsStore
import com.example.data.TeamEntity
import com.example.game.GameEngine
import com.example.game.GraphicsQuality
import com.example.game.TimeOfDayPreset
import com.example.game.effects.Audio
import com.example.game.effects.Haptics
import com.example.game.input.TiltSteering
import com.example.game.track.CircuitLibrary
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class CareerViewModel(application: Application) : AndroidViewModel(application) {
    private val db = CareerDatabase.getInstance(application)
    private val repo = CareerRepository(db.careerDao())
    private val settingsStore = SettingsStore(application)
    private val audio = Audio()
    private val haptics = Haptics(application)
    val tiltSteering = TiltSteering(application)

    val engine = GameEngine(
        audio = audio,
        onGearShift = { haptics.shift() },
        onImpactHaptic = { haptics.impact(it) }
    )

    val profile: StateFlow<CareerProfile?> = repo.profileFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val teams: StateFlow<List<TeamEntity>> = repo.teamsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val contracts: StateFlow<List<ContractEntity>> = repo.contractsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val standings: StateFlow<List<DriverStandingEntity>> = repo.standingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val results: StateFlow<List<RaceResultEntity>> = repo.resultsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _screen = MutableStateFlow(AppScreen.LOADING)
    val screen: StateFlow<AppScreen> = _screen.asStateFlow()

    private val _loadingProgress = MutableStateFlow(0f)
    val loadingProgress: StateFlow<Float> = _loadingProgress.asStateFlow()

    private val _careerTab = MutableStateFlow(CareerTab.OVERVIEW)
    val careerTab: StateFlow<CareerTab> = _careerTab.asStateFlow()

    private val _lastPayout = MutableStateFlow<WeekendPayout?>(null)
    val lastPayout: StateFlow<WeekendPayout?> = _lastPayout.asStateFlow()

    private val _negotiationMessage = MutableStateFlow<String?>(null)
    val negotiationMessage: StateFlow<String?> = _negotiationMessage.asStateFlow()

    private val _statusToast = MutableStateFlow<String?>(null)
    val statusToast: StateFlow<String?> = _statusToast.asStateFlow()

    private var activeCircuitId: String = CircuitLibrary.byRound(1).id

    init {
        audio.start()
        engine.onPlayerFinished = { orderIds, playerTotalSec, playerBestLap, fastestHolderId ->
            handleRaceFinished(orderIds, playerTotalSec, playerBestLap, fastestHolderId)
        }
        // Hydrate saved GraphicsQuality, TimeOfDayPreset & Perf overlay from DataStore
        viewModelScope.launch {
            settingsStore.settingsFlow.collect { s ->
                engine.applyQuality(s.quality)
                engine.applyTimeOfDay(s.timeOfDay)
                engine.setPerfOverlayVisible(s.showPerfOverlay)
            }
        }
        // Progressive loading screen for procedural assets
        viewModelScope.launch {
            for (i in 1..10) {
                _loadingProgress.value = i / 10f
                delay(70)
            }
            _screen.value = AppScreen.INTRO
        }
    }

    fun selectTab(tab: CareerTab) { _careerTab.value = tab }

    fun openNewCareer() { _screen.value = AppScreen.NEW_CAREER }

    fun openCareerHub() {
        tiltSteering.stop()
        engine.demoMode = true
        engine.paused = false
        val p = profile.value
        if (p != null) {
            val round = p.currentRound.coerceIn(1, CareerLogic.SEASONS_ROUNDS)
            engine.previewCircuit(CircuitLibrary.byRound(round))
            _screen.value = AppScreen.CAREER_HUB
        } else {
            _screen.value = AppScreen.NEW_CAREER
        }
    }

    fun returnToIntro() {
        tiltSteering.stop()
        engine.demoMode = true
        engine.paused = false
        _screen.value = AppScreen.INTRO
    }

    fun createCareer(name: String, code: String, helmetColor: Long, teamId: String) {
        viewModelScope.launch {
            repo.startNewCareer(name, code, helmetColor, teamId)
            _careerTab.value = CareerTab.OVERVIEW
            engine.previewCircuit(CircuitLibrary.byRound(1))
            _screen.value = AppScreen.CAREER_HUB
        }
    }

    fun launchCareerRace(round: Int? = null) {
        val p = profile.value ?: return
        val tList = teams.value
        if (tList.isEmpty()) return
        val targetRound = (round ?: p.currentRound).coerceIn(1, CareerLogic.SEASONS_ROUNDS)
        val circuit = CircuitLibrary.byRound(targetRound)
        activeCircuitId = circuit.id
        _lastPayout.value = null
        engine.loadCircuitAndGrid(
            circuit = circuit,
            teams = tList,
            playerTeamId = p.activeTeamId,
            playerName = p.driverName,
            playerCode = p.driverCode,
            isDemo = false,
            careerRace = true
        )
        if (engine.tiltEnabled && tiltSteering.isSupported) tiltSteering.start()
        _screen.value = AppScreen.RACING
    }

    fun launchQuickRace(circuitId: String = CircuitLibrary.byRound(1).id) {
        val circuit = CircuitLibrary.byId(circuitId)
        activeCircuitId = circuit.id
        _lastPayout.value = null
        engine.loadCircuitAndGrid(
            circuit = circuit,
            teams = CareerLogic.initialTeams(),
            playerTeamId = "velo",
            playerName = "A. Mercer",
            playerCode = "MER",
            isDemo = false,
            careerRace = false
        )
        if (engine.tiltEnabled && tiltSteering.isSupported) tiltSteering.start()
        _screen.value = AppScreen.RACING
    }

    fun restartCurrentRace() {
        if (engine.isCareerRace) launchCareerRace(profile.value?.currentRound)
        else launchQuickRace(activeCircuitId)
    }

    fun pauseRace() {
        if (_screen.value == AppScreen.RACING) {
            engine.paused = true
            tiltSteering.stop()
            _screen.value = AppScreen.PAUSED
        }
    }

    fun resumeRace() {
        if (_screen.value == AppScreen.PAUSED) {
            engine.paused = false
            if (engine.tiltEnabled && tiltSteering.isSupported) tiltSteering.start()
            _screen.value = AppScreen.RACING
        }
    }

    fun toggleTilt() {
        if (!tiltSteering.isSupported) return
        engine.tiltEnabled = !engine.tiltEnabled
        if (engine.tiltEnabled && _screen.value == AppScreen.RACING) tiltSteering.start() else tiltSteering.stop()
    }

    fun setQuality(quality: GraphicsQuality) {
        engine.applyQuality(quality)
        viewModelScope.launch { settingsStore.setQuality(quality) }
    }

    fun setTimeOfDay(preset: TimeOfDayPreset) {
        engine.applyTimeOfDay(preset)
        viewModelScope.launch { settingsStore.setTimeOfDay(preset) }
    }

    fun togglePerfOverlay() {
        val next = !engine.showPerfOverlay
        engine.setPerfOverlayVisible(next)
        viewModelScope.launch { settingsStore.setShowPerfOverlay(next) }
    }

    fun dismissLowerQualitySuggestion() {
        engine.perfMonitor.dismissSuggestion(engine.quality)
    }

    fun purchaseUpgrade(dept: UpgradeDepartment) {
        viewModelScope.launch {
            val ok = repo.purchaseUpgrade(dept)
            flashToast(if (ok) "${dept.label} upgraded! Physics boosted." else "Not enough Budget or R&D points.")
        }
    }

    fun negotiateContract(contractId: String, salary: Int, winBonus: Int, seasons: Int) {
        viewModelScope.launch {
            val outcome = repo.negotiateOffer(contractId, salary, winBonus, seasons)
            _negotiationMessage.value = when (outcome) {
                is NegotiationOutcome.Accepted -> outcome.message
                is NegotiationOutcome.CounterOffer -> outcome.message
                is NegotiationOutcome.Rejected -> outcome.message
                null -> null
            }
        }
    }

    fun acceptContractDirectly(contractId: String) {
        viewModelScope.launch {
            val ok = repo.acceptOfferDirectly(contractId)
            _negotiationMessage.value = if (ok) "Contract signed! Signing bonus credited." else "Offer no longer available."
        }
    }

    fun clearNegotiationMessage() { _negotiationMessage.value = null }

    fun startNextSeason() {
        viewModelScope.launch {
            repo.startNextSeason()
            engine.previewCircuit(CircuitLibrary.byRound(1))
            _careerTab.value = CareerTab.OVERVIEW
            flashToast("New season started — rivals developed their cars!")
        }
    }

    fun clearStatusToast() { _statusToast.value = null }

    private fun handleRaceFinished(orderIds: List<String>, playerTotalSec: Float, playerBestLap: Float, fastestHolderId: String) {
        tiltSteering.stop()
        if (engine.isCareerRace) {
            val circuit = CircuitLibrary.byId(activeCircuitId)
            viewModelScope.launch {
                val payout = repo.recordRaceWeekend(
                    circuitId = circuit.id,
                    circuitName = circuit.name,
                    raceOrderIds = orderIds,
                    playerTotalTimeSec = playerTotalSec,
                    playerBestLapSec = playerBestLap,
                    fastestLapHolderId = fastestHolderId
                )
                _lastPayout.value = payout
            }
        }
        _screen.value = AppScreen.RESULTS
    }

    private fun flashToast(msg: String) {
        _statusToast.value = msg
        viewModelScope.launch {
            delay(2800)
            if (_statusToast.value == msg) _statusToast.value = null
        }
    }

    override fun onCleared() {
        tiltSteering.stop()
        audio.release()
        super.onCleared()
    }
}
