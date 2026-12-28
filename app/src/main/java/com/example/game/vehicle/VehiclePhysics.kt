package com.example.game.vehicle

import com.example.game.GameConfig
import com.example.game.RacePhase
import com.example.game.SurfaceType
import com.example.game.track.TrackGenerator
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 120 Hz arcade-sim bicycle physics model scaled by Career R&D UpgradeModifiers.
 * Handles surface modifiers, handbrake drifting, boost/ERS, barrier deflection, and car-to-car bounce.
 */
object VehiclePhysics {

    fun step(car: Vehicle, track: TrackGenerator, phase: RacePhase, dt: Float) {
        if (phase == RacePhase.COUNTDOWN) {
            car.vx = 0f; car.vz = 0f; car.forwardSpeed = 0f; car.lateralSpeed = 0f; car.speed = 0f
            car.throttleSmoothed = car.input.throttle
            car.rpm = GameConfig.RPM_IDLE + car.input.throttle * 6800f
            car.rpmFraction = ((car.rpm - GameConfig.RPM_IDLE) / (GameConfig.RPM_MAX - GameConfig.RPM_IDLE)).coerceIn(0f, 1f)
            car.gear = 1; car.boosting = false; car.isDrifting = false; car.drsActive = false
            return
        }

        val up = car.upgrades
        val sinH = sin(car.heading)
        val cosH = cos(car.heading)
        var fwd = car.vx * sinH + car.vz * cosH
        var lat = car.vx * cosH - car.vz * sinH

        val (surfGrip, surfDrag, surfCap, surfShake) = when (car.surface) {
            SurfaceType.ASPHALT -> SurfaceStats(1.0f, 1.0f, 1.0f, 0.0f)
            SurfaceType.KERB -> SurfaceStats(GameConfig.KERB_GRIP, 1.06f, GameConfig.KERB_SPEED_CAP, 0.42f)
            SurfaceType.GRASS -> SurfaceStats(GameConfig.GRASS_GRIP, GameConfig.GRASS_DRAG, GameConfig.GRASS_SPEED_CAP, 0.25f)
            SurfaceType.GRAVEL -> SurfaceStats(GameConfig.GRAVEL_GRIP, GameConfig.GRAVEL_DRAG, GameConfig.GRAVEL_SPEED_CAP, 0.50f)
        }

        // Boost / ERS scaled by ERS upgrade level
        val canBoost = car.input.boost && car.boostEnergy > 0.04f && car.input.throttle > 0.2f
        car.boosting = canBoost
        if (canBoost) {
            car.boostEnergy = max(0f, car.boostEnergy - (GameConfig.BOOST_DRAIN_PER_SEC / up.ersCapacityMult) * dt)
        } else {
            val brkBonus = if (car.input.brake > 0.2f && fwd > 10f) 1.75f else 1.0f
            car.boostEnergy = min(1f, car.boostEnergy + GameConfig.BOOST_RECHARGE_PER_SEC * up.ersRechargeMult * brkBonus * dt)
        }

        // Automatic DRS indicator on fast straights when pushing
        val curv = abs(track.samples[car.trackIndex].curvature)
        car.drsActive = curv < 0.0042f && fwd > 45f && !car.isBraking && car.input.throttle > 0.6f

        var maxSpd = GameConfig.BASE_TOP_SPEED * up.topSpeedMult * surfCap
        if (canBoost) maxSpd += GameConfig.BOOST_SPEED_BONUS
        if (car.drsActive) maxSpd += 4.5f

        val tgtThr = car.input.throttle.coerceIn(0f, 1f)
        val tgtBrk = car.input.brake.coerceIn(0f, 1f)
        car.throttleSmoothed += (tgtThr - car.throttleSmoothed) * min(1f, GameConfig.THROTTLE_RAMP * dt)
        car.isBraking = tgtBrk > 0.12f

        // Longitudinal force
        var longAccel = 0f
        if (fwd >= -0.5f) {
            val ratio = (fwd / max(1f, maxSpd)).coerceIn(0f, 1.15f)
            val curve = max(0.20f, 1f - 0.60f * ratio * ratio)
            longAccel += GameConfig.BASE_ENGINE_ACCEL * up.accelMult * curve * car.throttleSmoothed
            if (canBoost) longAccel += GameConfig.BOOST_ACCEL_BONUS * curve
            if (tgtBrk > 0.01f) longAccel -= GameConfig.BRAKE_DECEL * tgtBrk
        } else {
            if (tgtThr > 0.05f) longAccel += GameConfig.BRAKE_DECEL * 0.9f * tgtThr
            else if (tgtBrk > 0.05f && fwd > -GameConfig.REVERSE_TOP_SPEED) longAccel -= GameConfig.BASE_ENGINE_ACCEL * 0.5f * tgtBrk
        }
        if (abs(fwd) < 1.2f && tgtBrk > 0.35f && tgtThr < 0.1f) {
            longAccel = -GameConfig.BASE_ENGINE_ACCEL * 0.45f * tgtBrk
        }

        // Aero drag & rolling resistance
        longAccel -= GameConfig.AERO_DRAG * fwd * abs(fwd)
        longAccel -= surfDrag * 1.85f * (if (fwd >= 0f) 1f else -1f) * min(1f, abs(fwd) / 4f)

        fwd += longAccel * dt
        if (fwd > maxSpd) fwd -= (fwd - maxSpd) * min(1f, 5.5f * dt)
        if (fwd < -GameConfig.REVERSE_TOP_SPEED) fwd = -GameConfig.REVERSE_TOP_SPEED

        // Smooth speed-sensitive steering
        val maxSteer = max(GameConfig.MIN_STEER_ANGLE, GameConfig.MAX_STEER_ANGLE / (1f + abs(fwd) * GameConfig.STEER_SPEED_FALLOFF))
        val targetSteer = car.input.steer.coerceIn(-1f, 1f) * maxSteer
        car.steerAngle += (targetSteer - car.steerAngle) * min(1f, GameConfig.STEER_SMOOTHING * dt)

        // Downforce & lateral grip scaled by Aero & Chassis upgrades
        val downforce = GameConfig.DOWNFORCE_GRIP * up.downforceMult * fwd * fwd
        val hbMult = if (car.input.handbrake) GameConfig.DRIFT_REAR_GRIP else 1.0f
        val latGrip = (GameConfig.BASE_LATERAL_GRIP * up.lateralGripMult + downforce) * surfGrip * hbMult

        val dirSign = if (fwd >= 0f) 1f else -1f
        val rawYaw = (abs(fwd) / GameConfig.WHEELBASE) * sin(car.steerAngle) * dirSign * 1.54f
        val maxYaw = if (abs(fwd) > 2f) (latGrip / abs(fwd)) * 1.38f else 2.2f
        val clampedYaw = rawYaw.coerceIn(-maxYaw, maxYaw)
        car.angularVel += (clampedYaw - car.angularVel) * min(1f, (if (car.input.handbrake) 6.5f else 11.5f) * dt)
        car.heading = track.wrapAngle(car.heading + car.angularVel * dt)

        val damp = if (car.input.handbrake) 2.8f else (latGrip / max(6f, abs(fwd) * 0.42f))
        lat -= clampedYaw * fwd * (if (car.input.handbrake) 0.14f else 0.042f) * dt
        lat *= max(0f, 1f - damp * dt)
        val maxLat = max(2f, abs(fwd) * (if (car.input.handbrake) 0.56f else 0.25f))
        lat = lat.coerceIn(-maxLat, maxLat)
        car.isDrifting = abs(lat) > 3.1f && abs(fwd) > 16f

        // Visual pitch & roll feedback
        car.bodyPitch += ((longAccel / 45f).coerceIn(-0.4f, 0.4f) - car.bodyPitch) * min(1f, 8f * dt)
        car.bodyRoll += ((clampedYaw * fwd / 48f).coerceIn(-0.5f, 0.5f) - car.bodyRoll) * min(1f, 9f * dt)

        val ns = sin(car.heading); val nc = cos(car.heading)
        car.vx = fwd * ns + lat * nc
        car.vz = fwd * nc - lat * ns
        car.forwardSpeed = fwd; car.lateralSpeed = lat
        car.speed = hypot(car.vx.toDouble(), car.vz.toDouble()).toFloat()
        car.wheelSpin += fwd * dt * 2.8f

        // Advance world position & resolve barrier deflection
        val steps = if (car.speed > 55f) 2 else 1
        val subDt = dt / steps
        repeat(steps) {
            car.x += car.vx * subDt
            car.z += car.vz * subDt
            val info = track.getTrackInfo(car.x, car.z, car.trackIndex)
            val sp = track.samples[info.index]
            val limit = GameConfig.BARRIER_HALF_WIDTH - GameConfig.CAR_RADIUS * 0.65f
            if (abs(info.lateralOffset) > limit) {
                val sign = if (info.lateralOffset > 0f) 1f else -1f
                car.x = sp.x + sp.nx * (sign * limit)
                car.z = sp.z + sp.nz * (sign * limit)
                val vNorm = car.vx * sp.nx + car.vz * sp.nz
                if (vNorm * sign > 0f) {
                    car.vx -= sp.nx * vNorm * (1f + GameConfig.BARRIER_BOUNCE)
                    car.vz -= sp.nz * vNorm * (1f + GameConfig.BARRIER_BOUNCE)
                    car.vx *= 0.86f; car.vz *= 0.86f
                }
                // Prevent cars from getting wedged head-on against a barrier wall
                val headingDiff = track.wrapAngle(sp.heading - car.heading)
                if (abs(headingDiff) > 0.65f && abs(fwd) < 12f) {
                    car.heading = track.wrapAngle(car.heading + headingDiff.coerceIn(-0.4f, 0.4f) * subDt * 6f)
                    car.angularVel *= 0.65f
                }
            }
            car.trackIndex = info.index
            car.trackT = info.t
            car.trackS = info.s
            car.lateralOffset = info.lateralOffset
            car.y = info.y
            car.surface = info.surface
        }

        car.surfaceShake = surfShake * (car.speed / GameConfig.BASE_TOP_SPEED).coerceIn(0f, 1f)
        car.offTrack = abs(car.lateralOffset) > GameConfig.ROAD_HALF_WIDTH + GameConfig.KERB_WIDTH + 0.4f
        car.wrongWay = abs(track.wrapAngle(car.heading - track.samples[car.trackIndex].heading)) > (PI * 0.58f).toFloat() && car.speed > 4f

        // 8-speed automatic gearbox
        val absFwd = abs(fwd)
        var g = 1
        for (i in 1..8) if (absFwd >= GameConfig.GEAR_THRESHOLDS[i - 1]) g = i
        car.gear = g
        val lo = GameConfig.GEAR_THRESHOLDS[g - 1]
        val hi = GameConfig.GEAR_THRESHOLDS[g]
        val frac = ((absFwd - lo) / max(1f, hi - lo)).coerceIn(0f, 1f)
        car.rpmFraction = ((if (g == 1) 0.14f + frac * 0.86f else 0.44f + frac * 0.56f) + if (absFwd < 2f) car.throttleSmoothed * 0.5f else 0f).coerceIn(0f, 1f)
        car.rpm = GameConfig.RPM_IDLE + car.rpmFraction * (GameConfig.RPM_MAX - GameConfig.RPM_IDLE)
    }

    /** Car-to-car circle bounce collision returning impact coords if closing speed is significant. */
    fun resolveCarCollisions(cars: List<Vehicle>, onImpact: (x: Float, y: Float, z: Float, intensity: Float, involvesPlayer: Boolean) -> Unit) {
        val minDist = GameConfig.CAR_RADIUS * 1.9f
        val minDistSq = minDist * minDist
        for (i in cars.indices) {
            val a = cars[i]
            for (j in i + 1 until cars.size) {
                val b = cars[j]
                val dx = b.x - a.x
                val dz = b.z - a.z
                val dSq = dx * dx + dz * dz
                if (dSq >= minDistSq || dSq < 0.0001f) continue
                val d = kotlin.math.sqrt(dSq)
                val nx = dx / d; val nz = dz / d
                val push = (minDist - d) * 0.52f
                a.x -= nx * push; a.z -= nz * push
                b.x += nx * push; b.z += nz * push

                val rvx = b.vx - a.vx; val rvz = b.vz - a.vz
                val vn = rvx * nx + rvz * nz
                if (vn >= 0f) continue
                val imp = -(1f + GameConfig.CAR_RESTITUTION) * vn * 0.5f
                a.vx -= nx * imp; a.vz -= nz * imp
                b.vx += nx * imp; b.vz += nz * imp
                a.vx *= 0.94f; a.vz *= 0.94f
                b.vx *= 0.94f; b.vz *= 0.94f
                val closing = -vn
                if (closing > 4.5f) {
                    onImpact((a.x + b.x) * 0.5f, a.y + 0.35f, (a.z + b.z) * 0.5f, (closing / 20f).coerceIn(0.2f, 1f), a.isPlayer || b.isPlayer)
                }
            }
        }
    }

    private data class SurfaceStats(val grip: Float, val drag: Float, val cap: Float, val shake: Float)
}
