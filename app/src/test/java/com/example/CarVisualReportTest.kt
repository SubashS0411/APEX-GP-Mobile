package com.example

import com.example.game.GameConfig
import com.example.ui.render.CarModel3D
import org.junit.Test
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Deterministic headless JVM SVG renderer for verifying CarModel3D geometry,
 * proportions, silhouette, LOD triangle counts, and road-width framing
 * (Chase, Close-Up, and Side angles) before and after the realism rebuild.
 */
class CarVisualReportTest {

    private data class CamPreset(
        val name: String,
        val camX: Float,
        val camY: Float,
        val camZ: Float,
        val targetX: Float,
        val targetY: Float,
        val targetZ: Float,
        val fovScale: Float,
        val showRoad: Boolean = false
    )

    private class DrawQuad(
        val x0: Float, val y0: Float,
        val x1: Float, val y1: Float,
        val x2: Float, val y2: Float,
        val x3: Float, val y3: Float,
        val depth: Float,
        val fillHex: String,
        val strokeHex: String,
        val strokeW: Float
    )

    @Test
    fun renderCarViewsAndMeasure() {
        val phase = System.getenv("CAR_PHASE") ?: System.getProperty("car.phase") ?: "after"
        val updateDocs = System.getProperty("car.updateDocs") == "true" || System.getenv("CAR_UPDATE_DOCS") == "1"
        val outDir = if (updateDocs) {
            if (File("app").exists()) File("docs/car-views") else File("../docs/car-views")
        } else {
            File("build/reports/car-views")
        }
        outDir.mkdirs()

        val hero = CarModel3D.lod0Hero
        val mid = CarModel3D.lod1Mid
        val far = CarModel3D.lod2Far

        // Measure exact bounding box of body mesh + wheels
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        var minZ = Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        for (f in hero.faces) {
            minX = min(minX, min(min(f.x0, f.x1), min(f.x2, f.x3)))
            maxX = max(maxX, max(max(f.x0, f.x1), max(f.x2, f.x3)))
            minY = min(minY, min(min(f.y0, f.y1), min(f.y2, f.y3)))
            maxY = max(maxY, max(max(f.y0, f.y1), max(f.y2, f.y3)))
            minZ = min(minZ, min(min(f.z0, f.z1), min(f.z2, f.z3)))
            maxZ = max(maxZ, max(max(f.z0, f.z1), max(f.z2, f.z3)))
        }
        // Include tyres in full envelope
        val tyreMinX = -CarModel3D.FRONT_TRACK_X - CarModel3D.FRONT_WHEEL_W * 0.5f
        val tyreMaxX = CarModel3D.FRONT_TRACK_X + CarModel3D.FRONT_WHEEL_W * 0.5f
        val rMinX = -CarModel3D.REAR_TRACK_X - CarModel3D.REAR_WHEEL_W * 0.5f
        val rMaxX = CarModel3D.REAR_TRACK_X + CarModel3D.REAR_WHEEL_W * 0.5f
        minX = min(minX, min(tyreMinX, rMinX))
        maxX = max(maxX, max(tyreMaxX, rMaxX))
        minY = min(minY, 0f)
        maxY = max(maxY, max(CarModel3D.FRONT_WHEEL_R * 2f, CarModel3D.REAR_WHEEL_R * 2f))

        val length = maxZ - minZ
        val width = maxX - minX
        val height = maxY - minY
        val wheelbase = CarModel3D.FRONT_AXLE_Z - CarModel3D.REAR_AXLE_Z
        val roadWidth = GameConfig.ROAD_HALF_WIDTH * 2f
        val widthPct = width / roadWidth * 100f

        println("=== CAR MODEL METRICS [$phase] ===")
        println(String.format(Locale.US, "Length:    %.3f m (z %.3f .. %.3f)", length, minZ, maxZ))
        println(String.format(Locale.US, "Width:     %.3f m (x %.3f .. %.3f)", width, minX, maxX))
        println(String.format(Locale.US, "Height:    %.3f m (y %.3f .. %.3f)", height, minY, maxY))
        println(String.format(Locale.US, "Wheelbase: %.3f m (FA %.3f .. RA %.3f)", wheelbase, CarModel3D.FRONT_AXLE_Z, CarModel3D.REAR_AXLE_Z))
        println(String.format(Locale.US, "Front tyre: dia %.3f m, width %.3f m", CarModel3D.FRONT_WHEEL_R * 2f, CarModel3D.FRONT_WHEEL_W))
        println(String.format(Locale.US, "Rear tyre:  dia %.3f m, width %.3f m", CarModel3D.REAR_WHEEL_R * 2f, CarModel3D.REAR_WHEEL_W))
        println(String.format(Locale.US, "Road width: %.2f m -> car occupies %.1f%%", roadWidth, widthPct))
        println("LOD0_HERO: ${hero.faces.size} faces (${hero.triangleCount} logical tris)")
        println("LOD1_MID:  ${mid.faces.size} faces (${mid.triangleCount} logical tris)")
        println("LOD2_FAR:  ${far.faces.size} faces (${far.triangleCount} logical tris)")

        val statsLine = buildString {
            appendLine("phase=$phase")
            appendLine(String.format(Locale.US, "length=%.3f", length))
            appendLine(String.format(Locale.US, "width=%.3f", width))
            appendLine(String.format(Locale.US, "height=%.3f", height))
            appendLine(String.format(Locale.US, "wheelbase=%.3f", wheelbase))
            appendLine(String.format(Locale.US, "frontDia=%.3f", CarModel3D.FRONT_WHEEL_R * 2f))
            appendLine(String.format(Locale.US, "frontW=%.3f", CarModel3D.FRONT_WHEEL_W))
            appendLine(String.format(Locale.US, "rearDia=%.3f", CarModel3D.REAR_WHEEL_R * 2f))
            appendLine(String.format(Locale.US, "rearW=%.3f", CarModel3D.REAR_WHEEL_W))
            appendLine(String.format(Locale.US, "roadWidth=%.2f", roadWidth))
            appendLine(String.format(Locale.US, "widthPct=%.1f", widthPct))
            appendLine("heroFaces=${hero.faces.size}")
            appendLine("heroTris=${hero.triangleCount}")
            appendLine("midFaces=${mid.faces.size}")
            appendLine("midTris=${mid.triangleCount}")
            appendLine("farFaces=${far.faces.size}")
            appendLine("farTris=${far.triangleCount}")
        }
        File(outDir, "${phase}_metrics.txt").writeText(statsLine)

        val presets = listOf(
            // Chase matches gameplay perspective showing 14m road framing
            CamPreset("chase", camX = 0.0f, camY = if (phase == "before") 3.95f else 2.55f, camZ = if (phase == "before") -10.8f else -8.8f, targetX = 0f, targetY = 0.45f, targetZ = 1.6f, fovScale = 1.05f, showRoad = true),
            // Dramatic front 3/4 close-up showing nose, wing elements, sidepod inlets, halo & helmet
            CamPreset("closeup", camX = 3.1f, camY = 1.32f, camZ = 4.2f, targetX = 0f, targetY = 0.40f, targetZ = 0.25f, fovScale = 1.25f),
            // Pure orthographic-like profile side view verifying 5.6 m length, 3.5 m wheelbase & low roofline
            CamPreset("side", camX = 9.5f, camY = 0.72f, camZ = 0.0f, targetX = 0f, targetY = 0.42f, targetZ = 0.0f, fovScale = 1.60f)
        )

        val srMesh = CarModel3D.lod0Showroom
        println("LOD0_SHOWROOM: ${srMesh.faces.size} faces (${srMesh.triangleCount} logical tris)")
        File(outDir, "${phase}_metrics.txt").appendText("showroomFaces=${srMesh.faces.size}\nshowroomTris=${srMesh.triangleCount}\n")

        for (preset in presets) {
            val svg = renderToSvg(hero, preset, phase, length, width, height, wheelbase, roadWidth, widthPct)
            val file = File(outDir, "${phase}_${preset.name}.svg")
            file.writeText(svg)
            println("Saved ${file.absolutePath} (${svg.length} bytes)")
        }

        // Export Showroom 15k-20k wireframe close-up proof
        if (phase == "after") {
            val wirePreset = CamPreset("showroom_wire", camX = 3.1f, camY = 1.32f, camZ = 4.2f, targetX = 0f, targetY = 0.40f, targetZ = 0.25f, fovScale = 1.25f)
            val wireSvg = renderToSvg(srMesh, wirePreset, "after", length, width, height, wheelbase, roadWidth, widthPct, wireframe = true)
            val wireFile = File(outDir, "after_showroom_wire.svg")
            wireFile.writeText(wireSvg)
            println("Saved ${wireFile.absolutePath} (${wireSvg.length} bytes)")

            // Strict proportion & LOD budget assertions
            check(length in 5.55f..5.66f) { "Expected ~5.60 m length, got $length" }
            check(width in 1.98f..2.03f) { "Expected ~2.00 m width, got $width" }
            check(height in 0.92f..0.98f) { "Expected ~0.95 m height, got $height" }
            check(wheelbase in 3.45f..3.55f) { "Expected ~3.50 m wheelbase, got $wheelbase" }
            check(srMesh.triangleCount in 15_000..20_000) { "Expected 15k-20k Showroom tris, got ${srMesh.triangleCount}" }
        }
    }

    private fun renderToSvg(
        mesh: CarModel3D.CarMesh,
        cam: CamPreset,
        phase: String,
        length: Float,
        width: Float,
        height: Float,
        wheelbase: Float,
        roadWidth: Float,
        widthPct: Float,
        wireframe: Boolean = false
    ): String {
        val w = 960
        val h = 540
        val halfW = w * 0.5f
        val halfH = h * 0.5f

        val fxRaw = cam.targetX - cam.camX
        val fyRaw = cam.targetY - cam.camY
        val fzRaw = cam.targetZ - cam.camZ
        val fLen = max(1e-4f, sqrt(fxRaw * fxRaw + fyRaw * fyRaw + fzRaw * fzRaw))
        val fx = fxRaw / fLen; val fy = fyRaw / fLen; val fz = fzRaw / fLen

        val rxRaw = fz
        val rzRaw = -fx
        val rLen = max(1e-4f, sqrt(rxRaw * rxRaw + rzRaw * rzRaw))
        val rx = rxRaw / rLen; val rz = rzRaw / rLen
        val ux = fy * rz
        val uy = fz * rx - fx * rz
        val uz = -fy * rx

        val focal = min(w, h) * 0.88f * cam.fovScale
        fun projPt(x: Float, y: Float, z: Float): Triple<Float, Float, Float>? {
            val dx = x - cam.camX; val dy = y - cam.camY; val dz = z - cam.camZ
            val cz = dx * fx + dy * fy + dz * fz
            if (cz < 0.25f) return null
            val cx = dx * rx + dz * rz
            val cy = dx * ux + dy * uy + dz * uz
            return Triple(halfW + (cx / cz) * focal, halfH - (cy / cz) * focal, cz)
        }

        val sb = StringBuilder(64000)
        sb.append("<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 $w $h' width='$w' height='$h'>\n")
        sb.append("<defs><linearGradient id='bg' x1='0' y1='0' x2='0' y2='1'>")
        sb.append("<stop offset='0%' stop-color='#090d14'/><stop offset='52%' stop-color='#151d2b'/><stop offset='100%' stop-color='#0d121a'/>")
        sb.append("</linearGradient></defs>\n")
        sb.append("<rect width='$w' height='$h' fill='url(#bg)'/>\n")

        // Subtle horizon/ground grid & road edges
        if (cam.showRoad) {
            val hw = roadWidth * 0.5f
            val pFL = projPt(-hw, 0f, 36f); val pFR = projPt(hw, 0f, 36f)
            val pNL = projPt(-hw, 0f, -6f); val pNR = projPt(hw, 0f, -6f)
            if (pFL != null && pFR != null && pNL != null && pNR != null) {
                sb.append(String.format(Locale.US, "<polygon points='%.1f,%.1f %.1f,%.1f %.1f,%.1f %.1f,%.1f' fill='#1f2633' stroke='#ef4444' stroke-width='2'/>\n", pNL.first, pNL.second, pNR.first, pNR.second, pFR.first, pFR.second, pFL.first, pFL.second))
            }
            for (z in -2..32 step 4) {
                val a = projPt(-0.12f, 0.01f, z.toFloat())
                val b = projPt(0.12f, 0.01f, z + 2f)
                if (a != null && b != null) {
                    sb.append(String.format(Locale.US, "<line x1='%.1f' y1='%.1f' x2='%.1f' y2='%.1f' stroke='#64748b' stroke-width='2' opacity='0.5'/>\n", a.first, a.second, b.first, b.second))
                }
            }
            // Kerb bands
            for (z in -4..32 step 2) {
                val col = if ((z / 2) % 2 == 0) "#dc2626" else "#f8fafc"
                val l0 = projPt(-hw - 0.8f, 0.02f, z.toFloat()); val l1 = projPt(-hw, 0.02f, z.toFloat())
                val l2 = projPt(-hw, 0.02f, z + 2f); val l3 = projPt(-hw - 0.8f, 0.02f, z + 2f)
                if (l0 != null && l1 != null && l2 != null && l3 != null) {
                    sb.append(String.format(Locale.US, "<polygon points='%.1f,%.1f %.1f,%.1f %.1f,%.1f %.1f,%.1f' fill='%s' opacity='0.75'/>\n", l0.first, l0.second, l1.first, l1.second, l2.first, l2.second, l3.first, l3.second, col))
                }
                val r0 = projPt(hw, 0.02f, z.toFloat()); val r1 = projPt(hw + 0.8f, 0.02f, z.toFloat())
                val r2 = projPt(hw + 0.8f, 0.02f, z + 2f); val r3 = projPt(hw, 0.02f, z + 2f)
                if (r0 != null && r1 != null && r2 != null && r3 != null) {
                    sb.append(String.format(Locale.US, "<polygon points='%.1f,%.1f %.1f,%.1f %.1f,%.1f %.1f,%.1f' fill='%s' opacity='0.75'/>\n", r0.first, r0.second, r1.first, r1.second, r2.first, r2.second, r3.first, r3.second, col))
                }
            }
        } else {
            // Studio meter grid on ground plane
            for (gx in -4..4) {
                val a = projPt(gx.toFloat(), 0f, -4f); val b = projPt(gx.toFloat(), 0f, 4f)
                if (a != null && b != null) {
                    sb.append(String.format(Locale.US, "<line x1='%.1f' y1='%.1f' x2='%.1f' y2='%.1f' stroke='#1e293b' stroke-width='1'/>\n", a.first, a.second, b.first, b.second))
                }
            }
            for (gz in -4..4) {
                val a = projPt(-4f, 0f, gz.toFloat()); val b = projPt(4f, 0f, gz.toFloat())
                if (a != null && b != null) {
                    sb.append(String.format(Locale.US, "<line x1='%.1f' y1='%.1f' x2='%.1f' y2='%.1f' stroke='#1e293b' stroke-width='1'/>\n", a.first, a.second, b.first, b.second))
                }
            }
        }

        // Contact shadow
        val shC = projPt(0f, 0.01f, -0.05f)
        if (shC != null) {
            val sxR = if (cam.name == "side") 3.05f / shC.third * focal else 1.15f / shC.third * focal
            val syR = if (cam.name == "side") 0.16f / shC.third * focal else 0.72f / shC.third * focal
            sb.append(String.format(Locale.US, "<ellipse cx='%.1f' cy='%.1f' rx='%.1f' ry='%.1f' fill='#000000' opacity='0.58'/>\n", shC.first, shC.second, sxR, syR))
        }

        val quads = ArrayList<DrawQuad>(mesh.faces.size + 128)
        val sunX = 0.45f; val sunY = 0.78f; val sunZ = 0.43f

        fun shadeHex(argb: Long, lit: Float, spec: Float = 0f): String {
            var r = (((argb ushr 16) and 0xFF) * lit).toInt()
            var g = (((argb ushr 8) and 0xFF) * lit).toInt()
            var b = ((argb and 0xFF) * lit).toInt()
            if (spec > 0f) {
                r = (r + (255 - r) * spec).toInt()
                g = (g + (255 - g) * spec).toInt()
                b = (b + (255 - b) * spec).toInt()
            }
            return String.format("#%02x%02x%02x", r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255))
        }

        fun pushFace(
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float,
            x2: Float, y2: Float, z2: Float,
            x3: Float, y3: Float, z3: Float,
            nx: Float, ny: Float, nz: Float,
            mat: CarModel3D.PartMat,
            ao: Float,
            baseArgb: Long
        ) {
            val midX = (x0 + x1 + x2 + x3) * 0.25f
            val midY = (y0 + y1 + y2 + y3) * 0.25f
            val midZ = (z0 + z1 + z2 + z3) * 0.25f
            val vx = cam.camX - midX; val vy = cam.camY - midY; val vz = cam.camZ - midZ
            if (nx * vx + ny * vy + nz * vz < -0.05f && mat != CarModel3D.PartMat.SUSPENSION && mat != CarModel3D.PartMat.DRS_FLAP) return
            val p0 = projPt(x0, y0, z0) ?: return
            val p1 = projPt(x1, y1, z1) ?: return
            val p2 = projPt(x2, y2, z2) ?: return
            val p3 = projPt(x3, y3, z3) ?: return
            val ndotl = max(0f, nx * sunX + ny * sunY + nz * sunZ)
            val vl = max(1e-4f, sqrt(vx * vx + vy * vy + vz * vz))
            val vxN = vx / vl; val vyN = vy / vl; val vzN = vz / vl
            val ndotv = max(0f, nx * vxN + ny * vyN + nz * vzN)
            val hemi = 0.40f + ny * 0.22f
            val lit = ((hemi * 0.56f + ndotl * 0.68f) * ao).coerceIn(0.16f, 1.18f)
            var spec = 0f
            if (mat == CarModel3D.PartMat.PAINT || mat == CarModel3D.PartMat.HELMET || mat == CarModel3D.PartMat.VISOR || mat == CarModel3D.PartMat.SPONSOR_PANEL) {
                val hx = sunX + vxN; val hy = sunY + vyN; val hz = sunZ + vzN
                val hl = max(1e-4f, sqrt(hx * hx + hy * hy + hz * hz))
                val sp = max(0f, (nx * hx + ny * hy + nz * hz) / hl)
                val omv = (1f - ndotv).coerceIn(0f, 1f)
                val fresnel = omv * omv * omv * (if (ny > -0.15f) 0.24f else 0.06f)
                val sp2 = sp * sp; val sp4 = sp2 * sp2
                spec = if (mat == CarModel3D.PartMat.VISOR) {
                    (sp4 * 0.82f + fresnel * 1.4f + 0.14f).coerceIn(0.08f, 0.88f)
                } else {
                    (sp4 * sp4 * 0.62f + sp2 * 0.09f + fresnel).coerceIn(0f, 0.64f)
                }
            }
            val depth = (p0.third + p1.third + p2.third + p3.third) * 0.25f
            val hex = shadeHex(baseArgb, lit, spec)
            val strokeHex = when {
                wireframe -> "#22d3ee"
                else -> hex
            }
            quads.add(DrawQuad(p0.first, p0.second, p1.first, p1.second, p2.first, p2.second, p3.first, p3.second, depth, hex, strokeHex, if (wireframe) 0.30f else 0.50f))
        }

        // Body faces (Velo Rosso hero livery)
        for (f in mesh.faces) {
            val baseCol = when (f.mat) {
                CarModel3D.PartMat.PAINT, CarModel3D.PartMat.SPONSOR_PANEL -> 0xFFE11D2EL
                CarModel3D.PartMat.ACCENT, CarModel3D.PartMat.NUMBER_PANEL -> 0xFFF8FAFCL
                CarModel3D.PartMat.CARBON, CarModel3D.PartMat.SUSPENSION -> 0xFF1F2735L
                CarModel3D.PartMat.MATTE_DARK -> 0xFF0E1117L
                CarModel3D.PartMat.HELMET -> 0xFF38BDF8L
                CarModel3D.PartMat.VISOR -> 0xFF0A1428L
                CarModel3D.PartMat.DRS_FLAP -> 0xFFF8FAFCL
                CarModel3D.PartMat.EXHAUST -> 0xFF64748BL
                CarModel3D.PartMat.RAIN_LIGHT -> 0xFFFF2424L
                CarModel3D.PartMat.RIM_ALLOY -> 0xFFCBD5E1L
                CarModel3D.PartMat.BRAKE_DISC -> 0xFF94A3B8L
                CarModel3D.PartMat.BRAKE_CALIPER -> 0xFFEF4444L
                else -> 0xFF171C26L
            }
            pushFace(f.x0, f.y0, f.z0, f.x1, f.y1, f.z1, f.x2, f.y2, f.z2, f.x3, f.y3, f.z3, f.nx, f.ny, f.nz, f.mat, f.ao, baseCol)
        }

        // 4 solid 360° wheels: tread cylinders, BOTH outer & inner sidewalls, compound ring, alloy rim lip, spokes & center-lock nut!
        val wxs = floatArrayOf(-CarModel3D.FRONT_TRACK_X, CarModel3D.FRONT_TRACK_X, -CarModel3D.REAR_TRACK_X, CarModel3D.REAR_TRACK_X)
        val wzs = floatArrayOf(CarModel3D.FRONT_AXLE_Z, CarModel3D.FRONT_AXLE_Z, CarModel3D.REAR_AXLE_Z, CarModel3D.REAR_AXLE_Z)
        val wrs = floatArrayOf(CarModel3D.FRONT_WHEEL_R, CarModel3D.FRONT_WHEEL_R, CarModel3D.REAR_WHEEL_R, CarModel3D.REAR_WHEEL_R)
        val wws = floatArrayOf(CarModel3D.FRONT_WHEEL_W, CarModel3D.FRONT_WHEEL_W, CarModel3D.REAR_WHEEL_W, CarModel3D.REAR_WHEEL_W)
        val segs = 24
        val step = (2.0 * PI / segs).toFloat()
        for (wi in 0 until 4) {
            val wcx = wxs[wi]; val wcy = wrs[wi]; val wcz = wzs[wi]
            val r = wrs[wi]; val hw = wws[wi] * 0.5f
            val sideOut = if (wcx >= 0f) 1f else -1f
            for (si in 0 until segs) {
                val a0 = si * step; val a1 = a0 + step
                val c0 = cos(a0); val s0 = sin(a0); val c1 = cos(a1); val s1 = sin(a1)
                val ny = sin(a0 + step * 0.5f); val nz = cos(a0 + step * 0.5f)
                val ao = (0.42f + (ny + 1f) * 0.30f).coerceIn(0.30f, 0.96f)
                pushFace(
                    wcx - hw, wcy + s0 * r, wcz + c0 * r,
                    wcx + hw, wcy + s0 * r, wcz + c0 * r,
                    wcx + hw, wcy + s1 * r, wcz + c1 * r,
                    wcx - hw, wcy + s1 * r, wcz + c1 * r,
                    0f, ny, nz, CarModel3D.PartMat.TYRE_RUBBER, ao, 0xFF181C24L
                )
                // Emit BOTH outer & inner sidewalls so far-side wheels are never hollow!
                val ri = r * 0.56f
                for (faceSign in floatArrayOf(-1f, 1f)) {
                    val sx = wcx + faceSign * hw
                    pushFace(
                        sx, wcy + s0 * r, wcz + c0 * r,
                        sx, wcy + s1 * r, wcz + c1 * r,
                        sx, wcy + s1 * ri, wcz + c1 * ri,
                        sx, wcy + s0 * ri, wcz + c0 * ri,
                        faceSign, 0f, 0f, CarModel3D.PartMat.TYRE_RUBBER, (0.68f + (ny + 1f) * 0.14f), 0xFF141820L
                    )
                    // Recessed dark wheel barrel backing
                    pushFace(
                        sx - faceSign * 0.018f, wcy, wcz,
                        sx - faceSign * 0.018f, wcy + s0 * ri, wcz + c0 * ri,
                        sx - faceSign * 0.018f, wcy + s1 * ri, wcz + c1 * ri,
                        sx - faceSign * 0.018f, wcy, wcz,
                        faceSign, 0f, 0f, CarModel3D.PartMat.MATTE_DARK, 0.45f, 0xFF0A0D13L
                    )
                    // Machined alloy rim lip ring
                    val lip0 = ri * 0.90f; val lip1 = ri * 1.02f
                    pushFace(
                        sx + faceSign * 0.002f, wcy + s0 * lip1, wcz + c0 * lip1,
                        sx + faceSign * 0.002f, wcy + s1 * lip1, wcz + c1 * lip1,
                        sx + faceSign * 0.002f, wcy + s1 * lip0, wcz + c1 * lip0,
                        sx + faceSign * 0.002f, wcy + s0 * lip0, wcz + c0 * lip0,
                        faceSign, 0f, 0f, CarModel3D.PartMat.RIM_ALLOY, 0.92f, 0xFF64748BL
                    )
                    // Alternating metallic turbine spokes (12 spokes around rim)
                    if (si % 2 == 0) {
                        val spIn = r * 0.14f; val spOut = ri * 0.92f
                        pushFace(
                            sx - faceSign * 0.008f, wcy + s0 * spOut, wcz + c0 * spOut,
                            sx - faceSign * 0.008f, wcy + s1 * spOut, wcz + c1 * spOut,
                            sx - faceSign * 0.008f, wcy + s1 * spIn, wcz + c1 * spIn,
                            sx - faceSign * 0.008f, wcy + s0 * spIn, wcz + c0 * spIn,
                            faceSign, 0f, 0f, CarModel3D.PartMat.RIM_ALLOY, 0.88f, 0xFF94A3B8L
                        )
                    }
                    // Center-lock anodized wheel nut (red left / blue right)
                    val nutR = r * 0.12f
                    val nutCol = if (wcx < 0f) 0xFFDC2626L else 0xFF2563EBL
                    pushFace(
                        sx + faceSign * 0.004f, wcy, wcz,
                        sx + faceSign * 0.004f, wcy + s0 * nutR, wcz + c0 * nutR,
                        sx + faceSign * 0.004f, wcy + s1 * nutR, wcz + c1 * nutR,
                        sx + faceSign * 0.004f, wcy, wcz,
                        faceSign, 0f, 0f, CarModel3D.PartMat.RIM_ALLOY, 1.0f, nutCol
                    )
                }
                // Segmented compound stripe on outer sidewall (3 sleek F1 racing arcs)
                if ((si % 8) < 6) {
                    val sx = wcx + sideOut * hw
                    val rc0 = r * 0.72f; val rc1 = r * 0.80f
                    pushFace(
                        sx + sideOut * 0.003f, wcy + s0 * rc1, wcz + c0 * rc1,
                        sx + sideOut * 0.003f, wcy + s1 * rc1, wcz + c1 * rc1,
                        sx + sideOut * 0.003f, wcy + s1 * rc0, wcz + c1 * rc0,
                        sx + sideOut * 0.003f, wcy + s0 * rc0, wcz + c0 * rc0,
                        sideOut, 0f, 0f, CarModel3D.PartMat.ACCENT, 0.96f, 0xFFEF4444L
                    )
                }
            }
        }

        quads.sortByDescending { it.depth }
        for (q in quads) {
            sb.append(
                String.format(
                    Locale.US,
                    "<polygon points='%.1f,%.1f %.1f,%.1f %.1f,%.1f %.1f,%.1f' fill='%s' stroke='%s' stroke-width='%.2f' stroke-linejoin='round'/>\n",
                    q.x0, q.y0, q.x1, q.y1, q.x2, q.y2, q.x3, q.y3, q.fillHex, q.strokeHex, q.strokeW
                )
            )
        }

        // HUD annotations
        val badgeCol = if (phase == "before") "#f59e0b" else "#22d3ee"
        sb.append("<rect x='18' y='16' width='430' height='58' rx='10' fill='#090d14' fill-opacity='0.84' stroke='$badgeCol' stroke-width='1.5'/>\n")
        sb.append("<text x='32' y='40' fill='$badgeCol' font-family='monospace' font-size='16' font-weight='bold'>${phase.uppercase()} — ${cam.name.uppercase()} VIEW</text>\n")
        sb.append(
            String.format(
                Locale.US,
                "<text x='32' y='61' fill='#cbd5e1' font-family='monospace' font-size='12'>L %.2fm · W %.2fm · H %.2fm · WB %.2fm · Road %.1f%% · %d tris</text>\n",
                length, width, height, wheelbase, widthPct, mesh.triangleCount
            )
        )
        sb.append("</svg>\n")
        return sb.toString()
    }
}
