package com.example.ui.render.gl

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.example.game.AtmosphereProfile
import com.example.game.CameraMode
import com.example.game.GameConfig
import com.example.game.GameEngine
import com.example.game.GraphicsQuality
import com.example.game.RacePhase
import com.example.game.TimeOfDayPreset
import com.example.game.WeatherSnapshot
import com.example.game.effects.ParticleKind
import com.example.game.track.CircuitLibrary
import com.example.game.vehicle.Vehicle
import com.example.ui.render.AtmosphereManager
import com.example.ui.render.CarModel3D
import com.example.ui.render.CarTextureAtlas
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Hardware-accelerated OpenGL ES 3.0 3D PBR renderer for both on-track racing
 * (with demo flyover, photo mode, chase/high/TV-pod/cockpit) and the Garage Showroom turntable.
 *
 * Uses zero-allocation per-frame matrix & particle buffers, smooth-normal 15.9k-triangle
 * CarModel3D.lod0Showroom cars directly in GPU VBOs, mipmapped procedural textures,
 * Cook-Torrance GGX + clearcoat lacquer + Fresnel sky reflections + ACES tone mapping.
 */
class ApexGLRenderer(
    private val isShowroom: Boolean = false
) : GLSurfaceView.Renderer {

    // Live shared state references (set from Compose UI thread via @Volatile / primitive fields)
    @Volatile var engine: GameEngine? = null
    @Volatile var photoMode: Boolean = false
    @Volatile var photoYaw: Float = 0f
    @Volatile var photoPitch: Float = 0.32f
    @Volatile var photoDist: Float = 11.5f
    @Volatile private var surfaceScale: Float = 1.0f

    fun setSurfaceScale(scale: Float) {
        surfaceScale = scale.coerceIn(0.60f, 1.0f)
    }

    // Showroom live turntable state
    @Volatile var srTeamId: String = "velo"
    @Volatile var srPrimaryArgb: Long = 0xFFE11D2EL
    @Volatile var srAccentArgb: Long = 0xFFF8FAFCL
    @Volatile var srHelmetArgb: Long = 0xFFFFFFFFL
    @Volatile var srCompoundArgb: Long = 0xFFFF2A2AL
    @Volatile var srOrbitYaw: Float = 0.64f
    @Volatile var srOrbitPitch: Float = 0.22f
    @Volatile var srZoomDist: Float = 5.9f
    @Volatile var srDrsOpen: Float = 0f
    @Volatile var srBrakeHeat: Float = 0f
    @Volatile var srIsBraking: Boolean = false
    @Volatile var srWheelSpin: Float = 0f
    @Volatile var srSteerAngle: Float = 0f
    @Volatile var srRainBlink: Boolean = false
    @Volatile var srWireframe: Boolean = false
    @Volatile var srQuality: GraphicsQuality = GraphicsQuality.HIGH
    @Volatile var srTriCountOut: Int = 0
    @Volatile var srDrawOpsOut: Int = 0

    // GL objects
    private var skyProg = 0
    private var pbrProg = 0
    private var partProg = 0
    private var skyQuadVao = 0
    private var skyQuadVbo = 0
    private var partVao = 0
    private var partVbo = 0
    private val textures = GLTextures()
    private val carBatch = GLCarBatch()
    private val trackBatch = GLTrackBatch()
    private var builtCircuitId: String = ""
    private var showroomFloorMesh: GLMesh? = null
    private var shadowQuadMesh: GLMesh? = null
    private var glReady = false

    // Sky uniform locations
    private var uSkyInvPv = 0; private var uSkySunDir = 0; private var uSkySunCol = 0
    private var uSkyTop = 0; private var uSkyHorizon = 0; private var uSkyGround = 0
    private var uSkyTime = 0; private var uSkyRain = 0; private var uSkyStar = 0
    private var uSkyWind = 0; private var uSkyExp = 0

    // PBR uniform locations
    private var uPbrMvp = 0; private var uPbrModel = 0; private var uPbrNormalMat = 0
    private var uPbrCamPos = 0; private var uPbrSunDir = 0; private var uPbrSunCol = 0
    private var uPbrSkyTop = 0; private var uPbrSkyHorizon = 0; private var uPbrGround = 0
    private var uPbrFogCol = 0; private var uPbrFogDen = 0; private var uPbrExp = 0
    private var uPbrBase = 0; private var uPbrMetal = 0; private var uPbrRough = 0
    private var uPbrCC = 0; private var uPbrEmis = 0; private var uPbrEmisCol = 0
    private var uPbrTex = 0; private var uPbrHasTex = 0; private var uPbrIsCarbon = 0
    private var uPbrIsRoad = 0; private var uPbrIsFloor = 0; private var uPbrIsShadow = 0
    private var uPbrWet = 0; private var uPbrLineWet = 0; private var uPbrRain = 0; private var uPbrTime = 0

    // Particle uniforms
    private var uPartVp = 0

    // Zero-alloc matrices & scratch buffers
    private val projMat = FloatArray(16)
    private val viewMat = FloatArray(16)
    private val rawViewMat = FloatArray(16)
    private val flipXMat = FloatArray(16).apply {
        Matrix.setIdentityM(this, 0)
        this[0] = -1f
    }
    private val vpMat = FloatArray(16)
    private val invVpMat = FloatArray(16)
    private val modelMat = FloatArray(16)
    private val childMat = FloatArray(16)
    private val mvpMat = FloatArray(16)
    private val normalMat = FloatArray(9)

    // Pre-allocated dynamic particle buffer: 240 quads * 6 verts * 9 floats (pos3 + uv2 + rgba4)
    private val maxPartQuads = 280
    private val partArray = FloatArray(maxPartQuads * 6 * 9)
    private val partBuf: FloatBuffer = ByteBuffer.allocateDirect(partArray.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    private var viewportW = 1280
    private var viewportH = 720
    private var animTimeSec = 0f
    @Volatile private var lastFrameNs = 0L
    private var frameDraws = 0
    private var frameTris = 0

    private val wheelXs = floatArrayOf(-CarModel3D.FRONT_TRACK_X, CarModel3D.FRONT_TRACK_X, -CarModel3D.REAR_TRACK_X, CarModel3D.REAR_TRACK_X)
    private val wheelZs = floatArrayOf(CarModel3D.FRONT_AXLE_Z, CarModel3D.FRONT_AXLE_Z, CarModel3D.REAR_AXLE_Z, CarModel3D.REAR_AXLE_Z)
    private val wheelRs = floatArrayOf(CarModel3D.FRONT_WHEEL_R, CarModel3D.FRONT_WHEEL_R, CarModel3D.REAR_WHEEL_R, CarModel3D.REAR_WHEEL_R)

    private val drsAnimMap = HashMap<String, Float>(8)

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glDisable(GLES30.GL_CULL_FACE) // Double-sided thin F1 wings/endplates/diffuser strakes
        GLES30.glClearColor(0.04f, 0.055f, 0.085f, 1f)

        skyProg = GLShaders.linkProgram(GLShaders.SKY_VERT, GLShaders.SKY_FRAG, "Sky")
        pbrProg = GLShaders.linkProgram(GLShaders.PBR_VERT, GLShaders.PBR_FRAG, "PBR")
        partProg = GLShaders.linkProgram(GLShaders.PARTICLE_VERT, GLShaders.PARTICLE_FRAG, "Particle")
        cacheUniforms()

        // Fullscreen sky triangle strip quad
        val skyVerts = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        val skyBb = ByteBuffer.allocateDirect(skyVerts.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(skyVerts).position(0)
        }
        val arr = IntArray(2)
        GLES30.glGenVertexArrays(1, arr, 0); skyQuadVao = arr[0]
        GLES30.glGenBuffers(1, arr, 1); skyQuadVbo = arr[1]
        GLES30.glBindVertexArray(skyQuadVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, skyQuadVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, skyVerts.size * 4, skyBb, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, 0)
        GLES30.glBindVertexArray(0)

        // Dynamic particle VAO/VBO
        GLES30.glGenVertexArrays(1, arr, 0); partVao = arr[0]
        GLES30.glGenBuffers(1, arr, 1); partVbo = arr[1]
        GLES30.glBindVertexArray(partVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, partVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, partArray.size * 4, null, GLES30.GL_DYNAMIC_DRAW)
        val pStride = 9 * 4
        GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, pStride, 0)
        GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, pStride, 12)
        GLES30.glEnableVertexAttribArray(2); GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, pStride, 20)
        GLES30.glBindVertexArray(0)

        textures.createAll()
        carBatch.buildFromShowroomModel()

        // Showroom floor disc + reusable soft contact-shadow quad beneath each car
        val floorB = FloatVertBuilder(9 * 6)
        floorB.quad(-36f, 0f, -36f, 0f, 0f, 36f, 0f, -36f, 1f, 0f, 36f, 0f, 36f, 1f, 1f, -36f, 0f, 36f, 0f, 1f, 0f, 1f, 0f, 1f)
        showroomFloorMesh = floorB.upload()

        val shB = FloatVertBuilder(9 * 6)
        shB.quad(-1.32f, 0f, -3.15f, 0f, 0f, 1.32f, 0f, -3.15f, 1f, 0f, 1.32f, 0f, 3.15f, 1f, 1f, -1.32f, 0f, 3.15f, 0f, 1f, 0f, 1f, 0f, 1f)
        shadowQuadMesh = shB.upload()

        builtCircuitId = ""
        glReady = true
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportW = max(1, width)
        viewportH = max(1, height)
        GLES30.glViewport(0, 0, viewportW, viewportH)
    }

    override fun onDrawFrame(gl: GL10?) {
        if (!glReady) return
        val now = System.nanoTime()
        val frameIntervalSec = if (lastFrameNs == 0L) 1f / 60f else ((now - lastFrameNs) / 1_000_000_000f).coerceAtLeast(0.001f)
        val dt = frameIntervalSec.coerceAtMost(0.05f)
        lastFrameNs = now
        animTimeSec += dt
        frameDraws = 0; frameTris = 0

        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        if (isShowroom) {
            drawShowroomFrame()
        } else {
            val eng = engine ?: return
            drawRaceFrame(eng, now)
            eng.perfMonitor.recordPresentedFrame(frameIntervalSec)
        }
    }

    fun resetFrameClock() {
        lastFrameNs = 0L
    }

    private fun drawShowroomFrame() {
        val aspect = viewportW.toFloat() / max(1, viewportH).toFloat()
        Matrix.perspectiveM(projMat, 0, 42f, aspect, 0.25f, 120f)
        val horiz = srZoomDist * cos(srOrbitPitch)
        val camX = sin(srOrbitYaw) * horiz
        val camY = 0.56f + srZoomDist * sin(srOrbitPitch)
        val camZ = cos(srOrbitYaw) * horiz
        setupCamera(camX, camY, camZ, 0f, 0.08f, 0f)

        // Moody dark automotive launch studio backdrop so the sculpted F1 car pops dramatically
        val studioAtm = AtmosphereProfile(
            skyTopArgb = 0xFF04070CL,
            skyBottomArgb = 0xFF0F1826L,
            fogArgb = 0xFF0A0F18L,
            fogAlpha = 0.45f,
            hillFarArgb = 0xFF090D14L,
            hillNearArgb = 0xFF090D14L,
            groundArgb = 0xFF070A10L,
            groundStripeArgb = 0xFF070A10L,
            asphaltAArgb = 0xFF10151EL,
            asphaltBArgb = 0xFF10151EL,
            sunColorArgb = 0xFFFFF4E0L,
            sunPosY = 0.28f,
            sunFlareAlpha = 0f,
            isNight = true,
            floodlightsOn = false,
            exposureOverlayArgb = 0L,
            starAlpha = 0f,
            cloudArgb = 0xFF0B111BL,
            shadowDirX = 0.42f,
            shadowAlpha = 0.85f
        )
        drawSkyDome(studioAtm, WeatherSnapshot(), 1.15f)

        GLES30.glUseProgram(pbrProg)
        uploadGlobalPbr(camX, camY, camZ, studioAtm, WeatherSnapshot(), fogDensity = 0.036f, exposure = 1.48f)

        // Reflective dark studio turntable floor
        Matrix.setIdentityM(modelMat, 0)
        setModelUniforms()
        GLES30.glUniform1i(uPbrIsFloor, 1)
        GLES30.glUniform1i(uPbrIsShadow, 0)
        GLES30.glUniform1i(uPbrHasTex, 0)
        GLES30.glUniform1i(uPbrIsCarbon, 0)
        GLES30.glUniform1i(uPbrIsRoad, 0)
        GLES30.glUniform1f(uPbrEmis, 0f)
        showroomFloorMesh?.draw()
        frameDraws++; frameTris += 2
        GLES30.glUniform1i(uPbrIsFloor, 0)

        // Soft studio feathered contact shadow right beneath tyres
        drawGroundShadow(0f, 0.012f, 0f, 0f)

        // Hero 15.9k-triangle smooth-normal F1 car
        drawCar3D(
            x = 0f, y = 0f, z = 0f, heading = 0f,
            pitch = if (srIsBraking) -0.025f else 0f,
            roll = sin(srSteerAngle) * 0.02f,
            heave = 0f,
            primaryArgb = srPrimaryArgb,
            accentArgb = srAccentArgb,
            teamId = srTeamId,
            helmetArgb = if (srHelmetArgb != 0L) srHelmetArgb else CarTextureAtlas.metaForTeam(srTeamId).helmetArgb,
            compoundArgb = srCompoundArgb,
            steerAngle = srSteerAngle,
            wheelSpin = srWheelSpin,
            drsOpen = srDrsOpen,
            brakeHeat = srBrakeHeat,
            isBraking = srIsBraking,
            rainBlink = srRainBlink && ((animTimeSec * 6f).toInt() % 2 == 0)
        )
        srDrawOpsOut = frameDraws
        srTriCountOut = frameTris
    }

    private fun drawRaceFrame(eng: GameEngine, startNs: Long) {
        // Build or rebuild 3D track GPU buffers only when circuit changes
        val cid = eng.track.definition.id
        if (cid != builtCircuitId) {
            trackBatch.release()
            trackBatch.build(eng.track)
            builtCircuitId = cid
        }

        val pCar = eng.playerCar
        val px = pCar.interpX(eng.alpha); val py = pCar.interpY(eng.alpha); val pz = pCar.interpZ(eng.alpha)
        val ph = pCar.interpHeading(eng.alpha)
        val camX: Float; val camY: Float; val camZ: Float
        val tgtX: Float; val tgtY: Float; val tgtZ: Float
        val fovDeg: Float

        if (photoMode) {
            val ang = ph + photoYaw
            val hd = photoDist * cos(photoPitch)
            camX = px - sin(ang) * hd
            camY = py + 1.4f + photoDist * sin(photoPitch)
            camZ = pz - cos(ang) * hd
            tgtX = px; tgtY = py + 0.52f; tgtZ = pz
            fovDeg = 46f
        } else if (eng.demoMode) {
            camX = eng.camX; camY = eng.camY; camZ = eng.camZ
            tgtX = camX + sin(eng.camHeading) * 28f
            tgtY = camY - 6.5f
            tgtZ = camZ + cos(eng.camHeading) * 28f
            fovDeg = 52f
        } else {
            val spdNorm = (pCar.speed / 95f).coerceIn(0f, 1.2f)
            val shakeAmt = eng.camShake * 0.16f
            val sx = if (shakeAmt > 0.004f) sin(animTimeSec * 49f) * shakeAmt else 0f
            val sy = if (shakeAmt > 0.004f) cos(animTimeSec * 61f) * shakeAmt * 0.7f else 0f
            when (eng.cameraMode) {
                CameraMode.CHASE -> {
                    camX = eng.camX + sx; camY = eng.camY + sy; camZ = eng.camZ
                    tgtX = px + sin(ph) * 6.5f; tgtY = py + 0.85f; tgtZ = pz + cos(ph) * 6.5f
                    fovDeg = 48f + spdNorm * 14f + (if (pCar.boosting) 8f else 0f) + eng.cinematicFovPunch * 5f
                }
                CameraMode.HIGH_CHASE -> {
                    camX = eng.camX + sx; camY = eng.camY + sy; camZ = eng.camZ
                    tgtX = px + sin(ph) * 8f; tgtY = py + 0.6f; tgtZ = pz + cos(ph) * 8f
                    fovDeg = 52f + spdNorm * 10f
                }
                CameraMode.TV_POD -> {
                    camX = px - sin(ph) * 0.35f + sx * 0.4f; camY = py + 1.15f + sy * 0.3f; camZ = pz - cos(ph) * 0.35f
                    tgtX = px + sin(ph) * 24f; tgtY = py + 0.65f; tgtZ = pz + cos(ph) * 24f
                    fovDeg = 58f + spdNorm * 11f
                }
                CameraMode.COCKPIT -> {
                    camX = px + sin(ph) * 0.25f + sx * 0.4f; camY = py + 0.76f + sy * 0.3f; camZ = pz + cos(ph) * 0.25f
                    tgtX = px + sin(ph) * 26f; tgtY = py + 0.52f; tgtZ = pz + cos(ph) * 26f
                    fovDeg = 60f + spdNorm * 9f
                }
            }
        }

        val aspect = viewportW.toFloat() / max(1, viewportH).toFloat()
        Matrix.perspectiveM(projMat, 0, fovDeg.coerceIn(36f, 76f), aspect, 0.25f, 480f)
        setupCamera(camX, camY, camZ, tgtX, tgtY, tgtZ)

        val atm = AtmosphereManager.resolve(eng.track.definition.theme, eng.timeOfDayPreset)
        val weather = eng.weather.snapshot()
        val exposure = when {
            atm.isNight -> 1.35f
            eng.timeOfDayPreset == TimeOfDayPreset.SUNSET -> 1.12f
            else -> 1.02f
        }
        val fogDen = if (atm.isNight) 0.0046f else 0.0026f

        // 1. Sky Dome
        drawSkyDome(atm, weather, exposure)

        // 2. Textured 3D World & Scenery
        GLES30.glUseProgram(pbrProg)
        uploadGlobalPbr(camX, camY, camZ, atm, weather, fogDen, exposure)
        Matrix.setIdentityM(modelMat, 0)
        setModelUniforms()
        val ambientStartNs = System.nanoTime()
        drawTrackWorld(eng.phase, eng.countdownLights, atm)
        val ambientNs = System.nanoTime() - ambientStartNs

        // 3. All 4 Smooth-Normal 15.9k-triangle F1 Cars + Contact Shadows
        val cars = eng.cars
        for (i in cars.indices) {
            val c = cars[i]
            if (eng.cameraMode == CameraMode.COCKPIT && c.isPlayer && !photoMode && !eng.demoMode) continue
            val cx = c.interpX(eng.alpha); val cy = c.interpY(eng.alpha); val cz = c.interpZ(eng.alpha)
            val ch = c.interpHeading(eng.alpha)
            drawGroundShadow(cx, cy + 0.03f, cz, ch)
            val drsTgt = if (c.drsActive) 1f else 0f
            val curDrs = drsAnimMap[c.id] ?: drsTgt
            val nextDrs = curDrs + (drsTgt - curDrs) * 0.22f
            drsAnimMap[c.id] = nextDrs
            val brakeHeat = ((c.brakeTemp - 0.14f) / 0.86f).coerceIn(0f, 1f)
            val helmet = if (c.helmetColorArgb != 0L) c.helmetColorArgb else CarTextureAtlas.metaForTeam(c.teamId).helmetArgb
            val rainBlink = weather.wetness > 0.22f && ((animTimeSec * 6f).toInt() % 2 == 0)
            drawCar3D(
                x = cx, y = cy, z = cz, heading = ch,
                pitch = (c.bodyPitch + c.slopePitchRad * 0.3f) * 0.07f,
                roll = c.bodyRoll * 0.09f,
                heave = c.surfaceDisturbanceY * 0.6f - (c.suspCompressionF + c.suspCompressionR) * 0.25f,
                primaryArgb = c.colorArgb,
                accentArgb = c.accentArgb,
                teamId = c.teamId,
                helmetArgb = helmet,
                compoundArgb = c.tyreCompound.colorArgb,
                steerAngle = c.steerAngle,
                wheelSpin = c.wheelSpin,
                drsOpen = nextDrs,
                brakeHeat = brakeHeat,
                isBraking = c.isBraking,
                rainBlink = rainBlink || atm.floodlightsOn
            )
        }

        // 4. Soft Camera-Facing 3D Particles (smoke, rooster-tail spray, sparks, dust, exhaust flames) + Wind-Slanted Rain
        val particlesStartNs = System.nanoTime()
        drawParticlesAndRain(eng, camX, camY, camZ, tgtX - camX, tgtY - camY, tgtZ - camZ, weather)
        val particlesNs = System.nanoTime() - particlesStartNs

        val renderMs = (System.nanoTime() - startNs - ambientNs - particlesNs).coerceAtLeast(0L)
        eng.perfMonitor.drawOps = frameDraws
        eng.perfMonitor.triangles = frameTris
        eng.perfMonitor.renderWidthPx = viewportW
        eng.perfMonitor.renderHeightPx = viewportH
        eng.perfMonitor.pixelRatio = surfaceScale
        eng.perfMonitor.geometriesCount = trackBatch.geometryCount + carBatch.geometryCount + 3
        eng.perfMonitor.texturesCount = textures.textureCount
        eng.perfMonitor.recordStage(com.example.game.PerfMonitor.PerfStage.AMBIENT_ACTORS, ambientNs)
        eng.perfMonitor.recordStage(com.example.game.PerfMonitor.PerfStage.PARTICLES, particlesNs)
        eng.perfMonitor.recordStage(com.example.game.PerfMonitor.PerfStage.RENDER_SUBMIT, renderMs)
    }

    private fun setupCamera(camX: Float, camY: Float, camZ: Float, tgtX: Float, tgtY: Float, tgtZ: Float) {
        // RH LookAt on X-mirrored coordinates followed by diag(-1,1,1,1) keeps LH +X right matching physics!
        Matrix.setLookAtM(rawViewMat, 0, -camX, camY, camZ, -tgtX, tgtY, tgtZ, 0f, 1f, 0f)
        Matrix.multiplyMM(viewMat, 0, rawViewMat, 0, flipXMat, 0)
        Matrix.multiplyMM(vpMat, 0, projMat, 0, viewMat, 0)
        Matrix.invertM(invVpMat, 0, vpMat, 0)
    }

    private fun drawSkyDome(atm: AtmosphereProfile, weather: WeatherSnapshot, exposure: Float) {
        GLES30.glDepthMask(false)
        GLES30.glUseProgram(skyProg)
        GLES30.glUniformMatrix4fv(uSkyInvPv, 1, false, invVpMat, 0)
        setVec3Norm(uSkySunDir, atm.shadowDirX, (1f - atm.sunPosY * 0.55f).coerceIn(0.18f, 0.96f), 0.55f)
        setColorVec3(uSkySunCol, atm.sunColorArgb)
        setColorVec3(uSkyTop, atm.skyTopArgb)
        setColorVec3(uSkyHorizon, atm.skyBottomArgb)
        setColorVec3(uSkyGround, atm.groundArgb)
        GLES30.glUniform1f(uSkyTime, animTimeSec)
        GLES30.glUniform1f(uSkyRain, weather.rainIntensity)
        GLES30.glUniform1f(uSkyStar, atm.starAlpha)
        GLES30.glUniform1f(uSkyWind, weather.windSpeedMs)
        GLES30.glUniform1f(uSkyExp, exposure)
        GLES30.glBindVertexArray(skyQuadVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDepthMask(true)
        frameDraws++; frameTris += 2
    }

    private fun uploadGlobalPbr(
        camX: Float, camY: Float, camZ: Float,
        atm: AtmosphereProfile, weather: WeatherSnapshot,
        fogDensity: Float, exposure: Float
    ) {
        GLES30.glUniform3f(uPbrCamPos, camX, camY, camZ)
        setVec3Norm(uPbrSunDir, atm.shadowDirX, (1f - atm.sunPosY * 0.55f).coerceIn(0.24f, 0.96f), 0.55f)
        setColorVec3(uPbrSunCol, atm.sunColorArgb)
        setColorVec3(uPbrSkyTop, atm.skyTopArgb)
        setColorVec3(uPbrSkyHorizon, atm.skyBottomArgb)
        setColorVec3(uPbrGround, atm.groundArgb)
        setColorVec3(uPbrFogCol, atm.fogArgb)
        GLES30.glUniform1f(uPbrFogDen, fogDensity)
        GLES30.glUniform1f(uPbrExp, exposure)
        GLES30.glUniform1f(uPbrWet, weather.wetness)
        GLES30.glUniform1f(uPbrLineWet, weather.racingLineWetness)
        GLES30.glUniform1f(uPbrRain, weather.rainIntensity)
        GLES30.glUniform1f(uPbrTime, animTimeSec)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glUniform1i(uPbrTex, 0)
    }

    private fun drawTrackWorld(phase: RacePhase, lights: Int, atm: AtmosphereProfile) {
        GLES30.glUniform1i(uPbrIsCarbon, 0)
        GLES30.glUniform1i(uPbrIsFloor, 0)
        GLES30.glUniform1f(uPbrEmis, 0f)
        GLES30.glUniform1f(uPbrMetal, 0.0f)
        GLES30.glUniform1f(uPbrCC, 0.0f)

        // Asphalt racing surface (crisp dark motorsport tarmac with wet Fresnel reflections & drying racing line!)
        GLES30.glUniform1i(uPbrIsShadow, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.asphaltId)
        GLES30.glUniform1i(uPbrHasTex, 1)
        GLES30.glUniform1i(uPbrIsRoad, 1)
        GLES30.glUniform3f(uPbrBase, 0.72f, 0.74f, 0.78f)
        GLES30.glUniform1f(uPbrRough, 0.76f)
        trackBatch.roadMesh?.let { it.draw(); frameDraws++; frameTris += it.vertexCount / 3 }
        trackBatch.pitFloorMesh?.let { it.draw(); frameDraws++; frameTris += it.vertexCount / 3 }
        GLES30.glUniform1i(uPbrIsRoad, 0)

        // Checkered Start/Finish line
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.checkerId)
        GLES30.glUniform3f(uPbrBase, 1f, 1f, 1f)
        GLES30.glUniform1f(uPbrRough, 0.65f)
        trackBatch.checkerMesh?.let { it.draw(); frameDraws++; frameTris += it.vertexCount / 3 }

        // Raised 3D rumble kerbs
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.kerbId)
        GLES30.glUniform1f(uPbrRough, 0.58f)
        trackBatch.kerbMesh?.let { it.draw(); frameDraws++; frameTris += it.vertexCount / 3 }

        // Mowed stadium grass apron + wide flat world ground plane
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.grassId)
        GLES30.glUniform3f(uPbrBase, if (atm.isNight) 0.45f else 1f, if (atm.isNight) 0.52f else 1f, if (atm.isNight) 0.48f else 1f)
        GLES30.glUniform1f(uPbrRough, 0.92f)
        trackBatch.grassMesh?.let { it.draw(); frameDraws++; frameTris += it.vertexCount / 3 }
        trackBatch.groundMesh?.let { it.draw(); frameDraws++; frameTris += it.vertexCount / 3 }

        // Gravel traps
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.gravelId)
        GLES30.glUniform3f(uPbrBase, 1f, 1f, 1f)
        trackBatch.gravelMesh?.let { it.draw(); frameDraws++; frameTris += it.vertexCount / 3 }

        // 3D Concrete barriers & pit wall
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.concreteId)
        GLES30.glUniform1f(uPbrRough, 0.72f)
        trackBatch.barrierMesh?.let { it.draw(); frameDraws++; frameTris += it.vertexCount / 3 }

        // Untextured architectural, mountain ring & nature props
        GLES30.glUniform1i(uPbrHasTex, 0)
        setColorVec3(uPbrBase, atm.hillFarArgb); GLES30.glUniform1f(uPbrRough, 0.95f); GLES30.glUniform1f(uPbrMetal, 0.0f)
        trackBatch.mountainMesh?.let { it.draw(); frameDraws++; frameTris += it.vertexCount / 3 }
        // Architectural textured grandstands & pit garages (windows, racing fascia, dark bays!)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.buildingId)
        GLES30.glUniform1i(uPbrHasTex, 1)
        GLES30.glUniform3f(uPbrBase, 0.95f, 0.96f, 0.98f); GLES30.glUniform1f(uPbrRough, 0.52f); GLES30.glUniform1f(uPbrMetal, 0.25f)
        trackBatch.grandstandMesh?.let { it.draw(); frameDraws++; frameTris += it.vertexCount / 3 }
        GLES30.glUniform1i(uPbrHasTex, 0)

        GLES30.glUniform3f(uPbrBase, 0.72f, 0.24f, 0.28f); GLES30.glUniform1f(uPbrRough, 0.85f); GLES30.glUniform1f(uPbrMetal, 0.0f)
        trackBatch.crowdMesh?.let { it.draw(); frameDraws++; frameTris += it.vertexCount / 3 }

        GLES30.glUniform3f(uPbrBase, 0.12f, 0.28f, 0.14f); GLES30.glUniform1f(uPbrRough, 0.88f)
        trackBatch.foliageMesh?.let { it.draw(); frameDraws++; frameTris += it.vertexCount / 3 }

        GLES30.glUniform3f(uPbrBase, 0.24f, 0.16f, 0.10f); GLES30.glUniform1f(uPbrRough, 0.92f)
        trackBatch.trunkMesh?.let { it.draw(); frameDraws++; frameTris += it.vertexCount / 3 }

        GLES30.glUniform3f(uPbrBase, 0.34f, 0.38f, 0.44f); GLES30.glUniform1f(uPbrRough, 0.42f); GLES30.glUniform1f(uPbrMetal, 0.72f)
        trackBatch.metalMesh?.let { it.draw(); frameDraws++; frameTris += it.vertexCount / 3 }

        // Emissive sponsor bridges / floodlight banks
        val floodEmis = if (atm.floodlightsOn) 1.35f else 0f
        GLES30.glUniform3f(uPbrBase, 0.08f, 0.62f, 0.82f); GLES30.glUniform1f(uPbrRough, 0.38f); GLES30.glUniform1f(uPbrMetal, 0.15f)
        GLES30.glUniform3f(uPbrEmisCol, 1f, 0.96f, 0.84f); GLES30.glUniform1f(uPbrEmis, floodEmis * 0.6f)
        trackBatch.sponsorMesh?.let { it.draw(); frameDraws++; frameTris += it.vertexCount / 3 }

        // Live 3D Start/Finish Gantry light pods
        GLES30.glUniform1f(uPbrMetal, 0.0f); GLES30.glUniform1f(uPbrRough, 0.25f)
        for (l in 0 until 5) {
            val litRed = phase == RacePhase.COUNTDOWN && l < lights
            val litGreen = phase == RacePhase.GO
            when {
                litRed -> {
                    GLES30.glUniform3f(uPbrBase, 0.9f, 0.08f, 0.08f)
                    GLES30.glUniform3f(uPbrEmisCol, 1f, 0.1f, 0.1f)
                    GLES30.glUniform1f(uPbrEmis, 2.4f)
                }
                litGreen -> {
                    GLES30.glUniform3f(uPbrBase, 0.12f, 0.9f, 0.35f)
                    GLES30.glUniform3f(uPbrEmisCol, 0.15f, 1f, 0.4f)
                    GLES30.glUniform1f(uPbrEmis, 2.4f)
                }
                else -> {
                    GLES30.glUniform3f(uPbrBase, 0.08f, 0.09f, 0.11f)
                    GLES30.glUniform1f(uPbrEmis, 0f)
                }
            }
            val gm = trackBatch.gantryBulbs[l]
            if (gm.vertexCount > 0) { gm.draw(); frameDraws++; frameTris += gm.vertexCount / 3 }
        }
        GLES30.glUniform1f(uPbrEmis, 0f)
    }

    private fun drawGroundShadow(x: Float, y: Float, z: Float, heading: Float) {
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        Matrix.setIdentityM(modelMat, 0)
        Matrix.translateM(modelMat, 0, x, y, z)
        Matrix.rotateM(modelMat, 0, Math.toDegrees(heading.toDouble()).toFloat(), 0f, 1f, 0f)
        setModelUniforms()
        GLES30.glUniform1i(uPbrIsShadow, 1)
        shadowQuadMesh?.draw()
        GLES30.glUniform1i(uPbrIsShadow, 0)
        frameDraws++; frameTris += 2
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun drawCar3D(
        x: Float, y: Float, z: Float, heading: Float,
        pitch: Float, roll: Float, heave: Float,
        primaryArgb: Long, accentArgb: Long, teamId: String, helmetArgb: Long, compoundArgb: Long,
        steerAngle: Float, wheelSpin: Float, drsOpen: Float,
        brakeHeat: Float, isBraking: Boolean, rainBlink: Boolean
    ) {
        // Chassis model matrix (local +Z = nose, +X = right, +Y = up)
        Matrix.setIdentityM(modelMat, 0)
        Matrix.translateM(modelMat, 0, x, y + heave, z)
        Matrix.rotateM(modelMat, 0, Math.toDegrees(heading.toDouble()).toFloat(), 0f, 1f, 0f)
        if (abs(pitch) > 0.0005f) Matrix.rotateM(modelMat, 0, Math.toDegrees(pitch.toDouble()).toFloat(), 1f, 0f, 0f)
        if (abs(roll) > 0.0005f) Matrix.rotateM(modelMat, 0, Math.toDegrees(roll.toDouble()).toFloat(), 0f, 0f, 1f)
        setModelUniforms()

        GLES30.glUniform1i(uPbrHasTex, 0)
        GLES30.glUniform1i(uPbrIsRoad, 0)
        GLES30.glUniform1i(uPbrIsFloor, 0)

        for ((mat, gm) in carBatch.staticParts) {
            if (gm.vertexCount == 0) continue
            GLES30.glUniform1i(uPbrHasTex, 0)
            GLES30.glUniform1i(uPbrIsCarbon, 0)
            GLES30.glUniform1f(uPbrEmis, 0f)
            when (mat) {
                CarModel3D.PartMat.PAINT -> {
                    setColorVec3(uPbrBase, primaryArgb)
                    GLES30.glUniform1f(uPbrMetal, 0.22f)
                    GLES30.glUniform1f(uPbrRough, 0.24f)
                    GLES30.glUniform1f(uPbrCC, 1.0f)
                }
                CarModel3D.PartMat.SPONSOR_PANEL -> {
                    val meta = CarTextureAtlas.metaForTeam(teamId)
                    val liveryId = textures.liveryId(meta.teamId, primaryArgb, accentArgb, meta.number)
                    if (liveryId != 0) {
                        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, liveryId)
                        GLES30.glUniform1i(uPbrHasTex, 1)
                        GLES30.glUniform3f(uPbrBase, 1f, 1f, 1f)
                    } else {
                        setColorVec3(uPbrBase, accentArgb)
                    }
                    GLES30.glUniform1f(uPbrMetal, 0.12f)
                    GLES30.glUniform1f(uPbrRough, 0.32f)
                    GLES30.glUniform1f(uPbrCC, 0.72f)
                }
                CarModel3D.PartMat.ACCENT, CarModel3D.PartMat.NUMBER_PANEL -> {
                    setColorVec3(uPbrBase, accentArgb)
                    GLES30.glUniform1f(uPbrMetal, 0.14f)
                    GLES30.glUniform1f(uPbrRough, 0.26f)
                    GLES30.glUniform1f(uPbrCC, 0.90f)
                }
                CarModel3D.PartMat.CARBON, CarModel3D.PartMat.SUSPENSION -> {
                    GLES30.glUniform1i(uPbrIsCarbon, 1)
                    GLES30.glUniform3f(uPbrBase, 0.04f, 0.045f, 0.055f)
                    GLES30.glUniform1f(uPbrMetal, 0.12f)
                    GLES30.glUniform1f(uPbrRough, 0.34f)
                    GLES30.glUniform1f(uPbrCC, 0.45f)
                }
                CarModel3D.PartMat.MATTE_DARK -> {
                    GLES30.glUniform3f(uPbrBase, 0.02f, 0.022f, 0.028f)
                    GLES30.glUniform1f(uPbrMetal, 0.0f)
                    GLES30.glUniform1f(uPbrRough, 0.85f)
                    GLES30.glUniform1f(uPbrCC, 0.0f)
                }
                CarModel3D.PartMat.HELMET -> {
                    setColorVec3(uPbrBase, helmetArgb)
                    GLES30.glUniform1f(uPbrMetal, 0.30f)
                    GLES30.glUniform1f(uPbrRough, 0.16f)
                    GLES30.glUniform1f(uPbrCC, 1.0f)
                }
                CarModel3D.PartMat.VISOR -> {
                    GLES30.glUniform3f(uPbrBase, 0.02f, 0.04f, 0.09f)
                    GLES30.glUniform1f(uPbrMetal, 0.95f)
                    GLES30.glUniform1f(uPbrRough, 0.05f)
                    GLES30.glUniform1f(uPbrCC, 1.0f)
                }
                CarModel3D.PartMat.EXHAUST -> {
                    GLES30.glUniform3f(uPbrBase, 0.32f, 0.36f, 0.46f)
                    GLES30.glUniform1f(uPbrMetal, 0.92f)
                    GLES30.glUniform1f(uPbrRough, 0.28f)
                    GLES30.glUniform1f(uPbrCC, 0.0f)
                }
                CarModel3D.PartMat.RAIN_LIGHT -> {
                    val lit = if (isBraking) 3.2f else if (rainBlink) 2.2f else 0.1f
                    GLES30.glUniform3f(uPbrBase, 0.8f, 0.04f, 0.04f)
                    GLES30.glUniform3f(uPbrEmisCol, 1f, 0.08f, 0.05f)
                    GLES30.glUniform1f(uPbrEmis, lit)
                    GLES30.glUniform1f(uPbrMetal, 0.0f)
                    GLES30.glUniform1f(uPbrRough, 0.18f)
                    GLES30.glUniform1f(uPbrCC, 0.5f)
                }
                CarModel3D.PartMat.BRAKE_DISC -> {
                    GLES30.glUniform3f(uPbrBase, 0.26f, 0.28f, 0.32f)
                    GLES30.glUniform3f(uPbrEmisCol, 1.0f, 0.28f, 0.04f)
                    GLES30.glUniform1f(uPbrEmis, brakeHeat * 3.0f)
                    GLES30.glUniform1f(uPbrMetal, 0.85f)
                    GLES30.glUniform1f(uPbrRough, 0.35f)
                    GLES30.glUniform1f(uPbrCC, 0.0f)
                }
                CarModel3D.PartMat.BRAKE_CALIPER -> {
                    GLES30.glUniform3f(uPbrBase, 0.78f, 0.06f, 0.06f)
                    GLES30.glUniform1f(uPbrMetal, 0.25f)
                    GLES30.glUniform1f(uPbrRough, 0.28f)
                    GLES30.glUniform1f(uPbrCC, 0.7f)
                }
                else -> {
                    GLES30.glUniform3f(uPbrBase, 0.45f, 0.48f, 0.54f)
                    GLES30.glUniform1f(uPbrMetal, 0.88f)
                    GLES30.glUniform1f(uPbrRough, 0.26f)
                    GLES30.glUniform1f(uPbrCC, 0.0f)
                }
            }
            gm.draw()
            frameDraws++; frameTris += gm.vertexCount / 3
        }

        // Animated DRS upper rear-wing flap
        carBatch.drsFlapMesh?.let { flap ->
            if (flap.vertexCount > 0) {
                Matrix.setIdentityM(childMat, 0)
                Matrix.translateM(childMat, 0, 0f, CarModel3D.DRS_PIVOT_Y, CarModel3D.DRS_PIVOT_Z)
                Matrix.rotateM(childMat, 0, drsOpen * 38f, 1f, 0f, 0f)
                Matrix.translateM(childMat, 0, 0f, -CarModel3D.DRS_PIVOT_Y, -CarModel3D.DRS_PIVOT_Z)
                Matrix.multiplyMM(mvpMat, 0, modelMat, 0, childMat, 0)
                pushModelMatrix(mvpMat)
                GLES30.glUniform1i(uPbrIsCarbon, 0)
                setColorVec3(uPbrBase, if (drsOpen > 0.35f) 0xFF00E5FFL else accentArgb)
                GLES30.glUniform1f(uPbrMetal, 0.16f); GLES30.glUniform1f(uPbrRough, 0.24f); GLES30.glUniform1f(uPbrCC, 0.9f)
                GLES30.glUniform1f(uPbrEmis, 0f)
                flap.draw()
                frameDraws++; frameTris += flap.vertexCount / 3
            }
        }

        // 4 independent steering & spinning 3D textured wheels (mounted directly to world axle plane y = wheelR)
        val baseHdgDeg = Math.toDegrees(heading.toDouble()).toFloat()
        val spinDeg = Math.toDegrees((wheelSpin * 1.4f).toDouble()).toFloat()
        for (wi in 0 until 4) {
            val isFront = wi < 2
            val lx = wheelXs[wi]; val ly = wheelRs[wi]; val lz = wheelZs[wi]
            val steerDeg = if (isFront) Math.toDegrees(steerAngle.toDouble()).toFloat() else 0f

            Matrix.setIdentityM(modelMat, 0)
            Matrix.translateM(modelMat, 0, x, y, z)
            Matrix.rotateM(modelMat, 0, baseHdgDeg, 0f, 1f, 0f)
            Matrix.translateM(modelMat, 0, lx, ly, lz)
            if (steerDeg != 0f) Matrix.rotateM(modelMat, 0, steerDeg, 0f, 1f, 0f)
            Matrix.rotateM(modelMat, 0, spinDeg, 1f, 0f, 0f)
            setModelUniforms()

            GLES30.glUniform1i(uPbrIsCarbon, 0)
            GLES30.glUniform1f(uPbrEmis, 0f)
            GLES30.glUniform1f(uPbrCC, 0.0f)

            // Crowned tread rubber
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.tyreTreadId)
            GLES30.glUniform1i(uPbrHasTex, 1)
            GLES30.glUniform3f(uPbrBase, 1f, 1f, 1f)
            GLES30.glUniform1f(uPbrMetal, 0f); GLES30.glUniform1f(uPbrRough, 0.86f)
            (if (isFront) carBatch.wheelTreadFront else carBatch.wheelTreadRear)?.let { it.draw(); frameDraws++; frameTris += it.vertexCount / 3 }

            // Sidewall with "APEX ZERO" lettering & compound arc tinted by active compound color
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.tyreSidewallId)
            val tint = if (compoundArgb == 0xFFFF2A2AL) 0xFFFF8A8AL else 0xFF8EF5B0L
            setColorVec3(uPbrBase, tint)
            GLES30.glUniform1f(uPbrRough, 0.72f)
            (if (isFront) carBatch.wheelSidewallFront else carBatch.wheelSidewallRear)?.let { it.draw(); frameDraws++; frameTris += it.vertexCount / 3 }

            // Machined 10-spoke alloy rim & dark inner barrel
            GLES30.glUniform1i(uPbrHasTex, 0)
            GLES30.glUniform3f(uPbrBase, 0.68f, 0.72f, 0.80f)
            GLES30.glUniform1f(uPbrMetal, 0.94f); GLES30.glUniform1f(uPbrRough, 0.20f)
            (if (isFront) carBatch.wheelRimFront else carBatch.wheelRimRear)?.let { it.draw(); frameDraws++; frameTris += it.vertexCount / 3 }

            // Anodized F1 center-lock wheel nut (red left, blue right)
            if (lx < 0f) GLES30.glUniform3f(uPbrBase, 0.86f, 0.08f, 0.08f) else GLES30.glUniform3f(uPbrBase, 0.08f, 0.34f, 0.92f)
            GLES30.glUniform1f(uPbrMetal, 0.82f); GLES30.glUniform1f(uPbrRough, 0.22f)
            (if (isFront) carBatch.wheelNutFront else carBatch.wheelNutRear)?.let { it.draw(); frameDraws++; frameTris += it.vertexCount / 3 }

            // Glowing carbon-ceramic brake rotor behind spokes
            if (brakeHeat > 0.1f) {
                GLES30.glUniform3f(uPbrBase, 0.22f, 0.18f, 0.16f)
                GLES30.glUniform3f(uPbrEmisCol, 1.0f, 0.28f, 0.03f)
                GLES30.glUniform1f(uPbrEmis, brakeHeat * 3.4f)
                carBatch.brakeDiscMesh?.let { it.draw(); frameDraws++; frameTris += it.vertexCount / 3 }
                GLES30.glUniform1f(uPbrEmis, 0f)
            }
        }
    }

    private fun drawParticlesAndRain(
        eng: GameEngine,
        camX: Float, camY: Float, camZ: Float,
        dirX: Float, dirY: Float, dirZ: Float,
        weather: WeatherSnapshot
    ) {
        val dLen = max(1e-4f, sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ))
        val fx = dirX / dLen; val fy = dirY / dLen; val fz = dirZ / dLen
        // Right vector in LH screen space
        var rx = -fz; var rz = fx
        val rLen = max(1e-4f, sqrt(rx * rx + rz * rz))
        rx /= rLen; rz /= rLen
        val ux = fy * rz; val uy = fz * rx - fx * rz; val uz = -fy * rx

        var qCount = 0
        fun emitBillboard(px: Float, py: Float, pz: Float, halfW: Float, halfH: Float, r: Float, g: Float, b: Float, a: Float) {
            if (qCount >= maxPartQuads) return
            val x0 = px - rx * halfW - ux * halfH; val y0 = py - uy * halfH; val z0 = pz - rz * halfW - uz * halfH
            val x1 = px + rx * halfW - ux * halfH; val y1 = py - uy * halfH; val z1 = pz + rz * halfW - uz * halfH
            val x2 = px + rx * halfW + ux * halfH; val y2 = py + uy * halfH; val z2 = pz + rz * halfW + uz * halfH
            val x3 = px - rx * halfW + ux * halfH; val y3 = py + uy * halfH; val z3 = pz - rz * halfW + uz * halfH
            var k = qCount * 54
            fun v(vx: Float, vy: Float, vz: Float, u: Float, vv: Float) {
                partArray[k++] = vx; partArray[k++] = vy; partArray[k++] = vz
                partArray[k++] = u; partArray[k++] = vv
                partArray[k++] = r; partArray[k++] = g; partArray[k++] = b; partArray[k++] = a
            }
            v(x0, y0, z0, 0f, 0f); v(x1, y1, z1, 1f, 0f); v(x2, y2, z2, 1f, 1f)
            v(x0, y0, z0, 0f, 0f); v(x2, y2, z2, 1f, 1f); v(x3, y3, z3, 0f, 1f)
            qCount++
        }

        val items = eng.particles.items
        val lim = eng.particles.activeParticleLimit
        for (i in 0 until lim) {
            val p = items[i]
            if (!p.active || p.maxLife <= 0f) continue
            val life = (1f - p.life / p.maxLife).coerceIn(0f, 1f)
            if (life <= 0.02f) continue
            val sz = p.size * 1.15f
            when (p.kind) {
                ParticleKind.SMOKE -> emitBillboard(p.x, p.y, p.z, sz, sz, 0.85f, 0.88f, 0.92f, life * 0.42f)
                ParticleKind.SPRAY -> emitBillboard(p.x, p.y, p.z, sz * 1.25f, sz * 1.1f, 0.82f, 0.92f, 1.0f, life * 0.48f)
                ParticleKind.DUST -> emitBillboard(p.x, p.y, p.z, sz * 1.3f, sz, 0.78f, 0.65f, 0.48f, life * 0.50f)
                ParticleKind.SPARK -> emitBillboard(p.x, p.y, p.z, sz * 0.75f, sz * 0.75f, 1.0f, 0.78f, 0.22f, life * 0.95f)
                ParticleKind.FLAME, ParticleKind.BACKFIRE -> {
                    if (p.isCoolFlame) emitBillboard(p.x, p.y, p.z, sz, sz, 0.22f, 0.82f, 1.0f, life * 0.92f)
                    else emitBillboard(p.x, p.y, p.z, sz, sz, 1.0f, 0.48f, 0.08f, life * 0.92f)
                }
                ParticleKind.HEAT -> emitBillboard(p.x, p.y, p.z, sz, sz, 1f, 1f, 1f, life * 0.09f)
                ParticleKind.DEBRIS -> emitBillboard(p.x, p.y, p.z, sz * 0.5f, sz * 0.5f, 0.88f, 0.14f, 0.18f, life)
            }
        }

        // Wind-slanted 3D rain streaks around camera volume
        val rain = weather.rainIntensity
        if (rain > 0.06f) {
            val drops = (rain * 90f).toInt().coerceAtLeast(10).coerceAtMost(maxPartQuads - qCount)
            val wX = sin(weather.windDirRad) * weather.windSpeedMs * 0.08f
            val wZ = cos(weather.windDirRad) * weather.windSpeedMs * 0.08f
            for (di in 0 until drops) {
                val px = camX + (((di * 37.3f + animTimeSec * 4.5f) % 28f) - 14f) + fx * 10f
                val py = camY - 2f + (((di * 19.7f - animTimeSec * (22f + rain * 12f)) % 14f) + 14f) % 14f
                val pz = camZ + (((di * 29.1f) % 28f) - 14f) + fz * 10f
                emitBillboard(px + wX, py, pz + wZ, 0.03f, 0.55f + rain * 0.35f, 0.84f, 0.93f, 1.0f, 0.28f + rain * 0.28f)
            }
        }

        if (qCount == 0) return
        val floats = qCount * 54
        partBuf.clear()
        partBuf.put(partArray, 0, floats).position(0)

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        GLES30.glUseProgram(partProg)
        GLES30.glUniformMatrix4fv(uPartVp, 1, false, vpMat, 0)
        GLES30.glBindVertexArray(partVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, partVbo)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, floats * 4, partBuf)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, qCount * 6)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
        frameDraws++; frameTris += qCount * 2
    }

    private fun setModelUniforms() = pushModelMatrix(modelMat)

    private fun pushModelMatrix(m: FloatArray) {
        Matrix.multiplyMM(mvpMat, 0, vpMat, 0, m, 0)
        GLES30.glUniformMatrix4fv(uPbrMvp, 1, false, mvpMat, 0)
        GLES30.glUniformMatrix4fv(uPbrModel, 1, false, m, 0)
        normalMat[0] = m[0]; normalMat[1] = m[1]; normalMat[2] = m[2]
        normalMat[3] = m[4]; normalMat[4] = m[5]; normalMat[5] = m[6]
        normalMat[6] = m[8]; normalMat[7] = m[9]; normalMat[8] = m[10]
        GLES30.glUniformMatrix3fv(uPbrNormalMat, 1, false, normalMat, 0)
    }

    private fun setVec3Norm(loc: Int, x: Float, y: Float, z: Float) {
        val len = max(1e-4f, sqrt(x * x + y * y + z * z))
        GLES30.glUniform3f(loc, x / len, y / len, z / len)
    }

    private fun setColorVec3(loc: Int, argb: Long) {
        // Convert sRGB ARGB into linear space so ACES lighting stays rich & filmic
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        GLES30.glUniform3f(loc, r * r, g * g, b * b)
    }

    private fun cacheUniforms() {
        uSkyInvPv = GLES30.glGetUniformLocation(skyProg, "uInvProjView")
        uSkySunDir = GLES30.glGetUniformLocation(skyProg, "uSunDir")
        uSkySunCol = GLES30.glGetUniformLocation(skyProg, "uSunColor")
        uSkyTop = GLES30.glGetUniformLocation(skyProg, "uSkyTop")
        uSkyHorizon = GLES30.glGetUniformLocation(skyProg, "uSkyHorizon")
        uSkyGround = GLES30.glGetUniformLocation(skyProg, "uGroundColor")
        uSkyTime = GLES30.glGetUniformLocation(skyProg, "uTime")
        uSkyRain = GLES30.glGetUniformLocation(skyProg, "uRain")
        uSkyStar = GLES30.glGetUniformLocation(skyProg, "uStarAlpha")
        uSkyWind = GLES30.glGetUniformLocation(skyProg, "uWindMs")
        uSkyExp = GLES30.glGetUniformLocation(skyProg, "uExposure")

        uPbrMvp = GLES30.glGetUniformLocation(pbrProg, "uMvp")
        uPbrModel = GLES30.glGetUniformLocation(pbrProg, "uModel")
        uPbrNormalMat = GLES30.glGetUniformLocation(pbrProg, "uNormalMat")
        uPbrCamPos = GLES30.glGetUniformLocation(pbrProg, "uCamPos")
        uPbrSunDir = GLES30.glGetUniformLocation(pbrProg, "uSunDir")
        uPbrSunCol = GLES30.glGetUniformLocation(pbrProg, "uSunColor")
        uPbrSkyTop = GLES30.glGetUniformLocation(pbrProg, "uSkyTop")
        uPbrSkyHorizon = GLES30.glGetUniformLocation(pbrProg, "uSkyHorizon")
        uPbrGround = GLES30.glGetUniformLocation(pbrProg, "uGroundColor")
        uPbrFogCol = GLES30.glGetUniformLocation(pbrProg, "uFogColor")
        uPbrFogDen = GLES30.glGetUniformLocation(pbrProg, "uFogDensity")
        uPbrExp = GLES30.glGetUniformLocation(pbrProg, "uExposure")
        uPbrBase = GLES30.glGetUniformLocation(pbrProg, "uBaseColor")
        uPbrMetal = GLES30.glGetUniformLocation(pbrProg, "uMetallic")
        uPbrRough = GLES30.glGetUniformLocation(pbrProg, "uRoughness")
        uPbrCC = GLES30.glGetUniformLocation(pbrProg, "uClearcoat")
        uPbrEmis = GLES30.glGetUniformLocation(pbrProg, "uEmissive")
        uPbrEmisCol = GLES30.glGetUniformLocation(pbrProg, "uEmissiveColor")
        uPbrTex = GLES30.glGetUniformLocation(pbrProg, "uAlbedoMap")
        uPbrHasTex = GLES30.glGetUniformLocation(pbrProg, "uHasTex")
        uPbrIsCarbon = GLES30.glGetUniformLocation(pbrProg, "uIsCarbon")
        uPbrIsRoad = GLES30.glGetUniformLocation(pbrProg, "uIsRoad")
        uPbrIsFloor = GLES30.glGetUniformLocation(pbrProg, "uIsShowroomFloor")
        uPbrIsShadow = GLES30.glGetUniformLocation(pbrProg, "uIsShadow")
        uPbrWet = GLES30.glGetUniformLocation(pbrProg, "uWetness")
        uPbrLineWet = GLES30.glGetUniformLocation(pbrProg, "uLineWetness")
        uPbrRain = GLES30.glGetUniformLocation(pbrProg, "uRain")
        uPbrTime = GLES30.glGetUniformLocation(pbrProg, "uTime")

        uPartVp = GLES30.glGetUniformLocation(partProg, "uVp")
    }

    fun release() {
        glReady = false
        carBatch.release()
        trackBatch.release()
        showroomFloorMesh?.release(); showroomFloorMesh = null
        shadowQuadMesh?.release(); shadowQuadMesh = null
        textures.release()
        if (skyProg != 0) { GLES30.glDeleteProgram(skyProg); skyProg = 0 }
        if (pbrProg != 0) { GLES30.glDeleteProgram(pbrProg); pbrProg = 0 }
        if (partProg != 0) { GLES30.glDeleteProgram(partProg); partProg = 0 }
        if (skyQuadVbo != 0) { GLES30.glDeleteBuffers(1, intArrayOf(skyQuadVbo), 0); skyQuadVbo = 0 }
        if (skyQuadVao != 0) { GLES30.glDeleteVertexArrays(1, intArrayOf(skyQuadVao), 0); skyQuadVao = 0 }
        if (partVbo != 0) { GLES30.glDeleteBuffers(1, intArrayOf(partVbo), 0); partVbo = 0 }
        if (partVao != 0) { GLES30.glDeleteVertexArrays(1, intArrayOf(partVao), 0); partVao = 0 }
    }
}
