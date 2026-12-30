package com.example

import com.example.career.CareerLogic
import com.example.career.NegotiationOutcome
import com.example.game.AssistLevel
import com.example.game.GameConfig
import com.example.game.GameEngine
import com.example.game.GraphicsQuality
import com.example.game.HandlingPreset
import com.example.game.PitLaneSystem
import com.example.game.PitState
import com.example.game.RacePhase
import com.example.game.TyreCompound
import com.example.game.WeatherPreset
import com.example.game.WeatherSystem
import com.example.game.effects.Audio
import com.example.game.track.CircuitLibrary
import com.example.game.track.TrackGenerator
import com.example.game.vehicle.Vehicle
import com.example.game.vehicle.VehiclePhysics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class BugFixRegressionTest {

    @Test
    fun allSixCircuitsHaveNoSelfIntersectionsAndClearNonAdjacentSpacing() {
        for (def in CircuitLibrary.circuits) {
            val track = TrackGenerator(def)
            val s = track.samples
            val n = s.size
            for (i in 0 until n) {
                val ax = s[i].x; val az = s[i].z
                val bx = s[(i + 1) % n].x; val bz = s[(i + 1) % n].z
                for (j in i + 45 until n) {
                    if ((i - j + n) % n < 45 || (j - i + n) % n < 45) continue
                    val cx = s[j].x; val cz = s[j].z
                    val dx = s[(j + 1) % n].x; val dz = s[(j + 1) % n].z
                    val d = hypot((ax - cx).toDouble(), (az - cz).toDouble()).toFloat()
                    assertTrue(
                        "${def.id} non-adjacent segments $i and $j too close: $d m",
                        d > GameConfig.BARRIER_HALF_WIDTH * 2f
                    )
                    val crosses =
                        ccw(ax, az, cx, cz, dx, dz) != ccw(bx, bz, cx, cz, dx, dz) &&
                        ccw(ax, az, bx, bz, cx, cz) != ccw(ax, az, bx, bz, dx, dz)
                    assertFalse("${def.id} intersects at segments $i and $j", crosses)
                }
            }
        }
    }

    private fun ccw(ax: Float, az: Float, bx: Float, bz: Float, cx: Float, cz: Float): Boolean =
        (cz - az) * (bx - ax) > (bz - az) * (cx - ax)

    @Test
    fun reverseDrivingAcceleratesPastStuckThreshold() {
        val track = TrackGenerator(CircuitLibrary.byRound(1))
        val sp = track.samples[10]
        val car = Vehicle(
            id = "p", code = "TST", name = "Test", teamId = "velo", number = 1,
            colorArgb = 0xFFE11D2EL, accentArgb = 0xFFFFFFFFL, isPlayer = true, baseAiPace = 1f
        ).apply {
            x = sp.x; y = sp.y; z = sp.z; heading = sp.heading
            trackIndex = sp.index; trackT = sp.t; trackS = sp.s
            input.brake = 1f
            input.throttle = 0f
        }
        repeat(240) { // 2 seconds @ 120 Hz
            VehiclePhysics.step(car, track, RacePhase.RACING, GameConfig.FIXED_DT, 0f, AssistLevel.MEDIUM, HandlingPreset.BALANCED)
        }
        assertTrue("Expected reverse speed < -5 m/s, got ${car.forwardSpeed}", car.forwardSpeed < -5f)
    }

    @Test
    fun lateralWeightTransferLoadsOutsideWheelsInRightTurn() {
        val track = TrackGenerator(CircuitLibrary.byRound(1))
        val sp = track.samples[10]
        val car = Vehicle(
            id = "p", code = "TST", name = "Test", teamId = "velo", number = 1,
            colorArgb = 0xFFE11D2EL, accentArgb = 0xFFFFFFFFL, isPlayer = true, baseAiPace = 1f
        ).apply {
            x = sp.x; y = sp.y; z = sp.z; heading = sp.heading
            vx = sin(sp.heading) * 40f; vz = cos(sp.heading) * 40f
            trackIndex = sp.index; trackT = sp.t; trackS = sp.s
            lastLatAccel = 20f // Accelerating right (+lat) -> outside left wheels (FL/RL) carry more load
        }
        VehiclePhysics.step(car, track, RacePhase.RACING, GameConfig.FIXED_DT, 0f, AssistLevel.PRO, HandlingPreset.BALANCED)
        val fl = car.telemetry.wheels[0].loadN
        val fr = car.telemetry.wheels[1].loadN
        val rl = car.telemetry.wheels[2].loadN
        val rr = car.telemetry.wheels[3].loadN
        assertTrue("Expected FL ($fl) > FR ($fr) in right turn", fl > fr)
        assertTrue("Expected RL ($rl) > RR ($rr) in right turn", rl > rr)
    }

    @Test
    fun carCollisionYawTorqueDeflectsAwayNotIntoOtherCar() {
        val a = Vehicle(
            id = "a", code = "A", name = "A", teamId = "velo", number = 1,
            colorArgb = 0xFFE11D2EL, accentArgb = 0xFFFFFFFFL, isPlayer = true, baseAiPace = 1f
        ).apply {
            x = 0f; z = 0f; heading = 0f; vx = 10f; vz = 0f
        }
        val b = Vehicle(
            id = "b", code = "B", name = "B", teamId = "aero", number = 2,
            colorArgb = 0xFF00D2E6L, accentArgb = 0xFFFFFFFFL, isPlayer = false, baseAiPace = 1f
        ).apply {
            // B sits ahead-right of A, overlapping A's front-right corner -> A gets pushed left (-X)
            x = 1.6f; z = 2.0f; heading = 0f; vx = 0f; vz = 0f
        }
        VehiclePhysics.resolveCarCollisions(listOf(a, b)) { _, _, _, _, _ -> }
        assertTrue("Front-right impact pushed left should rotate A nose left (angularVel < 0), got ${a.angularVel}", a.angularVel < 0f)
    }

    @Test
    fun kerbNearStartFinishDoesNotHijackIntoPitStopAndPlayerCompoundIsPreserved() {
        val track = TrackGenerator(CircuitLibrary.byRound(1))
        val weather = WeatherSystem().apply { reset(WeatherPreset.DRY, 1, 1) }

        // Test 1: Right kerb clip inside pit box zone (t = 0.975, lat = 7.8) must NOT trigger pit stop
        val kerbCar = Vehicle(
            id = "p", code = "P", name = "P", teamId = "velo", number = 1,
            colorArgb = 0xFFE11D2EL, accentArgb = 0xFFFFFFFFL, isPlayer = true, baseAiPace = 1f
        ).apply {
            trackIndex = 936; trackT = 0.975f; lateralOffset = 7.8f; forwardSpeed = 75f
            pitState = PitState.ON_TRACK
        }
        PitLaneSystem.updateCar(kerbCar, track, weather, GameConfig.FIXED_DT)
        assertEquals(PitState.ON_TRACK, kerbCar.pitState)

        // Test 2: Player manually selecting INTERMEDIATE in DRY weather keeps INTERMEDIATE when pitting
        val pitCar = Vehicle(
            id = "p2", code = "P2", name = "P2", teamId = "velo", number = 2,
            colorArgb = 0xFFE11D2EL, accentArgb = 0xFFFFFFFFL, isPlayer = true, baseAiPace = 1f
        ).apply {
            trackIndex = 880; trackT = 0.90f; lateralOffset = GameConfig.PIT_BOX_TARGET_LAT; forwardSpeed = 18f
            pitState = PitState.ON_TRACK
            pitTargetCompound = TyreCompound.INTERMEDIATE
            pitCompoundManuallySelected = true
        }
        PitLaneSystem.updateCar(pitCar, track, weather, GameConfig.FIXED_DT)
        assertEquals(PitState.IN_LANE, pitCar.pitState)
        assertEquals(TyreCompound.INTERMEDIATE, pitCar.pitTargetCompound)
        pitCar.trackT = 0.975f
        PitLaneSystem.updateCar(pitCar, track, weather, GameConfig.FIXED_DT)
        assertEquals(PitState.BOXED, pitCar.pitState)
        assertEquals(TyreCompound.INTERMEDIATE, pitCar.pitTargetCompound)
    }

    @Test
    fun eightSpeedGearboxEngagesTopGearAtHighSpeed() {
        val track = TrackGenerator(CircuitLibrary.byRound(1))
        val sp = track.samples[0]
        val car = Vehicle(
            id = "p", code = "TST", name = "Test", teamId = "velo", number = 1,
            colorArgb = 0xFFE11D2EL, accentArgb = 0xFFFFFFFFL, isPlayer = true, baseAiPace = 1f
        ).apply {
            x = sp.x; y = sp.y; z = sp.z; heading = sp.heading
            trackIndex = sp.index; trackT = sp.t; trackS = sp.s
            vx = sin(sp.heading) * 90f; vz = cos(sp.heading) * 90f
            input.throttle = 1f
        }
        repeat(120) {
            VehiclePhysics.step(car, track, RacePhase.RACING, GameConfig.FIXED_DT, 0f, AssistLevel.PRO, HandlingPreset.BALANCED)
        }
        assertTrue("Expected gear 7 or 8 near 90 m/s, got gear=${car.gear}", car.gear >= 7)
    }

    @Test
    fun lowQualityStillEmitsPlayerParticles() {
        val engine = GameEngine(Audio(), onGearShift = {}, onImpactHaptic = {})
        engine.applyQuality(GraphicsQuality.LOW)
        engine.loadCircuitAndGrid(
            circuit = CircuitLibrary.byRound(1),
            teams = CareerLogic.initialTeams(),
            playerTeamId = "velo",
            playerName = "Test",
            playerCode = "TST",
            isDemo = false,
            careerRace = false
        )
        engine.particles.clear()
        engine.playerCar.boosting = true
        engine.playerCar.speed = 50f
        val method = GameEngine::class.java.getDeclaredMethod("emitParticles")
        method.isAccessible = true
        method.invoke(engine)
        val hasFlame = engine.particles.items.any { it.active && it.kind == com.example.game.effects.ParticleKind.FLAME }
        assertTrue("Player boost flame should emit even on LOW graphics quality", hasFlame)
    }

    @Test
    fun negotiationRejectsWhenPatienceHitsZero() {
        val team = CareerLogic.initialTeams().first()
        val offer = CareerLogic.createContractOfferForTeam(team, reputation = 20, status = "OFFER").copy(patience = 36)
        val outcome = CareerLogic.evaluateNegotiation(
            baseOffer = offer,
            team = team,
            reputation = 20,
            requestedSalary = offer.baseSalaryPerRace * 3,
            requestedWinBonus = offer.winBonus * 3,
            requestedSeasons = 2
        )
        assertTrue("Expected Rejected when patience drains to 0, got $outcome", outcome is NegotiationOutcome.Rejected)
    }

    @Test
    fun trackSampleAtSUsesArcLength() {
        val track = TrackGenerator(CircuitLibrary.byRound(1))
        val targetS = track.totalLength * 0.42f
        val sp = track.sampleAtS(targetS)
        val next = track.samples[(sp.index + 1) % track.samples.size]
        val segLen = if (next.s > sp.s) next.s - sp.s else track.totalLength - sp.s
        assertTrue("sampleAtS off by too much: target=$targetS actual=${sp.s} segLen=$segLen", abs(targetS - sp.s) <= segLen + 0.01f)
    }
}
