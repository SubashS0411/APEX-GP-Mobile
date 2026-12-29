package com.example.game

import com.example.game.vehicle.Vehicle
import kotlin.math.cos
import kotlin.math.sin

enum class ReplayCamStyle(val label: String) {
    DIRECTOR("DIRECTOR"),
    TRACKSIDE("TRACKSIDE"),
    DRONE("DRONE"),
    CHASE("CHASE")
}

/**
 * Zero-allocation ring-buffer race replay recorder (Phase 6).
 * Pre-allocates primitive float/boolean arrays for up to 450 samples (~45 s at 10 Hz)
 * across 4 cars so recording during live racing never allocates GC objects.
 */
class ReplayRecorder(
    val capacity: Int = 450,
    val maxCars: Int = 4
) {
    private val slotSize = capacity * maxCars
    private val timeBuf = FloatArray(capacity)
    private val xBuf = FloatArray(slotSize)
    private val yBuf = FloatArray(slotSize)
    private val zBuf = FloatArray(slotSize)
    private val hBuf = FloatArray(slotSize)
    private val spdBuf = FloatArray(slotSize)
    private val steerBuf = FloatArray(slotSize)
    private val spinBuf = FloatArray(slotSize)
    private val pitchBuf = FloatArray(slotSize)
    private val rollBuf = FloatArray(slotSize)
    private val flagBuf = ByteArray(slotSize) // bit0=boost, bit1=brake, bit2=drs

    private var writeCursor = 0
    var frameCount = 0
        private set
    private var sampleAccum = 0f

    var playbackActive = false
        private set
    var playbackPaused = false
    var playbackSpeed = 1.0f // 0.25f, 0.5f, 1.0f
    var playbackProgress = 0f // 0f..1f
    var camStyle = ReplayCamStyle.DIRECTOR

    fun clear() {
        writeCursor = 0
        frameCount = 0
        sampleAccum = 0f
        playbackActive = false
        playbackPaused = false
        playbackSpeed = 1.0f
        playbackProgress = 0f
    }

    /** Samples live car states at ~10 Hz into pre-allocated flat arrays. */
    fun maybeRecord(dt: Float, raceTimeSec: Float, cars: List<Vehicle>) {
        if (playbackActive || cars.isEmpty()) return
        sampleAccum += dt
        if (sampleAccum < 0.10f) return
        sampleAccum = (sampleAccum - 0.10f).coerceAtMost(0.10f)

        val slot = writeCursor
        timeBuf[slot] = raceTimeSec
        val base = slot * maxCars
        val count = minOf(maxCars, cars.size)
        for (i in 0 until count) {
            val c = cars[i]
            val idx = base + i
            xBuf[idx] = c.x
            yBuf[idx] = c.y
            zBuf[idx] = c.z
            hBuf[idx] = c.heading
            spdBuf[idx] = c.speed
            steerBuf[idx] = c.steerAngle
            spinBuf[idx] = c.wheelSpin
            pitchBuf[idx] = c.bodyPitch
            rollBuf[idx] = c.bodyRoll
            var f = 0
            if (c.boosting) f = f or 1
            if (c.isBraking) f = f or 2
            if (c.drsActive) f = f or 4
            flagBuf[idx] = f.toByte()
        }
        writeCursor = (writeCursor + 1) % capacity
        if (frameCount < capacity) frameCount++
    }

    fun startPlayback(): Boolean {
        if (frameCount < 2) return false
        playbackActive = true
        playbackPaused = false
        playbackSpeed = 1.0f
        playbackProgress = 0f
        return true
    }

    fun stopPlayback() {
        playbackActive = false
        playbackPaused = false
    }

    fun cycleSpeed(): Float {
        playbackSpeed = when {
            playbackSpeed >= 0.9f -> 0.5f
            playbackSpeed >= 0.4f -> 0.25f
            else -> 1.0f
        }
        return playbackSpeed
    }

    fun cycleCamStyle(): ReplayCamStyle {
        val all = ReplayCamStyle.entries
        camStyle = all[(camStyle.ordinal + 1) % all.size]
        return camStyle
    }

    fun seek(progress: Float) {
        playbackProgress = progress.coerceIn(0f, 1f)
    }

    fun stepPlayback(dt: Float, cars: List<Vehicle>): Float {
        if (!playbackActive || frameCount < 2) return 0f
        val start = if (frameCount < capacity) 0 else writeCursor
        val t0 = timeBuf[start]
        val tEnd = timeBuf[(start + frameCount - 1) % capacity]
        val duration = maxOf(0.5f, tEnd - t0)
        if (!playbackPaused) {
            playbackProgress += (dt * playbackSpeed) / duration
            if (playbackProgress > 1f) playbackProgress = 0f
        }
        applyFrameToCars(playbackProgress, cars)
        return duration * playbackProgress
    }

    fun applyFrameToCars(progress: Float, cars: List<Vehicle>) {
        if (frameCount < 2 || cars.isEmpty()) return
        val clamped = progress.coerceIn(0f, 1f)
        val start = if (frameCount < capacity) 0 else writeCursor
        val t0 = timeBuf[start]
        val tEnd = timeBuf[(start + frameCount - 1) % capacity]
        val span = tEnd - t0
        val i0: Int
        val i1: Int
        val frac: Float
        if (span > 0.05f) {
            val targetT = t0 + clamped * span
            var lo = 0
            var hi = frameCount - 2
            while (lo < hi) {
                val mid = (lo + hi + 1) ushr 1
                if (timeBuf[(start + mid) % capacity] <= targetT) lo = mid else hi = mid - 1
            }
            i0 = lo
            i1 = i0 + 1
            val ts0 = timeBuf[(start + i0) % capacity]
            val ts1 = timeBuf[(start + i1) % capacity]
            val segDt = ts1 - ts0
            frac = if (segDt > 0.0001f) ((targetT - ts0) / segDt).coerceIn(0f, 1f) else 0f
        } else {
            val fPos = clamped * (frameCount - 1)
            i0 = fPos.toInt().coerceIn(0, frameCount - 2)
            i1 = i0 + 1
            frac = fPos - i0
        }

        val s0 = (start + i0) % capacity
        val s1 = (start + i1) % capacity
        val b0 = s0 * maxCars
        val b1 = s1 * maxCars
        val count = minOf(maxCars, cars.size)

        for (i in 0 until count) {
            val c = cars[i]
            val k0 = b0 + i
            val k1 = b1 + i
            c.x = xBuf[k0] + (xBuf[k1] - xBuf[k0]) * frac
            c.y = yBuf[k0] + (yBuf[k1] - yBuf[k0]) * frac
            c.z = zBuf[k0] + (zBuf[k1] - zBuf[k0]) * frac
            c.prevX = c.x; c.prevY = c.y; c.prevZ = c.z
            val h0 = hBuf[k0]; val h1 = hBuf[k1]
            var dh = h1 - h0
            while (dh > Math.PI) dh -= (2.0 * Math.PI).toFloat()
            while (dh < -Math.PI) dh += (2.0 * Math.PI).toFloat()
            c.heading = h0 + dh * frac
            c.prevHeading = c.heading
            c.speed = spdBuf[k0] + (spdBuf[k1] - spdBuf[k0]) * frac
            c.steerAngle = steerBuf[k0] + (steerBuf[k1] - steerBuf[k0]) * frac
            c.wheelSpin = spinBuf[k0] + (spinBuf[k1] - spinBuf[k0]) * frac
            c.bodyPitch = pitchBuf[k0] + (pitchBuf[k1] - pitchBuf[k0]) * frac
            c.bodyRoll = rollBuf[k0] + (rollBuf[k1] - rollBuf[k0]) * frac
            val f = flagBuf[k0].toInt()
            c.boosting = (f and 1) != 0
            c.isBraking = (f and 2) != 0
            c.drsActive = (f and 4) != 0
        }
    }

    /** Writes TV-style replay camera coordinates into [out] = [camX, camY, camZ, camHeading]. Zero allocations. */
    fun computeCamera(hero: Vehicle, replayTimeSec: Float, out: FloatArray) {
        val style = if (camStyle == ReplayCamStyle.DIRECTOR) {
            val phase = ((replayTimeSec / 4.2f).toInt() % 3)
            when (phase) {
                0 -> ReplayCamStyle.TRACKSIDE
                1 -> ReplayCamStyle.DRONE
                else -> ReplayCamStyle.CHASE
            }
        } else camStyle

        val sh = sin(hero.heading); val ch = cos(hero.heading)
        when (style) {
            ReplayCamStyle.TRACKSIDE -> {
                val sideAngle = replayTimeSec * 0.35f
                out[0] = hero.x + ch * (9.5f + sin(sideAngle) * 3f) + sh * 4.5f
                out[1] = hero.y + 2.6f
                out[2] = hero.z - sh * (9.5f + sin(sideAngle) * 3f) + ch * 4.5f
                out[3] = kotlin.math.atan2(hero.x - out[0], hero.z - out[2])
            }
            ReplayCamStyle.DRONE -> {
                val a = replayTimeSec * 0.45f
                out[0] = hero.x + sin(a) * 14f
                out[1] = hero.y + 9.2f + sin(replayTimeSec * 0.8f) * 1.6f
                out[2] = hero.z + cos(a) * 14f
                out[3] = kotlin.math.atan2(hero.x - out[0], hero.z - out[2])
            }
            else -> {
                out[0] = hero.x - sh * 10.6f
                out[1] = hero.y + 3.6f
                out[2] = hero.z - ch * 10.6f
                out[3] = hero.heading
            }
        }
    }
}
