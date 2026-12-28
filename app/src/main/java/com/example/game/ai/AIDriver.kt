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
            cornerSpeeds[i] = min(GameConfig.BASE_TOP_SPEED * 0.98f, sqrt((GameConfig.BASE_LATERAL_GRIP * 1.15f) / k))
        }
        val segLen = track.totalLength / n
        repeat(2) {
            for (i in n - 1 downTo 0) {
                val next = cornerSpeeds[(i + 1) % n]
                val allowed = sqrt(next * next + 2f * GameConfig.AI_BRAKE_BUDGET * segLen)
                if (allowed < cornerSpeeds[i]) cornerSpeeds[i] = allowed
            }
        }
        repeat(2) {
            for (i in 0 until n) {
                val cur = cornerSpeeds[i]
                val reach = sqrt(cur * cur + 2f * GameConfig.AI_ACCEL_BUDGET * segLen)
                val next = (i + 1) % n
                if (reach < cornerSpeeds[next]) cornerSpeeds[next] = reach
            }
        }
    }

    fun update(car: Vehicle, cars: List<Vehicle>, player: Vehicle, raceTimeSec: Float, dt: Float) {
        if (car.finished) {
            driveAutoCruise(car, 26f)
            return
        }

        // Stuck-car protection: respawn cleanly on racing line if near zero for 3 seconds
        if (raceTimeSec > 3.5f && car.speed < GameConfig.AI_STUCK_SPEED) {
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

        // Subtle lateral variation per car and per lap so AI never forms a rigid train
        val lapWave = sin(car.lap * 1.7f + car.aiLaneSeed * 3.1f) * 1.6f
        var desiredLat = (optimalOffset[car.trackIndex] + lapWave).coerceIn(-5.2f, 5.2f)

        // Simple overtaking/avoidance around cars directly ahead
        val len = track.totalLength
        for (other in cars) {
            if (other === car) continue
            var ds = other.trackS - car.trackS
            if (ds < -len * 0.5f) ds += len
            if (ds > len * 0.5f) ds -= len
            if (ds in 2f..20f && abs(other.lateralOffset - car.lateralOffset) < 2.8f) {
                desiredLat = if (other.lateralOffset > 0f) other.lateralOffset - 3.2f else other.lateralOffset + 3.2f
                desiredLat = desiredLat.coerceIn(-5.2f, 5.2f)
            }
        }

        car.aiBlendedLat += (desiredLat - car.aiBlendedLat) * min(1f, 3.8f * dt)

        val spdNorm = (car.speed / GameConfig.BASE_TOP_SPEED).coerceIn(0f, 1f)
        val lookM = GameConfig.AI_LOOKAHEAD_MIN + (GameConfig.AI_LOOKAHEAD_MAX - GameConfig.AI_LOOKAHEAD_MIN) * spdNorm
        val segLen = track.totalLength / n
        val lookIdx = (car.trackIndex + max(3, (lookM / segLen).toInt())) % n
        val tgt = track.samples[lookIdx]
        val tx = tgt.x + tgt.nx * car.aiBlendedLat
        val tz = tgt.z + tgt.nz * car.aiBlendedLat

        // Occasional tiny human imperfection
        if (car.aiMistakeTimer > 0f) {
            car.aiMistakeTimer -= dt
        } else if (raceTimeSec > 8f && ((raceTimeSec * 10f).toInt() + car.number) % 137 == 0) {
            car.aiMistakeTimer = 0.45f
            car.aiMistakeBias = (sin(raceTimeSec * 7.3f + car.aiLaneSeed) * 0.14f)
        } else {
            car.aiMistakeBias = 0f
        }

        val err = track.wrapAngle(atan2(tx - car.x, tz - car.z) - car.heading) + car.aiMistakeBias
        car.input.steer = (err * 2.2f).coerceIn(-1f, 1f)

        // Mild rubber-banding so races stay exciting & fair
        val progDiff = player.totalProgress - car.totalProgress
        val rb = 1f + (progDiff * 0.25f).coerceIn(-GameConfig.AI_RUBBER_BAND_MAX, GameConfig.AI_RUBBER_BAND_MAX)
        val aheadSpd = min(cornerSpeeds[car.trackIndex], cornerSpeeds[lookIdx])
        var targetSpd = aheadSpd * car.baseAiPace * rb
        if (raceTimeSec < 7.5f) targetSpd = min(targetSpd, GameConfig.BASE_TOP_SPEED * 0.78f)

        val delta = targetSpd - car.forwardSpeed
        if (delta >= 0f) {
            car.input.throttle = (0.35f + delta * 0.08f).coerceIn(0.25f, 1f)
            car.input.brake = 0f
        } else {
            car.input.throttle = 0f
            car.input.brake = (-delta * 0.065f).coerceIn(0f, 1f)
        }
        car.input.boost = car.boostEnergy > 0.45f && abs(track.samples[car.trackIndex].curvature) < 0.004f && raceTimeSec > 8f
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
