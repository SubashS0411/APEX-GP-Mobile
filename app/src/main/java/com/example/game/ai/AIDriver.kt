package com.example.game.ai

import com.example.game.GameConfig
import com.example.game.track.TrackGenerator
import com.example.game.vehicle.Vehicle
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Computes racing-line corner speeds and drives the 3 AI opponents through the exact
 * same VehiclePhysics with lateral line variation, mild rubber-banding, avoidance, and stuck respawn.
 */
class AIDriver(private val track: TrackGenerator) {
    private val n = track.samples.size
    val cornerSpeeds = FloatArray(n)
    val optimalOffset = FloatArray(n)

    init {
        val rawOff = FloatArray(n)
        for (i in 0 until n) {
            rawOff[i] = (track.samples[i].curvature / 0.022f).coerceIn(-1f, 1f) * 4.8f
        }
        val a = rawOff.copyOf()
        val b = FloatArray(n)
        repeat(8) {
            for (i in 0 until n) {
                b[i] = a[(i - 2 + n) % n] * 0.25f + a[i] * 0.5f + a[(i + 2) % n] * 0.25f
            }
            b.copyInto(a)
        }
        a.copyInto(optimalOffset)

        for (i in 0 until n) {
            val k = max(0.0005f, abs(track.samples[i].curvature))
            // Iterative solve using the exact Pacejka + downforce lateral acceleration curve (90% safety margin)
            var vEst = GameConfig.BASE_TOP_SPEED * 0.96f
            repeat(3) {
                val maxLatA = com.example.game.vehicle.VehiclePhysics.maxLateralAccelAtSpeed(vEst) * 0.90f
                vEst = min(GameConfig.BASE_TOP_SPEED * 0.97f, sqrt(maxLatA / k))
            }
            cornerSpeeds[i] = vEst
        }
        // Use actual arc-length per segment so non-uniform spline density does not distort braking zones
        val segLens = FloatArray(n) { i ->
            val j = (i + 1) % n
            var ds = track.samples[j].s - track.samples[i].s
            if (ds <= 0f) ds += track.totalLength
            ds.coerceAtLeast(0.1f)
        }
        repeat(3) {
            for (i in n - 1 downTo 0) {
                val next = cornerSpeeds[(i + 1) % n]
                val allowed = sqrt(next * next + 2f * GameConfig.AI_BRAKE_BUDGET * segLens[i])
                if (allowed < cornerSpeeds[i]) cornerSpeeds[i] = allowed
            }
        }
        repeat(3) {
            for (i in 0 until n) {
                val cur = cornerSpeeds[i]
                val reach = sqrt(cur * cur + 2f * GameConfig.AI_ACCEL_BUDGET * segLens[i])
                val next = (i + 1) % n
                if (reach < cornerSpeeds[next]) cornerSpeeds[next] = reach
            }
        }
    }

    fun update(
        car: Vehicle,
        cars: List<Vehicle>,
        player: Vehicle,
        raceTimeSec: Float,
        dt: Float,
        weather: com.example.game.WeatherSystem? = null
    ) {
        if (car.finished) {
            driveAutoCruise(car, 26f)
            return
        }
        if (car.pitState == com.example.game.PitState.BOXED) {
            car.input.clear()
            return
        }

        // Smart AI pit strategy: check if compound mismatches track wetness with staggered delay
        if (weather != null && !car.aiWantsPit && car.lap < com.example.game.GameConfig.TOTAL_LAPS) {
            val rec = weather.recommendedCompound()
            val mismatch = rec != car.tyreCompound &&
                (weather.wetness >= 0.34f || (car.tyreCompound == com.example.game.TyreCompound.INTERMEDIATE && weather.wetness <= 0.12f))
            if (mismatch) {
                car.aiPitDelaySec += dt
                if (car.aiPitDelaySec >= 2.0f + (car.number % 3) * 1.4f) {
                    car.aiWantsPit = true
                    car.aiPitDelaySec = 0f
                }
            } else {
                car.aiPitDelaySec = 0f
            }
        }

        // Stuck-car protection: respawn cleanly on racing line if near zero for 3 seconds
        if (raceTimeSec > 3.5f && car.speed < GameConfig.AI_STUCK_SPEED && car.pitState == com.example.game.PitState.ON_TRACK) {
            car.aiStuckTimer += dt
            if (car.aiStuckTimer >= GameConfig.AI_STUCK_RESPAWN_SEC) {
                val sp = track.samples[car.trackIndex]
                car.x = sp.x; car.y = sp.y; car.z = sp.z; car.heading = sp.heading
                car.vx = 0f; car.vz = 0f; car.angularVel = 0f; car.aiStuckTimer = 0f
                car.savePrev()
            }
        } else {
            car.aiStuckTimer = 0f
        }

        // Steer into pit lane corridor along straight once close to pit entry
        val enteringPit = (car.aiWantsPit && car.trackT >= GameConfig.PIT_LANE_ENTRY_T - 0.01f) ||
            car.pitState == com.example.game.PitState.IN_LANE
        val lapWave = sin(car.lap * 1.7f + car.aiLaneSeed * 3.1f) * 1.6f
        var desiredLat = if (enteringPit) {
            if (car.trackT < GameConfig.PIT_LANE_ENTRY_T) {
                GameConfig.ROAD_HALF_WIDTH - 1.5f
            } else {
                GameConfig.PIT_BOX_TARGET_LAT
            }
        } else {
            (optimalOffset[car.trackIndex] + lapWave).coerceIn(-5.2f, 5.2f)
        }

        // Simple overtaking/avoidance around cars directly ahead
        if (!enteringPit) {
            val len = track.totalLength
            for (other in cars) {
                if (other === car || other.pitState != com.example.game.PitState.ON_TRACK) continue
                var ds = other.trackS - car.trackS
                if (ds < -len * 0.5f) ds += len
                if (ds > len * 0.5f) ds -= len
                if (ds in 2f..20f && abs(other.lateralOffset - car.lateralOffset) < 2.8f) {
                    desiredLat = if (other.lateralOffset > 0f) other.lateralOffset - 3.2f else other.lateralOffset + 3.2f
                    desiredLat = desiredLat.coerceIn(-5.2f, 5.2f)
                }
            }
        }

        car.aiBlendedLat += (desiredLat - car.aiBlendedLat) * min(1f, (if (enteringPit) 5.5f else 3.8f) * dt)

        val spdNorm = (car.speed / GameConfig.BASE_TOP_SPEED).coerceIn(0f, 1f)
        val lookM = GameConfig.AI_LOOKAHEAD_MIN + (GameConfig.AI_LOOKAHEAD_MAX - GameConfig.AI_LOOKAHEAD_MIN) * spdNorm
        var lookIdx = car.trackIndex
        var walked = 0f
        var steps = 0
        while (walked < lookM && steps < 64) {
            val nextIdx = (lookIdx + 1) % n
            var ds = track.samples[nextIdx].s - track.samples[lookIdx].s
            if (ds <= 0f) ds += track.totalLength
            walked += ds.coerceAtLeast(0.1f)
            lookIdx = nextIdx
            steps++
        }
        val tgt = track.samples[lookIdx]
        val tx = tgt.x + tgt.nx * car.aiBlendedLat
        val tz = tgt.z + tgt.nz * car.aiBlendedLat

        // Occasional tiny human imperfection
        if (car.aiMistakeTimer > 0f) {
            car.aiMistakeTimer -= dt
        } else if (!enteringPit && raceTimeSec > 8f && ((raceTimeSec * 10f).toInt() + car.number) % 137 == 0) {
            car.aiMistakeTimer = 0.45f
            car.aiMistakeBias = (sin(raceTimeSec * 7.3f + car.aiLaneSeed) * 0.14f)
        } else {
            car.aiMistakeBias = 0f
        }

        val err = track.wrapAngle(atan2(tx - car.x, tz - car.z) - car.heading) + car.aiMistakeBias
        car.input.steer = (err * 2.2f).coerceIn(-1f, 1f)

        // Mild rubber-banding & wet-track caution
        val progDiff = player.totalProgress - car.totalProgress
        val rb = 1f + (progDiff * 0.25f).coerceIn(-GameConfig.AI_RUBBER_BAND_MAX, GameConfig.AI_RUBBER_BAND_MAX)
        val aheadSpd = min(cornerSpeeds[car.trackIndex], cornerSpeeds[lookIdx])
        val wetGripFactor = if (weather != null) {
            com.example.game.PitLaneSystem.tyreGripMultiplier(car.tyreCompound, weather.wetness, car.tyreWear)
        } else 1f
        var targetSpd = aheadSpd * car.baseAiPace * rb * kotlin.math.sqrt(wetGripFactor.coerceIn(0.55f, 1.05f))
        if (enteringPit) targetSpd = min(targetSpd, GameConfig.PIT_SPEED_LIMIT - 2f)
        if (raceTimeSec < 7.5f) targetSpd = min(targetSpd, GameConfig.BASE_TOP_SPEED * 0.78f)

        val delta = targetSpd - car.forwardSpeed
        if (delta >= 0f) {
            car.input.throttle = (0.35f + delta * 0.08f).coerceIn(0.25f, 1f)
            car.input.brake = 0f
        } else {
            car.input.throttle = 0f
            car.input.brake = (-delta * 0.065f).coerceIn(0f, 1f)
        }
        car.input.boost = !enteringPit && car.boostEnergy > 0.45f && abs(track.samples[car.trackIndex].curvature) < 0.004f && raceTimeSec > 8f
        car.input.handbrake = false
    }

    fun driveAutoCruise(car: Vehicle, speedCap: Float) {
        val sp = track.samples[(car.trackIndex + 10) % n]
        val err = track.wrapAngle(atan2(sp.x - car.x, sp.z - car.z) - car.heading)
        car.input.steer = (err * 2.2f).coerceIn(-1f, 1f)
        car.input.throttle = if (car.forwardSpeed < speedCap) 0.55f else 0.08f
        car.input.brake = if (car.forwardSpeed > speedCap + 5f) 0.45f else 0f
        car.input.boost = false
        car.input.handbrake = false
    }
}
