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

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val carbonFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val nativeQuadPath = android.graphics.Path()
    private val carbonAndroidPath = android.graphics.Path()
    private val wireAndroidPath = android.graphics.Path()
    private val wheelRect = android.graphics.RectF()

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
        val fColor = IntArray(cap)
        val fMat = IntArray(cap)
        val fSide = IntArray(cap)
        val sortIdx = IntArray(cap)
        val capacity = cap
    }

    private const val MAX_TRACK_FACES = 2400
    private const val MAX_SHOWROOM_FACES = 10500
    private val trackBuf = RenderBuf(MAX_TRACK_FACES)
    private val showroomBuf by lazy { RenderBuf(MAX_SHOWROOM_FACES) }

    private val wireColorInt = 0x6622D3EE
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
    private val headLightBeam = Color(0x2EFFF3C4)
    private val headLightNightBeam = Color(0x26FFF5D0)
    private val shadowBlobCol = Color(0x96000000)
    private val headLightPoolPath = Path()

    private var cachedBonnetHeight = -1f
    private var cachedBonnetBrush: Brush? = null

    // Zero-allocation shared wheel geometry lookup arrays (FL, FR, RL, RR)
    private val wheelCentersX = floatArrayOf(-CarModel3D.FRONT_TRACK_X, CarModel3D.FRONT_TRACK_X, -CarModel3D.REAR_TRACK_X, CarModel3D.REAR_TRACK_X)
    private val wheelCentersZ = floatArrayOf(CarModel3D.FRONT_AXLE_Z, CarModel3D.FRONT_AXLE_Z, CarModel3D.REAR_AXLE_Z, CarModel3D.REAR_AXLE_Z)
    private val wheelR = floatArrayOf(CarModel3D.FRONT_WHEEL_R, CarModel3D.FRONT_WHEEL_R, CarModel3D.REAR_WHEEL_R, CarModel3D.REAR_WHEEL_R)
    private val wheelW = floatArrayOf(CarModel3D.FRONT_WHEEL_W, CarModel3D.FRONT_WHEEL_W, CarModel3D.REAR_WHEEL_W, CarModel3D.REAR_WHEEL_W)
    private val numberLabelCache = HashMap<Int, String>(16)

    // Precomputed unit wheel rings per LOD segment count (eliminates per-segment cos/sin)
    private val wheelCos20 = FloatArray(21) { i -> cos((i * 2.0 * PI / 20.0).toFloat()) }
    private val wheelSin20 = FloatArray(21) { i -> sin((i * 2.0 * PI / 20.0).toFloat()) }
    private val wheelCos16 = FloatArray(17) { i -> cos((i * 2.0 * PI / 16.0).toFloat()) }
    private val wheelSin16 = FloatArray(17) { i -> sin((i * 2.0 * PI / 16.0).toFloat()) }
    private val wheelCos10 = FloatArray(11) { i -> cos((i * 2.0 * PI / 10.0).toFloat()) }
    private val wheelSin10 = FloatArray(11) { i -> sin((i * 2.0 * PI / 10.0).toFloat()) }
    private val wheelCos6 = FloatArray(7) { i -> cos((i * 2.0 * PI / 6.0).toFloat()) }
    private val wheelSin6 = FloatArray(7) { i -> sin((i * 2.0 * PI / 6.0).toFloat()) }
    private val wheelCos4 = FloatArray(5) { i -> cos((i * 2.0 * PI / 4.0).toFloat()) }
    private val wheelSin4 = FloatArray(5) { i -> sin((i * 2.0 * PI / 4.0).toFloat()) }
    private val spokeCos = FloatArray(10) { i -> cos((i * 2.0 * PI / 10.0).toFloat()) }
    private val spokeSin = FloatArray(10) { i -> sin((i * 2.0 * PI / 10.0).toFloat()) }

    private fun numberLabel(n: Int): String = numberLabelCache.getOrPut(n) { n.toString() }

    fun dispose() {
        drsAnimMap.clear()
        brakeHeatMap.clear()
        carbonFillPaint.shader = null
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
        val carW = (2.00f * carScale).coerceIn(3f, 520f)
        val cx = proj.outX
        val groundY = proj.outY
        if (cx < -carW * 1.8f || cx > proj.halfW * 2f + carW * 1.8f) return

        val lod = when {
            car.isPlayer -> CarModel3D.LodLevel.LOD0_HERO
            distZ < quality.lodCarDistance * 0.48f && carW > 54f -> CarModel3D.LodLevel.LOD0_HERO
            distZ < quality.lodCarDistance * 1.15f && carW > 22f -> CarModel3D.LodLevel.LOD1_MID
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
            var drewQuad = false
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
                            scope.drawPath(headLightPoolPath, if (atm.isNight) headLightNightBeam else headLightBeam)
                            statsOut[0] += 1; statsOut[1] += 2
                            drewQuad = true
                        }
                    }
                }
            }
            if (!drewQuad && cos(relYaw) > -0.15f) {
                val fw = carW * 1.75f
                val fh = carW * 0.34f
                scope.drawOval(headLightBeam, Offset(cx - fw * 0.5f, groundY - fh * 0.9f), Size(fw, fh))
                statsOut[0] += 1; statsOut[1] += 2
            }
        }

        // Smooth animated DRS flap & physically coupled carbon-ceramic brake rotor temperature
        val drsOpen = stepSmooth(drsAnimMap, car.id, if (car.drsActive) 1f else 0f, 0.22f)
        val brakeHeat = ((car.brakeTemp - 0.14f) / 0.86f).coerceIn(0f, 1f)
        val suspHeave = car.surfaceShake * 0.022f - (car.suspCompressionF + car.suspCompressionR) * 0.45f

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
            bodyPitch = car.bodyPitch + car.slopePitchRad * 0.45f,
            bodyRoll = car.bodyRoll + (car.windPushLat / 1800f).coerceIn(-0.08f, 0.08f),
            suspOffset = suspHeave,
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

        // Subtle studio turntable contact shadow grounded directly under tyre contact plane (y = 0)
        val shadowY = centerY + pxPerMeter * (0.34f * cos(orbitPitch))
        scope.drawOval(
            Color(0xA6000000),
            Offset(centerX - pxPerMeter * 1.48f, shadowY - pxPerMeter * 0.56f),
            Size(pxPerMeter * 2.96f, pxPerMeter * 1.12f)
        )
        scope.drawOval(
            Color(0xD8000000),
            Offset(centerX - pxPerMeter * 1.08f, shadowY - pxPerMeter * 0.34f),
            Size(pxPerMeter * 2.16f, pxPerMeter * 0.68f)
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
        val carbonShader = if (highTier && isHeroOrShowroom && scalePxPerMeter > 36f) {
            CarTextureAtlas.getCarbonShader()
        } else null

        // Build orthonormal camera basis pointing from camLocal -> car center (0, 0.36, 0)
        val targetY = 0.36f
        val fxRaw = -camLocalX
        val fyRaw = targetY - camLocalY
        val fzRaw = -camLocalZ
        val fLen = max(1e-4f, sqrt(fxRaw * fxRaw + fyRaw * fyRaw + fzRaw * fzRaw))
        val fx = fxRaw / fLen; val fy = fyRaw / fLen; val fz = fzRaw / fLen

        // Left-handed camera basis matching SceneProjector (+X right, +Y up, +Z forward)
        // Guard against straight-overhead camera where (fz, -fx) vanishes
        val rxRaw = fz
        val rzRaw = -fx
        val rMag = sqrt(rxRaw * rxRaw + rzRaw * rzRaw)
        val rx: Float
        val rz: Float
        if (rMag < 1e-3f) {
            rx = 1f; rz = 0f
        } else {
            rx = rxRaw / rMag; rz = rzRaw / rMag
        }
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
            if (usePerspective && (cz0 <= 0.15f || cz1 <= 0.15f || cz2 <= 0.15f || cz3 <= 0.15f)) return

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

            // Deep automotive hemisphere + directional sun Lambert + baked AO (keeps red rich, never chalky pink!)
            val ndotl = max(0f, nx * sunX + ny * sunY + nz * sunZ)
            val viewLen = max(1e-4f, sqrt(vx * vx + vy * vy + vz * vz))
            val vxN = vx / viewLen; val vyN = vy / viewLen; val vzN = vz / viewLen
            val ndotv = max(0f, nx * vxN + ny * vyN + nz * vzN)
            val hemi = 0.40f + ny * 0.22f
            val lit = ((hemi * 0.56f + ndotl * 0.68f) * ao).coerceIn(0.16f, 1.18f)

            var shaded = shadeColor(baseArgb, lit)
            // Glossy dual-lobe clearcoat paint + Fresnel sky reflection rim sheen
            if (mat == CarModel3D.PartMat.PAINT || mat == CarModel3D.PartMat.HELMET || mat == CarModel3D.PartMat.VISOR || mat == CarModel3D.PartMat.SPONSOR_PANEL) {
                val hx = sunX + vxN; val hy = sunY + vyN; val hz = sunZ + vzN
                val hLen = max(1e-4f, sqrt(hx * hx + hy * hy + hz * hz))
                val specPow = max(0f, (nx * hx + ny * hy + nz * hz) / hLen)
                val omv = (1f - ndotv).coerceIn(0f, 1f)
                val fresnel = omv * omv * omv * (if (ny > -0.15f) 1f else 0.35f)
                val specAmt = when {
                    mat == CarModel3D.PartMat.VISOR -> {
                        val vSpec = specPow * specPow * specPow * specPow
                        (vSpec * 0.80f + fresnel * 0.42f + (if (ny > 0.1f) 0.18f else 0.06f)).coerceIn(0.08f, 0.88f)
                    }
                    highTier -> {
                        val sp2 = specPow * specPow; val sp4 = sp2 * sp2; val tight = sp4 * sp4
                        val broad = sp2 * 0.12f
                        (tight * 0.64f + broad + fresnel * 0.28f).coerceIn(0f, 0.68f)
                    }
                    else -> {
                        val sp4 = specPow * specPow * specPow * specPow
                        (sp4 * 0.34f + fresnel * 0.14f).coerceIn(0f, 0.38f)
                    }
                }
                if (specAmt > 0.02f) {
                    shaded = SkyEnvironmentCache.lerpArgb(shaded, envSpecArgb, specAmt)
                }
            } else if (mat == CarModel3D.PartMat.EXHAUST) {
                // Subtle titanium heat-bluing sheen on exhaust exit
                val bl = max(0f, 1f - ndotv) * 0.42f
                shaded = SkyEnvironmentCache.lerpArgb(shaded, 0xFF3E528CL, bl)
            }

            buf.fDepth[drawCount] = depth
            buf.fColor[drawCount] = shaded.toInt()
            buf.fMat[drawCount] = mat.ordinal
            buf.fSide[drawCount] = sideSign
            buf.sortIdx[drawCount] = drawCount
            drawCount++
        }

        // Queue wheel sidewall/rim/disc entries into the same depth-sorted RenderBuf (mat = -1 - wi)
        for (wi in 0 until 4) {
            if (drawCount >= buf.capacity) break
            val wcx = wheelCentersX[wi]
            val wcy = wheelR[wi]
            val wcz = wheelCentersZ[wi]
            val hw = wheelW[wi] * 0.5f
            val sideS = if (wcx >= 0f) 1f else -1f
            val steer = if (wi < 2) steerAngle else 0f
            val cs = cos(steer); val ss = sin(steer)
            val ox = wcx + sideS * hw * cs; val oz = wcz + sideS * hw * ss
            val ix = wcx - sideS * hw * cs; val iz = wcz - sideS * hw * ss
            val snx = sideS * cs; val snz = sideS * ss
            val facingOuter = (snx * (camLocalX - ox) + snz * (camLocalZ - oz)) > 0f
            val showX = if (facingOuter) ox else ix
            val showZ = if (facingOuter) oz else iz
            val dzHub = (showX - camLocalX) * fx + (wcy - camLocalY) * fy + (showZ - camLocalZ) * fz
            if (dzHub > 0.1f) {
                buf.fDepth[drawCount] = dzHub
                buf.fColor[drawCount] = 0
                buf.fMat[drawCount] = -1 - wi
                buf.fSide[drawCount] = if (facingOuter) 1 else -1
                buf.sortIdx[drawCount] = drawCount
                drawCount++
            }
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
                val npy = ny * cp - nz * sp; val npz = ny * sp + nz * cp
                val nrx = nx * cr - npy * sr; val nry = nx * sr + npy * cr
                nx = nrx; ny = nry; nz = npz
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

        // ---- 2. Project 4 spinning/steering 3D wheels using precomputed unit rings ----
        val segs: Int
        val uCos: FloatArray
        val uSin: FloatArray
        when (lod) {
            CarModel3D.LodLevel.LOD0_SHOWROOM -> { segs = 20; uCos = wheelCos20; uSin = wheelSin20 }
            CarModel3D.LodLevel.LOD0_HERO -> { segs = 16; uCos = wheelCos16; uSin = wheelSin16 }
            CarModel3D.LodLevel.LOD1_MID -> { segs = 6; uCos = wheelCos6; uSin = wheelSin6 }
            CarModel3D.LodLevel.LOD2_FAR -> { segs = 4; uCos = wheelCos4; uSin = wheelSin4 }
        }
        val wheelBlur = (speed / 18f).coerceIn(0f, 1f)
        val spinAngle = wheelSpin * 2.5f
        val spinEff = spinAngle * (1f - wheelBlur * 0.7f)
        val cosSpin = cos(spinEff); val sinSpin = sin(spinEff)

        for (wi in 0 until 4) {
            val wcx = wheelCentersX[wi]
            val wcy = wheelR[wi]
            val wcz = wheelCentersZ[wi]
            val r = wheelR[wi]
            val hw = wheelW[wi] * 0.5f
            val isFront = wi < 2
            val steer = if (isFront) steerAngle else 0f
            val cs = cos(steer); val ss = sin(steer)

            val lx0 = -hw; val lx1 = hw
            var c0 = uCos[0] * cosSpin - uSin[0] * sinSpin
            var s0 = uSin[0] * cosSpin + uCos[0] * sinSpin
            for (si in 0 until segs) {
                val uc1 = uCos[si + 1]; val us1 = uSin[si + 1]
                val c1 = uc1 * cosSpin - us1 * sinSpin
                val s1 = us1 * cosSpin + uc1 * sinSpin
                val dz0 = c0 * r; val dy0 = s0 * r
                val dz1 = c1 * r; val dy1 = s1 * r

                val x0 = wcx + lx0 * cs - dz0 * ss; val z0 = wcz + lx0 * ss + dz0 * cs
                val x1 = wcx + lx1 * cs - dz0 * ss; val z1 = wcz + lx1 * ss + dz0 * cs
                val x2 = wcx + lx1 * cs - dz1 * ss; val z2 = wcz + lx1 * ss + dz1 * cs
                val x3 = wcx + lx0 * cs - dz1 * ss; val z3 = wcz + lx0 * ss + dz1 * cs
                val nzl = (c0 + c1) * 0.5f
                val ny = (s0 + s1) * 0.5f
                val nx = -nzl * ss; val nz = nzl * cs
                val treadAo = (0.48f + (ny + 1f) * 0.26f).coerceIn(0.36f, 0.98f)
                emitQuad(x0, wcy + dy0, z0, x1, wcy + dy0, z1, x2, wcy + dy1, z2, x3, wcy + dy1, z3, nx, ny, nz, CarModel3D.PartMat.TYRE_RUBBER, treadAo, 0xFF151922L)
                c0 = c1; s0 = s1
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

        // ---- 4-6. Single native Canvas pass for ALL quads, carbon runs, wireframe, wheels & exhaust flares ----
        val carbonOrd = CarModel3D.PartMat.CARBON.ordinal
        val suspOrd = CarModel3D.PartMat.SUSPENSION.ordinal
        val sponsorOrd = CarModel3D.PartMat.SPONSOR_PANEL.ordinal
        val numberOrd = CarModel3D.PartMat.NUMBER_PANEL.ordinal
        val drawDecals = isHeroOrShowroom && scalePxPerMeter > 22f
        val spContrast = if (drawDecals) contrastPaintColor(primaryArgb) else 0
        val numContrast = if (drawDecals) contrastPaintColor(accentArgb) else 0
        val numText = if (drawDecals) numberLabel(number) else ""
        val compoundInt = compoundArgb.toInt()
        val cosWheelSpin = cos(spinAngle)
        val sinWheelSpin = sin(spinAngle)
        val cosTick0 = cos(spinAngle + 0.4f)
        val sinTick0 = sin(spinAngle + 0.4f)

        scope.drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas
            if (wireframe) wireAndroidPath.reset()
            var hasCarbonRun = false
            carbonAndroidPath.reset()

            for (k in 0 until drawCount) {
                val i = buf.sortIdx[k]
                val matOrd = buf.fMat[i]
                if (matOrd < 0) {
                    if (hasCarbonRun) {
                        carbonFillPaint.shader = carbonShader
                        carbonFillPaint.alpha = 255
                        nc.drawPath(carbonAndroidPath, carbonFillPaint)
                        hasCarbonRun = false
                    }
                    val wi = -1 - matOrd
                    val wcx = wheelCentersX[wi]
                    val wcy = wheelR[wi]
                    val wcz = wheelCentersZ[wi]
                    val r = wheelR[wi]
                    val hw = wheelW[wi] * 0.5f
                    val sideSign = if (wcx >= 0f) 1f else -1f
                    val steer = if (wi < 2) steerAngle else 0f
                    val cs = cos(steer); val ss = sin(steer)
                    val facingOuter = buf.fSide[i] > 0
                    val showX = if (facingOuter) wcx + sideSign * hw * cs else wcx - sideSign * hw * cs
                    val showZ = if (facingOuter) wcz + sideSign * hw * ss else wcz - sideSign * hw * ss
                    val snx = sideSign * cs; val snz = sideSign * ss
                    val dzHub = buf.fDepth[i]
                    val pH = if (usePerspective) fLen / max(0.3f, dzHub) else 1f
                    val hx = screenCenterX + ((showX * rx + showZ * rz) * scalePxPerMeter * pH)
                    val hy = screenCenterY - ((showX * ux + (wcy - targetY) * uy + showZ * uz) * scalePxPerMeter * pH)
                    val rPx = r * scalePxPerMeter * pH
                    val squash = (abs(snx * fx + snz * fz)).coerceIn(0.28f, 1.0f)
                    val halfW = rPx * squash
                    val halfH = rPx

                    // Grounded contact patch shadow right underneath tyre
                    if (rPx > 8f) {
                        fillPaint.color = 0xAA000000.toInt()
                        wheelRect.set(hx - halfW * 1.12f, hy + halfH * 0.78f, hx + halfW * 1.12f, hy + halfH * 1.08f)
                        nc.drawOval(wheelRect, fillPaint)
                    }
                    // Tyre outer shoulder + dark matte rubber sidewall
                    fillPaint.color = 0xFF10131A.toInt()
                    wheelRect.set(hx - halfW, hy - halfH, hx + halfW, hy + halfH)
                    nc.drawOval(wheelRect, fillPaint)
                    strokePaint.color = 0x3364748B
                    strokePaint.strokeWidth = (rPx * 0.045f).coerceAtLeast(1f)
                    wheelRect.set(hx - halfW * 0.94f, hy - halfH * 0.94f, hx + halfW * 0.94f, hy + halfH * 0.94f)
                    nc.drawOval(wheelRect, strokePaint)

                    // Compound stripe arcs rotating cleanly at low speed, full glowing ring at speed
                    val ringScale = 0.77f
                    strokePaint.color = compoundInt
                    strokePaint.strokeWidth = (rPx * 0.088f).coerceAtLeast(1.3f)
                    wheelRect.set(hx - halfW * ringScale, hy - halfH * ringScale, hx + halfW * ringScale, hy + halfH * ringScale)
                    if (wheelBlur < 0.45f && rPx > 14f) {
                        val spinDeg = Math.toDegrees(spinAngle.toDouble()).toFloat()
                        nc.drawArc(wheelRect, spinDeg, 88f, false, strokePaint)
                        nc.drawArc(wheelRect, spinDeg + 120f, 88f, false, strokePaint)
                        nc.drawArc(wheelRect, spinDeg + 240f, 88f, false, strokePaint)
                    } else {
                        nc.drawOval(wheelRect, strokePaint)
                    }

                    // Recessed deep dark wheel barrel + machined alloy outer lip
                    val rimScale = 0.56f
                    fillPaint.color = 0xFF0A0D13.toInt()
                    wheelRect.set(hx - halfW * rimScale, hy - halfH * rimScale, hx + halfW * rimScale, hy + halfH * rimScale)
                    nc.drawOval(wheelRect, fillPaint)
                    strokePaint.color = 0xFF64748B.toInt()
                    strokePaint.strokeWidth = (rPx * 0.036f).coerceAtLeast(1f)
                    nc.drawOval(wheelRect, strokePaint)

                    if (brakeHeat > 0.08f) {
                        val bOuterAlpha = (brakeHeat * 0.85f * 255f).toInt().coerceIn(0, 230)
                        fillPaint.color = (bOuterAlpha shl 24) or 0xFF3B00
                        wheelRect.set(hx - halfW * 0.44f, hy - rPx * 0.44f, hx + halfW * 0.44f, hy + rPx * 0.44f)
                        nc.drawOval(wheelRect, fillPaint)
                        val bCoreAlpha = (brakeHeat * 0.92f * 255f).toInt().coerceIn(0, 242)
                        fillPaint.color = (bCoreAlpha shl 24) or 0xFFD97D
                        wheelRect.set(hx - halfW * 0.24f, hy - rPx * 0.24f, hx + halfW * 0.24f, hy + rPx * 0.24f)
                        nc.drawOval(wheelRect, fillPaint)
                        statsOut[0] += 2; statsOut[1] += 4
                    }

                    // 10-spoke modern F1 aero rim swapping to metallic radial blur ring at high speed
                    if (wheelBlur < 0.72f && rPx > 7f) {
                        val spAlpha = ((1f - wheelBlur * 0.78f).coerceIn(0.22f, 1f) * 255f).toInt()
                        strokePaint.color = (spAlpha shl 24) or 0x94A3B8
                        strokePaint.strokeWidth = (rPx * 0.048f).coerceAtLeast(1f)
                        val sxRad = halfW * rimScale * 0.90f
                        val syRad = halfH * rimScale * 0.90f
                        for (sp in 0 until 10) {
                            val ca = spokeCos[sp] * cosWheelSpin - spokeSin[sp] * sinWheelSpin
                            val sa = spokeSin[sp] * cosWheelSpin + spokeCos[sp] * sinWheelSpin
                            nc.drawLine(hx, hy, hx + ca * sxRad, hy + sa * syRad, strokePaint)
                        }
                    } else if (rPx > 7f) {
                        strokePaint.color = 0x6694A3B8
                        strokePaint.strokeWidth = (rPx * 0.14f).coerceAtLeast(1.6f)
                        wheelRect.set(hx - halfW * 0.42f, hy - halfH * 0.42f, hx + halfW * 0.42f, hy + halfH * 0.42f)
                        nc.drawOval(wheelRect, strokePaint)
                    }

                    // Anodized F1 center-lock wheel nut (red on left side, blue on right side)
                    if (rPx > 9f) {
                        fillPaint.color = if (sideSign < 0f) 0xFFDC2626.toInt() else 0xFF2563EB.toInt()
                        val nutR = (rPx * 0.105f).coerceAtLeast(1.6f)
                        wheelRect.set(hx - nutR * squash, hy - nutR, hx + nutR * squash, hy + nutR)
                        nc.drawOval(wheelRect, fillPaint)
                        fillPaint.color = 0xFFCBD5E1.toInt()
                        val coreR = nutR * 0.45f
                        wheelRect.set(hx - coreR * squash, hy - coreR, hx + coreR * squash, hy + coreR)
                        nc.drawOval(wheelRect, fillPaint)
                    }

                    if (isHeroOrShowroom && rPx > 14f) {
                        fillPaint.color = 0x99FFFFFF.toInt()
                        val tickR = (rPx * 0.045f).coerceAtLeast(1.2f)
                        val dxT = cosTick0 * halfW * 0.88f
                        val dyT = sinTick0 * halfH * 0.88f
                        nc.drawCircle(hx + dxT, hy + dyT, tickR, fillPaint)
                        nc.drawCircle(hx - dxT, hy - dyT, tickR, fillPaint)
                        if (rPx > 26f && wheelBlur < 0.55f && squash > 0.45f) {
                            sidewallTextPaint.textSize = (rPx * 0.16f).coerceIn(6f, 13f)
                            nc.drawText("APEX", hx, hy - halfH * 0.72f, sidewallTextPaint)
                            nc.drawText("ZERO", hx, hy + halfH * 0.86f, sidewallTextPaint)
                        }
                    }

                    if (brakeHeat > 0.55f && highTier && rPx > 14f) {
                        fillPaint.color = 0x28FF8A2B
                        wheelRect.set(hx - halfW * 1.04f, hy - halfH * 1.16f, hx + halfW * 1.04f, hy + halfH * 1.16f)
                        nc.drawOval(wheelRect, fillPaint)
                    }
                    statsOut[0] += 4; statsOut[1] += 10
                    continue
                }
                val x0 = buf.px0[i]; val y0 = buf.py0[i]
                val x1 = buf.px1[i]; val y1 = buf.py1[i]
                val x2 = buf.px2[i]; val y2 = buf.py2[i]
                val x3 = buf.px3[i]; val y3 = buf.py3[i]
                val isCarbon = carbonShader != null && (matOrd == carbonOrd || matOrd == suspOrd)

                if (isCarbon) {
                    if (!hasCarbonRun) {
                        carbonAndroidPath.reset()
                        hasCarbonRun = true
                    }
                    carbonAndroidPath.moveTo(x0, y0)
                    carbonAndroidPath.lineTo(x1, y1)
                    carbonAndroidPath.lineTo(x2, y2)
                    carbonAndroidPath.lineTo(x3, y3)
                    carbonAndroidPath.close()
                } else {
                    if (hasCarbonRun) {
                        carbonFillPaint.shader = carbonShader
                        carbonFillPaint.alpha = 255
                        nc.drawPath(carbonAndroidPath, carbonFillPaint)
                        hasCarbonRun = false
                    }
                    nativeQuadPath.reset()
                    nativeQuadPath.moveTo(x0, y0)
                    nativeQuadPath.lineTo(x1, y1)
                    nativeQuadPath.lineTo(x2, y2)
                    nativeQuadPath.lineTo(x3, y3)
                    nativeQuadPath.close()
                    fillPaint.color = buf.fColor[i]
                    nc.drawPath(nativeQuadPath, fillPaint)
                }

                if (wireframe) {
                    wireAndroidPath.moveTo(x0, y0)
                    wireAndroidPath.lineTo(x1, y1)
                    wireAndroidPath.lineTo(x2, y2)
                    wireAndroidPath.lineTo(x3, y3)
                    wireAndroidPath.close()
                }

                if (drawDecals) {
                    if (matOrd == sponsorOrd) {
                        val segW = abs(x1 - x0)
                        if (segW > 24f) {
                            val mx = (x0 + x1 + x2 + x3) * 0.25f
                            val my = (y0 + y1 + y2 + y3) * 0.25f
                            sponsorPaint.textSize = (segW * 0.22f).coerceIn(7f, 24f)
                            sponsorPaint.color = spContrast
                            nc.drawText(meta.sponsorMain, mx, my + sponsorPaint.textSize * 0.35f, sponsorPaint)
                        }
                    } else if (matOrd == numberOrd) {
                        val mx = (x0 + x1 + x2 + x3) * 0.25f
                        val my = (y0 + y1 + y2 + y3) * 0.25f
                        numberPaint.textSize = (scalePxPerMeter * 0.16f).coerceIn(7f, 24f)
                        numberPaint.color = numContrast
                        nc.drawText(numText, mx, my + numberPaint.textSize * 0.35f, numberPaint)
                    }
                }
            }
            if (hasCarbonRun) {
                carbonFillPaint.shader = carbonShader
                carbonFillPaint.alpha = 255
                nc.drawPath(carbonAndroidPath, carbonFillPaint)
            }
            if (wireframe) {
                strokePaint.color = wireColorInt
                strokePaint.strokeWidth = 0.85f
                nc.drawPath(wireAndroidPath, strokePaint)
            }
            // Release shader reference immediately so trim/quality swaps never retain old Bitmaps
            carbonFillPaint.shader = null

            // ---- 6. Rear rain light / brake light bloom, ERS boost flame & shift backfire cone ----
            val tailZ = -2.64f
            val dzTail = (0f - camLocalX) * fx + (0.25f - camLocalY) * fy + (tailZ - camLocalZ) * fz
            if (dzTail > 0.1f && camLocalZ < 0.8f) {
                val pT = if (usePerspective) fLen / max(0.3f, dzTail) else 1f
                val tx = screenCenterX + ((tailZ * rz) * scalePxPerMeter * pT)
                val ty = screenCenterY - (((0.25f - targetY) * uy + tailZ * uz) * scalePxPerMeter * pT)
                if (boosting) {
                    val fl = scalePxPerMeter * pT * 0.34f
                    fillPaint.color = 0x8800E5FF.toInt()
                    nc.drawCircle(tx, ty, fl, fillPaint)
                    fillPaint.color = 0xEEFFFFFF.toInt()
                    nc.drawCircle(tx, ty, fl * 0.42f, fillPaint)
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
                        val outerRgb = if (exhaustIsBlue) 0x0EA5E9 else 0xFF4500
                        val midRgb = if (exhaustIsBlue) 0x38BDF8 else 0xFFB000
                        if (quality.postFxEnabled) {
                            fillPaint.color = (((exhaustFlash * 0.34f * 255f).toInt().coerceIn(0, 255)) shl 24) or outerRgb
                            nc.drawCircle(sx0, sy0, coreR * 2.2f, fillPaint)
                            statsOut[0] += 1; statsOut[1] += 2
                        }
                        strokePaint.color = (((exhaustFlash * 0.80f * 255f).toInt().coerceIn(0, 255)) shl 24) or outerRgb
                        strokePaint.strokeWidth = (coreR * 1.45f).coerceIn(2f, 24f)
                        nc.drawLine(sx0, sy0, sx1, sy1, strokePaint)
                        strokePaint.color = (((exhaustFlash * 0.92f * 255f).toInt().coerceIn(0, 255)) shl 24) or midRgb
                        strokePaint.strokeWidth = (coreR * 0.95f).coerceIn(1.5f, 16f)
                        nc.drawLine(sx0, sy0, (sx0 + sx1) * 0.5f, (sy0 + sy1) * 0.5f, strokePaint)
                        fillPaint.color = (((exhaustFlash * 0.96f * 255f).toInt().coerceIn(0, 255)) shl 24) or 0xFFFFFF
                        nc.drawCircle(sx0, sy0, coreR * 0.52f, fillPaint)
                        statsOut[0] += 3; statsOut[1] += 6
                    }
                }
                if (isBraking || rainBlink || atm.floodlightsOn) {
                    val glowR = scalePxPerMeter * pT * (if (isBraking) 0.24f else 0.15f)
                    if (quality.postFxEnabled) {
                        fillPaint.color = 0x2EFF1E1E
                        nc.drawCircle(tx, ty, glowR * 1.85f, fillPaint)
                        statsOut[0] += 1; statsOut[1] += 2
                    }
                    fillPaint.color = if (isBraking || rainBlink) 0x70FF1E1E else 0x48FF2A2A
                    nc.drawCircle(tx, ty, glowR, fillPaint)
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
            scope.drawOval(shadowBlobCol, Offset(cx - carW * 0.62f, groundY - carH * 0.16f), Size(carW * 1.24f, carH * 0.36f))
            statsOut[0] += 1; statsOut[1] += 2
        } else {
            val a1 = (atm.shadowAlpha * 0.44f * 255f).toInt().coerceIn(0, 255)
            val a2 = (atm.shadowAlpha * 0.88f * 255f).toInt().coerceIn(0, 255)
            scope.drawIntoCanvas { canvas ->
                val nc = canvas.nativeCanvas
                fillPaint.color = a1 shl 24
                wheelRect.set(cx - carW * 0.74f + shadowOffX, groundY - carH * 0.18f, cx + carW * 0.74f + shadowOffX, groundY + carH * 0.26f)
                nc.drawOval(wheelRect, fillPaint)
                fillPaint.color = a2 shl 24
                wheelRect.set(cx - carW * 0.56f + shadowOffX * 0.32f, groundY - carH * 0.13f, cx + carW * 0.56f + shadowOffX * 0.32f, groundY + carH * 0.17f)
                nc.drawOval(wheelRect, fillPaint)
            }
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
