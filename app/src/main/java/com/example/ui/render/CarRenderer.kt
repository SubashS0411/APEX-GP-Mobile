package com.example.ui.render

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import com.example.game.AtmosphereProfile
import com.example.game.GraphicsQuality
import com.example.game.vehicle.Vehicle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Phase 2 high-detail 3D procedural F1 car renderer with:
 * - True 360-degree angle-aware 3D projection (painter-sorted CarModel3D mesh)
 * - 3 shared LOD tiers (LOD0 hero / LOD1 mid / LOD2 far) matching the exact same silhouette
 * - Tiered material shading: standard PBR-style Lambert on LOW/MED + sky-env clearcoat & twill
 *   carbon weave shader on HIGH/ULTRA
 * - Live dynamics: body pitch/roll, visible suspension travel, front steering, wheel spin swapping
 *   to radial blurred disc at speed, brake disc glow, brake/rain light, and smooth DRS flap animation
 * - Baked AO darkening under wings/floor/arches + soft contact & directional shadow
 * - Zero per-frame GC allocations in steady state.
 */
object CarRenderer {
    // Reused scratch paths & paints (zero per-frame allocation)
    private val quadPath = Path()
    private val nosePath = Path()
    private val haloPath = Path()
    private val leftWingPath = Path()
    private val rightWingPath = Path()
    private val wheelRimPath = Path()

    private val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }

    private val sponsorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC)
    }

    private val carbonFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val carbonAndroidPath = android.graphics.Path()

    // Zero-allocation projection buffers: lean buffer for racing, lazy expanded buffer for 15k–20k Showroom mesh
    private class RenderBuf(cap: Int) {
        val px0 = FloatArray(cap)
        val py0 = FloatArray(cap)
        val px1 = FloatArray(cap)
        val py1 = FloatArray(cap)
        val px2 = FloatArray(cap)
        val py2 = FloatArray(cap)
        val px3 = FloatArray(cap)
        val py3 = FloatArray(cap)
        val fDepth = FloatArray(cap)
        val fColor = LongArray(cap)
        val fMat = IntArray(cap)
        val fSide = IntArray(cap)
        val sortIdx = IntArray(cap)
        val capacity = cap
    }

    private const val MAX_TRACK_FACES = 1024
    private const val MAX_SHOWROOM_FACES = 10500
    private val trackBuf = RenderBuf(MAX_TRACK_FACES)
    private val showroomBuf by lazy { RenderBuf(MAX_SHOWROOM_FACES) }

    private val wireStroke = Stroke(width = 0.85f)
    private val wireColor = Color(0x6622D3EE)
    private val sidewallTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xAAFFFFFF.toInt()
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    // Smoothed DRS flap open fraction per car id (0f = closed, 1f = open)
    private val drsAnimMap = HashMap<String, Float>(8)
    // Smoothed brake glow heat per car id (0f..1f)
    private val brakeHeatMap = HashMap<String, Float>(8)

    private val carbonDark = Color(0xFF101319)
    private val carbonWeave = Color(0xFF1D232E)
    private val tyreRubber = Color(0xFF11141B)
    private val brakeGlowCore = Color(0xFFFFD97D)
    private val brakeGlowOuter = Color(0xCCFF3B00)
    private val headLightBeam = Color(0x2EFFF3C4)
    private val headLightPoolPath = Path()

    private var cachedBonnetHeight = -1f
    private var cachedBonnetBrush: Brush? = null

    // Zero-allocation shared wheel geometry lookup arrays (FL, FR, RL, RR)
    private val wheelCentersX = floatArrayOf(-CarModel3D.FRONT_TRACK_X, CarModel3D.FRONT_TRACK_X, -CarModel3D.REAR_TRACK_X, CarModel3D.REAR_TRACK_X)
    private val wheelCentersZ = floatArrayOf(CarModel3D.FRONT_AXLE_Z, CarModel3D.FRONT_AXLE_Z, CarModel3D.REAR_AXLE_Z, CarModel3D.REAR_AXLE_Z)
    private val wheelR = floatArrayOf(CarModel3D.FRONT_WHEEL_R, CarModel3D.FRONT_WHEEL_R, CarModel3D.REAR_WHEEL_R, CarModel3D.REAR_WHEEL_R)
    private val wheelW = floatArrayOf(CarModel3D.FRONT_WHEEL_W, CarModel3D.FRONT_WHEEL_W, CarModel3D.REAR_WHEEL_W, CarModel3D.REAR_WHEEL_W)
    private val numberLabelCache = HashMap<Int, String>(16)

    private fun numberLabel(n: Int): String = numberLabelCache.getOrPut(n) { n.toString() }

    fun dispose() {
        drsAnimMap.clear()
        brakeHeatMap.clear()
        CarTextureAtlas.dispose()
    }

    /** Renders an on-track car from the active SceneProjector camera angle (all 360 degrees). */
    fun drawCar(
        scope: DrawScope,
        car: Vehicle,
        proj: SceneProjector,
        alpha: Float,
        atm: AtmosphereProfile,
        quality: GraphicsQuality,
        statsOut: IntArray, // [0] = drawOps, [1] = triangles
        wetness: Float = 0f,
        timeSec: Float = 0f,
        envSpecArgb: Long = 0x40FFFFFFL
    ) {
        val wx = car.interpX(alpha); val wy = car.interpY(alpha); val wz = car.interpZ(alpha)
        if (!proj.project(wx, wy + 0.05f, wz)) return
        val distZ = proj.outCamZ
        if (distZ > 280f || distZ < 1.2f) return

        val carScale = proj.outScale
        val carW = (1.98f * carScale).coerceIn(3f, 520f)
        val cx = proj.outX
        val groundY = proj.outY
        if (cx < -carW * 1.8f || cx > proj.halfW * 2f + carW * 1.8f) return

        val lod = when {
            car.isPlayer -> CarModel3D.LodLevel.LOD0_HERO
            distZ < quality.lodCarDistance * 0.75f && carW > 38f -> CarModel3D.LodLevel.LOD0_HERO
            distZ < quality.lodCarDistance * 1.45f && carW > 18f -> CarModel3D.LodLevel.LOD1_MID
            else -> CarModel3D.LodLevel.LOD2_FAR
        }

        // Compute true 3D relative camera orientation in local car coordinates
        val carHdg = car.interpHeading(alpha)
        val camYaw = atan2(proj.camSin, proj.camCos)
        var relYaw = camYaw - carHdg
        while (relYaw > PI) relYaw -= (2.0 * PI).toFloat()
        while (relYaw < -PI) relYaw += (2.0 * PI).toFloat()

        // World vector from car center to camera
        val dx = proj.camX - wx
        val dy = proj.camY - wy
        val dz = proj.camZ - wz
        val ch = cos(carHdg); val sh = sin(carHdg)
        // Transform camera position into car local space (+Z = nose, +X = right, +Y = up)
        val localCamX = dx * ch - dz * sh
        val localCamZ = dx * sh + dz * ch
        val localCamY = dy

        // Contact / directional shadow beneath the car
        drawCarShadow(scope, cx, groundY, carW, atm, quality, car.isPlayer, statsOut)

        // Night / Sunset forward headlight cones & asphalt illumination pools
        if (atm.floodlightsOn) {
            val nX = wx + sh * 2.5f
            val nZ = wz + ch * 2.5f
            val fX = wx + sh * 14.5f
            val fZ = wz + ch * 14.5f
            val rx = ch; val rz = -sh
            if (proj.project(nX - rx * 0.55f, wy + 0.06f, nZ - rz * 0.55f)) {
                val nlx = proj.outX; val nly = proj.outY
                if (proj.project(nX + rx * 0.55f, wy + 0.06f, nZ + rz * 0.55f)) {
                    val nrx = proj.outX; val nry = proj.outY
                    if (proj.project(fX + rx * 2.65f, wy + 0.06f, fZ + rz * 2.65f)) {
                        val frx = proj.outX; val fry = proj.outY
                        if (proj.project(fX - rx * 2.65f, wy + 0.06f, fZ - rz * 2.65f)) {
                            val flx = proj.outX; val fly = proj.outY
                            headLightPoolPath.reset()
                            headLightPoolPath.moveTo(nlx, nly)
                            headLightPoolPath.lineTo(nrx, nry)
                            headLightPoolPath.lineTo(frx, fry)
                            headLightPoolPath.lineTo(flx, fly)
                            headLightPoolPath.close()
                            scope.drawPath(headLightPoolPath, if (atm.isNight) Color(0x26FFF5D0) else headLightBeam)
                            statsOut[0] += 1; statsOut[1] += 2
                        }
                    }
                }
            } else if (cos(relYaw) > -0.15f) {
                val fw = carW * 1.75f
                val fh = carW * 0.34f
                scope.drawOval(headLightBeam, Offset(cx - fw * 0.5f, groundY - fh * 0.9f), Size(fw, fh))
                statsOut[0] += 1; statsOut[1] += 2
            }
        }

        // Smooth animated DRS flap & brake rotor heat
        val drsOpen = stepSmooth(drsAnimMap, car.id, if (car.drsActive) 1f else 0f, 0.22f)
        val brakeHeat = stepSmooth(brakeHeatMap, car.id, if (car.isBraking) 1f else 0f, if (car.isBraking) 0.24f else 0.08f)

        renderCar3DProjected(
            scope = scope,
            teamId = car.teamId,
            primaryArgb = car.colorArgb,
            accentArgb = car.accentArgb,
            number = car.number,
            compoundArgb = car.tyreCompound.colorArgb,
            lod = lod,
            quality = quality,
            atm = atm,
            envSpecArgb = envSpecArgb,
            screenCenterX = cx,
            screenCenterY = groundY - 0.36f * carScale,
            scalePxPerMeter = carScale,
            camLocalX = localCamX,
            camLocalY = localCamY,
            camLocalZ = localCamZ,
            bodyPitch = car.bodyPitch,
            bodyRoll = car.bodyRoll,
            suspOffset = car.surfaceShake * 0.025f,
            steerAngle = car.steerAngle,
            wheelSpin = car.wheelSpin,
            speed = car.speed,
            drsOpen = drsOpen,
            brakeHeat = brakeHeat,
            isBraking = car.isBraking,
            boosting = car.boosting,
            wetness = wetness,
            timeSec = timeSec,
            statsOut = statsOut,
            usePerspective = false, // World position already scaled by SceneProjector
            helmetArgb = car.helmetColorArgb,
            exhaustFlash = car.exhaustFlash,
            exhaustIsBlue = car.exhaustIsBlue
        )
    }

    /**
     * Renders the full hero 3D car centered on the Garage Showroom turntable with true perspective,
     * floor reflection, drag-to-orbit angle, and live testable dynamics.
     */
    fun drawTurntableCar(
        scope: DrawScope,
        teamId: String,
        primaryArgb: Long,
        accentArgb: Long,
        number: Int,
        compoundArgb: Long,
        quality: GraphicsQuality,
        atm: AtmosphereProfile,
        envSpecArgb: Long,
        centerX: Float,
        centerY: Float,
        orbitYaw: Float,
        orbitPitch: Float,
        zoomDist: Float,
        steerAngle: Float,
        wheelSpin: Float,
        speed: Float,
        drsOpen: Float,
        brakeHeat: Float,
        isBraking: Boolean,
        rainBlink: Boolean,
        timeSec: Float,
        statsOut: IntArray,
        helmetArgb: Long = 0L,
        useShowroomMesh: Boolean = false,
        wireframe: Boolean = false
    ) {
        statsOut[0] = 0; statsOut[1] = 0
        val horiz = zoomDist * cos(orbitPitch)
        val camX = sin(orbitYaw) * horiz
        val camY = 0.45f + zoomDist * sin(orbitPitch)
        val camZ = cos(orbitYaw) * horiz
        val focal = min(scope.size.width, scope.size.height) * 0.92f
        val pxPerMeter = focal / max(3.0f, zoomDist)

        // Subtle studio turntable contact shadow
        scope.drawOval(
            Color(0xA6000000),
            Offset(centerX - pxPerMeter * 1.48f, centerY - pxPerMeter * 0.48f),
            Size(pxPerMeter * 2.96f, pxPerMeter * 1.15f)
        )
        scope.drawOval(
            Color(0xD8000000),
            Offset(centerX - pxPerMeter * 1.05f, centerY - pxPerMeter * 0.28f),
            Size(pxPerMeter * 2.10f, pxPerMeter * 0.68f)
        )
        statsOut[0] += 2; statsOut[1] += 4

        renderCar3DProjected(
            scope = scope,
            teamId = teamId,
            primaryArgb = primaryArgb,
            accentArgb = accentArgb,
            number = number,
            compoundArgb = compoundArgb,
            lod = if (useShowroomMesh) CarModel3D.LodLevel.LOD0_SHOWROOM else CarModel3D.LodLevel.LOD0_HERO,
            quality = quality,
            atm = atm,
            envSpecArgb = envSpecArgb,
            screenCenterX = centerX,
            screenCenterY = centerY,
            scalePxPerMeter = pxPerMeter,
            camLocalX = camX,
            camLocalY = camY,
            camLocalZ = camZ,
            bodyPitch = if (isBraking) -0.045f else 0f,
            bodyRoll = sin(steerAngle) * 0.04f,
            suspOffset = if (speed > 20f) sin(timeSec * 14f) * 0.008f else 0f,
            steerAngle = steerAngle,
            wheelSpin = wheelSpin,
            speed = speed,
            drsOpen = drsOpen,
            brakeHeat = brakeHeat,
            isBraking = isBraking,
            boosting = false,
            wetness = if (rainBlink) 0.8f else 0f,
            timeSec = timeSec,
            statsOut = statsOut,
            usePerspective = true,
            helmetArgb = helmetArgb,
            wireframe = wireframe
        )
    }

    private fun renderCar3DProjected(
        scope: DrawScope,
        teamId: String,
        primaryArgb: Long,
        accentArgb: Long,
        number: Int,
        compoundArgb: Long,
        lod: CarModel3D.LodLevel,
        quality: GraphicsQuality,
        atm: AtmosphereProfile,
        envSpecArgb: Long,
        screenCenterX: Float,
        screenCenterY: Float,
        scalePxPerMeter: Float,
        camLocalX: Float,
        camLocalY: Float,
        camLocalZ: Float,
        bodyPitch: Float,
        bodyRoll: Float,
        suspOffset: Float,
        steerAngle: Float,
        wheelSpin: Float,
        speed: Float,
        drsOpen: Float,
        brakeHeat: Float,
        isBraking: Boolean,
        boosting: Boolean,
        wetness: Float,
        timeSec: Float,
        statsOut: IntArray,
        usePerspective: Boolean,
        helmetArgb: Long = 0L,
        wireframe: Boolean = false,
        exhaustFlash: Float = 0f,
        exhaustIsBlue: Boolean = false
    ) {
        val meta = CarTextureAtlas.metaForTeam(teamId)
        val mesh = CarModel3D.meshFor(lod)
        val isShowroom = lod == CarModel3D.LodLevel.LOD0_SHOWROOM
        val isHeroOrShowroom = isShowroom || lod == CarModel3D.LodLevel.LOD0_HERO
        val buf = if (isShowroom) showroomBuf else trackBuf
        val highTier = quality == GraphicsQuality.HIGH || quality == GraphicsQuality.ULTRA
        val carbonShader = if (highTier && lod == CarModel3D.LodLevel.LOD0_HERO) CarTextureAtlas.getCarbonShader() else null

        // Build orthonormal camera basis pointing from camLocal -> car center (0, 0.36, 0)
        val targetY = 0.36f
        val fxRaw = -camLocalX
        val fyRaw = targetY - camLocalY
        val fzRaw = -camLocalZ
        val fLen = max(1e-4f, sqrt(fxRaw * fxRaw + fyRaw * fyRaw + fzRaw * fzRaw))
        val fx = fxRaw / fLen; val fy = fyRaw / fLen; val fz = fzRaw / fLen

        // Left-handed camera basis matching SceneProjector (+X right, +Y up, +Z forward)
        val rxRaw = fz
        val rzRaw = -fx
        val rLen = max(1e-4f, sqrt(rxRaw * rxRaw + rzRaw * rzRaw))
        val rx = rxRaw / rLen; val rz = rzRaw / rLen
        // Up = forward x right
        val ux = fy * rz
        val uy = fz * rx - fx * rz
        val uz = -fy * rx

        // Sprung body pitch/roll visual transform
        val cp = cos(bodyPitch * 0.14f); val sp = sin(bodyPitch * 0.14f)
        val cr = cos(bodyRoll * 0.18f); val sr = sin(bodyRoll * 0.18f)
        val drsAngle = drsOpen * 0.68f
        val cd = cos(drsAngle); val sd = sin(drsAngle)

        // Normalized sun direction for Lambert + specular highlights
        val slx = atm.shadowDirX.coerceIn(-0.9f, 0.9f)
        val sly = (1f - atm.sunPosY * 0.55f).coerceIn(0.32f, 0.96f)
        val slz = 0.42f
        val sLen = sqrt(slx * slx + sly * sly + slz * slz)
        val sunX = slx / sLen; val sunY = sly / sLen; val sunZ = slz / sLen

        val rainBlink = wetness > 0.25f && ((timeSec * 6f).toInt() % 2 == 0)
        var drawCount = 0

        fun emitQuad(
            ax: Float, ay: Float, az: Float,
            bx: Float, by: Float, bz: Float,
            cx: Float, cy: Float, cz: Float,
            dx: Float, dy: Float, dz: Float,
            nx: Float, ny: Float, nz: Float,
            mat: CarModel3D.PartMat,
            ao: Float,
            baseArgb: Long,
            sideSign: Int = 0
        ) {
            if (drawCount >= buf.capacity) return

            // Backface cull relative to camera vector
            val midX = (ax + bx + cx + dx) * 0.25f
            val midY = (ay + by + cy + dy) * 0.25f
            val midZ = (az + bz + cz + dz) * 0.25f
            val vx = camLocalX - midX; val vy = camLocalY - midY; val vz = camLocalZ - midZ
            if (nx * vx + ny * vy + nz * vz < -0.06f && mat != CarModel3D.PartMat.SUSPENSION && mat != CarModel3D.PartMat.DRS_FLAP) {
                return
            }

            // Camera-space Z depth for painter sorting
            val cz0 = (ax - camLocalX) * fx + (ay - camLocalY) * fy + (az - camLocalZ) * fz
            val cz1 = (bx - camLocalX) * fx + (by - camLocalY) * fy + (bz - camLocalZ) * fz
            val cz2 = (cx - camLocalX) * fx + (cy - camLocalY) * fy + (cz - camLocalZ) * fz
            val cz3 = (dx - camLocalX) * fx + (dy - camLocalY) * fy + (dz - camLocalZ) * fz
            val depth = (cz0 + cz1 + cz2 + cz3) * 0.25f
            if (depth <= 0.1f) return

            val refDist = fLen
            val p0 = if (usePerspective) refDist / max(0.3f, cz0) else 1f
            val p1 = if (usePerspective) refDist / max(0.3f, cz1) else 1f
            val p2 = if (usePerspective) refDist / max(0.3f, cz2) else 1f
            val p3 = if (usePerspective) refDist / max(0.3f, cz3) else 1f

            buf.px0[drawCount] = screenCenterX + ((ax * rx + az * rz) * scalePxPerMeter * p0)
            buf.py0[drawCount] = screenCenterY - ((ax * ux + (ay - targetY) * uy + az * uz) * scalePxPerMeter * p0)
            buf.px1[drawCount] = screenCenterX + ((bx * rx + bz * rz) * scalePxPerMeter * p1)
            buf.py1[drawCount] = screenCenterY - ((bx * ux + (by - targetY) * uy + bz * uz) * scalePxPerMeter * p1)
            buf.px2[drawCount] = screenCenterX + ((cx * rx + cz * rz) * scalePxPerMeter * p2)
            buf.py2[drawCount] = screenCenterY - ((cx * ux + (cy - targetY) * uy + cz * uz) * scalePxPerMeter * p2)
            buf.px3[drawCount] = screenCenterX + ((dx * rx + dz * rz) * scalePxPerMeter * p3)
            buf.py3[drawCount] = screenCenterY - ((dx * ux + (dy - targetY) * uy + dz * uz) * scalePxPerMeter * p3)

            // Hemisphere + directional sun Lambert + baked AO
            val ndotl = max(0f, nx * sunX + ny * sunY + nz * sunZ)
            val hemi = 0.56f + ny * 0.24f
            val lit = ((hemi * 0.62f + ndotl * 0.58f) * ao).coerceIn(0.22f, 1.24f)

            var shaded = shadeColor(baseArgb, lit)
            // Glossy clearcoat paint, helmet & reflective visor env highlights
            if (mat == CarModel3D.PartMat.PAINT || mat == CarModel3D.PartMat.HELMET || mat == CarModel3D.PartMat.VISOR || mat == CarModel3D.PartMat.SPONSOR_PANEL) {
                val viewLen = max(1e-4f, sqrt(vx * vx + vy * vy + vz * vz))
                val hx = (sunX + vx / viewLen); val hy = (sunY + vy / viewLen); val hz = (sunZ + vz / viewLen)
                val hLen = max(1e-4f, sqrt(hx * hx + hy * hy + hz * hz))
                val specPow = max(0f, (nx * hx + ny * hy + nz * hz) / hLen)
                val specAmt = when {
                    mat == CarModel3D.PartMat.VISOR -> {
                        val vSpec = specPow * specPow * specPow
                        (vSpec * 0.72f + (if (ny > 0.1f) 0.28f else 0.10f)).coerceIn(0.08f, 0.85f)
                    }
                    highTier -> {
                        val tight = specPow * specPow * specPow * specPow * specPow
                        (tight * 0.58f + (if (ny > 0.42f) 0.20f else 0.04f)).coerceIn(0f, 0.60f)
                    }
                    else -> (specPow * specPow * 0.24f).coerceIn(0f, 0.26f)
                }
                if (specAmt > 0.02f) {
                    shaded = SkyEnvironmentCache.lerpArgb(shaded, envSpecArgb, specAmt)
                }
            }

            buf.fDepth[drawCount] = depth
            buf.fColor[drawCount] = shaded
            buf.fMat[drawCount] = mat.ordinal
            buf.fSide[drawCount] = sideSign
            buf.sortIdx[drawCount] = drawCount
            drawCount++
        }

        // ---- 1. Project car body / aero mesh ----
        for (face in mesh.faces) {
            var x0 = face.x0; var y0 = face.y0; var z0 = face.z0
            var x1 = face.x1; var y1 = face.y1; var z1 = face.z1
            var x2 = face.x2; var y2 = face.y2; var z2 = face.z2
            var x3 = face.x3; var y3 = face.y3; var z3 = face.z3
            var nx = face.nx; var ny = face.ny; var nz = face.nz

            // Smooth DRS upper flap rotation around hinge
            if (face.dynGroup == 1 && drsOpen > 0.01f) {
                val py = CarModel3D.DRS_PIVOT_Y; val pz = CarModel3D.DRS_PIVOT_Z
                val dy0 = y0 - py; val dz0 = z0 - pz; y0 = py + dy0 * cd - dz0 * sd; z0 = pz + dy0 * sd + dz0 * cd
                val dy1 = y1 - py; val dz1 = z1 - pz; y1 = py + dy1 * cd - dz1 * sd; z1 = pz + dy1 * sd + dz1 * cd
                val dy2 = y2 - py; val dz2 = z2 - pz; y2 = py + dy2 * cd - dz2 * sd; z2 = pz + dy2 * sd + dz2 * cd
                val dy3 = y3 - py; val dz3 = z3 - pz; y3 = py + dy3 * cd - dz3 * sd; z3 = pz + dy3 * sd + dz3 * cd
                val nny = ny * cd - nz * sd; val nnz = ny * sd + nz * cd
                ny = nny; nz = nnz
            }

            // Sprung chassis pitch, roll & suspension heave
            val heave = suspOffset + 0.0f
            y0 += heave; y1 += heave; y2 += heave; y3 += heave
            if (abs(bodyPitch) > 0.005f || abs(bodyRoll) > 0.005f) {
                val ty0 = y0 - 0.30f; y0 = 0.30f + ty0 * cp - z0 * sp; z0 = ty0 * sp + z0 * cp
                val ty1 = y1 - 0.30f; y1 = 0.30f + ty1 * cp - z1 * sp; z1 = ty1 * sp + z1 * cp
                val ty2 = y2 - 0.30f; y2 = 0.30f + ty2 * cp - z2 * sp; z2 = ty2 * sp + z2 * cp
                val ty3 = y3 - 0.30f; y3 = 0.30f + ty3 * cp - z3 * sp; z3 = ty3 * sp + z3 * cp
                val tx0 = x0; x0 = tx0 * cr - (y0 - 0.30f) * sr; y0 = 0.30f + tx0 * sr + (y0 - 0.30f) * cr
                val tx1 = x1; x1 = tx1 * cr - (y1 - 0.30f) * sr; y1 = 0.30f + tx1 * sr + (y1 - 0.30f) * cr
                val tx2 = x2; x2 = tx2 * cr - (y2 - 0.30f) * sr; y2 = 0.30f + tx2 * sr + (y2 - 0.30f) * cr
                val tx3 = x3; x3 = tx3 * cr - (y3 - 0.30f) * sr; y3 = 0.30f + tx3 * sr + (y3 - 0.30f) * cr
            }

            val baseCol = when (face.mat) {
                CarModel3D.PartMat.PAINT, CarModel3D.PartMat.SPONSOR_PANEL -> primaryArgb
                CarModel3D.PartMat.ACCENT, CarModel3D.PartMat.NUMBER_PANEL -> accentArgb
                CarModel3D.PartMat.CARBON, CarModel3D.PartMat.SUSPENSION -> 0xFF1A202CL
                CarModel3D.PartMat.MATTE_DARK -> 0xFF0E1117L
                CarModel3D.PartMat.HELMET -> if (helmetArgb != 0L) helmetArgb else meta.helmetArgb
                CarModel3D.PartMat.VISOR -> 0xFF0B1220L
                CarModel3D.PartMat.DRS_FLAP -> if (drsOpen > 0.35f) 0xFF00E5FFL else accentArgb
                CarModel3D.PartMat.EXHAUST -> 0xFF475569L
                CarModel3D.PartMat.RAIN_LIGHT -> when {
                    isBraking -> 0xFFFF1E1EL
                    rainBlink -> 0xFFFF3B30L
                    atm.floodlightsOn -> 0xEEFF2A2AL
                    else -> 0xFF660000L
                }
                CarModel3D.PartMat.RIM_ALLOY -> 0xFF94A3B8L
                CarModel3D.PartMat.BRAKE_DISC -> if (brakeHeat > 0.12f) {
                    SkyEnvironmentCache.lerpArgb(0xFF64748BL, 0xFFFF5A1FL, brakeHeat.coerceIn(0f, 1f))
                } else 0xFF64748BL
                CarModel3D.PartMat.BRAKE_CALIPER -> 0xFFDC2626L
                else -> 0xFF141820L
            }

            val sideSign = if (face.nx > 0.3f) 1 else if (face.nx < -0.3f) -1 else 0
            emitQuad(x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3, nx, ny, nz, face.mat, face.ao, baseCol, sideSign)
        }

        // ---- 2. Project 4 spinning/steering 3D wheels ----
        val segs = when (lod) {
            CarModel3D.LodLevel.LOD0_SHOWROOM -> 20
            CarModel3D.LodLevel.LOD0_HERO -> 12
            CarModel3D.LodLevel.LOD1_MID -> 8
            CarModel3D.LodLevel.LOD2_FAR -> 4
        }
        val wheelBlur = (speed / 18f).coerceIn(0f, 1f)
        val spinAngle = wheelSpin * 2.5f

        for (wi in 0 until 4) {
            val wcx = wheelCentersX[wi]
            val wcy = wheelR[wi]
            val wcz = wheelCentersZ[wi]
            val r = wheelR[wi]
            val hw = wheelW[wi] * 0.5f
            val isFront = wi < 2
            val steer = if (isFront) steerAngle else 0f
            val cs = cos(steer); val ss = sin(steer)

            val stepAngle = (2.0 * PI / segs).toFloat()
            for (si in 0 until segs) {
                val a0 = si * stepAngle + spinAngle * (1f - wheelBlur * 0.7f)
                val a1 = a0 + stepAngle
                val c0 = cos(a0); val s0 = sin(a0)
                val c1 = cos(a1); val s1 = sin(a1)
                val lx0 = -hw; val lx1 = hw
                val dz0 = c0 * r; val dy0 = s0 * r
                val dz1 = c1 * r; val dy1 = s1 * r

                val x0 = wcx + lx0 * cs - dz0 * ss; val z0 = wcz + lx0 * ss + dz0 * cs
                val x1 = wcx + lx1 * cs - dz0 * ss; val z1 = wcz + lx1 * ss + dz0 * cs
                val x2 = wcx + lx1 * cs - dz1 * ss; val z2 = wcz + lx1 * ss + dz1 * cs
                val x3 = wcx + lx0 * cs - dz1 * ss; val z3 = wcz + lx0 * ss + dz1 * cs
                val nmMid = a0 + stepAngle * 0.5f
                val ny = sin(nmMid); val nzl = cos(nmMid)
                val nx = -nzl * ss; val nz = nzl * cs
                val treadAo = (0.48f + (ny + 1f) * 0.26f).coerceIn(0.36f, 0.98f)
                emitQuad(x0, wcy + dy0, z0, x1, wcy + dy0, z1, x2, wcy + dy1, z2, x3, wcy + dy1, z3, nx, ny, nz, CarModel3D.PartMat.TYRE_RUBBER, treadAo, 0xFF151922L)
            }
        }

        // ---- 3. Sort back-to-front (O(n log n) QuickSort for dense Showroom mesh, insertion for lean track) ----
        if (drawCount > 512) {
            quickSortDesc(buf.sortIdx, buf.fDepth, 0, drawCount - 1)
        } else {
            for (i in 1 until drawCount) {
                val keyIdx = buf.sortIdx[i]
                val keyDepth = buf.fDepth[keyIdx]
                var j = i - 1
                while (j >= 0 && buf.fDepth[buf.sortIdx[j]] < keyDepth) {
                    buf.sortIdx[j + 1] = buf.sortIdx[j]
                    j--
                }
                buf.sortIdx[j + 1] = keyIdx
            }
        }

        // ---- 4. Paint sorted quads (with optional wireframe inspection stroke) ----
        with(scope) {
            for (k in 0 until drawCount) {
                val i = buf.sortIdx[k]
                val matOrd = buf.fMat[i]
                val matCol = Color(buf.fColor[i])
                quadPath.reset()
                quadPath.moveTo(buf.px0[i], buf.py0[i])
                quadPath.lineTo(buf.px1[i], buf.py1[i])
                quadPath.lineTo(buf.px2[i], buf.py2[i])
                quadPath.lineTo(buf.px3[i], buf.py3[i])
                quadPath.close()

                // Apply procedural 512x512 twill carbon weave shader on HIGH/ULTRA track hero carbon aero
                if (carbonShader != null && (matOrd == CarModel3D.PartMat.CARBON.ordinal || matOrd == CarModel3D.PartMat.SUSPENSION.ordinal)) {
                    carbonAndroidPath.reset()
                    carbonAndroidPath.moveTo(buf.px0[i], buf.py0[i])
                    carbonAndroidPath.lineTo(buf.px1[i], buf.py1[i])
                    carbonAndroidPath.lineTo(buf.px2[i], buf.py2[i])
                    carbonAndroidPath.lineTo(buf.px3[i], buf.py3[i])
                    carbonAndroidPath.close()
                    carbonFillPaint.shader = carbonShader
                    carbonFillPaint.alpha = 235
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.drawPath(carbonAndroidPath, carbonFillPaint)
                    }
                    drawPath(quadPath, matCol.copy(alpha = 0.45f))
                } else {
                    drawPath(quadPath, matCol)
                }

                if (wireframe) {
                    drawPath(quadPath, wireColor, style = wireStroke)
                }

                // Crisp fictional sponsor wordmark on hero/showroom sidepod panel & race number on nose deck
                if (isHeroOrShowroom && scalePxPerMeter > 22f) {
                    if (matOrd == CarModel3D.PartMat.SPONSOR_PANEL.ordinal) {
                        val mx = (buf.px0[i] + buf.px1[i] + buf.px2[i] + buf.px3[i]) * 0.25f
                        val my = (buf.py0[i] + buf.py1[i] + buf.py2[i] + buf.py3[i]) * 0.25f
                        val segW = abs(buf.px1[i] - buf.px0[i])
                        if (segW > 24f) {
                            sponsorPaint.textSize = (segW * 0.22f).coerceIn(7f, 24f)
                            sponsorPaint.color = contrastPaintColor(primaryArgb)
                            drawIntoCanvas { canvas ->
                                canvas.nativeCanvas.drawText(meta.sponsorMain, mx, my + sponsorPaint.textSize * 0.35f, sponsorPaint)
                            }
                        }
                    } else if (matOrd == CarModel3D.PartMat.NUMBER_PANEL.ordinal) {
                        val mx = (buf.px0[i] + buf.px1[i] + buf.px2[i] + buf.px3[i]) * 0.25f
                        val my = (buf.py0[i] + buf.py1[i] + buf.py2[i] + buf.py3[i]) * 0.25f
                        numberPaint.textSize = (scalePxPerMeter * 0.16f).coerceIn(7f, 24f)
                        numberPaint.color = contrastPaintColor(accentArgb)
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.drawText(numberLabel(number), mx, my + numberPaint.textSize * 0.35f, numberPaint)
                        }
                    }
                }
            }

            // ---- 5. Draw wheel sidewalls, compound colour ring, spinning spokes/blur disc & glowing brake discs ----
            for (wi in 0 until 4) {
                val wcx = wheelCentersX[wi]
                val wcy = wheelR[wi]
                val wcz = wheelCentersZ[wi]
                val r = wheelR[wi]
                val hw = wheelW[wi] * 0.5f
                val sideSign = if (wcx >= 0f) 1f else -1f
                val isFront = wi < 2
                val steer = if (isFront) steerAngle else 0f
                val cs = cos(steer); val ss = sin(steer)

                // Outer & inner wheel hub centers
                val ox = wcx + sideSign * hw * cs; val oz = wcz + sideSign * hw * ss
                val ix = wcx - sideSign * hw * cs; val iz = wcz - sideSign * hw * ss

                // Check facing of outer sidewall
                val snx = sideSign * cs; val snz = sideSign * ss
                val facingOuter = (snx * (camLocalX - ox) + snz * (camLocalZ - oz)) > 0f
                val showX = if (facingOuter) ox else ix
                val showZ = if (facingOuter) oz else iz

                val dzHub = (showX - camLocalX) * fx + (wcy - camLocalY) * fy + (showZ - camLocalZ) * fz
                if (dzHub > 0.1f) {
                    val pH = if (usePerspective) fLen / max(0.3f, dzHub) else 1f
                    val hx = screenCenterX + ((showX * rx + showZ * rz) * scalePxPerMeter * pH)
                    val hy = screenCenterY - ((showX * ux + (wcy - targetY) * uy + showZ * uz) * scalePxPerMeter * pH)
                    val rPx = r * scalePxPerMeter * pH
                    val squash = (abs(snx * fx + snz * fz)).coerceIn(0.28f, 1.0f)
                    val ellipseW = rPx * 2f * squash
                    val ellipseH = rPx * 2f

                    // Sidewall disc
                    drawOval(Color(0xFF13171F), Offset(hx - ellipseW * 0.5f, hy - ellipseH * 0.5f), Size(ellipseW, ellipseH))
                    // Compound colour ring (Red Slick / Green Inter)
                    val ringScale = 0.78f
                    drawOval(
                        Color(compoundArgb),
                        Offset(hx - ellipseW * ringScale * 0.5f, hy - ellipseH * ringScale * 0.5f),
                        Size(ellipseW * ringScale, ellipseH * ringScale),
                        style = Stroke(width = (rPx * 0.10f).coerceAtLeast(1.4f))
                    )
                    // Alloy rim — swaps from crisp spokes to blurred disc at high speed
                    val rimScale = 0.54f
                    drawOval(Color(0xFF2B323E), Offset(hx - ellipseW * rimScale * 0.5f, hy - ellipseH * rimScale * 0.5f), Size(ellipseW * rimScale, ellipseH * rimScale))
                    if (brakeHeat > 0.08f) {
                        val bR = rPx * 0.42f
                        drawOval(
                            brakeGlowOuter.copy(alpha = (brakeHeat * 0.85f).coerceIn(0f, 0.9f)),
                            Offset(hx - ellipseW * 0.42f * 0.5f, hy - bR),
                            Size(ellipseW * 0.42f, bR * 2f)
                        )
                        drawOval(
                            brakeGlowCore.copy(alpha = (brakeHeat * 0.92f).coerceIn(0f, 0.95f)),
                            Offset(hx - ellipseW * 0.22f * 0.5f, hy - bR * 0.52f),
                            Size(ellipseW * 0.22f, bR * 1.04f)
                        )
                        statsOut[0] += 2; statsOut[1] += 4
                    }
                    if (wheelBlur < 0.72f && rPx > 7f) {
                        val spokeAlpha = (1f - wheelBlur * 0.85f).coerceIn(0.15f, 1f)
                        for (sp in 0 until 5) {
                            val ang = spinAngle + sp * (2f * PI.toFloat() / 5f)
                            val ex = hx + cos(ang) * ellipseW * rimScale * 0.44f
                            val ey = hy + sin(ang) * ellipseH * rimScale * 0.44f
                            drawLine(Color(0xFFCBD5E1).copy(alpha = spokeAlpha), Offset(hx, hy), Offset(ex, ey), strokeWidth = (rPx * 0.07f).coerceAtLeast(1f))
                        }
                    } else if (rPx > 7f) {
                        drawOval(
                            Color(0x66CBD5E1),
                            Offset(hx - ellipseW * 0.42f * 0.5f, hy - ellipseH * 0.42f * 0.5f),
                            Size(ellipseW * 0.42f, ellipseH * 0.42f),
                            style = Stroke(width = (rPx * 0.14f).coerceAtLeast(1.6f))
                        )
                    }
                    // Curved sidewall lettering ticks & "APEX ZERO" badge on hero/showroom cars
                    if (isHeroOrShowroom && rPx > 14f) {
                        val tickCol = Color(0x99FFFFFF)
                        val t0 = spinAngle + 0.4f
                        val t1 = spinAngle + PI.toFloat() + 0.4f
                        drawCircle(tickCol, radius = (rPx * 0.055f).coerceAtLeast(1.2f), center = Offset(hx + cos(t0) * ellipseW * 0.44f, hy + sin(t0) * ellipseH * 0.44f))
                        drawCircle(tickCol, radius = (rPx * 0.055f).coerceAtLeast(1.2f), center = Offset(hx + cos(t1) * ellipseW * 0.44f, hy + sin(t1) * ellipseH * 0.44f))
                        if (rPx > 26f && wheelBlur < 0.55f && squash > 0.45f) {
                            sidewallTextPaint.textSize = (rPx * 0.16f).coerceIn(6f, 13f)
                            drawIntoCanvas { canvas ->
                                canvas.nativeCanvas.drawText("APEX", hx, hy - ellipseH * 0.36f, sidewallTextPaint)
                                canvas.nativeCanvas.drawText("ZERO", hx, hy + ellipseH * 0.43f, sidewallTextPaint)
                            }
                        }
                    }
                    // Subtle heat shimmer glow over hard-braking hubs
                    if (brakeHeat > 0.55f && highTier && rPx > 14f) {
                        drawOval(
                            Color(0x28FF8A2B),
                            Offset(hx - ellipseW * 0.52f, hy - ellipseH * 0.58f),
                            Size(ellipseW * 1.04f, ellipseH * 1.16f)
                        )
                    }
                    statsOut[0] += 4; statsOut[1] += 10
                }
            }

            // ---- 6. Rear rain light / brake light bloom, ERS boost flame & shift backfire cone ----
            val tailZ = -2.64f
            val dzTail = (0f - camLocalX) * fx + (0.25f - camLocalY) * fy + (tailZ - camLocalZ) * fz
            if (dzTail > 0.1f && camLocalZ < 0.8f) {
                val pT = if (usePerspective) fLen / max(0.3f, dzTail) else 1f
                val tx = screenCenterX + ((tailZ * rz) * scalePxPerMeter * pT)
                val ty = screenCenterY - (((0.25f - targetY) * uy + tailZ * uz) * scalePxPerMeter * pT)
                if (boosting) {
                    val fl = scalePxPerMeter * pT * 0.34f
                    drawCircle(Color(0x8800E5FF), radius = fl, center = Offset(tx, ty))
                    drawCircle(Color(0xEEFFFFFF), radius = fl * 0.42f, center = Offset(tx, ty))
                    statsOut[0] += 2; statsOut[1] += 4
                }
                if (exhaustFlash > 0.04f) {
                    val exZ0 = -2.56f
                    val exZ1 = exZ0 - (0.38f + exhaustFlash * 0.72f)
                    val dzEx0 = (0f - camLocalX) * fx + (0.31f - camLocalY) * fy + (exZ0 - camLocalZ) * fz
                    val dzEx1 = (0f - camLocalX) * fx + (0.32f - camLocalY) * fy + (exZ1 - camLocalZ) * fz
                    if (dzEx0 > 0.1f && dzEx1 > 0.1f) {
                        val p0 = if (usePerspective) fLen / max(0.3f, dzEx0) else 1f
                        val p1 = if (usePerspective) fLen / max(0.3f, dzEx1) else 1f
                        val sx0 = screenCenterX + ((exZ0 * rz) * scalePxPerMeter * p0)
                        val sy0 = screenCenterY - (((0.31f - targetY) * uy + exZ0 * uz) * scalePxPerMeter * p0)
                        val sx1 = screenCenterX + ((exZ1 * rz) * scalePxPerMeter * p1)
                        val sy1 = screenCenterY - (((0.32f - targetY) * uy + exZ1 * uz) * scalePxPerMeter * p1)
                        val coreR = scalePxPerMeter * p0 * (0.16f + exhaustFlash * 0.18f)
                        val outerCol = if (exhaustIsBlue) Color(0xFF0EA5E9) else Color(0xFFFF4500)
                        val midCol = if (exhaustIsBlue) Color(0xFF38BDF8) else Color(0xFFFFB000)
                        if (quality.postFxEnabled) {
                            drawCircle(outerCol.copy(alpha = exhaustFlash * 0.34f), radius = coreR * 2.2f, center = Offset(sx0, sy0))
                            statsOut[0] += 1; statsOut[1] += 2
                        }
                        drawLine(outerCol.copy(alpha = exhaustFlash * 0.80f), Offset(sx0, sy0), Offset(sx1, sy1), strokeWidth = (coreR * 1.45f).coerceIn(2f, 24f))
                        drawLine(midCol.copy(alpha = exhaustFlash * 0.92f), Offset(sx0, sy0), Offset((sx0 + sx1) * 0.5f, (sy0 + sy1) * 0.5f), strokeWidth = (coreR * 0.95f).coerceIn(1.5f, 16f))
                        drawCircle(Color(0xFFFFFFFF).copy(alpha = exhaustFlash * 0.96f), radius = coreR * 0.52f, center = Offset(sx0, sy0))
                        statsOut[0] += 3; statsOut[1] += 6
                    }
                }
                if (isBraking || rainBlink || atm.floodlightsOn) {
                    val glowR = scalePxPerMeter * pT * (if (isBraking) 0.24f else 0.15f)
                    if (quality.postFxEnabled) {
                        drawCircle(
                            Color(0x2EFF1E1E),
                            radius = glowR * 1.85f,
                            center = Offset(tx, ty)
                        )
                        statsOut[0] += 1; statsOut[1] += 2
                    }
                    drawCircle(
                        if (isBraking || rainBlink) Color(0x70FF1E1E) else Color(0x48FF2A2A),
                        radius = glowR,
                        center = Offset(tx, ty)
                    )
                    statsOut[0] += 1; statsOut[1] += 2
                }
            }
        }

        // Add logical mesh stats so the triple-tap debug overlay accurately tracks LOD0/LOD1/LOD2
        statsOut[0] += drawCount
        statsOut[1] += mesh.triangleCount
    }

    private fun drawCarShadow(
        scope: DrawScope,
        cx: Float,
        groundY: Float,
        carW: Float,
        atm: AtmosphereProfile,
        quality: GraphicsQuality,
        isPlayer: Boolean,
        statsOut: IntArray
    ) {
        val carH = carW * 0.52f
        val isRealShadowTier = quality == GraphicsQuality.HIGH || quality == GraphicsQuality.ULTRA
        val rawOffX = atm.shadowDirX * carW * 0.36f
        val shadowOffX = if (isRealShadowTier && isPlayer) ((rawOffX * 0.5f).toInt() * 2f) else rawOffX
        if (!isRealShadowTier || quality.shadowMode == 0) {
            scope.drawOval(Color(0x96000000), Offset(cx - carW * 0.62f, groundY - carH * 0.16f), Size(carW * 1.24f, carH * 0.36f))
            statsOut[0] += 1; statsOut[1] += 2
        } else {
            scope.drawOval(
                Color(0xFF000000).copy(alpha = atm.shadowAlpha * 0.44f),
                Offset(cx - carW * 0.74f + shadowOffX, groundY - carH * 0.18f),
                Size(carW * 1.48f, carH * 0.44f)
            )
            scope.drawOval(
                Color(0xFF000000).copy(alpha = atm.shadowAlpha * 0.88f),
                Offset(cx - carW * 0.56f + shadowOffX * 0.32f, groundY - carH * 0.13f),
                Size(carW * 1.12f, carH * 0.30f)
            )
            statsOut[0] += 2; statsOut[1] += 4
        }
    }

    private fun quickSortDesc(idx: IntArray, depths: FloatArray, low: Int, high: Int) {
        var l = low
        var h = high
        val pivot = depths[idx[(low + high) ushr 1]]
        while (l <= h) {
            while (depths[idx[l]] > pivot) l++
            while (depths[idx[h]] < pivot) h--
            if (l <= h) {
                val tmp = idx[l]
                idx[l] = idx[h]
                idx[h] = tmp
                l++
                h--
            }
        }
        if (low < h) quickSortDesc(idx, depths, low, h)
        if (l < high) quickSortDesc(idx, depths, l, high)
    }

    private fun stepSmooth(map: HashMap<String, Float>, key: String, target: Float, rate: Float): Float {
        val cur = map[key] ?: target
        val next = cur + (target - cur) * rate
        map[key] = next
        return next
    }

    private fun shadeColor(argb: Long, lit: Float): Long {
        val a = (argb ushr 24) and 0xFF
        val r = (((argb ushr 16) and 0xFF) * lit).toLong().coerceIn(0, 255)
        val g = (((argb ushr 8) and 0xFF) * lit).toLong().coerceIn(0, 255)
        val b = ((argb and 0xFF) * lit).toLong().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun contrastPaintColor(bgArgb: Long): Int {
        val r = (bgArgb ushr 16) and 0xFF
        val g = (bgArgb ushr 8) and 0xFF
        val b = bgArgb and 0xFF
        val lum = r * 0.299f + g * 0.587f + b * 0.114f
        return if (lum > 165f) 0xFF0F172A.toInt() else 0xFFFFFFFF.toInt()
    }

    fun drawCockpitBonnet(scope: DrawScope, car: Vehicle) {
        val w = scope.size.width; val h = scope.size.height
        val team = Color(car.colorArgb)
        val accent = Color(car.accentArgb)
        val steerPx = car.steerAngle * w * 0.08f
        if (cachedBonnetHeight != h || cachedBonnetBrush == null) {
            cachedBonnetHeight = h
            cachedBonnetBrush = Brush.verticalGradient(listOf(Color(0x64FFFFFF), Color.Transparent), h * 0.72f, h)
        }
        val gloss = cachedBonnetBrush!!

        with(scope) {
            // Front wing endplates glimpsed at steering extremes
            leftWingPath.reset()
            leftWingPath.moveTo(w * 0.06f - steerPx * 0.3f, h * 0.94f)
            leftWingPath.lineTo(w * 0.28f - steerPx * 0.2f, h * 0.89f)
            leftWingPath.lineTo(w * 0.28f - steerPx * 0.2f, h)
            leftWingPath.lineTo(w * 0.04f - steerPx * 0.3f, h)
            leftWingPath.close()
            drawPath(leftWingPath, carbonDark)

            rightWingPath.reset()
            rightWingPath.moveTo(w * 0.94f - steerPx * 0.3f, h * 0.94f)
            rightWingPath.lineTo(w * 0.72f - steerPx * 0.2f, h * 0.89f)
            rightWingPath.lineTo(w * 0.72f - steerPx * 0.2f, h)
            rightWingPath.lineTo(w * 0.96f - steerPx * 0.3f, h)
            rightWingPath.close()
            drawPath(rightWingPath, carbonDark)

            // Front wishbone suspension arms linking nose to turning tyres
            val wishW = (w * 0.008f).coerceAtLeast(3f)
            drawLine(carbonWeave, Offset(w * 0.42f, h * 0.86f), Offset(w * 0.21f - steerPx * 0.1f, h * 0.84f), wishW)
            drawLine(carbonWeave, Offset(w * 0.58f, h * 0.86f), Offset(w * 0.79f - steerPx * 0.1f, h * 0.84f), wishW)

            // Sculpted nose cone with livery stripe & clearcoat highlight
            nosePath.reset()
            nosePath.moveTo(w * 0.35f - steerPx * 0.2f, h)
            nosePath.lineTo(w * 0.44f - steerPx * 0.1f, h * 0.73f)
            nosePath.lineTo(w * 0.56f - steerPx * 0.1f, h * 0.73f)
            nosePath.lineTo(w * 0.65f - steerPx * 0.2f, h)
            nosePath.close()
            drawPath(nosePath, team)
            drawPath(nosePath, gloss)
            drawLine(accent, Offset(w * 0.5f - steerPx * 0.1f, h * 0.74f), Offset(w * 0.5f - steerPx * 0.18f, h), strokeWidth = w * 0.018f)

            // Nose race number decal
            numberPaint.textSize = (h * 0.048f).coerceIn(10f, 24f)
            numberPaint.color = contrastPaintColor(car.colorArgb)
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawText(numberLabel(car.number), w * 0.5f - steerPx * 0.13f, h * 0.86f, numberPaint)
            }

            // Turning front tyres with live compound ring (red Slick / green Inter)
            val frontCompound = Color(car.tyreCompound.colorArgb)
            val tw = w * 0.115f; val th = h * 0.16f
            rotate(car.steerAngle * 18f, pivot = Offset(w * 0.18f, h * 0.85f)) {
                drawRoundRect(tyreRubber, Offset(w * 0.18f - tw * 0.5f, h * 0.85f - th * 0.5f), Size(tw, th), CornerRadius(12f))
                drawRect(frontCompound, Offset(w * 0.18f + tw * 0.34f, h * 0.85f - th * 0.38f), Size(4f, th * 0.76f))
            }
            rotate(car.steerAngle * 18f, pivot = Offset(w * 0.82f, h * 0.85f)) {
                drawRoundRect(tyreRubber, Offset(w * 0.82f - tw * 0.5f, h * 0.85f - th * 0.5f), Size(tw, th), CornerRadius(12f))
                drawRect(frontCompound, Offset(w * 0.82f - tw * 0.38f, h * 0.85f - th * 0.38f), Size(4f, th * 0.76f))
            }

            // Cockpit side mirrors
            drawRoundRect(team, Offset(w * 0.22f, h * 0.62f), Size(w * 0.07f, h * 0.04f), CornerRadius(6f))
            drawRoundRect(team, Offset(w * 0.71f, h * 0.62f), Size(w * 0.07f, h * 0.04f), CornerRadius(6f))

            // Carbon Halo arch & center pillar
            haloPath.reset()
            haloPath.moveTo(0f, h * 0.65f)
            haloPath.cubicTo(w * 0.22f, h * 0.29f, w * 0.78f, h * 0.29f, w, h * 0.65f)
            drawPath(haloPath, carbonDark, style = Stroke(w * 0.044f))
            drawPath(haloPath, carbonWeave, style = Stroke(w * 0.012f))
            drawLine(carbonDark, Offset(w * 0.5f, h * 0.35f), Offset(w * 0.5f, h * 0.84f), strokeWidth = w * 0.034f)
        }
    }
}
