package com.example.game.effects

import kotlin.math.cos
import kotlin.math.sin

enum class ParticleKind { SMOKE, SPARK, FLAME, HEAT }

class Particle {
    var active = false
    var kind = ParticleKind.SMOKE
    var x = 0f; var y = 0f; var z = 0f
    var vx = 0f; var vy = 0f; var vz = 0f
    var life = 0f; var maxLife = 0.5f; var size = 0.4f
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

    fun applyBudget(maxP: Int, maxS: Int) {
        activeParticleLimit = maxP.coerceIn(16, items.size)
        activeSkidLimit = maxS.coerceIn(20, skids.size)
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
    }

    fun emitSparks(x: Float, y: Float, z: Float, count: Int = 8) {
        repeat(count) {
            val a = rand() * 6.28318f; val s = 4f + rand() * 11f
            emit(ParticleKind.SPARK, x, y, z, cos(a) * s, 2.2f + rand() * 4.5f, sin(a) * s, 0.17f, 0.34f)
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
        for (i in 0 until items.size) {
            val p = items[i]
            if (!p.active) continue
            p.life += dt
            if (p.life >= p.maxLife || i >= activeParticleLimit) {
                p.active = false
                continue
            }
            alive++
            p.x += p.vx * dt; p.y += p.vy * dt; p.z += p.vz * dt
            when (p.kind) {
                ParticleKind.SPARK -> p.vy -= 14f * dt
                ParticleKind.SMOKE -> {
                    p.vx *= 0.94f; p.vz *= 0.94f; p.size += dt * 1.9f
                }
                ParticleKind.FLAME -> { p.size *= 0.92f }
                ParticleKind.HEAT -> {
                    p.vy += 1.4f * dt
                    p.size += dt * 1.2f
                }
            }
        }
        activeCount = alive
        for (i in 0 until skids.size) {
            val sk = skids[i]
            if (!sk.active) continue
            if (i >= activeSkidLimit) {
                sk.active = false
                continue
            }
            sk.alpha -= dt * 0.018f // Accumulate visibly across braking zones & corner exits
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
