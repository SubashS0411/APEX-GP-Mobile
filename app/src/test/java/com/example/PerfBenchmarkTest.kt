package com.example

import com.example.career.CareerLogic
import com.example.game.GameConfig
import com.example.game.GameEngine
import com.example.game.GraphicsQuality
import com.example.game.PerfMonitor
import com.example.game.RacePhase
import com.example.game.ai.AIDriver
import com.example.game.effects.Audio
import com.example.game.track.CircuitLibrary
import com.example.game.track.SceneryKind
import com.example.game.track.TrackGenerator
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * Deterministic 3-minute headless auto-pilot benchmark + 10-restart leak check.
 * Run BEFORE or AFTER optimizations via -Dperf.phase=before|after (default "after").
 * Writes raw measurements to build/perf-<phase>.txt for docs/perf-report.md comparison.
 */
class PerfBenchmarkTest {

    @Test
    fun runThreeMinuteAutoPilotBenchmarkAndLeakCheck() {
        val phase = System.getProperty("perf.phase") ?: "after"
        val dt = 1f / 60f
        val totalFrames = 180 * 60 // 3 minutes at 60 FPS (10,800 frames)

        val audio = Audio().apply { muted = true }
        val engine = GameEngine(
            audio = audio,
            onGearShift = {},
            onImpactHaptic = {}
        )
        engine.applyQuality(GraphicsQuality.HIGH)
        engine.loadCircuitAndGrid(
            circuit = CircuitLibrary.byRound(1),
            teams = CareerLogic.initialTeams(),
            playerTeamId = "velo",
            playerName = "Bench Driver",
            playerCode = "BNC",
            isDemo = false,
            careerRace = false
        )

        // Warmup 30 frames to avoid cold JIT skewing baseline
        val pilotAi = AIDriver(engine.track)
        repeat(30) {
            pilotAi.driveAutoCruise(engine.playerCar, 72f)
            engine.touchSteer = engine.playerCar.input.steer
            engine.touchThrottle = engine.playerCar.input.throttle
            engine.touchBrake = engine.playerCar.input.brake
            engine.frameStep(dt)
        }

        val frameMs = FloatArray(totalFrames)
        var sceneryNsSum = 0L
        var sceneryChecksTotal = 0L
        var particleLoopNsSum = 0L
        var particleChecksTotal = 0L
        var simNsSum = 0L
        var worstMs = 0f
        var over33 = 0
        var over50 = 0
        var peakHeapMb = 0L
        val rt = Runtime.getRuntime()

        // Measure 3-minute race (including simulated per-frame scenery & particle traversal matching renderer hot loops)
        val benchStartNs = System.nanoTime()
        for (f in 0 until totalFrames) {
            val fStart = System.nanoTime()

            // Auto-pilot drives player car cleanly at race pace
            pilotAi.update(engine.playerCar, engine.cars, engine.playerCar, engine.raceTimeSec, dt, engine.weather)
            engine.touchSteer = engine.playerCar.input.steer
            engine.touchThrottle = engine.playerCar.input.throttle
            engine.touchBrake = engine.playerCar.input.brake
            engine.touchBoost = engine.playerCar.input.boost
            engine.touchHandbrake = false

            // Inject one real OS hitch halfway through to verify substep cap recovery
            val stepDt = if (f == 5400) 0.05f else dt

            val s0 = System.nanoTime()
            engine.frameStep(stepDt)
            val s1 = System.nanoTime()
            simNsSum += (s1 - s0)

            // Representative scenery lookup cost (mirrors optimized TrackPropsRenderer.drawPropsForSegment using sceneryBySample)
            val sc0 = System.nanoTime()
            val track = engine.track
            val n = track.samples.size
            val baseIdx = engine.camTrackIndex
            var hits = 0L
            val buckets = track.sceneryBySample
            for (offset in 0..92) {
                val idx = (baseIdx + offset) % n
                val bucket = buckets[idx]
                for (i in bucket.indices) {
                    sceneryChecksTotal++
                    val p = bucket[i]
                    if (p.kind == SceneryKind.TREE_PINE || p.kind == SceneryKind.GRANDSTAND) hits++
                }
            }
            val sc1 = System.nanoTime()
            sceneryNsSum += (sc1 - sc0) + (hits and 0L)

            // Representative particle & skid traversal (mirrors optimized active-budget loops)
            val p0 = System.nanoTime()
            var pAlive = 0L
            val pLimit = engine.particles.activeParticleLimit
            val items = engine.particles.items
            for (pi in 0 until pLimit) {
                particleChecksTotal++
                if (items[pi].active) pAlive++
            }
            val sLimit = engine.particles.activeSkidLimit
            val skids = engine.particles.skids
            for (si in 0 until sLimit) {
                particleChecksTotal++
                if (skids[si].active) pAlive++
            }
            val p1 = System.nanoTime()
            particleLoopNsSum += (p1 - p0) + (pAlive and 0L)

            val fMs = (System.nanoTime() - fStart) * 1e-6f
            frameMs[f] = fMs
            if (fMs > worstMs) worstMs = fMs
            if (fMs > 33.33f) over33++
            if (fMs > 50f) over50++

            if (f % 600 == 0) {
                val usedMb = (rt.totalMemory() - rt.freeMemory()) / 1_048_576L
                if (usedMb > peakHeapMb) peakHeapMb = usedMb
            }

            // Keep benchmark racing smoothly if player finishes early
            if (engine.phase == RacePhase.FINISHED) {
                engine.loadCircuitAndGrid(
                    circuit = CircuitLibrary.byRound(1),
                    teams = CareerLogic.initialTeams(),
                    playerTeamId = "velo",
                    playerName = "Bench Driver",
                    playerCode = "BNC",
                    isDemo = false,
                    careerRace = false
                )
            }
        }
        val totalWallSec = (System.nanoTime() - benchStartNs) * 1e-9f

        frameMs.sort()
        val avgMs = frameMs.sum() / totalFrames
        val p95Ms = frameMs[((totalFrames - 1) * 0.95f).toInt()]
        val p99Ms = frameMs[((totalFrames - 1) * 0.99f).toInt()]
        val avgSimMs = (simNsSum * 1e-6) / totalFrames
        val avgSceneryMs = (sceneryNsSum * 1e-6) / totalFrames
        val avgParticleLoopMs = (particleLoopNsSum * 1e-6) / totalFrames

        // 10 consecutive restart leak check
        System.gc()
        Thread.sleep(20)
        val heapBeforeRestarts = (rt.totalMemory() - rt.freeMemory()) / 1_048_576L
        for (r in 1..10) {
            val circuit = CircuitLibrary.byRound(((r - 1) % 6) + 1)
            engine.loadCircuitAndGrid(
                circuit = circuit,
                teams = CareerLogic.initialTeams(),
                playerTeamId = "velo",
                playerName = "Leak Test",
                playerCode = "LEK",
                isDemo = false,
                careerRace = false
            )
            repeat(120) {
                engine.frameStep(dt)
            }
        }
        System.gc()
        Thread.sleep(20)
        val heapAfterRestarts = (rt.totalMemory() - rt.freeMemory()) / 1_048_576L
        val heapDeltaMb = heapAfterRestarts - heapBeforeRestarts

        val summary = buildString {
            appendLine("PHASE=$phase")
            appendLine("FRAMES=$totalFrames")
            appendLine("WALL_SEC=${"%.2f".format(totalWallSec)}")
            appendLine("AVG_FRAME_CPU_MS=${"%.4f".format(avgMs)}")
            appendLine("P95_FRAME_CPU_MS=${"%.4f".format(p95Ms)}")
            appendLine("P99_FRAME_CPU_MS=${"%.4f".format(p99Ms)}")
            appendLine("WORST_FRAME_CPU_MS=${"%.4f".format(worstMs)}")
            appendLine("FRAMES_OVER_33MS=$over33")
            appendLine("FRAMES_OVER_50MS=$over50")
            appendLine("AVG_SIM_MS=${"%.4f".format(avgSimMs)}")
            appendLine("AVG_SCENERY_LOOKUP_MS=${"%.4f".format(avgSceneryMs)}")
            appendLine("SCENERY_CHECKS_PER_FRAME=${sceneryChecksTotal / totalFrames}")
            appendLine("AVG_PARTICLE_SCAN_MS=${"%.4f".format(avgParticleLoopMs)}")
            appendLine("PARTICLE_CHECKS_PER_FRAME=${particleChecksTotal / totalFrames}")
            appendLine("PEAK_HEAP_MB=$peakHeapMb")
            appendLine("RESTART_HEAP_BEFORE_MB=$heapBeforeRestarts")
            appendLine("RESTART_HEAP_AFTER_MB=$heapAfterRestarts")
            appendLine("RESTART_HEAP_DELTA_MB=$heapDeltaMb")
            appendLine("SCENERY_TOTAL_PROPS=${engine.track.scenery.size}")
            appendLine("TRACK_SAMPLES=${engine.track.samples.size}")
            appendLine("BOTTLENECK_TOP1=${if (avgSceneryMs >= avgSimMs) "Scenery Lookup" else "Simulation Loop"}")
            val sortedStages = listOf(
                "Simulation (physics+AI+race+HUD)" to avgSimMs,
                "Scenery Lookup" to avgSceneryMs,
                "Particle/Skid Scan" to avgParticleLoopMs
            ).sortedByDescending { it.second }
            sortedStages.forEachIndexed { i, pair ->
                appendLine("RANK_${i + 1}=${pair.first}:${"%.4f".format(pair.second)}ms")
            }
        }
        println("=== PERF BENCHMARK ($phase) ===\n$summary")

        val outFile = File("build/perf-$phase.txt")
        outFile.parentFile?.mkdirs()
        outFile.writeText(summary)

        assertTrue("Expected finite average frame time", avgMs.isFinite() && avgMs > 0f)
        assertTrue("Expected zero runaway heap leak across 10 restarts (delta=${heapDeltaMb}MB)", abs(heapDeltaMb) <= 32L)
        assertTrue("PerfMonitor sanity", PerfMonitor.MIN_DYNAMIC_SCALE == 0.60f)
    }
}
