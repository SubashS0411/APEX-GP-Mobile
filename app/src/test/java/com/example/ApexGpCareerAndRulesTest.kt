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

        repeat(540) { VehiclePhysics.step(car, track, RacePhase.RACING, GameConfig.FIXED_DT) }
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
        assertTrue(kotlin.math.abs(b.x - a.x) >= GameConfig.CAR_WIDTH_M * 0.98f)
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
        assertEquals(0f, engine.playerCar.tyreWear, 0.0001f)
        assertEquals(com.example.game.PitState.ON_TRACK, engine.playerCar.pitState)
        assertEquals(0, engine.playerCar.pitStopsCompleted)
        assertEquals(0f, engine.weather.wetness, 0.0001f)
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

    @Test
    fun weatherSystemHandlesDryWetAndDynamicShower() {
        val ws = com.example.game.WeatherSystem()

        ws.reset(com.example.game.WeatherPreset.DRY, circuitRound = 1, raceSeed = 1)
        repeat(120) { ws.step(it * 0.5f, 0.5f) }
        assertEquals(com.example.game.WeatherCondition.DRY, ws.condition)
        assertEquals(0f, ws.wetness, 0.001f)
        assertEquals(com.example.game.TyreCompound.SLICK, ws.recommendedCompound())

        ws.reset(com.example.game.WeatherPreset.WET, circuitRound = 1, raceSeed = 1)
        assertTrue(ws.rainIntensity > 0.5f && ws.wetness > 0.5f)
        assertEquals(com.example.game.TyreCompound.INTERMEDIATE, ws.recommendedCompound())

        ws.reset(com.example.game.WeatherPreset.DYNAMIC, circuitRound = 1, raceSeed = 1)
        assertEquals(com.example.game.WeatherCondition.DRY, ws.condition)
        // Advance to mid-race heavy shower window (~70s)
        var t = 0f
        repeat(140) {
            t += 0.5f
            ws.step(t, 0.5f)
        }
        assertTrue("Dynamic shower should wet the track", ws.wetness >= GameConfig.WET_CROSSOVER_THRESHOLD)
        assertEquals(com.example.game.TyreCompound.INTERMEDIATE, ws.recommendedCompound())
    }

    @Test
    fun tyreGripMultiplierFavorsSlickDryAndInterWet() {
        val slickDry = com.example.game.PitLaneSystem.tyreGripMultiplier(com.example.game.TyreCompound.SLICK, wetness = 0f, wear = 0f)
        val interDry = com.example.game.PitLaneSystem.tyreGripMultiplier(com.example.game.TyreCompound.INTERMEDIATE, wetness = 0f, wear = 0f)
        val slickWet = com.example.game.PitLaneSystem.tyreGripMultiplier(com.example.game.TyreCompound.SLICK, wetness = 0.9f, wear = 0f)
        val interWet = com.example.game.PitLaneSystem.tyreGripMultiplier(com.example.game.TyreCompound.INTERMEDIATE, wetness = 0.9f, wear = 0f)
        val slickWorn = com.example.game.PitLaneSystem.tyreGripMultiplier(com.example.game.TyreCompound.SLICK, wetness = 0f, wear = 0.8f)

        assertTrue("Slick must beat Inter on dry track", slickDry > interDry)
        assertTrue("Inter must beat Slick on wet track", interWet > slickWet)
        assertTrue("Worn tyre must lose grip", slickWorn < slickDry)
    }

    @Test
    fun pitLaneStopTakesTwoPointFiveSecondsAndSwapsCompound() {
        val track = TrackGenerator(CircuitLibrary.byRound(1))
        val ws = com.example.game.WeatherSystem().apply { reset(com.example.game.WeatherPreset.WET) }
        val car = Vehicle(
            id = "player", code = "MER", name = "A. Mercer", teamId = "velo",
            number = 16, colorArgb = 0xFFE11D2EL, accentArgb = 0xFFFFFFFFL,
            isPlayer = true, baseAiPace = 1f,
            upgrades = CareerLogic.modifiersForTeam(CareerLogic.initialTeams().first())
        )
        // Enter pit lane on worn slicks during heavy rain
        car.tyreCompound = com.example.game.TyreCompound.SLICK
        car.tyreWear = 0.65f
        car.trackT = 0.90f
        car.trackIndex = (0.90f * track.samples.size).toInt()
        car.lateralOffset = GameConfig.PIT_BOX_TARGET_LAT
        car.forwardSpeed = 20f

        com.example.game.PitLaneSystem.updateCar(car, track, ws, 0.05f)
        assertEquals(com.example.game.PitState.IN_LANE, car.pitState)

        // Roll into pit box
        car.trackT = 0.975f
        car.trackIndex = (0.975f * track.samples.size).toInt()
        com.example.game.PitLaneSystem.updateCar(car, track, ws, 0.05f)
        assertEquals(com.example.game.PitState.BOXED, car.pitState)
        assertEquals(GameConfig.PIT_STOP_DURATION_SEC, car.pitTimerSec, 0.01f)

        // Hold for 2.6 seconds to complete 2.5s stop
        var completed = false
        repeat(26) {
            com.example.game.PitLaneSystem.updateCar(car, track, ws, 0.1f) { completed = true }
        }
        assertTrue(completed)
        assertEquals(com.example.game.TyreCompound.INTERMEDIATE, car.tyreCompound)
        assertEquals(0f, car.tyreWear, 0.001f)
        assertEquals(1, car.pitStopsCompleted)
        assertEquals(com.example.game.PitState.EXITING, car.pitState)
    }

    @Test
    fun aiDriverRequestsPitStopWhenTyreMismatchesWetTrack() {
        val track = TrackGenerator(CircuitLibrary.byRound(1))
        val ai = AIDriver(track)
        val ws = com.example.game.WeatherSystem().apply { reset(com.example.game.WeatherPreset.WET) }
        val aiCar = Vehicle(
            id = "ai1", code = "AEX", name = "Rival", teamId = "aero",
            number = 1, colorArgb = 0xFF00E5FFL, accentArgb = 0xFFFFFFFFL,
            isPlayer = false, baseAiPace = 1f,
            upgrades = CareerLogic.modifiersForTeam(CareerLogic.initialTeams().first())
        ).apply {
            tyreCompound = com.example.game.TyreCompound.SLICK
            lap = 1
        }
        repeat(60) {
            ai.update(aiCar, listOf(aiCar), aiCar, raceTimeSec = 20f + it * 0.1f, dt = 0.1f, weather = ws)
        }
        assertTrue("AI should request pit stop for Inters in heavy rain", aiCar.aiWantsPit)
    }

    @Test
    fun dopplerRadarModelWorksAcrossAllSixCircuitsAndQualityTiers() {
        val model = com.example.ui.render.DopplerRadarModel()

        // DRY preset keeps scope clear
        val drySnap = com.example.game.WeatherSnapshot(
            preset = com.example.game.WeatherPreset.DRY,
            condition = com.example.game.WeatherCondition.DRY,
            rainIntensity = 0f,
            wetness = 0f,
            forecastText = "DRY SKIES"
        )
        model.update(1, drySnap, 10f, com.example.game.GraphicsQuality.HIGH)
        assertEquals(0, model.activeCellCount)
        assertEquals(0, model.alertLevel)

        // Incoming DYNAMIC shower within 10s raises alert level & glides front closer
        val incomingSnap = com.example.game.WeatherSnapshot(
            preset = com.example.game.WeatherPreset.DYNAMIC,
            condition = com.example.game.WeatherCondition.DRY,
            rainIntensity = 0f,
            wetness = 0f,
            forecastText = "RAIN IN 9s · BOX!"
        )
        model.update(2, incomingSnap, 25f, com.example.game.GraphicsQuality.HIGH)
        assertEquals(1, model.alertLevel)
        assertTrue(model.activeCellCount > 0)

        // Heavy rain scales cell count strictly by quality tier across all 6 circuits
        val heavySnap = com.example.game.WeatherSnapshot(
            preset = com.example.game.WeatherPreset.WET,
            condition = com.example.game.WeatherCondition.HEAVY_RAIN,
            rainIntensity = 0.9f,
            wetness = 0.85f,
            forecastText = "HEAVY RAIN"
        )
        val windXSeen = HashSet<Int>()
        for (round in 1..6) {
            model.update(round, heavySnap, 40f, com.example.game.GraphicsQuality.LOW)
            assertEquals(4, model.activeCellCount)
            model.update(round, heavySnap, 40f, com.example.game.GraphicsQuality.MEDIUM)
            assertEquals(7, model.activeCellCount)
            model.update(round, heavySnap, 40f, com.example.game.GraphicsQuality.HIGH)
            assertEquals(10, model.activeCellCount)
            assertEquals(2, model.alertLevel)
            assertTrue("Storm core should reach red intensity >= 0.76", model.cells.any { it.active && it.intensity >= 0.76f })
            windXSeen.add((model.windDirX * 100f).toInt())
        }
        assertEquals("Each of the 6 circuits should get a distinct wind vector", 6, windXSeen.size)

        // Drying phase shifts front away from center
        val dryingSnap = com.example.game.WeatherSnapshot(
            preset = com.example.game.WeatherPreset.DYNAMIC,
            condition = com.example.game.WeatherCondition.DRYING,
            rainIntensity = 0.05f,
            wetness = 0.25f,
            forecastText = "TRACK DRYING"
        )
        model.update(1, dryingSnap, 110f, com.example.game.GraphicsQuality.ULTRA)
        assertTrue(model.stormFrontOffset > 0.6f)
    }

    @Test
    fun goldenHourBroadcastDefaultAppliesWhilePreservingAllPresets() {
        val dayTheme = CircuitLibrary.byRound(1).theme
        val autoAtm = com.example.ui.render.AtmosphereManager.resolve(dayTheme, com.example.game.TimeOfDayPreset.AUTO)
        val middayAtm = com.example.ui.render.AtmosphereManager.resolve(dayTheme, com.example.game.TimeOfDayPreset.MIDDAY)
        val sunsetAtm = com.example.ui.render.AtmosphereManager.resolve(dayTheme, com.example.game.TimeOfDayPreset.SUNSET)
        val nightAtm = com.example.ui.render.AtmosphereManager.resolve(dayTheme, com.example.game.TimeOfDayPreset.NIGHT)

        assertFalse(autoAtm.isNight)
        assertEquals(0xFF28416EL, autoAtm.skyTopArgb)
        assertTrue(autoAtm.sunFlareAlpha > middayAtm.sunFlareAlpha)
        assertTrue(sunsetAtm.floodlightsOn)
        assertTrue(nightAtm.isNight)
    }

    @Test
    fun tenConsecutiveRestartsLeakNoStateOrParticles() {
        val engine = com.example.game.GameEngine(
            audio = com.example.game.effects.Audio(),
            onGearShift = {},
            onImpactHaptic = {}
        )
        val teams = CareerLogic.initialTeams()
        repeat(10) { idx ->
            val circuit = CircuitLibrary.byRound((idx % 6) + 1)
            engine.loadCircuitAndGrid(circuit, teams, "velo", "A. Mercer", "MER", isDemo = false, careerRace = false)
            assertEquals(4, engine.cars.size)
            assertEquals(0, engine.particles.activeCount)
            assertEquals(0f, engine.weather.wetness, 0.0001f)
            assertEquals(0, engine.playerCar.pitStopsCompleted)
            engine.particles.emit(com.example.game.effects.ParticleKind.SPRAY, 0f, 0f, 0f, 0f, 1f, 0f, 0.4f, 1f)
            repeat(6) { engine.frameStep(1f / 60f) }
        }
        val finalCircuit = CircuitLibrary.byRound(1)
        engine.loadCircuitAndGrid(finalCircuit, teams, "velo", "A. Mercer", "MER", isDemo = false, careerRace = false)
        assertEquals(4, engine.cars.size)
        assertEquals(0, engine.particles.activeCount)
        assertTrue(engine.particles.items.none { it.active })
        assertTrue(engine.particles.skids.none { it.active })
    }

    @Test
    fun deviceTierDetectorClassifiesLowMediumHighAndPixelCaps() {
        assertEquals(
            com.example.game.GraphicsQuality.LOW,
            com.example.ui.render.DeviceTierDetector.classify(totalRamMb = 2048L, cpuCores = 4, benchScoreMs = 40f)
        )
        assertEquals(
            com.example.game.GraphicsQuality.MEDIUM,
            com.example.ui.render.DeviceTierDetector.classify(totalRamMb = 4096L, cpuCores = 6, benchScoreMs = 18f)
        )
        assertEquals(
            com.example.game.GraphicsQuality.HIGH,
            com.example.ui.render.DeviceTierDetector.classify(totalRamMb = 8192L, cpuCores = 8, benchScoreMs = 5f)
        )
        assertEquals(1.0f, com.example.ui.render.DeviceTierDetector.pixelRatioCap(com.example.game.GraphicsQuality.LOW), 0.001f)
        assertEquals(1.25f, com.example.ui.render.DeviceTierDetector.pixelRatioCap(com.example.game.GraphicsQuality.MEDIUM), 0.001f)
        assertEquals(1.5f, com.example.ui.render.DeviceTierDetector.pixelRatioCap(com.example.game.GraphicsQuality.HIGH), 0.001f)
        assertEquals(128, com.example.ui.render.DeviceTierDetector.envMapSize(com.example.game.GraphicsQuality.LOW))
        assertEquals(256, com.example.ui.render.DeviceTierDetector.envMapSize(com.example.game.GraphicsQuality.MEDIUM))
        assertEquals(512, com.example.ui.render.DeviceTierDetector.envMapSize(com.example.game.GraphicsQuality.HIGH))
    }

    @Test
    fun perfMonitorDynamicScaleScalesDownAndRecovers() {
        val pm = com.example.game.PerfMonitor()
        // Sustained 25 FPS (0.04 s/frame) should pull dynamicScale down toward 0.60
        repeat(160) {
            pm.recordFrame(0.04f, com.example.game.GraphicsQuality.HIGH, isRacing = true)
        }
        assertTrue("Expected dynamicScale < 1.0 under low FPS, got ${pm.dynamicScale}", pm.dynamicScale < 0.99f)
        assertTrue("dynamicScale must not drop below 0.60", pm.dynamicScale >= com.example.game.PerfMonitor.MIN_DYNAMIC_SCALE)

        // Sustained 60 FPS (1/60 s/frame) should recover back up toward 1.00
        val dipped = pm.dynamicScale
        repeat(420) {
            pm.recordFrame(1f / 60f, com.example.game.GraphicsQuality.HIGH, isRacing = true)
        }
        assertTrue("Expected recovery above $dipped, got ${pm.dynamicScale}", pm.dynamicScale > dipped)
        assertTrue("dynamicScale must clamp at 1.00", pm.dynamicScale <= com.example.game.PerfMonitor.MAX_DYNAMIC_SCALE)
    }

    @Test
    fun skyEnvironmentCacheSizesByTierAndDisposesCleanly() {
        val cache = com.example.ui.render.SkyEnvironmentCache()
        val theme = CircuitLibrary.byRound(1).theme
        val atm = com.example.ui.render.AtmosphereManager.resolve(theme, com.example.game.TimeOfDayPreset.GOLDEN_HOUR)

        cache.ensureReady(atm, com.example.game.TimeOfDayPreset.GOLDEN_HOUR, com.example.game.GraphicsQuality.LOW)
        assertEquals(128, cache.envSize)
        assertTrue(cache.memoryBytes > 0L)

        cache.ensureReady(atm, com.example.game.TimeOfDayPreset.GOLDEN_HOUR, com.example.game.GraphicsQuality.MEDIUM)
        assertEquals(256, cache.envSize)

        cache.ensureReady(atm, com.example.game.TimeOfDayPreset.GOLDEN_HOUR, com.example.game.GraphicsQuality.HIGH)
        assertEquals(512, cache.envSize)
        val highMem = cache.memoryBytes
        assertTrue(highMem > 16_384L)

        // ACES curve sanity (no NaN across negative..HDR linear values)
        for (x in listOf(-0.5f, 0f, 0.18f, 1.0f, 4.0f, 16.0f)) {
            val mapped = com.example.ui.render.SkyEnvironmentCache.acesFilmic(x)
            assertFalse("ACES returned NaN for $x", mapped.isNaN())
            assertTrue("ACES out of [0,1] for $x: $mapped", mapped in 0f..1f)
        }

        // Exponential fog monotonicity
        val fNear = com.example.ui.render.SkyEnvironmentCache.expFogFactor(10f, 0.0068f)
        val fMid = com.example.ui.render.SkyEnvironmentCache.expFogFactor(80f, 0.0068f)
        val fFar = com.example.ui.render.SkyEnvironmentCache.expFogFactor(260f, 0.0068f)
        assertTrue(fNear <= fMid && fMid < fFar)

        cache.dispose()
        assertEquals(0, cache.envSize)
    }

    @Test
    fun tenRestartsAndRuntimeTierSwitchesStayClean() {
        val engine = com.example.game.GameEngine(
            audio = com.example.game.effects.Audio(),
            onGearShift = {},
            onImpactHaptic = {}
        )
        val cache = com.example.ui.render.SkyEnvironmentCache()
        val teams = CareerLogic.initialTeams()
        val tiers = listOf(
            com.example.game.GraphicsQuality.LOW,
            com.example.game.GraphicsQuality.MEDIUM,
            com.example.game.GraphicsQuality.HIGH,
            com.example.game.GraphicsQuality.ULTRA,
            com.example.game.GraphicsQuality.LOW
        )
        repeat(10) { idx ->
            val tier = tiers[idx % tiers.size]
            val circuit = CircuitLibrary.byRound((idx % 6) + 1)
            engine.applyQuality(tier)
            engine.loadCircuitAndGrid(circuit, teams, "velo", "A. Mercer", "MER", isDemo = false, careerRace = false)
            val atm = com.example.ui.render.AtmosphereManager.resolve(circuit.theme, com.example.game.TimeOfDayPreset.AUTO)
            cache.ensureReady(atm, com.example.game.TimeOfDayPreset.AUTO, tier)
            assertEquals(tier, engine.quality)
            assertEquals(com.example.ui.render.DeviceTierDetector.envMapSize(tier), cache.envSize)
            assertEquals(1.0f, engine.perfMonitor.dynamicScale, 0.001f)
            assertEquals(4, engine.cars.size)
        }
        cache.dispose()
        assertEquals(0, cache.envSize)
    }

    @Test
    fun carModel3DBuildsAllThreeLodsWithBakedAoAndKeyAeroParts() {
        val hero = com.example.ui.render.CarModel3D.lod0Hero
        val mid = com.example.ui.render.CarModel3D.lod1Mid
        val far = com.example.ui.render.CarModel3D.lod2Far

        assertTrue("LOD0 must have more triangles than LOD1", hero.triangleCount > mid.triangleCount)
        assertTrue("LOD1 must have more triangles than LOD2", mid.triangleCount > far.triangleCount)

        val parts = hero.faces.map { it.mat }.toSet()
        assertTrue(parts.contains(com.example.ui.render.CarModel3D.PartMat.PAINT))
        assertTrue(parts.contains(com.example.ui.render.CarModel3D.PartMat.ACCENT))
        assertTrue(parts.contains(com.example.ui.render.CarModel3D.PartMat.CARBON))
        assertTrue(parts.contains(com.example.ui.render.CarModel3D.PartMat.HELMET))
        assertTrue(parts.contains(com.example.ui.render.CarModel3D.PartMat.VISOR))
        assertTrue(parts.contains(com.example.ui.render.CarModel3D.PartMat.DRS_FLAP))
        assertTrue(parts.contains(com.example.ui.render.CarModel3D.PartMat.SUSPENSION))
        assertTrue(parts.contains(com.example.ui.render.CarModel3D.PartMat.EXHAUST))
        assertTrue(parts.contains(com.example.ui.render.CarModel3D.PartMat.RAIN_LIGHT))
        assertTrue(parts.contains(com.example.ui.render.CarModel3D.PartMat.SPONSOR_PANEL))
        assertTrue(parts.contains(com.example.ui.render.CarModel3D.PartMat.NUMBER_PANEL))

        // Every face must have valid AO in [0.25..1.0] and unit-length normal
        for (f in hero.faces) {
            assertTrue("AO out of range: ${f.ao}", f.ao in 0.25f..1.01f)
            val nLen = kotlin.math.sqrt(f.nx * f.nx + f.ny * f.ny + f.nz * f.nz)
            assertFalse("Normal NaN", nLen.isNaN())
            assertTrue("Normal not unit length: $nLen", nLen in 0.9f..1.1f)
        }
        // DRS flap faces must be assigned to dynamic group 1
        assertTrue(hero.faces.any { it.mat == com.example.ui.render.CarModel3D.PartMat.DRS_FLAP && it.dynGroup == 1 })
    }

    @Test
    fun carTextureAtlasProvidesFourFictionalTeamLiveriesAndDisposesCleanly() {
        val liveries = com.example.ui.render.CarTextureAtlas.teamLiveries
        assertEquals(4, liveries.size)
        assertEquals(4, liveries.map { it.teamId }.toSet().size)
        assertEquals(4, liveries.map { it.number }.toSet().size)
        assertEquals(4, liveries.map { it.sponsorMain }.toSet().size)

        val velo = com.example.ui.render.CarTextureAtlas.metaForTeam("velo")
        assertEquals("Scuderia Velo", velo.teamName)
        val fallback = com.example.ui.render.CarTextureAtlas.metaForTeam("nonexistent")
        assertEquals("velo", fallback.teamId)

        // Ensure dispose runs safely even on pure JVM without Android Bitmap runtime
        com.example.ui.render.CarTextureAtlas.dispose()
        assertEquals(0L, com.example.ui.render.CarTextureAtlas.memoryBytes)
    }

    @Test
    fun trackTextureCacheProvidesSixFictionalSponsorsAndDisposesCleanly() {
        val sponsors = com.example.ui.render.TrackTextureCache.fictionalSponsors
        assertEquals(6, sponsors.size)
        assertEquals(6, sponsors.toSet().size)

        // Wrap negative and out-of-range indices safely
        assertEquals(sponsors.first(), com.example.ui.render.TrackTextureCache.sponsorName(0))
        assertEquals(sponsors.first(), com.example.ui.render.TrackTextureCache.sponsorName(6))
        assertEquals(sponsors.last(), com.example.ui.render.TrackTextureCache.sponsorName(-1))

        // Dispose must be safe even when running on pure JVM without Android Bitmap runtime
        com.example.ui.render.TrackTextureCache.dispose()
        assertEquals(0L, com.example.ui.render.TrackTextureCache.memoryBytes)
    }

    @Test
    fun allFourTimeOfDayPresetsProduceDistinctLightingAndNightProps() {
        val dayTheme = CircuitLibrary.byRound(1).theme
        val midday = com.example.ui.render.AtmosphereManager.resolve(dayTheme, com.example.game.TimeOfDayPreset.MIDDAY)
        val golden = com.example.ui.render.AtmosphereManager.resolve(dayTheme, com.example.game.TimeOfDayPreset.GOLDEN_HOUR)
        val sunset = com.example.ui.render.AtmosphereManager.resolve(dayTheme, com.example.game.TimeOfDayPreset.SUNSET)
        val night = com.example.ui.render.AtmosphereManager.resolve(dayTheme, com.example.game.TimeOfDayPreset.NIGHT)

        val profiles = listOf(midday, golden, sunset, night)
        assertEquals(4, profiles.map { it.skyTopArgb }.toSet().size)
        assertEquals(4, profiles.map { it.fogArgb }.toSet().size)
        assertEquals(4, profiles.map { it.sunPosY }.toSet().size)

        assertFalse(midday.floodlightsOn)
        assertFalse(golden.floodlightsOn)
        assertTrue(sunset.floodlightsOn && !sunset.isNight)
        assertTrue(night.isNight && night.floodlightsOn && night.starAlpha > 0.8f)

        val exposures = listOf(
            com.example.ui.render.SkyEnvironmentCache.exposureFor(com.example.game.TimeOfDayPreset.MIDDAY, midday.isNight),
            com.example.ui.render.SkyEnvironmentCache.exposureFor(com.example.game.TimeOfDayPreset.GOLDEN_HOUR, golden.isNight),
            com.example.ui.render.SkyEnvironmentCache.exposureFor(com.example.game.TimeOfDayPreset.SUNSET, sunset.isNight),
            com.example.ui.render.SkyEnvironmentCache.exposureFor(com.example.game.TimeOfDayPreset.NIGHT, night.isNight)
        )
        assertEquals(4, exposures.toSet().size)
    }

    @Test
    fun particlesPrewarmEmitAllSevenKindsAndFadeSkidsCleanly() {
        val pool = com.example.game.effects.Particles(maxParticles = 64, maxSkids = 32)
        assertTrue(pool.isPrewarmed)
        assertEquals(0, pool.activeCount)

        pool.emit(com.example.game.effects.ParticleKind.SMOKE, 0f, 0.2f, 0f, 0f, 0.5f, 0f, 0.4f, 0.6f)
        pool.emitSparks(0f, 0.3f, 0f, count = 4)
        pool.emit(com.example.game.effects.ParticleKind.FLAME, 0f, 0.2f, 0f, 0f, 0.1f, 0f, 0.35f, 0.2f)
        pool.emit(com.example.game.effects.ParticleKind.HEAT, 0f, 0.3f, 0f, 0f, 0.5f, 0f, 0.3f, 0.3f)
        pool.emit(com.example.game.effects.ParticleKind.SPRAY, 0f, 0.2f, 0f, 0f, 0.6f, 0f, 0.4f, 0.4f)
        pool.emitDust(0f, 0.2f, 0f, 0f, 0f)
        pool.emitDebris(0f, 0.2f, 0f, 0f, 0f, count = 2)
        pool.addSkid(0f, 0.05f, 0f, 0f, 1.5f, width = 0.26f, alpha = 0.20f)

        pool.step(0.05f)
        assertEquals(11, pool.activeCount)
        assertTrue(pool.skids.first().active)
        val alphaAfterShort = pool.skids.first().alpha
        assertTrue("Skid should fade over time", alphaAfterShort < 0.20f)

        // Advance long enough for skid mark to fade out completely
        repeat(100) { pool.step(0.1f) }
        assertFalse("Skid mark should deactivate once faded", pool.skids.first().active)
    }

    @Test
    fun customLiveryOverridesPlayerColorsAndResetsToTeamDefault() {
        val engine = com.example.game.GameEngine(
            audio = com.example.game.effects.Audio(),
            onGearShift = {},
            onImpactHaptic = {}
        )
        val teams = CareerLogic.initialTeams()
        val circuit = CircuitLibrary.byRound(1)
        val team = teams.first { it.id == "velo" }

        engine.applyCustomLivery(primaryArgb = 0xFF10B981L, secondaryArgb = 0xFFFACC15L, helmetArgb = 0xFFA855F7L)
        engine.loadCircuitAndGrid(circuit, teams, team.id, "K. Vance", "VAN", isDemo = false, careerRace = true)
        assertEquals(0xFF10B981L, engine.playerCar.colorArgb)
        assertEquals(0xFFFACC15L, engine.playerCar.accentArgb)
        assertEquals(0xFFA855F7L, engine.playerCar.helmetColorArgb)

        // Reset to team defaults (0L sentinel)
        engine.applyCustomLivery(primaryArgb = 0L, secondaryArgb = 0L, helmetArgb = 0L)
        engine.loadCircuitAndGrid(circuit, teams, team.id, "K. Vance", "VAN", isDemo = false, careerRace = true)
        assertEquals(team.primaryColorArgb, engine.playerCar.colorArgb)
        assertEquals(team.accentColorArgb, engine.playerCar.accentArgb)
        assertEquals(0L, engine.playerCar.helmetColorArgb)
    }

    @Test
    fun impactCollisionTriggersHapticSparksAndDecayingFlash() {
        var hapticCalls = 0
        val engine = com.example.game.GameEngine(
            audio = com.example.game.effects.Audio(),
            onGearShift = {},
            onImpactHaptic = { hapticCalls++ }
        )
        val teams = CareerLogic.initialTeams()
        engine.loadCircuitAndGrid(CircuitLibrary.byRound(1), teams, "velo", "A. Mercer", "MER", isDemo = false, careerRace = false)
        // Advance past countdown lights so cars are live in GO/RACING phase
        var guard = 0
        while (engine.phase == RacePhase.COUNTDOWN && guard < 200) {
            engine.frameStep(0.04f)
            guard++
        }
        // Simulate realistic nose-to-tail collision along track heading (closing > 4.5 m/s)
        val rival = engine.cars.first { !it.isPlayer }
        val h = rival.heading
        val fx = kotlin.math.sin(h)
        val fz = kotlin.math.cos(h)
        rival.vx = 0f; rival.vz = 0f
        engine.playerCar.heading = h
        engine.playerCar.x = rival.x - fx * 1.2f
        engine.playerCar.z = rival.z - fz * 1.2f
        engine.playerCar.vx = fx * 28f
        engine.playerCar.vz = fz * 28f
        engine.frameStep(0.016f)

        assertTrue("Impact should trigger haptic feedback", hapticCalls >= 1)
        assertTrue("Impact should emit sparks", engine.particles.items.any { it.active && it.kind == com.example.game.effects.ParticleKind.SPARK })
        assertTrue("Impact should spike impactFlash", engine.impactFlash > 0.1f)
        val peakFlash = engine.impactFlash
        repeat(20) { engine.frameStep(0.02f) }
        assertTrue("impactFlash must decay smoothly", engine.impactFlash < peakFlash)
    }

    @Test
    fun cameraModesCycleThroughAllFourPresetsCleanly() {
        val engine = com.example.game.GameEngine(
            audio = com.example.game.effects.Audio(),
            onGearShift = {},
            onImpactHaptic = {}
        )
        val seen = mutableSetOf<com.example.game.CameraMode>()
        repeat(com.example.game.CameraMode.entries.size) {
            seen.add(engine.cameraMode)
            engine.cycleCamera()
        }
        assertEquals(4, com.example.game.CameraMode.entries.size)
        assertEquals(com.example.game.CameraMode.entries.toSet(), seen)
        assertEquals(com.example.game.CameraMode.CHASE, engine.cameraMode)
    }

    @Test
    fun replayRecorderCapturesInterpolatesSeeksAndCyclesDirectorCams() {
        val recorder = com.example.game.ReplayRecorder(capacity = 32, maxCars = 4)
        val car = com.example.game.vehicle.Vehicle(
            id = "player", code = "MER", name = "A. Mercer", teamId = "velo",
            number = 7, colorArgb = 0xFF00B4D8L, accentArgb = 0xFFFFFFFFL, isPlayer = true
        )
        val cars = listOf(car)

        assertFalse("Playback cannot start with < 2 samples", recorder.startPlayback())

        // Record 12 samples spaced 0.1s apart moving along +Z
        for (i in 0 until 12) {
            car.x = i * 2f
            car.z = i * 10f
            car.speed = 40f + i
            car.heading = 0.05f * i
            recorder.maybeRecord(0.11f, i * 0.11f, cars)
        }
        assertEquals(12, recorder.frameCount)
        assertTrue(recorder.startPlayback())
        assertTrue(recorder.playbackActive)

        // Seek to midpoint and verify interpolated position
        recorder.seek(0.5f)
        recorder.applyFrameToCars(0.5f, cars)
        assertTrue("Interpolated z should be near midpoint (~55m)", car.z in 48f..62f)
        assertTrue("Interpolated x should be near midpoint (~11m)", car.x in 9.5f..12.5f)

        // Speed cycling: 1.0 -> 0.5 -> 0.25 -> 1.0
        assertEquals(0.5f, recorder.cycleSpeed(), 0.001f)
        assertEquals(0.25f, recorder.cycleSpeed(), 0.001f)
        assertEquals(1.0f, recorder.cycleSpeed(), 0.001f)

        // Director camera styles cycle through all 4 presets cleanly
        val camSeen = mutableSetOf<com.example.game.ReplayCamStyle>()
        val camBuf = FloatArray(4)
        repeat(com.example.game.ReplayCamStyle.entries.size) {
            camSeen.add(recorder.camStyle)
            recorder.computeCamera(car, 2.5f, camBuf)
            assertTrue("Camera coordinates must be finite", camBuf.all { it.isFinite() })
            recorder.cycleCamStyle()
        }
        assertEquals(com.example.game.ReplayCamStyle.entries.toSet(), camSeen)

        recorder.stopPlayback()
        assertFalse(recorder.playbackActive)
        recorder.clear()
        assertEquals(0, recorder.frameCount)
    }

    @Test
    fun preRaceCountdownTransitionsThroughCloseUpShotsAndLightsOutPunch() {
        val engine = com.example.game.GameEngine(
            audio = com.example.game.effects.Audio(),
            onGearShift = {},
            onImpactHaptic = {}
        )
        engine.loadCircuitAndGrid(
            CircuitLibrary.byRound(1),
            CareerLogic.initialTeams(),
            "velo", "A. Mercer", "MER",
            isDemo = false, careerRace = false
        )
        assertEquals(RacePhase.COUNTDOWN, engine.phase)
        assertEquals(0f, engine.cinematicFovPunch, 0.001f)

        var peakPunchOnGo = 0f
        var sawGo = false
        var guard = 0
        while (guard < 220 && !sawGo) {
            engine.frameStep(0.03f)
            if (engine.phase == RacePhase.GO) {
                sawGo = true
                peakPunchOnGo = engine.cinematicFovPunch
            }
            guard++
        }
        assertTrue("Race should transition to GO", sawGo)
        assertTrue("Lights-out should trigger cinematicFovPunch > 0", peakPunchOnGo > 0.2f)

        repeat(45) { engine.frameStep(0.03f) }
        assertTrue("cinematicFovPunch should decay smoothly after lights-out", engine.cinematicFovPunch < peakPunchOnGo)
    }

    @Test
    fun thermalGovernorAndBatterySaverEnforceStepDownAnd30FpsCap() {
        val perf = com.example.game.PerfMonitor()
        assertEquals(60, perf.effectiveFpsCap)

        // Manual 30 FPS cap & 60 FPS lock
        perf.fpsLimit = com.example.game.FpsLimit.CAP_30
        assertEquals(30, perf.effectiveFpsCap)
        perf.fpsLimit = com.example.game.FpsLimit.LOCK_60
        assertEquals(60, perf.effectiveFpsCap)

        // Battery Saver overrides LOCK_60 down to 30 FPS cap
        perf.batterySaverActive = true
        assertEquals(30, perf.effectiveFpsCap)

        // Disable Battery Saver and simulate sustained 20 FPS thermal throttling for ~8 seconds
        perf.batterySaverActive = false
        perf.reset()
        repeat(170) {
            perf.recordFrame(0.05f, com.example.game.GraphicsQuality.HIGH, isRacing = true)
        }
        val lower = perf.consumeThermalStepDown(com.example.game.GraphicsQuality.HIGH)
        assertEquals(com.example.game.GraphicsQuality.MEDIUM, lower)
        assertTrue("Thermal governor flag should be set", perf.thermalStepDownTriggered)
        // Cooldown prevents immediate double step-down oscillation
        org.junit.Assert.assertNull(perf.consumeThermalStepDown(com.example.game.GraphicsQuality.MEDIUM))
    }

    @Test
    fun tenRestartsAndTenTrackAndSettingChangesStayBoundedAndClean() {
        val engine = com.example.game.GameEngine(
            audio = com.example.game.effects.Audio(),
            onGearShift = {},
            onImpactHaptic = {}
        )
        val teams = CareerLogic.initialTeams()
        val circuits = CircuitLibrary.circuits
        val qualities = com.example.game.GraphicsQuality.entries
        val tods = com.example.game.TimeOfDayPreset.entries
        val weathers = com.example.game.WeatherPreset.entries

        // 10 full race restarts
        for (i in 0 until 10) {
            engine.loadCircuitAndGrid(
                circuits[0], teams, "velo", "A. Mercer", "MER",
                isDemo = false, careerRace = false
            )
            repeat(5) { engine.frameStep(0.02f) }
            assertEquals("Car count must remain strictly 4", 4, engine.cars.size)
            assertEquals("Replay buffer resets on restart", 0, engine.replay.frameCount)
        }

        // 10 track + quality + time-of-day + weather transitions
        for (i in 0 until 10) {
            val c = circuits[i % circuits.size]
            engine.applyQuality(qualities[i % qualities.size])
            engine.applyTimeOfDay(tods[i % tods.size])
            engine.applyWeatherPreset(weathers[i % weathers.size])
            engine.loadCircuitAndGrid(
                c, teams, "velo", "A. Mercer", "MER",
                isDemo = false, careerRace = false
            )
            engine.frameStep(0.016f)
            assertTrue("Player coordinates must be finite", engine.playerCar.x.isFinite() && engine.playerCar.z.isFinite())
            assertTrue("Particle pool size stays bounded", engine.particles.items.size <= 300)
        }
    }

    @Test
    fun threeSimulatedDeviceProfilesClassifyAndRespectEnvBudgets() {
        val low = com.example.ui.render.DeviceTierDetector.classify(totalRamMb = 2048L, cpuCores = 4, benchScoreMs = 42f)
        val mid = com.example.ui.render.DeviceTierDetector.classify(totalRamMb = 4096L, cpuCores = 6, benchScoreMs = 19f)
        val high = com.example.ui.render.DeviceTierDetector.classify(totalRamMb = 8192L, cpuCores = 8, benchScoreMs = 6f)

        assertEquals(com.example.game.GraphicsQuality.LOW, low)
        assertEquals(com.example.game.GraphicsQuality.MEDIUM, mid)
        assertEquals(com.example.game.GraphicsQuality.HIGH, high)

        assertEquals(128, com.example.ui.render.DeviceTierDetector.envMapSize(low))
        assertEquals(256, com.example.ui.render.DeviceTierDetector.envMapSize(mid))
        assertEquals(512, com.example.ui.render.DeviceTierDetector.envMapSize(high))

        assertEquals(1.0f, com.example.ui.render.DeviceTierDetector.pixelRatioCap(low), 0.001f)
        assertEquals(1.25f, com.example.ui.render.DeviceTierDetector.pixelRatioCap(mid), 0.001f)
        assertEquals(1.5f, com.example.ui.render.DeviceTierDetector.pixelRatioCap(high), 0.001f)

        // Ensure sky environment cache shrinks cleanly when switching HIGH -> LOW
        val env = com.example.ui.render.SkyEnvironmentCache()
        val atm = com.example.ui.render.AtmosphereManager.resolve(CircuitLibrary.byRound(1).theme, com.example.game.TimeOfDayPreset.GOLDEN_HOUR)
        env.ensureReady(atm, com.example.game.TimeOfDayPreset.GOLDEN_HOUR, high)
        val highMem = env.memoryBytes
        env.ensureReady(atm, com.example.game.TimeOfDayPreset.GOLDEN_HOUR, low)
        val lowMem = env.memoryBytes
        assertTrue("LOW tier env strip must use strictly less memory than HIGH", lowMem < highMem)
        env.dispose()
        assertEquals(0, env.envSize)
    }
}


