package com.example.game

import com.example.career.CareerLogic
import com.example.data.TeamEntity
import com.example.game.ai.AIDriver
import com.example.game.effects.Audio
import com.example.game.effects.ParticleKind
import com.example.game.effects.Particles
import com.example.game.track.CheckpointSystem
import com.example.game.track.CircuitLibrary
import com.example.game.track.TrackGenerator
import com.example.game.vehicle.Vehicle
import com.example.game.vehicle.VehiclePhysics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin

/**
 * Owns the 120 Hz fixed-timestep simulation loop, 6-circuit TrackGenerator,
 * 4-car grid (player + 3 AI opponents), frame-rate-independent camera smoothing,
 * pooled particles/skid marks, PerfMonitor, and 10 Hz HudSnapshot push to Jetpack Compose.
 */
class GameEngine(
    val audio: Audio,
    private val onGearShift: () -> Unit,
    private val onImpactHaptic: (Float) -> Unit
) {
    var track = TrackGenerator(CircuitLibrary.byRound(1))
        private set
    private var aiDriver = AIDriver(track)
    private val checkpoints = CheckpointSystem()
    val particles = Particles()
    val perfMonitor = PerfMonitor()
    val weather = WeatherSystem()
    val replay = ReplayRecorder()
    private val replayCamBuf = FloatArray(4)
    private var replayTimeSec = 0f

    val cars = ArrayList<Vehicle>(4)
    lateinit var playerCar: Vehicle
        private set

    var phase = RacePhase.COUNTDOWN
        private set
    var countdownLights = 0
        private set
    var raceTimeSec = 0f
        private set
    private var phaseTimer = 0f
    private var raceSeed = 0

    var demoMode = true          // Cinematic fly-through behind title & Career Hub
    var paused = false
    var isCareerRace = true
    var cameraMode = CameraMode.CHASE
    var quality = GraphicsQuality.HIGH
        private set
    var timeOfDayPreset = TimeOfDayPreset.AUTO
    var weatherPreset = WeatherPreset.DYNAMIC
    var assistLevel = AssistLevel.EASY
    var handlingPreset = HandlingPreset.BALANCED
    var steerControlMode = SteerControlMode.BUTTONS
    var autoThrottle = false
    var showPerfOverlay = false
    var tiltEnabled = false

    // Interpolated camera state + explicit spline hint to avoid full-track fallback scans
    var camX = 0f; var camY = 6f; var camZ = -18f
    var camHeading = 0f; var camShake = 0f; var alpha = 1f
    var impactFlash = 0f
        private set
    var cinematicFovPunch = 0f
        private set
    private var camDistSmoothed = 8.8f
    private var camHeightSmoothed = 2.55f
    private var finishSlowMoTimer = 0f
    var camTrackIndex = 0
        private set
    private var flyT = 0f
    private var orbitAngle = 0f

    // Optional custom player livery overrides (0L = use team default)
    var customPrimaryArgb: Long = 0L
        private set
    var customSecondaryArgb: Long = 0L
        private set
    var customHelmetArgb: Long = 0L
        private set

    // Player inputs
    var touchSteer = 0f; var tiltSteer = 0f
    var touchSteerAnalog = false
    var touchThrottle = 0f; var touchBrake = 0f
    var touchHandbrake = false; var touchBoost = false

    private var accumulator = 0f
    private var aiAccum = 0f
    private var hudAccum = 0f
    private var particleAccum = 0f
    private var lastGear = 1

    // Zero-allocation scratch buffer for sorting the 4-car grid
    private val sortedOrder = ArrayList<Vehicle>(4)
    private val cachedLapTimes = HashMap<String, List<Float>>(4)

    // In-app 3-minute auto-pilot benchmark state (triggered from Pause menu)
    var benchActive: Boolean = false
        private set
    var benchElapsedSec: Float = 0f
        private set
    private var benchFrames = 0
    private var benchSumMs = 0.0
    private var benchWorstMs = 0f
    private var benchOver33 = 0
    private var benchOver50 = 0
    private var benchDrawSum = 0L
    private var benchTriSum = 0L
    private var benchPeakHeapMb = 0
    private val benchFrameSamples = FloatArray(12_000)
    private var benchSampleCount = 0
    private val _benchSummary = MutableStateFlow<BenchSummary?>(null)
    val benchSummary: StateFlow<BenchSummary?> = _benchSummary.asStateFlow()
    private var onBenchComplete: (() -> Unit)? = null

    private var fastestLapHolderId = ""
    private var fastestLapSec = 0f
    private var centerBanner: String? = null
    private var centerBannerPurple = false
    private var bannerTimer = 0f

    private var lastPrevX = 0f; private var lastPrevZ = 0f
    private var hasPrevSkid = false

    private val _hudState = MutableStateFlow(HudSnapshot())
    val hudState: StateFlow<HudSnapshot> = _hudState.asStateFlow()
    private val _fastHudState = MutableStateFlow(FastHudState())
    val fastHudState: StateFlow<FastHudState> = _fastHudState.asStateFlow()
    private var lastSlowHudHash = 0
    private var hasEmittedSlowHud = false

    var onPlayerFinished: ((orderIds: List<String>, playerTotalSec: Float, playerBestLap: Float, fastestLapHolderId: String) -> Unit)? = null

    init {
        particles.applyBudget(quality.maxParticles, quality.maxSkids)
        val defaultTeams = CareerLogic.initialTeams()
        loadCircuitAndGrid(
            circuit = CircuitLibrary.byRound(1),
            teams = defaultTeams,
            playerTeamId = "velo",
            playerName = "A. Mercer",
            playerCode = "MER",
            isDemo = true,
            careerRace = false
        )
    }

    var onThermalStepDown: ((GraphicsQuality) -> Unit)? = null

    fun applyQuality(newQuality: GraphicsQuality) {
        quality = newQuality
        particles.applyBudget(newQuality.maxParticles, newQuality.maxSkids)
        perfMonitor.onQualityChanged(newQuality)
        pushHud()
    }

    fun applyFpsLimit(limit: FpsLimit) {
        perfMonitor.fpsLimit = limit
        pushHud()
    }

    fun applyBatterySaver(active: Boolean) {
        if (perfMonitor.batterySaverActive != active) {
            perfMonitor.batterySaverActive = active
            pushHud()
        }
    }

    fun applyTimeOfDay(preset: TimeOfDayPreset) {
        timeOfDayPreset = preset
        pushHud()
    }

    fun applyWeatherPreset(preset: WeatherPreset) {
        weatherPreset = preset
        if (demoMode || phase == RacePhase.COUNTDOWN) {
            weather.reset(preset, track.definition.round, raceSeed)
            val startComp = if (preset == WeatherPreset.WET) TyreCompound.INTERMEDIATE else TyreCompound.SLICK
            for (c in cars) {
                c.tyreCompound = startComp
                c.pitTargetCompound = startComp
            }
        }
        pushHud()
    }

    fun applyAssistLevel(level: AssistLevel) {
        assistLevel = level
        pushHud()
    }

    fun applyHandlingPreset(preset: HandlingPreset) {
        handlingPreset = preset
        pushHud()
    }

    fun applySteerControlMode(mode: SteerControlMode) {
        steerControlMode = mode
        if (mode == SteerControlMode.BUTTONS) touchSteerAnalog = false
        pushHud()
    }

    fun applyAutoThrottle(enabled: Boolean) {
        autoThrottle = enabled
        pushHud()
    }

    fun selectPitCompound(compound: TyreCompound) {
        if (::playerCar.isInitialized) {
            playerCar.pitTargetCompound = compound
            playerCar.pitCompoundManuallySelected = true
            pushHud()
        }
    }

    fun setPerfOverlayVisible(visible: Boolean) {
        showPerfOverlay = visible
        pushHud()
    }

    fun applyCustomLivery(primaryArgb: Long, secondaryArgb: Long, helmetArgb: Long) {
        customPrimaryArgb = primaryArgb
        customSecondaryArgb = secondaryArgb
        customHelmetArgb = helmetArgb
        if (::playerCar.isInitialized) {
            if (primaryArgb != 0L) playerCar.colorArgb = primaryArgb
            if (secondaryArgb != 0L) playerCar.accentArgb = secondaryArgb
            if (helmetArgb != 0L) playerCar.helmetColorArgb = helmetArgb
            pushHud()
        }
    }

    fun loadCircuitAndGrid(
        circuit: CircuitDefinition,
        teams: List<TeamEntity>,
        playerTeamId: String,
        playerName: String,
        playerCode: String,
        isDemo: Boolean,
        careerRace: Boolean
    ) {
        benchActive = false
        onBenchComplete = null
        val effectiveTeams = if (teams.isEmpty()) CareerLogic.initialTeams() else teams
        track = TrackGenerator(circuit)
        aiDriver = AIDriver(track)
        particles.clear()
        particles.applyBudget(quality.maxParticles, quality.maxSkids)
        perfMonitor.reset()
        raceSeed++
        weather.reset(weatherPreset, circuit.round, raceSeed)

        // Clear any lingering input flags on restart
        touchSteer = 0f; tiltSteer = 0f; touchSteerAnalog = false
        touchThrottle = 0f; touchBrake = 0f
        touchHandbrake = false; touchBoost = false

        demoMode = isDemo
        isCareerRace = careerRace
        paused = false
        phase = RacePhase.COUNTDOWN
        countdownLights = 0
        raceTimeSec = 0f
        phaseTimer = 0f
        accumulator = 0f
        aiAccum = GameConfig.AI_UPDATE_DT // Evaluate AI immediately on first tick
        hudAccum = 0f
        particleAccum = 0f
        cachedLapTimes.clear()
        camShake = 0f
        impactFlash = 0f
        cinematicFovPunch = 0f
        finishSlowMoTimer = 0f
        camDistSmoothed = 8.8f
        camHeightSmoothed = 2.55f
        replay.clear()
        replayTimeSec = 0f
        orbitAngle = 0f
        flyT = 0f
        fastestLapHolderId = ""
        fastestLapSec = 0f
        centerBanner = null
        centerBannerPurple = false
        bannerTimer = 0f
        hasPrevSkid = false
        lastPrevX = 0f
        lastPrevZ = 0f
        lastGear = 1
        val startingCompound = if (weatherPreset == WeatherPreset.WET) TyreCompound.INTERMEDIATE else TyreCompound.SLICK

        val sortedTeams = effectiveTeams.sortedByDescending { it.tier }
        val playerTeam = sortedTeams.firstOrNull { it.id == playerTeamId } ?: sortedTeams.last()
        val rivalTeams = sortedTeams.filter { it.id != playerTeam.id }.take(3)

        cars.clear()
        // Staggered 4-car starting grid; player starts P4 to charge through the pack!
        val gridSpecs = listOf(
            GridSlot(rivalTeams.getOrNull(0), isPlayer = false, slot = 1),
            GridSlot(rivalTeams.getOrNull(1), isPlayer = false, slot = 2),
            GridSlot(rivalTeams.getOrNull(2), isPlayer = false, slot = 3),
            GridSlot(playerTeam, isPlayer = true, slot = 4)
        )

        for (gs in gridSpecs) {
            val team = gs.team ?: playerTeam
            val car = if (gs.isPlayer) {
                val pColor = if (customPrimaryArgb != 0L) customPrimaryArgb else team.primaryColorArgb
                val aColor = if (customSecondaryArgb != 0L) customSecondaryArgb else team.accentColorArgb
                Vehicle(
                    id = "player",
                    code = playerCode,
                    name = playerName,
                    teamId = team.id,
                    number = team.carNumber,
                    colorArgb = pColor,
                    accentArgb = aColor,
                    isPlayer = true,
                    baseAiPace = 1f,
                    upgrades = CareerLogic.modifiersForTeam(team),
                    helmetColorArgb = customHelmetArgb
                ).also { playerCar = it }
            } else {
                Vehicle(
                    id = team.id,
                    code = team.aiDriverCode,
                    name = team.aiDriverName,
                    teamId = team.id,
                    number = team.carNumber,
                    colorArgb = team.primaryColorArgb,
                    accentArgb = team.accentColorArgb,
                    isPlayer = false,
                    baseAiPace = team.baseAiPace,
                    upgrades = CareerLogic.modifiersForTeam(team),
                    aiLaneSeed = gs.slot * 1.13f
                )
            }

            val row = (gs.slot - 1) / 2
            val rightCol = (gs.slot - 1) % 2 == 1
            val behind = 12f + row * 9.5f + if (rightCol) 4.0f else 0f
            val s = (track.totalLength - behind + track.totalLength) % track.totalLength
            val sp = track.sampleAtS(s)
            val lat = if (rightCol) 3.0f else -3.0f
            car.x = sp.x + sp.nx * lat
            car.y = sp.y
            car.z = sp.z + sp.nz * lat
            car.heading = sp.heading
            car.vx = 0f; car.vz = 0f
            car.forwardSpeed = 0f; car.lateralSpeed = 0f; car.speed = 0f
            car.angularVel = 0f; car.steerAngle = 0f
            car.throttleSmoothed = 0f
            car.bodyPitch = 0f; car.bodyRoll = 0f; car.surfaceShake = 0f
            car.slopePitchRad = 0f; car.suspCompressionF = 0f; car.suspCompressionR = 0f
            car.dirtyAirFactor = 0f; car.aquaplaneFactor = 0f; car.brakeTemp = 0.12f; car.windPushLat = 0f
            car.wheelSpin = 0f
            car.boostEnergy = 1f; car.boosting = false
            car.isBraking = false; car.isDrifting = false; car.drsActive = false
            car.tyreCompound = startingCompound
            car.tyreWear = 0f
            car.pitState = PitState.ON_TRACK
            car.pitTimerSec = 0f
            car.pitTargetCompound = startingCompound
            car.pitCompoundManuallySelected = false
            car.pitStopsCompleted = 0
            car.aiStuckTimer = 0f; car.aiMistakeTimer = 0f; car.aiMistakeBias = 0f
            car.aiWantsPit = false; car.aiPitDelaySec = 0f
            car.input.clear()
            car.savePrev()
            car.trackIndex = sp.index
            car.trackT = sp.t
            car.trackS = sp.s
            car.lateralOffset = lat
            car.aiBlendedLat = lat
            car.position = gs.slot
            car.totalProgress = -behind / track.totalLength
            car.lastCheckpoint = GameConfig.CHECKPOINT_COUNT - 1
            car.checkpointMask = 0
            car.lap = 1
            car.finished = false
            car.finishTimeSec = 0f
            car.currentLapStartSec = 0f
            car.lastLapSec = 0f
            car.bestLapSec = 0f
            car.lapTimes.clear()
            cars.add(car)
        }

        camHeading = playerCar.heading
        camX = playerCar.x - sin(camHeading) * 8.8f
        camY = playerCar.y + 2.55f
        camZ = playerCar.z - cos(camHeading) * 8.8f
        camTrackIndex = playerCar.trackIndex
        audio.active = !isDemo
        pushHud()
    }

    fun previewCircuit(circuit: CircuitDefinition) {
        if (track.definition.id != circuit.id) {
            track = TrackGenerator(circuit)
            aiDriver = AIDriver(track)
            particles.clear()
            flyT = 0f
            camTrackIndex = 0
            for ((idx, car) in cars.withIndex()) {
                val behind = 12f + (idx / 2) * 9.5f + if (idx % 2 == 1) 4.0f else 0f
                val s = (track.totalLength - behind + track.totalLength) % track.totalLength
                val sp = track.sampleAtS(s)
                val lat = if (idx % 2 == 1) 3.0f else -3.0f
                car.x = sp.x + sp.nx * lat
                car.y = sp.y
                car.z = sp.z + sp.nz * lat
                car.heading = sp.heading
                car.vx = 0f; car.vz = 0f; car.forwardSpeed = 0f; car.lateralSpeed = 0f; car.speed = 0f
                car.angularVel = 0f
                car.trackIndex = sp.index; car.trackT = sp.t; car.trackS = sp.s; car.lateralOffset = lat
                car.pitState = PitState.ON_TRACK; car.pitTimerSec = 0f
                car.savePrev()
            }
            if (::playerCar.isInitialized) {
                camHeading = playerCar.heading
                camX = playerCar.x - sin(camHeading) * 8.8f
                camY = playerCar.y + 2.55f
                camZ = playerCar.z - cos(camHeading) * 8.8f
            }
        }
    }

    fun cycleCamera(): CameraMode {
        val all = CameraMode.entries
        cameraMode = all[(cameraMode.ordinal + 1) % all.size]
        pushHud(); return cameraMode
    }

    fun cycleQuality(): GraphicsQuality {
        val all = GraphicsQuality.entries
        val next = all[(quality.ordinal + 1) % all.size]
        applyQuality(next)
        return next
    }

    fun toggleMute(): Boolean {
        audio.muted = !audio.muted
        pushHud(); return audio.muted
    }

    fun resetPlayerToTrack() {
        if (demoMode || phase == RacePhase.COUNTDOWN || playerCar.finished) return
        val sp = track.samples[playerCar.trackIndex]
        playerCar.x = sp.x; playerCar.y = sp.y; playerCar.z = sp.z; playerCar.heading = sp.heading
        playerCar.vx = 0f; playerCar.vz = 0f; playerCar.angularVel = 0f; playerCar.speed = 0f
        playerCar.forwardSpeed = 0f; playerCar.lateralSpeed = 0f
        playerCar.steerAngle = 0f; playerCar.steerSmoothed = 0f
        playerCar.lastLongAccel = 0f; playerCar.lastLatAccel = 0f; playerCar.gear = 1
        playerCar.pitState = PitState.ON_TRACK; playerCar.pitTimerSec = 0f
        playerCar.bodyPitch = 0f; playerCar.bodyRoll = 0f; playerCar.surfaceShake = 0f
        playerCar.slopePitchRad = 0f; playerCar.suspCompressionF = 0f; playerCar.suspCompressionR = 0f
        playerCar.dirtyAirFactor = 0f; playerCar.aquaplaneFactor = 0f; playerCar.brakeTemp = 0.12f; playerCar.windPushLat = 0f
        playerCar.savePrev()
        camHeading = sp.heading
        camX = sp.x - sin(camHeading) * 8.8f
        camY = sp.y + 2.55f
        camZ = sp.z - cos(camHeading) * 8.8f
        camTrackIndex = sp.index
        camShake = 0f
        hasPrevSkid = false
        showBanner("RESET TO TRACK", false, 1.4f)
    }

    /** Pre-warms transient pools & buffers during the loading phase so first rain/pit/finish never hitches. */
    fun prewarmPools() {
        particles.prewarm()
        sortedOrder.clear()
        for (c in cars) sortedOrder.add(c)
        // Touch scenery buckets so class/array pages are warm
        var count = 0
        for (bucket in track.sceneryBySample) count += bucket.size
        if (count < 0) particles.clear()
    }

    fun startBenchmark(onFinished: (() -> Unit)? = null) {
        benchActive = true
        benchElapsedSec = 0f
        benchFrames = 0
        benchSumMs = 0.0
        benchWorstMs = 0f
        benchOver33 = 0
        benchOver50 = 0
        benchDrawSum = 0L
        benchTriSum = 0L
        benchPeakHeapMb = 0
        benchSampleCount = 0
        _benchSummary.value = null
        onBenchComplete = onFinished
        perfMonitor.reset()
        perfMonitor.beginPresentationBenchmark()
        showPerfOverlay = true
        paused = false
        showBanner("3-MIN AUTO BENCHMARK", false, 2.2f)
        pushHud()
    }

    fun cancelBenchmark() {
        if (!benchActive) return
        benchActive = false
        touchSteer = 0f; touchThrottle = 0f; touchBrake = 0f; touchBoost = false
        showBanner("BENCHMARK CANCELLED", false, 1.4f)
        pushHud()
    }

    fun clearBenchSummary() {
        _benchSummary.value = null
    }

    private fun finishBenchmark() {
        benchActive = false
        touchSteer = 0f; touchThrottle = 0f; touchBrake = 0f; touchBoost = false
        val presented = perfMonitor.endPresentationBenchmark()
        val count = benchFrames.coerceAtLeast(1)
        val avgMs = (benchSumMs / count).toFloat()
        val sampleN = benchSampleCount.coerceAtLeast(1)
        benchFrameSamples.sort(0, benchSampleCount)
        val p95Ms = benchFrameSamples[(ceil(sampleN * 0.95).toInt() - 1).coerceIn(0, sampleN - 1)]
        val summary = BenchSummary(
            elapsedSec = benchElapsedSec,
            totalFrames = presented?.totalFrames ?: benchFrames,
            avgFps = presented?.avgFps ?: if (avgMs > 0.01f) (1000f / avgMs).toInt().coerceIn(1, 120) else 60,
            avgFrameMs = presented?.avgFrameMs ?: avgMs,
            p95FrameMs = presented?.p95FrameMs ?: p95Ms,
            worstFrameMs = presented?.worstFrameMs ?: benchWorstMs,
            framesOver33ms = presented?.framesOver33ms ?: benchOver33,
            framesOver50ms = presented?.framesOver50ms ?: benchOver50,
            avgDrawOps = presented?.avgDrawOps ?: (benchDrawSum / count).toInt(),
            avgTriangles = presented?.avgTriangles ?: (benchTriSum / count).toInt(),
            peakHeapMb = benchPeakHeapMb,
            topBottlenecks = perfMonitor.topBottleneckSummary()
        )
        _benchSummary.value = summary
        paused = true
        onBenchComplete?.invoke()
        pushHud()
    }

    fun frameStep(rawDt: Float) {
        if (replay.playbackActive) {
            val dt = rawDt.coerceIn(0.001f, GameConfig.MAX_FRAME_DT)
            if (!replay.playbackPaused) {
                replayTimeSec += dt * replay.playbackSpeed
            }
            replay.stepPlayback(dt, cars)
            replay.computeCamera(playerCar, replayTimeSec, replayCamBuf)
            camX = replayCamBuf[0]; camY = replayCamBuf[1]; camZ = replayCamBuf[2]; camHeading = replayCamBuf[3]
            camTrackIndex = track.getTrackInfo(camX, camZ, camTrackIndex).index
            camShake = 0f
            return
        }
        if (paused) { audio.active = false; return }
        val baseDt = rawDt.coerceIn(0.001f, GameConfig.MAX_FRAME_DT)
        val dt = if (finishSlowMoTimer > 0f && !benchActive) {
            finishSlowMoTimer = (finishSlowMoTimer - baseDt).coerceAtLeast(0f)
            baseDt * 0.42f
        } else baseDt

        perfMonitor.recordFrame(rawDt, quality, !demoMode && phase != RacePhase.FINISHED)
        perfMonitor.beginFrameStageSample()
        perfMonitor.consumeThermalStepDown(quality)?.let { lower ->
            applyQuality(lower)
            onThermalStepDown?.invoke(lower)
        }
        perfMonitor.activeParticles = particles.activeCount

        // Fixed-timestep loop with hard substep cap & backlog drop to prevent spiral-of-death
        accumulator += dt
        val maxBacklog = GameConfig.FIXED_DT * GameConfig.MAX_SUBSTEPS_PER_FRAME
        if (accumulator > maxBacklog) {
            accumulator = maxBacklog
        }
        var substeps = 0
        while (accumulator >= GameConfig.FIXED_DT && substeps < GameConfig.MAX_SUBSTEPS_PER_FRAME) {
            fixedStep(GameConfig.FIXED_DT)
            accumulator -= GameConfig.FIXED_DT
            substeps++
        }
        if (substeps == GameConfig.MAX_SUBSTEPS_PER_FRAME && accumulator > GameConfig.FIXED_DT) {
            accumulator = 0f
        }
        alpha = (accumulator / GameConfig.FIXED_DT).coerceIn(0f, 1f)

        updateCamera(dt)

        // Procedural audio sync
        audio.active = !demoMode && phase != RacePhase.FINISHED
        if (audio.active) {
            val gripSqueal = ((playerCar.telemetry.gripUsagePct - 82f) / 18f).coerceIn(0f, 1f)
            val driftCue = if (playerCar.isDrifting) max(gripSqueal, (abs(playerCar.lateralSpeed) / 14f).coerceIn(0f, 1f)) else gripSqueal * 0.7f
            audio.update(
                rpmFraction = playerCar.rpmFraction,
                throttle = playerCar.throttleSmoothed,
                speedNorm = (playerCar.speed / GameConfig.BASE_TOP_SPEED).coerceIn(0f, 1f),
                drift = driftCue,
                boosting = playerCar.boosting
            )
            if (playerCar.gear > lastGear && playerCar.speed > 12f) onGearShift()
            lastGear = playerCar.gear
        }

        // Particles, exhaust shift backfires & accumulating skid marks
        val pStartNs = System.nanoTime()
        updateExhaustEffects(dt)
        particleAccum += dt
        if (particleAccum >= 0.03f) {
            emitParticles()
            particleAccum = 0f
        }
        particles.step(dt)
        perfMonitor.accumulateFrameStage(PerfMonitor.PerfStage.PARTICLES, System.nanoTime() - pStartNs)

        if (impactFlash > 0f) {
            impactFlash = (impactFlash - dt * 3.8f).coerceAtLeast(0f)
        }
        if (cinematicFovPunch > 0f) {
            cinematicFovPunch = (cinematicFovPunch - dt * 2.2f).coerceAtLeast(0f)
        }

        if (!demoMode && (phase == RacePhase.GO || phase == RacePhase.RACING)) {
            replay.maybeRecord(dt, raceTimeSec, cars)
        }

        if (bannerTimer > 0f) {
            bannerTimer -= dt
            if (bannerTimer <= 0f) centerBanner = null
        }

        // In-app 3-minute benchmark accumulator
        if (benchActive) {
            val rawMs = rawDt * 1000f
            benchElapsedSec += rawDt
            benchFrames++
            benchSumMs += rawMs
            if (rawMs > benchWorstMs) benchWorstMs = rawMs
            if (rawMs > 33.33f) benchOver33++
            if (rawMs > 50f) benchOver50++
            benchDrawSum += perfMonitor.drawOps.toLong()
            benchTriSum += perfMonitor.triangles.toLong()
            if (perfMonitor.heapUsedMb > benchPeakHeapMb) benchPeakHeapMb = perfMonitor.heapUsedMb
            if (benchSampleCount < benchFrameSamples.size) {
                benchFrameSamples[benchSampleCount++] = rawMs
            }
            if (phase == RacePhase.FINISHED) {
                // Keep racing seamlessly for the full 180 s window
                phase = RacePhase.RACING
                playerCar.finished = false
                playerCar.lap = 1
                for (c in cars) {
                    c.finished = false
                    c.lap = 1
                }
            }
            if (benchElapsedSec >= BENCH_DURATION_SEC) {
                perfMonitor.endFrameStageSample()
                finishBenchmark()
                return
            }
        }

        hudAccum += dt
        if (hudAccum >= GameConfig.HUD_PUSH_DT) {
            hudAccum = 0f
            val hStartNs = System.nanoTime()
            pushHud()
            perfMonitor.accumulateFrameStage(PerfMonitor.PerfStage.HUD_COMPOSE, System.nanoTime() - hStartNs)
        }
        perfMonitor.endFrameStageSample()
    }

    private fun fixedStep(dt: Float) {
        if (!demoMode) {
            when (phase) {
                RacePhase.COUNTDOWN -> {
                    phaseTimer += dt
                    val target = (phaseTimer / GameConfig.START_LIGHT_INTERVAL_SEC).toInt()
                    if (target > countdownLights && countdownLights < 5) {
                        countdownLights = target.coerceAtMost(5)
                        audio.playLightBeep()
                    }
                    if (phaseTimer >= GameConfig.START_LIGHT_INTERVAL_SEC * 5.6f) {
                        phase = RacePhase.GO
                        countdownLights = -1
                        phaseTimer = 0f
                        cinematicFovPunch = 1.0f
                        camShake = max(camShake, 0.42f)
                        audio.playGoBeep()
                    }
                }
                RacePhase.GO -> {
                    raceTimeSec += dt; phaseTimer += dt
                    if (phaseTimer >= GameConfig.GO_HOLD_SEC) {
                        phase = RacePhase.RACING; countdownLights = 0
                    }
                }
                RacePhase.RACING, RacePhase.FINISHED -> raceTimeSec += dt
            }
        }

        // Step dynamic weather during active racing (or preview wet rain in demo mode)
        if (!demoMode && (phase == RacePhase.GO || phase == RacePhase.RACING)) {
            val prevCond = weather.condition
            weather.step(raceTimeSec, dt)
            if (prevCond == WeatherCondition.DRY && weather.condition == WeatherCondition.LIGHT_RAIN) {
                showBanner("RAIN STARTING · BOX FOR INTERS", false, 3.0f)
            } else if (prevCond == WeatherCondition.HEAVY_RAIN && weather.condition == WeatherCondition.DRYING) {
                showBanner("TRACK DRYING", false, 2.4f)
            }
        } else if (demoMode && weatherPreset == WeatherPreset.WET) {
            weather.step(10f, dt)
        }

        // Control routing: player input every tick; AI decisions throttled to ~30 Hz on all tiers
        val inputStartNs = System.nanoTime()
        aiAccum += dt
        val runAiTick = aiAccum >= GameConfig.AI_UPDATE_DT
        val aiDt = if (runAiTick) aiAccum else 0f
        if (runAiTick) aiAccum = 0f

        var aiNs = 0L
        for (car in cars) {
            if (car.isPlayer) {
                when {
                    benchActive -> if (runAiTick) {
                        val a0 = System.nanoTime()
                        aiDriver.update(car, cars, car, raceTimeSec, aiDt, weather)
                        aiNs += System.nanoTime() - a0
                    }
                    demoMode -> if (runAiTick) {
                        val a0 = System.nanoTime()
                        aiDriver.driveAutoCruise(car, 48f)
                        aiNs += System.nanoTime() - a0
                    }
                    car.finished -> if (runAiTick) {
                        val a0 = System.nanoTime()
                        aiDriver.driveAutoCruise(car, 30f)
                        aiNs += System.nanoTime() - a0
                    }
                    car.pitState == PitState.BOXED -> car.input.clear()
                    else -> {
                        val usingTilt = tiltEnabled && abs(touchSteer) < 0.05f
                        val s = if (usingTilt) tiltSteer else touchSteer
                        car.input.steer = s.coerceIn(-1f, 1f)
                        car.input.isAnalogSteer = usingTilt || touchSteerAnalog
                        val autoGas = autoThrottle && touchBrake < 0.08f && !touchHandbrake
                        car.input.throttle = if (autoGas) 1f else touchThrottle.coerceIn(0f, 1f)
                        car.input.brake = touchBrake.coerceIn(0f, 1f)
                        car.input.handbrake = touchHandbrake
                        car.input.boost = touchBoost
                    }
                }
            } else if (runAiTick) {
                val a0 = System.nanoTime()
                if (demoMode) aiDriver.driveAutoCruise(car, 46f)
                else aiDriver.update(car, cars, playerCar, raceTimeSec, aiDt, weather)
                aiNs += System.nanoTime() - a0
            }
        }
        val inputElapsed = (System.nanoTime() - inputStartNs) - aiNs
        if (inputElapsed > 0L) perfMonitor.accumulateFrameStage(PerfMonitor.PerfStage.INPUT, inputElapsed)
        if (runAiTick) perfMonitor.accumulateFrameStage(PerfMonitor.PerfStage.AI, aiNs)

        val physStartNs = System.nanoTime()
        val physPhase = if (demoMode) RacePhase.RACING else phase
        var raceLogicNs = 0L
        for (car in cars) {
            car.savePrev()
            val prevT = car.trackT
            if (!demoMode && physPhase != RacePhase.COUNTDOWN) {
                PitLaneSystem.updateCar(car, track, weather, dt) { pitted ->
                    if (pitted.isPlayer) {
                        val tag = if (pitted.tyreCompound == TyreCompound.INTERMEDIATE) "FRESH INTERS!" else "FRESH SLICKS!"
                        showBanner(tag, pitted.tyreCompound == TyreCompound.INTERMEDIATE, 2.4f)
                        audio.playGoBeep()
                        onGearShift()
                    }
                }
            }
            val carAssist = if (car.isPlayer) assistLevel else AssistLevel.MEDIUM
            VehiclePhysics.step(
                car = car,
                track = track,
                phase = physPhase,
                dt = dt,
                wetness = weather.wetness,
                assist = carAssist,
                preset = handlingPreset,
                cars = cars,
                airDensity = weather.airDensity,
                trackTempC = weather.trackTempC,
                rubberLevel = weather.rubberLevel,
                racingLineWetness = weather.racingLineWetness,
                windSpeedMs = weather.windSpeedMs,
                windDirRad = weather.windDirRad
            )

            if (!demoMode && !car.finished && physPhase != RacePhase.COUNTDOWN) {
                val r0 = System.nanoTime()
                val lapDone = checkpoints.update(prevT, car.trackT, car.checkpointMask, car.lastCheckpoint) { m, l ->
                    car.checkpointMask = m; car.lastCheckpoint = l
                }
                if (lapDone) {
                    val lapTime = raceTimeSec - car.currentLapStartSec
                    car.currentLapStartSec = raceTimeSec
                    car.lastLapSec = lapTime
                    car.lapTimes.add(lapTime)
                    if (car.bestLapSec == 0f || lapTime < car.bestLapSec) {
                        car.bestLapSec = lapTime
                        if (car.isPlayer && car.lap > 1) showBanner("NEW BEST LAP", true, 2.4f)
                    }
                    if (phase != RacePhase.FINISHED && (fastestLapSec == 0f || lapTime < fastestLapSec)) {
                        fastestLapSec = lapTime
                        fastestLapHolderId = car.id
                    }

                    if (car.lap >= GameConfig.TOTAL_LAPS) {
                        if (!benchActive) {
                            car.finished = true
                            car.finishTimeSec = raceTimeSec
                            car.totalProgress = GameConfig.TOTAL_LAPS.toFloat()
                            if (car.isPlayer) {
                                phase = RacePhase.FINISHED
                                finishSlowMoTimer = 2.2f
                                val sorted = sortedCarsInPlace()
                                onPlayerFinished?.invoke(
                                    sorted.map { it.id },
                                    car.finishTimeSec,
                                    if (car.bestLapSec > 0f) car.bestLapSec else lapTime,
                                    fastestLapHolderId
                                )
                            }
                        } else {
                            car.lap = 1
                        }
                    } else {
                        car.lap++
                        if (car.isPlayer && car.lap == GameConfig.TOTAL_LAPS) {
                            showBanner("FINAL LAP", false, 2.2f)
                        }
                    }
                }
                if (car.finished) {
                    car.totalProgress = GameConfig.TOTAL_LAPS.toFloat()
                } else {
                    val tAdj = if (car.lap == 1 && Integer.bitCount(car.checkpointMask) < 3 && car.lastCheckpoint >= GameConfig.CHECKPOINT_COUNT - 2 && car.trackT > 0.8f) {
                        car.trackT - 1f
                    } else car.trackT
                    car.totalProgress = (car.lap - 1) + tAdj
                }
                raceLogicNs += System.nanoTime() - r0
            }
        }

        // Car-to-car bounce + sparks
        VehiclePhysics.resolveCarCollisions(cars) { ix, iy, iz, intensity, involvesPlayer ->
            val sparkCount = when (quality) {
                GraphicsQuality.ULTRA -> 14
                GraphicsQuality.HIGH -> 10
                GraphicsQuality.MEDIUM -> 7
                GraphicsQuality.LOW -> 4
            }
            particles.emitSparks(ix, iy, iz, sparkCount)
            if (involvesPlayer && !demoMode) {
                camShake = max(camShake, intensity * 0.85f)
                impactFlash = max(impactFlash, (intensity * 0.65f).coerceIn(0.16f, 0.68f))
                audio.playImpact(intensity)
                onImpactHaptic(intensity)
            }
        }
        val physElapsed = (System.nanoTime() - physStartNs) - raceLogicNs
        if (physElapsed > 0L) perfMonitor.accumulateFrameStage(PerfMonitor.PerfStage.PHYSICS, physElapsed)

        // Update live positions & gaps using zero-allocation insertion sort
        val rLeadStart = System.nanoTime()
        val ordered = sortedCarsInPlace()
        val leader = ordered.firstOrNull()
        val leaderProg = leader?.totalProgress ?: 0f
        for (i in ordered.indices) {
            val c = ordered[i]
            c.position = i + 1
            c.gapSeconds = when {
                i == 0 -> 0f
                leader != null && leader.finished && c.finished -> max(0f, c.finishTimeSec - leader.finishTimeSec)
                else -> (max(0f, leaderProg - c.totalProgress) * track.totalLength) / 62f
            }
        }
        raceLogicNs += System.nanoTime() - rLeadStart
        perfMonitor.accumulateFrameStage(PerfMonitor.PerfStage.RACE_LOGIC, raceLogicNs)
    }

    private fun emitParticles() {
        val lowTier = quality == GraphicsQuality.LOW
        for (i in cars.indices) {
            val c = cars[i]
            if (lowTier && !c.isPlayer && (i % 2 == 1)) continue
            val sinH = sin(c.heading); val cosH = cos(c.heading)
            val rx = c.x - sinH * 1.9f; val rz = c.z - cosH * 1.9f

            val heavyBraking = c.isBraking && c.speed > 26f
            val lockedWheel = c.lockupFront || c.lockupRear
            val cornerExitSlip = c.isDrifting || lockedWheel || (heavyBraking && abs(c.steerAngle) > 0.1f)
            // Wet-track rooster-tail water spray behind slick/inter tyres (denser off-line & when aquaplaning)
            if (weather.wetness > 0.18f && c.speed > 18f && c.pitState != PitState.BOXED) {
                val offLine = ((abs(c.lateralOffset) - 2.0f) / 2.6f).coerceIn(0f, 1f)
                val localWet = weather.racingLineWetness + (weather.wetness - weather.racingLineWetness) * offLine
                val sprayBoost = localWet + c.aquaplaneFactor * 0.45f
                if (sprayBoost > 0.18f) {
                    val sprayLife = 0.28f + sprayBoost * 0.28f
                    val spraySize = 0.40f + sprayBoost * 0.42f
                    particles.emit(ParticleKind.SPRAY, rx + cosH * 0.85f, c.y + 0.3f, rz - sinH * 0.85f, -c.vx * 0.14f, 0.9f + sprayBoost * 1.1f, -c.vz * 0.14f, spraySize, sprayLife)
                    particles.emit(ParticleKind.SPRAY, rx - cosH * 0.85f, c.y + 0.3f, rz + sinH * 0.85f, -c.vx * 0.14f, 0.9f + sprayBoost * 1.1f, -c.vz * 0.14f, spraySize, sprayLife)
                }
            }

            // Dust clouds on grass, gravel & sand run-off areas
            if ((c.surface == SurfaceType.GRASS || c.surface == SurfaceType.GRAVEL || c.surface == SurfaceType.SAND) && c.speed > 10f && c.pitState != PitState.BOXED) {
                val dSize = when (c.surface) {
                    SurfaceType.SAND -> 0.72f
                    SurfaceType.GRAVEL -> 0.64f
                    else -> 0.48f
                }
                particles.emitDust(rx + cosH * 0.82f, c.y + 0.22f, rz - sinH * 0.82f, -c.vx * 0.14f, -c.vz * 0.14f, dSize, 0.56f)
                if (quality != GraphicsQuality.LOW) {
                    particles.emitDust(rx - cosH * 0.82f, c.y + 0.22f, rz + sinH * 0.82f, -c.vx * 0.14f, -c.vz * 0.14f, dSize, 0.52f)
                }
            }

            // Kerb debris chips when cutting kerbs at speed
            if (c.surface == SurfaceType.KERB && c.speed > 20f && quality != GraphicsQuality.LOW) {
                val chipCount = if (quality == GraphicsQuality.ULTRA) 2 else 1
                particles.emitDebris(rx, c.y + 0.16f, rz, -c.vx * 0.20f, -c.vz * 0.20f, chipCount)
            }

            if (c.isDrifting || heavyBraking || lockedWheel) {
                if ((c.isDrifting || lockedWheel) && weather.wetness < 0.35f && c.surface == SurfaceType.ASPHALT) {
                    val smokeSz = if (lockedWheel) 0.62f else 0.54f
                    if (c.lockupFront) {
                        val fx = c.x + sinH * 1.65f; val fz = c.z + cosH * 1.65f
                        particles.emit(ParticleKind.SMOKE, fx + cosH * 0.82f, c.y + 0.22f, fz - sinH * 0.82f, -c.vx * 0.08f, 0.55f, -c.vz * 0.08f, smokeSz, 0.56f)
                        particles.emit(ParticleKind.SMOKE, fx - cosH * 0.82f, c.y + 0.22f, fz + sinH * 0.82f, -c.vx * 0.08f, 0.55f, -c.vz * 0.08f, smokeSz, 0.56f)
                    } else {
                        particles.emit(ParticleKind.SMOKE, rx + cosH * 0.85f, c.y + 0.25f, rz - sinH * 0.85f, -c.vx * 0.1f, 0.55f, -c.vz * 0.1f, smokeSz, 0.58f)
                        particles.emit(ParticleKind.SMOKE, rx - cosH * 0.85f, c.y + 0.25f, rz + sinH * 0.85f, -c.vx * 0.1f, 0.55f, -c.vz * 0.1f, smokeSz, 0.58f)
                    }
                }
                if (c.isPlayer && cornerExitSlip) {
                    if (c.surface == SurfaceType.ASPHALT) {
                        if (hasPrevSkid) {
                            val a = if (heavyBraking || lockedWheel) 0.58f else 0.44f
                            particles.addSkid(lastPrevX + cosH * 0.78f, c.y + 0.05f, lastPrevZ - sinH * 0.78f, rx + cosH * 0.78f, rz - sinH * 0.78f, 0.26f, a)
                            particles.addSkid(lastPrevX - cosH * 0.78f, c.y + 0.05f, lastPrevZ + sinH * 0.78f, rx - cosH * 0.78f, rz + sinH * 0.78f, 0.26f, a)
                        }
                        lastPrevX = rx; lastPrevZ = rz; hasPrevSkid = true
                    } else {
                        hasPrevSkid = false
                    }
                } else if (c.isPlayer) {
                    hasPrevSkid = false
                }
            } else if (c.isPlayer) {
                hasPrevSkid = false
            }

            val ex = c.x - sinH * 2.56f
            val ez = c.z - cosH * 2.56f
            if (c.boosting) {
                particles.emit(ParticleKind.FLAME, ex, c.y + 0.31f, ez, -c.vx * 0.18f - sinH * 4.5f, 0.15f, -c.vz * 0.18f - cosH * 4.5f, 0.38f, 0.18f)
                if (quality.drawHeatHaze) {
                    particles.emit(ParticleKind.SPARK, ex, c.y + 0.28f, ez, -c.vx * 0.32f - sinH * 5.0f, 0.8f, -c.vz * 0.32f - cosH * 5.0f, 0.12f, 0.22f)
                }
            }

            // Subtle exhaust heat shimmer when running fast on High/Ultra
            if (quality.drawHeatHaze && c.isPlayer && c.speed > 42f && !c.boosting && weather.wetness < 0.3f) {
                particles.emit(ParticleKind.HEAT, ex, c.y + 0.36f, ez, -c.vx * 0.05f, 0.7f, -c.vz * 0.05f, 0.34f, 0.25f)
            }
        }
    }

    /**
     * Triggers procedural exhaust flame bursts, ember sparks, tailpipe glow flashes, and
     * audio crackles on hard downshifts, high-RPM upshifts, and rev-limiter hits (visual/audio only).
     */
    private fun updateExhaustEffects(dt: Float) {
        val tierScale = when (quality) {
            GraphicsQuality.LOW -> 0
            GraphicsQuality.MEDIUM -> 1
            GraphicsQuality.HIGH, GraphicsQuality.ULTRA -> 2
        }
        val racingActive = phase == RacePhase.GO || phase == RacePhase.RACING || demoMode
        for (i in cars.indices) {
            val c = cars[i]
            if (c.exhaustFlash > 0f) {
                c.exhaustFlash = (c.exhaustFlash - dt * 8.2f).coerceAtLeast(0f)
            }
            if (c.revPopCooldownSec > 0f) {
                c.revPopCooldownSec = (c.revPopCooldownSec - dt).coerceAtLeast(0f)
            }
            if (racingActive && c.pitState != PitState.BOXED) {
                val sinH = sin(c.heading)
                val cosH = cos(c.heading)
                val ex = c.x - sinH * 2.56f
                val ez = c.z - cosH * 2.56f
                val gearDelta = c.gear - c.prevGearVisual

                if (gearDelta < 0 && c.speed > 18f && (c.isBraking || c.prevRpmFracVisual > 0.38f || gearDelta <= -2)) {
                    // Hard downshift backfire (fiery amber-orange pop + ember sparks + light smoke puff)
                    val brkBoost = if (c.isBraking) 0.28f else 0f
                    val multiBoost = if (gearDelta <= -2) 0.22f else 0f
                    val intensity = (0.58f + (c.speed / 85f) * 0.42f + brkBoost + multiBoost).coerceIn(0.65f, 1.30f)
                    c.exhaustFlash = intensity.coerceIn(0.65f, 1.0f)
                    c.exhaustIsBlue = false
                    particles.emitBackfire(ex, c.y + 0.31f, ez, c.vx, c.vz, -sinH, -cosH, intensity, isDownshift = true, tierScale = tierScale)
                    if (c.isPlayer && audio.active) {
                        audio.playBackfire(intensity, isUpshift = false)
                    }
                } else if (gearDelta > 0 && c.speed > 12f && (c.prevRpmFracVisual >= 0.72f || c.boosting)) {
                    // High-RPM upshift ignition-cut flame (crisp electric blue-white pop)
                    val intensity = (0.68f + (c.prevRpmFracVisual - 0.72f) * 1.15f + (if (c.boosting) 0.22f else 0f)).coerceIn(0.70f, 1.18f)
                    c.exhaustFlash = intensity.coerceIn(0.68f, 1.0f)
                    c.exhaustIsBlue = true
                    particles.emitBackfire(ex, c.y + 0.31f, ez, c.vx, c.vz, -sinH, -cosH, intensity, isDownshift = false, tierScale = tierScale)
                    if (c.isPlayer && audio.active) {
                        audio.playBackfire(intensity, isUpshift = true)
                    }
                } else if (tierScale >= 2 && c.rpmFraction >= 0.96f && c.throttleSmoothed > 0.72f && c.speed > 22f && c.revPopCooldownSec <= 0f) {
                    // Occasional rev-limiter micro-crackle on High/Ultra
                    c.exhaustFlash = 0.58f
                    c.exhaustIsBlue = true
                    c.revPopCooldownSec = 0.14f
                    particles.emitBackfire(ex, c.y + 0.31f, ez, c.vx, c.vz, -sinH, -cosH, 0.58f, isDownshift = false, tierScale = 1)
                }
            }
            c.prevGearVisual = c.gear
            c.prevRpmFracVisual = c.rpmFraction
        }
    }

    private fun updateCamera(dt: Float) {
        if (demoMode) {
            // Sweeping drone-style spline flyover for cinematic intro & menu backdrop
            flyT = (flyT + dt * 0.011f) % 1f
            val idx = (flyT * track.samples.size).toInt().coerceIn(0, track.samples.size - 1)
            val sp = track.samples[idx]
            val side = sin(flyT * 12.56637f) * 8.4f
            val altWave = sin(flyT * 18.8495f) * 2.6f
            camX = sp.x + sp.nx * side - sp.tx * 26f
            camY = sp.y + 10.2f + altWave
            camZ = sp.z + sp.nz * side - sp.tz * 26f
            camHeading = track.wrapAngle(sp.heading - side * 0.025f)
            camTrackIndex = idx
            camShake = 0f
            return
        }

        val px = playerCar.interpX(alpha)
        val py = playerCar.interpY(alpha)
        val pz = playerCar.interpZ(alpha)
        val ph = playerCar.interpHeading(alpha)

        if (phase == RacePhase.FINISHED) {
            // Smooth chequered-flag celebration orbit camera
            orbitAngle += dt * 0.48f
            val rad = 11.8f + sin(orbitAngle * 0.7f) * 1.6f
            camX = px + sin(orbitAngle) * rad
            camY = py + 4.4f + sin(orbitAngle * 0.9f) * 0.7f
            camZ = pz + cos(orbitAngle) * rad
            camHeading = atan2(px - camX, pz - camZ)
            camTrackIndex = playerCar.trackIndex
            camShake = 0f
            return
        }

        // Pre-race cinematic grid sequence during countdown lights:
        // Lights 0..1: Low front-wing hero sweep · Light 2: Tight helmet/halo close-up · Lights 3..5: Blend behind to chase
        if (phase == RacePhase.COUNTDOWN) {
            val sh = sin(ph); val ch = cos(ph)
            val tx: Float; val ty: Float; val tz: Float; val th: Float
            when {
                countdownLights <= 1 -> {
                    val sweep = (phaseTimer / 1.56f).coerceIn(0f, 1f)
                    val angle = -0.65f + sweep * 1.3f
                    val dist = 6.2f
                    tx = px + sin(ph + angle) * dist
                    tz = pz + cos(ph + angle) * dist
                    ty = py + 1.65f
                    th = atan2(px - tx, pz - tz)
                }
                countdownLights == 2 -> {
                    // Tight helmet & halo cockpit angle
                    tx = px + ch * 2.8f + sh * 1.1f
                    tz = pz - sh * 2.8f + ch * 1.1f
                    ty = py + 1.85f
                    th = atan2(px - tx, pz - tz)
                }
                else -> {
                    // Smooth blend back behind car framing start lights & rival grid
                    tx = px - sh * 10.6f
                    tz = pz - ch * 10.6f
                    ty = py + 3.65f
                    th = ph
                }
            }
            val cSmooth = 1f - exp(-5.8f * dt)
            camX += (tx - camX) * cSmooth
            camY += (ty - camY) * cSmooth
            camZ += (tz - camZ) * cSmooth
            val dH = track.wrapAngle(th - camHeading)
            camHeading = track.wrapAngle(camHeading + dH * cSmooth)
            camTrackIndex = playerCar.trackIndex
            return
        }

        // Frame-rate-independent exponential smoothing eliminates high-speed jitter
        val hSmooth = 1f - exp(-7.8f * dt)
        val dH = track.wrapAngle(ph - camHeading)
        camHeading = track.wrapAngle(camHeading + dH * hSmooth)

        val boostPull = if (playerCar.boosting && (cameraMode == CameraMode.CHASE || cameraMode == CameraMode.HIGH_CHASE)) 0.85f else 0f
        val boostDrop = if (playerCar.boosting && (cameraMode == CameraMode.CHASE || cameraMode == CameraMode.HIGH_CHASE)) 0.30f else 0f
        val targetDist = when (cameraMode) {
            CameraMode.CHASE -> 8.8f + (playerCar.speed / 95f) * 1.45f + boostPull
            CameraMode.HIGH_CHASE -> 13.6f + (playerCar.speed / 95f) * 1.8f + boostPull
            CameraMode.TV_POD -> 1.85f
            CameraMode.COCKPIT -> -0.35f
        }
        val targetHeight = when (cameraMode) {
            CameraMode.CHASE -> 2.55f - boostDrop
            CameraMode.HIGH_CHASE -> 6.40f - boostDrop * 0.6f
            CameraMode.TV_POD -> 1.98f
            CameraMode.COCKPIT -> 1.28f
        }

        if (cameraMode == CameraMode.COCKPIT) {
            camDistSmoothed = targetDist; camHeightSmoothed = targetHeight
            camX = px - sin(ph) * targetDist
            camZ = pz - cos(ph) * targetDist
            camY = py + targetHeight
            camHeading = ph
        } else {
            val camBlend = 1f - exp(-9.5f * dt)
            camDistSmoothed += (targetDist - camDistSmoothed) * camBlend
            camHeightSmoothed += (targetHeight - camHeightSmoothed) * camBlend
            val tx = px - sin(camHeading) * camDistSmoothed
            val tz = pz - cos(camHeading) * camDistSmoothed
            val ty = py + camHeightSmoothed + playerCar.surfaceDisturbanceY * 0.35f - playerCar.slopePitchRad * 2.2f
            val pSmooth = 1f - exp(-14.5f * dt)
            camX += (tx - camX) * pSmooth
            camY += (ty - camY) * pSmooth
            camZ += (tz - camZ) * pSmooth
        }
        camTrackIndex = playerCar.trackIndex

        val speedShake = ((playerCar.speed - 66f) / 38f).coerceIn(0f, 0.14f) + (if (playerCar.boosting) 0.09f else 0f)
        val shakeDecay = exp(-8.5f * dt)
        camShake = max(camShake * shakeDecay, max(playerCar.surfaceShake * 0.28f, speedShake))
    }

    private fun sortedCarsInPlace(): List<Vehicle> {
        sortedOrder.clear()
        for (i in cars.indices) sortedOrder.add(cars[i])
        // Zero-allocation insertion sort for 4 cars
        for (i in 1 until sortedOrder.size) {
            val key = sortedOrder[i]
            var j = i - 1
            while (j >= 0 && compareCars(sortedOrder[j], key) > 0) {
                sortedOrder[j + 1] = sortedOrder[j]
                j--
            }
            sortedOrder[j + 1] = key
        }
        return sortedOrder
    }

    private fun compareCars(a: Vehicle, b: Vehicle): Int = when {
        a.finished && b.finished -> a.finishTimeSec.compareTo(b.finishTimeSec)
        a.finished -> -1
        b.finished -> 1
        else -> b.totalProgress.compareTo(a.totalProgress)
    }

    private fun showBanner(text: String, purple: Boolean, duration: Float) {
        centerBanner = text
        centerBannerPurple = purple
        bannerTimer = duration
    }

    private fun pushHud() {
        val ordered = sortedCarsInPlace()
        val curLapSec = if (phase == RacePhase.COUNTDOWN) 0f else max(0f, raceTimeSec - playerCar.currentLapStartSec)
        val delta = if (playerCar.bestLapSec > 0f && playerCar.lap > 1) curLapSec - (playerCar.bestLapSec * playerCar.trackT) else 0f
        val speedKmh = (playerCar.speed * 3.6f).toInt()

        // Fast-changing leaf slice always pushed at 10 Hz without forcing full AppRoot/RaceHud recomposition
        _fastHudState.value = FastHudState(
            raceTimeSec = raceTimeSec,
            speedKmh = speedKmh,
            gear = playerCar.gear,
            rpmFraction = playerCar.rpmFraction,
            boostEnergy = playerCar.boostEnergy,
            boosting = playerCar.boosting,
            handbrake = playerCar.input.handbrake,
            drsActive = playerCar.drsActive,
            currentLapSec = curLapSec,
            lapDeltaSec = delta,
            tyreWear = playerCar.tyreWear,
            pitState = playerCar.pitState,
            pitTimerSec = playerCar.pitTimerSec
        )

        val weatherSnapshot = weather.snapshot()
        val boxRec = PitLaneSystem.isBoxRecommended(playerCar, weather)
        val perfSnap = if (showPerfOverlay) perfMonitor.snapshot(quality) else _hudState.value.perf
        var slowHash = phase.ordinal
        slowHash = 31 * slowHash + countdownLights
        slowHash = 31 * slowHash + playerCar.position
        slowHash = 31 * slowHash + playerCar.lap
        slowHash = 31 * slowHash + playerCar.lastLapSec.toBits()
        slowHash = 31 * slowHash + playerCar.bestLapSec.toBits()
        slowHash = 31 * slowHash + (if (playerCar.wrongWay) 1 else 0)
        slowHash = 31 * slowHash + (if (playerCar.offTrack) 1 else 0)
        slowHash = 31 * slowHash + (centerBanner?.hashCode() ?: 0)
        slowHash = 31 * slowHash + (if (centerBannerPurple) 1 else 0)
        slowHash = 31 * slowHash + fastestLapHolderId.hashCode()
        slowHash = 31 * slowHash + fastestLapSec.toBits()
        slowHash = 31 * slowHash + track.definition.name.hashCode()
        slowHash = 31 * slowHash + cameraMode.ordinal
        slowHash = 31 * slowHash + quality.ordinal
        slowHash = 31 * slowHash + timeOfDayPreset.ordinal
        slowHash = 31 * slowHash + weatherSnapshot.condition.ordinal
        slowHash = 31 * slowHash + (weatherSnapshot.wetness * 20f).toInt()
        slowHash = 31 * slowHash + (weatherSnapshot.rainIntensity * 20f).toInt()
        slowHash = 31 * slowHash + weatherSnapshot.forecastText.hashCode()
        slowHash = 31 * slowHash + assistLevel.ordinal
        slowHash = 31 * slowHash + handlingPreset.ordinal
        slowHash = 31 * slowHash + steerControlMode.ordinal
        slowHash = 31 * slowHash + (if (autoThrottle) 1 else 0)
        slowHash = 31 * slowHash + playerCar.tyreCompound.ordinal
        slowHash = 31 * slowHash + playerCar.pitState.ordinal
        slowHash = 31 * slowHash + playerCar.pitTargetCompound.ordinal
        slowHash = 31 * slowHash + (if (boxRec) 1 else 0)
        slowHash = 31 * slowHash + (if (showPerfOverlay) 1 else 0)
        slowHash = 31 * slowHash + (if (showPerfOverlay) perfSnap.hashCode() else 0)
        slowHash = 31 * slowHash + (if (audio.muted) 1 else 0)
        slowHash = 31 * slowHash + (if (tiltEnabled) 1 else 0)
        slowHash = 31 * slowHash + (if (isCareerRace) 1 else 0)
        for (i in ordered.indices) {
            val c = ordered[i]
            slowHash = 31 * slowHash + c.id.hashCode()
            slowHash = 31 * slowHash + c.position
            slowHash = 31 * slowHash + c.lap
            slowHash = 31 * slowHash + (if (c.finished) 1 else 0)
            slowHash = 31 * slowHash + (if (c.pitState != PitState.ON_TRACK) 1 else 0)
            slowHash = 31 * slowHash + c.tyreCompound.ordinal
            slowHash = 31 * slowHash + (c.gapSeconds * 2f).toInt()
        }
        if (hasEmittedSlowHud && slowHash == lastSlowHudHash) return
        lastSlowHudHash = slowHash
        hasEmittedSlowHud = true

        _hudState.value = HudSnapshot(
            phase = phase,
            countdownLights = countdownLights,
            raceTimeSec = raceTimeSec,
            position = playerCar.position,
            lap = playerCar.lap,
            totalLaps = GameConfig.TOTAL_LAPS,
            speedKmh = speedKmh,
            gear = playerCar.gear,
            rpmFraction = playerCar.rpmFraction,
            boostEnergy = playerCar.boostEnergy,
            boosting = playerCar.boosting,
            handbrake = playerCar.input.handbrake,
            drsActive = playerCar.drsActive,
            currentLapSec = curLapSec,
            lastLapSec = playerCar.lastLapSec,
            bestLapSec = playerCar.bestLapSec,
            lapDeltaSec = delta,
            wrongWay = playerCar.wrongWay,
            offTrack = playerCar.offTrack,
            centerBanner = centerBanner,
            centerBannerPurple = centerBannerPurple,
            leaderboard = ordered.map {
                val cached = cachedLapTimes[it.id]
                val laps = if (cached != null && cached.size == it.lapTimes.size) cached else it.lapTimes.toList().also { list ->
                    cachedLapTimes[it.id] = list
                }
                DriverRaceStanding(
                    id = it.id, code = it.code, name = it.name, teamId = it.teamId,
                    colorArgb = it.colorArgb, accentArgb = it.accentArgb, number = it.number,
                    position = it.position, isPlayer = it.isPlayer, gapSeconds = it.gapSeconds,
                    lap = it.lap, finished = it.finished, totalTimeSec = it.finishTimeSec,
                    bestLapSec = it.bestLapSec, lapTimes = laps,
                    tyreCompound = it.tyreCompound,
                    inPit = it.pitState != PitState.ON_TRACK,
                    pitStops = it.pitStopsCompleted
                )
            },
            fastestLapHolderId = fastestLapHolderId,
            fastestLapSec = fastestLapSec,
            circuitName = track.definition.name,
            cameraMode = cameraMode,
            quality = quality,
            timeOfDay = timeOfDayPreset,
            weather = weatherSnapshot,
            assistLevel = assistLevel,
            handlingPreset = handlingPreset,
            steerControlMode = steerControlMode,
            autoThrottle = autoThrottle,
            tyreCompound = playerCar.tyreCompound,
            tyreWear = playerCar.tyreWear,
            pitState = playerCar.pitState,
            pitTimerSec = playerCar.pitTimerSec,
            pitTargetCompound = playerCar.pitTargetCompound,
            boxRecommended = boxRec,
            showPerfOverlay = showPerfOverlay,
            perf = perfSnap,
            telemetry = playerCar.telemetry.let { t ->
                val radToDeg = 57.29578f
                TelemetrySnapshot(
                    latG = t.latG,
                    longG = t.longG,
                    bodySlipDeg = t.bodySlipDeg,
                    gripUsagePct = t.gripUsagePct.toInt(),
                    anyLocked = t.anyWheelLocked,
                    flSlipDeg = t.wheels[0].slipAngleRad * radToDeg,
                    frSlipDeg = t.wheels[1].slipAngleRad * radToDeg,
                    rlSlipDeg = t.wheels[2].slipAngleRad * radToDeg,
                    rrSlipDeg = t.wheels[3].slipAngleRad * radToDeg,
                    flLoadKn = t.wheels[0].loadN * 0.001f,
                    frLoadKn = t.wheels[1].loadN * 0.001f,
                    rlLoadKn = t.wheels[2].loadN * 0.001f,
                    rrLoadKn = t.wheels[3].loadN * 0.001f,
                    flLatN = t.wheels[0].latForceN,
                    frLatN = t.wheels[1].latForceN,
                    rlLatN = t.wheels[2].latForceN,
                    rrLatN = t.wheels[3].latForceN,
                    flLongN = t.wheels[0].longForceN,
                    frLongN = t.wheels[1].longForceN,
                    rlLongN = t.wheels[2].longForceN,
                    rrLongN = t.wheels[3].longForceN
                )
            },
            muted = audio.muted,
            tiltEnabled = tiltEnabled,
            isCareerRace = isCareerRace
        )
    }

    private data class GridSlot(val team: TeamEntity?, val isPlayer: Boolean, val slot: Int)

    companion object {
        const val BENCH_DURATION_SEC = 180f
    }
}
