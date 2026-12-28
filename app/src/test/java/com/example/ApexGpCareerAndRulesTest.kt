package com.example

import com.example.career.CareerLogic
import com.example.career.NegotiationOutcome
import com.example.career.UpgradeDepartment
import com.example.game.GameConfig
import com.example.game.RacePhase
import com.example.game.ai.AIDriver
import com.example.game.track.CheckpointSystem
import com.example.game.track.CircuitLibrary
import com.example.game.track.TrackGenerator
import com.example.game.vehicle.Vehicle
import com.example.game.vehicle.VehiclePhysics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApexGpCareerAndRulesTest {

    @Test
    fun allSixProceduralCircuitsGenerateClosedLoops() {
        assertEquals(6, CircuitLibrary.circuits.size)
        for (def in CircuitLibrary.circuits) {
            val track = TrackGenerator(def)
            assertEquals(GameConfig.TRACK_SAMPLES, track.samples.size)
            assertTrue("Track ${def.id} too short", track.totalLength > 900f)
            assertTrue("Track ${def.id} should have scenery", track.scenery.isNotEmpty())
            val info = track.getTrackInfo(track.samples[0].x, track.samples[0].z, 0)
            assertTrue("Track ${def.id} centerline offset should be tiny", kotlin.math.abs(info.lateralOffset) < 0.2f)
        }
    }

    @Test
    fun checkpointsRejectReverseLapAndAcceptOrderedLap() {
        val cp = CheckpointSystem()
        var mask = 0
        var last = GameConfig.CHECKPOINT_COUNT - 1

        // Reversing over the finish line must NOT count a lap
        val reverseCross = cp.update(prevT = 0.02f, newT = 0.98f, passedMask = mask, lastGate = last) { m, l ->
            mask = m; last = l
        }
        assertFalse(reverseCross)

        // Driving straight across finish line without hitting checkpoints must NOT count
        val cheatCross = cp.update(prevT = 0.98f, newT = 0.02f, passedMask = mask, lastGate = last) { m, l ->
            mask = m; last = l
        }
        assertFalse(cheatCross)

        // Driving sequentially through all 12 gates and crossing start/finish DOES count
        var lapCounted = false
        for (i in 0 until GameConfig.CHECKPOINT_COUNT) {
            val prevT = i / GameConfig.CHECKPOINT_COUNT.toFloat()
            val newT = ((i + 1) % GameConfig.CHECKPOINT_COUNT) / GameConfig.CHECKPOINT_COUNT.toFloat()
            val done = cp.update(prevT = prevT, newT = newT, passedMask = mask, lastGate = last) { m, l ->
                mask = m; last = l
            }
            if (done) lapCounted = true
        }
        assertTrue(lapCounted)
    }

    @Test
    fun vehicleHoldsDuringCountdownAndAcceleratesOnGreen() {
        val track = TrackGenerator(CircuitLibrary.byRound(1))
        val car = Vehicle(
            id = "player", code = "MER", name = "A. Mercer", teamId = "velo",
            number = 16, colorArgb = 0xFFE11D2EL, accentArgb = 0xFFFFFFFFL,
            isPlayer = true, baseAiPace = 1f,
            upgrades = CareerLogic.modifiersForTeam(CareerLogic.initialTeams().first())
        )
        val s0 = track.samples[0]
        car.x = s0.x; car.y = s0.y; car.z = s0.z; car.heading = s0.heading
        car.input.throttle = 1f

        repeat(60) { VehiclePhysics.step(car, track, RacePhase.COUNTDOWN, GameConfig.FIXED_DT) }
        assertTrue("Car must stay stopped during countdown", car.speed < 0.01f)

        repeat(180) { VehiclePhysics.step(car, track, RacePhase.RACING, GameConfig.FIXED_DT) }
        assertTrue("Car must accelerate strongly on green", car.speed > 20f)
        assertTrue("Gear must upshift as speed builds", car.gear >= 2)
    }

    @Test
    fun carCollisionSeparatesOverlappingVehicles() {
        val a = Vehicle("a", "AAA", "Driver A", "velo", 1, 0xFFFF0000L, 0xFFFFFFFFL, true, 1f, CareerLogic.modifiersForTeam(CareerLogic.initialTeams().first()))
        val b = Vehicle("b", "BBB", "Driver B", "aero", 2, 0xFF00E5FFL, 0xFFFFFFFFL, false, 1f, CareerLogic.modifiersForTeam(CareerLogic.initialTeams()[1]))
        a.x = 0f; a.z = 0f; a.vx = 10f
        b.x = 1.0f; b.z = 0f; b.vx = -5f

        var hit = false
        VehiclePhysics.resolveCarCollisions(listOf(a, b)) { _, _, _, _, involvesPlayer ->
            if (involvesPlayer) hit = true
        }
        assertTrue(hit)
        assertTrue(kotlin.math.abs(b.x - a.x) >= GameConfig.CAR_RADIUS * 1.9f)
    }

    @Test
    fun aiDriverSlowsForTightCorners() {
        val track = TrackGenerator(CircuitLibrary.byRound(1))
        val ai = AIDriver(track)
        val maxCurvSample = track.samples.maxBy { kotlin.math.abs(it.curvature) }
        val straightSample = track.samples.minBy { kotlin.math.abs(it.curvature) }
        val cornerSpeed = ai.cornerSpeeds[maxCurvSample.index]
        val straightSpeed = ai.cornerSpeeds[straightSample.index]
        assertTrue("AI should brake for corners compared to straights", cornerSpeed < straightSpeed)
    }

    @Test
    fun rdUpgradesScalePhysicsModifiers() {
        val baseTeam = CareerLogic.initialTeams().last()
        val baseMods = CareerLogic.modifiersForTeam(baseTeam)
        val upgraded = CareerLogic.applyUpgrade(
            CareerLogic.applyUpgrade(
                CareerLogic.applyUpgrade(
                    CareerLogic.applyUpgrade(baseTeam, UpgradeDepartment.POWER),
                    UpgradeDepartment.AERO
                ),
                UpgradeDepartment.CHASSIS
            ),
            UpgradeDepartment.ERS
        )
        val upMods = CareerLogic.modifiersForTeam(upgraded)

        assertTrue(upMods.topSpeedMult > baseMods.topSpeedMult)
        assertTrue(upMods.accelMult > baseMods.accelMult)
        assertTrue(upMods.downforceMult > baseMods.downforceMult)
        assertTrue(upMods.lateralGripMult > baseMods.lateralGripMult)
        assertTrue(upMods.ersCapacityMult > baseMods.ersCapacityMult)
        assertTrue(upMods.ersRechargeMult > baseMods.ersRechargeMult)
    }

    @Test
    fun negotiationSupportsAcceptCounterAndReject() {
        val team = CareerLogic.initialTeams().first { it.id == "solaris" }
        val baseOffer = CareerLogic.createContractOfferForTeam(team, reputation = 45)

        val accepted = CareerLogic.evaluateNegotiation(
            baseOffer = baseOffer,
            team = team,
            reputation = 45,
            requestedSalary = baseOffer.baseSalaryPerRace,
            requestedWinBonus = baseOffer.winBonus,
            requestedSeasons = 1
        )
        assertTrue(accepted is NegotiationOutcome.Accepted)

        val countered = CareerLogic.evaluateNegotiation(
            baseOffer = baseOffer,
            team = team,
            reputation = 45,
            requestedSalary = baseOffer.baseSalaryPerRace * 2,
            requestedWinBonus = baseOffer.winBonus * 2,
            requestedSeasons = 2
        )
        assertTrue(countered is NegotiationOutcome.CounterOffer)
        val afterCounter = (countered as NegotiationOutcome.CounterOffer).counter
        assertTrue(afterCounter.patience < baseOffer.patience)

        val rejected = CareerLogic.evaluateNegotiation(
            baseOffer = afterCounter.copy(patience = 20),
            team = team,
            reputation = 45,
            requestedSalary = baseOffer.baseSalaryPerRace * 3,
            requestedWinBonus = baseOffer.winBonus * 3,
            requestedSeasons = 2
        )
        assertTrue(rejected is NegotiationOutcome.Rejected)
    }

    @Test
    fun weekendPayoutAndOffSeasonAiEvolutionWork() {
        val teams = CareerLogic.initialTeams()
        val contract = CareerLogic.createContractOfferForTeam(teams.first(), reputation = 65, status = "ACTIVE")
        val p1Fl = CareerLogic.calculateWeekendPayout(finishPosition = 1, gotFastestLap = true, contract = contract)
        assertEquals(26, p1Fl.championshipPoints) // 25 + 1 FL
        assertTrue(p1Fl.fastestLapBonus)
        assertEquals(140_000 + contract.baseSalaryPerRace + contract.winBonus + contract.podiumBonus, p1Fl.totalMoney)

        val p4NoFl = CareerLogic.calculateWeekendPayout(finishPosition = 4, gotFastestLap = false, contract = contract)
        assertEquals(12, p4NoFl.championshipPoints)

        val evolved = CareerLogic.evolveAiTeamsForNewSeason(teams.map { it.copy(constructorPoints = 50) }, playerTeamId = "nord", season = 2)
        assertTrue(evolved.all { it.constructorPoints == 0 })
        val oldVelo = teams.first { it.id == "velo" }
        val newVelo = evolved.first { it.id == "velo" }
        assertTrue(newVelo.baseAiPace > oldVelo.baseAiPace)
    }

    @Test
    fun stageTwoQualityTiersAndAtmospherePresetsWork() {
        val low = com.example.game.GraphicsQuality.LOW
        val med = com.example.game.GraphicsQuality.MEDIUM
        val high = com.example.game.GraphicsQuality.HIGH
        val ultra = com.example.game.GraphicsQuality.ULTRA

        assertTrue(low.aheadSegments < med.aheadSegments && med.aheadSegments < high.aheadSegments && high.aheadSegments < ultra.aheadSegments)
        assertTrue(low.maxParticles < ultra.maxParticles)
        assertEquals(high, ultra.lowerTier())
        assertEquals(med, high.lowerTier())
        assertEquals(low, med.lowerTier())
        assertEquals(null, low.lowerTier())

        val dayTheme = CircuitLibrary.byRound(1).theme
        val nightAtm = com.example.ui.render.AtmosphereManager.resolve(dayTheme, com.example.game.TimeOfDayPreset.NIGHT)
        val middayAtm = com.example.ui.render.AtmosphereManager.resolve(dayTheme, com.example.game.TimeOfDayPreset.MIDDAY)
        val goldenAtm = com.example.ui.render.AtmosphereManager.resolve(dayTheme, com.example.game.TimeOfDayPreset.GOLDEN_HOUR)
        val sunsetAtm = com.example.ui.render.AtmosphereManager.resolve(dayTheme, com.example.game.TimeOfDayPreset.SUNSET)

        assertTrue(nightAtm.isNight && nightAtm.floodlightsOn && nightAtm.starAlpha > 0.8f)
        assertFalse(middayAtm.isNight || middayAtm.floodlightsOn)
        assertTrue(goldenAtm.sunFlareAlpha > middayAtm.sunFlareAlpha)
        assertTrue(sunsetAtm.floodlightsOn && sunsetAtm.starAlpha > 0f)
    }

    @Test
    fun stageTwoExpandedSceneryPopulatesTracksideDetails() {
        val track = TrackGenerator(CircuitLibrary.byRound(1))
        val kinds = track.scenery.map { it.kind }.toSet()
        assertTrue(kinds.contains(com.example.game.track.SceneryKind.PIT_BUILDING))
        assertTrue(kinds.contains(com.example.game.track.SceneryKind.RACE_CONTROL))
        assertTrue(kinds.contains(com.example.game.track.SceneryKind.GRANDSTAND))
        assertTrue(kinds.contains(com.example.game.track.SceneryKind.BRIDGE))
        assertTrue(kinds.contains(com.example.game.track.SceneryKind.LED_SCREEN))
        assertTrue(kinds.contains(com.example.game.track.SceneryKind.DISTANCE_MARKER))
        assertTrue(kinds.contains(com.example.game.track.SceneryKind.CORNER_SIGN))
        assertTrue(kinds.contains(com.example.game.track.SceneryKind.DRS_SIGN))
        assertTrue(kinds.contains(com.example.game.track.SceneryKind.TYRE_WALL))
        assertTrue(kinds.contains(com.example.game.track.SceneryKind.MARSHAL_POST))
        assertTrue(kinds.contains(com.example.game.track.SceneryKind.FLAG_POINT))
        assertTrue(kinds.contains(com.example.game.track.SceneryKind.TREE_PINE))
        assertTrue(kinds.contains(com.example.game.track.SceneryKind.TREE_OAK))
        assertTrue(kinds.contains(com.example.game.track.SceneryKind.TREE_CYPRESS))
    }

    @Test
    fun fiveConsecutiveRestartsResetAllEngineStateCleanly() {
        val engine = com.example.game.GameEngine(
            audio = com.example.game.effects.Audio(),
            onGearShift = {},
            onImpactHaptic = {}
        )
        val teams = CareerLogic.initialTeams()
        val circuit = CircuitLibrary.byRound(1)
        repeat(5) {
            engine.loadCircuitAndGrid(circuit, teams, "velo", "A. Mercer", "MER", isDemo = false, careerRace = false)
            assertEquals(RacePhase.COUNTDOWN, engine.phase)
            assertEquals(0f, engine.raceTimeSec, 0.0001f)
            assertEquals(0, engine.countdownLights)
            assertEquals(0, engine.particles.activeCount)
            assertEquals(1, engine.playerCar.lap)
            assertEquals(0f, engine.playerCar.speed, 0.0001f)
            assertEquals(0f, engine.playerCar.bodyPitch, 0.0001f)
            assertEquals(0f, engine.playerCar.bodyRoll, 0.0001f)
            assertEquals(0f, engine.playerCar.aiStuckTimer, 0.0001f)
            // Simulate a bit of throttle/steering/particles before next restart
            engine.touchThrottle = 1f
            engine.touchSteer = 0.8f
            engine.particles.emit(com.example.game.effects.ParticleKind.SMOKE, 0f, 0f, 0f, 0f, 1f, 0f, 0.5f, 1f)
            repeat(10) { engine.frameStep(1f / 60f) }
        }
        // Final clean restart check
        engine.loadCircuitAndGrid(circuit, teams, "velo", "A. Mercer", "MER", isDemo = false, careerRace = false)
        assertEquals(0f, engine.touchThrottle, 0.0001f)
        assertEquals(0f, engine.touchSteer, 0.0001f)
        assertTrue(engine.particles.items.none { it.active })
        assertTrue(engine.particles.skids.none { it.active })
    }

    @Test
    fun perfMonitorSuggestsLowerQualityAfterFiveSecondsBelow40Fps() {
        val monitor = com.example.game.PerfMonitor()
        val q = com.example.game.GraphicsQuality.HIGH
        // Feed ~30 FPS frames (dt = 1/30f) for 5.2 seconds
        repeat(160) {
            monitor.recordFrame(1f / 30f, q, isRacing = true)
        }
        assertEquals(com.example.game.GraphicsQuality.MEDIUM, monitor.suggestedLowerQuality(q))
        monitor.dismissSuggestion(q)
        assertEquals(null, monitor.suggestedLowerQuality(q))
    }
}
