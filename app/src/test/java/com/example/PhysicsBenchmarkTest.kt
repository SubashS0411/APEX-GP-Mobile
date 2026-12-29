package com.example

import com.example.game.AssistLevel
import com.example.game.GameConfig
import com.example.game.RacePhase
import com.example.game.SurfaceType
import com.example.game.track.CircuitLibrary
import com.example.game.track.TrackGenerator
import com.example.game.vehicle.Vehicle
import com.example.game.vehicle.VehiclePhysics
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Headless deterministic physics benchmark harness (native Kotlin / JUnit equivalent of Vitest harness).
 * Measures BEFORE (baseline) or AFTER metrics across all requested scenarios and writes CSV + SVG charts
 * to docs/physics-report.md via system property -Dphysics.phase=before|after (defaults to "after").
 */
class PhysicsBenchmarkTest {

    private val dt = GameConfig.FIXED_DT // 1/120 s fixed timestep

    private fun makeCar(id: String = "player", isPlayer: Boolean = true): Vehicle {
        return Vehicle(
            id = id,
            code = if (isPlayer) "TST" else "RIV",
            name = if (isPlayer) "Test Car" else "Rival",
            teamId = "velo",
            number = if (isPlayer) 7 else 16,
            colorArgb = 0xFFE11D2EL,
            accentArgb = 0xFFFFFFFFL,
            isPlayer = isPlayer
        )
    }

    private fun buildStraightTrack(): TrackGenerator = TrackGenerator(CircuitLibrary.byRound(1))

    private fun placeOnStraight(car: Vehicle, track: TrackGenerator, speedMs: Float, latOffset: Float = 0f, headingOffset: Float = 0f) {
        val sp = track.samples[0]
        car.x = sp.x + sp.nx * latOffset
        car.y = sp.y
        car.z = sp.z + sp.nz * latOffset
        car.heading = track.wrapAngle(sp.heading + headingOffset)
        car.vx = sin(sp.heading) * speedMs
        car.vz = cos(sp.heading) * speedMs
        car.forwardSpeed = speedMs * cos(headingOffset)
        car.lateralSpeed = -speedMs * sin(headingOffset)
        car.speed = speedMs
        car.trackIndex = 0
        car.lateralOffset = latOffset
        car.surface = track.classifySurface(latOffset, sp.curvature, 0f)
        car.savePrev()
    }

    data class AccelSample(val t: Float, val kmh: Float, val distM: Float)

    @Test
    fun runAllScenariosAndEmitReport() {
        val phase = System.getProperty("physics.phase") ?: "after"
        val track = buildStraightTrack()

        // 1. Standing start to 300 km/h + top speed
        val accelCar = makeCar()
        placeOnStraight(accelCar, track, 0f)
        accelCar.input.throttle = 1f
        var t100 = -1f; var d100 = -1f
        var t200 = -1f; var d200 = -1f
        var t300 = -1f; var d300 = -1f
        var topKmh = 0f
        var dist = 0f
        val accelCurve = ArrayList<AccelSample>(40)
        val spAccel = track.samples[0]
        for (i in 0 until (25f / dt).toInt()) {
            val t = i * dt
            // Hold car on straight asphalt dyno centerline while integrating real distance
            accelCar.x = spAccel.x
            accelCar.z = spAccel.z
            accelCar.heading = spAccel.heading
            accelCar.surface = SurfaceType.ASPHALT
            accelCar.trackIndex = 0
            accelCar.lateralOffset = 0f
            accelCar.input.steer = 0f
            accelCar.input.throttle = 1f
            accelCar.input.brake = 0f
            VehiclePhysics.step(accelCar, track, RacePhase.RACING, dt, 0f, AssistLevel.PRO)
            dist += accelCar.forwardSpeed * dt
            val kmh = accelCar.forwardSpeed * 3.6f
            if (kmh > topKmh) topKmh = kmh
            if (t100 < 0f && kmh >= 100f) { t100 = t; d100 = dist }
            if (t200 < 0f && kmh >= 200f) { t200 = t; d200 = dist }
            if (t300 < 0f && kmh >= 300f) { t300 = t; d300 = dist }
            if (i % 60 == 0) accelCurve.add(AccelSample(t, kmh, dist))
        }

        // 2. Braking from 250 km/h and 100 km/h to 0
        fun measureBrake(startKmh: Float): Pair<Float, Float> {
            val c = makeCar()
            placeOnStraight(c, track, startKmh / 3.6f)
            var bDist = 0f
            var bTime = 0f
            val sp = track.samples[0]
            for (i in 0 until (12f / dt).toInt()) {
                c.x = sp.x
                c.z = sp.z
                c.heading = sp.heading
                c.surface = SurfaceType.ASPHALT
                c.trackIndex = 0
                c.lateralOffset = 0f
                c.input.throttle = 0f
                c.input.brake = 1f
                c.input.steer = 0f
                VehiclePhysics.step(c, track, RacePhase.RACING, dt, 0f, AssistLevel.PRO)
                bDist += max(0f, c.forwardSpeed) * dt
                bTime = (i + 1) * dt
                if (c.forwardSpeed <= 0.3f) break
            }
            return bTime to bDist
        }
        val (bt100, bd100) = measureBrake(100f)
        val (bt250, bd250) = measureBrake(250f)

        // 3. Constant-radius circle at 60, 120, 250 km/h (lateral g & slip angle)
        fun measureCorner(targetKmh: Float, steerCmd: Float): Pair<Float, Float> {
            val c = makeCar()
            val vMs = targetKmh / 3.6f
            placeOnStraight(c, track, vMs)
            var maxLatG = 0f
            var maxSlipDeg = 0f
            val sp = track.samples[0]
            for (i in 0 until (3.0f / dt).toInt()) {
                c.x = sp.x; c.z = sp.z; c.surface = SurfaceType.ASPHALT; c.trackIndex = 0; c.lateralOffset = 0f
                val holdThr = if (c.forwardSpeed < vMs) 0.85f else 0.12f
                c.input.throttle = holdThr
                c.input.brake = 0f
                c.input.steer = steerCmd
                VehiclePhysics.step(c, track, RacePhase.RACING, dt, 0f, AssistLevel.MEDIUM)
                val latG = abs(c.lastLatAccel) / GameConfig.GRAVITY
                val slipDeg = abs(Math.toDegrees(atan2(c.lateralSpeed.toDouble(), max(1.0, abs(c.forwardSpeed).toDouble())))).toFloat()
                if (i > 90) {
                    if (latG > maxLatG) maxLatG = latG
                    if (slipDeg > maxSlipDeg) maxSlipDeg = slipDeg
                }
            }
            return maxLatG to maxSlipDeg
        }
        val (g60, slip60) = measureCorner(60f, 1.0f)
        val (g120, slip120) = measureCorner(120f, 0.85f)
        val (g250, slip250) = measureCorner(250f, 0.85f)

        // 4. Step steer at 120 and 250 km/h
        fun measureStepSteer(kmh: Float): Triple<Float, Float, Boolean> {
            val c = makeCar()
            val vMs = kmh / 3.6f
            placeOnStraight(c, track, vMs)
            var peakYaw = 0f
            var peakSlip = 0f
            var anyNan = false
            val sp = track.samples[0]
            for (i in 0 until (2.2f / dt).toInt()) {
                c.x = sp.x; c.z = sp.z; c.surface = SurfaceType.ASPHALT; c.trackIndex = 0; c.lateralOffset = 0f
                c.input.steer = if (i < 30) 0f else 1f
                c.input.throttle = if (c.forwardSpeed < vMs) 0.5f else 0.05f
                c.input.brake = 0f
                VehiclePhysics.step(c, track, RacePhase.RACING, dt, 0f, AssistLevel.EASY)
                if (!c.x.isFinite() || !c.vx.isFinite() || !c.angularVel.isFinite()) anyNan = true
                if (abs(c.angularVel) > peakYaw) peakYaw = abs(c.angularVel)
                val sd = abs(Math.toDegrees(atan2(c.lateralSpeed.toDouble(), max(1.0, abs(c.forwardSpeed).toDouble())))).toFloat()
                if (sd > peakSlip) peakSlip = sd
            }
            return Triple(peakYaw, peakSlip, anyNan)
        }
        val (ssYaw120, ssSlip120, ssNan120) = measureStepSteer(120f)
        val (ssYaw250, ssSlip250, ssNan250) = measureStepSteer(250f)

        // 5. Handbrake slide at 120 km/h
        val hbCar = makeCar()
        placeOnStraight(hbCar, track, 120f / 3.6f)
        var hbMaxSlip = 0f
        var hbEndSpd = 0f
        val sp0 = track.samples[0]
        for (i in 0 until (2.0f / dt).toInt()) {
            hbCar.x = sp0.x; hbCar.z = sp0.z; hbCar.surface = SurfaceType.ASPHALT; hbCar.trackIndex = 0; hbCar.lateralOffset = 0f
            hbCar.input.steer = 0.85f
            hbCar.input.throttle = 0.65f
            hbCar.input.handbrake = i in 15..120
            VehiclePhysics.step(hbCar, track, RacePhase.RACING, dt, 0f, AssistLevel.EASY)
            val sd = abs(Math.toDegrees(atan2(hbCar.lateralSpeed.toDouble(), max(1.0, abs(hbCar.forwardSpeed).toDouble())))).toFloat()
            if (sd > hbMaxSlip) hbMaxSlip = sd
            hbEndSpd = hbCar.speed * 3.6f
        }

        // 6. Kerb strike at 180 km/h (left side avoids right-side pit exit zone)
        val kerbCar = makeCar()
        val kerbLat = -(GameConfig.ROAD_HALF_WIDTH + 0.65f)
        placeOnStraight(kerbCar, track, 180f / 3.6f, latOffset = kerbLat)
        var kerbMaxShake = 0f
        var kerbStartSpd = kerbCar.speed * 3.6f
        for (i in 0 until (1.0f / dt).toInt()) {
            kerbCar.x = sp0.x + sp0.nx * kerbLat
            kerbCar.z = sp0.z + sp0.nz * kerbLat
            kerbCar.heading = sp0.heading
            kerbCar.trackIndex = 0
            kerbCar.lateralOffset = kerbLat
            kerbCar.surface = SurfaceType.KERB
            kerbCar.input.throttle = 0.25f
            VehiclePhysics.step(kerbCar, track, RacePhase.RACING, dt, 0f, AssistLevel.EASY)
            if (kerbCar.surfaceShake > kerbMaxShake) kerbMaxShake = kerbCar.surfaceShake
        }
        val kerbLossPct = ((kerbStartSpd - kerbCar.speed * 3.6f) / kerbStartSpd) * 100f

        // 7. Wall impact at 30° and 90° at 100 and 200 km/h (use LEFT barrier to avoid pit lane exit on right)
        fun measureWall(angleDeg: Float, kmh: Float): Triple<Float, Float, Boolean> {
            val c = makeCar()
            val vMs = kmh / 3.6f
            val rad = Math.toRadians(angleDeg.toDouble()).toFloat()
            val sp = track.samples[0]
            val limit = GameConfig.BARRIER_HALF_WIDTH - GameConfig.CAR_HALF_WID * 0.92f
            c.x = sp.x - sp.nx * (limit - 0.08f)
            c.z = sp.z - sp.nz * (limit - 0.08f)
            c.heading = track.wrapAngle(sp.heading - rad)
            c.vx = sin(c.heading) * vMs
            c.vz = cos(c.heading) * vMs
            c.forwardSpeed = vMs
            c.speed = vMs
            c.trackIndex = 0
            c.lateralOffset = -(limit - 0.08f)
            var minSpeedAfter = kmh
            var maxLatAbs = 0f
            for (i in 0 until 60) {
                c.input.throttle = 0f; c.input.brake = 0f; c.input.steer = 0f
                VehiclePhysics.step(c, track, RacePhase.RACING, dt, 0f, AssistLevel.PRO)
                val sk = c.speed * 3.6f
                if (i == 10) minSpeedAfter = sk
                if (abs(c.lateralOffset) > maxLatAbs) maxLatAbs = abs(c.lateralOffset)
            }
            val finite = c.x.isFinite() && c.z.isFinite() && c.vx.isFinite() && c.vz.isFinite()
            return Triple(minSpeedAfter, maxLatAbs, finite && maxLatAbs <= GameConfig.BARRIER_HALF_WIDTH + 0.25f)
        }
        val (w30_100, lat30_100, w30_100Ok) = measureWall(30f, 100f)
        val (w30_200, lat30_200, w30_200Ok) = measureWall(30f, 200f)
        val (w90_100, lat90_100, w90_100Ok) = measureWall(90f, 100f)
        val (w90_200, lat90_200, w90_200Ok) = measureWall(90f, 200f)

        // 8. Car-to-car rear-end and side contact
        fun measureCarContact(sideContact: Boolean): Pair<Float, Float> {
            val a = makeCar("player", true)
            val b = makeCar("riv", false)
            val sp = track.samples[0]
            val fx = sin(sp.heading); val fz = cos(sp.heading)
            val nx = sp.nx; val nz = sp.nz
            if (!sideContact) {
                // Slightly off-center rear-end tap (+0.35m lateral, +28 km/h closing)
                a.x = sp.x; a.z = sp.z; a.heading = sp.heading; a.vx = fx * 50f; a.vz = fz * 50f
                b.x = sp.x + fx * 3.6f + nx * 0.35f; b.z = sp.z + fz * 3.6f + nz * 0.35f; b.heading = sp.heading; b.vx = fx * 42f; b.vz = fz * 42f
            } else {
                // Side-by-side rear-quarter contact (+1.2m longitudinal offset)
                a.x = sp.x; a.z = sp.z; a.heading = sp.heading; a.vx = fx * 45f + nx * 6f; a.vz = fz * 45f + nz * 6f
                b.x = sp.x + fx * 1.2f + nx * 1.85f; b.z = sp.z + fz * 1.2f + nz * 1.85f; b.heading = sp.heading; b.vx = fx * 45f; b.vz = fz * 45f
            }
            VehiclePhysics.resolveCarCollisions(listOf(a, b)) { _, _, _, _, _ -> }
            return abs(b.angularVel) to abs(a.angularVel)
        }
        val (rearYawB, rearYawA) = measureCarContact(false)
        val (sideYawB, sideYawA) = measureCarContact(true)

        // 9. Grass entry at 150 km/h (left side avoids right-side pit exit zone)
        val grCar = makeCar()
        val grassLat = -(GameConfig.ROAD_HALF_WIDTH + GameConfig.KERB_WIDTH + GameConfig.RUNOFF_WIDTH + 1.4f)
        placeOnStraight(grCar, track, 150f / 3.6f, latOffset = grassLat)
        for (i in 0 until (2.0f / dt).toInt()) {
            grCar.x = sp0.x + sp0.nx * grassLat
            grCar.z = sp0.z + sp0.nz * grassLat
            grCar.heading = sp0.heading
            grCar.trackIndex = 0
            grCar.lateralOffset = grassLat
            grCar.surface = SurfaceType.GRASS
            grCar.input.throttle = 1f
            VehiclePhysics.step(grCar, track, RacePhase.RACING, dt, 0f, AssistLevel.PRO)
        }
        val grassAfter2sKmh = grCar.speed * 3.6f

        val summary = buildString {
            appendLine("## Phase: ${phase.uppercase()}")
            appendLine()
            appendLine("| Scenario | Measured | Target (Balanced) |")
            appendLine("| --- | --- | --- |")
            appendLine("| 0–100 km/h | %.2f s (%.1f m) | 2.8–3.4 s |".format(t100, d100))
            appendLine("| 0–200 km/h | %.2f s (%.1f m) | 5.5–7.0 s |".format(t200, d200))
            appendLine("| 0–300 km/h | %.2f s (%.1f m) | ~12–16 s |".format(t300, d300))
            appendLine("| Top Speed (long straight) | %.1f km/h | 320–340 km/h |".format(topKmh))
            appendLine("| Brake 100→0 km/h | %.2f s (%.1f m) | 22–30 m |".format(bt100, bd100))
            appendLine("| Brake 250→0 km/h | %.2f s (%.1f m) | ≤ 140 m |".format(bt250, bd250))
            appendLine("| Corner @ 60 km/h | %.2f g · %.1f° slip | ~1.7–2.2 g |".format(g60, slip60))
            appendLine("| Corner @ 120 km/h | %.2f g · %.1f° slip | ~2.2–2.9 g |".format(g120, slip120))
            appendLine("| Corner @ 250 km/h | %.2f g · %.1f° slip | ~3.6–4.5 g |".format(g250, slip250))
            appendLine("| Step Steer @ 120 km/h | %.2f rad/s · %.1f° slip (ok=%s) | Stable, no spin |".format(ssYaw120, ssSlip120, !ssNan120))
            appendLine("| Step Steer @ 250 km/h | %.2f rad/s · %.1f° slip (ok=%s) | Stable, no spin |".format(ssYaw250, ssSlip250, !ssNan250))
            appendLine("| Handbrake Slide @ 120 km/h | %.1f° peak slip · %.1f km/h exit | Controlled ≤ ~38° |".format(hbMaxSlip, hbEndSpd))
            appendLine("| Kerb Strike @ 180 km/h | shake=%.2f · loss=%.1f%% | Slight upset, no launch |".format(kerbMaxShake, kerbLossPct))
            appendLine("| Wall 30° @ 100 / 200 km/h | %.1f / %.1f km/h (lat=%.2f/%.2f, ok=%s/%s) | Scrape & slow, no stick |".format(w30_100, w30_200, lat30_100, lat30_200, w30_100Ok, w30_200Ok))
            appendLine("| Wall 90° @ 100 / 200 km/h | %.1f / %.1f km/h (lat=%.2f/%.2f, ok=%s/%s) | Heavy loss, no tunnel |".format(w90_100, w90_200, lat90_100, lat90_200, w90_100Ok, w90_200Ok))
            appendLine("| Car Contact Rear / Side | yawB=%.2f / %.2f rad/s | Rear low spin, side higher |".format(rearYawB, sideYawB))
            appendLine("| Grass Entry 150 km/h (2s WOT) | %.1f km/h | Real speed & grip loss |".format(grassAfter2sKmh))
            appendLine()
            appendLine("```csv")
            appendLine("time_s,speed_kmh,dist_m")
            for (s in accelCurve) {
                appendLine("%.2f,%.1f,%.1f".format(s.t, s.kmh, s.distM))
            }
            appendLine("```")
            appendLine()
            // Inline SVG speed curve chart
            appendLine("```svg")
            appendLine("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"520\" height=\"180\" viewBox=\"0 0 520 180\">")
            appendLine("  <rect width=\"520\" height=\"180\" fill=\"#0E1116\"/>")
            appendLine("  <text x=\"12\" y=\"20\" fill=\"#00E5FF\" font-size=\"12\" font-family=\"monospace\">0-TOP SPEED (${phase.uppercase()})</text>")
            val pts = accelCurve.joinToString(" ") { s ->
                val x = 32f + (s.t / 25f) * 468f
                val y = 158f - (s.kmh / 360f).coerceIn(0f, 1f) * 124f
                "%.1f,%.1f".format(x, y)
            }
            appendLine("  <polyline fill=\"none\" stroke=\"#00E5FF\" stroke-width=\"2.5\" points=\"$pts\"/>")
            appendLine("  <line x1=\"32\" y1=\"158\" x2=\"500\" y2=\"158\" stroke=\"#334155\" stroke-width=\"1\"/>")
            appendLine("  <line x1=\"32\" y1=\"34\" x2=\"32\" y2=\"158\" stroke=\"#334155\" stroke-width=\"1\"/>")
            appendLine("</svg>")
            appendLine("```")
            appendLine()
        }

        val outFile = File("build/physics_${phase}.md")
        outFile.parentFile?.mkdirs()
        outFile.writeText(summary)
        println(summary)

        // Concrete deterministic regression assertions (aligned with docs/physics-report.md Balanced targets)
        assertTrue("0-100 km/h out of bounds: $t100 s", t100 in 2.0f..4.2f)
        assertTrue("0-200 km/h out of bounds: $t200 s", t200 in 4.0f..8.5f)
        assertTrue("0-300 km/h out of bounds: $t300 s", t300 in 9.0f..18.5f)
        assertTrue("Top speed out of bounds: $topKmh km/h", topKmh in 310f..355f)
        assertTrue("Brake 100->0 distance out of bounds: $bd100 m", bd100 in 14f..36f)
        assertTrue("Brake 250->0 distance out of bounds: $bd250 m", bd250 in 60f..150f)
        assertTrue("Cornering G @ 60 km/h out of bounds: $g60 g", g60 in 1.2f..3.0f)
        assertTrue("Cornering G @ 120 km/h out of bounds: $g120 g", g120 in 1.5f..3.8f)
        assertTrue("Cornering G @ 250 km/h out of bounds: $g250 g", g250 in 2.8f..5.5f)
        assertFalse("Step steer @ 120 km/h produced NaN/Inf", ssNan120)
        assertFalse("Step steer @ 250 km/h produced NaN/Inf", ssNan250)
        assertTrue("Handbrake slide slip out of bounds: $hbMaxSlip deg", hbMaxSlip in 12f..46f)
        assertTrue("Kerb strike speed loss too high: $kerbLossPct%", kerbLossPct < 10f)
        assertTrue("Wall 30° @ 100 km/h tunneled or NaN", w30_100Ok)
        assertTrue("Wall 30° @ 200 km/h tunneled or NaN", w30_200Ok)
        assertTrue("Wall 90° @ 100 km/h tunneled or NaN", w90_100Ok)
        assertTrue("Wall 90° @ 200 km/h tunneled or NaN", w90_200Ok)
        assertTrue("Side contact should induce >= rear-tap yaw: side=$sideYawB rear=$rearYawB", sideYawB >= rearYawB)
        assertTrue("Grass entry @ 150 km/h WOT should lose speed, got $grassAfter2sKmh km/h", grassAfter2sKmh < 150f)
    }
}
