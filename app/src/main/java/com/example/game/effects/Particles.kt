package com.example.game.effects

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

enum class ParticleKind { SMOKE, SPARK, FLAME, HEAT, SPRAY, DUST, DEBRIS, BACKFIRE }

class Particle {
    var active = false
    var kind = ParticleKind.SMOKE
    var x = 0f; var y = 0f; var z = 0f
    var vx = 0f; var vy = 0f; var vz = 0f
    var life = 0f; var maxLife = 0.5f; var size = 0.4f
    var intensity = 1f
    var isCoolFlame = false
}

class SkidMark {
    var active = false
    var x = 0f; var y = 0f; var z = 0f
    var x2 = 0f; var z2 = 0f
    var alpha = 0.58f
    var width = 0.24f
}

/**
 * Zero-allocation pooled particle system for lit tyre smoke, spark trails, boost flame,
 * exhaust heat haze, and accumulating asphalt skid marks. Respects active quality budgets.
 */
class Particles(maxParticles: Int = 160, maxSkids: Int = 220) {
    val items = Array(maxParticles) { Particle() }
    val skids = Array(maxSkids) { SkidMark() }
    var activeParticleLimit: Int = maxParticles
    var activeSkidLimit: Int = maxSkids
    var activeCount: Int = 0
        private set

    private var pCursor = 0
    private var sCursor = 0
    private var seed = 4321

    private fun rand(): Float {
        seed = seed * 1103515245 + 12345
        return ((seed ushr 16) and 0x7FFF) / 32767f
    }

    var isPrewarmed: Boolean = false
        private set

    init {
        prewarm()
    }

    /** Touches every pooled slot once at startup so effect bursts never trigger allocations or GC stalls. */
    fun prewarm() {
        for (i in items.indices) {
            val p = items[i]
            p.active = false
            p.life = 0f
            p.maxLife = 0.5f
            p.x = 0f; p.y = 0f; p.z = 0f
            p.vx = 0f; p.vy = 0f; p.vz = 0f
            p.intensity = 1f
            p.isCoolFlame = false
        }
        for (i in skids.indices) {
            val s = skids[i]
            s.active = false
            s.alpha = 0f
            s.x = 0f; s.y = 0f; s.z = 0f
            s.x2 = 0f; s.z2 = 0f
        }
        isPrewarmed = true
    }

    fun applyBudget(maxP: Int, maxS: Int) {
        val newP = maxP.coerceIn(16, items.size)
        val newS = maxS.coerceIn(20, skids.size)
        if (newP < activeParticleLimit) {
            for (i in newP until items.size) items[i].active = false
        }
        if (newS < activeSkidLimit) {
            for (i in newS until skids.size) skids[i].active = false
        }
        activeParticleLimit = newP
        activeSkidLimit = newS
        if (pCursor >= activeParticleLimit) pCursor = 0
        if (sCursor >= activeSkidLimit) sCursor = 0
    }

    fun emit(kind: ParticleKind, x: Float, y: Float, z: Float, vx: Float, vy: Float, vz: Float, size: Float, life: Float) {
        val limit = activeParticleLimit
        val p = items[pCursor]; pCursor = (pCursor + 1) % limit
        p.active = true; p.kind = kind
        p.x = x + (rand() - 0.5f) * 0.35f; p.y = y; p.z = z + (rand() - 0.5f) * 0.35f
        p.vx = vx + (rand() - 0.5f) * 1.8f; p.vy = vy + rand() * 1.2f; p.vz = vz + (rand() - 0.5f) * 1.8f
        p.size = size; p.maxLife = life; p.life = 0f
        p.intensity = 1f; p.isCoolFlame = false
    }

    /**
     * Emits a directional exhaust flame & backfire burst from the tailpipe exit.
     * Downshifts produce fiery amber-orange pops with hot embers and subtle smoke wisps;
     * high-RPM upshifts emit crisp blue-white ignition-cut tongues.
     */
    fun emitBackfire(
        x: Float, y: Float, z: Float,
        carVx: Float, carVz: Float,
        backDirX: Float, backDirZ: Float,
        intensity: Float,
        isDownshift: Boolean,
        tierScale: Int = 2 // 0=LOW, 1=MED, 2=HIGH/ULTRA
    ) {
        val clampedInt = intensity.coerceIn(0.4f, 1.4f)
        val flameCount = when {
            tierScale <= 0 -> 1
            tierScale == 1 -> if (isDownshift) 2 else 1
            else -> if (isDownshift) 4 else 2
        }
        val ejectBase = if (isDownshift) 6.5f + clampedInt * 5.0f else 8.5f + clampedInt * 4.5f
        val baseSize = if (isDownshift) 0.28f * clampedInt else 0.23f * clampedInt
        val baseLife = if (isDownshift) 0.14f + 0.06f * rand() else 0.10f + 0.04f * rand()

        for (i in 0 until flameCount) {
            val limit = activeParticleLimit
            val p = items[pCursor]; pCursor = (pCursor + 1) % limit
            val spread = (rand() - 0.5f) * 1.4f
            val ej = ejectBase * (0.72f + rand() * 0.55f)
            p.active = true
            p.kind = ParticleKind.BACKFIRE
            p.x = x + (rand() - 0.5f) * 0.08f
            p.y = y + (rand() - 0.5f) * 0.06f
            p.z = z + (rand() - 0.5f) * 0.08f
            p.vx = carVx * 0.32f + backDirX * ej + backDirZ * spread
            p.vy = 0.22f + (rand() - 0.35f) * 1.1f
            p.vz = carVz * 0.32f + backDirZ * ej - backDirX * spread
            p.size = baseSize * (0.78f + rand() * 0.42f)
            p.maxLife = baseLife * (0.8f + rand() * 0.4f)
            p.life = 0f
            p.intensity = clampedInt
            p.isCoolFlame = !isDownshift
        }

        // Trailing ember sparks on downshifts (Medium+) and crisp spark flick on high-RPM upshifts (High/Ultra)
        val sparkCount = when {
            isDownshift && tierScale >= 2 -> 3
            isDownshift && tierScale == 1 -> 1
            !isDownshift && tierScale >= 2 -> 1
            else -> 0
        }
        for (i in 0 until sparkCount) {
            val ej = ejectBase * (1.05f + rand() * 0.65f)
            val spread = (rand() - 0.5f) * 2.8f
            val p = items[pCursor]; pCursor = (pCursor + 1) % activeParticleLimit
            p.active = true
            p.kind = ParticleKind.SPARK
            p.x = x + (rand() - 0.5f) * 0.06f
            p.y = y + (rand() - 0.5f) * 0.06f
            p.z = z + (rand() - 0.5f) * 0.06f
            p.vx = carVx * 0.25f + backDirX * ej + backDirZ * spread
            p.vy = 0.8f + rand() * 2.2f
            p.vz = carVz * 0.25f + backDirZ * ej - backDirX * spread
            p.size = 0.12f
            p.maxLife = 0.18f + rand() * 0.12f
            p.life = 0f
            p.intensity = clampedInt
            p.isCoolFlame = false
        }

        // Small unburnt-fuel exhaust smoke puff on hard downshift (High/Ultra)
        if (isDownshift && tierScale >= 2) {
            val p = items[pCursor]; pCursor = (pCursor + 1) % activeParticleLimit
            p.active = true
            p.kind = ParticleKind.SMOKE
            p.x = x; p.y = y + 0.04f; p.z = z
            p.vx = carVx * 0.18f + backDirX * 3.2f
            p.vy = 0.85f
            p.vz = carVz * 0.18f + backDirZ * 3.2f
            p.size = 0.26f
            p.maxLife = 0.30f
            p.life = 0f
            p.intensity = 0.6f
            p.isCoolFlame = false
        }
    }

    fun emitSparks(x: Float, y: Float, z: Float, count: Int = 8) {
        repeat(count) {
            val a = rand() * 6.28318f; val s = 5.5f + rand() * 13.5f
            emit(ParticleKind.SPARK, x, y, z, cos(a) * s, 2.4f + rand() * 5.2f, sin(a) * s, 0.16f, 0.34f + rand() * 0.12f)
        }
    }

    fun emitDust(x: Float, y: Float, z: Float, vx: Float, vz: Float, size: Float = 0.56f, life: Float = 0.58f) {
        emit(ParticleKind.DUST, x, y, z, vx, 0.65f + rand() * 0.6f, vz, size, life)
    }

    fun emitDebris(x: Float, y: Float, z: Float, vx: Float, vz: Float, count: Int = 2) {
        repeat(count) {
            val a = rand() * 6.28318f; val s = 2.0f + rand() * 4.5f
            emit(ParticleKind.DEBRIS, x, y, z, vx + cos(a) * s, 2.2f + rand() * 2.8f, vz + sin(a) * s, 0.14f, 0.42f)
        }
    }

    fun addSkid(x1: Float, y: Float, z1: Float, x2: Float, z2: Float, width: Float = 0.24f, alpha: Float = 0.56f) {
        val limit = activeSkidLimit
        val sk = skids[sCursor]; sCursor = (sCursor + 1) % limit
        sk.active = true; sk.x = x1; sk.y = y; sk.z = z1; sk.x2 = x2; sk.z2 = z2
        sk.width = width; sk.alpha = alpha
    }

    fun step(dt: Float) {
        var alive = 0
        val pLimit = activeParticleLimit
        // Frame-rate-independent decay factors matching the original 60 FPS tuning
        val d94 = exp(-3.713f * dt)
        val d92 = exp(-5.003f * dt)
        val d91 = exp(-5.659f * dt)
        val d95 = exp(-3.078f * dt)
        val d88 = exp(-7.670f * dt)
        val d86 = exp(-9.049f * dt)
        for (i in 0 until pLimit) {
            val p = items[i]
            if (!p.active) continue
            p.life += dt
            if (p.life >= p.maxLife) {
                p.active = false
                continue
            }
            alive++
            p.x += p.vx * dt; p.y += p.vy * dt; p.z += p.vz * dt
            when (p.kind) {
                ParticleKind.SPARK -> p.vy -= 14f * dt
                ParticleKind.SMOKE -> {
                    p.vx *= d94; p.vz *= d94; p.size += dt * 1.9f
                }
                ParticleKind.FLAME -> { p.size *= d92 }
                ParticleKind.HEAT -> {
                    p.vy += 1.4f * dt
                    p.size += dt * 1.2f
                }
                ParticleKind.SPRAY -> {
                    p.vy -= 5.2f * dt
                    p.vx *= d92; p.vz *= d92
                    p.size += dt * 1.45f
                }
                ParticleKind.DUST -> {
                    p.vx *= d91; p.vz *= d91
                    p.vy *= d95
                    p.size += dt * 2.15f
                }
                ParticleKind.DEBRIS -> {
                    p.vy -= 12.5f * dt
                    if (p.y < 0.04f) {
                        p.y = 0.04f
                        p.vy = -p.vy * 0.35f
                        p.vx *= 0.72f; p.vz *= 0.72f
                    }
                }
                ParticleKind.BACKFIRE -> {
                    // Combusting exhaust tongue expands rapidly then tapers sharply against rushing air
                    p.vx *= d88; p.vz *= d88
                    p.vy += 0.9f * dt
                    if (p.life < p.maxLife * 0.32f) {
                        p.size += dt * 1.15f
                    } else {
                        p.size *= d86
                    }
                }
            }
        }
        activeCount = alive
        val sLimit = activeSkidLimit
        for (i in 0 until sLimit) {
            val sk = skids[i]
            if (!sk.active) continue
            sk.alpha -= dt * 0.024f // Fade smoothly after braking zones & drifts
            if (sk.alpha <= 0f) sk.active = false
        }
    }

    fun clear() {
        for (p in items) p.active = false
        for (s in skids) s.active = false
        pCursor = 0
        sCursor = 0
        activeCount = 0
        seed = 4321
    }
}
