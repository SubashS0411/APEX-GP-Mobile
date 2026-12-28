package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.game.AppScreen
import com.example.game.CameraMode
import com.example.ui.hud.PhotoModeOverlay
import com.example.ui.hud.RaceHud
import com.example.ui.render.TrackRenderer
import com.example.ui.screens.CareerHubScreen
import com.example.ui.screens.CareerViewModel
import com.example.ui.screens.GarageShowroomScreen
import com.example.ui.screens.IntroScreen
import com.example.ui.screens.LoadingScreen
import com.example.ui.screens.NewCareerScreen
import com.example.ui.screens.PauseMenu
import com.example.ui.screens.ResultsScreen
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun AppRoot(vm: CareerViewModel = viewModel()) {
    val screen by vm.screen.collectAsStateWithLifecycle()
    val progress by vm.loadingProgress.collectAsStateWithLifecycle()
    val hud by vm.engine.hudState.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    val teams by vm.teams.collectAsStateWithLifecycle()
    val contracts by vm.contracts.collectAsStateWithLifecycle()
    val standings by vm.standings.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val careerTab by vm.careerTab.collectAsStateWithLifecycle()
    val lastPayout by vm.lastPayout.collectAsStateWithLifecycle()
    val negMessage by vm.negotiationMessage.collectAsStateWithLifecycle()
    val statusToast by vm.statusToast.collectAsStateWithLifecycle()
    val photoMode by vm.photoMode.collectAsStateWithLifecycle()

    val renderer = remember { TrackRenderer() }
    var frameNanos by remember { mutableLongStateOf(0L) }
    var steerLeftHeld by remember { mutableLongStateOf(0L) }
    var steerRightHeld by remember { mutableLongStateOf(0L) }
    var photoYaw by remember { mutableFloatStateOf(0f) }
    var photoPitch by remember { mutableFloatStateOf(0.32f) }
    var photoDist by remember { mutableFloatStateOf(11.5f) }

    DisposableEffect(renderer) {
        onDispose { renderer.dispose() }
    }

    // 60+ fps simulation & Canvas frame pump decoupled from Compose HUD state (12 Hz)
    LaunchedEffect(vm.engine) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { ns ->
                val dt = if (lastNs == 0L) 1f / 60f else ((ns - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNs = ns
                vm.engine.tiltSteer = vm.tiltSteering.steerValue
                vm.engine.frameStep(dt)
                frameNanos = ns
            }
        }
    }

    // Lifecycle hygiene: pause engine & stop tilt sensor on background
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    vm.tiltSteering.stop()
                    if (vm.screen.value == AppScreen.RACING) vm.pauseRace()
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (vm.screen.value == AppScreen.RACING && vm.engine.tiltEnabled) {
                        vm.tiltSteering.start()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Hardware back pauses active race (ignored while PhotoModeOverlay handles back)
    BackHandler(enabled = screen == AppScreen.RACING && !photoMode) { vm.pauseRace() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.F3) {
                    vm.togglePerfOverlay()
                    true
                } else false
            }
    ) {
        // Live 3D-projected procedural track behind Intro, Career Hub, Racing, Paused & Results (skipped inside Showroom)
        if (screen != AppScreen.GARAGE_SHOWROOM) Canvas(modifier = Modifier.fillMaxSize()) {
            val timeSec = (frameNanos / 1_000_000_000f)
            val eng = vm.engine
            val pCar = eng.playerCar
            val useCamX: Float
            val useCamY: Float
            val useCamZ: Float
            val useHeading: Float
            val useShake: Float
            val useMode: CameraMode
            if (photoMode) {
                val baseAngle = pCar.heading + photoYaw
                val horizDist = photoDist * cos(photoPitch)
                useCamX = pCar.x - sin(baseAngle) * horizDist
                useCamY = pCar.y + 1.4f + photoDist * sin(photoPitch)
                useCamZ = pCar.z - cos(baseAngle) * horizDist
                useHeading = atan2(pCar.x - useCamX, pCar.z - useCamZ)
                useShake = 0f
                useMode = CameraMode.CHASE
            } else {
                useCamX = eng.camX
                useCamY = eng.camY
                useCamZ = eng.camZ
                useHeading = eng.camHeading
                useShake = eng.camShake
                useMode = eng.cameraMode
            }
            renderer.draw(
                scope = this,
                track = eng.track,
                cars = eng.cars,
                player = pCar,
                particles = eng.particles,
                camX = useCamX,
                camY = useCamY,
                camZ = useCamZ,
                camHeading = useHeading,
                camShake = useShake,
                camHintIndex = eng.camTrackIndex,
                alpha = eng.alpha,
                cameraMode = useMode,
                quality = eng.quality,
                timeOfDay = eng.timeOfDayPreset,
                phase = eng.phase,
                lights = eng.countdownLights,
                timeSec = timeSec,
                leaderCode = hud.leaderboard.firstOrNull()?.code ?: "---",
                lapNumber = hud.lap,
                perfMonitor = eng.perfMonitor,
                weather = hud.weather,
                impactFlash = eng.impactFlash
            )
        }

        if (photoMode) {
            PhotoModeOverlay(
                timeOfDay = hud.timeOfDay,
                quality = hud.quality,
                distance = photoDist,
                onOrbitDrag = { dx, dy ->
                    photoYaw -= dx * 0.0085f
                    photoPitch = (photoPitch + dy * 0.0055f).coerceIn(0.15f, 1.05f)
                },
                onZoomDelta = { delta ->
                    photoDist = (photoDist + delta).coerceIn(5.5f, 26f)
                },
                onResetView = {
                    photoYaw = 0f
                    photoPitch = 0.32f
                    photoDist = 11.5f
                },
                onCycleTimeOfDay = { vm.cycleTimeOfDay() },
                onCycleQuality = { vm.cycleQuality() },
                onExit = { vm.exitPhotoMode() }
            )
        } else when (screen) {
            AppScreen.LOADING -> LoadingScreen(progress = progress)

            AppScreen.INTRO -> IntroScreen(
                existingCareer = profile,
                quality = hud.quality,
                timeOfDay = hud.timeOfDay,
                weatherPreset = hud.weather.preset,
                onSelectQuality = { vm.setQuality(it) },
                onSelectTimeOfDay = { vm.setTimeOfDay(it) },
                onSelectWeatherPreset = { vm.setWeatherPreset(it) },
                onContinueCareer = { vm.openCareerHub() },
                onNewCareer = { vm.openNewCareer() },
                onQuickRace = { vm.launchQuickRace() },
                onOpenShowroom = { vm.openShowroom() }
            )

            AppScreen.NEW_CAREER -> NewCareerScreen(
                onBack = { vm.returnToIntro() },
                onConfirm = { name, code, helmetColor, teamId, primaryColor, secondaryColor ->
                    vm.createCareer(name, code, helmetColor, teamId, primaryColor, secondaryColor)
                }
            )

            AppScreen.CAREER_HUB -> {
                val p = profile
                if (p != null) {
                    CareerHubScreen(
                        profile = p,
                        teams = teams,
                        contracts = contracts,
                        standings = standings,
                        results = results,
                        activeTab = careerTab,
                        statusToast = statusToast,
                        negotiationMessage = negMessage,
                        onSelectTab = { vm.selectTab(it) },
                        onBackToIntro = { vm.returnToIntro() },
                        onRaceNow = { round -> vm.launchCareerRace(round) },
                        onStartNextSeason = { vm.startNextSeason() },
                        onPreviewCircuit = { circuit -> vm.engine.previewCircuit(circuit) },
                        onUpgrade = { dept -> vm.purchaseUpgrade(dept) },
                        onNegotiate = { id, sal, bonus, len -> vm.negotiateContract(id, sal, bonus, len) },
                        onAcceptDirect = { id -> vm.acceptContractDirectly(id) },
                        onClearNegMsg = { vm.clearNegotiationMessage() },
                        onOpenShowroom = { vm.openShowroom() }
                    )
                }
            }

            AppScreen.GARAGE_SHOWROOM -> GarageShowroomScreen(
                initialTeamId = profile?.activeTeamId ?: "velo",
                initialQuality = hud.quality,
                onSelectQuality = { vm.setQuality(it) },
                onBack = { vm.exitShowroom() }
            )

            AppScreen.RACING -> RaceHud(
                hud = hud,
                track = vm.engine.track,
                cars = vm.engine.cars,
                onSteerLeft = { held ->
                    steerLeftHeld = if (held) 1L else 0L
                    vm.engine.touchSteer = (steerRightHeld - steerLeftHeld).toFloat()
                },
                onSteerRight = { held ->
                    steerRightHeld = if (held) 1L else 0L
                    vm.engine.touchSteer = (steerRightHeld - steerLeftHeld).toFloat()
                },
                onThrottle = { held -> vm.engine.touchThrottle = if (held) 1f else 0f },
                onBrake = { held -> vm.engine.touchBrake = if (held) 1f else 0f },
                onHandbrake = { held -> vm.engine.touchHandbrake = held },
                onBoost = { held -> vm.engine.touchBoost = held },
                onToggleAutoThrottle = { vm.toggleAutoThrottle() },
                onSelectPitCompound = { vm.selectPitCompound(it) },
                onCycleCamera = { vm.engine.cycleCamera() },
                onResetTrack = { vm.engine.resetPlayerToTrack() },
                onToggleMute = { vm.engine.toggleMute() },
                onPause = { vm.pauseRace() },
                onOpenPhotoMode = {
                    photoYaw = 0f; photoPitch = 0.32f; photoDist = 11.5f
                    vm.enterPhotoMode()
                },
                onTogglePerfOverlay = { vm.togglePerfOverlay() },
                onAcceptLowerQuality = { vm.setQuality(it) },
                onDismissLowerQuality = { vm.dismissLowerQualitySuggestion() }
            )

            AppScreen.PAUSED -> PauseMenu(
                cameraMode = hud.cameraMode,
                quality = hud.quality,
                assistLevel = hud.assistLevel,
                autoThrottle = hud.autoThrottle,
                muted = hud.muted,
                showPerfOverlay = hud.showPerfOverlay,
                tiltEnabled = hud.tiltEnabled,
                tiltSupported = vm.tiltSteering.isSupported,
                onResume = { vm.resumeRace() },
                onRestart = { vm.restartCurrentRace() },
                onExit = {
                    if (vm.engine.isCareerRace) vm.openCareerHub() else vm.returnToIntro()
                },
                onCycleCamera = { vm.engine.cycleCamera() },
                onSelectQuality = { vm.setQuality(it) },
                onSelectAssist = { vm.setAssistLevel(it) },
                onToggleAutoThrottle = { vm.toggleAutoThrottle() },
                onToggleMute = { vm.engine.toggleMute() },
                onTogglePerfOverlay = { vm.togglePerfOverlay() },
                onToggleTilt = { vm.toggleTilt() },
                onOpenPhotoMode = {
                    photoYaw = 0f; photoPitch = 0.32f; photoDist = 11.5f
                    vm.enterPhotoMode()
                }
            )

            AppScreen.RESULTS -> ResultsScreen(
                circuitName = hud.circuitName,
                leaderboard = hud.leaderboard,
                fastestLapHolderId = hud.fastestLapHolderId,
                isCareerRace = hud.isCareerRace,
                payout = lastPayout,
                onRaceAgain = { vm.restartCurrentRace() },
                onContinueToPaddock = {
                    if (hud.isCareerRace) vm.openCareerHub() else vm.returnToIntro()
                }
            )
        }
    }
}
