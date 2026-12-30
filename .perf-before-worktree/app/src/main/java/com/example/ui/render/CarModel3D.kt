package com.example.ui.render

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin procedural 3D Formula car geometry builder (zero external assets, zero Android deps).
 * Local car space: +X = right, +Y = up (0 = asphalt contact plane), +Z = forward (nose).
 *
 * Real-world modern Grand Prix reference proportions (1 unit = 1 metre):
 * - Overall length:  5.60 m (nose tip +2.88 m, tail/rear wing -2.72 m)
 * - Overall width:   2.00 m (front wing endplates & outer tyre faces ±1.00 m)
 * - Overall height:  0.95 m (roll-hoop airbox / T-cam peak)
 * - Wheelbase:       3.50 m (front axle +1.75 m, rear axle -1.75 m)
 * - Tyres:           0.72 m dia (r = 0.36 m), front width 0.30 m, rear width 0.40 m
 *
 * Dual-detail Hero LOD hierarchy (identical silhouette across all tiers):
 * - LOD0_SHOWROOM: 15k–20k triangle sculpted lofted mesh with smooth normals for the Garage turntable.
 * - LOD0_HERO:     Lean sculpted smooth-normal mesh for on-track play (within perf budget).
 * - LOD1_MID:      Reduced-ring AI silhouette at medium distance.
 * - LOD2_FAR:      Ultra-lean AI silhouette preserving exact wing/tyre/fin proportions.
 */
object CarModel3D {

    enum class PartMat {
        PAINT,
        ACCENT,
        CARBON,
        MATTE_DARK,
        HELMET,
        VISOR,
        DRS_FLAP,
        EXHAUST,
        SUSPENSION,
        RAIN_LIGHT,
        TYRE_RUBBER,
        RIM_ALLOY,
        BRAKE_DISC,
        BRAKE_CALIPER,
        SPONSOR_PANEL,
        NUMBER_PANEL
    }

    enum class LodLevel { LOD0_SHOWROOM, LOD0_HERO, LOD1_MID, LOD2_FAR }

    /**
     * One convex quad face with smooth-averaged outward normal (plus optional subtle curvature),
     * material slot, baked ambient occlusion (0.24..1.0), and dynamic transform group:
     * 0 = sprung chassis (pitch/roll/heave), 1 = animated DRS rear-wing upper flap.
     */
    class Face(
        val x0: Float, val y0: Float, val z0: Float,
        val x1: Float, val y1: Float, val z1: Float,
        val x2: Float, val y2: Float, val z2: Float,
        val x3: Float, val y3: Float, val z3: Float,
        val nx: Float, val ny: Float, val nz: Float,
        val mat: PartMat,
        val ao: Float,
        val dynGroup: Int = 0,
        val isSidewall: Boolean = false
    )

    class CarMesh(val lod: LodLevel, val faces: Array<Face>) {
        /** Exact logical triangle count (each quad = 2 triangles). */
        val triangleCount: Int = faces.size * 2
    }

    // Shared immutable meshes reused across every car in the race & showroom (zero leak on restart)
    val lod0Showroom: CarMesh by lazy { buildMesh(LodLevel.LOD0_SHOWROOM) }
    val lod0Hero: CarMesh by lazy { buildMesh(LodLevel.LOD0_HERO) }
    val lod1Mid: CarMesh by lazy { buildMesh(LodLevel.LOD1_MID) }
    val lod2Far: CarMesh by lazy { buildMesh(LodLevel.LOD2_FAR) }

    fun meshFor(lod: LodLevel): CarMesh = when (lod) {
        LodLevel.LOD0_SHOWROOM -> lod0Showroom
        LodLevel.LOD0_HERO -> lod0Hero
        LodLevel.LOD1_MID -> lod1Mid
        LodLevel.LOD2_FAR -> lod2Far
    }

    /** Exact F1 reference dimensions in local car space (front Z+, rear Z-). */
    const val CAR_LENGTH = 5.60f
    const val CAR_WIDTH = 2.00f
    const val CAR_HEIGHT = 0.95f
    const val FRONT_AXLE_Z = 1.75f
    const val REAR_AXLE_Z = -1.75f
    const val WHEELBASE = FRONT_AXLE_Z - REAR_AXLE_Z // 3.50 m
    const val FRONT_TRACK_X = 0.85f  // outer face = 0.85 + 0.15 = 1.00 m -> 2.00 m total width
    const val REAR_TRACK_X = 0.80f   // outer face = 0.80 + 0.20 = 1.00 m -> 2.00 m total width
    const val FRONT_WHEEL_R = 0.36f  // 0.72 m dia
    const val REAR_WHEEL_R = 0.36f   // 0.72 m dia
    const val FRONT_WHEEL_W = 0.30f
    const val REAR_WHEEL_W = 0.40f

    /** DRS flap hinge pivot in car local space. */
    const val DRS_PIVOT_Y = 0.84f
    const val DRS_PIVOT_Z = -2.44f

    /** Key reference extents. */
    const val NOSE_TIP_Z = 2.88f
    const val TAIL_Z = -2.72f

    private data class SuperRing(
        val z: Float,
        val cy: Float,
        val rx: Float,
        val ry: Float,
        val superPower: Float = 2.2f, // 2.0 = pure ellipse, >2 = rounded chamfer rectangle
        val flatBot: Float = 0.35f,   // flattens underside subtly for ground-effect floor fit
        val xOffset: Float = 0f,
        val matOverride: PartMat? = null,
        val aoOverride: Float = -1f
    )

    private fun buildMesh(lod: LodLevel): CarMesh {
        val initCap = when (lod) {
            LodLevel.LOD0_SHOWROOM -> 9400
            LodLevel.LOD0_HERO -> 1650
            LodLevel.LOD1_MID -> 240
            LodLevel.LOD2_FAR -> 44
        }
        val out = ArrayList<Face>(initCap)

        if (lod == LodLevel.LOD2_FAR) {
            buildFarLod(out)
            return CarMesh(lod, out.toTypedArray())
        }

        val isShowroom = lod == LodLevel.LOD0_SHOWROOM
        val isHero = lod == LodLevel.LOD0_HERO || isShowroom

        // Sculpted smooth tessellation: Showroom 15k–20k tris; Hero ~2.2k–2.8k smooth tris on track
        val noseRingSegs = when (lod) {
            LodLevel.LOD0_SHOWROOM -> 36
            LodLevel.LOD0_HERO -> 12
            LodLevel.LOD1_MID -> 6
            LodLevel.LOD2_FAR -> 4
        }
        val bodySpanSegs = when (lod) {
            LodLevel.LOD0_SHOWROOM -> 30
            LodLevel.LOD0_HERO -> 12
            LodLevel.LOD1_MID -> 6
            LodLevel.LOD2_FAR -> 4
        }
        val sidepodRingSegs = when (lod) {
            LodLevel.LOD0_SHOWROOM -> 30
            LodLevel.LOD0_HERO -> 10
            LodLevel.LOD1_MID -> 6
            LodLevel.LOD2_FAR -> 4
        }
        val wingChordSegs = when (lod) {
            LodLevel.LOD0_SHOWROOM -> 7
            LodLevel.LOD0_HERO -> 2
            else -> 1
        }
        val wingSpanSegs = when (lod) {
            LodLevel.LOD0_SHOWROOM -> 28
            LodLevel.LOD0_HERO -> 4
            else -> 1
        }
        val tubeSegs = when {
            isShowroom -> 14
            isHero -> 5
            else -> 3
        }
        val haloArcSegs = when {
            isShowroom -> 30
            isHero -> 10
            else -> 4
        }

        // ---- 1. Sculpted Underfloor, Venturi Edge Wing & Multi-Strake Rear Diffuser ----
        buildFloorAndDiffuser(out, lod, isShowroom, isHero)

        // ---- 2. Long Low Lofted Nose Cone & Monocoque Tub ----
        buildNoseAndMonocoque(out, lod, isShowroom, isHero, noseRingSegs)

        // ---- 3. Sculpted Sidepods with Undercut, Recessed Inlets & Coke-Bottle Taper ----
        buildSidepods(out, lod, isShowroom, isHero, sidepodRingSegs)

        // ---- 4. Narrow Tapered Engine Cover, Airbox Intake, T-Cam & Shark Fin ----
        buildEngineCoverAndFin(out, lod, isShowroom, isHero, bodySpanSegs)

        // ---- 5. Cockpit Surround, Lathed Driver Helmet, Reflective Visor & Curved Halo ----
        buildCockpitHelmetHalo(out, lod, isShowroom, isHero, tubeSegs, haloArcSegs)

        // ---- 6. Full-Width 2.0 m 4-Element Sculpted Front Wing & Tall Curved Endplates ----
        buildFrontWing(out, lod, isShowroom, isHero, wingSpanSegs, wingChordSegs)

        // ---- 7. 1.0 m Rear Wing: Swan-Neck Pylon, Beam Wing, Main Plane, DRS Flap & Louvered Endplates ----
        buildRearWing(out, lod, isShowroom, isHero, wingSpanSegs, wingChordSegs)

        // ---- 8. Exposed Double Wishbones, Pushrods/Pullrods, Brake Ducts, Discs & Calipers ----
        if (isHero) {
            buildSuspensionAndBrakes(out, isShowroom, tubeSegs)
        }

        // ---- 9. Wing Mirrors, Sculpted Exhaust Tailpipe & Rear Rain/Brake Light ----
        buildDetails(out, lod, isShowroom, isHero, tubeSegs)

        return CarMesh(lod, out.toTypedArray())
    }

    private fun buildFarLod(out: MutableList<Face>) {
        // Same exact 5.60 m × 2.00 m × 0.95 m silhouette at distance
        val nose = arrayOf(
            SuperRing(2.88f, 0.16f, 0.08f, 0.04f),
            SuperRing(1.75f, 0.28f, 0.21f, 0.15f),
            SuperRing(0.45f, 0.36f, 0.34f, 0.26f),
            SuperRing(-0.55f, 0.44f, 0.38f, 0.32f),
            SuperRing(-1.95f, 0.30f, 0.14f, 0.18f),
            SuperRing(-2.55f, 0.26f, 0.09f, 0.10f)
        )
        addSuperLoft(out, nose, segs = 6, mat = PartMat.PAINT, aoBase = 0.88f, capStart = true, capEnd = true)
        // Sidepod blocks
        for (side in floatArrayOf(-1f, 1f)) {
            val sp = arrayOf(
                SuperRing(0.55f, 0.30f, 0.24f, 0.18f, xOffset = side * 0.52f),
                SuperRing(-1.45f, 0.25f, 0.10f, 0.10f, xOffset = side * 0.34f)
            )
            addSuperLoft(out, sp, segs = 4, mat = PartMat.PAINT, aoBase = 0.82f, capStart = true, capEnd = true)
        }
        // Full 2.0 m front wing
        addAirfoilStrip(out, -1.00f, 1.00f, 2.52f, 2.86f, 0.08f, 0.13f, 0.03f, 1, 1, PartMat.CARBON, 0.72f)
        // 1.0 m rear wing
        addAirfoilStrip(out, -0.50f, 0.50f, -2.72f, -2.26f, 0.74f, 0.88f, 0.08f, 1, 1, PartMat.ACCENT, 0.88f)
        // Shark fin + airbox peak at 0.95 m
        addFin(out, 0f, 0.92f, -0.42f, 0.82f, -2.02f, 0.44f, -2.02f, 0.62f, -0.42f, 0.024f, PartMat.ACCENT, 0.92f)
    }

    private fun buildFloorAndDiffuser(
        out: MutableList<Face>,
        lod: LodLevel,
        isShowroom: Boolean,
        isHero: Boolean
    ) {
        val floorSlicesZ = if (isShowroom) 18 else if (isHero) 4 else 2
        val floorSpanSegs = if (isShowroom) 16 else 2
        // Ground-effect floor pan extending from behind front wheels to diffuser exit
        val zFront = 1.15f
        val zRear = -2.02f
        val halfSpan = 0.76f // 1.52 m floor width inside 2.0 m tyres
        for (iz in 0 until floorSlicesZ) {
            val t0 = iz.toFloat() / floorSlicesZ
            val t1 = (iz + 1).toFloat() / floorSlicesZ
            val z0 = lerp(zFront, zRear, t0)
            val z1 = lerp(zFront, zRear, t1)
            val w0 = lerp(0.46f, halfSpan, (t0 * 2.8f).coerceAtMost(1f)) * if (t0 > 0.82f) lerp(1f, 0.72f, (t0 - 0.82f) / 0.18f) else 1f
            val w1 = lerp(0.46f, halfSpan, (t1 * 2.8f).coerceAtMost(1f)) * if (t1 > 0.82f) lerp(1f, 0.72f, (t1 - 0.82f) / 0.18f) else 1f
            val yBot = 0.055f
            val yTop = 0.088f
            for (ix in 0 until floorSpanSegs) {
                val u0 = -1f + 2f * (ix.toFloat() / floorSpanSegs)
                val u1 = -1f + 2f * ((ix + 1).toFloat() / floorSpanSegs)
                val x00 = u0 * w0; val x10 = u1 * w0
                val x01 = u0 * w1; val x11 = u1 * w1
                val edgeLift0 = if (abs(u0) > 0.82f) 0.018f else 0f
                val edgeLift1 = if (abs(u1) > 0.82f) 0.018f else 0f
                val ao = (0.42f + abs(u0 + u1) * 0.09f).coerceAtMost(0.62f)
                addQuad(out, x00, yTop + edgeLift0, z0, x10, yTop + edgeLift1, z0, x11, yTop + edgeLift1, z1, x01, yTop + edgeLift0, z1, 0f, 1f, 0f, PartMat.CARBON, ao)
                if (isShowroom || ix == 0 || ix == floorSpanSegs - 1) {
                    addQuad(out, x01, yBot, z1, x11, yBot, z1, x10, yBot, z0, x00, yBot, z0, 0f, -1f, 0f, PartMat.MATTE_DARK, 0.28f)
                }
            }
            // Sculpted side floor edge wing lips
            for (side in floatArrayOf(-1f, 1f)) {
                val ex0 = side * w0; val ex1 = side * w1
                val lipH = 0.032f
                addQuad(out, ex0, yBot, z0, ex1, yBot, z1, ex1, yTop + lipH, z1, ex0, yTop + lipH, z0, side, 0.15f, 0f, PartMat.CARBON, 0.54f)
                if (isHero && t0 > 0.25f && t0 < 0.72f) {
                    addQuad(out, ex0 + side * 0.01f, yTop + lipH, z0, ex1 + side * 0.01f, yTop + lipH, z1, ex1 + side * 0.01f, yTop + lipH + 0.022f, z1, ex0 + side * 0.01f, yTop + lipH + 0.022f, z0, side, 0.4f, 0f, PartMat.ACCENT, 0.72f)
                }
            }
        }

        // Rear diffuser ramp + vertical strakes (strong AO in tunnel)
        val diffSegs = if (isShowroom) 14 else if (isHero) 4 else 1
        for (i in 0 until diffSegs) {
            val t0 = i.toFloat() / diffSegs
            val t1 = (i + 1).toFloat() / diffSegs
            val z0 = lerp(-1.82f, -2.56f, t0)
            val z1 = lerp(-1.82f, -2.56f, t1)
            val y0 = lerp(0.06f, 0.28f, t0 * t0)
            val y1 = lerp(0.06f, 0.28f, t1 * t1)
            val hw0 = lerp(0.56f, 0.48f, t0)
            val hw1 = lerp(0.56f, 0.48f, t1)
            addQuad(out, -hw0, y0, z0, hw0, y0, z0, hw1, y1, z1, -hw1, y1, z1, 0f, -0.35f, -0.94f, PartMat.MATTE_DARK, 0.34f)
            addQuad(out, -hw1, y1 + 0.04f, z1, hw1, y1 + 0.04f, z1, hw0, y0 + 0.04f, z0, -hw0, y0 + 0.04f, z0, 0f, 0.92f, -0.38f, PartMat.CARBON, 0.48f)
        }
        if (isHero) {
            val strakeCount = if (isShowroom) 6 else 4
            for (si in 0 until strakeCount) {
                val u = -1f + 2f * (si.toFloat() / (strakeCount - 1))
                val sx = u * 0.44f
                addFin(out, sx, 0.07f, -1.88f, 0.09f, -2.54f, 0.31f, -2.54f, 0.16f, -1.88f, 0.016f, PartMat.CARBON, 0.40f)
            }
            // Floor rear tyre squirt flicks
            for (side in floatArrayOf(-1f, 1f)) {
                addFin(out, side * 0.72f, 0.08f, -1.06f, 0.08f, -1.48f, 0.18f, -1.48f, 0.14f, -1.06f, 0.018f, PartMat.CARBON, 0.56f)
            }
        }
    }

    private fun buildNoseAndMonocoque(
        out: MutableList<Face>,
        lod: LodLevel,
        isShowroom: Boolean,
        isHero: Boolean,
        ringSegs: Int
    ) {
        // Sleek low long modern F1 duck-bill nose cone sweeping cleanly back to cockpit bulkhead (+2.88 m)
        val rawStations = arrayOf(
            SuperRing(2.88f, 0.140f, 0.082f, 0.024f, superPower = 2.6f, flatBot = 0.55f, aoOverride = 0.90f),
            SuperRing(2.74f, 0.168f, 0.128f, 0.048f, superPower = 2.7f, flatBot = 0.55f),
            SuperRing(2.45f, 0.206f, 0.166f, 0.082f, superPower = 2.7f, flatBot = 0.52f),
            SuperRing(2.08f, 0.246f, 0.198f, 0.120f, superPower = 2.8f, flatBot = 0.50f),
            SuperRing(1.75f, 0.288f, 0.230f, 0.162f, superPower = 2.8f, flatBot = 0.48f), // Front axle bulkhead
            SuperRing(1.30f, 0.330f, 0.270f, 0.198f, superPower = 2.9f, flatBot = 0.48f),
            SuperRing(0.85f, 0.356f, 0.305f, 0.224f, superPower = 3.0f, flatBot = 0.50f),
            SuperRing(0.42f, 0.365f, 0.332f, 0.234f, superPower = 3.0f, flatBot = 0.52f)  // Cockpit lip
        )
        val stations = when {
            isShowroom -> subdivideRings(rawStations, 4) // Ultra-smooth 29 axial rings!
            isHero -> subdivideRings(rawStations, 2)     // Smooth curved nose on track too!
            else -> arrayOf(rawStations[0], rawStations[2], rawStations[4], rawStations[6], rawStations[7])
        }
        addSuperLoft(out, stations, segs = ringSegs, mat = PartMat.PAINT, aoBase = 0.94f, capStart = true, capEnd = true)

        // Slim nose tip accent band + subtle racing stripe & race number plate conforming to nose slope
        if (isHero) {
            val stripeSegs = if (isShowroom) 12 else 6
            for (i in 0 until stripeSegs) {
                val t0 = i.toFloat() / stripeSegs
                val t1 = (i + 1).toFloat() / stripeSegs
                val z0 = lerp(0.56f, 2.76f, t0)
                val z1 = lerp(0.56f, 2.76f, t1)
                val y0 = noseTopY(z0) + 0.008f
                val y1 = noseTopY(z1) + 0.008f
                val hw0 = lerp(0.036f, 0.018f, t0)
                val hw1 = lerp(0.036f, 0.018f, t1)
                addQuad(out, -hw0, y0, z0, hw0, y0, z0, hw1, y1, z1, -hw1, y1, z1, 0f, 0.96f, 0.26f, PartMat.ACCENT, 0.98f)
            }
            // Race number panel subtly flush on nose upper deck
            addQuad(
                out,
                -0.105f, noseTopY(1.48f) + 0.012f, 1.48f,
                0.105f, noseTopY(1.48f) + 0.012f, 1.48f,
                0.088f, noseTopY(2.02f) + 0.012f, 2.02f,
                -0.088f, noseTopY(2.02f) + 0.012f, 2.02f,
                0f, 0.95f, 0.30f,
                PartMat.NUMBER_PANEL, 1.0f
            )
            // Nose pitot / vanity probe micro detail on front deck
            addTubeSegment(out, 0f, noseTopY(0.92f) + 0.01f, 0.92f, 0f, noseTopY(0.92f) + 0.068f, 0.98f, 0.007f, 4, PartMat.CARBON, 0.72f)
        }
    }

    private fun noseTopY(z: Float): Float {
        return when {
            z >= 2.74f -> lerp(0.216f, 0.164f, (z - 2.74f) / 0.14f)
            z >= 2.45f -> lerp(0.288f, 0.216f, (z - 2.45f) / 0.29f)
            z >= 2.08f -> lerp(0.366f, 0.288f, (z - 2.08f) / 0.37f)
            z >= 1.75f -> lerp(0.450f, 0.366f, (z - 1.75f) / 0.33f)
            z >= 1.30f -> lerp(0.528f, 0.450f, (z - 1.30f) / 0.45f)
            z >= 0.85f -> lerp(0.580f, 0.528f, (z - 0.85f) / 0.45f)
            else -> lerp(0.599f, 0.580f, ((z - 0.42f) / 0.43f).coerceIn(0f, 1f))
        }
    }

    private fun buildSidepods(
        out: MutableList<Face>,
        lod: LodLevel,
        isShowroom: Boolean,
        isHero: Boolean,
        ringSegs: Int
    ) {
        for (side in floatArrayOf(-1f, 1f)) {
            val rawPods = arrayOf(
                SuperRing(0.50f, 0.37f, 0.22f, 0.16f, superPower = 3.0f, flatBot = 0.55f, xOffset = side * 0.48f, aoOverride = 0.72f),
                SuperRing(0.38f, 0.35f, 0.28f, 0.19f, superPower = 2.6f, flatBot = 0.52f, xOffset = side * 0.51f),
                SuperRing(-0.08f, 0.33f, 0.29f, 0.195f, superPower = 2.5f, flatBot = 0.50f, xOffset = side * 0.51f),
                SuperRing(-0.62f, 0.30f, 0.26f, 0.175f, superPower = 2.4f, flatBot = 0.45f, xOffset = side * 0.46f),
                SuperRing(-1.12f, 0.26f, 0.18f, 0.135f, superPower = 2.2f, flatBot = 0.38f, xOffset = side * 0.34f), // Coke-bottle waist
                SuperRing(-1.58f, 0.23f, 0.11f, 0.095f, superPower = 2.1f, flatBot = 0.30f, xOffset = side * 0.21f),
                SuperRing(-1.92f, 0.22f, 0.06f, 0.065f, superPower = 2.0f, flatBot = 0.25f, xOffset = side * 0.13f)
            )
            val podStations = when {
                isShowroom -> subdivideRings(rawPods, 4)
                isHero -> subdivideRings(rawPods, 2)
                else -> arrayOf(rawPods[0], rawPods[2], rawPods[4], rawPods[6])
            }
            addSuperLoft(out, podStations, segs = ringSegs, mat = PartMat.PAINT, aoBase = 0.88f, capStart = false, capEnd = true)

            // Recessed dark sidepod cooling inlet mouth (strong baked AO inside intake)
            val inletZ = 0.505f
            val inRing = arrayOf(
                SuperRing(inletZ + 0.02f, 0.385f, 0.185f, 0.112f, superPower = 3.2f, flatBot = 0.6f, xOffset = side * 0.485f),
                SuperRing(inletZ - 0.12f, 0.370f, 0.155f, 0.090f, superPower = 3.0f, flatBot = 0.6f, xOffset = side * 0.475f)
            )
            addSuperLoft(out, inRing, segs = if (isShowroom) 16 else 6, mat = PartMat.MATTE_DARK, aoBase = 0.26f, capStart = false, capEnd = true)

            // Sculpted sidepod inlet upper brow lip (carbon) + sponsor decal panel + top accent slash
            if (isHero) {
                addAirfoilStrip(
                    out,
                    x0 = minOf(side * 0.29f, side * 0.68f),
                    x1 = maxOf(side * 0.29f, side * 0.68f),
                    zRear = 0.44f, zFront = 0.59f,
                    yRear = 0.505f, yFront = 0.478f,
                    thick = 0.016f,
                    spanSegs = if (isShowroom) 6 else 1,
                    chordSegs = if (isShowroom) 2 else 1,
                    mat = PartMat.CARBON,
                    ao = 0.66f
                )
                // Sculpted sidepod sponsor panel hugging exact outer contour (zero clipping / zero white box artifact)
                val spX0 = side * 0.802f
                val spX1 = side * 0.722f
                addQuad(
                    out,
                    spX0, 0.295f, 0.26f,
                    spX1, 0.258f, -0.66f,
                    spX1, 0.365f, -0.66f,
                    spX0, 0.405f, 0.26f,
                    side, 0.14f, 0f,
                    PartMat.SPONSOR_PANEL, 0.90f
                )
                // Sleek low-profile sidepod undercut accent pinstripe along upper shoulder curve
                addQuad(
                    out,
                    side * 0.46f, 0.542f, 0.32f,
                    side * 0.68f, 0.502f, 0.18f,
                    side * 0.58f, 0.435f, -0.78f,
                    side * 0.37f, 0.465f, -0.78f,
                    side * 0.32f, 0.94f, 0.08f,
                    PartMat.ACCENT, 0.95f
                )
                // Dark cooling gill vent louver strips on upper sidepod slope
                addQuad(
                    out,
                    side * 0.42f, 0.525f, -0.06f,
                    side * 0.59f, 0.492f, -0.14f,
                    side * 0.55f, 0.458f, -0.58f,
                    side * 0.39f, 0.488f, -0.52f,
                    side * 0.30f, 0.95f, 0.05f,
                    PartMat.MATTE_DARK, 0.38f
                )
            }
        }
    }

    private fun buildEngineCoverAndFin(
        out: MutableList<Face>,
        lod: LodLevel,
        isShowroom: Boolean,
        isHero: Boolean,
        ringSegs: Int
    ) {
        // Sleek tapered engine cover with peak roll-hoop airbox at 0.90 m (T-cam tops out at 0.95 m!)
        val rawCover = arrayOf(
            SuperRing(-0.28f, 0.52f, 0.27f, 0.37f, superPower = 2.1f, flatBot = 0.7f), // Roll-hoop bulkhead (top 0.89 m)
            SuperRing(-0.62f, 0.47f, 0.23f, 0.31f, superPower = 2.1f, flatBot = 0.6f),
            SuperRing(-1.12f, 0.38f, 0.165f, 0.22f, superPower = 2.0f, flatBot = 0.5f),
            SuperRing(-1.68f, 0.30f, 0.115f, 0.135f, superPower = 2.0f, flatBot = 0.4f),
            SuperRing(-2.14f, 0.27f, 0.088f, 0.095f, superPower = 2.0f, flatBot = 0.3f),
            SuperRing(-2.52f, 0.26f, 0.056f, 0.068f, superPower = 2.2f, flatBot = 0.3f)  // Rear crash structure
        )
        val coverStations = when {
            isShowroom -> subdivideRings(rawCover, 4)
            isHero -> subdivideRings(rawCover, 2)
            else -> arrayOf(rawCover[0], rawCover[2], rawCover[4], rawCover[5])
        }
        addSuperLoft(out, coverStations, segs = ringSegs, mat = PartMat.PAINT, aoBase = 0.92f, capStart = true, capEnd = true)

        // Overhead roll-hoop airbox scoop opening (dark recessed intake) + thin T-cam bar (peak = 0.95 m exact!)
        val abRing = arrayOf(
            SuperRing(-0.18f, 0.79f, 0.098f, 0.105f, superPower = 2.4f, flatBot = 0.4f),
            SuperRing(-0.34f, 0.80f, 0.118f, 0.115f, superPower = 2.3f, flatBot = 0.4f)
        )
        addSuperLoft(out, abRing, segs = if (isShowroom) 16 else 6, mat = PartMat.CARBON, aoBase = 0.72f, capStart = false, capEnd = true)
        addDiscCap(out, 0f, 0.79f, -0.18f, 0.072f, 0.078f, 0f, 0f, 1f, if (isShowroom) 14 else 6, PartMat.MATTE_DARK, 0.26f)
        if (isHero) {
            // T-cam stalk & horizontal camera bar reaching exact 0.95 m height
            addFin(out, 0f, 0.89f, -0.25f, 0.89f, -0.32f, 0.945f, -0.32f, 0.945f, -0.25f, 0.020f, PartMat.CARBON, 0.86f)
            addAirfoilStrip(out, -0.17f, 0.17f, -0.31f, -0.25f, 0.935f, 0.935f, 0.015f, if (isShowroom) 4 else 1, 1, PartMat.ACCENT, 0.98f)
        }

        // Sleek sculpted shark fin curving down smoothly from roll-hoop airbox toward beam wing
        val finSegs = if (isShowroom) 10 else 4
        for (i in 0 until finSegs) {
            val t0 = i.toFloat() / finSegs
            val t1 = (i + 1).toFloat() / finSegs
            val z0 = lerp(-0.46f, -1.96f, t0)
            val z1 = lerp(-0.46f, -1.96f, t1)
            val yTop0 = lerp(0.855f, 0.46f, t0 * t0 * 0.45f + t0 * 0.55f)
            val yTop1 = lerp(0.855f, 0.46f, t1 * t1 * 0.45f + t1 * 0.55f)
            val yBot0 = lerp(0.66f, 0.31f, t0)
            val yBot1 = lerp(0.66f, 0.31f, t1)
            addFin(out, 0f, yTop0, z0, yTop1, z1, yBot1, z1, yBot0, z0, 0.016f, PartMat.PAINT, 0.90f)
            // Thin accent spine trim along top edge of shark fin
            addFin(out, 0f, yTop0 + 0.018f, z0, yTop1 + 0.018f, z1, yTop1 - 0.006f, z1, yTop0 - 0.006f, z0, 0.018f, PartMat.ACCENT, 0.96f)
        }
    }

    private fun buildCockpitHelmetHalo(
        out: MutableList<Face>,
        lod: LodLevel,
        isShowroom: Boolean,
        isHero: Boolean,
        tubeSegs: Int,
        haloArcSegs: Int
    ) {
        // Cockpit surround tub sitting slightly ahead of rear axle (centered around z = -0.02 m)
        val tub = arrayOf(
            SuperRing(0.46f, 0.36f, 0.325f, 0.232f, superPower = 3.0f, flatBot = 0.50f),
            SuperRing(0.02f, 0.37f, 0.340f, 0.242f, superPower = 2.9f, flatBot = 0.52f),
            SuperRing(-0.34f, 0.42f, 0.295f, 0.265f, superPower = 2.5f, flatBot = 0.55f)
        )
        addSuperLoft(out, tub, segs = if (isShowroom) 24 else 8, mat = PartMat.PAINT, aoBase = 0.90f, capStart = false, capEnd = false)

        // Dark recessed cockpit well (strong AO) + U-shaped matte carbon headrest padding collar
        val well = arrayOf(
            SuperRing(0.32f, 0.49f, 0.205f, 0.095f, superPower = 2.8f, flatBot = 0.5f),
            SuperRing(-0.24f, 0.49f, 0.215f, 0.095f, superPower = 2.8f, flatBot = 0.5f)
        )
        addSuperLoft(out, well, segs = if (isShowroom) 14 else 8, mat = PartMat.MATTE_DARK, aoBase = 0.28f, capStart = true, capEnd = true)
        if (isHero) {
            // Left/Right/Rear padded headrest wrap around driver helmet
            addFin(out, -0.175f, 0.53f, -0.26f, 0.53f, 0.04f, 0.61f, 0.02f, 0.63f, -0.26f, 0.036f, PartMat.CARBON, 0.56f)
            addFin(out, 0.175f, 0.53f, -0.26f, 0.53f, 0.04f, 0.61f, 0.02f, 0.63f, -0.26f, 0.036f, PartMat.CARBON, 0.56f)
        }

        // Sculpted lathed driver helmet + reflective tinted visor band
        val hLat = if (isShowroom) 12 else if (isHero) 7 else 3
        val hLon = if (isShowroom) 22 else if (isHero) 12 else 6
        val hcx = 0f; val hcy = 0.615f; val hcz = -0.08f
        addLathedHelmet(out, hcx, hcy, hcz, rx = 0.132f, ry = 0.135f, rz = 0.155f, latSegs = hLat, lonSegs = hLon, isShowroom = isShowroom)

        // Curved tubular titanium/carbon Halo safety arch + central vertical strut
        val haloPts = ArrayList<FloatArray>(haloArcSegs + 1)
        for (i in 0..haloArcSegs) {
            val u = -1f + 2f * (i.toFloat() / haloArcSegs) // -1 (left rear) .. 0 (center front) .. +1 (right rear)
            val ang = u * (PI.toFloat() * 0.52f)
            val hx = sin(ang) * 0.26f
            val hz = -0.26f + cos(ang) * 0.56f
            val hy = 0.67f + (1f - u * u) * 0.068f
            haloPts.add(floatArrayOf(hx, hy, hz))
        }
        val haloR = 0.024f
        for (i in 0 until haloPts.size - 1) {
            val a = haloPts[i]; val b = haloPts[i + 1]
            addTubeSegment(out, a[0], a[1], a[2], b[0], b[1], b[2], haloR, tubeSegs, PartMat.CARBON, 0.86f)
        }
        // Central curved front pillar joining nose monocoque
        val pBase = floatArrayOf(0f, 0.565f, 0.52f)
        val pMid = floatArrayOf(0f, 0.675f, 0.43f)
        val pTop = floatArrayOf(0f, 0.738f, 0.30f)
        addTubeSegment(out, pBase[0], pBase[1], pBase[2], pMid[0], pMid[1], pMid[2], 0.023f, tubeSegs, PartMat.CARBON, 0.84f)
        addTubeSegment(out, pMid[0], pMid[1], pMid[2], pTop[0], pTop[1], pTop[2], 0.022f, tubeSegs, PartMat.CARBON, 0.86f)
    }

    private fun buildFrontWing(
        out: MutableList<Face>,
        lod: LodLevel,
        isShowroom: Boolean,
        isHero: Boolean,
        spanSegs: Int,
        chordSegs: Int
    ) {
        // 4 sculpted cascading elements spanning full 2.00 m width (x = ±1.00 m)
        val elements = if (isHero) 4 else 2
        for (el in 0 until elements) {
            val t = el.toFloat() / max(1, elements - 1)
            val halfW = lerp(1.00f, 0.96f, t * 0.4f)
            val zLead = lerp(2.86f, 2.50f, t)
            val zTrail = lerp(2.60f, 2.38f, t)
            val yBase = lerp(0.088f, 0.202f, t)
            val thick = lerp(0.022f, 0.014f, t)
            val mat = when (el) {
                0 -> PartMat.CARBON
                1 -> PartMat.PAINT
                2 -> PartMat.PAINT
                else -> PartMat.ACCENT
            }
            val ao = lerp(0.68f, 0.96f, t)
            // Gently swept wing planform (leading edge sweeps back toward outer tips)
            addSweptAirfoil(
                out, -halfW, halfW,
                zLeadCenter = zLead, zLeadTip = zLead - 0.14f,
                zTrailCenter = zTrail, zTrailTip = zTrail - 0.09f,
                yCenter = yBase, yTip = yBase + 0.036f,
                camber = 0.022f + el * 0.008f,
                thick = thick,
                spanSegs = spanSegs,
                chordSegs = chordSegs,
                mat = mat,
                ao = ao
            )
        }

        // Sleek swept modern F1 front wing endplates (exact outer boundary x = ±1.00 m, top edge capped cleanly)
        for (side in floatArrayOf(-1f, 1f)) {
            val ex = side * 0.992f
            addFin(out, ex, 0.255f, 2.82f, 0.345f, 2.28f, 0.075f, 2.24f, 0.075f, 2.80f, 0.015f, PartMat.PAINT, 0.90f)
            addFin(out, ex, 0.268f, 2.80f, 0.358f, 2.28f, 0.335f, 2.28f, 0.246f, 2.80f, 0.017f, PartMat.ACCENT, 0.95f)
            if (isHero) {
                // Outer diveplane flick tucked cleanly inside 2.00 m max width envelope
                addAirfoilStrip(
                    out,
                    x0 = minOf(ex - side * 0.022f, side * 1.00f),
                    x1 = maxOf(ex - side * 0.022f, side * 1.00f),
                    zRear = 2.38f, zFront = 2.70f,
                    yRear = 0.25f, yFront = 0.19f,
                    thick = 0.012f,
                    spanSegs = 1, chordSegs = if (isShowroom) 3 else 1,
                    mat = PartMat.ACCENT, ao = 0.95f
                )
            }
        }

        // Twin nose pylon mounts under nose cone (strong baked AO)
        if (isHero) {
            for (side in floatArrayOf(-1f, 1f)) {
                addFin(out, side * 0.075f, 0.10f, 2.66f, 0.10f, 2.42f, 0.20f, 2.42f, 0.18f, 2.66f, 0.018f, PartMat.CARBON, 0.50f)
            }
        }
    }

    private fun buildRearWing(
        out: MutableList<Face>,
        lod: LodLevel,
        isShowroom: Boolean,
        isHero: Boolean,
        spanSegs: Int,
        chordSegs: Int
    ) {
        val halfW = 0.50f // Exact 1.00 m rear wing width
        // Central swan-neck pylon supporting main plane
        addFin(out, 0f, 0.26f, -2.36f, 0.72f, -2.34f, 0.72f, -2.50f, 0.26f, -2.48f, 0.034f, PartMat.CARBON, 0.64f)

        // Lower twin-element beam wing (stacked lower + upper elements in showroom & hero)
        addSweptAirfoil(
            out, -0.44f, 0.44f,
            zLeadCenter = -2.28f, zLeadTip = -2.30f,
            zTrailCenter = -2.52f, zTrailTip = -2.54f,
            yCenter = 0.36f, yTip = 0.38f,
            camber = 0.026f, thick = 0.018f,
            spanSegs = if (isShowroom) 12 else 1,
            chordSegs = if (isShowroom) 3 else 1,
            mat = PartMat.CARBON, ao = 0.56f
        )
        if (isHero) {
            addSweptAirfoil(
                out, -0.45f, 0.45f,
                zLeadCenter = -2.38f, zLeadTip = -2.40f,
                zTrailCenter = -2.60f, zTrailTip = -2.61f,
                yCenter = 0.445f, yTip = 0.46f,
                camber = 0.024f, thick = 0.016f,
                spanSegs = if (isShowroom) 12 else 1,
                chordSegs = if (isShowroom) 3 else 1,
                mat = PartMat.CARBON, ao = 0.64f
            )
        }

        // Curved carbon main plane
        addSweptAirfoil(
            out, -halfW, halfW,
            zLeadCenter = -2.36f, zLeadTip = -2.38f,
            zTrailCenter = -2.62f, zTrailTip = -2.62f,
            yCenter = 0.72f, yTip = 0.73f,
            camber = 0.036f, thick = 0.026f,
            spanSegs = if (isShowroom) 16 else spanSegs.coerceAtMost(3),
            chordSegs = if (isShowroom) 6 else 1,
            mat = PartMat.CARBON, ao = 0.80f
        )

        // Animated DRS upper flap (dynGroup = 1 hinges around DRS_PIVOT_Y/Z)
        addSweptAirfoil(
            out, -halfW, halfW,
            zLeadCenter = -2.44f, zLeadTip = -2.46f,
            zTrailCenter = -2.72f, zTrailTip = -2.70f,
            yCenter = 0.835f, yTip = 0.84f,
            camber = 0.044f, thick = 0.026f,
            spanSegs = if (isShowroom) 16 else spanSegs.coerceAtMost(3),
            chordSegs = if (isShowroom) 5 else 1,
            mat = PartMat.DRS_FLAP, ao = 0.96f,
            dynGroup = 1
        )

        // Clean unified sculpted rear wing endplates (eliminates alternating z-fight strips) + DRS actuator pod
        if (isHero) {
            val drsPod = arrayOf(
                SuperRing(-2.34f, 0.78f, 0.032f, 0.044f, superPower = 2.2f, flatBot = 0.2f),
                SuperRing(-2.60f, 0.78f, 0.024f, 0.036f, superPower = 2.2f, flatBot = 0.2f)
            )
            addSuperLoft(out, drsPod, segs = if (isShowroom) 10 else 6, mat = PartMat.CARBON, aoBase = 0.62f, capStart = true, capEnd = true)
        }
        for (side in floatArrayOf(-1f, 1f)) {
            val ex = side * (halfW + 0.01f)
            // Single clean painted lower-to-mid sweeping endplate body (top edge first for clean cap)
            addFin(out, ex, 0.78f, -2.28f, 0.78f, -2.67f, 0.34f, -2.54f, 0.34f, -2.24f, 0.018f, PartMat.PAINT, 0.86f)
            // Clean upper tip cap + slim trailing accent edge
            addFin(out, ex, 0.90f, -2.31f, 0.90f, -2.71f, 0.78f, -2.67f, 0.78f, -2.28f, 0.019f, PartMat.ACCENT, 0.94f)
            if (isHero) {
                // Flush dark cooling louver panel on outer endplate face
                val lx = ex + side * 0.011f
                addQuad(
                    out,
                    lx, 0.56f, -2.52f,
                    lx, 0.56f, -2.63f,
                    lx, 0.68f, -2.66f,
                    lx, 0.68f, -2.54f,
                    side, 0f, 0f,
                    PartMat.MATTE_DARK, 0.42f
                )
            }
        }
    }

    private fun buildSuspensionAndBrakes(out: MutableList<Face>, isShowroom: Boolean, tubeSegs: Int) {
        for (side in floatArrayOf(-1f, 1f)) {
            // Front double wishbones, pushrod & steering arm connecting narrow nose to exposed 0.30 m front wheel
            val fHubX = side * (FRONT_TRACK_X - 0.14f)
            val fHubY = FRONT_WHEEL_R
            addTubeSegment(out, side * 0.19f, 0.22f, FRONT_AXLE_Z + 0.22f, fHubX, fHubY - 0.08f, FRONT_AXLE_Z, 0.018f, tubeSegs, PartMat.SUSPENSION, 0.66f)
            addTubeSegment(out, side * 0.19f, 0.22f, FRONT_AXLE_Z - 0.26f, fHubX, fHubY - 0.08f, FRONT_AXLE_Z, 0.018f, tubeSegs, PartMat.SUSPENSION, 0.66f)
            addTubeSegment(out, side * 0.21f, 0.39f, FRONT_AXLE_Z + 0.18f, fHubX, fHubY + 0.08f, FRONT_AXLE_Z, 0.016f, tubeSegs, PartMat.SUSPENSION, 0.74f)
            addTubeSegment(out, side * 0.21f, 0.39f, FRONT_AXLE_Z - 0.24f, fHubX, fHubY + 0.08f, FRONT_AXLE_Z, 0.016f, tubeSegs, PartMat.SUSPENSION, 0.74f)
            // Pushrod
            addTubeSegment(out, side * 0.21f, 0.42f, FRONT_AXLE_Z - 0.02f, fHubX - side * 0.04f, fHubY - 0.07f, FRONT_AXLE_Z, 0.013f, tubeSegs, PartMat.CARBON, 0.72f)

            // Rear double wishbones & driveshaft connecting narrow coke-bottle tail to exposed 0.40 m rear wheel
            val rHubX = side * (REAR_TRACK_X - 0.19f)
            val rHubY = REAR_WHEEL_R
            addTubeSegment(out, side * 0.12f, 0.19f, REAR_AXLE_Z + 0.26f, rHubX, rHubY - 0.09f, REAR_AXLE_Z, 0.020f, tubeSegs, PartMat.SUSPENSION, 0.56f)
            addTubeSegment(out, side * 0.12f, 0.19f, REAR_AXLE_Z - 0.22f, rHubX, rHubY - 0.09f, REAR_AXLE_Z, 0.020f, tubeSegs, PartMat.SUSPENSION, 0.56f)
            addTubeSegment(out, side * 0.13f, 0.34f, REAR_AXLE_Z + 0.22f, rHubX, rHubY + 0.09f, REAR_AXLE_Z, 0.018f, tubeSegs, PartMat.SUSPENSION, 0.66f)
            addTubeSegment(out, side * 0.13f, 0.34f, REAR_AXLE_Z - 0.20f, rHubX, rHubY + 0.09f, REAR_AXLE_Z, 0.018f, tubeSegs, PartMat.SUSPENSION, 0.66f)

            if (isShowroom) {
                // Detailed brake duct scoops, metallic brake discs & calipers inside wheel hubs
                addDiscCap(out, fHubX, fHubY, FRONT_AXLE_Z, 0.175f, 0.175f, side, 0f, 0f, 16, PartMat.BRAKE_DISC, 0.75f)
                addDiscCap(out, rHubX, rHubY, REAR_AXLE_Z, 0.175f, 0.175f, side, 0f, 0f, 16, PartMat.BRAKE_DISC, 0.72f)
                addTubeSegment(out, fHubX, fHubY - 0.08f, FRONT_AXLE_Z - 0.15f, fHubX, fHubY + 0.08f, FRONT_AXLE_Z - 0.15f, 0.042f, 8, PartMat.BRAKE_CALIPER, 0.88f)
                addTubeSegment(out, rHubX, rHubY - 0.08f, REAR_AXLE_Z - 0.15f, rHubX, rHubY + 0.08f, REAR_AXLE_Z - 0.15f, 0.042f, 8, PartMat.BRAKE_CALIPER, 0.88f)
            }
        }
    }

    private fun buildDetails(out: MutableList<Face>, lod: LodLevel, isShowroom: Boolean, isHero: Boolean, tubeSegs: Int) {
        if (isHero) {
            // Aerodynamic wing mirrors on slim carbon stays
            for (side in floatArrayOf(-1f, 1f)) {
                addTubeSegment(out, side * 0.32f, 0.54f, 0.36f, side * 0.56f, 0.59f, 0.36f, 0.013f, if (isShowroom) 8 else 4, PartMat.CARBON, 0.84f)
                val mir = arrayOf(
                    SuperRing(0.41f, 0.59f, 0.068f, 0.028f, superPower = 2.6f, flatBot = 0.2f, xOffset = side * 0.59f),
                    SuperRing(0.32f, 0.59f, 0.056f, 0.024f, superPower = 2.4f, flatBot = 0.2f, xOffset = side * 0.59f)
                )
                addSuperLoft(out, mir, segs = if (isShowroom) 12 else 6, mat = PartMat.PAINT, aoBase = 0.94f, capStart = true, capEnd = false)
                addDiscCap(out, side * 0.59f, 0.59f, 0.318f, 0.048f, 0.019f, 0f, 0f, -1f, if (isShowroom) 10 else 6, PartMat.RIM_ALLOY, 0.96f)
            }

            // Sculpted central cylindrical exhaust tailpipe
            addTubeSegment(out, 0f, 0.31f, -2.18f, 0f, 0.31f, -2.55f, 0.055f, if (isShowroom) 16 else 8, PartMat.EXHAUST, 0.60f)
            addDiscCap(out, 0f, 0.31f, -2.555f, 0.042f, 0.042f, 0f, 0f, -1f, if (isShowroom) 12 else 6, PartMat.MATTE_DARK, 0.26f)
        }

        // Central rear rain/brake LED bar on rear crash structure
        addFin(out, 0f, 0.19f, -2.58f, 0.19f, -2.63f, 0.31f, -2.63f, 0.31f, -2.58f, 0.062f, PartMat.RAIN_LIGHT, 1.0f)
    }

    // ============================================================================================
    // Smooth-normal parametric loft, airfoil, lathe & tube geometry helpers
    // ============================================================================================

    private fun subdivideRings(src: Array<SuperRing>, sub: Int): Array<SuperRing> {
        if (sub <= 1 || src.size < 2) return src
        val total = (src.size - 1) * sub + 1
        val out = Array(total) { src[0] }
        var k = 0
        for (i in 0 until src.size - 1) {
            val a = src[i]; val b = src[i + 1]
            for (s in 0 until sub) {
                val t = s.toFloat() / sub
                // Smoothstep easing gives fluid F1 bodywork curvature rather than linear creases
                val st = t * t * (3f - 2f * t)
                out[k++] = SuperRing(
                    z = lerp(a.z, b.z, t),
                    cy = lerp(a.cy, b.cy, st),
                    rx = lerp(a.rx, b.rx, st),
                    ry = lerp(a.ry, b.ry, st),
                    superPower = lerp(a.superPower, b.superPower, st),
                    flatBot = lerp(a.flatBot, b.flatBot, st),
                    xOffset = lerp(a.xOffset, b.xOffset, st),
                    matOverride = if (s < sub / 2) a.matOverride else b.matOverride,
                    aoOverride = if (a.aoOverride >= 0f) a.aoOverride else b.aoOverride
                )
            }
        }
        out[k] = src.last()
        return out
    }

    private fun addSuperLoft(
        out: MutableList<Face>,
        rings: Array<SuperRing>,
        segs: Int,
        mat: PartMat,
        aoBase: Float,
        capStart: Boolean,
        capEnd: Boolean
    ) {
        if (rings.size < 2) return
        val cosArr = FloatArray(segs + 1)
        val sinArr = FloatArray(segs + 1)
        for (s in 0..segs) {
            val a = (s * 2.0 * PI / segs).toFloat()
            cosArr[s] = cos(a)
            sinArr[s] = sin(a)
        }

        fun evalPt(r: SuperRing, s: Int): FloatArray {
            val c = cosArr[s]; val sn = sinArr[s]
            val exp = 2f / r.superPower.coerceIn(1.5f, 4.5f)
            val px = (if (c >= 0f) 1f else -1f) * abs(c).pow(exp) * r.rx + r.xOffset
            var pyLocal = (if (sn >= 0f) 1f else -1f) * abs(sn).pow(exp) * r.ry
            if (sn < 0f) pyLocal *= (1f - r.flatBot * 0.45f)
            return floatArrayOf(px, r.cy + pyLocal, r.z)
        }

        for (i in 0 until rings.size - 1) {
            val r0 = rings[i]; val r1 = rings[i + 1]
            val dz = r0.z - r1.z
            val dr = ((r0.rx + r0.ry) - (r1.rx + r1.ry)) * 0.5f
            val slopeZ = if (abs(dz) > 1e-4f) (-dr / dz).coerceIn(-0.9f, 0.9f) else 0f
            val segMat = r0.matOverride ?: mat
            val baseAo = if (r0.aoOverride >= 0f) r0.aoOverride else aoBase

            for (s in 0 until segs) {
                val p00 = evalPt(r0, s)
                val p10 = evalPt(r0, s + 1)
                val p11 = evalPt(r1, s + 1)
                val p01 = evalPt(r1, s)
                // Smooth analytical outward normal accounting for cross-section aspect ratio & flat underside
                val angMid = ((s + 0.5f) * 2.0 * PI / segs).toFloat()
                val cMid = cos(angMid)
                val sMid = sin(angMid)
                val rxMid = max(0.02f, (r0.rx + r1.rx) * 0.5f)
                val ryBase = max(0.02f, (r0.ry + r1.ry) * 0.5f)
                val flatMid = (r0.flatBot + r1.flatBot) * 0.5f
                val ryMid = if (sMid < 0f) max(0.015f, ryBase * (1f - flatMid * 0.45f)) else ryBase
                val nxRaw = cMid / rxMid
                val nyRaw = sMid / ryMid
                val xyLen = max(1e-4f, sqrt(nxRaw * nxRaw + nyRaw * nyRaw))
                val nxXY = nxRaw / xyLen
                val nyXY = nyRaw / xyLen
                val nzRaw = slopeZ
                val nLen = max(1e-4f, sqrt(nxXY * nxXY + nyXY * nyXY + nzRaw * nzRaw))
                val nx = nxXY / nLen; val ny = nyXY / nLen; val nz = nzRaw / nLen
                // Baked vertical AO: undersides & undercuts receive realistic ambient darkening
                val ao = (baseAo * (0.68f + (ny + 1f) * 0.17f)).coerceIn(0.26f, 1.0f)
                out.add(
                    Face(
                        p00[0], p00[1], p00[2],
                        p10[0], p10[1], p10[2],
                        p11[0], p11[1], p11[2],
                        p01[0], p01[1], p01[2],
                        nx, ny, nz,
                        segMat, ao
                    )
                )
            }
        }

        if (capStart) {
            val r = rings.first()
            val dir = if (r.z >= rings.last().z) 1f else -1f
            addDiscCap(out, r.xOffset, r.cy, r.z, r.rx, r.ry, 0f, 0f, dir, segs, r.matOverride ?: mat, (aoBase * 0.94f).coerceIn(0.26f, 1.0f))
        }
        if (capEnd) {
            val r = rings.last()
            val dir = if (r.z >= rings.first().z) 1f else -1f
            addDiscCap(out, r.xOffset, r.cy, r.z, r.rx, r.ry, 0f, 0f, dir, segs, r.matOverride ?: mat, (aoBase * 0.80f).coerceIn(0.26f, 1.0f))
        }
    }

    private fun addLathedHelmet(
        out: MutableList<Face>,
        cx: Float, cy: Float, cz: Float,
        rx: Float, ry: Float, rz: Float,
        latSegs: Int, lonSegs: Int,
        isShowroom: Boolean
    ) {
        for (i in 0 until latSegs) {
            val p0 = -0.35f * PI.toFloat() + (i.toFloat() / latSegs) * (0.85f * PI.toFloat())
            val p1 = -0.35f * PI.toFloat() + ((i + 1).toFloat() / latSegs) * (0.85f * PI.toFloat())
            val cp0 = cos(p0); val sp0 = sin(p0)
            val cp1 = cos(p1); val sp1 = sin(p1)
            val pMid = (p0 + p1) * 0.5f
            for (j in 0 until lonSegs) {
                val t0 = (j.toFloat() / lonSegs) * 2f * PI.toFloat()
                val t1 = ((j + 1).toFloat() / lonSegs) * 2f * PI.toFloat()
                val tMid = (t0 + t1) * 0.5f
                val x00 = cx + rx * cp0 * sin(t0); val y00 = cy + ry * sp0; val z00 = cz + rz * cp0 * cos(t0)
                val x10 = cx + rx * cp0 * sin(t1); val y10 = cy + ry * sp0; val z10 = cz + rz * cp0 * cos(t1)
                val x11 = cx + rx * cp1 * sin(t1); val y11 = cy + ry * sp1; val z11 = cz + rz * cp1 * cos(t1)
                val x01 = cx + rx * cp1 * sin(t0); val y01 = cy + ry * sp1; val z01 = cz + rz * cp1 * cos(t0)

                val nx = cos(pMid) * sin(tMid)
                val ny = sin(pMid)
                val nz = cos(pMid) * cos(tMid)
                val isVisor = nz > 0.36f && ny in 0.02f..0.38f
                val isCrest = isShowroom && abs(nx) < 0.16f && ny > 0.72f
                val mat = when {
                    isVisor -> PartMat.VISOR
                    isCrest -> PartMat.ACCENT
                    else -> PartMat.HELMET
                }
                val ao = if (isVisor) 0.90f else (0.86f + ny * 0.14f).coerceIn(0.76f, 1.0f)
                out.add(Face(x00, y00, z00, x10, y10, z10, x11, y11, z11, x01, y01, z01, nx, ny, nz, mat, ao))
            }
        }
    }

    private fun addSweptAirfoil(
        out: MutableList<Face>,
        xLeft: Float, xRight: Float,
        zLeadCenter: Float, zLeadTip: Float,
        zTrailCenter: Float, zTrailTip: Float,
        yCenter: Float, yTip: Float,
        camber: Float, thick: Float,
        spanSegs: Int, chordSegs: Int,
        mat: PartMat, ao: Float,
        dynGroup: Int = 0
    ) {
        for (ispan in 0 until spanSegs) {
            val u0 = ispan.toFloat() / spanSegs
            val u1 = (ispan + 1).toFloat() / spanSegs
            val x0 = lerp(xLeft, xRight, u0)
            val x1 = lerp(xLeft, xRight, u1)
            val tip0 = abs(-1f + 2f * u0)
            val tip1 = abs(-1f + 2f * u1)
            val zl0 = lerp(zLeadCenter, zLeadTip, tip0)
            val zl1 = lerp(zLeadCenter, zLeadTip, tip1)
            val zt0 = lerp(zTrailCenter, zTrailTip, tip0)
            val zt1 = lerp(zTrailCenter, zTrailTip, tip1)
            val yb0 = lerp(yCenter, yTip, tip0)
            val yb1 = lerp(yCenter, yTip, tip1)

            for (ic in 0 until chordSegs) {
                val c0 = ic.toFloat() / chordSegs
                val c1 = (ic + 1).toFloat() / chordSegs
                val camb0 = sin(c0 * PI.toFloat()) * camber
                val camb1 = sin(c1 * PI.toFloat()) * camber
                val t0 = sin(c0 * PI.toFloat()).coerceAtLeast(0.15f) * thick
                val t1 = sin(c1 * PI.toFloat()).coerceAtLeast(0.15f) * thick

                val z00 = lerp(zt0, zl0, c0); val z01 = lerp(zt0, zl0, c1)
                val z10 = lerp(zt1, zl1, c0); val z11 = lerp(zt1, zl1, c1)
                val yt00 = yb0 + camb0 + t0 * 0.5f; val yt01 = yb0 + camb1 + t1 * 0.5f
                val yt10 = yb1 + camb0 + t0 * 0.5f; val yt11 = yb1 + camb1 + t1 * 0.5f
                val yb00 = yb0 + camb0 - t0 * 0.5f; val yb01 = yb0 + camb1 - t1 * 0.5f
                val yb10 = yb1 + camb0 - t0 * 0.5f; val yb11 = yb1 + camb1 - t1 * 0.5f

                // Curved upper & lower airfoil surfaces with smooth chord normals
                val nzUp = (c0 - 0.5f) * 0.65f
                val upLen = sqrt(1f + nzUp * nzUp)
                out.add(Face(x0, yt00, z00, x1, yt10, z10, x1, yt11, z11, x0, yt01, z01, 0f, 1f / upLen, nzUp / upLen, mat, ao, dynGroup))
                out.add(Face(x0, yb01, z01, x1, yb11, z11, x1, yb10, z10, x0, yb00, z00, 0f, -1f / upLen, -nzUp / upLen, mat, (ao * 0.62f).coerceAtLeast(0.32f), dynGroup))

                if (ic == chordSegs - 1) {
                    // Rounded leading edge cap
                    addQuad(out, x0, yb01, z01, x1, yb11, z11, x1, yt11, z11, x0, yt01, z01, 0f, 0.25f, 0.96f, mat, ao * 0.96f, dynGroup)
                }
                if (ic == 0) {
                    // Trailing edge cap
                    addQuad(out, x1, yb10, z10, x0, yb00, z00, x0, yt00, z00, x1, yt10, z10, 0f, 0.1f, -0.99f, mat, ao * 0.85f, dynGroup)
                }
            }
        }
    }

    private fun addAirfoilStrip(
        out: MutableList<Face>,
        x0: Float, x1: Float,
        zRear: Float, zFront: Float,
        yRear: Float, yFront: Float,
        thick: Float,
        spanSegs: Int, chordSegs: Int,
        mat: PartMat, ao: Float
    ) {
        addSweptAirfoil(out, x0, x1, zFront, zFront, zRear, zRear, (yRear + yFront) * 0.5f, (yRear + yFront) * 0.5f, camber = 0.01f, thick = thick, spanSegs = spanSegs, chordSegs = chordSegs, mat = mat, ao = ao)
    }

    private fun addTubeSegment(
        out: MutableList<Face>,
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
        r: Float, segs: Int,
        mat: PartMat, ao: Float
    ) {
        val dx = bx - ax; val dy = by - ay; val dz = bz - az
        val len = sqrt(dx * dx + dy * dy + dz * dz)
        if (len < 1e-4f) return
        val tx = dx / len; val ty = dy / len; val tz = dz / len
        // Build orthonormal frame perpendicular to tube axis
        val refX = if (abs(ty) < 0.9f) 0f else 1f
        val refY = if (abs(ty) < 0.9f) 1f else 0f
        var ux = ty * 0f - tz * refY
        var uy = tz * refX - tx * 0f
        var uz = tx * refY - ty * refX
        val uLen = max(1e-4f, sqrt(ux * ux + uy * uy + uz * uz))
        ux /= uLen; uy /= uLen; uz /= uLen
        val vx = ty * uz - tz * uy
        val vy = tz * ux - tx * uz
        val vz = tx * uy - ty * ux

        for (s in 0 until segs) {
            val a0 = (s * 2.0 * PI / segs).toFloat()
            val a1 = ((s + 1) * 2.0 * PI / segs).toFloat()
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            val nx0 = ux * c0 + vx * s0; val ny0 = uy * c0 + vy * s0; val nz0 = uz * c0 + vz * s0
            val nx1 = ux * c1 + vx * s1; val ny1 = uy * c1 + vy * s1; val nz1 = uz * c1 + vz * s1
            val aMid = (a0 + a1) * 0.5f
            val nmX = ux * cos(aMid) + vx * sin(aMid)
            val nmY = uy * cos(aMid) + vy * sin(aMid)
            val nmZ = uz * cos(aMid) + vz * sin(aMid)
            out.add(
                Face(
                    ax + nx0 * r, ay + ny0 * r, az + nz0 * r,
                    bx + nx0 * r, by + ny0 * r, bz + nz0 * r,
                    bx + nx1 * r, by + ny1 * r, bz + nz1 * r,
                    ax + nx1 * r, ay + ny1 * r, az + nz1 * r,
                    nmX, nmY, nmZ,
                    mat, (ao * (0.76f + (nmY + 1f) * 0.14f)).coerceIn(0.32f, 1.0f)
                )
            )
        }
    }

    private fun addDiscCap(
        out: MutableList<Face>,
        cx: Float, cy: Float, cz: Float,
        rx: Float, ry: Float,
        nx: Float, ny: Float, nz: Float,
        segs: Int, mat: PartMat, ao: Float
    ) {
        val isX = abs(nx) > 0.7f
        for (s in 0 until segs) {
            val a0 = (s * 2.0 * PI / segs).toFloat()
            val a1 = ((s + 1) * 2.0 * PI / segs).toFloat()
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            if (isX) {
                out.add(
                    Face(
                        cx, cy, cz,
                        cx, cy + s0 * ry, cz + c0 * rx,
                        cx, cy + s1 * ry, cz + c1 * rx,
                        cx, cy, cz,
                        nx, ny, nz, mat, ao
                    )
                )
            } else {
                out.add(
                    Face(
                        cx, cy, cz,
                        cx + c0 * rx, cy + s0 * ry, cz,
                        cx + c1 * rx, cy + s1 * ry, cz,
                        cx, cy, cz,
                        nx, ny, nz, mat, ao
                    )
                )
            }
        }
    }

    private fun addQuad(
        out: MutableList<Face>,
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        x3: Float, y3: Float, z3: Float,
        nxHint: Float, nyHint: Float, nzHint: Float,
        mat: PartMat, ao: Float, dynGroup: Int = 0
    ) {
        val ux = x1 - x0; val uy = y1 - y0; val uz = z1 - z0
        val vx = x2 - x0; val vy = y2 - y0; val vz = z2 - z0
        var nx = uy * vz - uz * vy
        var ny = uz * vx - ux * vz
        var nz = ux * vy - uy * vx
        val len = sqrt(nx * nx + ny * ny + nz * nz)
        if (len > 1e-5f) {
            nx /= len; ny /= len; nz /= len
            if (nx * nxHint + ny * nyHint + nz * nzHint < 0f) {
                nx = -nx; ny = -ny; nz = -nz
            }
        } else {
            val hLen = max(1e-5f, sqrt(nxHint * nxHint + nyHint * nyHint + nzHint * nzHint))
            nx = nxHint / hLen; ny = nyHint / hLen; nz = nzHint / hLen
        }
        out.add(Face(x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3, nx, ny, nz, mat, ao.coerceIn(0.26f, 1.0f), dynGroup))
    }

    private fun addFin(
        out: MutableList<Face>,
        x: Float,
        y0: Float, z0: Float,
        y1: Float, z1: Float,
        y2: Float, z2: Float,
        y3: Float, z3: Float,
        thickness: Float, mat: PartMat, ao: Float
    ) {
        val h = thickness * 0.5f
        addQuad(out, x - h, y0, z0, x - h, y1, z1, x - h, y2, z2, x - h, y3, z3, -1f, 0f, 0f, mat, ao)
        addQuad(out, x + h, y3, z3, x + h, y2, z2, x + h, y1, z1, x + h, y0, z0, 1f, 0f, 0f, mat, ao)
        addQuad(out, x - h, y0, z0, x + h, y0, z0, x + h, y1, z1, x - h, y1, z1, 0f, 1f, 0f, mat, ao)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    /** Precomputed unit wheel ring arrays shared across all wheels. */
    const val WHEEL_SEGMENTS = 16
    val unitWheelCos: FloatArray = FloatArray(WHEEL_SEGMENTS) { i -> cos((i * 2.0 * PI / WHEEL_SEGMENTS).toFloat()) }
    val unitWheelSin: FloatArray = FloatArray(WHEEL_SEGMENTS) { i -> sin((i * 2.0 * PI / WHEEL_SEGMENTS).toFloat()) }
}
