package com.example.ui

import android.app.Activity
import android.content.ComponentCallbacks2
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.PixelCopy
import android.view.FrameMetrics
import android.view.Window
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.game.AppScreen
import com.example.game.CameraMode
import com.example.game.PerfMonitor
import com.example.ui.hud.BenchSummaryDialog
import com.example.ui.hud.PhotoModeOverlay
import com.example.ui.hud.RaceHud
import com.example.ui.hud.ReplayOverlay
import com.example.ui.render.TrackRenderer
import com.example.ui.render.gl.ApexGLRenderer
import com.example.ui.render.gl.ApexGLView
import com.example.ui.render.gl.supportsGlEs3
import com.example.ui.screens.CareerHubScreen
import com.example.ui.screens.CareerViewModel
import com.example.ui.screens.GarageShowroomScreen
import com.example.ui.screens.IntroScreen
import com.example.ui.screens.LoadingScreen
import com.example.ui.screens.NewCareerScreen
import com.example.ui.screens.PauseMenu
import com.example.ui.screens.ResultsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    val replayMode by vm.replayMode.collectAsStateWithLifecycle()
    val benchSummary by vm.engine.benchSummary.collectAsStateWithLifecycle()

    val renderer = remember { TrackRenderer() }
    val view = LocalView.current
    val useGl3 = remember(view.context) { supportsGlEs3(view.context) }
    val glRenderer = remember(useGl3) { if (useGl3) ApexGLRenderer(isShowroom = false) else null }
    val density = LocalDensity.current.density
    val perfTapCornerPx = 64f * density
    val uiScope = rememberCoroutineScope()
    var frameNanos by remember { mutableLongStateOf(0L) }
    var steerLeftHeld by remember { mutableLongStateOf(0L) }
    var steerRightHeld by remember { mutableLongStateOf(0L) }
    var photoYaw by remember { mutableFloatStateOf(0f) }
    var photoPitch by remember { mutableFloatStateOf(0.32f) }
    var photoDist by remember { mutableFloatStateOf(11.5f) }
    var photoSaveStatus by remember { mutableStateOf<String?>(null) }

    val launchUri = remember(view.context) { findActivity(view.context)?.intent?.data }
    val perfRequestedAtLaunch = remember(launchUri) { launchUri?.getQueryParameter("perf") == "1" }
    val benchRequestedAtLaunch = remember(launchUri) { launchUri?.getQueryParameter("bench") == "1" }
    val garageRequestedAtLaunch = remember(launchUri) { launchUri?.getQueryParameter("garage") == "1" }
    var benchLaunchHandled by remember(vm, launchUri) { mutableStateOf(false) }
    var garageLaunchHandled by remember(vm, launchUri) { mutableStateOf(false) }

    LaunchedEffect(vm, perfRequestedAtLaunch) {
        if (perfRequestedAtLaunch) vm.engine.setPerfOverlayVisible(true)
    }
    LaunchedEffect(vm, screen, benchRequestedAtLaunch) {
        if (benchRequestedAtLaunch && !benchLaunchHandled && screen != AppScreen.LOADING) {
            benchLaunchHandled = true
            if (screen != AppScreen.RACING) vm.launchQuickRace()
            vm.startThreeMinBenchmark()
        }
    }
    LaunchedEffect(vm, screen, garageRequestedAtLaunch) {
        if (garageRequestedAtLaunch && !garageLaunchHandled && screen != AppScreen.LOADING) {
            garageLaunchHandled = true
            vm.openShowroom()
        }
    }

    SideEffect {
        if (glRenderer == null) vm.engine.perfMonitor.pixelRatio = 1f
        glRenderer?.let {
            it.engine = vm.engine
            it.photoMode = photoMode
            it.photoYaw = photoYaw
            it.photoPitch = photoPitch
            it.photoDist = photoDist
        }
    }

    DisposableEffect(renderer) {
        onDispose { renderer.dispose() }
    }

    // On the real GL route, Android's window metrics isolate Compose/View measure and draw cost
    // from the separate GLSurfaceView render thread. The 2D fallback keeps the HUD state-push timer.
    DisposableEffect(vm.engine, view, glRenderer) {
        val activity = findActivity(view.context)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || activity == null || glRenderer == null) {
            onDispose { vm.engine.perfMonitor.hudMeasuredByWindowFrames = false }
        } else {
            val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
                val uiNs = metrics.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION) +
                    metrics.getMetric(FrameMetrics.DRAW_DURATION)
                vm.engine.perfMonitor.recordStage(PerfMonitor.PerfStage.HUD_COMPOSE, uiNs)
            }
            vm.engine.perfMonitor.hudMeasuredByWindowFrames = true
            activity.window.addOnFrameMetricsAvailableListener(listener, Handler(Looper.getMainLooper()))
            onDispose {
                activity.window.removeOnFrameMetricsAvailableListener(listener)
                vm.engine.perfMonitor.hudMeasuredByWindowFrames = false
            }
        }
    }

    // 60 fps simulation & Canvas frame pump decoupled from Compose HUD state (10 Hz), honoring 30/60 FPS caps across 60/90/120 Hz panels
    LaunchedEffect(vm.engine) {
        var lastVsyncNs = 0L
        var lastEmitNs = 0L
        var paceAccumNs = 0L
        while (true) {
            withFrameNanos { ns ->
                val vsyncDtNs = if (lastVsyncNs == 0L) 16_666_667L else (ns - lastVsyncNs).coerceAtLeast(1_000_000L)
                lastVsyncNs = ns
                val cap = vm.engine.perfMonitor.effectiveFpsCap
                if (cap == 30 || cap == 60) {
                    val targetNs = if (cap == 30) 33_333_333L else 16_666_667L
                    paceAccumNs += vsyncDtNs
                    if (lastEmitNs != 0L && paceAccumNs < targetNs - 1_500_000L) {
                        return@withFrameNanos
                    }
                    paceAccumNs = (paceAccumNs - targetNs).coerceIn(0L, targetNs)
                } else {
                    paceAccumNs = 0L
                }
                val rawDt = if (lastEmitNs == 0L) 1f / 60f else ((ns - lastEmitNs) / 1_000_000_000f).coerceIn(0.001f, 0.25f)
                lastEmitNs = ns
                vm.engine.tiltSteer = vm.tiltSteering.steerValue
                vm.engine.frameStep(rawDt)
                frameNanos = ns
            }
        }
    }

    // Lifecycle & OS trimMemory hygiene (avoid evicting active Showroom bitmaps on UI_HIDDEN)
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, renderer) {
        val trimCallback = object : ComponentCallbacks2 {
            override fun onConfigurationChanged(newConfig: Configuration) = Unit
            override fun onLowMemory() { renderer.recoverFromTrim() }
            override fun onTrimMemory(level: Int) {
                if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
                    renderer.recoverFromTrim()
                }
            }
        }
        val appCtx = view.context.applicationContext
        appCtx.registerComponentCallbacks(trimCallback)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    vm.tiltSteering.stop()
                    vm.pauseAudio()
                    if (vm.replayMode.value) vm.engine.replay.playbackPaused = true
                    if (vm.screen.value == AppScreen.RACING) vm.pauseRace()
                }
                Lifecycle.Event.ON_RESUME -> {
                    vm.resumeAudio()
                    vm.refreshBatterySaver()
                    if (vm.screen.value == AppScreen.RACING && vm.engine.tiltEnabled && !vm.photoMode.value) {
                        vm.tiltSteering.start()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            appCtx.unregisterComponentCallbacks(trimCallback)
        }
    }

    // Hardware back pauses active race (ignored while PhotoModeOverlay or ReplayOverlay handles back)
    BackHandler(enabled = screen == AppScreen.RACING && !photoMode && !replayMode) { vm.pauseRace() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusable()
            .pointerInput(vm, perfTapCornerPx) {
                var tapCount = 0
                var firstTapMs = 0L
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val up = waitForUpOrCancellation(pass = PointerEventPass.Initial)
                        ?: return@awaitEachGesture
                    val inTopLeftCorner = down.position.x <= perfTapCornerPx && down.position.y <= perfTapCornerPx &&
                        up.position.x <= perfTapCornerPx && up.position.y <= perfTapCornerPx
                    if (inTopLeftCorner && up.uptimeMillis - down.uptimeMillis <= 350L) {
                        if (tapCount == 0 || up.uptimeMillis - firstTapMs > 850L) {
                            tapCount = 1
                            firstTapMs = up.uptimeMillis
                        } else {
                            tapCount++
                        }
                        if (tapCount == 3) {
                            vm.togglePerfOverlay()
                            tapCount = 0
                        }
                    } else {
                        tapCount = 0
                    }
                }
            }
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.F3) {
                    vm.togglePerfOverlay()
                    true
                } else false
            }
    ) {
        // Live hardware-accelerated OpenGL ES 3.0 3D PBR world (with safe 2D Canvas fallback)
        // Skip during LOADING so UI thread never races Dispatchers.Default texture pre-warming.
        if (screen != AppScreen.GARAGE_SHOWROOM && screen != AppScreen.LOADING) {
            if (glRenderer != null) {
                ApexGLView(
                    renderer = glRenderer,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                val leaderCode = hud.leaderboard.firstOrNull()?.code ?: "---"
                LiveTrackCanvas(
                    renderer = renderer,
                    vm = vm,
                    frameNanosProvider = { frameNanos },
                    photoMode = photoMode,
                    photoYaw = photoYaw,
                    photoPitch = photoPitch,
                    photoDist = photoDist,
                    leaderCode = leaderCode,
                    lapNumber = hud.lap,
                    weather = hud.weather
                )
            }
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
                onExit = { vm.exitPhotoMode() },
                saveStatus = photoSaveStatus,
                onSaveSnapshot = {
                    captureSnapshotToGallery(view.context, view, uiScope) { msg ->
                        photoSaveStatus = msg
                        uiScope.launch {
                            delay(2200)
                            if (photoSaveStatus == msg) photoSaveStatus = null
                        }
                    }
                }
            )
        } else if (replayMode) {
            LiveReplayOverlay(vm = vm, frameNanosProvider = { frameNanos })
        } else when (screen) {
            AppScreen.LOADING -> LoadingScreen(progress = progress)

            AppScreen.INTRO -> {
                val pCar = vm.engine.playerCar
                IntroScreen(
                    existingCareer = profile,
                    quality = hud.quality,
                    timeOfDay = hud.timeOfDay,
                    weatherPreset = hud.weather.preset,
                    heroTeamId = pCar.teamId,
                    heroPrimaryArgb = if (vm.engine.customPrimaryArgb != 0L) vm.engine.customPrimaryArgb else pCar.colorArgb,
                    heroSecondaryArgb = if (vm.engine.customSecondaryArgb != 0L) vm.engine.customSecondaryArgb else pCar.accentArgb,
                    heroHelmetArgb = if (vm.engine.customHelmetArgb != 0L) vm.engine.customHelmetArgb else pCar.helmetColorArgb,
                    heroCarNumber = pCar.number,
                    onSelectQuality = { vm.setQuality(it) },
                    onSelectTimeOfDay = { vm.setTimeOfDay(it) },
                    onSelectWeatherPreset = { vm.setWeatherPreset(it) },
                    onContinueCareer = { vm.openCareerHub() },
                    onNewCareer = { vm.openNewCareer() },
                    onQuickRace = { vm.launchQuickRace() },
                    onOpenShowroom = { vm.openShowroom() }
                )
            }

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
                fastHudState = vm.engine.fastHudState,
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
                onAnalogSteer = { value, active ->
                    vm.engine.touchSteer = value
                    vm.engine.touchSteerAnalog = active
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
                onDismissLowerQuality = { vm.dismissLowerQualitySuggestion() },
                benchActive = vm.engine.benchActive,
                benchElapsedSec = vm.engine.benchElapsedSec,
                onCancelBenchmark = { vm.cancelBenchmark() }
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
                },
                fpsLimit = hud.perf.fpsLimit,
                batterySaverActive = hud.perf.batterySaverActive,
                onCycleFpsLimit = { vm.cycleFpsLimit() },
                handlingPreset = hud.handlingPreset,
                steerControlMode = hud.steerControlMode,
                onCycleHandlingPreset = { vm.cycleHandlingPreset() },
                onCycleSteerControlMode = { vm.cycleSteerControlMode() },
                onStartBenchmark = { vm.startThreeMinBenchmark() }
            )

            AppScreen.RESULTS -> ResultsScreen(
                circuitName = hud.circuitName,
                leaderboard = hud.leaderboard,
                fastestLapHolderId = hud.fastestLapHolderId,
                isCareerRace = hud.isCareerRace,
                payout = lastPayout,
                onRaceAgain = if (hud.isCareerRace) null else { { vm.restartCurrentRace() } },
                onContinueToPaddock = {
                    if (hud.isCareerRace) vm.openCareerHub() else vm.returnToIntro()
                },
                onWatchReplay = if (vm.engine.replay.frameCount >= 2) { { vm.enterReplay() } } else null
            )
        }

        benchSummary?.let { summary ->
            BenchSummaryDialog(
                summary = summary,
                onDismiss = { vm.clearBenchSummary() }
            )
        }
    }
}

@Composable
private fun LiveTrackCanvas(
    renderer: TrackRenderer,
    vm: CareerViewModel,
    frameNanosProvider: () -> Long,
    photoMode: Boolean,
    photoYaw: Float,
    photoPitch: Float,
    photoDist: Float,
    leaderCode: String,
    lapNumber: Int,
    weather: com.example.game.WeatherSnapshot
) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val timeSec = frameNanosProvider() / 1_000_000_000f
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
            leaderCode = leaderCode,
            lapNumber = lapNumber,
            perfMonitor = eng.perfMonitor,
            weather = weather,
            impactFlash = eng.impactFlash,
            fovPunch = eng.cinematicFovPunch
        )
    }
}

@Composable
private fun LiveReplayOverlay(
    vm: CareerViewModel,
    frameNanosProvider: () -> Long
) {
    val tick = frameNanosProvider()
    val r = vm.engine.replay
    if (tick >= 0L) {
        ReplayOverlay(
            camStyle = r.camStyle,
            paused = r.playbackPaused,
            speed = r.playbackSpeed,
            progress = r.playbackProgress,
            onTogglePause = { vm.toggleReplayPause() },
            onCycleSpeed = { vm.cycleReplaySpeed() },
            onCycleCamStyle = { vm.cycleReplayCamStyle() },
            onSeek = { vm.seekReplay(it) },
            onExit = { vm.exitReplay() }
        )
    }
}

private fun findActivity(context: Context): Activity? {
    var ctx: Context? = context
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/**
 * Zero-permission Play-compliant snapshot capture into Pictures/ApexGP via MediaStore (API 29+).
 */
private fun captureSnapshotToGallery(
    context: Context,
    view: android.view.View,
    scope: kotlinx.coroutines.CoroutineScope,
    onResult: (String) -> Unit
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
        onResult("API 29+ REQUIRED")
        return
    }
    val activity = findActivity(context)
    val window = activity?.window
    if (window == null || view.width <= 0 || view.height <= 0) {
        onResult("SAVE UNAVAILABLE")
        return
    }
    val appContext = context.applicationContext
    val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
    try {
        PixelCopy.request(
            window,
            bitmap,
            { copyResult ->
                if (copyResult != PixelCopy.SUCCESS) {
                    bitmap.recycle()
                    onResult("CAPTURE FAILED")
                    return@request
                }
                scope.launch {
                    val saved = withContext(Dispatchers.IO) {
                        var uri: android.net.Uri? = null
                        val resolver = appContext.contentResolver
                        try {
                            val values = ContentValues().apply {
                                put(MediaStore.Images.Media.DISPLAY_NAME, "apex_gp_${System.currentTimeMillis()}.jpg")
                                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/ApexGP")
                                put(MediaStore.Images.Media.IS_PENDING, 1)
                            }
                            uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                            if (uri == null) return@withContext false
                            val ok = resolver.openOutputStream(uri)?.use { out ->
                                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                            } ?: false
                            if (ok) {
                                values.clear()
                                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                                resolver.update(uri, values, null, null)
                            } else {
                                resolver.delete(uri, null, null)
                            }
                            ok
                        } catch (_: Exception) {
                            uri?.let { runCatching { resolver.delete(it, null, null) } }
                            false
                        } finally {
                            bitmap.recycle()
                        }
                    }
                    onResult(if (saved) "SAVED TO GALLERY" else "SAVE FAILED")
                }
            },
            Handler(Looper.getMainLooper())
        )
    } catch (_: Exception) {
        bitmap.recycle()
        onResult("SAVE FAILED")
    }
}
