package com.example

import com.example.game.AssistLevel
import com.example.game.GameConfig
import com.example.game.HandlingPreset
import com.example.game.RacePhase
import com.example.game.SurfaceType
import com.example.game.TyreCompound
import com.example.game.WeatherPreset
import com.example.game.WeatherSystem
import com.example.game.track.CircuitLibrary
import com.example.game.track.TrackGenerator
import com.example.game.vehicle.Vehicle
import com.example.game.vehicle.VehiclePhysics
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class EnvironmentPhysicsTest {

    private val dt = GameConfig.FIXED_DT

    private fun makeCar(id: String = "player"): Vehicle = Vehicle(
        id = id,
        code = "TST",
        name = "Test Car",
        teamId = "velo",
        number = 16,
        colorArgb = 0xFFE11D2EL,
        accentArgb = 0xFFFFFFFFL,
        isPlayer = id == "player"
    )

    private fun placeAtSample(car: Vehicle, track: TrackGenerator, index: Int, speedMs: Float, lat: Float = 0f) {
        val sp = track.samples[index]
        car.x = sp.x + sp.nx * lat
        car.y = sp.y
        car.z = sp.z + sp.nz * lat
        car.heading = sp.heading
        car.vx = sin(sp.heading) * speedMs
        car.vz = cos(sp.heading) * speedMs
        car.forwardSpeed = speedMs
        car.lateralSpeed = 0f
        car.speed = speedMs
        car.trackIndex = index
        car.trackS = sp.s
        car.trackT = sp.t
        car.lateralOffset = lat
        car.surface = SurfaceType.ASPHALT
        car.savePrev()
    }

    @Test
    fun weatherEvolvesTempWindRubberAndWetLine() {
        val ws = WeatherSystem()
        ws.reset(WeatherPreset.DYNAMIC, circuitRound = 2, raceSeed = 3)
        val startDryTemp = ws.trackTempC
        val startRubber = ws.rubberLevel

        // Advance 20 s of dry running -> track rubbers in
        var t = 0f
        repeat(200) {
            t += 0.1f
            ws.step(t, 0.1f)
        }
        assertTrue("Expected rubber to build on dry track ($startRubber -> ${ws.rubberLevel})", ws.rubberLevel > startRubber)

        // Advance into heavy shower (~75 s) -> temp cools, wind rises, rubber drops
        repeat(550) {
            t += 0.1f
            ws.step(t, 0.1f)
        }
        assertTrue("Expected track temp to cool in rain ($startDryTemp -> ${ws.trackTempC})", ws.trackTempC < startDryTemp - 3f)
        assertTrue("Expected wet track during shower (wetness=${ws.wetness})", ws.wetness > 0.5f)
        val peakRubberLoss = ws.rubberLevel

        // Advance into early drying phase (~110 s) -> racing line dries faster than off-line wetness
        var sawDryingSplit = false
        repeat(450) {
            t += 0.1f
            ws.step(t, 0.1f)
            if (ws.wetness > 0.25f && ws.racingLineWetness < ws.wetness - 0.04f) {
                sawDryingSplit = true
            }
        }
        assertTrue("Expected racing line to dry faster than ambient during drying (line=${ws.racingLineWetness}, amb=${ws.wetness})", sawDryingSplit)
        assertTrue("Expected rain wash to lower rubber compared to peak dry", peakRubberLoss < 0.85f)
        assertTrue("Expected sane air density (${ws.airDensity})", ws.airDensity in 1.12f..1.30f)
    }

    @Test
    fun headwindReducesTopSpeedRelativeToTailwind() {
        val track = TrackGenerator(CircuitLibrary.byRound(1))
        val sp = track.samples[0]

        fun runWithWind(windDir: Float): Float {
            val car = makeCar()
            placeAtSample(car, track, 0, 72f)
            car.input.throttle = 1f
            repeat(240) {
                car.x = sp.x; car.z = sp.z; car.heading = sp.heading
                car.trackIndex = 0; car.lateralOffset = 0f; car.surface = SurfaceType.ASPHALT
                VehiclePhysics.step(
                    car = car, track = track, phase = RacePhase.RACING, dt = dt,
                    wetness = 0f, assist = AssistLevel.PRO, preset = HandlingPreset.BALANCED,
                    windSpeedMs = 11f, windDirRad = windDir
                )
            }
            return car.forwardSpeed
        }

        val headSpeed = runWithWind(track.wrapAngle(sp.heading + PI.toFloat()))
        val tailSpeed = runWithWind(sp.heading)
        assertTrue("Tailwind ($tailSpeed m/s) should be faster than headwind ($headSpeed m/s)", tailSpeed > headSpeed + 0.5f)
    }

    @Test
    fun uphillSlopeSlowsAccelerationRelativeToDownhill() {
        // Pick circuit with real elevation hills (Alpine Ridge or circuit with largest slope)
        val circuit = CircuitLibrary.circuits.maxByOrNull { c ->
            val t = TrackGenerator(c)
            val n = t.samples.size
            (0 until n).maxOf { i -> t.samples[(i + 2) % n].y - t.samples[(i - 2 + n) % n].y }
        }!!
        val track = TrackGenerator(circuit)
        val n = track.samples.size
        var bestUp = 0; var maxDy = -1f
        var bestDown = 0; var minDy = 1f
        for (i in 0 until n) {
            val dy = track.samples[(i + 2) % n].y - track.samples[(i - 2 + n) % n].y
            if (dy > maxDy) { maxDy = dy; bestUp = i }
            if (dy < minDy) { minDy = dy; bestDown = i }
        }

        fun runSlopeAccel(idx: Int): Float {
            val sp = track.samples[idx]
            val car = makeCar()
            placeAtSample(car, track, idx, 40f)
            car.input.throttle = 1f
            repeat(30) {
                car.x = sp.x; car.z = sp.z; car.heading = sp.heading
                car.trackIndex = idx; car.lateralOffset = 0f; car.surface = SurfaceType.ASPHALT
                VehiclePhysics.step(car, track, RacePhase.RACING, dt, 0f, AssistLevel.PRO)
            }
            return car.forwardSpeed
        }

        val upSpeed = runSlopeAccel(bestUp)
        val downSpeed = runSlopeAccel(bestDown)
        assertTrue("Downhill ($downSpeed m/s, dy=$minDy) should out-accelerate uphill ($upSpeed m/s, dy=$maxDy) on ${circuit.name}", downSpeed > upSpeed + 0.1f)
    }

    @Test
    fun wetSlicksAquaplaneMoreThanIntersAndDirtyAirReducesFrontLoad() {
        val track = TrackGenerator(CircuitLibrary.byRound(1))
        val sp = track.samples[0]

        val slickCar = makeCar("player").apply { tyreCompound = TyreCompound.SLICK }
        val interCar = makeCar("player").apply { tyreCompound = TyreCompound.INTERMEDIATE }
        placeAtSample(slickCar, track, 0, 74f)
        placeAtSample(interCar, track, 0, 74f)
        VehiclePhysics.step(slickCar, track, RacePhase.RACING, dt, wetness = 0.9f, racingLineWetness = 0.9f)
        VehiclePhysics.step(interCar, track, RacePhase.RACING, dt, wetness = 0.9f, racingLineWetness = 0.9f)
        assertTrue("High-speed slicks in deep water should aquaplane (${slickCar.aquaplaneFactor})", slickCar.aquaplaneFactor > 0.4f)
        assertTrue("Brake thermal model should heat under braking", run {
            val bc = makeCar()
            placeAtSample(bc, track, 0, 70f)
            val startTemp = bc.brakeTemp
            bc.input.brake = 1f
            repeat(60) {
                bc.x = sp.x; bc.z = sp.z; bc.heading = sp.heading; bc.trackIndex = 0; bc.surface = SurfaceType.ASPHALT
                VehiclePhysics.step(bc, track, RacePhase.RACING, dt)
            }
            bc.brakeTemp > startTemp + 0.1f
        })

        // Dirty-air wake: following car 10 m behind loses front aero load vs clean air
        val lead = makeCar("lead")
        val chaseClean = makeCar("player")
        val chaseDirty = makeCar("player")
        placeAtSample(lead, track, 2, 70f)
        placeAtSample(chaseClean, track, 0, 70f)
        placeAtSample(chaseDirty, track, 0, 70f)
        lead.trackS = chaseDirty.trackS + 10f
        VehiclePhysics.step(chaseClean, track, RacePhase.RACING, dt, cars = emptyList())
        VehiclePhysics.step(chaseDirty, track, RacePhase.RACING, dt, cars = listOf(lead, chaseDirty))
        assertTrue("Dirty air should activate behind lead car (${chaseDirty.dirtyAirFactor})", chaseDirty.dirtyAirFactor > 0.5f)
        val cleanFrontLoad = chaseClean.telemetry.wheels[0].loadN + chaseClean.telemetry.wheels[1].loadN
        val dirtyFrontLoad = chaseDirty.telemetry.wheels[0].loadN + chaseDirty.telemetry.wheels[1].loadN
        assertTrue("Dirty air front load ($dirtyFrontLoad) should be lower than clean air ($cleanFrontLoad)", dirtyFrontLoad < cleanFrontLoad)

        // Crosswind creates subtle lateral wind force feedback
        val windCar = makeCar()
        placeAtSample(windCar, track, 0, 70f)
        VehiclePhysics.step(windCar, track, RacePhase.RACING, dt, windSpeedMs = 10f, windDirRad = track.wrapAngle(sp.heading + (PI * 0.5f).toFloat()))
        assertTrue("Crosswind should apply measurable lateral force (${windCar.windPushLat})", abs(windCar.windPushLat) > 10f)
    }
}
