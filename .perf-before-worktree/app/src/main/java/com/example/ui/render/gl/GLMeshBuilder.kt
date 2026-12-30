package com.example.ui.render.gl

import android.opengl.GLES30
import com.example.game.GameConfig
import com.example.game.track.SceneryKind
import com.example.game.track.TrackGenerator
import com.example.ui.render.CarModel3D
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Interleaved GPU vertex buffer: pos(3) + normal(3) + uv(2) + ao(1) = 9 floats (36 bytes/vert).
 */
class GLMesh(val vao: Int, val vbo: Int, val vertexCount: Int) {
    fun draw(mode: Int = GLES30.GL_TRIANGLES) {
        if (vertexCount <= 0) return
        GLES30.glBindVertexArray(vao)
        GLES30.glDrawArrays(mode, 0, vertexCount)
    }

    fun release() {
        GLES30.glDeleteBuffers(1, intArrayOf(vbo), 0)
        GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
    }
}

class FloatVertBuilder(initFloats: Int = 9 * 1024) {
    var data = FloatArray(initFloats)
    var count = 0 // number of floats written

    private fun ensure(extra: Int) {
        if (count + extra > data.size) {
            var newCap = data.size * 2
            while (newCap < count + extra) newCap *= 2
            data = data.copyOf(newCap)
        }
    }

    fun vert(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, v: Float, ao: Float) {
        ensure(9)
        var k = count
        data[k++] = x; data[k++] = y; data[k++] = z
        data[k++] = nx; data[k++] = ny; data[k++] = nz
        data[k++] = u; data[k++] = v; data[k++] = ao
        count = k
    }

    fun quad(
        x0: Float, y0: Float, z0: Float, u0: Float, v0: Float,
        x1: Float, y1: Float, z1: Float, u1: Float, v1: Float,
        x2: Float, y2: Float, z2: Float, u2: Float, v2: Float,
        x3: Float, y3: Float, z3: Float, u3: Float, v3: Float,
        nx: Float, ny: Float, nz: Float, ao: Float
    ) {
        vert(x0, y0, z0, nx, ny, nz, u0, v0, ao)
        vert(x1, y1, z1, nx, ny, nz, u1, v1, ao)
        vert(x2, y2, z2, nx, ny, nz, u2, v2, ao)
        vert(x0, y0, z0, nx, ny, nz, u0, v0, ao)
        vert(x2, y2, z2, nx, ny, nz, u2, v2, ao)
        vert(x3, y3, z3, nx, ny, nz, u3, v3, ao)
    }

    fun box(cx: Float, cy: Float, cz: Float, hx: Float, hy: Float, hz: Float, ao: Float = 0.92f) {
        val x0 = cx - hx; val x1 = cx + hx
        val y0 = cy - hy; val y1 = cy + hy
        val z0 = cz - hz; val z1 = cz + hz
        val botAo = (ao * 0.65f).coerceAtLeast(0.32f)
        // Top
        quad(x0, y1, z0, 0f, 0f, x1, y1, z0, 1f, 0f, x1, y1, z1, 1f, 1f, x0, y1, z1, 0f, 1f, 0f, 1f, 0f, ao)
        // Front / Back
        quad(x0, y0, z1, 0f, 1f, x1, y0, z1, 1f, 1f, x1, y1, z1, 1f, 0f, x0, y1, z1, 0f, 0f, 0f, 0f, 1f, ao * 0.94f)
        quad(x1, y0, z0, 0f, 1f, x0, y0, z0, 1f, 1f, x0, y1, z0, 1f, 0f, x1, y1, z0, 0f, 0f, 0f, 0f, -1f, ao * 0.88f)
        // Left / Right
        quad(x0, y0, z0, 0f, 1f, x0, y0, z1, 1f, 1f, x0, y1, z1, 1f, 0f, x0, y1, z0, 0f, 0f, -1f, 0f, 0f, ao * 0.86f)
        quad(x1, y0, z1, 0f, 1f, x1, y0, z0, 1f, 1f, x1, y1, z0, 1f, 0f, x1, y1, z1, 0f, 0f, 1f, 0f, 0f, ao * 0.90f)
        // Bottom
        quad(x0, y0, z1, 0f, 0f, x1, y0, z1, 1f, 0f, x1, y0, z0, 1f, 1f, x0, y0, z0, 0f, 1f, 0f, -1f, 0f, botAo)
    }

    fun upload(): GLMesh {
        val floats = count
        val verts = floats / 9
        if (verts == 0) return GLMesh(0, 0, 0)
        val bb = ByteBuffer.allocateDirect(floats * 4).order(ByteOrder.nativeOrder())
        val fb: FloatBuffer = bb.asFloatBuffer()
        fb.put(data, 0, floats).position(0)

        val vaoArr = IntArray(1)
        val vboArr = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoArr, 0)
        GLES30.glGenBuffers(1, vboArr, 0)
        GLES30.glBindVertexArray(vaoArr[0])
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboArr[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, floats * 4, fb, GLES30.GL_STATIC_DRAW)

        val stride = 9 * 4
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, stride, 6 * 4)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, stride, 8 * 4)

        GLES30.glBindVertexArray(0)
        return GLMesh(vaoArr[0], vboArr[0], verts)
    }
}

/** Smooth-normal GPU car batch grouped by material + animated DRS flap group. */
class GLCarBatch {
    val staticParts = HashMap<CarModel3D.PartMat, GLMesh>()
    var drsFlapMesh: GLMesh? = null
    var wheelTreadFront: GLMesh? = null
    var wheelSidewallFront: GLMesh? = null
    var wheelRimFront: GLMesh? = null
    var wheelNutFront: GLMesh? = null
    var wheelTreadRear: GLMesh? = null
    var wheelSidewallRear: GLMesh? = null
    var wheelRimRear: GLMesh? = null
    var wheelNutRear: GLMesh? = null
    var brakeDiscMesh: GLMesh? = null
    var totalTris: Int = 0
    val geometryCount: Int get() = staticParts.size + 18

    fun buildFromShowroomModel() {
        val mesh = CarModel3D.lod0Showroom
        // Accumulate smooth averaged normals per quantized vertex key (eliminates flat polygon faceting!)
        val nxMap = HashMap<Long, Float>(8192)
        val nyMap = HashMap<Long, Float>(8192)
        val nzMap = HashMap<Long, Float>(8192)

        fun vKey(x: Float, y: Float, z: Float, matOrd: Int): Long {
            val ix = Math.round(x * 500f).toLong() and 0x7FFFFL
            val iy = Math.round(y * 500f).toLong() and 0x3FFFFL
            val iz = Math.round(z * 500f).toLong() and 0x7FFFFL
            return (matOrd.toLong() shl 56) or (ix shl 37) or (iy shl 19) or iz
        }

        for (f in mesh.faces) {
            val mo = f.mat.ordinal
            val ks = longArrayOf(
                vKey(f.x0, f.y0, f.z0, mo),
                vKey(f.x1, f.y1, f.z1, mo),
                vKey(f.x2, f.y2, f.z2, mo),
                vKey(f.x3, f.y3, f.z3, mo)
            )
            for (k in ks) {
                nxMap[k] = (nxMap[k] ?: 0f) + f.nx
                nyMap[k] = (nyMap[k] ?: 0f) + f.ny
                nzMap[k] = (nzMap[k] ?: 0f) + f.nz
            }
        }

        val builders = HashMap<CarModel3D.PartMat, FloatVertBuilder>()
        val drsBuilder = FloatVertBuilder(9 * 256)

        for (f in mesh.faces) {
            val b = if (f.dynGroup == 1) drsBuilder else builders.getOrPut(f.mat) { FloatVertBuilder(9 * 512) }
            val mo = f.mat.ordinal
            fun emitSmooth(x: Float, y: Float, z: Float, u: Float, v: Float) {
                val k = vKey(x, y, z, mo)
                var sx = nxMap[k] ?: f.nx
                var sy = nyMap[k] ?: f.ny
                var sz = nzMap[k] ?: f.nz
                val len = sqrt(sx * sx + sy * sy + sz * sz)
                if (len > 1e-4f) { sx /= len; sy /= len; sz /= len } else { sx = f.nx; sy = f.ny; sz = f.nz }
                b.vert(x, y, z, sx, sy, sz, u, v, f.ao)
            }
            emitSmooth(f.x0, f.y0, f.z0, 0f, 0f)
            emitSmooth(f.x1, f.y1, f.z1, 1f, 0f)
            emitSmooth(f.x2, f.y2, f.z2, 1f, 1f)
            emitSmooth(f.x0, f.y0, f.z0, 0f, 0f)
            emitSmooth(f.x2, f.y2, f.z2, 1f, 1f)
            emitSmooth(f.x3, f.y3, f.z3, 0f, 1f)
        }

        totalTris = 0
        for ((mat, b) in builders) {
            val gm = b.upload()
            staticParts[mat] = gm
            totalTris += gm.vertexCount / 3
        }
        drsFlapMesh = drsBuilder.upload().also { totalTris += it.vertexCount / 3 }

        // Build ultra-smooth 32-segment 3D wheels (front 0.30 m, rear 0.40 m) with sidewall UVs, 10 spokes & center-lock nut
        val fWheels = buildWheelSet(CarModel3D.FRONT_WHEEL_R, CarModel3D.FRONT_WHEEL_W)
        wheelTreadFront = fWheels[0]; wheelSidewallFront = fWheels[1]; wheelRimFront = fWheels[2]; wheelNutFront = fWheels[3]
        val rWheels = buildWheelSet(CarModel3D.REAR_WHEEL_R, CarModel3D.REAR_WHEEL_W)
        wheelTreadRear = rWheels[0]; wheelSidewallRear = rWheels[1]; wheelRimRear = rWheels[2]; wheelNutRear = rWheels[3]
        brakeDiscMesh = buildDisc(CarModel3D.FRONT_WHEEL_R * 0.48f, 0.045f, 24)
        totalTris += 4 * ((fWheels[0].vertexCount + fWheels[1].vertexCount + fWheels[2].vertexCount + fWheels[3].vertexCount) / 3)
    }

    private fun buildWheelSet(r: Float, width: Float): Array<GLMesh> {
        val segs = 32
        val hw = width * 0.5f
        val ri = r * 0.56f
        val tread = FloatVertBuilder(9 * segs * 18)
        val side = FloatVertBuilder(9 * segs * 12)
        val rim = FloatVertBuilder(9 * segs * 24)
        val nut = FloatVertBuilder(9 * 12 * 12)
        val step = (2.0 * PI / segs).toFloat()

        for (i in 0 until segs) {
            val a0 = i * step; val a1 = a0 + step
            val c0 = cos(a0); val s0 = sin(a0); val c1 = cos(a1); val s1 = sin(a1)
            val u0 = i.toFloat() / segs; val u1 = (i + 1).toFloat() / segs
            val rShoulder = r * 0.96f
            val shW = hw * 0.86f
            // Crowned tyre tread + beveled left/right shoulders
            tread.quad(-shW, s0 * r, c0 * r, 0.15f, u0, shW, s0 * r, c0 * r, 0.85f, u0, shW, s1 * r, c1 * r, 0.85f, u1, -shW, s1 * r, c1 * r, 0.15f, u1, 0f, (s0 + s1) * 0.5f, (c0 + c1) * 0.5f, 0.88f)
            tread.quad(-hw, s0 * rShoulder, c0 * rShoulder, 0f, u0, -shW, s0 * r, c0 * r, 0.15f, u0, -shW, s1 * r, c1 * r, 0.15f, u1, -hw, s1 * rShoulder, c1 * rShoulder, 0f, u1, -0.55f, (s0 + s1) * 0.42f, (c0 + c1) * 0.42f, 0.82f)
            tread.quad(shW, s0 * r, c0 * r, 0.85f, u0, hw, s0 * rShoulder, c0 * rShoulder, 1f, u0, hw, s1 * rShoulder, c1 * rShoulder, 1f, u1, shW, s1 * r, c1 * r, 0.85f, u1, 0.55f, (s0 + s1) * 0.42f, (c0 + c1) * 0.42f, 0.82f)

            // Both outer & inner sidewalls with circular UV mapping onto genTyreSidewall
            val uvO = 0.5f + c0 * 0.48f; val vvO = 0.5f - s0 * 0.48f
            val uvO1 = 0.5f + c1 * 0.48f; val vvO1 = 0.5f - s1 * 0.48f
            val uvI = 0.5f + c0 * 0.27f; val vvI = 0.5f - s0 * 0.27f
            val uvI1 = 0.5f + c1 * 0.27f; val vvI1 = 0.5f - s1 * 0.27f
            for (sg in floatArrayOf(-1f, 1f)) {
                val sx = sg * hw
                side.quad(sx, s0 * rShoulder, c0 * rShoulder, uvO, vvO, sx, s1 * rShoulder, c1 * rShoulder, uvO1, vvO1, sx, s1 * ri, c1 * ri, uvI1, vvI1, sx, s0 * ri, c0 * ri, uvI, vvI, sg, 0f, 0f, 0.90f)
                // Machined alloy outer rim lip ring + inner barrel
                val lipOut = ri * 1.03f; val lipIn = ri * 0.90f
                val rx = sg * (hw - 0.015f)
                rim.quad(rx, s0 * lipOut, c0 * lipOut, 0f, 0f, rx, s1 * lipOut, c1 * lipOut, 1f, 0f, rx, s1 * lipIn, c1 * lipIn, 1f, 1f, rx, s0 * lipIn, c0 * lipIn, 0f, 1f, sg, 0f, 0f, 0.95f)
                // Barrel cylinder
                rim.quad(rx, s0 * lipIn, c0 * lipIn, 0f, 0f, 0f, s0 * lipIn, c0 * lipIn, 1f, 0f, 0f, s1 * lipIn, c1 * lipIn, 1f, 1f, rx, s1 * lipIn, c1 * lipIn, 0f, 1f, 0f, -(s0 + s1) * 0.5f, -(c0 + c1) * 0.5f, 0.42f)
            }
        }
        // 10 crisp 3D turbine spokes on both faces
        val spStep = (2.0 * PI / 10.0).toFloat()
        for (sp in 0 until 10) {
            val a = sp * spStep
            val da = 0.085f
            val c0 = cos(a - da); val s0 = sin(a - da); val c1 = cos(a + da); val s1 = sin(a + da)
            val rIn = r * 0.14f; val rOut = ri * 0.92f
            for (sg in floatArrayOf(-1f, 1f)) {
                val sx = sg * (hw - 0.025f)
                rim.quad(sx, s0 * rOut, c0 * rOut, 0f, 0f, sx, s1 * rOut, c1 * rOut, 1f, 0f, sx, s1 * rIn, c1 * rIn, 1f, 1f, sx, s0 * rIn, c0 * rIn, 0f, 1f, sg, 0f, 0f, 0.96f)
            }
        }
        // Anodized center-lock hex wheel nut
        val nStep = (2.0 * PI / 12.0).toFloat()
        val nutR = r * 0.115f
        for (i in 0 until 12) {
            val a0 = i * nStep; val a1 = a0 + nStep
            for (sg in floatArrayOf(-1f, 1f)) {
                val nx = sg * (hw - 0.012f)
                nut.vert(nx, 0f, 0f, sg, 0f, 0f, 0.5f, 0.5f, 1f)
                nut.vert(nx, sin(a0) * nutR, cos(a0) * nutR, sg, 0f, 0f, 1f, 0f, 1f)
                nut.vert(nx, sin(a1) * nutR, cos(a1) * nutR, sg, 0f, 0f, 0f, 1f, 1f)
            }
        }
        return arrayOf(tread.upload(), side.upload(), rim.upload(), nut.upload())
    }

    private fun buildDisc(r: Float, thick: Float, segs: Int): GLMesh {
        val b = FloatVertBuilder(9 * segs * 6)
        val step = (2.0 * PI / segs).toFloat()
        for (i in 0 until segs) {
            val a0 = i * step; val a1 = a0 + step
            for (sg in floatArrayOf(-1f, 1f)) {
                val x = sg * thick
                b.vert(x, 0f, 0f, sg, 0f, 0f, 0.5f, 0.5f, 1f)
                b.vert(x, sin(a0) * r, cos(a0) * r, sg, 0f, 0f, 1f, 0f, 1f)
                b.vert(x, sin(a1) * r, cos(a1) * r, sg, 0f, 0f, 0f, 1f, 1f)
            }
        }
        return b.upload()
    }

    fun release() {
        for (m in staticParts.values) m.release()
        staticParts.clear()
        drsFlapMesh?.release(); drsFlapMesh = null
        wheelTreadFront?.release(); wheelSidewallFront?.release(); wheelRimFront?.release(); wheelNutFront?.release()
        wheelTreadRear?.release(); wheelSidewallRear?.release(); wheelRimRear?.release(); wheelNutRear?.release()
        brakeDiscMesh?.release(); brakeDiscMesh = null
    }
}

/** Pre-built textured 3D circuit geometry (ribbon, raised kerbs, terrain skirt, walls, 3D grandstands, gantry, trees, hills). */
class GLTrackBatch {
    var roadMesh: GLMesh? = null
    var kerbMesh: GLMesh? = null
    var grassMesh: GLMesh? = null
    var gravelMesh: GLMesh? = null
    var barrierMesh: GLMesh? = null
    var checkerMesh: GLMesh? = null
    var grandstandMesh: GLMesh? = null
    var crowdMesh: GLMesh? = null
    var foliageMesh: GLMesh? = null
    var trunkMesh: GLMesh? = null
    var metalMesh: GLMesh? = null
    var sponsorMesh: GLMesh? = null
    var groundMesh: GLMesh? = null
    var mountainMesh: GLMesh? = null
    var gantryBulbs = Array(5) { GLMesh(0, 0, 0) }
    var pitFloorMesh: GLMesh? = null
    var totalTris: Int = 0
    val geometryCount: Int get() = 15 + gantryBulbs.size

    fun build(track: TrackGenerator) {
        val sp = track.samples
        val n = sp.size
        val rw = GameConfig.ROAD_HALF_WIDTH
        val kw = rw + GameConfig.KERB_WIDTH
        val bw = GameConfig.BARRIER_HALF_WIDTH

        val road = FloatVertBuilder(9 * n * 6)
        val kerb = FloatVertBuilder(9 * n * 18)
        val grass = FloatVertBuilder(9 * n * 24)
        val gravel = FloatVertBuilder(9 * n * 12)
        val barrier = FloatVertBuilder(9 * n * 24)
        val pitFloor = FloatVertBuilder(9 * 240)
        val checker = FloatVertBuilder(9 * 12)

        for (i in 0 until n) {
            val s0 = sp[i]; val s1 = sp[(i + 1) % n]
            val v0 = s0.s * 0.06f; val v1 = (if (i == n - 1) track.totalLength else s1.s) * 0.06f
            // Main textured racing asphalt
            road.quad(
                s0.x - s0.nx * rw, s0.y, s0.z - s0.nz * rw, 0f, v0,
                s0.x + s0.nx * rw, s0.y, s0.z + s0.nz * rw, 1f, v0,
                s1.x + s1.nx * rw, s1.y, s1.z + s1.nz * rw, 1f, v1,
                s1.x - s1.nx * rw, s1.y, s1.z - s1.nz * rw, 0f, v1,
                0f, 1f, 0f, 1f
            )

            // Raised 3D beveled kerbs on corners & apexes
            val showKerb = abs(s0.curvature) > 0.0036f || i % 38 < 3
            val kv0 = i * 0.35f; val kv1 = (i + 1) * 0.35f
            if (showKerb) {
                for (side in floatArrayOf(-1f, 1f)) {
                    val x0i = s0.x + s0.nx * (side * rw); val z0i = s0.z + s0.nz * (side * rw)
                    val x0o = s0.x + s0.nx * (side * kw); val z0o = s0.z + s0.nz * (side * kw)
                    val x1i = s1.x + s1.nx * (side * rw); val z1i = s1.z + s1.nz * (side * rw)
                    val x1o = s1.x + s1.nx * (side * kw); val z1o = s1.z + s1.nz * (side * kw)
                    kerb.quad(x0i, s0.y + 0.08f, z0i, 0f, kv0, x0o, s0.y + 0.04f, z0o, 1f, kv0, x1o, s1.y + 0.04f, z1o, 1f, kv1, x1i, s1.y + 0.08f, z1i, 0f, kv1, -side * 0.08f, 0.99f, 0f, 0.98f)
                    kerb.quad(x0i, s0.y, z0i, 0f, kv0, x0i, s0.y + 0.08f, z0i, 0.3f, kv0, x1i, s1.y + 0.08f, z1i, 0.3f, kv1, x1i, s1.y, z1i, 0f, kv1, -side, 0.2f, 0f, 0.85f)
                }
            }

            // Wide flat trackside apron (never rises/folds across tight corners!)
            for (side in floatArrayOf(-1f, 1f)) {
                val rInner = if (showKerb) kw else rw
                val out1 = bw + 14f
                val isGrav = (side < 0f && s0.curvature > 0.0085f) || (side > 0f && s0.curvature < -0.0085f)
                val shoulderB = if (isGrav) gravel else grass
                shoulderB.quad(
                    s0.x + s0.nx * (side * rInner), s0.y - 0.015f, s0.z + s0.nz * (side * rInner), 0f, v0 * 2f,
                    s0.x + s0.nx * (side * bw), s0.y - 0.015f, s0.z + s0.nz * (side * bw), 1f, v0 * 2f,
                    s1.x + s1.nx * (side * bw), s1.y - 0.015f, s1.z + s1.nz * (side * bw), 1f, v1 * 2f,
                    s1.x + s1.nx * (side * rInner), s1.y - 0.015f, s1.z + s1.nz * (side * rInner), 0f, v1 * 2f,
                    0f, 1f, 0f, 0.94f
                )
                grass.quad(
                    s0.x + s0.nx * (side * bw), s0.y - 0.03f, s0.z + s0.nz * (side * bw), 0f, v0,
                    s0.x + s0.nx * (side * out1), s0.y - 0.04f, s0.z + s0.nz * (side * out1), 1.5f, v0,
                    s1.x + s1.nx * (side * out1), s1.y - 0.04f, s1.z + s1.nz * (side * out1), 1.5f, v1,
                    s1.x + s1.nx * (side * bw), s1.y - 0.03f, s1.z + s1.nz * (side * bw), 0f, v1,
                    0f, 1f, 0f, 0.90f
                )

                // 3D Concrete barrier wall + upper Armco lip (skip right pit entry/exit apron)
                val skipPitWall = side > 0f && (s0.t >= GameConfig.PIT_LANE_ENTRY_T || s0.t <= GameConfig.PIT_LANE_EXIT_T)
                val wallLat = if (skipPitWall) GameConfig.PIT_LANE_MAX_LAT else bw
                val wallH = 1.25f
                val w0x = s0.x + s0.nx * (side * wallLat); val w0z = s0.z + s0.nz * (side * wallLat)
                val w1x = s1.x + s1.nx * (side * wallLat); val w1z = s1.z + s1.nz * (side * wallLat)
                val wt0x = s0.x + s0.nx * (side * (wallLat + 0.48f)); val wt0z = s0.z + s0.nz * (side * (wallLat + 0.48f))
                val wt1x = s1.x + s1.nx * (side * (wallLat + 0.48f)); val wt1z = s1.z + s1.nz * (side * (wallLat + 0.48f))
                barrier.quad(w0x, s0.y, w0z, v0 * 2f, 1f, w1x, s1.y, w1z, v1 * 2f, 1f, w1x, s1.y + wallH, w1z, v1 * 2f, 0f, w0x, s0.y + wallH, w0z, v0 * 2f, 0f, -side, 0.12f, 0f, 0.88f)
                barrier.quad(w0x, s0.y + wallH, w0z, 0f, v0, wt0x, s0.y + wallH, wt0z, 0.3f, v0, wt1x, s1.y + wallH, wt1z, 0.3f, v1, w1x, s1.y + wallH, w1z, 0f, v1, 0f, 1f, 0f, 0.96f)
            }

            // Pit lane apron slab
            if (s0.t >= GameConfig.PIT_LANE_ENTRY_T || s0.t <= GameConfig.PIT_LANE_EXIT_T) {
                pitFloor.quad(
                    s0.x + s0.nx * (rw + 0.2f), s0.y + 0.015f, s0.z + s0.nz * (rw + 0.2f), 0f, v0,
                    s0.x + s0.nx * GameConfig.PIT_LANE_MAX_LAT, s0.y + 0.015f, s0.z + s0.nz * GameConfig.PIT_LANE_MAX_LAT, 1f, v0,
                    s1.x + s1.nx * GameConfig.PIT_LANE_MAX_LAT, s1.y + 0.015f, s1.z + s1.nz * GameConfig.PIT_LANE_MAX_LAT, 1f, v1,
                    s1.x + s1.nx * (rw + 0.2f), s1.y + 0.015f, s1.z + s1.nz * (rw + 0.2f), 0f, v1,
                    0f, 1f, 0f, 0.95f
                )
            }
        }

        // Start/Finish checkered line slab
        run {
            val s0 = sp[0]; val s1 = sp[2]
            checker.quad(
                s0.x - s0.nx * rw, s0.y + 0.025f, s0.z - s0.nz * rw, 0f, 0f,
                s0.x + s0.nx * rw, s0.y + 0.025f, s0.z + s0.nz * rw, 1f, 0f,
                s1.x + s1.nx * rw, s1.y + 0.025f, s1.z + s1.nz * rw, 1f, 1f,
                s1.x - s1.nx * rw, s1.y + 0.025f, s1.z - s1.nz * rw, 0f, 1f,
                0f, 1f, 0f, 1f
            )
        }

        // 3D Trackside Props (Grandstands, Start Gantry + 5 live bulbs, Floodlights, Bridges, Pit Building, Trees)
        val gs = FloatVertBuilder(9 * 2048)
        val crowd = FloatVertBuilder(9 * 1024)
        val foliage = FloatVertBuilder(9 * 4096)
        val trunk = FloatVertBuilder(9 * 1024)
        val metal = FloatVertBuilder(9 * 1536)
        val sponsor = FloatVertBuilder(9 * 1024)
        val bulbBuilders = Array(5) { FloatVertBuilder(9 * 64) }

        for (p in track.scenery) {
            val ts = sp[p.sampleIndex]
            val rx = ts.nx; val rz = ts.nz; val fx = ts.tx; val fz = ts.tz
            fun addOrientedBox(cx: Float, cy: Float, cz: Float, hw: Float, hh: Float, hd: Float, b: FloatVertBuilder, ao: Float = 0.92f) {
                // Local box aligned with track tangent (tx,tz) & right (nx,nz)
                fun pt(sx: Float, sy: Float, sz: Float, u: Float, v: Float, nx: Float, ny: Float, nz: Float) {
                    val wx = cx + rx * (sx * hw) + fx * (sz * hd)
                    val wy = cy + sy * hh
                    val wz = cz + rz * (sx * hw) + fz * (sz * hd)
                    val wnx = rx * nx + fx * nz
                    val wnz = rz * nx + fz * nz
                    b.vert(wx, wy, wz, wnx, ny, wnz, u, v, ao)
                }
                // Top
                pt(-1f, 1f, -1f, 0f, 0f, 0f, 1f, 0f); pt(1f, 1f, -1f, 1f, 0f, 0f, 1f, 0f); pt(1f, 1f, 1f, 1f, 1f, 0f, 1f, 0f)
                pt(-1f, 1f, -1f, 0f, 0f, 0f, 1f, 0f); pt(1f, 1f, 1f, 1f, 1f, 0f, 1f, 0f); pt(-1f, 1f, 1f, 0f, 1f, 0f, 1f, 0f)
                // Side -X & +X
                pt(-1f, -1f, -1f, 0f, 1f, -1f, 0f, 0f); pt(-1f, -1f, 1f, 1f, 1f, -1f, 0f, 0f); pt(-1f, 1f, 1f, 1f, 0f, -1f, 0f, 0f)
                pt(-1f, -1f, -1f, 0f, 1f, -1f, 0f, 0f); pt(-1f, 1f, 1f, 1f, 0f, -1f, 0f, 0f); pt(-1f, 1f, -1f, 0f, 0f, -1f, 0f, 0f)
                pt(1f, -1f, 1f, 0f, 1f, 1f, 0f, 0f); pt(1f, -1f, -1f, 1f, 1f, 1f, 0f, 0f); pt(1f, 1f, -1f, 1f, 0f, 1f, 0f, 0f)
                pt(1f, -1f, 1f, 0f, 1f, 1f, 0f, 0f); pt(1f, 1f, -1f, 1f, 0f, 1f, 0f, 0f); pt(1f, 1f, 1f, 0f, 0f, 1f, 0f, 0f)
                // Front & Back
                pt(-1f, -1f, 1f, 0f, 1f, 0f, 0f, 1f); pt(1f, -1f, 1f, 1f, 1f, 0f, 0f, 1f); pt(1f, 1f, 1f, 1f, 0f, 0f, 0f, 1f)
                pt(-1f, -1f, 1f, 0f, 1f, 0f, 0f, 1f); pt(1f, 1f, 1f, 1f, 0f, 0f, 0f, 1f); pt(-1f, 1f, 1f, 0f, 0f, 0f, 0f, 1f)
                pt(1f, -1f, -1f, 0f, 1f, 0f, 0f, -1f); pt(-1f, -1f, -1f, 1f, 1f, 0f, 0f, -1f); pt(-1f, 1f, -1f, 1f, 0f, 0f, 0f, -1f)
                pt(1f, -1f, -1f, 0f, 1f, 0f, 0f, -1f); pt(-1f, 1f, -1f, 1f, 0f, 0f, 0f, -1f); pt(1f, 1f, -1f, 0f, 0f, 0f, 0f, -1f)
            }

            when (p.kind) {
                SceneryKind.GRANDSTAND -> {
                    val w = 18f * p.scale
                    addOrientedBox(p.x, p.y + 1.8f, p.z, 3.8f, 1.8f, w * 0.5f, gs, 0.85f)
                    addOrientedBox(p.x + rx * (if (p.lateralOffset >= 0) 2.6f else -2.6f), p.y + 4.4f, p.z + rz * (if (p.lateralOffset >= 0) 2.6f else -2.6f), 2.0f, 2.2f, w * 0.5f, gs, 0.80f)
                    // Canopy roof
                    addOrientedBox(p.x, p.y + 7.2f, p.z, 4.8f, 0.25f, w * 0.52f, metal, 0.94f)
                    // Stepped crowd block color band
                    addOrientedBox(p.x + rx * (if (p.lateralOffset >= 0) -1.2f else 1.2f), p.y + 3.6f, p.z + rz * (if (p.lateralOffset >= 0) -1.2f else 1.2f), 2.2f, 1.2f, w * 0.46f, crowd, 0.96f)
                }
                SceneryKind.PIT_BUILDING, SceneryKind.RACE_CONTROL -> {
                    val h = if (p.kind == SceneryKind.RACE_CONTROL) 6.5f else 4.2f
                    addOrientedBox(p.x, p.y + h, p.z, 4.2f, h, 8.5f, gs, 0.86f)
                    addOrientedBox(p.x, p.y + h * 2f + 0.35f, p.z, 4.6f, 0.35f, 8.8f, metal, 0.95f)
                }
                SceneryKind.BRIDGE -> {
                    addOrientedBox(p.x, p.y + 7.8f, p.z, bw + 2.5f, 1.15f, 2.1f, sponsor, 0.95f)
                    addOrientedBox(p.x - rx * (bw + 2.0f), p.y + 4.2f, p.z - rz * (bw + 2.0f), 0.7f, 4.2f, 1.8f, metal, 0.82f)
                    addOrientedBox(p.x + rx * (bw + 2.0f), p.y + 4.2f, p.z + rz * (bw + 2.0f), 0.7f, 4.2f, 1.8f, metal, 0.82f)
                }
                SceneryKind.GANTRY -> {
                    addOrientedBox(p.x, p.y + 6.9f, p.z, bw - 0.5f, 0.65f, 0.65f, metal, 0.88f)
                    addOrientedBox(p.x - rx * (bw - 0.8f), p.y + 3.6f, p.z - rz * (bw - 0.8f), 0.55f, 3.6f, 0.55f, metal, 0.82f)
                    addOrientedBox(p.x + rx * (bw - 0.8f), p.y + 3.6f, p.z + rz * (bw - 0.8f), 0.55f, 3.6f, 0.55f, metal, 0.82f)
                    for (l in 0 until 5) {
                        val off = -3.8f + l * 1.9f
                        addOrientedBox(p.x + rx * off, p.y + 6.6f, p.z + rz * off - fz * 0.62f, 0.44f, 0.48f, 0.25f, bulbBuilders[l], 1f)
                    }
                }
                SceneryKind.FLOODLIGHT -> {
                    addOrientedBox(p.x, p.y + 7.5f, p.z, 0.25f, 7.5f, 0.25f, metal, 0.82f)
                    addOrientedBox(p.x, p.y + 15.2f, p.z, 2.2f, 0.85f, 0.4f, sponsor, 1.0f)
                }
                SceneryKind.BILLBOARD, SceneryKind.LED_SCREEN -> {
                    addOrientedBox(p.x, p.y + 1.9f, p.z, 0.22f, 1.0f, 3.2f, sponsor, 0.96f)
                }
                SceneryKind.TREE_PINE, SceneryKind.TREE_CYPRESS -> {
                    val h = (if (p.kind == SceneryKind.TREE_CYPRESS) 10.5f else 8.8f) * p.scale
                    val rad = (if (p.kind == SceneryKind.TREE_CYPRESS) 1.35f else 2.8f) * p.scale
                    trunk.box(p.x, p.y + h * 0.16f, p.z, rad * 0.14f, h * 0.16f, rad * 0.14f, 0.62f)
                    addCone(p.x, p.y + h * 0.26f, p.z, rad, h * 0.52f, 7, foliage, 0.84f)
                    addCone(p.x, p.y + h * 0.52f, p.z, rad * 0.72f, h * 0.48f, 7, foliage, 0.96f)
                }
                SceneryKind.TREE_OAK -> {
                    val h = 7.4f * p.scale
                    val rad = 2.9f * p.scale
                    trunk.box(p.x, p.y + h * 0.22f, p.z, 0.34f, h * 0.22f, 0.34f, 0.60f)
                    addCone(p.x, p.y + h * 0.36f, p.z, rad, h * 0.42f, 8, foliage, 0.88f)
                    addCone(p.x, p.y + h * 0.62f, p.z, rad * 0.76f, h * 0.36f, 8, foliage, 0.98f)
                }
                else -> Unit
            }
        }

        // Wide world ground plane + distant panoramic mountain ring (guaranteed zero overlap with corners!)
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
        var minZ = Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        for (s in sp) {
            if (s.x < minX) minX = s.x; if (s.x > maxX) maxX = s.x
            if (s.z < minZ) minZ = s.z; if (s.z > maxZ) maxZ = s.z
            if (s.y < minY) minY = s.y
        }
        val midX = (minX + maxX) * 0.5f
        val midZ = (minZ + maxZ) * 0.5f
        val gExtent = 1100f
        val gY = minY - 0.18f
        val groundB = FloatVertBuilder(9 * 6)
        groundB.quad(
            midX - gExtent, gY, midZ - gExtent, 0f, 0f,
            midX + gExtent, gY, midZ - gExtent, 44f, 0f,
            midX + gExtent, gY, midZ + gExtent, 44f, 44f,
            midX - gExtent, gY, midZ + gExtent, 0f, 44f,
            0f, 1f, 0f, 0.90f
        )
        val mtnB = FloatVertBuilder(9 * 64 * 6)
        val mSegs = 64
        val mRad = 680f
        val mStep = (2.0 * PI / mSegs).toFloat()
        for (mi in 0 until mSegs) {
            val a0 = mi * mStep; val a1 = a0 + mStep
            val h0 = 38f + abs(sin(mi * 0.43f)) * 52f + abs(cos(mi * 0.21f)) * 28f
            val h1 = 38f + abs(sin((mi + 1) * 0.43f)) * 52f + abs(cos((mi + 1) * 0.21f)) * 28f
            val x0 = midX + sin(a0) * mRad; val z0 = midZ + cos(a0) * mRad
            val x1 = midX + sin(a1) * mRad; val z1 = midZ + cos(a1) * mRad
            val nx = -sin((a0 + a1) * 0.5f) * 0.9f
            val nz = -cos((a0 + a1) * 0.5f) * 0.9f
            mtnB.quad(
                x0, gY, z0, 0f, 1f,
                x1, gY, z1, 1f, 1f,
                x1, gY + h1, z1, 1f, 0f,
                x0, gY + h0, z0, 0f, 0f,
                nx, 0.42f, nz, 0.85f
            )
        }

        roadMesh = road.upload()
        kerbMesh = kerb.upload()
        grassMesh = grass.upload()
        gravelMesh = gravel.upload()
        barrierMesh = barrier.upload()
        pitFloorMesh = pitFloor.upload()
        checkerMesh = checker.upload()
        grandstandMesh = gs.upload()
        crowdMesh = crowd.upload()
        foliageMesh = foliage.upload()
        trunkMesh = trunk.upload()
        metalMesh = metal.upload()
        sponsorMesh = sponsor.upload()
        groundMesh = groundB.upload()
        mountainMesh = mtnB.upload()
        for (i in 0 until 5) gantryBulbs[i] = bulbBuilders[i].upload()

        totalTris = listOfNotNull(
            roadMesh, kerbMesh, grassMesh, gravelMesh, barrierMesh, pitFloorMesh,
            checkerMesh, grandstandMesh, crowdMesh, foliageMesh, trunkMesh, metalMesh, sponsorMesh,
            groundMesh, mountainMesh
        ).sumOf { it.vertexCount / 3 } + gantryBulbs.sumOf { it.vertexCount / 3 }
    }

    private fun addCone(cx: Float, baseY: Float, cz: Float, r: Float, h: Float, segs: Int, b: FloatVertBuilder, ao: Float) {
        val step = (2.0 * PI / segs).toFloat()
        for (i in 0 until segs) {
            val a0 = i * step; val a1 = a0 + step
            val c0 = cos(a0); val s0 = sin(a0); val c1 = cos(a1); val s1 = sin(a1)
            val am = a0 + step * 0.5f
            val nx = sin(am) * 0.82f; val ny = 0.56f; val nz = cos(am) * 0.82f
            b.vert(cx, baseY + h, cz, nx, ny, nz, 0.5f, 0f, ao)
            b.vert(cx + s0 * r, baseY, cz + c0 * r, nx, ny, nz, 0f, 1f, ao * 0.72f)
            b.vert(cx + s1 * r, baseY, cz + c1 * r, nx, ny, nz, 1f, 1f, ao * 0.72f)
        }
    }

    fun release() {
        roadMesh?.release(); roadMesh = null
        kerbMesh?.release(); kerbMesh = null
        grassMesh?.release(); grassMesh = null
        gravelMesh?.release(); gravelMesh = null
        barrierMesh?.release(); barrierMesh = null
        pitFloorMesh?.release(); pitFloorMesh = null
        checkerMesh?.release(); checkerMesh = null
        grandstandMesh?.release(); grandstandMesh = null
        crowdMesh?.release(); crowdMesh = null
        foliageMesh?.release(); foliageMesh = null
        trunkMesh?.release(); trunkMesh = null
        metalMesh?.release(); metalMesh = null
        sponsorMesh?.release(); sponsorMesh = null
        groundMesh?.release(); groundMesh = null
        mountainMesh?.release(); mountainMesh = null
        for (i in gantryBulbs.indices) {
            gantryBulbs[i].release()
            gantryBulbs[i] = GLMesh(0, 0, 0)
        }
    }
}
