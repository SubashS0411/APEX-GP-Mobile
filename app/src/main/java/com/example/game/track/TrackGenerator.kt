package com.example.game.track

import com.example.game.CircuitDefinition
import com.example.game.GameConfig
import com.example.game.SurfaceType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sqrt

data class TrackSample(
    val index: Int,
    val t: Float,
    val s: Float,
    val x: Float,
    val y: Float,
    val z: Float,
    val tx: Float,
    val tz: Float,
    val nx: Float,
    val nz: Float,
    val heading: Float,
    val curvature: Float
)

data class TrackInfo(
    val index: Int,
    val t: Float,
    val s: Float,
    val lateralOffset: Float,
    val heading: Float,
    val curvature: Float,
    val y: Float,
    val surface: SurfaceType
)

enum class SceneryKind {
    GANTRY,
    PIT_BUILDING,
    RACE_CONTROL,
    GARAGE_DOOR,
    BRIDGE,
    GRANDSTAND,
    GA_BANK,
    LED_SCREEN,
    FLOODLIGHT,
    BILLBOARD,
    TYRE_WALL,
    CATCH_FENCE,
    MARSHAL_POST,
    FLAG_POINT,
    TV_TOWER,
    DISTANCE_MARKER,
    CORNER_SIGN,
    DRS_SIGN,
    PARKING_LOT,
    HAY_BALE,
    BUSH,
    ROCK,
    TREE_PINE,
    TREE_OAK,
    TREE_CYPRESS
}

data class SceneryProp(
    val kind: SceneryKind,
    val sampleIndex: Int,
    val x: Float,
    val y: Float,
    val z: Float,
    val lateralOffset: Float,
    val scale: Float,
    val colorIndex: Int,
    val label: String = ""
)

/**
 * Generates any of the 6 closed-loop circuits from Catmull-Rom control points,
 * with precomputed lookup samples, curvature, surface classification, and rich
 * Stage 2 trackside, pit-complex, grandstand, and natural scenery props.
 */
class TrackGenerator(val definition: CircuitDefinition) {
    val samples: Array<TrackSample>
    val totalLength: Float
    val scenery: List<SceneryProp>
    /** O(1) lookup bucket indexed by sampleIndex so rendering never scans all scenery per segment. */
    val sceneryBySample: Array<Array<SceneryProp>>
    val boundsMinX: Float
    val boundsMaxX: Float
    val boundsMinZ: Float
    val boundsMaxZ: Float

    init {
        val ctrlX = definition.ctrlX
        val ctrlY = definition.ctrlY
        val ctrlZ = definition.ctrlZ
        val nCtrl = ctrlX.size
        val n = GameConfig.TRACK_SAMPLES

        val rawX = FloatArray(n)
        val rawY = FloatArray(n)
        val rawZ = FloatArray(n)

        for (i in 0 until n) {
            val u = (i.toFloat() / n.toFloat()) * nCtrl
            val seg = floor(u).toInt() % nCtrl
            val f = u - floor(u)
            val i0 = (seg - 1 + nCtrl) % nCtrl
            val i1 = seg
            val i2 = (seg + 1) % nCtrl
            val i3 = (seg + 2) % nCtrl
            rawX[i] = catmullRom(ctrlX[i0], ctrlX[i1], ctrlX[i2], ctrlX[i3], f)
            rawY[i] = catmullRom(ctrlY[i0], ctrlY[i1], ctrlY[i2], ctrlY[i3], f)
            rawZ[i] = catmullRom(ctrlZ[i0], ctrlZ[i1], ctrlZ[i2], ctrlZ[i3], f)
        }

        val sx = FloatArray(n)
        val sy = FloatArray(n)
        val sz = FloatArray(n)
        for (i in 0 until n) {
            val p = (i - 1 + n) % n
            val q = (i + 1) % n
            sx[i] = rawX[p] * 0.2f + rawX[i] * 0.6f + rawX[q] * 0.2f
            sy[i] = rawY[p] * 0.25f + rawY[i] * 0.5f + rawY[q] * 0.25f
            sz[i] = rawZ[p] * 0.2f + rawZ[i] * 0.6f + rawZ[q] * 0.2f
        }

        val arc = FloatArray(n)
        var length = 0f
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
        var minZ = Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        for (i in 0 until n) {
            if (i > 0) length += hypot((sx[i] - sx[i - 1]).toDouble(), (sz[i] - sz[i - 1]).toDouble()).toFloat()
            arc[i] = length
            if (sx[i] < minX) minX = sx[i]
            if (sx[i] > maxX) maxX = sx[i]
            if (sz[i] < minZ) minZ = sz[i]
            if (sz[i] > maxZ) maxZ = sz[i]
        }
        totalLength = length + hypot((sx[0] - sx[n - 1]).toDouble(), (sz[0] - sz[n - 1]).toDouble()).toFloat()
        boundsMinX = minX; boundsMaxX = maxX; boundsMinZ = minZ; boundsMaxZ = maxZ

        val tx = FloatArray(n); val tz = FloatArray(n); val headings = FloatArray(n)
        for (i in 0 until n) {
            val p = (i - 1 + n) % n
            val q = (i + 1) % n
            val dx = sx[q] - sx[p]
            val dz = sz[q] - sz[p]
            val len = maxOf(0.0001f, sqrt(dx * dx + dz * dz))
            tx[i] = dx / len
            tz[i] = dz / len
            headings[i] = atan2(tx[i], tz[i])
        }

        samples = Array(n) { i ->
            val p = (i - 4 + n) % n
            val q = (i + 4) % n
            val dh = wrapAngle(headings[q] - headings[p])
            var dsActual = arc[q] - arc[p]
            if (dsActual < 0f) dsActual += totalLength
            val dsSafe = maxOf(0.5f, dsActual)
            TrackSample(
                index = i,
                t = i.toFloat() / n.toFloat(),
                s = arc[i],
                x = sx[i],
                y = sy[i],
                z = sz[i],
                tx = tx[i],
                tz = tz[i],
                nx = tz[i],
                nz = -tx[i],
                heading = headings[i],
                curvature = dh / dsSafe
            )
        }
        scenery = buildScenery()
        sceneryBySample = bucketScenery(n, scenery)
    }

    private fun bucketScenery(sampleCount: Int, all: List<SceneryProp>): Array<Array<SceneryProp>> {
        val counts = IntArray(sampleCount)
        for (i in all.indices) {
            val si = all[i].sampleIndex
            if (si in 0 until sampleCount) counts[si]++
        }
        val buckets = Array(sampleCount) { i ->
            val c = counts[i]
            if (c == 0) EMPTY_PROPS else arrayOfNulls<SceneryProp>(c)
        }
        val cursors = IntArray(sampleCount)
        for (i in all.indices) {
            val p = all[i]
            val si = p.sampleIndex
            if (si in 0 until sampleCount) {
                @Suppress("UNCHECKED_CAST")
                (buckets[si] as Array<SceneryProp?>)[cursors[si]++] = p
            }
        }
        @Suppress("UNCHECKED_CAST")
        return buckets as Array<Array<SceneryProp>>
    }

    companion object {
        private val EMPTY_PROPS: Array<SceneryProp> = emptyArray()
    }

    private fun catmullRom(p0: Float, p1: Float, p2: Float, p3: Float, t: Float): Float {
        val t2 = t * t; val t3 = t2 * t
        return 0.5f * ((2f * p1) + (-p0 + p2) * t + (2f * p0 - 5f * p1 + 4f * p2 - p3) * t2 + (-p0 + 3f * p1 - 3f * p2 + p3) * t3)
    }

    private fun buildScenery(): List<SceneryProp> {
        val list = ArrayList<SceneryProp>(540)
        val n = samples.size
        fun at(idx: Int) = samples[((idx % n) + n) % n]
        fun addProp(kind: SceneryKind, idx: Int, lat: Float, scale: Float = 1f, colorIndex: Int = 0, label: String = "") {
            val sp = at(idx)
            list.add(SceneryProp(kind, sp.index, sp.x + sp.nx * lat, sp.y, sp.z + sp.nz * lat, lat, scale, colorIndex, label))
        }

        // Start/Finish Gantry & Overhead Pedestrian Bridge
        addProp(SceneryKind.GANTRY, 0, 0f)
        addProp(SceneryKind.BRIDGE, 78, 0f)
        addProp(SceneryKind.BRIDGE, n / 2 + 12, 0f)

        // Main Pit Building (glass facade), Race Control Tower & Garage Doors along pit straight
        val pitLat = GameConfig.BARRIER_HALF_WIDTH + 9.2f
        addProp(SceneryKind.RACE_CONTROL, 14, pitLat + 2f, 1.1f)
        for (gi in listOf(-42, -26, -10, 6, 22, 38, 54)) {
            addProp(SceneryKind.PIT_BUILDING, gi, pitLat, 1f, if (gi > 0) 0 else 1)
            addProp(SceneryKind.GARAGE_DOOR, gi, pitLat - 3.6f, 1f, abs(gi) % 4)
        }

        // Multi-tier Grandstands, General Admission Banks & Parking Lot
        val stands = intArrayOf(18, 42, n - 24, n - 52, 140, 320, 560, 760)
        for ((k, idx) in stands.withIndex()) {
            val side = if (k < 4) -1f else if (k % 2 == 0) -1f else 1f
            val lat = side * (GameConfig.BARRIER_HALF_WIDTH + 10.5f)
            addProp(SceneryKind.GRANDSTAND, idx, lat, 1f, k % 4)
            if (k == 1 || k == 5) {
                addProp(SceneryKind.PARKING_LOT, idx, side * (GameConfig.BARRIER_HALF_WIDTH + 24f), 1f, k % 3)
            }
        }
        for (gaIdx in intArrayOf(210, 415, 650, 845)) {
            val side = if ((gaIdx / 100) % 2 == 0) 1f else -1f
            addProp(SceneryKind.GA_BANK, gaIdx, side * (GameConfig.BARRIER_HALF_WIDTH + 11.5f), 1f, gaIdx % 3)
        }

        // Big LED timing screens near major stands & hairpins
        for ((k, idx) in intArrayOf(30, 152, 338, 578, 775).withIndex()) {
            val side = if (k % 2 == 0) 1f else -1f
            addProp(SceneryKind.LED_SCREEN, idx, side * (GameConfig.BARRIER_HALF_WIDTH + 5.8f), 1f, k % 4)
        }

        // Corner detection -> 100/50 braking markers, corner number signs, tyre walls, marshal posts & waving flags
        var cornerNum = 1
        var lastCornerIdx = -45
        for (i in 24 until n - 24) {
            val sp = samples[i]
            val absCurv = abs(sp.curvature)
            if (absCurv > 0.0095f && i - lastCornerIdx > 44) {
                val outerSide = if (sp.curvature > 0f) -1f else 1f
                val insideSide = -outerSide
                // Corner number board
                addProp(SceneryKind.CORNER_SIGN, i, insideSide * (GameConfig.ROAD_HALF_WIDTH + 4.0f), 1f, cornerNum % 4, "T$cornerNum")
                // 100m & 50m braking markers ahead of heavy corner entry
                addProp(SceneryKind.DISTANCE_MARKER, i - 26, outerSide * (GameConfig.ROAD_HALF_WIDTH + 3.4f), 1f, 0, "100")
                addProp(SceneryKind.DISTANCE_MARKER, i - 14, outerSide * (GameConfig.ROAD_HALF_WIDTH + 3.4f), 1f, 1, "50")
                // Marshal post, waving flag point & TV tower overlooking apex
                addProp(SceneryKind.MARSHAL_POST, i + 4, outerSide * (GameConfig.BARRIER_HALF_WIDTH + 2.8f), 1f, cornerNum % 3)
                addProp(SceneryKind.FLAG_POINT, i + 6, insideSide * (GameConfig.ROAD_HALF_WIDTH + 3.6f), 1f, cornerNum % 4)
                if (cornerNum % 2 == 0) {
                    addProp(SceneryKind.TV_TOWER, i - 4, outerSide * (GameConfig.BARRIER_HALF_WIDTH + 4.6f), 1f, 0)
                }
                // Tyre walls lining outside barrier of heavy braking zones
                for (tOff in -8..10 step 4) {
                    addProp(SceneryKind.TYRE_WALL, i + tOff, outerSide * (GameConfig.BARRIER_HALF_WIDTH - 0.65f), 1f, ((tOff + 8) / 4) and 1)
                }
                // Hay bales tucked outside rural/technical corners
                addProp(SceneryKind.HAY_BALE, i - 6, outerSide * (GameConfig.BARRIER_HALF_WIDTH + 2.4f), 1f, 0)
                cornerNum++
                lastCornerIdx = i
            }
        }

        // DRS zone signs along long straights
        addProp(SceneryKind.DRS_SIGN, 56, -(GameConfig.ROAD_HALF_WIDTH + 3.6f), 1f, 0, "DRS")
        addProp(SceneryKind.DRS_SIGN, n - 86, -(GameConfig.ROAD_HALF_WIDTH + 3.6f), 1f, 0, "DRS")

        // Catch fences along spectator stretches & pit straight
        var ci = 0
        while (ci < n) {
            if (ci < 65 || ci > n - 65 || (ci in 130..165) || (ci in 310..345) || (ci in 550..585)) {
                addProp(SceneryKind.CATCH_FENCE, ci, -(GameConfig.BARRIER_HALF_WIDTH + 0.2f), 1f, 0)
            }
            ci += 8
        }

        // Fictional sponsor billboards around corners & straights
        var bi = 28
        while (bi < n) {
            val side = if ((bi / 48) % 2 == 0) 1f else -1f
            addProp(SceneryKind.BILLBOARD, bi, side * (GameConfig.ROAD_HALF_WIDTH + 4.4f), 1f, (bi / 42) % 4)
            bi += 42
        }

        // Stadium-style floodlight towers
        var fi = 18
        while (fi < n) {
            val side = if ((fi / 56) % 2 == 0) -1f else 1f
            addProp(SceneryKind.FLOODLIGHT, fi, side * (GameConfig.BARRIER_HALF_WIDTH + 4.4f), 1f, 0)
            fi += 56
        }

        // Dense forests (3 tree variants: Pine, Oak, Cypress), bushes & rocks
        var seed = definition.round * 997 + 1337
        fun nextRand(): Float {
            seed = seed * 1103515245 + 12345
            return ((seed ushr 16) and 0x7FFF) / 32767f
        }

        var ti = 4
        while (ti < n) {
            val sp = samples[ti]
            val r1 = nextRand()
            val r2 = nextRand()
            val r3 = nextRand()
            val side = if (r1 > 0.5f) 1f else -1f
            val lat = side * (GameConfig.BARRIER_HALF_WIDTH + 7.2f + r2 * 26f)
            val inPitSide = (sp.t >= GameConfig.PIT_LANE_ENTRY_T || sp.t <= GameConfig.PIT_LANE_EXIT_T) && side > 0f
            if (!inPitSide) {
                val treeKind = when {
                    r3 < 0.36f -> SceneryKind.TREE_PINE
                    r3 < 0.72f -> SceneryKind.TREE_OAK
                    else -> SceneryKind.TREE_CYPRESS
                }
                addProp(treeKind, ti, lat, 0.76f + r2 * 0.62f, (r3 * 3).toInt().coerceIn(0, 2))
                if (r2 > 0.64f) {
                    addProp(SceneryKind.BUSH, ti, side * (GameConfig.BARRIER_HALF_WIDTH + 4.6f + r3 * 4.5f), 0.8f + r1 * 0.5f, (r1 * 2).toInt())
                }
                if (r1 < 0.16f) {
                    addProp(SceneryKind.ROCK, ti, side * (GameConfig.BARRIER_HALF_WIDTH + 5.5f + r3 * 8f), 0.85f + r2 * 0.55f, 0)
                }
            }
            ti += 8
        }
        return list
    }

    fun sampleAtS(s: Float): TrackSample {
        val wrapped = ((s % totalLength) + totalLength) % totalLength
        var lo = 0
        var hi = samples.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (samples[mid].s <= wrapped) lo = mid else hi = mid - 1
        }
        return samples[lo]
    }

    fun getTrackInfo(x: Float, z: Float, hintIndex: Int = -1): TrackInfo {
        val n = samples.size
        var bestIdx = 0
        var bestDistSq = Float.MAX_VALUE

        if (hintIndex in 0 until n) {
            for (offset in -28..28) {
                val idx = (hintIndex + offset + n) % n
                val sp = samples[idx]
                val dx = x - sp.x; val dz = z - sp.z
                val dSq = dx * dx + dz * dz
                if (dSq < bestDistSq) { bestDistSq = dSq; bestIdx = idx }
            }
            if (bestDistSq > 48f * 48f) return getTrackInfo(x, z, -1)
        } else {
            for (idx in 0 until n step 2) {
                val sp = samples[idx]
                val dx = x - sp.x; val dz = z - sp.z
                val dSq = dx * dx + dz * dz
                if (dSq < bestDistSq) { bestDistSq = dSq; bestIdx = idx }
            }
            val c = bestIdx
            for (offset in -4..4) {
                val idx = (c + offset + n) % n
                val sp = samples[idx]
                val dx = x - sp.x; val dz = z - sp.z
                val dSq = dx * dx + dz * dz
                if (dSq < bestDistSq) { bestDistSq = dSq; bestIdx = idx }
            }
        }

        val sp = samples[bestIdx]
        val lat = (x - sp.x) * sp.nx + (z - sp.z) * sp.nz
        return TrackInfo(
            index = bestIdx,
            t = sp.t,
            s = sp.s,
            lateralOffset = lat,
            heading = sp.heading,
            curvature = sp.curvature,
            y = sp.y,
            surface = classifySurface(lat, sp.curvature, sp.t)
        )
    }

    fun classifySurface(lateralOffset: Float, curvature: Float, t: Float = 0.5f): SurfaceType {
        if ((t >= GameConfig.PIT_LANE_ENTRY_T || t <= GameConfig.PIT_LANE_EXIT_T) &&
            lateralOffset in GameConfig.PIT_LANE_MIN_LAT..GameConfig.PIT_LANE_MAX_LAT
        ) {
            return SurfaceType.PIT_LANE
        }
        val a = abs(lateralOffset)
        if (a <= GameConfig.ROAD_HALF_WIDTH) return SurfaceType.ASPHALT
        if (a <= GameConfig.ROAD_HALF_WIDTH + GameConfig.KERB_WIDTH) return SurfaceType.KERB
        if (a <= GameConfig.ROAD_HALF_WIDTH + GameConfig.KERB_WIDTH + GameConfig.RUNOFF_WIDTH) return SurfaceType.RUNOFF
        val outerTrap = (curvature > 0.0085f && lateralOffset < 0f) || (curvature < -0.0085f && lateralOffset > 0f)
        if (outerTrap) {
            return if (a > GameConfig.ROAD_HALF_WIDTH + GameConfig.KERB_WIDTH + GameConfig.RUNOFF_WIDTH + 1.8f) {
                SurfaceType.SAND
            } else {
                SurfaceType.GRAVEL
            }
        }
        return SurfaceType.GRASS
    }

    fun wrapAngle(angle: Float): Float {
        var a = angle
        while (a > PI) a -= (2.0 * PI).toFloat()
        while (a < -PI) a += (2.0 * PI).toFloat()
        return a
    }
}
