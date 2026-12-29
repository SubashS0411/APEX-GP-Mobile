package com.example.ui.screens

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.PowerManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.game.AppScreen
import com.example.game.FpsLimit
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
import com.example.game.AssistLevel
import com.example.game.GameEngine
import com.example.game.GraphicsQuality
import com.example.game.HandlingPreset
import com.example.game.SteerControlMode
import com.example.game.TimeOfDayPreset
import com.example.game.TyreCompound
import com.example.game.WeatherPreset
import com.example.game.effects.Audio
import com.example.game.effects.Haptics
import com.example.game.input.TiltSteering
import com.example.game.track.CircuitLibrary
import com.example.ui.render.CarTextureAtlas
import com.example.ui.render.DeviceTierDetector
import com.example.ui.render.TrackTextureCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class CareerViewModel(application: Application) : AndroidViewModel(application) {
    private val db = CareerDatabase.getInstance(application)
    private val repo = CareerRepository(db)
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

    private val _photoMode = MutableStateFlow(false)
    val photoMode: StateFlow<Boolean> = _photoMode.asStateFlow()

    private val _replayMode = MutableStateFlow(false)
    val replayMode: StateFlow<Boolean> = _replayMode.asStateFlow()

    private var activeCircuitId: String = CircuitLibrary.byRound(1).id
    private var activeCareerRound: Int = 1
    private var photoReturnScreen: AppScreen = AppScreen.RACING
    private var replayReturnScreen: AppScreen = AppScreen.RESULTS
    private var showroomReturnScreen: AppScreen = AppScreen.INTRO
    @Volatile private var manualQualityOverride: Boolean = false
    private var lastAppliedSettings: com.example.data.AppSettings? = null

    init {
        audio.start()
        engine.onPlayerFinished = { orderIds, playerTotalSec, playerBestLap, fastestHolderId ->
            handleRaceFinished(orderIds, playerTotalSec, playerBestLap, fastestHolderId)
        }
        engine.onThermalStepDown = { lower ->
            flashToast("Thermal governor stepped quality to ${lower.label}")
        }
        // Auto-detect device hardware tier on launch using total RAM + CPU cores + bounded <1s math micro-benchmark
        val am = application.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        val totalRamMb = if (am != null) {
            am.getMemoryInfo(memInfo)
            memInfo.totalMem / (1024L * 1024L)
        } else {
            4096L
        }
        val detected = DeviceTierDetector.detect(totalRamMb)
        engine.perfMonitor.autoDetectedQuality = detected.recommendedQuality
        engine.applyQuality(detected.recommendedQuality)
        refreshBatterySaver()

        // Configure persistent disk cache (native IndexedDB equivalent) for fast warm launches
        val texCacheDir = File(application.cacheDir, "apex_tex_cache")
        CarTextureAtlas.setCacheDir(texCacheDir)
        TrackTextureCache.setCacheDir(texCacheDir)

        // Hydrate saved settings first, then pre-warm textures for the effective tier
        viewModelScope.launch {
            val savedHasQuality = settingsStore.hasSavedQuality()
            if (savedHasQuality && !manualQualityOverride) {
                manualQualityOverride = true
            }
            val initialSettings = settingsStore.settingsFlow.first()
            applySettingsDelta(initialSettings, prev = null)
            lastAppliedSettings = initialSettings

            _loadingProgress.value = 0.12f
            val targetTier = engine.quality
            withContext(Dispatchers.Default) {
                CarTextureAtlas.prewarmAll(targetTier) { p ->
                    _loadingProgress.value = 0.12f + p * 0.56f
                }
                TrackTextureCache.prewarmAll(targetTier)
            }
            engine.prewarmPools()
            _loadingProgress.value = 0.88f
            delay(90)
            _loadingProgress.value = 1.0f
            delay(60)
            _screen.value = AppScreen.INTRO

            settingsStore.settingsFlow.collect { s ->
                applySettingsDelta(s, prev = lastAppliedSettings)
                lastAppliedSettings = s
            }
        }
    }

    private fun applySettingsDelta(s: com.example.data.AppSettings, prev: com.example.data.AppSettings?) {
        if (manualQualityOverride && (prev == null || prev.quality != s.quality)) {
            engine.applyQuality(s.quality)
        }
        if (prev == null || prev.timeOfDay != s.timeOfDay) engine.applyTimeOfDay(s.timeOfDay)
        if (prev == null || prev.weatherPreset != s.weatherPreset) engine.applyWeatherPreset(s.weatherPreset)
        if (prev == null || prev.assistLevel != s.assistLevel) engine.applyAssistLevel(s.assistLevel)
        if (prev == null || prev.autoThrottle != s.autoThrottle) engine.applyAutoThrottle(s.autoThrottle)
        if (prev == null || prev.showPerfOverlay != s.showPerfOverlay) engine.setPerfOverlayVisible(s.showPerfOverlay)
        if (prev == null ||
            prev.customPrimaryArgb != s.customPrimaryArgb ||
            prev.customSecondaryArgb != s.customSecondaryArgb ||
            prev.customHelmetArgb != s.customHelmetArgb
        ) {
            engine.applyCustomLivery(s.customPrimaryArgb, s.customSecondaryArgb, s.customHelmetArgb)
        }
        if (prev == null || prev.fpsLimit != s.fpsLimit) engine.applyFpsLimit(s.fpsLimit)
        if (prev == null || prev.handlingPreset != s.handlingPreset) engine.applyHandlingPreset(s.handlingPreset)
        if (prev == null || prev.steerControlMode != s.steerControlMode) engine.applySteerControlMode(s.steerControlMode)
    }

    fun pauseAudio() {
        audio.pause()
    }

    fun resumeAudio() {
        audio.resume()
    }

    fun refreshBatterySaver() {
        val pm = getApplication<Application>().getSystemService(Context.POWER_SERVICE) as? PowerManager
        engine.applyBatterySaver(pm?.isPowerSaveMode == true)
    }

    fun setFpsLimit(limit: FpsLimit) {
        engine.applyFpsLimit(limit)
        viewModelScope.launch { settingsStore.setFpsLimit(limit) }
    }

    fun cycleFpsLimit() {
        val all = FpsLimit.entries
        setFpsLimit(all[(engine.perfMonitor.fpsLimit.ordinal + 1) % all.size])
    }

    fun selectTab(tab: CareerTab) { _careerTab.value = tab }

    fun openNewCareer() { _screen.value = AppScreen.NEW_CAREER }

    fun openShowroom() {
        engine.cancelBenchmark()
        showroomReturnScreen = if (_screen.value == AppScreen.CAREER_HUB) AppScreen.CAREER_HUB else AppScreen.INTRO
        _photoMode.value = false
        tiltSteering.stop()
        audio.active = false
        engine.paused = true
        _screen.value = AppScreen.GARAGE_SHOWROOM
    }

    fun exitShowroom() {
        engine.cancelBenchmark()
        engine.paused = false
        engine.demoMode = true
        _screen.value = showroomReturnScreen
    }

    fun openCareerHub() {
        engine.cancelBenchmark()
        _photoMode.value = false
        tiltSteering.stop()
        audio.active = false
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
        engine.cancelBenchmark()
        _photoMode.value = false
        tiltSteering.stop()
        audio.active = false
        engine.demoMode = true
        engine.paused = false
        _screen.value = AppScreen.INTRO
    }

    fun createCareer(
        name: String,
        code: String,
        helmetColor: Long,
        teamId: String,
        primaryColor: Long = 0L,
        secondaryColor: Long = 0L
    ) {
        viewModelScope.launch {
            engine.applyCustomLivery(primaryColor, secondaryColor, helmetColor)
            settingsStore.setCustomLivery(primaryColor, secondaryColor, helmetColor)
            repo.startNewCareer(name, code, helmetColor, teamId)
            _careerTab.value = CareerTab.OVERVIEW
            engine.previewCircuit(CircuitLibrary.byRound(1))
            _screen.value = AppScreen.CAREER_HUB
        }
    }

    fun launchCareerRace(round: Int? = null) {
        engine.cancelBenchmark()
        val p = profile.value ?: return
        val tList = teams.value
        if (tList.isEmpty()) return
        val targetRound = (round ?: p.currentRound).coerceIn(1, CareerLogic.SEASONS_ROUNDS)
        activeCareerRound = targetRound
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
        engine.cancelBenchmark()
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
        engine.cancelBenchmark()
        _photoMode.value = false
        engine.replay.stopPlayback()
        _replayMode.value = false
        if (engine.isCareerRace) launchCareerRace(activeCareerRound)
        else launchQuickRace(activeCircuitId)
    }

    fun pauseRace() {
        if (_screen.value == AppScreen.RACING) {
            _photoMode.value = false
            engine.paused = true
            audio.active = false
            tiltSteering.stop()
            _screen.value = AppScreen.PAUSED
        }
    }

    fun resumeRace() {
        if (_screen.value == AppScreen.PAUSED) {
            _photoMode.value = false
            engine.paused = false
            if (engine.tiltEnabled && tiltSteering.isSupported) tiltSteering.start()
            _screen.value = AppScreen.RACING
        }
    }

    fun enterPhotoMode() {
        if (_screen.value == AppScreen.RACING || _screen.value == AppScreen.PAUSED) {
            photoReturnScreen = _screen.value
            engine.paused = true
            audio.active = false
            tiltSteering.stop()
            _photoMode.value = true
        }
    }

    fun exitPhotoMode() {
        if (!_photoMode.value) return
        _photoMode.value = false
        if (photoReturnScreen == AppScreen.RACING) {
            engine.paused = false
            if (engine.tiltEnabled && tiltSteering.isSupported) tiltSteering.start()
        }
        _screen.value = photoReturnScreen
    }

    fun enterReplay() {
        if (engine.replay.startPlayback()) {
            replayReturnScreen = _screen.value
            _photoMode.value = false
            engine.paused = false
            tiltSteering.stop()
            _replayMode.value = true
        }
    }

    fun exitReplay() {
        if (!_replayMode.value) return
        engine.replay.stopPlayback()
        _replayMode.value = false
        _screen.value = replayReturnScreen
    }

    fun toggleReplayPause() {
        engine.replay.playbackPaused = !engine.replay.playbackPaused
    }

    fun cycleReplaySpeed() {
        engine.replay.cycleSpeed()
    }

    fun cycleReplayCamStyle() {
        engine.replay.cycleCamStyle()
    }

    fun seekReplay(progress: Float) {
        engine.replay.seek(progress)
    }

    fun toggleTilt() {
        if (!tiltSteering.isSupported) return
        engine.tiltEnabled = !engine.tiltEnabled
        if (engine.tiltEnabled && _screen.value == AppScreen.RACING && !_photoMode.value) tiltSteering.start() else tiltSteering.stop()
    }

    fun setQuality(quality: GraphicsQuality) {
        manualQualityOverride = true
        engine.applyQuality(quality)
        viewModelScope.launch { settingsStore.setQuality(quality) }
    }

    fun cycleQuality() {
        val all = GraphicsQuality.entries
        setQuality(all[(engine.quality.ordinal + 1) % all.size])
    }

    fun setTimeOfDay(preset: TimeOfDayPreset) {
        engine.applyTimeOfDay(preset)
        viewModelScope.launch { settingsStore.setTimeOfDay(preset) }
    }

    fun cycleTimeOfDay() {
        val all = TimeOfDayPreset.entries
        setTimeOfDay(all[(engine.timeOfDayPreset.ordinal + 1) % all.size])
    }

    fun setWeatherPreset(preset: WeatherPreset) {
        engine.applyWeatherPreset(preset)
        viewModelScope.launch { settingsStore.setWeatherPreset(preset) }
    }

    fun setAssistLevel(level: AssistLevel) {
        engine.applyAssistLevel(level)
        viewModelScope.launch { settingsStore.setAssistLevel(level) }
    }

    fun setHandlingPreset(preset: HandlingPreset) {
        engine.applyHandlingPreset(preset)
        viewModelScope.launch { settingsStore.setHandlingPreset(preset) }
    }

    fun cycleHandlingPreset() {
        val all = HandlingPreset.entries
        setHandlingPreset(all[(engine.handlingPreset.ordinal + 1) % all.size])
    }

    fun setSteerControlMode(mode: SteerControlMode) {
        engine.applySteerControlMode(mode)
        viewModelScope.launch { settingsStore.setSteerControlMode(mode) }
    }

    fun cycleSteerControlMode() {
        val all = SteerControlMode.entries
        setSteerControlMode(all[(engine.steerControlMode.ordinal + 1) % all.size])
    }

    fun toggleAutoThrottle() {
        val next = !engine.autoThrottle
        engine.applyAutoThrottle(next)
        viewModelScope.launch { settingsStore.setAutoThrottle(next) }
    }

    fun selectPitCompound(compound: TyreCompound) {
        engine.selectPitCompound(compound)
    }

    fun togglePerfOverlay() {
        val next = !engine.showPerfOverlay
        engine.setPerfOverlayVisible(next)
        viewModelScope.launch { settingsStore.setShowPerfOverlay(next) }
    }

    fun dismissLowerQualitySuggestion() {
        engine.perfMonitor.dismissSuggestion(engine.quality)
    }

    fun startThreeMinBenchmark() {
        _photoMode.value = false
        _replayMode.value = false
        engine.startBenchmark {
            _screen.value = AppScreen.PAUSED
        }
        _screen.value = AppScreen.RACING
    }

    fun cancelBenchmark() {
        engine.cancelBenchmark()
    }

    fun clearBenchSummary() {
        engine.clearBenchSummary()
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
