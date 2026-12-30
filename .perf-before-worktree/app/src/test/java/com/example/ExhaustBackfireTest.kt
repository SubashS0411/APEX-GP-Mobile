package com.example

import com.example.game.GraphicsQuality
import com.example.game.effects.Audio
import com.example.game.effects.ParticleKind
import com.example.game.effects.Particles
import com.example.game.GameEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExhaustBackfireTest {

    @Test
    fun downshiftAndUpshiftBackfiresRespectColorTemperatureAndQualityBudgets() {
        val pool = Particles(maxParticles = 64, maxSkids = 32)
        pool.applyBudget(64, 32)

        // Hard downshift at High/Ultra -> fiery amber-orange flames + sparks + smoke puff
        pool.emitBackfire(
            x = 0f, y = 0.31f, z = -2.56f,
            carVx = 0f, carVz = 45f,
            backDirX = 0f, backDirZ = -1f,
            intensity = 1.0f,
            isDownshift = true,
            tierScale = 2
        )
        val downFlames = pool.items.filter { it.active && it.kind == ParticleKind.BACKFIRE }
        val downSparks = pool.items.filter { it.active && it.kind == ParticleKind.SPARK }
        val downSmoke = pool.items.filter { it.active && it.kind == ParticleKind.SMOKE }
        assertEquals(4, downFlames.size)
        assertEquals(3, downSparks.size)
        assertEquals(1, downSmoke.size)
        assertTrue("Downshift flames must be warm amber-orange", downFlames.all { !it.isCoolFlame })

        // Verify expansion then taper kinematics
        val initSize = downFlames.first().size
        pool.step(0.02f)
        assertTrue("Backfire flame expands shortly after ignition", downFlames.first().size > initSize)
        repeat(15) { pool.step(0.02f) }
        assertEquals("Backfire burst clears cleanly after short lifetime", 0, pool.items.count { it.active && it.kind == ParticleKind.BACKFIRE })

        // High-RPM upshift at High/Ultra -> cool electric blue-white ignition-cut flames
        pool.clear()
        pool.emitBackfire(
            x = 0f, y = 0.31f, z = -2.56f,
            carVx = 0f, carVz = 62f,
            backDirX = 0f, backDirZ = -1f,
            intensity = 0.9f,
            isDownshift = false,
            tierScale = 2
        )
        val upFlames = pool.items.filter { it.active && it.kind == ParticleKind.BACKFIRE }
        assertEquals(2, upFlames.size)
        assertTrue("Upshift flames must be cool electric blue", upFlames.all { it.isCoolFlame })

        // Low quality tier strictly caps emission to 1 core pop with zero sparks/smoke
        pool.clear()
        pool.emitBackfire(0f, 0.31f, -2.56f, 0f, 45f, 0f, -1f, 1.0f, isDownshift = true, tierScale = 0)
        assertEquals(1, pool.items.count { it.active && it.kind == ParticleKind.BACKFIRE })
        assertEquals(0, pool.items.count { it.active && it.kind == ParticleKind.SPARK })
        assertEquals(0, pool.items.count { it.active && it.kind == ParticleKind.SMOKE })
    }

    @Test
    fun gameEngineTriggersBackfireOnHardDownshiftAndHighRpmUpshift() {
        val engine = GameEngine(Audio(), onGearShift = {}, onImpactHaptic = {})
        engine.applyQuality(GraphicsQuality.HIGH)
        engine.loadCircuitAndGrid(
            circuit = com.example.game.track.CircuitLibrary.byRound(1),
            teams = com.example.career.CareerLogic.initialTeams(),
            playerTeamId = "velo",
            playerName = "Test Driver",
            playerCode = "TST",
            isDemo = false,
            careerRace = false
        )
        // Advance past countdown into active racing
        var steps = 0
        while (engine.phase == com.example.game.RacePhase.COUNTDOWN && steps < 480) {
            engine.frameStep(1f / 60f)
            steps++
        }

        val car = engine.playerCar
        // Simulate a hard downshift while braking at speed
        car.prevGearVisual = 5
        car.gear = 4
        car.prevRpmFracVisual = 0.62f
        car.speed = 48f
        car.isBraking = true
        car.exhaustFlash = 0f
        engine.particles.clear()

        // Invoke private updateExhaustEffects via reflection or step without overwriting gear
        val method = GameEngine::class.java.getDeclaredMethod("updateExhaustEffects", Float::class.javaPrimitiveType)
        method.isAccessible = true
        method.invoke(engine, 1f / 60f)

        assertTrue("Hard downshift must ignite exhaustFlash", car.exhaustFlash > 0.6f)
        assertFalse("Downshift exhaust flare must be warm amber", car.exhaustIsBlue)
        assertTrue(
            "Hard downshift must emit pooled BACKFIRE particles",
            engine.particles.items.any { it.active && it.kind == ParticleKind.BACKFIRE && !it.isCoolFlame }
        )

        // Simulate a high-RPM upshift
        car.prevGearVisual = 3
        car.gear = 4
        car.prevRpmFracVisual = 0.91f
        car.speed = 55f
        car.isBraking = false
        car.exhaustFlash = 0f
        engine.particles.clear()

        method.invoke(engine, 1f / 60f)
        assertTrue("High-RPM upshift must ignite exhaustFlash", car.exhaustFlash > 0.6f)
        assertTrue("High-RPM upshift flare must be electric blue", car.exhaustIsBlue)
        assertTrue(
            "High-RPM upshift must emit cool blue BACKFIRE particles",
            engine.particles.items.any { it.active && it.kind == ParticleKind.BACKFIRE && it.isCoolFlame }
        )

        // Gentle low-RPM shift must NOT trigger a backfire
        car.prevGearVisual = 2
        car.gear = 3
        car.prevRpmFracVisual = 0.45f
        car.boosting = false
        car.exhaustFlash = 0f
        engine.particles.clear()

        method.invoke(engine, 1f / 60f)
        assertEquals(0f, car.exhaustFlash, 1e-4f)
        assertEquals(0, engine.particles.items.count { it.active && it.kind == ParticleKind.BACKFIRE })
    }
}
