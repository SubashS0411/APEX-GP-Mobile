package com.example.game.vehicle

import com.example.game.GameConfig
import com.example.game.InputState
import com.example.game.SurfaceType
import com.example.career.UpgradeModifiers

/**
 * Per-car physics, interpolation, upgrade modifiers, and race timing state.
 * Shared identically between player and all 3 AI opponents.
 */
class Vehicle(
    val id: String,              // "player" or teamId
    val code: String,
    val name: String,
    val teamId: String,
    val number: Int,
    var colorArgb: Long,
    var accentArgb: Long,
    val isPlayer: Boolean,
    val baseAiPace: Float = 1f,
    val upgrades: UpgradeModifiers = UpgradeModifiers(),
    val aiLaneSeed: Float = 0f,
    var helmetColorArgb: Long = 0L
) {
    // Transform & velocity
    var x = 0f; var y = 0f; var z = 0f; var heading = 0f
    var prevX = 0f; var prevY = 0f; var prevZ = 0f; var prevHeading = 0f
    var vx = 0f; var vz = 0f
    var forwardSpeed = 0f; var lateralSpeed = 0f; var speed = 0f
    var angularVel = 0f

    // Controls & dynamic state
    val input = InputState()
    var steerAngle = 0f
    var throttleSmoothed = 0f
    var isBraking = false
    var isDrifting = false
    var drsActive = false
    var gear = 1
    var rpm = GameConfig.RPM_IDLE
    var rpmFraction = 0f
    var boostEnergy = 1f
    var boosting = false
    var surface = SurfaceType.ASPHALT
    var surfaceShake = 0f
    var offTrack = false
    var wrongWay = false
    var wheelSpin = 0f
    var bodyPitch = 0f
    var bodyRoll = 0f
    var slopePitchRad = 0f
    var suspCompressionF = 0f
    var suspCompressionR = 0f
    var dirtyAirFactor = 0f
    var aquaplaneFactor = 0f
    var brakeTemp = 0.12f
    var windPushLat = 0f
    var steerSmoothed = 0f
    var shiftCooldownSec = 0f
    var slipstreamActive = false
    var lockupFront = false
    var lockupRear = false
    var surfaceDisturbanceY = 0f
    var lastLongAccel = 0f
    var lastLatAccel = 0f
    // Visual-only exhaust backfire & shift flame state (zero physics effect)
    var prevGearVisual = 1
    var prevRpmFracVisual = 0f
    var exhaustFlash = 0f
    var exhaustIsBlue = false
    var revPopCooldownSec = 0f
    val telemetry = com.example.game.PhysicsTelemetry()

    // Track progress & race timing
    var trackIndex = 0
    var trackT = 0f
    var trackS = 0f
    var lateralOffset = 0f
    var lap = 1
    var totalProgress = 0f
    var checkpointMask = 0
    var lastCheckpoint = 0
    var currentLapStartSec = 0f
    var lastLapSec = 0f
    var bestLapSec = 0f
    val lapTimes = ArrayList<Float>(GameConfig.TOTAL_LAPS)
    var finishTimeSec = 0f
    var finished = false
    var position = 1
    var gapSeconds = 0f

    // Tyre compound, wear & pit-stop state
    var tyreCompound = com.example.game.TyreCompound.SLICK
    var tyreWear = 0f
    var pitState = com.example.game.PitState.ON_TRACK
    var pitTimerSec = 0f
    var pitTargetCompound = com.example.game.TyreCompound.SLICK
    var pitCompoundManuallySelected = false
    var pitStopsCompleted = 0

    // AI recovery, avoidance & pit strategy
    var aiStuckTimer = 0f
    var aiBlendedLat = 0f
    var aiMistakeTimer = 0f
    var aiMistakeBias = 0f
    var aiWantsPit = false
    var aiPitDelaySec = 0f

    fun savePrev() {
        prevX = x; prevY = y; prevZ = z; prevHeading = heading
    }

    fun interpX(a: Float) = prevX + (x - prevX) * a
    fun interpY(a: Float) = prevY + (y - prevY) * a
    fun interpZ(a: Float) = prevZ + (z - prevZ) * a
    fun interpHeading(a: Float): Float {
        var d = heading - prevHeading
        while (d > Math.PI) d -= (2.0 * Math.PI).toFloat()
        while (d < -Math.PI) d += (2.0 * Math.PI).toFloat()
        return prevHeading + d * a
    }
}
