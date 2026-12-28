package com.example.ui.render

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin procedural 3D open-wheel F1 car geometry builder (zero external assets, zero Android deps).
 * Local car space: +X = right, +Y = up (0 = asphalt contact plane), +Z = forward (nose).
 *
 * Includes 3 shared-silhouette LOD tiers:
 * - LOD0 (Hero / Player / Showroom / Photo Mode): full sculpted nose, monocoque, sidepods + inlets,
 *   engine cover + shark fin, airbox + T-cam, halo + struts, multi-element front wing + endplates,
 *   rear wing + DRS flap + beam wing + louvered endplates, underfloor + diffuser strakes,
 *   4-corner wishbone suspension arms, mirrors, exhaust tailpipe, brake discs + calipers, driver helmet.
 * - LOD1 (Mid AI): core sculpted aero silhouette (chassis, sidepods, wings, halo, wheels).
 * - LOD2 (Far AI): ultra-lean silhouette preserving exact wing/tyre proportions.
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

    enum class LodLevel { LOD0_HERO, LOD1_MID, LOD2_FAR }

    /**
     * One convex quad (or triangle when p3 == p2) face with precomputed outward normal,
     * material slot, baked AO darkening (0.35..1.0), and optional dynamic group id:
     * 0 = sprung chassis (pitches & rolls), 1 = DRS flap (rotates open), 2 = front wheel assembly.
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
        /** Approximate logical triangle count (quads count as 2 triangles). */
        val triangleCount: Int = faces.size * 2
    }

    // Shared immutable meshes reused across every car in the race & showroom
    val lod0Hero: CarMesh by lazy { buildMesh(LodLevel.LOD0_HERO) }
    val lod1Mid: CarMesh by lazy { buildMesh(LodLevel.LOD1_MID) }
    val lod2Far: CarMesh by lazy { buildMesh(LodLevel.LOD2_FAR) }

    fun meshFor(lod: LodLevel): CarMesh = when (lod) {
        LodLevel.LOD0_HERO -> lod0Hero
        LodLevel.LOD1_MID -> lod1Mid
        LodLevel.LOD2_FAR -> lod2Far
    }

    /** Wheel hub coordinates in local car space (front Z+, rear Z-). */
    const val FRONT_AXLE_Z = 1.66f
    const val REAR_AXLE_Z = -1.68f
    const val FRONT_TRACK_X = 0.88f
    const val REAR_TRACK_X = 0.86f
    const val FRONT_WHEEL_R = 0.34f
    const val REAR_WHEEL_R = 0.36f
    const val FRONT_WHEEL_W = 0.36f
    const val REAR_WHEEL_W = 0.44f

    /** DRS flap hinge pivot in car local space. */
    const val DRS_PIVOT_Y = 0.88f
    const val DRS_PIVOT_Z = -2.26f

    private fun buildMesh(lod: LodLevel): CarMesh {
        val out = ArrayList<Face>(if (lod == LodLevel.LOD0_HERO) 360 else 96)

        if (lod == LodLevel.LOD2_FAR) {
            addBox(out, 0f, 0.36f, -0.05f, 0.72f, 0.34f, 4.30f, PartMat.PAINT, 0.85f)
            addBox(out, 0f, 0.14f, 2.38f, 1.98f, 0.08f, 0.50f, PartMat.CARBON, 0.65f)
            addBox(out, 0f, 0.84f, -2.25f, 1.04f, 0.18f, 0.36f, PartMat.ACCENT, 0.82f)
            addBox(out, 0f, 0.72f, -0.80f, 0.10f, 0.30f, 1.45f, PartMat.ACCENT, 0.88f)
            return CarMesh(lod, out.toTypedArray())
        }

        // ---- 1. Underfloor, plank & rear diffuser (strong baked AO under floor) ----
        addBox(out, 0f, 0.09f, -0.18f, 1.54f, 0.045f, 3.45f, PartMat.CARBON, 0.48f)
        if (lod == LodLevel.LOD0_HERO) {
            // Tapered floor edges & diffuser kick-up
            addTrapBox(
                out,
                z0 = 1.54f, z1 = 0.40f,
                w0Bot = 0.96f, w0Top = 0.92f, y0Bot = 0.07f, y0Top = 0.115f,
                w1Bot = 1.54f, w1Top = 1.52f, y1Bot = 0.07f, y1Top = 0.115f,
                mat = PartMat.CARBON, ao = 0.52f
            )
            // Rear diffuser tunnel + 4 vertical venturi strakes
            addTrapBox(
                out,
                z0 = -1.70f, z1 = -2.28f,
                w0Bot = 1.06f, w0Top = 1.06f, y0Bot = 0.07f, y0Top = 0.16f,
                w1Bot = 1.02f, w1Top = 1.02f, y1Bot = 0.17f, y1Top = 0.32f,
                mat = PartMat.MATTE_DARK, ao = 0.42f
            )
            for (sx in floatArrayOf(-0.36f, -0.12f, 0.12f, 0.36f)) {
                addBox(out, sx, 0.16f, -2.02f, 0.022f, 0.18f, 0.50f, PartMat.CARBON, 0.46f)
            }
            // Floor edge flicks ahead of rear tyres
            addBox(out, -0.78f, 0.10f, -1.16f, 0.03f, 0.09f, 0.44f, PartMat.ACCENT, 0.62f)
            addBox(out, 0.78f, 0.10f, -1.16f, 0.03f, 0.09f, 0.44f, PartMat.ACCENT, 0.62f)
        }

        // ---- 2. Sculpted lofted nose cone & monocoque tub ----
        val noseSlices = if (lod == LodLevel.LOD0_HERO) {
            arrayOf(
                floatArrayOf(2.58f, 0.14f, 0.24f, 0.22f, 0.16f), // tip
                floatArrayOf(2.18f, 0.17f, 0.34f, 0.34f, 0.24f),
                floatArrayOf(1.66f, 0.20f, 0.45f, 0.44f, 0.34f), // front axle bulkhead
                floatArrayOf(1.10f, 0.18f, 0.54f, 0.54f, 0.44f),
                floatArrayOf(0.55f, 0.13f, 0.58f, 0.62f, 0.50f)  // cockpit front
            )
        } else {
            arrayOf(
                floatArrayOf(2.54f, 0.15f, 0.26f, 0.24f, 0.18f),
                floatArrayOf(1.60f, 0.19f, 0.46f, 0.44f, 0.34f),
                floatArrayOf(0.55f, 0.13f, 0.58f, 0.62f, 0.50f)
            )
        }
        for (i in 0 until noseSlices.size - 1) {
            val a = noseSlices[i]; val b = noseSlices[i + 1]
            val mat = if (i == 0 && lod == LodLevel.LOD0_HERO) PartMat.ACCENT else PartMat.PAINT
            addTrapBox(out, a[0], b[0], a[3], a[4], a[1], a[2], b[3], b[4], b[1], b[2], mat, 0.90f)
        }
        // Nose sponsor / race number deck
        addQuadTop(out, -0.14f, 0.47f, 1.38f, 0.14f, 0.47f, 1.38f, 0.11f, 0.36f, 2.02f, -0.11f, 0.36f, 2.02f, PartMat.NUMBER_PANEL, 0.98f)
        // Nose accent stripe running back to cockpit
        addQuadTop(out, -0.055f, 0.59f, 0.56f, 0.055f, 0.59f, 0.56f, 0.045f, 0.46f, 1.62f, -0.045f, 0.46f, 1.62f, PartMat.ACCENT, 0.98f)

        // Cockpit surround & dark interior tub
        addBox(out, 0f, 0.38f, 0.04f, 0.62f, 0.36f, 1.04f, PartMat.PAINT, 0.88f)
        addBox(out, 0f, 0.51f, 0.04f, 0.40f, 0.16f, 0.78f, PartMat.MATTE_DARK, 0.42f)

        // ---- 3. Sidepods with undercut & dark recessed air inlets ----
        for (side in floatArrayOf(-1f, 1f)) {
            val sx = side * 0.52f
            val innerX = side * 0.28f
            val outerFront = side * 0.72f
            val outerMid = side * 0.74f
            val outerRear = side * 0.42f

            // Front sidepod shoulder
            addTrapBoxX(
                out, zFront = 0.66f, zBack = -0.35f,
                xInner0 = innerX, xOuter0 = outerFront, yBot0 = 0.16f, yTop0 = 0.54f,
                xInner1 = innerX, xOuter1 = outerMid, yBot1 = 0.15f, yTop1 = 0.49f,
                mat = PartMat.PAINT, ao = 0.84f
            )
            // Coke-bottle tapering rear sidepod
            addTrapBoxX(
                out, zFront = -0.35f, zBack = -1.62f,
                xInner0 = innerX, xOuter0 = outerMid, yBot0 = 0.15f, yTop0 = 0.49f,
                xInner1 = side * 0.14f, xOuter1 = outerRear, yBot1 = 0.16f, yTop1 = 0.36f,
                mat = PartMat.PAINT, ao = 0.78f
            )
            // Dark recessed sidepod air intake mouth
            addBox(out, sx, 0.36f, 0.675f, 0.38f, 0.22f, 0.06f, PartMat.MATTE_DARK, 0.35f)
            // Lower sidepod undercut lip + sponsor panel stripe
            if (lod == LodLevel.LOD0_HERO) {
                addBox(out, side * 0.53f, 0.23f, 0.66f, 0.42f, 0.035f, 0.14f, PartMat.CARBON, 0.56f)
                val panelX = side * 0.742f
                val p0x = panelX; val p1x = side * 0.64f
                addQuadSide(out, p0x, 0.27f, 0.48f, p1x, 0.25f, -0.82f, p1x, 0.41f, -0.82f, p0x, 0.45f, 0.48f, side, PartMat.SPONSOR_PANEL, 0.94f)
                // Racing accent slash on sidepod top
                addQuadTop(
                    out,
                    side * 0.32f, 0.55f, 0.52f,
                    side * 0.66f, 0.51f, 0.34f,
                    side * 0.56f, 0.45f, -0.68f,
                    side * 0.26f, 0.47f, -0.68f,
                    PartMat.ACCENT, 0.96f
                )
            }
        }

        // ---- 4. Engine cover, overhead airbox intake, T-cam & shark fin ----
        val ecSlices = arrayOf(
            floatArrayOf(-0.28f, 0.34f, 0.92f, 0.46f, 0.24f), // airbox bulkhead
            floatArrayOf(-0.88f, 0.32f, 0.78f, 0.40f, 0.16f),
            floatArrayOf(-1.60f, 0.26f, 0.56f, 0.28f, 0.09f),
            floatArrayOf(-2.06f, 0.24f, 0.38f, 0.16f, 0.07f)
        )
        for (i in 0 until ecSlices.size - 1) {
            val a = ecSlices[i]; val b = ecSlices[i + 1]
            addTrapBox(out, a[0], b[0], a[3], a[4], a[1], a[2], b[3], b[4], b[1], b[2], PartMat.PAINT, 0.90f)
        }
        // Overhead roll-hoop airbox intake opening + T-cam bar
        addBox(out, 0f, 0.85f, -0.25f, 0.24f, 0.20f, 0.18f, PartMat.CARBON, 0.78f)
        addBox(out, 0f, 0.85f, -0.155f, 0.15f, 0.13f, 0.04f, PartMat.MATTE_DARK, 0.32f)
        if (lod == LodLevel.LOD0_HERO) {
            addBox(out, 0f, 0.985f, -0.24f, 0.34f, 0.035f, 0.08f, PartMat.ACCENT, 0.96f)
        }
        // Shark fin spine along engine cover
        addFin(out, 0f, 0.93f, -0.45f, 0.81f, -1.78f, 0.54f, -1.78f, 0.72f, -0.45f, 0.028f, PartMat.ACCENT, 0.94f)

        // ---- 5. Driver helmet, visor & Halo safety arch + center pillar ----
        addBox(out, 0f, 0.65f, 0.06f, 0.25f, 0.22f, 0.27f, PartMat.HELMET, 0.98f)
        addBox(out, 0f, 0.67f, 0.19f, 0.22f, 0.075f, 0.06f, PartMat.VISOR, 0.85f)
        if (lod == LodLevel.LOD0_HERO) {
            // Top helmet accent crest
            addBox(out, 0f, 0.768f, 0.04f, 0.08f, 0.024f, 0.22f, PartMat.ACCENT, 1.0f)
        }
        // Halo center front pillar + left/right side rails
        addStrut(out, 0f, 0.57f, 0.54f, 0f, 0.75f, 0.36f, 0.028f, PartMat.CARBON, 0.86f)
        addStrut(out, 0f, 0.75f, 0.36f, -0.24f, 0.73f, 0.10f, 0.028f, PartMat.CARBON, 0.88f)
        addStrut(out, 0f, 0.75f, 0.36f, 0.24f, 0.73f, 0.10f, 0.028f, PartMat.CARBON, 0.88f)
        addStrut(out, -0.24f, 0.73f, 0.10f, -0.22f, 0.68f, -0.22f, 0.028f, PartMat.CARBON, 0.84f)
        addStrut(out, 0.24f, 0.73f, 0.10f, 0.22f, 0.68f, -0.22f, 0.028f, PartMat.CARBON, 0.84f)

        // ---- 6. Multi-element front wing + sculpted endplates ----
        // Main carbon plane
        addBox(out, 0f, 0.105f, 2.38f, 1.98f, 0.032f, 0.42f, PartMat.CARBON, 0.68f)
        // Upper stepped aero flaps
        addBox(out, 0f, 0.155f, 2.26f, 1.92f, 0.026f, 0.24f, PartMat.PAINT, 0.88f)
        if (lod == LodLevel.LOD0_HERO) {
            addBox(out, 0f, 0.205f, 2.18f, 1.86f, 0.024f, 0.16f, PartMat.ACCENT, 0.94f)
            // Nose pylon mounts (strong AO under nose)
            addBox(out, -0.10f, 0.16f, 2.24f, 0.032f, 0.11f, 0.22f, PartMat.CARBON, 0.56f)
            addBox(out, 0.10f, 0.16f, 2.24f, 0.032f, 0.11f, 0.22f, PartMat.CARBON, 0.56f)
            // Sculpted curved endplates + diveplanes
            for (side in floatArrayOf(-1f, 1f)) {
                val ex = side * 0.99f
                addBox(out, ex, 0.21f, 2.34f, 0.032f, 0.25f, 0.52f, PartMat.PAINT, 0.88f)
                addBox(out, ex + side * 0.015f, 0.28f, 2.40f, 0.02f, 0.06f, 0.34f, PartMat.ACCENT, 0.96f)
            }
        } else {
            addBox(out, -0.99f, 0.20f, 2.36f, 0.035f, 0.22f, 0.46f, PartMat.ACCENT, 0.86f)
            addBox(out, 0.99f, 0.20f, 2.36f, 0.035f, 0.22f, 0.46f, PartMat.ACCENT, 0.86f)
        }

        // ---- 7. Rear wing assembly: beam wing, main plane, animated DRS flap, endplates ----
        // Center swan-neck pylon
        addBox(out, 0f, 0.58f, -2.14f, 0.055f, 0.48f, 0.18f, PartMat.CARBON, 0.62f)
        // Lower beam wing
        addBox(out, 0f, 0.39f, -2.20f, 0.92f, 0.042f, 0.24f, PartMat.CARBON, 0.62f)
        // Carbon main plane
        addBox(out, 0f, 0.72f, -2.24f, 1.02f, 0.046f, 0.26f, PartMat.CARBON, 0.80f)
        // Dynamic animated DRS upper flap (dynGroup = 1)
        addBox(out, 0f, 0.86f, -2.30f, 1.02f, 0.048f, 0.22f, PartMat.DRS_FLAP, 0.96f, dynGroup = 1)
        // Rear wing endplates with accent sponsor bars & louver slits
        for (side in floatArrayOf(-1f, 1f)) {
            val ex = side * 0.52f
            addBox(out, ex, 0.66f, -2.22f, 0.034f, 0.60f, 0.46f, PartMat.PAINT, 0.86f)
            addBox(out, ex + side * 0.01f, 0.84f, -2.22f, 0.022f, 0.08f, 0.38f, PartMat.ACCENT, 0.96f)
            if (lod == LodLevel.LOD0_HERO) {
                addBox(out, ex + side * 0.008f, 0.58f, -2.24f, 0.02f, 0.10f, 0.28f, PartMat.MATTE_DARK, 0.48f)
            }
        }

        // ---- 8. Wing mirrors, exhaust tailpipe & rear rain/brake light ----
        if (lod == LodLevel.LOD0_HERO) {
            for (side in floatArrayOf(-1f, 1f)) {
                addStrut(out, side * 0.34f, 0.56f, 0.42f, side * 0.59f, 0.62f, 0.44f, 0.016f, PartMat.CARBON, 0.82f)
                addBox(out, side * 0.62f, 0.625f, 0.44f, 0.14f, 0.068f, 0.09f, PartMat.PAINT, 0.96f)
                addBox(out, side * 0.62f, 0.625f, 0.39f, 0.11f, 0.048f, 0.015f, PartMat.RIM_ALLOY, 0.98f)
            }
            // Central exhaust tailpipe
            addBox(out, 0f, 0.34f, -2.18f, 0.13f, 0.13f, 0.24f, PartMat.EXHAUST, 0.58f)
            addBox(out, 0f, 0.34f, -2.305f, 0.09f, 0.09f, 0.02f, PartMat.MATTE_DARK, 0.28f)
        }
        // Central rear rain/brake LED bar on crash structure
        addBox(out, 0f, 0.24f, -2.31f, 0.09f, 0.15f, 0.04f, PartMat.RAIN_LIGHT, 1.0f)

        // ---- 9. Double wishbone suspension & brake ducts (LOD0 hero only) ----
        if (lod == LodLevel.LOD0_HERO) {
            for (side in floatArrayOf(-1f, 1f)) {
                // Front wishbones & steering arm
                addStrut(out, side * 0.22f, 0.23f, FRONT_AXLE_Z + 0.18f, side * (FRONT_TRACK_X - 0.14f), 0.29f, FRONT_AXLE_Z, 0.020f, PartMat.SUSPENSION, 0.64f)
                addStrut(out, side * 0.22f, 0.23f, FRONT_AXLE_Z - 0.24f, side * (FRONT_TRACK_X - 0.14f), 0.29f, FRONT_AXLE_Z, 0.020f, PartMat.SUSPENSION, 0.64f)
                addStrut(out, side * 0.22f, 0.40f, FRONT_AXLE_Z + 0.14f, side * (FRONT_TRACK_X - 0.14f), 0.42f, FRONT_AXLE_Z, 0.018f, PartMat.SUSPENSION, 0.72f)
                addStrut(out, side * 0.22f, 0.40f, FRONT_AXLE_Z - 0.24f, side * (FRONT_TRACK_X - 0.14f), 0.42f, FRONT_AXLE_Z, 0.018f, PartMat.SUSPENSION, 0.72f)
                // Pushrod
                addStrut(out, side * 0.22f, 0.43f, FRONT_AXLE_Z, side * (FRONT_TRACK_X - 0.18f), 0.27f, FRONT_AXLE_Z, 0.016f, PartMat.CARBON, 0.74f)

                // Rear wishbones & driveshaft
                addStrut(out, side * 0.18f, 0.21f, REAR_AXLE_Z + 0.24f, side * (REAR_TRACK_X - 0.18f), 0.29f, REAR_AXLE_Z, 0.022f, PartMat.SUSPENSION, 0.56f)
                addStrut(out, side * 0.18f, 0.21f, REAR_AXLE_Z - 0.20f, side * (REAR_TRACK_X - 0.18f), 0.29f, REAR_AXLE_Z, 0.022f, PartMat.SUSPENSION, 0.56f)
                addStrut(out, side * 0.18f, 0.36f, REAR_AXLE_Z + 0.22f, side * (REAR_TRACK_X - 0.18f), 0.43f, REAR_AXLE_Z, 0.020f, PartMat.SUSPENSION, 0.66f)
                addStrut(out, side * 0.18f, 0.36f, REAR_AXLE_Z - 0.18f, side * (REAR_TRACK_X - 0.18f), 0.43f, REAR_AXLE_Z, 0.020f, PartMat.SUSPENSION, 0.66f)
            }
        }

        return CarMesh(lod, out.toTypedArray())
    }

    // ---- Low-level geometry helpers with automatic outward normal calculation ----

    private fun addQuad(
        out: MutableList<Face>,
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        x3: Float, y3: Float, z3: Float,
        nxHint: Float, nyHint: Float, nzHint: Float,
        mat: PartMat,
        ao: Float,
        dynGroup: Int = 0
    ) {
        // Compute geometric normal and orient it along hint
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

    private fun addQuadTop(
        out: MutableList<Face>,
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        x3: Float, y3: Float, z3: Float,
        mat: PartMat, ao: Float
    ) = addQuad(out, x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3, 0f, 1f, 0f, mat, ao)

    private fun addQuadSide(
        out: MutableList<Face>,
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        x3: Float, y3: Float, z3: Float,
        sideSign: Float, mat: PartMat, ao: Float
    ) = addQuad(out, x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3, sideSign, 0f, 0f, mat, ao)

    private fun addBox(
        out: MutableList<Face>,
        cx: Float, cy: Float, cz: Float,
        sx: Float, sy: Float, sz: Float,
        mat: PartMat, ao: Float, dynGroup: Int = 0
    ) {
        val hx = sx * 0.5f; val hy = sy * 0.5f; val hz = sz * 0.5f
        val x0 = cx - hx; val x1 = cx + hx
        val y0 = cy - hy; val y1 = cy + hy
        val z0 = cz - hz; val z1 = cz + hz
        // Top (+Y)
        addQuad(out, x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1, 0f, 1f, 0f, mat, ao, dynGroup)
        // Bottom (-Y) with extra AO darkening
        addQuad(out, x0, y0, z1, x1, y0, z1, x1, y0, z0, x0, y0, z0, 0f, -1f, 0f, mat, (ao * 0.58f).coerceAtLeast(0.28f), dynGroup)
        // Front (+Z)
        addQuad(out, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0f, 0f, 1f, mat, ao * 0.94f, dynGroup)
        // Back (-Z)
        addQuad(out, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 0f, 0f, -1f, mat, ao * 0.88f, dynGroup)
        // Left (-X)
        addQuad(out, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1f, 0f, 0f, mat, ao * 0.90f, dynGroup)
        // Right (+X)
        addQuad(out, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1f, 0f, 0f, mat, ao * 0.90f, dynGroup)
    }

    private fun addTrapBox(
        out: MutableList<Face>,
        z0: Float, z1: Float,
        w0Bot: Float, w0Top: Float, y0Bot: Float, y0Top: Float,
        w1Bot: Float, w1Top: Float, y1Bot: Float, y1Top: Float,
        mat: PartMat, ao: Float
    ) {
        val hb0 = w0Bot * 0.5f; val ht0 = w0Top * 0.5f
        val hb1 = w1Bot * 0.5f; val ht1 = w1Top * 0.5f
        val fwdSign = if (z0 >= z1) 1f else -1f
        // Top
        addQuad(out, -ht0, y0Top, z0, ht0, y0Top, z0, ht1, y1Top, z1, -ht1, y1Top, z1, 0f, 1f, 0f, mat, ao)
        // Bottom
        addQuad(out, -hb1, y1Bot, z1, hb1, y1Bot, z1, hb0, y0Bot, z0, -hb0, y0Bot, z0, 0f, -1f, 0f, mat, (ao * 0.55f).coerceAtLeast(0.26f))
        // Left (-X)
        addQuad(out, -hb1, y1Bot, z1, -hb0, y0Bot, z0, -ht0, y0Top, z0, -ht1, y1Top, z1, -1f, 0.2f, 0f, mat, ao * 0.88f)
        // Right (+X)
        addQuad(out, hb0, y0Bot, z0, hb1, y1Bot, z1, ht1, y1Top, z1, ht0, y0Top, z0, 1f, 0.2f, 0f, mat, ao * 0.88f)
        // Cap 0
        addQuad(out, -hb0, y0Bot, z0, hb0, y0Bot, z0, ht0, y0Top, z0, -ht0, y0Top, z0, 0f, 0f, fwdSign, mat, ao * 0.92f)
        // Cap 1
        addQuad(out, hb1, y1Bot, z1, -hb1, y1Bot, z1, -ht1, y1Top, z1, ht1, y1Top, z1, 0f, 0f, -fwdSign, mat, ao * 0.86f)
    }

    private fun addTrapBoxX(
        out: MutableList<Face>,
        zFront: Float, zBack: Float,
        xInner0: Float, xOuter0: Float, yBot0: Float, yTop0: Float,
        xInner1: Float, xOuter1: Float, yBot1: Float, yTop1: Float,
        mat: PartMat, ao: Float
    ) {
        val outSign = if (xOuter0 >= xInner0) 1f else -1f
        val xL0 = minOf(xInner0, xOuter0); val xR0 = maxOf(xInner0, xOuter0)
        val xL1 = minOf(xInner1, xOuter1); val xR1 = maxOf(xInner1, xOuter1)
        // Top
        addQuad(out, xL0, yTop0, zFront, xR0, yTop0, zFront, xR1, yTop1, zBack, xL1, yTop1, zBack, 0f, 1f, 0f, mat, ao)
        // Bottom (strong undercut AO)
        addQuad(out, xL1, yBot1, zBack, xR1, yBot1, zBack, xR0, yBot0, zFront, xL0, yBot0, zFront, 0f, -1f, 0f, mat, (ao * 0.50f).coerceAtLeast(0.28f))
        // Outer sculpted face
        addQuad(out, xOuter0, yBot0, zFront, xOuter1, yBot1, zBack, xOuter1, yTop1, zBack, xOuter0, yTop0, zFront, outSign, 0.12f, 0f, mat, ao * 0.92f)
        // Front cap
        addQuad(out, xL0, yBot0, zFront, xR0, yBot0, zFront, xR0, yTop0, zFront, xL0, yTop0, zFront, 0f, 0f, 1f, mat, ao * 0.78f)
        // Back cap
        addQuad(out, xR1, yBot1, zBack, xL1, yBot1, zBack, xL1, yTop1, zBack, xR1, yTop1, zBack, 0f, 0f, -1f, mat, ao * 0.72f)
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

    private fun addStrut(
        out: MutableList<Face>,
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
        r: Float, mat: PartMat, ao: Float
    ) {
        // Sleek horizontal/vertical aero ribbon pair forming a solid visible suspension/halo tube
        addQuad(out, ax, ay - r, az, bx, by - r, bz, bx, by + r, bz, ax, ay + r, az, 0f, 0f, 1f, mat, ao)
        addQuad(out, ax, ay, az - r, bx, by, bz - r, bx, by, bz + r, ax, ay, az + r, 0f, 1f, 0f, mat, ao)
    }

    /** Generates a 3D cylindrical wheel ring offset array (unit radius = 1, axis = X) once for all wheels. */
    const val WHEEL_SEGMENTS = 14
    val unitWheelCos: FloatArray = FloatArray(WHEEL_SEGMENTS) { i -> cos((i * 2.0 * PI / WHEEL_SEGMENTS).toFloat()) }
    val unitWheelSin: FloatArray = FloatArray(WHEEL_SEGMENTS) { i -> sin((i * 2.0 * PI / WHEEL_SEGMENTS).toFloat()) }
}
