package com.example.game

import androidx.compose.runtime.Immutable

enum class AppScreen { LOADING, INTRO, NEW_CAREER, CAREER_HUB, GARAGE_SHOWROOM, RACING, PAUSED, RESULTS }

enum class CareerTab(val label: String) {
    OVERVIEW("PADDOCK"),
    CALENDAR("CALENDAR"),
    GARAGE("R&D"),
    CONTRACTS("CONTRACTS")
}

enum class RacePhase { COUNTDOWN, GO, RACING, FINISHED }

enum class CameraMode(val label: String) {
    CHASE("CHASE"),
    HIGH_CHASE("HIGH"),
    TV_POD("TV POD"),
    COCKPIT("BONNET")
}

enum class TimeOfDayPreset(val label: String) {
    AUTO("AUTO"),
    MIDDAY("MIDDAY"),
    GOLDEN_HOUR("GOLDEN"),
    SUNSET("SUNSET"),
    NIGHT("NIGHT")
}

enum class WeatherPreset(val label: String) {
    DYNAMIC("DYNAMIC"),
    DRY("DRY"),
    WET("WET")
}

enum class WeatherCondition(val label: String) {
    DRY("DRY"),
    LIGHT_RAIN("LIGHT RAIN"),
    HEAVY_RAIN("HEAVY RAIN"),
    DRYING("DRYING")
}

enum class TyreCompound(val shortCode: String, val label: String, val colorArgb: Long) {
    SLICK("S", "SLICK", 0xFFFF2A2AL),
    INTERMEDIATE("I", "INTER", 0xFF22C55EL)
}

enum class PitState {
    ON_TRACK,
    IN_LANE,
    BOXED,
    EXITING
}

enum class AssistLevel(val label: String, val gripHelp: Float, val stabilityHelp: Float, val brakeAssist: Boolean) {
    EASY("EASY", 1.08f, 1.25f, true),
    MEDIUM("MED", 1.02f, 1.05f, false),
    PRO("PRO", 1.00f, 1.00f, false)
}

enum class GraphicsQuality(
    val label: String,
    val aheadSegments: Int,
    val behindSegments: Int,
    val shadowMode: Int,        // 0 = contact blob, 1 = offset soft, 2 = layered directional soft
    val postFxEnabled: Boolean,
    val filmGrain: Boolean,
    val chromaticBoost: Boolean,
    val crowdDensity: Int,      // rows per grandstand
    val treeStride: Int,        // 1 = all, 2 = half, 3 = sparse
    val maxParticles: Int,
    val maxSkids: Int,
    val lodCarDistance: Float,
    val cloudCount: Int,
    val birdCount: Int,
    val drawAsphaltDetails: Boolean,
    val drawHorizonCity: Boolean,
    val drawHeatHaze: Boolean
) {
    LOW(
        label = "LOW", aheadSegments = 64, behindSegments = 8, shadowMode = 0,
        postFxEnabled = false, filmGrain = false, chromaticBoost = false,
        crowdDensity = 1, treeStride = 3, maxParticles = 48, maxSkids = 45,
        lodCarDistance = 42f, cloudCount = 3, birdCount = 0,
        drawAsphaltDetails = false, drawHorizonCity = false, drawHeatHaze = false
    ),
    MEDIUM(
        label = "MEDIUM", aheadSegments = 82, behindSegments = 10, shadowMode = 1,
        postFxEnabled = false, filmGrain = false, chromaticBoost = false,
        crowdDensity = 2, treeStride = 2, maxParticles = 84, maxSkids = 90,
        lodCarDistance = 68f, cloudCount = 5, birdCount = 2,
        drawAsphaltDetails = true, drawHorizonCity = true, drawHeatHaze = false
    ),
    HIGH(
        label = "HIGH", aheadSegments = 98, behindSegments = 12, shadowMode = 2,
        postFxEnabled = true, filmGrain = false, chromaticBoost = true,
        crowdDensity = 4, treeStride = 1, maxParticles = 125, maxSkids = 140,
        lodCarDistance = 95f, cloudCount = 7, birdCount = 4,
        drawAsphaltDetails = true, drawHorizonCity = true, drawHeatHaze = true
    ),
    ULTRA(
        label = "ULTRA", aheadSegments = 118, behindSegments = 14, shadowMode = 2,
        postFxEnabled = true, filmGrain = true, chromaticBoost = true,
        crowdDensity = 5, treeStride = 1, maxParticles = 160, maxSkids = 210,
        lodCarDistance = 140f, cloudCount = 10, birdCount = 6,
        drawAsphaltDetails = true, drawHorizonCity = true, drawHeatHaze = true
    );

    fun lowerTier(): GraphicsQuality? = when (this) {
        ULTRA -> HIGH
        HIGH -> MEDIUM
        MEDIUM -> LOW
        LOW -> null
    }
}

enum class SurfaceType { ASPHALT, KERB, GRASS, GRAVEL, PIT_LANE }

@Immutable
data class AtmosphereProfile(
    val skyTopArgb: Long,
    val skyBottomArgb: Long,
    val fogArgb: Long,
    val fogAlpha: Float,
    val hillFarArgb: Long,
    val hillNearArgb: Long,
    val groundArgb: Long,
    val groundStripeArgb: Long,
    val asphaltAArgb: Long,
    val asphaltBArgb: Long,
    val sunColorArgb: Long,
    val sunPosY: Float,
    val sunFlareAlpha: Float,
    val isNight: Boolean,
    val floodlightsOn: Boolean,
    val exposureOverlayArgb: Long,
    val starAlpha: Float,
    val cloudArgb: Long,
    val shadowDirX: Float,
    val shadowAlpha: Float
)

@Immutable
data class CircuitTheme(
    val skyTopArgb: Long,
    val skyBottomArgb: Long,
    val hillFarArgb: Long,
    val hillNearArgb: Long,
    val groundArgb: Long,
    val asphaltAArgb: Long,
    val asphaltBArgb: Long,
    val kerbAArgb: Long,
    val kerbBArgb: Long,
    val sunColorArgb: Long,
    val sunPosY: Float,
    val isNight: Boolean,
    val sponsorColors: List<Long>
)

@Immutable
data class CircuitDefinition(
    val id: String,
    val round: Int,
    val name: String,
    val location: String,
    val styleTag: String,
    val ctrlX: FloatArray,
    val ctrlY: FloatArray,
    val ctrlZ: FloatArray,
    val theme: CircuitTheme
)

enum class FpsLimit(val label: String, val targetFps: Int) {
    AUTO("AUTO", 60),
    CAP_30("30 FPS", 30),
    LOCK_60("60 FPS", 60)
}

@Immutable
data class PerfSnapshot(
    val fps: Int = 60,
    val drawOps: Int = 0,
    val triangles: Int = 0,
    val activeParticles: Int = 0,
    val dynamicScale: Float = 1.0f,
    val textureMemoryBytes: Long = 0L,
    val envMapSize: Int = 256,
    val autoDetectedQuality: GraphicsQuality? = null,
    val suggestedLowerQuality: GraphicsQuality? = null,
    val effectiveFpsCap: Int = 60,
    val batterySaverActive: Boolean = false,
    val thermalStepDown: Boolean = false,
    val fpsLimit: FpsLimit = FpsLimit.AUTO
)

@Immutable
data class WeatherSnapshot(
    val preset: WeatherPreset = WeatherPreset.DYNAMIC,
    val condition: WeatherCondition = WeatherCondition.DRY,
    val rainIntensity: Float = 0f,
    val wetness: Float = 0f,
    val forecastText: String = "CLEAR",
    val recommendedCompound: TyreCompound = TyreCompound.SLICK
)

@Immutable
data class DriverRaceStanding(
    val id: String,              // "player" or teamId
    val code: String,
    val name: String,
    val teamId: String,
    val colorArgb: Long,
    val accentArgb: Long,
    val number: Int,
    val position: Int,
    val isPlayer: Boolean,
    val gapSeconds: Float,
    val lap: Int,
    val finished: Boolean,
    val totalTimeSec: Float,
    val bestLapSec: Float,
    val lapTimes: List<Float>,
    val tyreCompound: TyreCompound = TyreCompound.SLICK,
    val inPit: Boolean = false,
    val pitStops: Int = 0
)

@Immutable
data class HudSnapshot(
    val phase: RacePhase = RacePhase.COUNTDOWN,
    val countdownLights: Int = 0, // 0..5 red, -1 GO
    val raceTimeSec: Float = 0f,
    val position: Int = 4,
    val lap: Int = 1,
    val totalLaps: Int = GameConfig.TOTAL_LAPS,
    val speedKmh: Int = 0,
    val gear: Int = 1,
    val rpmFraction: Float = 0f,
    val boostEnergy: Float = 1f,
    val boosting: Boolean = false,
    val handbrake: Boolean = false,
    val drsActive: Boolean = false,
    val currentLapSec: Float = 0f,
    val lastLapSec: Float = 0f,
    val bestLapSec: Float = 0f,
    val lapDeltaSec: Float = 0f,
    val wrongWay: Boolean = false,
    val offTrack: Boolean = false,
    val centerBanner: String? = null,
    val centerBannerPurple: Boolean = false,
    val leaderboard: List<DriverRaceStanding> = emptyList(),
    val fastestLapHolderId: String = "",
    val fastestLapSec: Float = 0f,
    val circuitName: String = "",
    val cameraMode: CameraMode = CameraMode.CHASE,
    val quality: GraphicsQuality = GraphicsQuality.HIGH,
    val timeOfDay: TimeOfDayPreset = TimeOfDayPreset.AUTO,
    val weather: WeatherSnapshot = WeatherSnapshot(),
    val assistLevel: AssistLevel = AssistLevel.EASY,
    val autoThrottle: Boolean = false,
    val tyreCompound: TyreCompound = TyreCompound.SLICK,
    val tyreWear: Float = 0f,
    val pitState: PitState = PitState.ON_TRACK,
    val pitTimerSec: Float = 0f,
    val pitTargetCompound: TyreCompound = TyreCompound.SLICK,
    val boxRecommended: Boolean = false,
    val showPerfOverlay: Boolean = false,
    val perf: PerfSnapshot = PerfSnapshot(),
    val muted: Boolean = false,
    val tiltEnabled: Boolean = false,
    val isCareerRace: Boolean = true
)

data class InputState(
    var steer: Float = 0f,
    var throttle: Float = 0f,
    var brake: Float = 0f,
    var handbrake: Boolean = false,
    var boost: Boolean = false
) {
    fun clear() {
        steer = 0f
        throttle = 0f
        brake = 0f
        handbrake = false
        boost = false
    }
}
