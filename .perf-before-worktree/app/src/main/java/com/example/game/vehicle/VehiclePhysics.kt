package com.example.game.vehicle

import com.example.game.AssistLevel
import com.example.game.GameConfig
import com.example.game.HandlingPreset
import com.example.game.PitLaneSystem
import com.example.game.PitState
import com.example.game.RacePhase
import com.example.game.SurfaceType
import com.example.game.TyreCompound
import com.example.game.track.TrackGenerator
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin 120 Hz 4-wheel rigid-body vehicle physics model:
 * - Static + aero downforce + longitudinal & lateral weight transfer
 * - Simplified Pacejka Magic Formula tyres with load sensitivity & combined-slip friction ellipse
 * - Low-speed kinematic blend below 5 m/s (eliminates singularities)
 * - 8-speed gearbox with shift hysteresis, torque curve, rev limiter, RWD traction, ERS torque & engine braking
 * - Per-wheel surface lookup with smooth edge blending (Asphalt, Kerb, Runoff, Grass, Gravel, Sand, Pit Lane)
 * - Digital attack/release steering smoothing, analog deadzone + response curve, self-aligning return & counter-steer assist
 * - Easy / Medium / Pro driving assists + Arcade / Balanced / Sim presets
 * - Impulse-based swept wall collisions & OBB car-to-car contacts with yaw torque
 * - Fully deterministic (zero randomness) and zero per-tick allocations
 */
object VehiclePhysics {

    /** Active surface parameters struct reused internally without allocating per frame. */
    private val wheelSurfaceOffsetsX = floatArrayOf(-GameConfig.HALF_TRACK, GameConfig.HALF_TRACK, -GameConfig.HALF_TRACK, GameConfig.HALF_TRACK)
    private val wheelSurfaceOffsetsZ = floatArrayOf(GameConfig.FRONT_AXLE_DIST, GameConfig.FRONT_AXLE_DIST, -GameConfig.REAR_AXLE_DIST, -GameConfig.REAR_AXLE_DIST)
    private val wLoads = FloatArray(4)
    private val wGrip = FloatArray(4)
    private val wRoll = FloatArray(4)
    private val wWet = FloatArray(4)
    private val wFy = FloatArray(4)
    private val wFx = FloatArray(4)
    private val wAlpha = FloatArray(4)
    private val wSlipR = FloatArray(4)

    /** Pure function returning theoretical maximum lateral acceleration (m/s²) on dry asphalt for AI & tests. */
    fun maxLateralAccelAtSpeed(
        speedMs: Float,
        preset: HandlingPreset = HandlingPreset.BALANCED,
        wetness: Float = 0f,
        compound: TyreCompound = TyreCompound.SLICK
    ): Float {
        val v = max(0f, speedMs)
        val staticFz = GameConfig.CAR_MASS_KG * GameConfig.GRAVITY
        val aeroFz = GameConfig.AERO_DOWNFORCE_COEFF * preset.downforceMult * v * v
        val totalFz = staticFz + aeroFz
        val avgWheelFz = totalFz * 0.25f
        val loadSens = (1f - GameConfig.TYRE_LOAD_SENS * (avgWheelFz - 2200f)).coerceIn(0.76f, 1.08f)
        val compoundMult = PitLaneSystem.tyreGripMultiplier(compound, wetness, 0f)
        val mu = GameConfig.TYRE_MU_DRY * preset.gripMult * loadSens * compoundMult
        return (totalFz * mu / GameConfig.CAR_MASS_KG).coerceIn(8f, 48f)
    }

    fun step(
        car: Vehicle,
        track: TrackGenerator,
        phase: RacePhase,
        dt: Float,
        wetness: Float = 0f,
        assist: AssistLevel = AssistLevel.EASY,
        preset: HandlingPreset = HandlingPreset.BALANCED,
        cars: List<Vehicle>? = null,
        airDensity: Float = GameConfig.AIR_DENSITY,
        trackTempC: Float = 36f,
        rubberLevel: Float = 0.40f,
        racingLineWetness: Float = wetness,
        windSpeedMs: Float = 0f,
        windDirRad: Float = 0f
    ) {
        if (phase == RacePhase.COUNTDOWN || car.pitState == PitState.BOXED) {
            car.vx = 0f; car.vz = 0f; car.forwardSpeed = 0f; car.lateralSpeed = 0f; car.speed = 0f
            car.angularVel = 0f; car.lastLongAccel = 0f; car.lastLatAccel = 0f
            car.throttleSmoothed = car.input.throttle.coerceIn(0f, 1f)
            car.rpm = GameConfig.RPM_IDLE + car.throttleSmoothed * (if (car.pitState == PitState.BOXED) 3800f else 6800f)
            car.rpmFraction = ((car.rpm - GameConfig.RPM_IDLE) / (GameConfig.RPM_MAX - GameConfig.RPM_IDLE)).coerceIn(0f, 1f)
            car.gear = 1; car.boosting = false; car.isDrifting = false; car.drsActive = false
            car.lockupFront = false; car.lockupRear = false
            car.dirtyAirFactor = 0f; car.aquaplaneFactor = 0f; car.windPushLat = 0f
            car.brakeTemp = (car.brakeTemp - 0.08f * dt).coerceAtLeast(0.08f)
            updateTelemetryZeroed(car)
            return
        }

        val safeDt = dt.coerceIn(1f / 240f, 1f / 30f)
        val up = car.upgrades
        val mass = GameConfig.CAR_MASS_KG
        val invMass = 1f / mass
        val invIzz = 1f / GameConfig.YAW_INERTIA_KGM2
        val sinH = sin(car.heading)
        val cosH = cos(car.heading)

        // Transform world velocity into car local frame (+fwd = nose, +lat = right)
        var fwd = car.vx * sinH + car.vz * cosH
        var lat = car.vx * cosH - car.vz * sinH
        var yaw = car.angularVel
        val speedAbs = hypot(fwd.toDouble(), lat.toDouble()).toFloat()

        // Slipstream tow (drag reduction) + dirty-air turbulent wake (front downforce loss)
        var slipstreamBonus = 0f
        var dirtyAir = 0f
        car.slipstreamActive = false
        if (cars != null && speedAbs > 30f) {
            val tLen = track.totalLength
            for (i in cars.indices) {
                val other = cars[i]
                if (other === car || other.pitState == PitState.BOXED) continue
                var ds = other.trackS - car.trackS
                if (ds < -tLen * 0.5f) ds += tLen
                if (ds > tLen * 0.5f) ds -= tLen
                val latDiff = abs(other.lateralOffset - car.lateralOffset)
                if (ds in 5f..GameConfig.SLIPSTREAM_MAX_DIST && latDiff < 2.6f) {
                    val frac = 1f - (ds / GameConfig.SLIPSTREAM_MAX_DIST)
                    slipstreamBonus = max(slipstreamBonus, GameConfig.SLIPSTREAM_DRAG_REDUCTION * frac)
                    car.slipstreamActive = true
                }
                if (ds in 4f..24f && latDiff < 2.4f) {
                    val wakeFrac = (1f - (ds - 4f) / 20f).coerceIn(0f, 1f)
                    dirtyAir = max(dirtyAir, wakeFrac * (1f - latDiff / 2.4f * 0.45f))
                }
            }
        }
        car.dirtyAirFactor = dirtyAir

        // Per-wheel surface lookup + local wetness (drier racing line vs damp off-line & micro-puddles)
        var avgSurfRoll = 0f
        var avgSurfShake = 0f
        var maxSurfShake = 0f
        var avgLocalWet = 0f
        val nSamples = track.samples.size
        val curSp = track.samples[car.trackIndex]
        val lineWet = racingLineWetness.coerceIn(0f, wetness)
        val puddleWave = abs(sin(car.trackS * 0.047f))
        for (w in 0 until 4) {
            val wx = car.x + cosH * wheelSurfaceOffsetsX[w] + sinH * wheelSurfaceOffsetsZ[w]
            val wz = car.z - sinH * wheelSurfaceOffsetsX[w] + cosH * wheelSurfaceOffsetsZ[w]
            val dx = wx - curSp.x
            val dz = wz - curSp.z
            val wLat = dx * curSp.nx + dz * curSp.nz
            val wSurf = track.classifySurface(wLat, curSp.curvature, curSp.t)
            var gripVal = surfaceGripWithBlend(wLat, curSp.curvature, curSp.t, wSurf)
            // Real painted kerbs become notably slicker in wet conditions
            if (wSurf == SurfaceType.KERB && wetness > 0.1f) {
                gripVal *= (1f - wetness * 0.22f)
            }
            // Wet-line vs off-line + deterministic standing water micro-puddles outside racing line
            val offLineBlend = ((abs(wLat) - 2.0f) / 2.6f).coerceIn(0f, 1f)
            val puddleAdd = if (wetness > 0.35f && offLineBlend > 0.25f && puddleWave > 0.78f) {
                (wetness - 0.35f) * 0.30f * offLineBlend
            } else 0f
            val localWet = (lineWet + (wetness - lineWet) * offLineBlend + puddleAdd).coerceIn(0f, 1f)
            wWet[w] = localWet
            avgLocalWet += localWet * 0.25f

            val rollVal = surfaceRollingResistance(wSurf)
            val shVal = surfaceShake(wSurf)
            wGrip[w] = gripVal
            wRoll[w] = rollVal
            car.telemetry.wheels[w].surface = wSurf
            avgSurfRoll += rollVal * 0.25f
            avgSurfShake += shVal * 0.25f
            if (shVal > maxSurfShake) maxSurfShake = shVal
        }

        // Tyre wear & wet-vs-dry compound grip + track temperature & rubbering-in evolution
        val wearRate = when {
            car.tyreCompound == TyreCompound.SLICK -> GameConfig.SLICK_WEAR_RATE
            avgLocalWet < 0.2f -> GameConfig.INTER_DRY_WEAR_RATE
            else -> GameConfig.INTER_WET_WEAR_RATE
        }
        if (abs(fwd) > 8f && car.pitState == PitState.ON_TRACK) {
            car.tyreWear = (car.tyreWear + wearRate * (0.5f + abs(lat) * 0.06f) * safeDt).coerceIn(0f, 1f)
        }
        val optTempC = if (car.tyreCompound == TyreCompound.SLICK) 36f else 20f
        val tempGripMult = (1f - abs(trackTempC - optTempC) * 0.0016f).coerceIn(0.955f, 1.015f)
        val rubberGripMult = (1f + (rubberLevel.coerceIn(0f, 1f) - 0.40f) * 0.05f).coerceIn(0.985f, 1.03f)
        val aquaStartMs = if (car.tyreCompound == TyreCompound.SLICK) 48f else 66f
        val aquaIntensity = if (avgLocalWet > 0.35f && abs(fwd) > aquaStartMs) {
            (((avgLocalWet - 0.35f) / 0.65f) * ((abs(fwd) - aquaStartMs) / 28f)).coerceIn(0f, 1f)
        } else 0f
        car.aquaplaneFactor = aquaIntensity
        val aquaGripMult = 1f - aquaIntensity * (if (car.tyreCompound == TyreCompound.SLICK) 0.22f else 0.09f)
        val compoundGrip = PitLaneSystem.tyreGripMultiplier(car.tyreCompound, avgLocalWet, car.tyreWear) *
            tempGripMult * rubberGripMult * aquaGripMult
        val assistGrip = if (car.isPlayer) assist.gripHelp else 1.0f

        // ERS / Boost energy
        val inPit = car.pitState == PitState.IN_LANE || car.pitState == PitState.EXITING
        val canBoost = !inPit && car.input.boost && car.boostEnergy > 0.04f && car.input.throttle > 0.15f
        car.boosting = canBoost
        if (canBoost) {
            car.boostEnergy = max(0f, car.boostEnergy - (GameConfig.BOOST_DRAIN_PER_SEC / up.ersCapacityMult) * safeDt)
        } else {
            val brkBonus = if (car.input.brake > 0.2f && fwd > 10f) 1.75f else 1.0f
            car.boostEnergy = min(1f, car.boostEnergy + GameConfig.BOOST_RECHARGE_PER_SEC * up.ersRechargeMult * brkBonus * safeDt)
        }

        // DRS indicator on fast dry straights (closes automatically on steering input)
        val curv = abs(curSp.curvature)
        car.drsActive = !inPit && wetness < 0.25f && curv < 0.0042f && abs(car.steerAngle) < 0.035f && fwd > 45f && !car.isBraking && car.input.throttle > 0.6f

        // Steering & input handling (digital smoothing vs analog deadzone/curve + self-align + counter-steer)
        val maxSteerAngle = max(
            GameConfig.MIN_STEER_ANGLE,
            GameConfig.MAX_STEER_ANGLE / (1f + abs(fwd) * GameConfig.STEER_SPEED_FALLOFF)
        )
        var rawSteer = car.input.steer.coerceIn(-1f, 1f)
        if (car.input.isAnalogSteer) {
            val absS = abs(rawSteer)
            rawSteer = if (absS < GameConfig.ANALOG_DEADZONE) 0f else {
                val norm = ((absS - GameConfig.ANALOG_DEADZONE) / (1f - GameConfig.ANALOG_DEADZONE)).coerceIn(0f, 1f)
                sign(rawSteer) * (norm * 0.65f + norm * norm * 0.35f)
            }
        }

        // Mild racing-line steer assist on Easy (max ~28% blend, never fights player steering hard)
        if (car.isPlayer && assist.steerAssistBlend > 0.01f && !inPit && speedAbs > 12f) {
            val aheadIdx = (car.trackIndex + 10) % track.samples.size
            val tgt = track.samples[aheadIdx]
            val lineErr = track.wrapAngle(atan2(tgt.x - car.x, tgt.z - car.z) - car.heading)
            val assistCmd = (lineErr * 1.9f).coerceIn(-1f, 1f)
            val conflict = rawSteer * assistCmd < -0.15f && abs(rawSteer) > 0.4f
            if (!conflict) {
                val b = assist.steerAssistBlend * (if (abs(rawSteer) < 0.1f) 0.55f else 1.0f)
                rawSteer = (rawSteer * (1f - b) + assistCmd * b).coerceIn(-1f, 1f)
            }
        }

        // Self-aligning return-to-center increasing with speed + counter-steer assistance when rear slides
        val bodySlipRad = if (speedAbs > 3f) atan2(lat, abs(fwd)) else 0f
        var counterActive = false
        if (car.isPlayer && assist.stabilityControl && abs(bodySlipRad) > 0.14f && fwd > 12f) {
            val counterBias = (bodySlipRad * GameConfig.COUNTER_STEER_GAIN * 2.2f).coerceIn(-0.45f, 0.45f)
            rawSteer = (rawSteer + counterBias).coerceIn(-1f, 1f)
            counterActive = true
        }
        car.telemetry.counterSteerActive = counterActive

        // Digital rate-limited attack / release smoothing (prevents instant snap to full lock)
        if (car.input.isAnalogSteer) {
            val alphaS = min(1f, 14f * safeDt)
            car.steerSmoothed += (rawSteer - car.steerSmoothed) * alphaS
        } else {
            val diff = rawSteer - car.steerSmoothed
            val returning = abs(rawSteer) < abs(car.steerSmoothed) || rawSteer * car.steerSmoothed < 0f
            val alignBoost = 1f + (speedAbs / 80f) * 0.55f
            val rate = if (returning) GameConfig.STEER_RELEASE_RATE * alignBoost else GameConfig.STEER_ATTACK_RATE
            val maxStep = rate * safeDt
            car.steerSmoothed += diff.coerceIn(-maxStep, maxStep)
        }
        car.steerAngle = car.steerSmoothed * maxSteerAngle

        // Throttle & brake inputs (with optional Easy brake assist before sharp corners)
        val tgtThr = car.input.throttle.coerceIn(0f, 1f)
        var tgtBrk = car.input.brake.coerceIn(0f, 1f)
        if (car.isPlayer && assist.brakeAssist && !inPit && curv > 0.0115f && fwd > 52f && tgtBrk < 0.1f) {
            tgtBrk = ((fwd - 48f) * 0.042f).coerceIn(0f, 0.50f)
        }
        car.throttleSmoothed += (tgtThr - car.throttleSmoothed) * min(1f, GameConfig.THROTTLE_RAMP * safeDt)
        car.isBraking = tgtBrk > 0.10f

        // 8-speed automatic gearbox with shift hysteresis & lockout
        if (car.shiftCooldownSec > 0f) car.shiftCooldownSec = max(0f, car.shiftCooldownSec - safeDt)
        var g = car.gear.coerceIn(1, 8)
        val wheelOmega = abs(fwd) / GameConfig.WHEEL_RADIUS_M
        var engineRpm = (wheelOmega * GameConfig.GEAR_RATIOS[g - 1] * GameConfig.FINAL_DRIVE * 60f / (2f * PI.toFloat()))
            .coerceIn(GameConfig.RPM_IDLE, GameConfig.RPM_MAX)
        if (car.shiftCooldownSec <= 0f) {
            if (g < 8 && engineRpm >= GameConfig.UPSHIFT_RPM && fwd > 10f) {
                g++
                car.shiftCooldownSec = GameConfig.SHIFT_LOCKOUT_SEC
            } else if (g > 1 && engineRpm <= GameConfig.DOWNSHIFT_RPM) {
                g--
                car.shiftCooldownSec = GameConfig.SHIFT_LOCKOUT_SEC
            }
            engineRpm = (wheelOmega * GameConfig.GEAR_RATIOS[g - 1] * GameConfig.FINAL_DRIVE * 60f / (2f * PI.toFloat()))
                .coerceIn(GameConfig.RPM_IDLE, GameConfig.RPM_MAX)
        }
        car.gear = g
        car.rpm = if (abs(fwd) < 2f) {
            (GameConfig.RPM_IDLE + car.throttleSmoothed * 5200f).coerceIn(GameConfig.RPM_IDLE, GameConfig.RPM_MAX)
        } else engineRpm
        car.rpmFraction = ((car.rpm - GameConfig.RPM_IDLE) / (GameConfig.RPM_MAX - GameConfig.RPM_IDLE)).coerceIn(0f, 1f)

        // Elevation slope gravity & vertical crest/compression load from track profile
        val prevSp = track.samples[(car.trackIndex - 2 + nSamples) % nSamples]
        val nextSp = track.samples[(car.trackIndex + 2) % nSamples]
        val dsSpan = max(4f, (track.totalLength / nSamples) * 2f)
        val trackPitch = atan2(nextSp.y - prevSp.y, dsSpan * 2f).coerceIn(-0.18f, 0.18f)
        val headingAlign = cos(track.wrapAngle(car.heading - curSp.heading))
        val effSlopePitch = trackPitch * headingAlign
        car.slopePitchRad += (effSlopePitch - car.slopePitchRad) * min(1f, 8f * safeDt)
        val fSlopeLong = -mass * GameConfig.GRAVITY * sin(effSlopePitch)
        val d2y = (nextSp.y - 2f * curSp.y + prevSp.y) / (dsSpan * dsSpan)
        val fCrestVert = (mass * fwd * fwd * d2y).coerceIn(-2200f, 2400f)

        // Relative airspeed with headwind/tailwind, crosswind gusts & air density
        val wxWind = sin(windDirRad) * windSpeedMs
        val wzWind = cos(windDirRad) * windSpeedMs
        val windFwd = wxWind * sinH + wzWind * cosH
        val windLat = wxWind * cosH - wzWind * sinH
        val airFwd = if (windSpeedMs > 0.01f && speedAbs > 1.0f) fwd - windFwd else fwd
        val airLat = if (windSpeedMs > 0.01f && speedAbs > 2.0f) lat - windLat else 0f
        val rhoScale = (airDensity / GameConfig.AIR_DENSITY).coerceIn(0.90f, 1.08f)

        // Aero drag, downforce (with dirty-air front wake loss), crosswind push & weight transfer
        val drsDrag = if (car.drsActive) GameConfig.DRS_DRAG_MULT else 1f
        val drsDf = if (car.drsActive) GameConfig.DRS_DOWNFORCE_MULT else 1f
        val hydroDrag = 1f + avgLocalWet * 0.14f + aquaIntensity * 0.10f
        val dragCoeff = GameConfig.AERO_DRAG_COEFF * rhoScale * drsDrag * (1f - slipstreamBonus) * hydroDrag
        val fDrag = dragCoeff * airFwd * abs(airFwd)
        val fDownTotal = GameConfig.AERO_DOWNFORCE_COEFF * rhoScale * preset.downforceMult * up.downforceMult * drsDf * airFwd * airFwd
        val fDownFront = fDownTotal * GameConfig.AERO_FRONT_BALANCE * (1f - dirtyAir * 0.16f)
        val fDownRear = fDownTotal * (1f - GameConfig.AERO_FRONT_BALANCE) * (1f - dirtyAir * 0.05f)
        val fCrossWind = if (windSpeedMs > 0.01f && speedAbs > 12f) {
            (-0.32f * rhoScale * airLat * abs(airLat)).coerceIn(-650f, 650f)
        } else 0f
        car.windPushLat = fCrossWind

        // Longitudinal & lateral weight transfer from previous step accelerations (clamped safely)
        val prevAx = car.lastLongAccel.coerceIn(-38f, 22f)
        val prevAy = car.lastLatAccel.coerceIn(-45f, 45f)
        val dFzLong = (mass * prevAx * GameConfig.COG_HEIGHT / GameConfig.WHEELBASE).coerceIn(-2200f, 2200f)
        val dFzLat = (mass * prevAy * GameConfig.COG_HEIGHT / GameConfig.TRACK_WIDTH).coerceIn(-1800f, 1800f)

        val fzFrontTotal = (mass * GameConfig.GRAVITY * GameConfig.STATIC_FRONT_SPLIT + fDownFront + fCrestVert * 0.46f - dFzLong).coerceAtLeast(800f)
        val fzRearTotal = (mass * GameConfig.GRAVITY * (1f - GameConfig.STATIC_FRONT_SPLIT) + fDownRear + fCrestVert * 0.54f + dFzLong).coerceAtLeast(800f)
        val dFzLatF = dFzLat * 0.46f
        val dFzLatR = dFzLat * 0.54f
        wLoads[0] = (fzFrontTotal * 0.5f + dFzLatF).coerceAtLeast(250f) // FL (outside loaded on right turn)
        wLoads[1] = (fzFrontTotal * 0.5f - dFzLatF).coerceAtLeast(250f) // FR
        wLoads[2] = (fzRearTotal * 0.5f + dFzLatR).coerceAtLeast(250f)  // RL
        wLoads[3] = (fzRearTotal * 0.5f - dFzLatR).coerceAtLeast(250f)  // RR

        // Smooth front/rear visual suspension compression (downforce squat + crest unload + brake dive)
        val tgtCompF = ((fzFrontTotal - 3600f) / 11000f).coerceIn(-0.04f, 0.055f)
        val tgtCompR = ((fzRearTotal - 4200f) / 12000f).coerceIn(-0.04f, 0.055f)
        car.suspCompressionF += (tgtCompF - car.suspCompressionF) * min(1f, 14f * safeDt)
        car.suspCompressionR += (tgtCompR - car.suspCompressionR) * min(1f, 14f * safeDt)

        // Thermal carbon-ceramic brake disc heating & airflow/rain cooling
        val brakeHeatIn = if (car.isBraking && fwd > 6f) tgtBrk * (fwd / 85f) * 2.4f else 0f
        val brakeCool = (0.14f + abs(airFwd) * 0.0085f) * (1f + avgLocalWet * 0.85f) * car.brakeTemp
        car.brakeTemp = (car.brakeTemp + (brakeHeatIn - brakeCool) * safeDt).coerceIn(0.06f, 1f)

        // Drivetrain torque -> rear wheel drive force (+ ERS boost + engine braking + rev limiter)
        val rpmNorm = ((car.rpm - GameConfig.RPM_IDLE) / (GameConfig.RPM_MAX - GameConfig.RPM_IDLE)).coerceIn(0f, 1f)
        val torqueCurve = (0.76f + 0.30f * sin(rpmNorm * PI.toFloat())).coerceIn(0.68f, 1.06f)
        val revCut = if (car.rpm >= GameConfig.RPM_MAX - 120f) 0.15f else 1.0f
        var engineTorque = GameConfig.PEAK_ENGINE_TORQUE_NM * preset.torqueMult * up.accelMult * torqueCurve * car.throttleSmoothed * revCut
        if (canBoost) engineTorque += GameConfig.ERS_TORQUE_NM
        if (car.throttleSmoothed < 0.08f && fwd > 3f) {
            engineTorque = -GameConfig.ENGINE_BRAKE_TORQUE_NM * (0.4f + rpmNorm * 0.6f)
        }
        val reversing = tgtBrk > 0.05f && tgtThr < 0.1f && fwd <= 0.35f
        val driveForceRearTotal = when {
            reversing -> if (fwd > -GameConfig.REVERSE_TOP_SPEED) -4200f * tgtBrk else 0f
            fwd >= -0.5f -> (engineTorque * GameConfig.GEAR_RATIOS[g - 1] * GameConfig.FINAL_DRIVE * GameConfig.DRIVETRAIN_EFF) / GameConfig.WHEEL_RADIUS_M
            tgtThr > 0.05f -> (GameConfig.MAX_BRAKE_TORQUE_TOTAL_NM * 0.6f * tgtThr) / GameConfig.WHEEL_RADIUS_M
            else -> 0f
        }

        // Brakes (front/rear bias, ABS-style modulation on Easy, lock-up flag); unopposed when reversing
        val brakeForceTotal = GameConfig.MAX_BRAKE_TORQUE_TOTAL_NM * preset.brakeMult * tgtBrk / GameConfig.WHEEL_RADIUS_M
        val applyBrake = !reversing && fwd > 0.3f && tgtBrk > 0.02f
        val reqFxF = if (applyBrake) -brakeForceTotal * GameConfig.BRAKE_FRONT_BIAS * 0.5f else 0f
        val reqFxR = (driveForceRearTotal * 0.5f) +
            (if (applyBrake) -brakeForceTotal * (1f - GameConfig.BRAKE_FRONT_BIAS) * 0.5f else 0f)

        // Initial reverse kick from standstill when holding brake cleanly
        val reverseKick = if (abs(fwd) < 1.2f && tgtBrk > 0.35f && tgtThr < 0.1f) -3600f * tgtBrk else 0f

        // Per-wheel Simplified Pacejka tyres + combined-slip friction ellipse
        val peakSlip = preset.pacejkaPeakSlipRad
        val hbMult = if (car.input.handbrake) preset.driftRearGrip else 1.0f
        val frontMuScale = GameConfig.TYRE_MU_DRY * preset.gripMult * up.lateralGripMult * compoundGrip * assistGrip
        val rearMuScale = frontMuScale * 1.06f * hbMult // gentle understeer bias at the limit

        val vyFront = lat + yaw * GameConfig.FRONT_AXLE_DIST
        val vyRear = lat - yaw * GameConfig.REAR_AXLE_DIST
        val vxBase = max(abs(fwd), 1.8f)

        // Extra quadratic turf/gravel drag proportional to off-track wheel fraction (prevents accelerating on grass)
        var offTrackWheelDrag = 0f
        for (w in 0 until 4) {
            offTrackWheelDrag += when (car.telemetry.wheels[w].surface) {
                SurfaceType.GRASS -> 0.48f
                SurfaceType.GRAVEL -> 0.85f
                SurfaceType.SAND -> 1.15f
                else -> 0f
            }
        }
        val extraTurfDrag = offTrackWheelDrag * fwd * abs(fwd) * 0.25f

        var sumFx = -fDrag - extraTurfDrag + fSlopeLong - mass * GameConfig.GRAVITY * avgSurfRoll * sign(fwd) * min(1f, abs(fwd) / 2.5f) + reverseKick
        var sumFy = fCrossWind
        var sumMz = -fCrossWind * 0.22f // subtle weathercock torque on tall rear aero & shark fin
        var lockedF = false
        var lockedR = false
        var maxGripUse = 0f

        val isAbsActive = car.isPlayer && assist.brakeAssist
        val isTcActive = car.isPlayer && assist.tractionControl

        for (w in 0 until 4) {
            val isFront = w < 2
            val fz = wLoads[w]
            val loadSens = (1f - GameConfig.TYRE_LOAD_SENS * (fz - 2200f)).coerceIn(0.76f, 1.08f)
            val mu = (if (isFront) frontMuScale else rearMuScale) * loadSens * wGrip[w]
            val fMax = (fz * mu).coerceAtLeast(100f)

            // Slip angle (front slightly higher steering reduction if front tyres locked!)
            val effSteer = if (isFront && car.lockupFront && !isAbsActive) car.steerAngle * 0.45f else car.steerAngle
            val vyW = if (isFront) vyFront else vyRear
            val alpha = if (isFront) atan2(vyW, vxBase) - effSteer else atan2(vyW, vxBase)
            wAlpha[w] = alpha

            // Simplified Pacejka lateral force with gentle post-peak fall-off
            val bFactor = 1.32f / max(0.08f, peakSlip)
            val ba = bFactor * alpha
            val shapeArg = GameConfig.TYRE_PACEJKA_C * atan(ba - GameConfig.TYRE_PACEJKA_E * (ba - atan(ba)))
            val rawFy = -fMax * sin(shapeArg)

            // Requested longitudinal force per wheel
            var reqFx = if (isFront) reqFxF else reqFxR
            // Traction control prevents overwhelming rear tyres with excessive wheelspin
            if (!isFront && isTcActive && reqFx > fMax * 0.92f) {
                reqFx = fMax * 0.92f
            }

            // Lock-up check when braking harder than tyre peak without ABS
            val brakingHard = tgtBrk > 0.72f && abs(reqFx) > fMax * 0.98f && fwd > 8f
            val wheelLocked = if (brakingHard) {
                if (isAbsActive) {
                    reqFx = sign(reqFx) * fMax * 0.94f
                    false
                } else {
                    reqFx = sign(reqFx) * fMax * 0.80f // locked slide loses peak stopping force
                    true
                }
            } else false

            if (isFront && wheelLocked) lockedF = true
            if (!isFront && wheelLocked) lockedR = true

            // Combined-slip friction ellipse: sqrt((Fx/fMax)^2 + (Fy/fMax)^2) <= 1
            val nx = (reqFx / fMax)
            val ny = (rawFy / fMax)
            val ellipse = hypot(nx.toDouble(), ny.toDouble()).toFloat()
            val scale = if (ellipse > 1f) 1f / ellipse else 1f
            val fx = reqFx * scale
            val fy = if (wheelLocked) rawFy * scale * 0.35f else rawFy * scale

            wFx[w] = fx
            wFy[w] = fy
            wSlipR[w] = (reqFx / fMax).coerceIn(-1.5f, 1.5f)
            val gUse = min(1f, ellipse)
            if (gUse > maxGripUse) maxGripUse = gUse

            // Populate zero-allocation wheel telemetry
            val wt = car.telemetry.wheels[w]
            wt.slipAngleRad = alpha
            wt.slipRatio = wSlipR[w]
            wt.loadN = fz
            wt.latForceN = fy
            wt.longForceN = fx
            wt.gripUsage = gUse
            wt.locked = wheelLocked

            sumFx += fx
            sumFy += fy
            val leverX = if (isFront) GameConfig.FRONT_AXLE_DIST else -GameConfig.REAR_AXLE_DIST
            sumMz += leverX * fy
        }

        // Stability control / drift slip limiter (~35° on Balanced/Easy)
        if (car.isPlayer && (assist.stabilityControl || car.input.handbrake)) {
            val slipDeg = Math.toDegrees(bodySlipRad.toDouble()).toFloat()
            val limDeg = preset.slipLimitDeg
            if (abs(slipDeg) > limDeg * 0.50f && speedAbs > 6f) {
                val excess = (abs(slipDeg) - limDeg * 0.50f) / max(8f, limDeg)
                val stabGain = if (car.input.handbrake) 4.2f else 4.6f * assist.stabilityHelp
                sumMz += sign(bodySlipRad) * excess * GameConfig.YAW_INERTIA_KGM2 * stabGain
            }
        }

        car.lockupFront = lockedF
        car.lockupRear = lockedR

        // Rigid-body equations of motion in car frame (with centripetal cross-terms)
        val ax = sumFx * invMass
        val ay = sumFy * invMass
        val dynFwd = fwd + (ax + yaw * lat) * safeDt
        val dynLat = lat + (ay - yaw * fwd) * safeDt
        val dynYaw = yaw + (sumMz * invIzz - yaw * 0.45f) * safeDt

        // Low-speed kinematic blend below 5 m/s so car never oscillates or explodes near 0 km/h
        val blend = (speedAbs / GameConfig.LOW_SPEED_BLEND_MS).coerceIn(0f, 1f)
        val kinFwd = fwd + ax * safeDt
        val kinYaw = if (abs(kinFwd) > 0.05f) (kinFwd / GameConfig.WHEELBASE) * sin(car.steerAngle) else 0f
        val kinLat = 0f

        fwd = kinFwd * (1f - blend) + dynFwd * blend
        lat = kinLat * (1f - blend) + dynLat * blend
        yaw = kinYaw * (1f - blend) + dynYaw * blend

        // Pit lane limiter & soft top-speed governor for upgrades / reverse cap
        var maxSpd = GameConfig.BASE_TOP_SPEED * up.topSpeedMult + (if (canBoost) GameConfig.BOOST_SPEED_BONUS else 0f) + (if (car.drsActive) 3.5f else 0f)
        if (inPit) maxSpd = min(maxSpd, GameConfig.PIT_SPEED_LIMIT)
        if (fwd > maxSpd) fwd -= (fwd - maxSpd) * min(1f, (if (inPit) 10f else 4.0f) * safeDt)
        if (fwd < -GameConfig.REVERSE_TOP_SPEED) fwd = -GameConfig.REVERSE_TOP_SPEED

        // Hard safety clamp on lateral drift angle on Easy/Medium (preserves speed vector so car never stalls)
        if (car.isPlayer && (assist.stabilityControl || car.input.handbrake) && speedAbs > 5f) {
            val maxRad = Math.toRadians(preset.slipLimitDeg.toDouble()).toFloat()
            val maxSlip = if (fwd >= 0f) atan2(abs(lat), max(0.5f, fwd)) else 0f
            if (maxSlip > maxRad) {
                val spd = hypot(fwd.toDouble(), lat.toDouble()).toFloat()
                fwd = spd * cos(maxRad)
                lat = sign(lat) * spd * sin(maxRad)
                yaw *= 0.85f
            }
        }

        // Strict NaN / Infinity guard
        if (!fwd.isFinite()) fwd = 0f
        if (!lat.isFinite()) lat = 0f
        if (!yaw.isFinite()) yaw = 0f

        car.angularVel = yaw.coerceIn(-5.5f, 5.5f)
        car.heading = track.wrapAngle(car.heading + car.angularVel * safeDt)
        car.lastLongAccel = ax
        car.lastLatAccel = ay
        car.isDrifting = abs(Math.toDegrees(bodySlipRad.toDouble())) > 11.0 && abs(fwd) > 14f

        // Smooth visual body pitch & roll + tiny kerb vertical disturbance (NO launch)
        val kerbPulse = if (car.surface == SurfaceType.KERB && speedAbs > 12f) {
            sin(car.trackS * 3.8f) * 0.045f * (speedAbs / 55f).coerceIn(0f, 1f)
        } else 0f
        car.surfaceDisturbanceY = kerbPulse
        car.bodyPitch += ((ax / 36f).coerceIn(-0.42f, 0.42f) - car.bodyPitch) * min(1f, 9f * safeDt)
        car.bodyRoll += ((ay / 40f).coerceIn(-0.55f, 0.55f) - car.bodyRoll) * min(1f, 10f * safeDt)

        val ns = sin(car.heading); val nc = cos(car.heading)
        car.vx = fwd * ns + lat * nc
        car.vz = fwd * nc - lat * ns
        car.forwardSpeed = fwd
        car.lateralSpeed = lat
        car.speed = hypot(car.vx.toDouble(), car.vz.toDouble()).toFloat()
        car.wheelSpin += (fwd / GameConfig.WHEEL_RADIUS_M) * safeDt

        // Swept sub-stepped barrier collision (prevents tunnelling even at 340 km/h)
        val steps = if (car.speed > 40f) 3 else 2
        val subDt = safeDt / steps
        repeat(steps) {
            car.x += car.vx * subDt
            car.z += car.vz * subDt
            val info = track.getTrackInfo(car.x, car.z, car.trackIndex)
            val sp = track.samples[info.index]
            val rightLimit = if (PitLaneSystem.isInPitZone(info.t)) {
                GameConfig.PIT_LANE_MAX_LAT - GameConfig.CAR_HALF_WID * 0.92f
            } else {
                GameConfig.BARRIER_HALF_WIDTH - GameConfig.CAR_HALF_WID * 0.92f
            }
            val leftLimit = GameConfig.BARRIER_HALF_WIDTH - GameConfig.CAR_HALF_WID * 0.92f
            val limit = if (info.lateralOffset > 0f) rightLimit else leftLimit
            if (abs(info.lateralOffset) > limit) {
                val signN = if (info.lateralOffset > 0f) 1f else -1f
                car.x = sp.x + sp.nx * (signN * limit)
                car.z = sp.z + sp.nz * (signN * limit)
                val vNorm = car.vx * sp.nx + car.vz * sp.nz
                if (vNorm * signN > 0f) {
                    // Impulse-based restitution + Coulomb scrape friction along wall tangent
                    val tx = sp.nz; val tz = -sp.nx
                    val vTan = car.vx * tx + car.vz * tz
                    val jn = -(1f + GameConfig.BARRIER_BOUNCE) * vNorm
                    val jtMax = abs(jn) * GameConfig.BARRIER_FRICTION
                    val jt = (-vTan).coerceIn(-jtMax, jtMax)
                    car.vx += sp.nx * jn + tx * jt
                    car.vz += sp.nz * jn + tz * jt

                    // Grazing wall contact creates proportional yaw impulse, never sticks or flips
                    val wallYawDiff = track.wrapAngle(sp.heading - car.heading)
                    val yawImp = wallYawDiff.coerceIn(-0.4f, 0.4f) * (abs(vNorm) / 28f).coerceIn(0.15f, 1.0f)
                    car.angularVel = (car.angularVel * 0.5f + yawImp * 2.1f).coerceIn(-4.2f, 4.2f)
                }
            }
            car.trackIndex = info.index
            car.trackT = info.t
            car.trackS = info.s
            car.lateralOffset = info.lateralOffset
            car.y = info.y
            car.surface = info.surface
        }

        car.surfaceShake = (maxSurfShake * 0.65f + avgSurfShake * 0.35f) * (car.speed / GameConfig.BASE_TOP_SPEED).coerceIn(0f, 1f)
        car.offTrack = !inPit && car.surface != SurfaceType.PIT_LANE && abs(car.lateralOffset) > GameConfig.ROAD_HALF_WIDTH + GameConfig.KERB_WIDTH + 0.4f
        car.wrongWay = abs(track.wrapAngle(car.heading - track.samples[car.trackIndex].heading)) > (PI * 0.58f).toFloat() && car.speed > 4f

        // Update zero-allocation telemetry struct
        val tel = car.telemetry
        tel.speedKmh = car.speed * 3.6f
        tel.latG = ay / GameConfig.GRAVITY
        tel.longG = ax / GameConfig.GRAVITY
        tel.bodySlipDeg = Math.toDegrees(bodySlipRad.toDouble()).toFloat()
        tel.gear = car.gear
        tel.rpm = car.rpm
        tel.gripUsagePct = (maxGripUse * 100f).coerceIn(0f, 100f)
        tel.steerAngleRad = car.steerAngle
        tel.anyWheelLocked = lockedF || lockedR
    }

    /**
     * Oriented Bounding Box (OBB) car-to-car impulse collision with Coulomb friction
     * and lever-arm yaw torque (r x J / Izz). Rear taps stay stable; side contacts can spin!
     */
    fun resolveCarCollisions(
        cars: List<Vehicle>,
        onImpact: (x: Float, y: Float, z: Float, intensity: Float, involvesPlayer: Boolean) -> Unit
    ) {
        val hl = GameConfig.CAR_HALF_LEN
        val hw = GameConfig.CAR_HALF_WID
        val maxBroadSq = (hl * 2.3f) * (hl * 2.3f)
        val invMass = 1f / GameConfig.CAR_MASS_KG
        val invIzz = 1f / GameConfig.YAW_INERTIA_KGM2

        for (i in cars.indices) {
            val a = cars[i]
            if (a.pitState == PitState.BOXED) continue
            val axF = sin(a.heading); val azF = cos(a.heading)
            val axR = cos(a.heading); val azR = -sin(a.heading)
            for (j in i + 1 until cars.size) {
                val b = cars[j]
                if (b.pitState == PitState.BOXED) continue
                val dx = b.x - a.x
                val dz = b.z - a.z
                if (dx * dx + dz * dz > maxBroadSq) continue

                val bxF = sin(b.heading); val bzF = cos(b.heading)
                val bxR = cos(b.heading); val bzR = -sin(b.heading)

                // 4-axis SAT test on OBBs
                var minOverlap = Float.MAX_VALUE
                var bestNx = 0f; var bestNz = 0f
                var bestClosing = -1f
                var approachOverlap = Float.MAX_VALUE
                var appNx = 0f; var appNz = 0f
                var separated = false
                val rvx = b.vx - a.vx
                val rvz = b.vz - a.vz
                for (axis in 0 until 4) {
                    val nx = when (axis) { 0 -> axF; 1 -> axR; 2 -> bxF; else -> bxR }
                    val nz = when (axis) { 0 -> azF; 1 -> azR; 2 -> bzF; else -> bzR }
                    val proj = dx * nx + dz * nz
                    val dist = abs(proj)
                    val ra = abs(axF * nx + azF * nz) * hl + abs(axR * nx + azR * nz) * hw
                    val rb = abs(bxF * nx + bzF * nz) * hl + abs(bxR * nx + bzR * nz) * hw
                    val overlap = ra + rb - dist
                    if (overlap <= 0f) { separated = true; break }
                    val signN = if (proj >= 0f) 1f else -1f
                    val candNx = nx * signN
                    val candNz = nz * signN
                    val candClosing = -(rvx * candNx + rvz * candNz)
                    if (overlap < minOverlap) {
                        minOverlap = overlap
                        bestNx = candNx
                        bestNz = candNz
                        bestClosing = candClosing
                    }
                    if (candClosing > 3.5f && overlap < approachOverlap) {
                        approachOverlap = overlap
                        appNx = candNx
                        appNz = candNz
                    }
                }
                if (separated) continue
                // Deep nose-to-tail overlaps can appear narrower laterally; prefer the true impact axis
                if (bestClosing < 1.0f && approachOverlap < Float.MAX_VALUE) {
                    minOverlap = approachOverlap
                    bestNx = appNx
                    bestNz = appNz
                }

                // Positional separation
                val push = minOverlap * 0.52f
                a.x -= bestNx * push; a.z -= bestNz * push
                b.x += bestNx * push; b.z += bestNz * push

                val cx = (a.x + b.x) * 0.5f
                val cz = (a.z + b.z) * 0.5f
                val vn = rvx * bestNx + rvz * bestNz
                if (vn >= 0f) continue

                // Lever arms (attenuated on rear/front central taps so rear-ending rarely spins lead car!)
                val rax = cx - a.x; val raz = cz - a.z
                val rbx = cx - b.x; val rbz = cz - b.z
                val normalDotA = abs(bestNx * axF + bestNz * azF)
                val normalDotB = abs(bestNx * bxF + bestNz * bzF)
                val torqueScaleA = if (normalDotA > 0.82f) 0.14f else 0.72f
                val torqueScaleB = if (normalDotB > 0.82f) 0.14f else 0.72f
                val jn = -(1f + GameConfig.CAR_RESTITUTION) * vn / (invMass + invMass)
                val impX = bestNx * jn
                val impZ = bestNz * jn

                a.vx -= impX * invMass; a.vz -= impZ * invMass
                b.vx += impX * invMass; b.vz += impZ * invMass

                // Coulomb tangential friction
                val tx = bestNz; val tz = -bestNx
                val vt = rvx * tx + rvz * tz
                val jt = (-vt * 0.5f / invMass).coerceIn(-jn * GameConfig.CAR_FRICTION, jn * GameConfig.CAR_FRICTION)
                a.vx -= tx * jt * invMass; a.vz -= tz * jt * invMass
                b.vx += tx * jt * invMass; b.vz += tz * jt * invMass

                // Yaw torque r x J in (+fwd=(sinH,cosH), +right=(cosH,-sinH), +yaw=right) frame: rz * Jx - rx * Jz
                val tauA = (raz * (-impX - tx * jt) - rax * (-impZ - tz * jt)) * torqueScaleA
                val tauB = (rbz * (impX + tx * jt) - rbx * (impZ + tz * jt)) * torqueScaleB
                a.angularVel = (a.angularVel + tauA * invIzz).coerceIn(-4.5f, 4.5f)
                b.angularVel = (b.angularVel + tauB * invIzz).coerceIn(-4.5f, 4.5f)

                val closing = -vn
                if (closing > 4.0f) {
                    onImpact(cx, a.y + 0.35f, cz, (closing / 20f).coerceIn(0.2f, 1f), a.isPlayer || b.isPlayer)
                }
            }
        }
    }

    private fun updateTelemetryZeroed(car: Vehicle) {
        val tel = car.telemetry
        tel.speedKmh = 0f; tel.latG = 0f; tel.longG = 0f; tel.bodySlipDeg = 0f
        tel.gear = 1; tel.rpm = car.rpm; tel.gripUsagePct = 0f; tel.anyWheelLocked = false
        for (w in 0 until 4) {
            val wt = tel.wheels[w]
            wt.slipAngleRad = 0f; wt.slipRatio = 0f; wt.latForceN = 0f; wt.longForceN = 0f; wt.gripUsage = 0f; wt.locked = false
        }
    }

    /** Smoothly blends grip across asphalt -> kerb -> runoff -> grass/gravel/sand edges. */
    private fun surfaceGripWithBlend(latOffset: Float, curvature: Float, t: Float, surf: SurfaceType): Float {
        val base = when (surf) {
            SurfaceType.ASPHALT -> 1.00f
            SurfaceType.PIT_LANE -> 0.95f
            SurfaceType.KERB -> GameConfig.KERB_GRIP
            SurfaceType.RUNOFF -> GameConfig.RUNOFF_GRIP
            SurfaceType.GRASS -> GameConfig.GRASS_GRIP
            SurfaceType.GRAVEL -> GameConfig.GRAVEL_GRIP
            SurfaceType.SAND -> GameConfig.SAND_GRIP
        }
        val a = abs(latOffset)
        val kerbEdge = GameConfig.ROAD_HALF_WIDTH
        if (a in kerbEdge..(kerbEdge + 0.35f) && surf == SurfaceType.KERB) {
            val f = ((a - kerbEdge) / 0.35f).coerceIn(0f, 1f)
            return 1.00f + (GameConfig.KERB_GRIP - 1.00f) * f
        }
        val grassEdge = kerbEdge + GameConfig.KERB_WIDTH + GameConfig.RUNOFF_WIDTH
        if (a in grassEdge..(grassEdge + 0.6f) && (surf == SurfaceType.GRASS || surf == SurfaceType.GRAVEL)) {
            val f = ((a - grassEdge) / 0.6f).coerceIn(0f, 1f)
            return GameConfig.RUNOFF_GRIP + (base - GameConfig.RUNOFF_GRIP) * f
        }
        return base
    }

    private fun surfaceRollingResistance(surf: SurfaceType): Float = when (surf) {
        SurfaceType.ASPHALT -> GameConfig.ASPHALT_ROLL
        SurfaceType.PIT_LANE -> 0.018f
        SurfaceType.KERB -> GameConfig.KERB_ROLL
        SurfaceType.RUNOFF -> GameConfig.RUNOFF_ROLL
        SurfaceType.GRASS -> GameConfig.GRASS_ROLL
        SurfaceType.GRAVEL -> GameConfig.GRAVEL_ROLL
        SurfaceType.SAND -> GameConfig.SAND_ROLL
    }

    private fun surfaceShake(surf: SurfaceType): Float = when (surf) {
        SurfaceType.ASPHALT -> 0.0f
        SurfaceType.PIT_LANE -> 0.04f
        SurfaceType.KERB -> 0.36f
        SurfaceType.RUNOFF -> 0.14f
        SurfaceType.GRASS -> 0.28f
        SurfaceType.GRAVEL -> 0.52f
        SurfaceType.SAND -> 0.60f
    }
}
