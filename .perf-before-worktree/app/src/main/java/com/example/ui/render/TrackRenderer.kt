package com.example.ui.render

import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import com.example.game.AtmosphereProfile
import com.example.game.CameraMode
import com.example.game.GameConfig
import com.example.game.GraphicsQuality
import com.example.game.PerfMonitor
import com.example.game.RacePhase
import com.example.game.TimeOfDayPreset
import com.example.game.WeatherSnapshot
import com.example.game.effects.ParticleKind
import com.example.game.effects.Particles
import com.example.game.track.TrackGenerator
import com.example.game.track.TrackSample
import com.example.game.vehicle.Vehicle
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * High-performance procedural 3D-projected track renderer.
 * Batches ground, asphalt, kerb, line, pit, skid, particle, star, cloud, and post-FX
 * layers into reused native android.graphics.Path / Paint objects inside minimal
 * drawIntoCanvas passes — cutting ~800+ per-frame Compose drawPath calls down to ~35.
 */
class TrackRenderer {
    private val hills = Path()
    private val shaftPath = Path()
    private val rainPath = Path()
    private val rainStroke = Stroke(width = 1.6f)
    private val proj = SceneProjector()
    private val carOrder = ArrayList<Vehicle>(4)
    private val carDepths = FloatArray(4)
    private val stats = IntArray(2) // [0] = drawOps, [1] = triangles
    private val skyEnvCache = SkyEnvironmentCache()
    private var lastPresentedDrawNs = 0L

    // Reused native Canvas paints & batched layer paths (zero steady-state GC allocation)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val wallPath = android.graphics.Path()
    private val ovalRect = android.graphics.RectF()

    // Batched ground layer paths (Pass A: ~20 native drawPath calls total instead of ~700!)
    private val grassAPath = android.graphics.Path()
    private val grassBPath = android.graphics.Path()
    private val gravelAPath = android.graphics.Path()
    private val gravelBPath = android.graphics.Path()
    private val runoffPath = android.graphics.Path()
    private val kerbAPath = android.graphics.Path()
    private val kerbBPath = android.graphics.Path()
    private val kerbGlowAPath = android.graphics.Path()
    private val kerbGlowBPath = android.graphics.Path()
    private val roadAPath = android.graphics.Path()
    private val roadBPath = android.graphics.Path()
    private val dustPath = android.graphics.Path()
    private val groovePath = android.graphics.Path()
    private val patchPath = android.graphics.Path()
    private val jointPath = android.graphics.Path()
    private val wetSheenPath = android.graphics.Path()
    private val wetReflectPath = android.graphics.Path()
    private val edgeLinePath = android.graphics.Path()
    private val centerDashPath = android.graphics.Path()
    private val pitBgPath = android.graphics.Path()
    private val pitBoxBgPath = android.graphics.Path()
    private val pitStripeCyanPath = android.graphics.Path()
    private val pitStripeAmberPath = android.graphics.Path()
    private val pitBoxGlowPath = android.graphics.Path()
    private val pitBoxInnerPath = android.graphics.Path()
    private val pitMarkPath = android.graphics.Path()
    private val gridMarkPath = android.graphics.Path()
    private val checkerLightPath = android.graphics.Path()
    private val checkerDarkPath = android.graphics.Path()
    private val wallAoPath = android.graphics.Path()
    private val birdNativePath = android.graphics.Path()

    // Pre-allocated scratch buffers for projecting track segment wall offsets & deferred outer props
    private val segIndices = IntArray(180)
    private val segEnds = IntArray(180)
    private val segSteps = IntArray(180)
    private val segOffsets = IntArray(180)
    private val outerPropVis = IntArray(180)
    // Sutherland-Hodgman near-plane clip scratch buffers (max 5 verts after clipping a quad)
    private val clipInX = FloatArray(8); private val clipInY = FloatArray(8); private val clipInZ = FloatArray(8)
    private val clipOutX = FloatArray(8); private val clipOutY = FloatArray(8); private val clipOutZ = FloatArray(8)

    // Pre-allocated color ints & Compose Colors
    private val runoffColorInt = 0xFF354556.toInt()
    private val dustColorInt = 0x14D8CBB8
    private val grooveColorInt = 0x28000000
    private val patchColorInt = 0x2A0B0E14
    private val jointColorInt = 0x16000000
    private val edgeLineColorInt = 0xE2F4F6F9.toInt()
    private val centerDashColorInt = 0x4AFFFFFF
    private val pitBgInt = 0xFF1A2029.toInt()
    private val pitBoxBgInt = 0xFF1F2D3D.toInt()
    private val pitCyanInt = 0xFF00E5FF.toInt()
    private val pitAmberInt = 0xFFFACC15.toInt()
    private val pitBoxGlowInt = 0x88FACC15.toInt()
    private val pitBoxInnerInt = 0x4400E5FF
    private val pitMarkInt = 0xAAFACC15.toInt()
    private val gridMarkInt = 0xCCF4F6F9.toInt()
    private val checkerLightInt = 0xFFF4F6F9.toInt()
    private val checkerDarkInt = 0xFF0E1116.toInt()
    private val wallAoInt = 0x46000000
    private val boostCyanOverlay = Color(0x1600E5FF)
    private val impactFlashRgb = 0xFFE5B4
    private val filmGrainInt = 0x0CFFFFFF
    private val hazeColorInt = 0x0CFFFFFF

    // Cached brushes to eliminate steady-state per-frame allocations
    private var cachedSkyKey = 0L
    private var cachedSkyBrush: Brush? = null
    private var cachedFogKey = 0L
    private var cachedFogBrush: Brush? = null
    private var cachedGroundFogKey = 0L
    private var cachedGroundFogBrush: Brush? = null
    private var cachedSunBrush: Brush? = null
    private var cachedSunKey = 0L
    private var cachedBoostKey = 0
    private var cachedBoostBrush: Brush? = null
    private var cachedVignetteKey = 0
    private var cachedVignetteBrush: Brush? = null
    private var cachedLeaderCode = ""
    private var cachedLeaderText = ""
    private var cachedLapNumber = -1
    private var cachedLapText = ""

    fun dispose() {
        skyEnvCache.dispose()
        CarRenderer.dispose()
        TrackTextureCache.dispose()
        clearBrushes()
    }

    /** Safe recovery after OS trimMemory / context-loss equivalent: drops cached brushes & atlases cleanly. */
    fun recoverFromTrim() {
        clearBrushes()
        CarTextureAtlas.trimMemory()
        TrackTextureCache.trimMemory()
    }

    private fun clearBrushes() {
        cachedSkyBrush = null; cachedSkyKey = 0L
        cachedFogBrush = null; cachedFogKey = 0L
        cachedGroundFogBrush = null; cachedGroundFogKey = 0L
        cachedSunBrush = null; cachedSunKey = 0L
        cachedBoostBrush = null; cachedBoostKey = 0
        cachedVignetteBrush = null; cachedVignetteKey = 0
    }

    fun draw(
        scope: DrawScope,
        track: TrackGenerator,
        cars: List<Vehicle>,
        player: Vehicle,
        particles: Particles,
        camX: Float, camY: Float, camZ: Float, camHeading: Float, camShake: Float,
        camHintIndex: Int,
        alpha: Float,
        cameraMode: CameraMode,
        quality: GraphicsQuality,
        timeOfDay: TimeOfDayPreset,
        phase: RacePhase,
        lights: Int,
        timeSec: Float,
        leaderCode: String,
        lapNumber: Int,
        perfMonitor: PerfMonitor,
        weather: WeatherSnapshot = WeatherSnapshot(),
        impactFlash: Float = 0f,
        fovPunch: Float = 0f
    ) {
        val renderStartNs = System.nanoTime()
        val w = scope.size.width; val h = scope.size.height
        if (w < 10f || h < 10f) return
        if (lastPresentedDrawNs != 0L) {
            perfMonitor.recordPresentedFrame((renderStartNs - lastPresentedDrawNs) / 1_000_000_000f)
        }
        lastPresentedDrawNs = renderStartNs
        stats[0] = 0; stats[1] = 0

        CarTextureAtlas.applyQuality(quality)
        TrackTextureCache.applyQuality(quality)
        val th = track.definition.theme
        val atm = AtmosphereManager.resolve(th, timeOfDay)
        val rig = skyEnvCache.ensureReady(atm, timeOfDay, quality)
        val envSkyReflect = skyEnvCache.sampleEnv(0.28f)
        val envHorizonReflect = skyEnvCache.sampleEnv(0.56f)
        perfMonitor.textureMemoryBytes = skyEnvCache.memoryBytes + CarTextureAtlas.memoryBytes + TrackTextureCache.memoryBytes
        perfMonitor.envMapSize = skyEnvCache.envSize
        perfMonitor.texturesCount = TrackTextureCache.textureCount + 2
        perfMonitor.geometriesCount = 3
        perfMonitor.renderWidthPx = w.toInt()
        perfMonitor.renderHeightPx = h.toInt()

        val rain = weather.rainIntensity.coerceIn(0f, 1f)
        val wet = weather.wetness.coerceIn(0f, 1f)
        val lineWet = weather.racingLineWetness.coerceIn(0f, wet)
        val windMs = weather.windSpeedMs.coerceIn(0f, 14f)
        val relWindLat = sin(weather.windDirRad - camHeading) * windMs
        val relWindHead = -cos(weather.windDirRad - camHeading) * windMs
        val trackHotFrac = ((weather.trackTempC - 28f) / 18f).coerceIn(0f, 1f)
        val speedNorm = (player.speed / 100f).coerceIn(0f, 1.25f)
        val baseFov = when (cameraMode) {
            CameraMode.CHASE -> 0.94f - speedNorm * 0.14f - (if (player.boosting) 0.09f else 0f)
            CameraMode.HIGH_CHASE -> 0.96f - speedNorm * 0.11f - (if (player.boosting) 0.07f else 0f)
            CameraMode.TV_POD -> 0.88f - speedNorm * 0.10f - (if (player.boosting) 0.06f else 0f)
            CameraMode.COCKPIT -> 0.85f - speedNorm * 0.06f
        }
        val fov = (baseFov - fovPunch * 0.09f).coerceAtLeast(0.66f)
        val pitch = when (cameraMode) {
            CameraMode.CHASE -> 0.42f
            CameraMode.HIGH_CHASE -> 0.50f
            CameraMode.TV_POD -> 0.44f
            CameraMode.COCKPIT -> 0.47f
        }
        proj.configure(w, h, camX, camY, camZ, camHeading, fov, pitch, camShake, timeSec)
        val hz = proj.horizonY

        // Multi-stop ACES tone-mapped sky endpoints
        val gradedSkyTop = SkyEnvironmentCache.applyAcesToneAndGrade(atm.skyTopArgb, rig.exposure, rig.gradeWarmth, rig.gradeContrast)
        val gradedSkyBot = SkyEnvironmentCache.applyAcesToneAndGrade(atm.skyBottomArgb, rig.exposure, rig.gradeWarmth, rig.gradeContrast)
        val gradedSkyMid = SkyEnvironmentCache.lerpArgb(gradedSkyTop, gradedSkyBot, 0.52f)
        val gradedHorizonGlow = SkyEnvironmentCache.lerpArgb(gradedSkyBot, rig.sunColorArgb, if (atm.isNight) 0.06f else 0.28f)

        val skyKey = (gradedSkyTop xor (gradedSkyBot shl 1)) + hz.toInt().toLong() * 31L
        if (cachedSkyKey != skyKey || cachedSkyBrush == null) {
            cachedSkyKey = skyKey
            cachedSkyBrush = Brush.verticalGradient(
                0f to Color(gradedSkyTop),
                0.55f to Color(gradedSkyMid),
                0.86f to Color(gradedSkyBot),
                1.0f to Color(gradedHorizonGlow),
                startY = 0f,
                endY = hz + 24f
            )
        }
        val fogKey = (atm.fogArgb * 31L) + hz.toInt().toLong() * 17L + atm.fogAlpha.toBits().toLong()
        if (cachedFogKey != fogKey || cachedFogBrush == null) {
            cachedFogKey = fogKey
            cachedFogBrush = Brush.verticalGradient(
                listOf(Color.Transparent, Color(atm.fogArgb).copy(alpha = atm.fogAlpha), Color.Transparent),
                (hz - 44f).coerceAtLeast(0f), hz + 76f
            )
        }

        if (cachedLeaderCode != leaderCode) {
            cachedLeaderCode = leaderCode
            cachedLeaderText = "P1 $leaderCode"
        }
        if (cachedLapNumber != lapNumber) {
            cachedLapNumber = lapNumber
            cachedLapText = "LAP $lapNumber/${GameConfig.TOTAL_LAPS}"
        }
        val leaderText = cachedLeaderText
        val lapText = cachedLapText
        var ambientPreNs = 0L
        var propsNs = 0L

        with(scope) {
            // 1. Sky gradient + storm overcast darkening when rain hits
            drawRect(cachedSkyBrush!!, size = Size(w, hz + 22f))
            if (rain > 0.05f) {
                val rAlpha = (rain * 0.56f * 255f).toInt().coerceIn(0, 255)
                drawRect(Color((rAlpha shl 24) or 0x1A2433), size = Size(w, hz + 22f))
            }
            stats[0] += 1; stats[1] += 2

            // Stars for Night & Sunset presets (single native pass)
            if (atm.starAlpha > 0.05f) {
                drawIntoCanvas { canvas ->
                    val nc = canvas.nativeCanvas
                    for (i in 0..38) {
                        val sx = ((i * 197 + 41) % 1000) / 1000f * w
                        val sy = ((i * 89 + 17) % 1000) / 1000f * (hz * 0.72f)
                        val tw = ((0.35f + 0.65f * abs(sin(timeSec * 1.9f + i))) * atm.starAlpha * 255f).toInt().coerceIn(0, 255)
                        fillPaint.color = (tw shl 24) or 0xFFFFFF
                        nc.drawCircle(sx, sy, if (i % 7 == 0) 2.0f else 1.2f, fillPaint)
                    }
                }
                stats[0] += 1
            }

            // 2. Sun / Moon glow & halo (unit-radius brush keyed only by color; positioned via transform)
            val sunX = (w * 0.5f - (camHeading / 6.2831855f) * w + w * 2f) % w
            val sunY = hz * atm.sunPosY
            val sr = minOf(w, h) * 0.062f
            val haloR = sr * 3.4f
            if (cachedSunKey != atm.sunColorArgb || cachedSunBrush == null) {
                cachedSunKey = atm.sunColorArgb
                cachedSunBrush = Brush.radialGradient(
                    listOf(Color(atm.sunColorArgb).copy(alpha = 0.68f), Color.Transparent),
                    Offset.Zero,
                    SUN_BRUSH_RADIUS
                )
            }
            val sunScale = haloR / SUN_BRUSH_RADIUS
            withTransform({
                translate(left = sunX, top = sunY)
                scale(scaleX = sunScale, scaleY = sunScale, pivot = Offset.Zero)
            }) {
                drawCircle(cachedSunBrush!!, radius = SUN_BRUSH_RADIUS, center = Offset.Zero)
            }
            drawCircle(Color(atm.sunColorArgb), sr * 0.62f, Offset(sunX, sunY))
            stats[0] += 2; stats[1] += 4

            val ambientStartNs = System.nanoTime()

            // 3. Multi-layer clouds & drifting birds batched in ONE native drawIntoCanvas pass
            if (quality.cloudCount > 0 || (quality.birdCount > 0 && !atm.isNight)) {
                val cTopA = ((if (atm.isNight) 0.22f else 0.72f) * 255f).toInt()
                val cBaseA = ((if (atm.isNight) 0.16f else 0.50f) * 255f).toInt()
                val cloudTopInt = (cTopA shl 24) or (atm.cloudArgb.toInt() and 0xFFFFFF)
                val cloudBaseInt = (cBaseA shl 24) or (SkyEnvironmentCache.blendWithFog(atm.cloudArgb, atm.skyTopArgb, 0.35f).toInt() and 0xFFFFFF)
                drawIntoCanvas { canvas ->
                    val nc = canvas.nativeCanvas
                    if (quality.cloudCount > 0) {
                        val cloudSpan = w + 280f
                        val cloudParallax = (camHeading / 6.2831855f) * cloudSpan
                        for (ci in 0 until quality.cloudCount) {
                            val speed = 4f + windMs * 1.4f + (ci % 3) * 2.8f
                            val base = (ci * 241f + timeSec * speed - cloudParallax)
                            val cx = ((base % cloudSpan) + cloudSpan) % cloudSpan - 140f
                            val cy = hz * (0.12f + (ci % 4) * 0.125f)
                            val cw = 78f + (ci % 3) * 38f
                            fillPaint.color = cloudBaseInt
                            ovalRect.set(cx, cy + cw * 0.05f, cx + cw * 1.04f, cy + cw * 0.27f)
                            nc.drawOval(ovalRect, fillPaint)
                            fillPaint.color = cloudTopInt
                            ovalRect.set(cx + cw * 0.08f, cy - cw * 0.02f, cx + cw * 0.96f, cy + cw * 0.22f)
                            nc.drawOval(ovalRect, fillPaint)
                            ovalRect.set(cx + cw * 0.24f, cy - cw * 0.11f, cx + cw * 0.76f, cy + cw * 0.15f)
                            nc.drawOval(ovalRect, fillPaint)
                        }
                    }
                    if (quality.birdCount > 0 && !atm.isNight) {
                        birdNativePath.reset()
                        val birdSpan = w + 80f
                        val birdParallax = (camHeading / 6.2831855f) * birdSpan
                        for (bi in 0 until quality.birdCount) {
                            val bx = (((bi * 183f + timeSec * (18f + bi * 2f) - birdParallax) % birdSpan) + birdSpan) % birdSpan - 40f
                            val by = hz * (0.28f + (bi % 3) * 0.10f) + sin(timeSec * 2.5f + bi) * 5f
                            val flap = sin(timeSec * 9f + bi * 1.3f) * 4f
                            birdNativePath.moveTo(bx - 7f, by + flap)
                            birdNativePath.lineTo(bx, by)
                            birdNativePath.lineTo(bx + 7f, by + flap)
                        }
                        strokePaint.color = 0xA61F2937.toInt()
                        strokePaint.strokeWidth = 1.6f
                        nc.drawPath(birdNativePath, strokePaint)
                    }
                }
                stats[0] += 2
            }

            // 4. Three-layer distant mountain range + city skyline + parallax rolling hills fading into fog
            val farRidge = Color(SkyEnvironmentCache.blendWithFog(atm.hillFarArgb, atm.fogArgb, 0.55f))
            val midRidge = Color(SkyEnvironmentCache.blendWithFog(atm.hillFarArgb, atm.hillNearArgb, 0.42f))
            drawHills(this, w, hz, camHeading * 0.72f, farRidge, 0.155f, 2.6f, 0.2f)
            drawHills(this, w, hz + 2f, camHeading * 0.96f, midRidge, 0.105f, 3.6f, 1.0f)
            if (quality.drawHorizonCity) {
                drawCitySkyline(this, w, hz, camHeading, atm, timeSec)
            }
            drawHills(this, w, hz + 7f, camHeading * 1.18f, Color(atm.hillNearArgb), 0.062f, 5.2f, 1.7f)

            // 5. Ground plane with soft horizon blend into base track grass (cached gradient)
            val groundAInt = atm.groundArgb.toInt()
            val groundBInt = atm.groundStripeArgb.toInt()
            drawRect(Color(atm.groundArgb), Offset(0f, hz), Size(w, h - hz))
            val gfKey = atm.fogArgb + hz.toInt().toLong() * 23L
            if (cachedGroundFogKey != gfKey || cachedGroundFogBrush == null) {
                cachedGroundFogKey = gfKey
                cachedGroundFogBrush = Brush.verticalGradient(
                    listOf(Color(atm.fogArgb).copy(alpha = 0.24f), Color.Transparent),
                    hz, hz + 44f
                )
            }
            drawRect(cachedGroundFogBrush!!, Offset(0f, hz), Size(w, 44f))
            stats[0] += 4; stats[1] += 8
            ambientPreNs = System.nanoTime() - ambientStartNs

            // 6A. Batched back-to-front ground layers (cuts ~700 Compose drawPath calls to ~22 native calls!)
            val n = track.samples.size
            val baseIdx = track.getTrackInfo(camX, camZ, camHintIndex).index
            val dScale = perfMonitor.dynamicScale.coerceIn(0.6f, 1.0f)
            val ahead = (quality.aheadSegments * dScale).toInt().coerceAtLeast(32)
            val behind = (quality.behindSegments * dScale).toInt().coerceAtLeast(5)
            val kerbAInt = th.kerbAArgb.toInt(); val kerbBInt = th.kerbBArgb.toInt()
            val roadAInt = atm.asphaltAArgb.toInt(); val roadBInt = atm.asphaltBArgb.toInt()
            val gravelAInt = (if (atm.isNight) 0xFF474035L else 0xFF9C8B6EL).toInt()
            val gravelBInt = (if (atm.isNight) 0xFF3A342BL else 0xFF8A795EL).toInt()
            val rw = GameConfig.ROAD_HALF_WIDTH; val kw = rw + GameConfig.KERB_WIDTH; val bw = GameConfig.BARRIER_HALF_WIDTH
            val detailMaxOff = if (quality == GraphicsQuality.MEDIUM) 36 else 48
            val pulseCyan = (timeSec * 4f).toInt() % 2 == 0
            val wetSheenInt = (((wet * 0.38f * 255f).toInt().coerceIn(0, 255)) shl 24) or 0x0A1624
            val wetReflectInt = ((((wet * 0.12f + lineWet * 0.14f) * 255f).toInt().coerceIn(0, 255)) shl 24) or (envHorizonReflect.toInt() and 0xFFFFFF)

            // Reset batched layer paths
            grassAPath.reset(); grassBPath.reset()
            gravelAPath.reset(); gravelBPath.reset(); runoffPath.reset()
            kerbAPath.reset(); kerbBPath.reset()
            kerbGlowAPath.reset(); kerbGlowBPath.reset()
            roadAPath.reset(); roadBPath.reset()
            dustPath.reset(); groovePath.reset(); patchPath.reset(); jointPath.reset()
            wetSheenPath.reset(); wetReflectPath.reset()
            edgeLinePath.reset(); centerDashPath.reset()
            pitBgPath.reset(); pitBoxBgPath.reset()
            pitStripeCyanPath.reset(); pitStripeAmberPath.reset()
            pitBoxGlowPath.reset(); pitBoxInnerPath.reset(); pitMarkPath.reset()
            gridMarkPath.reset(); checkerLightPath.reset(); checkerDarkPath.reset()
            wallAoPath.reset()

            var visCount = 0
            var prevI0 = -1
            var offset = ahead
            while (offset >= -behind) {
                // Aggressive far-segment LOD: merge distant spans while stitching exact prevI0 edge (no LOD gaps)
                val segStep = when {
                    offset > 56 -> 3
                    offset > 28 -> 2
                    else -> 1
                }
                val i0 = (baseIdx + offset + n) % n
                val i1 = if (prevI0 >= 0) prevI0 else (i0 + segStep) % n
                prevI0 = i0
                val spanLen = ((i1 - i0 + n) % n).coerceAtLeast(1)
                val s0 = track.samples[i0]; val s1 = track.samples[i1]
                if (proj.toCamZ(s0.x, s0.z) < proj.nearPlane - 30f && proj.toCamZ(s1.x, s1.z) < proj.nearPlane - 30f) {
                    offset -= segStep
                    continue
                }
                if (visCount < segIndices.size) {
                    segIndices[visCount] = i0
                    segEnds[visCount] = i1
                    segSteps[visCount] = spanLen
                    segOffsets[visCount] = offset
                    visCount++
                }

                val alt = (i0 / 2) % 2 == 0
                val mowerStripe = (i0 / 4) % 2 == 0
                val grassPath = if (mowerStripe) grassAPath else grassBPath

                appendQuad(grassPath, s0, s1, -bw - 18f, -bw)
                appendQuad(grassPath, s0, s1, bw, bw + 18f)

                val lGravel = s0.curvature > 0.0085f
                val rGravel = s0.curvature < -0.0085f
                appendQuad(if (lGravel) (if (alt) gravelAPath else gravelBPath) else runoffPath, s0, s1, -bw, -kw)
                appendQuad(if (rGravel) (if (alt) gravelAPath else gravelBPath) else runoffPath, s0, s1, kw, bw)

                val showKerb = abs(s0.curvature) > 0.0038f || i0 % 38 < 2
                if (showKerb) {
                    val kp = if (alt) kerbAPath else kerbBPath
                    appendQuad(kp, s0, s1, -kw, -rw)
                    appendQuad(kp, s0, s1, rw, kw)
                    if (atm.floodlightsOn && offset < 54 && alt) {
                        val gp = if (i0 % 4 == 0) kerbGlowAPath else kerbGlowBPath
                        appendQuad(gp, s0, s1, -rw - 0.16f, -rw + 0.08f)
                        appendQuad(gp, s0, s1, rw - 0.08f, rw + 0.16f)
                    }
                } else {
                    appendQuad(grassPath, s0, s1, -kw, -rw)
                    appendQuad(grassPath, s0, s1, rw, kw)
                }

                appendQuad(if (alt) roadAPath else roadBPath, s0, s1, -rw, rw)
                if (offset < detailMaxOff) {
                    if (quality.drawAsphaltDetails) {
                        appendQuad(dustPath, s0, s1, -rw, -rw * 0.62f)
                        appendQuad(dustPath, s0, s1, rw * 0.62f, rw)
                        appendQuad(groovePath, s0, s1, -rw * 0.34f, rw * 0.34f)
                        if (i0 % 37 == 0) appendQuad(patchPath, s0, s1, -rw * 0.55f, rw * 0.15f)
                        if (i0 % 18 == 0) appendQuad(jointPath, s0, s1, -rw, rw)
                    }
                    if (wet > 0.12f) {
                        val dryGap = (wet - lineWet).coerceIn(0f, 1f)
                        if (dryGap > 0.06f) {
                            appendQuad(wetSheenPath, s0, s1, -rw, -rw * 0.34f)
                            appendQuad(wetSheenPath, s0, s1, rw * 0.34f, rw)
                        } else {
                            appendQuad(wetSheenPath, s0, s1, -rw, rw)
                        }
                        if (i0 % 3 == 0 && lineWet > 0.10f) appendQuad(wetReflectPath, s0, s1, -rw * 0.25f, rw * 0.25f)
                        if (wet > 0.35f && abs(sin(s0.s * 0.047f)) > 0.78f) {
                            val sideP = if ((i0 and 1) == 0) 1f else -1f
                            appendQuad(wetReflectPath, s0, s1, sideP * rw * 0.42f, sideP * rw * 0.86f)
                        }
                    }
                    appendQuad(edgeLinePath, s0, s1, -rw, -rw + 0.28f)
                    appendQuad(edgeLinePath, s0, s1, rw - 0.28f, rw)
                    if ((i0 % 4) < spanLen) appendQuad(centerDashPath, s0, s1, -0.14f, 0.14f)
                }

                if (s0.t >= GameConfig.PIT_LANE_ENTRY_T || s0.t <= GameConfig.PIT_LANE_EXIT_T) {
                    val inBox = s0.t in GameConfig.PIT_BOX_T_MIN..GameConfig.PIT_BOX_T_MAX
                    appendQuad(if (inBox) pitBoxBgPath else pitBgPath, s0, s1, rw + 0.6f, rw + 5.6f)
                    if (s0.t in GameConfig.PIT_LANE_ENTRY_T..0.93f) {
                        val sp = if (pulseCyan) pitStripeCyanPath else pitStripeAmberPath
                        appendQuad(sp, s0, s1, rw + 0.4f, rw + 1.0f)
                        if (i0 % 2 == 0) appendQuad(pitBoxInnerPath, s0, s1, rw + 1.6f, rw + 4.6f)
                    } else if (alt) {
                        appendQuad(pitStripeCyanPath, s0, s1, rw + 0.45f, rw + 0.85f)
                    }
                    if (inBox) {
                        appendQuad(pitBoxGlowPath, s0, s1, rw + 1.4f, rw + 5.2f)
                        appendQuad(pitBoxInnerPath, s0, s1, rw + 1.8f, rw + 4.8f)
                    } else if ((i0 % 6) < spanLen) {
                        appendQuad(pitMarkPath, s0, s1, rw + 3.0f, rw + 3.4f)
                    }
                }

                for (sub in 0 until spanLen) {
                    val idx = (i0 + sub) % n
                    if (idx == n - 12 || idx == n - 18 || idx == n - 24 || idx == n - 30) {
                        val slotLat = if ((idx / 6) % 2 == 0) -3.0f else 3.0f
                        appendQuad(gridMarkPath, s0, s1, slotLat - 1.1f, slotLat + 1.1f)
                    }
                    if (idx == 0 || idx == 1) {
                        for (sq in 0..7) {
                            val l = -rw + (sq / 8f) * (rw * 2f); val r = -rw + ((sq + 1) / 8f) * (rw * 2f)
                            appendQuad(if ((sq + idx) % 2 == 0) checkerLightPath else checkerDarkPath, s0, s1, l, r)
                        }
                    }
                }
                if (offset < 48) {
                    appendQuad(wallAoPath, s0, s1, -bw, -bw + 0.95f)
                    appendQuad(wallAoPath, s0, s1, bw - 0.95f, bw)
                }

                offset -= segStep
            }

            // Flush ALL ground layers in ONE native drawIntoCanvas block
            var groundOps = 0
            drawIntoCanvas { canvas ->
                val nc = canvas.nativeCanvas
                if (flushPath(nc, grassAPath, groundAInt)) groundOps++
                if (flushPath(nc, grassBPath, groundBInt)) groundOps++
                if (flushPath(nc, runoffPath, runoffColorInt)) groundOps++
                if (flushPath(nc, gravelAPath, gravelAInt)) groundOps++
                if (flushPath(nc, gravelBPath, gravelBInt)) groundOps++
                if (flushPath(nc, kerbAPath, kerbAInt)) groundOps++
                if (flushPath(nc, kerbBPath, kerbBInt)) groundOps++
                if (flushPath(nc, kerbGlowAPath, 0xFFFFE57F.toInt())) groundOps++
                if (flushPath(nc, kerbGlowBPath, 0xB838BDF8.toInt())) groundOps++
                if (flushPath(nc, roadAPath, roadAInt)) groundOps++
                if (flushPath(nc, roadBPath, roadBInt)) groundOps++
                if (flushPath(nc, dustPath, dustColorInt)) groundOps++
                if (flushPath(nc, groovePath, grooveColorInt)) groundOps++
                if (flushPath(nc, patchPath, patchColorInt)) groundOps++
                if (flushPath(nc, jointPath, jointColorInt)) groundOps++
                if (wet > 0.12f) {
                    if (flushPath(nc, wetSheenPath, wetSheenInt)) groundOps++
                    if (flushPath(nc, wetReflectPath, wetReflectInt)) groundOps++
                }
                if (flushPath(nc, edgeLinePath, edgeLineColorInt)) groundOps++
                if (flushPath(nc, centerDashPath, centerDashColorInt)) groundOps++
                if (flushPath(nc, pitBgPath, pitBgInt)) groundOps++
                if (flushPath(nc, pitBoxBgPath, pitBoxBgInt)) groundOps++
                if (flushPath(nc, pitStripeCyanPath, pitCyanInt)) groundOps++
                if (flushPath(nc, pitStripeAmberPath, pitAmberInt)) groundOps++
                if (flushPath(nc, pitBoxGlowPath, pitBoxGlowInt)) groundOps++
                if (flushPath(nc, pitBoxInnerPath, pitBoxInnerInt)) groundOps++
                if (flushPath(nc, pitMarkPath, pitMarkInt)) groundOps++
                if (flushPath(nc, gridMarkPath, gridMarkInt)) groundOps++
                if (flushPath(nc, checkerLightPath, checkerLightInt)) groundOps++
                if (flushPath(nc, checkerDarkPath, checkerDarkInt)) groundOps++
                if (flushPath(nc, wallAoPath, wallAoInt)) groundOps++
            }
            stats[0] += groundOps; stats[1] += visCount * 14

            // 6B. Accumulating asphalt skid marks flat on road before walls/props/cars
            val sLimit = particles.activeSkidLimit
            var skidCount = 0
            drawIntoCanvas { canvas ->
                val nc = canvas.nativeCanvas
                for (si in 0 until sLimit) {
                    val sk = particles.skids[si]
                    if (!sk.active || sk.alpha < 0.06f) continue
                    if (!proj.project(sk.x, sk.y, sk.z)) continue
                    val x1 = proj.outX; val y1 = proj.outY
                    if (!proj.project(sk.x2, sk.y, sk.z2)) continue
                    val aInt = (sk.alpha * 255f).toInt().coerceIn(0, 255)
                    strokePaint.color = (aInt shl 24) or 0x080A0E
                    strokePaint.strokeWidth = (sk.width * 13f).coerceIn(2f, 5f)
                    nc.drawLine(x1, y1, proj.outX, proj.outY, strokePaint)
                    skidCount++
                }
            }
            stats[0] += skidCount

            // Prepare depth-sorted cars (farthest -> nearest) with zero-alloc insertion sort
            carOrder.clear()
            for (ci in cars.indices) {
                val c = cars[ci]
                if (cameraMode == CameraMode.COCKPIT && c.isPlayer) continue
                val idx = carOrder.size
                carOrder.add(c)
                carDepths[idx] = proj.toCamZ(c.interpX(alpha), c.interpZ(alpha))
            }
            for (i in 1 until carOrder.size) {
                val keyCar = carOrder[i]
                val keyDepth = carDepths[i]
                var j = i - 1
                while (j >= 0 && carDepths[j] < keyDepth) {
                    carOrder[j + 1] = carOrder[j]
                    carDepths[j + 1] = carDepths[j]
                    j--
                }
                carOrder[j + 1] = keyCar
                carDepths[j + 1] = keyDepth
            }
            var nextCarIdx = 0

            // 7-8. Back-to-front batched kerb lips, pit walls, barriers, outer props (deferred behind walls), and inner/overhead props
            val buckets = track.sceneryBySample
            var pendingWallStart = 0
            var pendingWall = false
            var outerPropCount = 0
            for (vi in 0 until visCount) {
                val i0 = segIndices[vi]
                val segStep = segSteps[vi]
                val segOff = segOffsets[vi]
                val s0 = track.samples[i0]
                val segCamZ = proj.toCamZ(s0.x, s0.z)

                if (nextCarIdx < carOrder.size && carDepths[nextCarIdx] >= segCamZ) {
                    if (outerPropCount > 0) {
                        val pr0 = System.nanoTime()
                        flushOuterProps(
                            this, track, atm, rig.fogDensity, quality, phase, lights,
                            timeSec, leaderText, lapText, outerPropCount, n, windMs
                        )
                        propsNs += System.nanoTime() - pr0
                        outerPropCount = 0
                    }
                    if (pendingWall) {
                        val wallOps = flushWallsRange(
                            this, track, atm, rig.fogDensity, quality,
                            kerbAInt, kerbBInt, rw, kw, bw, pendingWallStart, vi
                        )
                        stats[0] += wallOps; stats[1] += wallOps * 2
                        pendingWall = false
                    }
                    while (nextCarIdx < carOrder.size && carDepths[nextCarIdx] >= segCamZ) {
                        CarRenderer.drawCar(this, carOrder[nextCarIdx], proj, alpha, atm, quality, stats, wet, timeSec, envSkyReflect)
                        nextCarIdx++
                    }
                }

                val showKerb = abs(s0.curvature) > 0.0038f || i0 % 38 < 2
                val drawPitWall = (s0.t >= GameConfig.PIT_LANE_ENTRY_T || s0.t <= GameConfig.PIT_LANE_EXIT_T) &&
                    (s0.t >= 0.935f || s0.t <= 0.065f)
                val drawBarrier = segOff < 68
                val drawKerbLip = showKerb && segOff < 40 && quality != GraphicsQuality.LOW
                if (drawPitWall || drawBarrier || drawKerbLip) {
                    if (!pendingWall) {
                        pendingWallStart = vi
                        pendingWall = true
                    }
                }

                var hasOuter = false
                var hasInnerOrOverhead = false
                if (segOff in 0..84) {
                    for (sub in 0 until segStep) {
                        val subIdx = (i0 + sub) % n
                        if (subIdx !in buckets.indices) continue
                        val b = buckets[subIdx]
                        for (bi in b.indices) {
                            if (TrackPropsRenderer.isOuterProp(b[bi])) {
                                hasOuter = true
                            } else {
                                hasInnerOrOverhead = true
                            }
                        }
                    }
                }
                if (hasOuter && outerPropCount < outerPropVis.size) {
                    outerPropVis[outerPropCount++] = vi
                }
                if (hasInnerOrOverhead) {
                    if (outerPropCount > 0) {
                        val pr0 = System.nanoTime()
                        flushOuterProps(
                            this, track, atm, rig.fogDensity, quality, phase, lights,
                            timeSec, leaderText, lapText, outerPropCount, n, windMs
                        )
                        propsNs += System.nanoTime() - pr0
                        outerPropCount = 0
                    }
                    if (pendingWall) {
                        val wallOps = flushWallsRange(
                            this, track, atm, rig.fogDensity, quality,
                            kerbAInt, kerbBInt, rw, kw, bw, pendingWallStart, vi + 1
                        )
                        stats[0] += wallOps; stats[1] += wallOps * 2
                        pendingWall = false
                    }
                    val pr0 = System.nanoTime()
                    drawIntoCanvas { canvas ->
                        val nc = canvas.nativeCanvas
                        for (sub in 0 until segStep) {
                            val subIdx = (i0 + sub) % n
                            TrackPropsRenderer.drawPropsForSegmentNative(
                                nc = nc,
                                track = track,
                                idx = subIdx,
                                proj = proj,
                                atm = atm,
                                sponsors = th.sponsorColors,
                                quality = quality,
                                phase = phase,
                                lights = lights,
                                timeSec = timeSec,
                                leaderLabel = leaderText,
                                lapLabel = lapText,
                                statsOut = stats,
                                fogDensity = rig.fogDensity,
                                filterMode = TrackPropsRenderer.FILTER_INNER_OR_OVERHEAD,
                                windSpeedMs = windMs
                            )
                        }
                    }
                    propsNs += System.nanoTime() - pr0
                }
            }
            if (outerPropCount > 0) {
                val pr0 = System.nanoTime()
                flushOuterProps(
                    this, track, atm, rig.fogDensity, quality, phase, lights,
                    timeSec, leaderText, lapText, outerPropCount, n
                )
                propsNs += System.nanoTime() - pr0
            }
            if (pendingWall) {
                val wallOps = flushWallsRange(
                    this, track, atm, rig.fogDensity, quality,
                    kerbAInt, kerbBInt, rw, kw, bw, pendingWallStart, visCount
                )
                stats[0] += wallOps; stats[1] += wallOps * 2
            }

            // Flush remaining cars closer to the camera than the nearest rendered segment
            while (nextCarIdx < carOrder.size) {
                CarRenderer.drawCar(this, carOrder[nextCarIdx], proj, alpha, atm, quality, stats, wet, timeSec, envSkyReflect)
                nextCarIdx++
            }

            // 9. Pooled lit smoke, sparks, dust, debris, boost flame, spray & backfire in ONE native pass
            val smokeRgb = SkyEnvironmentCache.lerpArgb(if (atm.isNight) 0xFF94A3B8L else 0xFFEAEFF5L, atm.sunColorArgb, if (atm.isNight) 0.08f else 0.22f).toInt() and 0xFFFFFF
            val dustRgb = if (atm.isNight) 0x5A4E3C else 0xC6A476
            val sprayRgb = if (atm.isNight) 0x93C5FD else 0xE0F2FE
            val smokeMaxA = if (atm.isNight) 0.34f else 0.44f
            val sprayMaxA = if (atm.isNight) 0.34f else 0.48f
            val dustMaxA = if (atm.isNight) 0.32f else 0.52f
            val pLimit = particles.activeParticleLimit
            var partOps = 0
            drawIntoCanvas { canvas ->
                val nc = canvas.nativeCanvas
                for (pi in 0 until pLimit) {
                    val p = particles.items[pi]
                    if (!p.active || p.maxLife <= 0f || !proj.project(p.x, p.y, p.z)) continue
                    val sx = proj.outX; val sy = proj.outY
                    val life = (1f - p.life / p.maxLife).coerceIn(0f, 1f)
                    if (life <= 0.02f) continue
                    val rad = (p.size * proj.outScale).coerceIn(1.5f, 52f)
                    when (p.kind) {
                        ParticleKind.SMOKE -> {
                            fillPaint.color = (((life * smokeMaxA * 255f).toInt().coerceIn(0, 255)) shl 24) or smokeRgb
                            nc.drawCircle(sx, sy, rad, fillPaint)
                        }
                        ParticleKind.SPRAY -> {
                            fillPaint.color = (((life * sprayMaxA * 255f).toInt().coerceIn(0, 255)) shl 24) or sprayRgb
                            nc.drawCircle(sx, sy, rad, fillPaint)
                        }
                        ParticleKind.SPARK -> {
                            if (proj.project(p.x - p.vx * 0.036f, p.y - p.vy * 0.036f, p.z - p.vz * 0.036f)) {
                                strokePaint.color = (((life * 0.92f * 255f).toInt().coerceIn(0, 255)) shl 24) or 0xFFB703
                                strokePaint.strokeWidth = (rad * 0.9f).coerceIn(1.5f, 4.2f)
                                nc.drawLine(proj.outX, proj.outY, sx, sy, strokePaint)
                                strokePaint.color = (((life * 0.78f * 255f).toInt().coerceIn(0, 255)) shl 24) or 0xFFFFFF
                                strokePaint.strokeWidth = (rad * 0.5f).coerceIn(1.0f, 2.2f)
                                nc.drawLine((proj.outX + sx) * 0.5f, (proj.outY + sy) * 0.5f, sx, sy, strokePaint)
                                partOps++
                            } else {
                                fillPaint.color = (((life * 255f).toInt().coerceIn(0, 255)) shl 24) or 0xFFC845
                                nc.drawCircle(sx, sy, rad, fillPaint)
                            }
                        }
                        ParticleKind.FLAME -> {
                            val flicker = 0.85f + 0.3f * abs(sin(timeSec * 42f + p.x))
                            fillPaint.color = (((life * 0.82f * 255f).toInt().coerceIn(0, 255)) shl 24) or 0x00E5FF
                            nc.drawCircle(sx, sy, rad * flicker, fillPaint)
                            fillPaint.color = (((life * 0.90f * 255f).toInt().coerceIn(0, 255)) shl 24) or 0xFFFFFF
                            nc.drawCircle(sx, sy, rad * 0.45f * flicker, fillPaint)
                            partOps++
                        }
                        ParticleKind.HEAT -> {
                            fillPaint.color = (((life * 0.14f * 255f).toInt().coerceIn(0, 255)) shl 24) or 0xFFFFFF
                            nc.drawCircle(sx, sy, rad, fillPaint)
                        }
                        ParticleKind.DUST -> {
                            fillPaint.color = (((life * dustMaxA * 255f).toInt().coerceIn(0, 255)) shl 24) or dustRgb
                            nc.drawCircle(sx, sy, rad, fillPaint)
                        }
                        ParticleKind.DEBRIS -> {
                            val rgb = if (((p.x + p.z) * 10f).toInt() and 1 == 0) 0xE11D2E else 0xF8FAFC
                            fillPaint.color = (((life * 255f).toInt().coerceIn(0, 255)) shl 24) or rgb
                            val hr = rad * 0.6f
                            nc.drawRect(sx - hr, sy - hr, sx + hr, sy + hr, fillPaint)
                        }
                        ParticleKind.BACKFIRE -> {
                            val flicker = 0.82f + 0.36f * abs(sin(timeSec * 64f + p.x * 3.1f + p.z))
                            val outerRgb = if (p.isCoolFlame) 0x0EA5E9 else 0xFF4500
                            val midRgb = if (p.isCoolFlame) 0x38BDF8 else 0xFFA500
                            if (proj.project(p.x - p.vx * 0.042f, p.y - p.vy * 0.042f, p.z - p.vz * 0.042f)) {
                                val tx = proj.outX; val ty = proj.outY
                                strokePaint.color = (((life * 0.68f * 255f).toInt().coerceIn(0, 255)) shl 24) or outerRgb
                                strokePaint.strokeWidth = (rad * 2.1f * flicker).coerceIn(2.5f, 22f)
                                nc.drawLine(tx, ty, sx, sy, strokePaint)
                                strokePaint.color = (((life * 0.88f * 255f).toInt().coerceIn(0, 255)) shl 24) or midRgb
                                strokePaint.strokeWidth = (rad * 1.25f * flicker).coerceIn(1.8f, 14f)
                                nc.drawLine((tx + sx) * 0.5f, (ty + sy) * 0.5f, sx, sy, strokePaint)
                                fillPaint.color = (((life * 0.94f * 255f).toInt().coerceIn(0, 255)) shl 24) or 0xFFFFFF
                                nc.drawCircle(sx, sy, rad * 0.52f * flicker, fillPaint)
                                partOps += 2
                            } else {
                                fillPaint.color = (((life * 0.72f * 255f).toInt().coerceIn(0, 255)) shl 24) or outerRgb
                                nc.drawCircle(sx, sy, rad * 1.35f * flicker, fillPaint)
                                fillPaint.color = (((life * 0.90f * 255f).toInt().coerceIn(0, 255)) shl 24) or midRgb
                                nc.drawCircle(sx, sy, rad * 0.85f * flicker, fillPaint)
                                fillPaint.color = (((life * 0.95f * 255f).toInt().coerceIn(0, 255)) shl 24) or 0xFFFFFF
                                nc.drawCircle(sx, sy, rad * 0.42f * flicker, fillPaint)
                                partOps += 2
                            }
                        }
                    }
                    partOps++
                }
            }
            stats[0] += partOps

            // 10. Bonnet / Cockpit Halo overlay
            if (cameraMode == CameraMode.COCKPIT) CarRenderer.drawCockpitBonnet(this, player)

            // 11. Atmospheric height fog band, storm haze & mood exposure overlay
            drawRect(cachedFogBrush!!, Offset(0f, (hz - 44f).coerceAtLeast(0f)), Size(w, 120f))
            if (rain > 0.05f) {
                val ra = (rain * 0.18f * 255f).toInt().coerceIn(0, 255)
                drawRect(Color((ra shl 24) or 0x203044), size = Size(w, h))
            }
            if (atm.exposureOverlayArgb != 0L) {
                drawRect(Color(atm.exposureOverlayArgb), size = Size(w, h))
            }

            // 11b. Diagonal falling rain streaks batched into a single drawPath call
            if (rain > 0.05f) {
                val maxDrops = when (quality) {
                    GraphicsQuality.LOW -> 32
                    GraphicsQuality.MEDIUM -> 54
                    GraphicsQuality.HIGH -> 84
                    GraphicsQuality.ULTRA -> 112
                }
                val drops = (maxDrops * rain).toInt().coerceAtLeast(6)
                val dropA = ((0.28f + rain * 0.36f).coerceAtMost(0.65f) * 255f).toInt()
                val dx = (-relWindLat * 4.2f - rain * 6f).coerceIn(-38f, 38f)
                val dy = (24f + rain * 22f + relWindHead.coerceIn(-4f, 12f) * 1.4f).coerceIn(18f, 62f)
                val speed = 640f + rain * 460f + windMs * 24f
                rainPath.reset()
                for (di in 0 until drops) {
                    val driftX = (relWindLat * 34f + 120f)
                    val rx = ((((di * 173f) + (timeSec * driftX) * (1f + (di % 3) * 0.15f)) % (w + 140f)) + (w + 140f)) % (w + 140f) - 70f
                    val ry = (((di * 97f) + (timeSec * speed) * (0.85f + (di % 4) * 0.12f)) % (h + 80f)) - 40f
                    rainPath.moveTo(rx, ry)
                    rainPath.lineTo(rx + dx, ry + dy)
                }
                drawPath(rainPath, Color((dropA shl 24) or 0xDCEEFF), style = rainStroke)
                stats[0] += 1
            }

            // 11c. Ground detail speed streaking along road shoulders at high speed (single native pass)
            val highSpeedFrac = ((player.speed - 48f) / 48f).coerceIn(0f, 1f)
            if (quality != GraphicsQuality.LOW && highSpeedFrac > 0.08f) {
                val streakCount = if (quality == GraphicsQuality.MEDIUM) 4 else 8
                val sAlpha = (highSpeedFrac * (if (player.boosting) 0.30f else 0.18f) * 255f).toInt().coerceIn(0, 255)
                val sRgb = if (player.boosting) 0x00E5FF else 0xF8FAFC
                drawIntoCanvas { canvas ->
                    val nc = canvas.nativeCanvas
                    strokePaint.color = (sAlpha shl 24) or sRgb
                    for (si in 0 until streakCount) {
                        val side = if (si % 2 == 0) -1f else 1f
                        val prog = ((timeSec * (4.2f + highSpeedFrac * 2.5f) + si * 0.27f) % 1f)
                        val y0 = hz + (h - hz) * (prog * prog)
                        val y1 = y0 + (18f + 56f * prog) * highSpeedFrac
                        val spread = 0.08f + prog * 0.46f
                        val x0 = w * 0.5f + side * w * spread
                        val x1 = x0 + side * (22f + 78f * prog)
                        strokePaint.strokeWidth = 1.6f + prog * 2.2f
                        nc.drawLine(x0, y0, x1, y1, strokePaint)
                    }
                }
                stats[0] += 1
            }

            // 12. Tiered Post-FX pass
            if (quality.postFxEnabled) {
                if (sunX > w * 0.06f && sunX < w * 0.94f && atm.sunFlareAlpha > 0.15f && rain < 0.45f) {
                    val fCol = Color(atm.sunColorArgb)
                    if (!atm.isNight) {
                        for (ri in 0..2) {
                            val spread = (ri - 1) * w * 0.14f
                            shaftPath.reset()
                            shaftPath.moveTo(sunX - sr * 0.5f, sunY)
                            shaftPath.lineTo(sunX + sr * 0.5f, sunY)
                            shaftPath.lineTo(sunX + spread + w * 0.12f, hz + h * 0.24f)
                            shaftPath.lineTo(sunX + spread - w * 0.06f, hz + h * 0.24f)
                            shaftPath.close()
                            drawPath(shaftPath, fCol.copy(alpha = atm.sunFlareAlpha * (0.055f - ri * 0.008f)))
                        }
                        drawOval(
                            fCol.copy(alpha = atm.sunFlareAlpha * 0.24f),
                            Offset(sunX - sr * 4.2f, sunY - sr * 0.18f),
                            Size(sr * 8.4f, sr * 0.36f)
                        )
                    }
                    val cx = w * 0.5f; val cy = h * 0.5f
                    drawCircle(fCol.copy(alpha = atm.sunFlareAlpha * 0.12f), sr * 1.1f, Offset(sunX + (cx - sunX) * 0.4f, sunY + (cy - sunY) * 0.4f))
                    drawCircle(fCol.copy(alpha = atm.sunFlareAlpha * 0.08f), sr * 0.6f, Offset(sunX + (cx - sunX) * 0.9f, sunY + (cy - sunY) * 0.9f))
                    drawCircle(Color(0xFF00E5FF).copy(alpha = atm.sunFlareAlpha * 0.08f), sr * 0.45f, Offset(sunX + (cx - sunX) * 1.28f, sunY + (cy - sunY) * 1.28f))
                }

                // Subtle horizontal heat haze shimmer bands scaled by actual track asphalt temperature
                if (quality.drawHeatHaze && !atm.isNight && rain < 0.12f && trackHotFrac > 0.15f) {
                    val hAlpha = (trackHotFrac * 0.08f * 255f).toInt().coerceIn(0, 28)
                    drawIntoCanvas { canvas ->
                        val nc = canvas.nativeCanvas
                        fillPaint.color = (hAlpha shl 24) or 0xFFFFFF
                        for (hi in 0..2) {
                            val hy = hz + 10f + hi * 14f + sin(timeSec * 5.2f + hi * 2.1f) * 3.0f
                            val hw = w * (0.34f + hi * 0.08f)
                            val hx = w * 0.5f - hw * 0.5f + cos(timeSec * 3.4f + hi) * 14f
                            nc.drawRect(hx, hy, hx + hw, hy + 3.0f, fillPaint)
                        }
                    }
                }

                // High-speed radial motion lines & chromatic aberration boost edge tint
                if (player.boosting || highSpeedFrac > 0.45f) {
                    val strength = if (player.boosting) 1f else ((highSpeedFrac - 0.45f) / 0.55f) * 0.55f
                    if (player.boosting && quality.chromaticBoost) {
                        val bKey = w.toInt() * 31 + h.toInt()
                        if (cachedBoostKey != bKey || cachedBoostBrush == null) {
                            cachedBoostKey = bKey
                            cachedBoostBrush = Brush.radialGradient(
                                listOf(Color.Transparent, Color(0x2800E5FF), Color(0x46FF2A2A)),
                                Offset(w * 0.5f, h * 0.5f), maxOf(w, h) * 0.68f
                            )
                        }
                        drawRect(cachedBoostBrush!!, size = Size(w, h))
                    }
                    val cx = w * 0.5f; val cy = h * 0.5f
                    val stA = (0.26f * strength * 255f).toInt().coerceIn(0, 255)
                    val stRgb = if (player.boosting) 0x00E5FF else 0xFFFFFF
                    val r0 = minOf(w, h) * (0.42f - 0.08f * strength)
                    val r1 = maxOf(w, h) * 0.68f
                    drawIntoCanvas { canvas ->
                        val nc = canvas.nativeCanvas
                        strokePaint.color = (stA shl 24) or stRgb
                        strokePaint.strokeWidth = if (player.boosting) 2.2f else 1.4f
                        for (ri in 0..13) {
                            val a = (ri / 14f) * 6.28318f + (timeSec * 2.6f) % 0.45f
                            val ca = cos(a); val sa = sin(a)
                            nc.drawLine(cx + ca * r0, cy + sa * r0, cx + ca * r1, cy + sa * r1, strokePaint)
                        }
                    }
                }

                if (rig.gradeWarmth != 0f) {
                    val gRgb = if (rig.gradeWarmth > 0f) 0xFFB86C else 0x60A5FA
                    val gA = (abs(rig.gradeWarmth) * 0.22f * 255f).toInt().coerceIn(0, 255)
                    drawRect(Color((gA shl 24) or gRgb), size = Size(w, h))
                }

                val vKey = (w.toInt() * 17 + h.toInt()) * 31 + quality.ordinal
                if (cachedVignetteKey != vKey || cachedVignetteBrush == null) {
                    cachedVignetteKey = vKey
                    cachedVignetteBrush = Brush.radialGradient(
                        listOf(Color.Transparent, Color(0x3D000000)),
                        Offset(w * 0.5f, h * 0.5f), maxOf(w, h) * 0.72f
                    )
                }
                drawRect(cachedVignetteBrush!!, size = Size(w, h))

                // Ultra-light procedural film grain flecks batched in ONE native pass
                if (quality.filmGrain) {
                    val baseSeed = (timeSec * 60f).toInt()
                    drawIntoCanvas { canvas ->
                        val nc = canvas.nativeCanvas
                        fillPaint.color = filmGrainInt
                        for (gi in 0..18) {
                            val gx = (((gi * 313 + baseSeed * 79) and 0x7FFF) / 32767f) * w
                            val gy = (((gi * 617 + baseSeed * 43) and 0x7FFF) / 32767f) * h
                            nc.drawCircle(gx, gy, 1.3f, fillPaint)
                        }
                    }
                }
                stats[0] += 5
            } else if (quality == GraphicsQuality.MEDIUM) {
                val vKey = (w.toInt() * 17 + h.toInt()) * 31 + quality.ordinal
                if (cachedVignetteKey != vKey || cachedVignetteBrush == null) {
                    cachedVignetteKey = vKey
                    cachedVignetteBrush = Brush.radialGradient(
                        listOf(Color.Transparent, Color(0x24000000)),
                        Offset(w * 0.5f, h * 0.5f), maxOf(w, h) * 0.76f
                    )
                }
                drawRect(cachedVignetteBrush!!, size = Size(w, h))
                if (player.boosting) drawRect(boostCyanOverlay, size = Size(w, h))
                stats[0] += 1
            }

            // 13. Impact flash overlay
            if (impactFlash > 0.01f) {
                val ia = ((impactFlash * 0.36f).coerceIn(0f, 0.32f) * 255f).toInt()
                drawRect(Color((ia shl 24) or impactFlashRgb), size = Size(w, h))
                stats[0] += 1
            }
        }

        perfMonitor.drawOps = stats[0]
        perfMonitor.triangles = stats[1]
        val totalRenderNs = System.nanoTime() - renderStartNs
        perfMonitor.recordStage(PerfMonitor.PerfStage.AMBIENT_ACTORS, ambientPreNs + propsNs)
        perfMonitor.recordStage(PerfMonitor.PerfStage.RENDER_SUBMIT, (totalRenderNs - ambientPreNs - propsNs).coerceAtLeast(0L))
    }

    private fun flushPath(nc: android.graphics.Canvas, path: android.graphics.Path, colorInt: Int): Boolean {
        if (path.isEmpty) return false
        fillPaint.color = colorInt
        nc.drawPath(path, fillPaint)
        return true
    }

    private fun flushOuterProps(
        scope: DrawScope,
        track: TrackGenerator,
        atm: AtmosphereProfile,
        fogDensity: Float,
        quality: GraphicsQuality,
        phase: RacePhase,
        lights: Int,
        timeSec: Float,
        leaderLabel: String,
        lapLabel: String,
        outerCount: Int,
        sampleCount: Int,
        windSpeedMs: Float = 2.4f
    ) {
        val sponsors = track.definition.theme.sponsorColors
        scope.drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas
            for (oi in 0 until outerCount) {
                val vi = outerPropVis[oi]
                val i0 = segIndices[vi]
                val segStep = segSteps[vi]
                for (sub in 0 until segStep) {
                    val subIdx = (i0 + sub) % sampleCount
                    TrackPropsRenderer.drawPropsForSegmentNative(
                        nc = nc,
                        track = track,
                        idx = subIdx,
                        proj = proj,
                        atm = atm,
                        sponsors = sponsors,
                        quality = quality,
                        phase = phase,
                        lights = lights,
                        timeSec = timeSec,
                        leaderLabel = leaderLabel,
                        lapLabel = lapLabel,
                        statsOut = stats,
                        fogDensity = fogDensity,
                        filterMode = TrackPropsRenderer.FILTER_OUTER_ONLY,
                        windSpeedMs = windSpeedMs
                    )
                }
            }
        }
    }

    private fun flushWallsRange(
        scope: DrawScope,
        track: TrackGenerator,
        atm: AtmosphereProfile,
        fogDensity: Float,
        quality: GraphicsQuality,
        kerbAInt: Int,
        kerbBInt: Int,
        rw: Float,
        kw: Float,
        bw: Float,
        startVi: Int,
        endVi: Int
    ): Int {
        val th = track.definition.theme
        var ops = 0
        scope.drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas
            for (vi in startVi until endVi) {
                val i0 = segIndices[vi]
                val segOff = segOffsets[vi]
                val s0 = track.samples[i0]
                val s1 = track.samples[segEnds[vi]]
                val alt = (i0 / 2) % 2 == 0
                val showKerb = abs(s0.curvature) > 0.0038f || i0 % 38 < 2
                val drawPitWall = (s0.t >= GameConfig.PIT_LANE_ENTRY_T || s0.t <= GameConfig.PIT_LANE_EXIT_T) &&
                    (s0.t >= 0.935f || s0.t <= 0.065f)
                val drawBarrier = segOff < 68
                val drawKerbLip = showKerb && segOff < 40 && quality != GraphicsQuality.LOW
                if (!drawPitWall && !drawBarrier && !drawKerbLip) continue

                if (drawKerbLip) {
                    val kc = if (alt) kerbBInt else kerbAInt
                    if (drawWallNative(nc, s0, s1, -kw, kc, 0.22f)) ops++
                    if (drawWallNative(nc, s0, s1, kw, kc, 0.22f)) ops++
                }
                if (drawPitWall) {
                    val pwRaw = if (alt) 0xFFCBD5E1L else 0xFF1E293BL
                    val pwFog = SkyEnvironmentCache.expFogFactor(segOff * 5.2f, fogDensity)
                    val pwInt = SkyEnvironmentCache.blendWithFog(pwRaw, atm.fogArgb, pwFog).toInt()
                    if (drawWallNative(nc, s0, s1, rw + 0.55f, pwInt, 0.85f)) ops++
                    if (alt && segOff < 50) {
                        if (drawWallNative(nc, s0, s1, rw + 0.55f, pitCyanInt, 0.98f)) ops++
                    }
                }
                if (drawBarrier) {
                    val rawBc = if (alt) 0xFFCBD5E1L else if (i0 % 12 < 2) {
                        th.sponsorColors[(i0 / 12) % th.sponsorColors.size]
                    } else 0xFF8C99ABL
                    val fogAmt = SkyEnvironmentCache.expFogFactor(segOff * 5.2f, fogDensity)
                    val bcInt = SkyEnvironmentCache.blendWithFog(rawBc, atm.fogArgb, fogAmt).toInt()
                    if (drawWallNative(nc, s0, s1, -bw, bcInt, 1.05f)) ops++
                    if (drawWallNative(nc, s0, s1, bw, bcInt, 1.05f)) ops++
                }
            }
        }
        return ops
    }

    private fun drawHills(scope: DrawScope, w: Float, hz: Float, h: Float, col: Color, amp: Float, freq: Float, p: Float) {
        hills.reset(); hills.moveTo(0f, hz + 14f)
        for (i in 0..24) {
            val f = i / 24f
            val a = f * freq + h * 1.4f + p
            hills.lineTo(f * w, hz - abs(sin(a) * 0.55f + cos(a * 1.9f) * 0.35f) * hz * amp - 2f)
        }
        hills.lineTo(w, hz + 14f); hills.close()
        scope.drawPath(hills, col)
    }

    private fun drawCitySkyline(scope: DrawScope, w: Float, hz: Float, camHeading: Float, atm: AtmosphereProfile, timeSec: Float) {
        val baseInt = if (atm.isNight) 0xFF0E1420.toInt() else ((0xA6 shl 24) or (atm.hillFarArgb.toInt() and 0xFFFFFF))
        val winInt = 0xCCFFE5A3.toInt()
        val citySpan = w + 120f
        val shift = (camHeading / 6.2831855f) * citySpan
        scope.drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas
            for (i in 0..17) {
                val bx = (((i * 92f - shift) % citySpan) + citySpan) % citySpan - 60f
                val bw = 20f + (i % 4) * 11f
                val bh = 16f + ((i * 29) % 44)
                fillPaint.color = baseInt
                nc.drawRect(bx, hz - bh + 6f, bx + bw, hz + 6f, fillPaint)
                if (atm.floodlightsOn && bh > 28f) {
                    fillPaint.color = winInt
                    nc.drawRect(bx + 4f, hz - bh + 12f, bx + bw - 4f, hz - bh + 15f, fillPaint)
                    nc.drawRect(bx + 4f, hz - bh + 20f, bx + bw - 4f, hz - bh + 23f, fillPaint)
                    if (bh > 44f && (i % 3 == 0)) {
                        val bA = if (((timeSec * 2f + i).toInt() % 2) == 0) 230 else 64
                        fillPaint.color = (bA shl 24) or 0xFF2A2A
                        nc.drawCircle(bx + bw * 0.5f, hz - bh + 4f, 2.2f, fillPaint)
                    }
                }
            }
        }
    }

    private fun appendQuad(path: android.graphics.Path, s0: TrackSample, s1: TrackSample, ll: Float, lr: Float) {
        val l0x = s0.x + s0.nx * ll; val l0z = s0.z + s0.nz * ll
        val r0x = s0.x + s0.nx * lr; val r0z = s0.z + s0.nz * lr
        val l1x = s1.x + s1.nx * ll; val l1z = s1.z + s1.nz * ll
        val r1x = s1.x + s1.nx * lr; val r1z = s1.z + s1.nz * lr
        val n = proj.nearPlane

        clipInX[0] = proj.toCamX(l0x, l0z); clipInY[0] = proj.toCamY(s0.y); clipInZ[0] = proj.toCamZ(l0x, l0z)
        clipInX[1] = proj.toCamX(r0x, r0z); clipInY[1] = proj.toCamY(s0.y); clipInZ[1] = proj.toCamZ(r0x, r0z)
        clipInX[2] = proj.toCamX(r1x, r1z); clipInY[2] = proj.toCamY(s1.y); clipInZ[2] = proj.toCamZ(r1x, r1z)
        clipInX[3] = proj.toCamX(l1x, l1z); clipInY[3] = proj.toCamY(s1.y); clipInZ[3] = proj.toCamZ(l1x, l1z)

        // Full zero-alloc Sutherland-Hodgman clip against z >= nearPlane (handles half-side & corner clips)
        var outCount = 0
        for (i in 0 until 4) {
            val j = (i + 1) and 3
            val z0 = clipInZ[i]; val z1 = clipInZ[j]
            val in0 = z0 >= n; val in1 = z1 >= n
            if (in0 && in1) {
                clipOutX[outCount] = clipInX[j]; clipOutY[outCount] = clipInY[j]; clipOutZ[outCount] = z1
                outCount++
            } else if (in0 && !in1) {
                val t = (n - z0) / (z1 - z0)
                clipOutX[outCount] = clipInX[i] + (clipInX[j] - clipInX[i]) * t
                clipOutY[outCount] = clipInY[i] + (clipInY[j] - clipInY[i]) * t
                clipOutZ[outCount] = n
                outCount++
            } else if (!in0 && in1) {
                val t = (n - z0) / (z1 - z0)
                clipOutX[outCount] = clipInX[i] + (clipInX[j] - clipInX[i]) * t
                clipOutY[outCount] = clipInY[i] + (clipInY[j] - clipInY[i]) * t
                clipOutZ[outCount] = n
                outCount++
                clipOutX[outCount] = clipInX[j]; clipOutY[outCount] = clipInY[j]; clipOutZ[outCount] = z1
                outCount++
            }
        }
        if (outCount < 3) return
        proj.projectCam(clipOutX[0], clipOutY[0], clipOutZ[0])
        path.moveTo(proj.outX, proj.outY)
        for (k in 1 until outCount) {
            proj.projectCam(clipOutX[k], clipOutY[k], clipOutZ[k])
            path.lineTo(proj.outX, proj.outY)
        }
        path.close()
    }

    private fun drawWallNative(nc: android.graphics.Canvas, s0: TrackSample, s1: TrackSample, lat: Float, colorInt: Int, height: Float): Boolean {
        val wx0 = s0.x + s0.nx * lat; val wz0 = s0.z + s0.nz * lat
        val wx1 = s1.x + s1.nx * lat; val wz1 = s1.z + s1.nz * lat
        var cz0 = proj.toCamZ(wx0, wz0); var cz1 = proj.toCamZ(wx1, wz1)
        val n = proj.nearPlane
        if (cz0 < n && cz1 < n) return false
        var cx0 = proj.toCamX(wx0, wz0); var by0 = proj.toCamY(s0.y); var ty0 = proj.toCamY(s0.y + height)
        var cx1 = proj.toCamX(wx1, wz1); var by1 = proj.toCamY(s1.y); var ty1 = proj.toCamY(s1.y + height)
        if (cz0 < n) {
            val t = (n - cz0) / (cz1 - cz0)
            cx0 += (cx1 - cx0) * t; by0 += (by1 - by0) * t; ty0 += (ty1 - ty0) * t; cz0 = n
        } else if (cz1 < n) {
            val t = (n - cz1) / (cz0 - cz1)
            cx1 += (cx0 - cx1) * t; by1 += (by0 - by1) * t; ty1 += (ty0 - ty1) * t; cz1 = n
        }
        proj.projectCam(cx0, by0, cz0); val b0x = proj.outX; val b0y = proj.outY
        proj.projectCam(cx0, ty0, cz0); val t0x = proj.outX; val t0y = proj.outY
        proj.projectCam(cx1, ty1, cz1); val t1x = proj.outX; val t1y = proj.outY
        proj.projectCam(cx1, by1, cz1); val b1x = proj.outX; val b1y = proj.outY
        wallPath.reset()
        wallPath.moveTo(b0x, b0y)
        wallPath.lineTo(t0x, t0y)
        wallPath.lineTo(t1x, t1y)
        wallPath.lineTo(b1x, b1y)
        wallPath.close()
        fillPaint.color = colorInt
        nc.drawPath(wallPath, fillPaint)
        return true
    }

    companion object {
        private const val SUN_BRUSH_RADIUS = 100f
    }
}
