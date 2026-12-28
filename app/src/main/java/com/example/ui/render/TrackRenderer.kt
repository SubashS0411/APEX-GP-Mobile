package com.example.ui.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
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
 * Upgraded Stage 2 procedural 3D-projected track renderer with Time-of-Day atmosphere,
 * drifting clouds, birds, distant city skyline, mowed grass, speckled gravel, grainy asphalt,
 * 3D raised kerbs, grid boxes, pit lane speed-limit lines, lit particles, heat haze,
 * sun glare/lens flare, boost chromatic radial streaks, subtle vignette, and cached brushes.
 */
class TrackRenderer {
    private val quad = Path()
    private val hills = Path()
    private val birdPath = Path()
    private val shaftPath = Path()
    private val rainPath = Path()
    private val rainStroke = Stroke(width = 1.6f)
    private val proj = SceneProjector()
    private val carOrder = ArrayList<Vehicle>(4)
    private val stats = IntArray(2) // [0] = drawOps, [1] = triangles
    private val skyEnvCache = SkyEnvironmentCache()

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

        // Multi-stop ACES tone-mapped sky endpoints (zenith -> mid -> warm horizon glow -> haze)
        val gradedSkyTop = SkyEnvironmentCache.applyAcesToneAndGrade(atm.skyTopArgb, rig.exposure, rig.gradeWarmth, rig.gradeContrast)
        val gradedSkyBot = SkyEnvironmentCache.applyAcesToneAndGrade(atm.skyBottomArgb, rig.exposure, rig.gradeWarmth, rig.gradeContrast)
        val gradedSkyMid = SkyEnvironmentCache.lerpArgb(gradedSkyTop, gradedSkyBot, 0.52f)
        val gradedHorizonGlow = SkyEnvironmentCache.lerpArgb(gradedSkyBot, rig.sunColorArgb, if (atm.isNight) 0.06f else 0.28f)

        // Cache sky & fog gradient brushes keyed by (colors + horizon + tier)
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
        val fogKey = atm.fogArgb + hz.toInt().toLong() * 17L
        if (cachedFogKey != fogKey || cachedFogBrush == null) {
            cachedFogKey = fogKey
            cachedFogBrush = Brush.verticalGradient(
                listOf(Color.Transparent, Color(atm.fogArgb).copy(alpha = atm.fogAlpha), Color.Transparent),
                (hz - 44f).coerceAtLeast(0f), hz + 76f
            )
        }

        val leaderText = "P1 $leaderCode"
        val lapText = "LAP $lapNumber/${GameConfig.TOTAL_LAPS}"
        var ambientPreNs = 0L
        var propsNs = 0L

        with(scope) {
            // 1. Sky gradient + storm overcast darkening when rain hits
            drawRect(cachedSkyBrush!!, size = Size(w, hz + 22f))
            if (rain > 0.05f) {
                drawRect(Color(0xFF1A2433).copy(alpha = rain * 0.56f), size = Size(w, hz + 22f))
            }
            stats[0] += 1; stats[1] += 2

            // Stars for Night & Sunset presets
            if (atm.starAlpha > 0.05f) {
                for (i in 0..38) {
                    val sx = ((i * 197 + 41) % 1000) / 1000f * w
                    val sy = ((i * 89 + 17) % 1000) / 1000f * (hz * 0.72f)
                    val tw = (0.35f + 0.65f * abs(sin(timeSec * 1.9f + i))) * atm.starAlpha
                    drawCircle(Color.White.copy(alpha = tw), radius = if (i % 7 == 0) 2.0f else 1.2f, center = Offset(sx, sy))
                }
                stats[0] += 1
            }

            // 2. Sun / Moon glow & halo (cached brush keyed by quantized sun position + color)
            val sunX = (w * 0.5f - (camHeading / 3.14159f) * w * 0.85f + w * 2f) % w
            val sunY = hz * atm.sunPosY
            val sr = minOf(w, h) * 0.062f
            val qSunX = (sunX * 0.25f).toLong()
            val qSunY = (sunY * 0.25f).toLong()
            val sunKey = atm.sunColorArgb xor (qSunX shl 16) xor (qSunY shl 4) xor sr.toLong()
            if (cachedSunKey != sunKey || cachedSunBrush == null) {
                cachedSunKey = sunKey
                cachedSunBrush = Brush.radialGradient(
                    listOf(Color(atm.sunColorArgb).copy(alpha = 0.68f), Color.Transparent),
                    Offset(sunX, sunY),
                    sr * 3.4f
                )
            }
            drawCircle(cachedSunBrush!!, sr * 3.4f, Offset(sunX, sunY))
            drawCircle(Color(atm.sunColorArgb), sr * 0.62f, Offset(sunX, sunY))
            stats[0] += 2; stats[1] += 4

            val ambientStartNs = System.nanoTime()

            // 3. Multi-layer volumetric-style procedural clouds (sunlit top + shaded underside)
            if (quality.cloudCount > 0) {
                val cloudTop = Color(atm.cloudArgb).copy(alpha = if (atm.isNight) 0.22f else 0.72f)
                val cloudBase = Color(SkyEnvironmentCache.blendWithFog(atm.cloudArgb, atm.skyTopArgb, 0.35f)).copy(alpha = if (atm.isNight) 0.16f else 0.50f)
                for (ci in 0 until quality.cloudCount) {
                    val speed = 5f + (ci % 3) * 2.8f
                    val base = (ci * 241f + timeSec * speed - camHeading * 140f)
                    val cx = ((base % (w + 280f)) + (w + 280f)) % (w + 280f) - 140f
                    val cy = hz * (0.12f + (ci % 4) * 0.125f)
                    val cw = 78f + (ci % 3) * 38f
                    drawOval(cloudBase, Offset(cx, cy + cw * 0.05f), Size(cw * 1.04f, cw * 0.22f))
                    drawOval(cloudTop, Offset(cx + cw * 0.08f, cy - cw * 0.02f), Size(cw * 0.88f, cw * 0.24f))
                    drawOval(cloudTop, Offset(cx + cw * 0.24f, cy - cw * 0.11f), Size(cw * 0.52f, cw * 0.26f))
                }
                stats[0] += quality.cloudCount * 2
            }

            // Distant drifting birds on Medium+
            if (quality.birdCount > 0 && !atm.isNight) {
                for (bi in 0 until quality.birdCount) {
                    val bx = (((bi * 183f + timeSec * (18f + bi * 2f) - camHeading * 160f) % (w + 80f)) + (w + 80f)) % (w + 80f) - 40f
                    val by = hz * (0.28f + (bi % 3) * 0.10f) + sin(timeSec * 2.5f + bi) * 5f
                    val flap = sin(timeSec * 9f + bi * 1.3f) * 4f
                    birdPath.reset()
                    birdPath.moveTo(bx - 7f, by + flap)
                    birdPath.lineTo(bx, by)
                    birdPath.lineTo(bx + 7f, by + flap)
                    drawPath(birdPath, Color(0xFF1F2937).copy(alpha = 0.65f))
                }
                stats[0] += quality.birdCount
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
            val groundA = Color(atm.groundArgb)
            val groundB = Color(atm.groundStripeArgb)
            drawRect(groundA, Offset(0f, hz), Size(w, h - hz))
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

            // 6. Back-to-front circuit segments
            val n = track.samples.size
            val baseIdx = track.getTrackInfo(camX, camZ, camHintIndex).index
            // Dynamic resolution/detail scale (0.60 - 1.00) driven by live FPS governor
            val dScale = perfMonitor.dynamicScale.coerceIn(0.6f, 1.0f)
            val ahead = (quality.aheadSegments * dScale).toInt().coerceAtLeast(32)
            val behind = (quality.behindSegments * dScale).toInt().coerceAtLeast(5)
            val kerbA = Color(th.kerbAArgb); val kerbB = Color(th.kerbBArgb)
            val roadA = Color(atm.asphaltAArgb); val roadB = Color(atm.asphaltBArgb)
            val gravelA = if (atm.isNight) Color(0xFF474035) else Color(0xFF9C8B6E)
            val gravelB = if (atm.isNight) Color(0xFF3A342B) else Color(0xFF8A795E)
            val rw = GameConfig.ROAD_HALF_WIDTH; val kw = rw + GameConfig.KERB_WIDTH; val bw = GameConfig.BARRIER_HALF_WIDTH

            var offset = ahead
            while (offset >= -behind) {
                // Far-segment LOD: merge distant pairs (step = 2) to cut road drawPath calls ~40% with zero near loss
                val segStep = if (offset > 44) 2 else 1
                val i0 = (baseIdx + offset + n) % n
                val i1 = (i0 + segStep) % n
                val s0 = track.samples[i0]; val s1 = track.samples[i1]
                if (proj.toCamZ(s0.x, s0.z) < proj.nearPlane && proj.toCamZ(s1.x, s1.z) < proj.nearPlane) {
                    offset -= segStep
                    continue
                }

                val alt = (i0 / 2) % 2 == 0
                val mowerStripe = (i0 / 4) % 2 == 0
                val outerGrass = if (mowerStripe) groundA else groundB

                // Two-tone mowed grass shoulders outside barriers
                drawQuad(this, s0, s1, -bw - 18f, -bw, outerGrass)
                drawQuad(this, s0, s1, bw, bw + 18f, outerGrass)

                // Run-off areas: noise-alternating gravel traps at heavy braking corners, painted run-off otherwise
                val lGravel = s0.curvature > 0.0085f
                val rGravel = s0.curvature < -0.0085f
                val lRunoff = if (lGravel) (if (alt) gravelA else gravelB) else Color(0xFF354556)
                val rRunoff = if (rGravel) (if (alt) gravelA else gravelB) else Color(0xFF354556)
                drawQuad(this, s0, s1, -bw, -kw, lRunoff)
                drawQuad(this, s0, s1, kw, bw, rRunoff)

                // 3D raised striped kerbs (visible side lip + flat top)
                val showKerb = abs(s0.curvature) > 0.0038f || i0 % 38 < 2
                if (showKerb) {
                    val kc = if (alt) kerbA else kerbB
                    drawQuad(this, s0, s1, -kw, -rw, kc)
                    drawQuad(this, s0, s1, rw, kw, kc)
                    // Glowing night/sunset kerb reflector strips lining corner apexes
                    if (atm.floodlightsOn && offset < 60 && alt) {
                        val glowCol = if (i0 % 4 == 0) Color(0xFFFFE57F) else Color(0xFF38BDF8).copy(alpha = 0.72f)
                        drawQuad(this, s0, s1, -rw - 0.16f, -rw + 0.08f, glowCol)
                        drawQuad(this, s0, s1, rw - 0.08f, rw + 0.16f, glowCol)
                    }
                    if (offset < 48 && quality != GraphicsQuality.LOW) {
                        drawRaisedKerbLip(this, s0, s1, -kw, if (alt) kerbB else kerbA)
                        drawRaisedKerbLip(this, s0, s1, kw, if (alt) kerbB else kerbA)
                    }
                } else {
                    drawQuad(this, s0, s1, -kw, -rw, outerGrass)
                    drawQuad(this, s0, s1, rw, kw, outerGrass)
                }

                // Asphalt with fine grain, rubbered groove, off-line dust, expansion joints & patch repairs
                drawQuad(this, s0, s1, -rw, rw, if (alt) roadA else roadB)
                if (offset < 64) {
                    if (quality.drawAsphaltDetails) {
                        // Lighter off-line dust shoulders
                        drawQuad(this, s0, s1, -rw, -rw * 0.62f, Color(0x14D8CBB8))
                        drawQuad(this, s0, s1, rw * 0.62f, rw, Color(0x14D8CBB8))
                        // Darker rubbered racing groove
                        drawQuad(this, s0, s1, -rw * 0.34f, rw * 0.34f, Color(0x28000000))
                        // Occasional patched repair & expansion joint line
                        if (i0 % 37 == 0) {
                            drawQuad(this, s0, s1, -rw * 0.55f, rw * 0.15f, Color(0x2A0B0E14))
                        }
                        if (i0 % 18 == 0) {
                            drawQuad(this, s0, s1, -rw, rw, Color(0x16000000))
                        }
                    }
                    // Glossy wet asphalt sheen tinted by cached sky horizon reflection
                    if (wet > 0.15f) {
                        drawQuad(this, s0, s1, -rw, rw, Color(0xFF0A1624).copy(alpha = wet * 0.34f))
                        if (i0 % 3 == 0) {
                            drawQuad(this, s0, s1, -rw * 0.25f, rw * 0.25f, Color(envHorizonReflect).copy(alpha = wet * 0.16f))
                        }
                    }
                    // Track-edge white lines + dashed center line
                    drawQuad(this, s0, s1, -rw, -rw + 0.28f, Color(0xE2F4F6F9))
                    drawQuad(this, s0, s1, rw - 0.28f, rw, Color(0xE2F4F6F9))
                    if (i0 % 4 == 0) drawQuad(this, s0, s1, -0.14f, 0.14f, Color(0x4AFFFFFF))
                }

                // Pit lane running parallel to main straight with entry chevrons & glowing box pad
                if (s0.t >= GameConfig.PIT_LANE_ENTRY_T || s0.t <= GameConfig.PIT_LANE_EXIT_T) {
                    val inBox = s0.t in GameConfig.PIT_BOX_T_MIN..GameConfig.PIT_BOX_T_MAX
                    val laneBg = if (inBox) Color(0xFF1F2D3D) else Color(0xFF1A2029)
                    drawQuad(this, s0, s1, rw + 0.6f, rw + 5.6f, laneBg)
                    // Pit entry guidance strip
                    val entryPulse = if ((timeSec * 4f).toInt() % 2 == 0) Color(0xFF00E5FF) else Color(0xFFFACC15)
                    if (s0.t in GameConfig.PIT_LANE_ENTRY_T..0.93f) {
                        drawQuad(this, s0, s1, rw + 0.4f, rw + 1.0f, entryPulse)
                        if (i0 % 2 == 0) drawQuad(this, s0, s1, rw + 1.6f, rw + 4.6f, entryPulse.copy(alpha = 0.32f))
                    } else if (alt) {
                        drawQuad(this, s0, s1, rw + 0.45f, rw + 0.85f, Color(0xFF00E5FF))
                    }
                    // Glowing amber pit-box target pad
                    if (inBox) {
                        drawQuad(this, s0, s1, rw + 1.4f, rw + 5.2f, Color(0x88FACC15))
                        drawQuad(this, s0, s1, rw + 1.8f, rw + 4.8f, Color(0x4400E5FF))
                    } else if (i0 % 6 == 0) {
                        drawQuad(this, s0, s1, rw + 3.0f, rw + 3.4f, Color(0xAAFACC15))
                    }
                    // Low concrete pit wall separating track from pit lane (leaves open entry & exit gaps)
                    if (s0.t >= 0.935f || s0.t <= 0.065f) {
                        val pwRaw = if (alt) 0xFFCBD5E1L else 0xFF1E293BL
                        val pwFog = SkyEnvironmentCache.expFogFactor(offset * 5.2f, rig.fogDensity)
                        val pwCol = Color(SkyEnvironmentCache.blendWithFog(pwRaw, atm.fogArgb, pwFog))
                        drawWall(this, s0, s1, rw + 0.55f, pwCol, height = 0.85f)
                        if (alt && offset < 56) {
                            drawWall(this, s0, s1, rw + 0.55f, Color(0xFF00E5FF), height = 0.98f)
                        }
                        stats[0] += 1; stats[1] += 2
                    }
                }

                // Starting grid slot markings
                if (i0 == n - 12 || i0 == n - 18 || i0 == n - 24 || i0 == n - 30) {
                    val slotLat = if ((i0 / 6) % 2 == 0) -3.0f else 3.0f
                    drawQuad(this, s0, s1, slotLat - 1.1f, slotLat + 1.1f, Color(0xCCF4F6F9))
                }

                // Checkered start/finish line
                if (i0 == 0 || i0 == 1) {
                    for (sq in 0..7) {
                        val l = -rw + (sq / 8f) * (rw * 2f); val r = -rw + ((sq + 1) / 8f) * (rw * 2f)
                        drawQuad(this, s0, s1, l, r, if ((sq + i0) % 2 == 0) Color(0xFFF4F6F9) else Color(0xFF0E1116))
                    }
                }

                // Baked ambient darkening strip at wall bases (grounds barriers across all tiers)
                if (offset < 54) {
                    drawQuad(this, s0, s1, -bw, -bw + 0.95f, Color(0x46000000))
                    drawQuad(this, s0, s1, bw - 0.95f, bw, Color(0x46000000))
                }

                // Concrete barriers with sponsor accent panels + exponential horizon fog fade
                if (offset < 72) {
                    val rawBc = if (alt) 0xFFCBD5E1L else if (i0 % 12 < 2) {
                        th.sponsorColors[(i0 / 12) % th.sponsorColors.size]
                    } else 0xFF8C99ABL
                    val fogAmt = SkyEnvironmentCache.expFogFactor(offset * 5.2f, rig.fogDensity)
                    val bc = Color(SkyEnvironmentCache.blendWithFog(rawBc, atm.fogArgb, fogAmt))
                    drawWall(this, s0, s1, -bw, bc)
                    drawWall(this, s0, s1, bw, bc)
                }

                stats[0] += 8; stats[1] += 16

                // Stage 2 trackside scenery, grandstands, pit complex, signs & trees (O(1) bucketed per sample)
                if (offset in 0..92) {
                    val pr0 = System.nanoTime()
                    for (sub in 0 until segStep) {
                        val subIdx = (i0 + sub) % n
                        TrackPropsRenderer.drawPropsForSegment(
                            scope = this,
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
                            fogDensity = rig.fogDensity
                        )
                    }
                    propsNs += System.nanoTime() - pr0
                }
                offset -= segStep
            }

            // 7. Accumulating asphalt skid marks (bounded by active tier budget)
            val sLimit = particles.activeSkidLimit
            for (si in 0 until sLimit) {
                val sk = particles.skids[si]
                if (!sk.active) continue
                if (!proj.project(sk.x, sk.y, sk.z)) continue
                val x1 = proj.outX; val y1 = proj.outY
                if (!proj.project(sk.x2, sk.y, sk.z2)) continue
                drawLine(
                    Color(0xFF080A0E).copy(alpha = sk.alpha),
                    Offset(x1, y1), Offset(proj.outX, proj.outY),
                    strokeWidth = (sk.width * 13f).coerceIn(2f, 5f)
                )
                stats[0] += 1
            }

            // 8. Depth-sorted 4 cars with LOD & lighting
            carOrder.clear()
            for (c in cars) if (!(cameraMode == CameraMode.COCKPIT && c.isPlayer)) carOrder.add(c)
            carOrder.sortByDescending {
                val dx = it.interpX(alpha) - camX; val dz = it.interpZ(alpha) - camZ
                dx * dx + dz * dz
            }
            for (c in carOrder) CarRenderer.drawCar(this, c, proj, alpha, atm, quality, stats, wet, timeSec, envSkyReflect)

            // 9. Pooled lit smoke, stretched additive sparks, grass/gravel dust, kerb debris, animated boost flame, spray & heat haze
            val smokeTint = Color(SkyEnvironmentCache.lerpArgb(if (atm.isNight) 0xFF94A3B8L else 0xFFEAEFF5L, atm.sunColorArgb, if (atm.isNight) 0.08f else 0.22f))
            val dustTint = if (atm.isNight) Color(0xFF5A4E3C) else Color(0xFFC6A476)
            val pLimit = particles.activeParticleLimit
            for (pi in 0 until pLimit) {
                val p = particles.items[pi]
                if (!p.active || !proj.project(p.x, p.y, p.z)) continue
                val sx = proj.outX; val sy = proj.outY
                val life = (1f - p.life / p.maxLife).coerceIn(0f, 1f)
                val rad = (p.size * proj.outScale).coerceIn(1.5f, 52f)
                when (p.kind) {
                    ParticleKind.SMOKE -> {
                        drawCircle(smokeTint.copy(alpha = life * (if (atm.isNight) 0.34f else 0.44f)), rad, Offset(sx, sy))
                    }
                    ParticleKind.SPRAY -> {
                        val spCol = if (atm.isNight) Color(0xFF93C5FD) else Color(0xFFE0F2FE)
                        drawCircle(spCol.copy(alpha = life * (if (atm.isNight) 0.34f else 0.48f)), rad, Offset(sx, sy))
                    }
                    ParticleKind.SPARK -> {
                        // Velocity-aligned stretched additive spark streak
                        if (proj.project(p.x - p.vx * 0.036f, p.y - p.vy * 0.036f, p.z - p.vz * 0.036f)) {
                            drawLine(Color(0xFFFFB703).copy(alpha = life * 0.92f), Offset(proj.outX, proj.outY), Offset(sx, sy), strokeWidth = (rad * 0.9f).coerceIn(1.5f, 4.2f))
                            drawLine(Color(0xFFFFFFFF).copy(alpha = life * 0.78f), Offset((proj.outX + sx) * 0.5f, (proj.outY + sy) * 0.5f), Offset(sx, sy), strokeWidth = (rad * 0.5f).coerceIn(1.0f, 2.2f))
                            stats[0] += 1
                        } else {
                            drawCircle(Color(0xFFFFC845).copy(alpha = life), rad, Offset(sx, sy))
                        }
                    }
                    ParticleKind.FLAME -> {
                        // Animated flickering dual-core cyan/white boost flame
                        val flicker = 0.85f + 0.3f * abs(sin(timeSec * 42f + p.x))
                        drawCircle(Color(0xFF00E5FF).copy(alpha = life * 0.82f), rad * flicker, Offset(sx, sy))
                        drawCircle(Color(0xFFFFFFFF).copy(alpha = life * 0.90f), rad * 0.45f * flicker, Offset(sx, sy))
                        stats[0] += 1
                    }
                    ParticleKind.HEAT -> {
                        drawCircle(Color(0xFFFFFFFF).copy(alpha = life * 0.14f), rad, Offset(sx, sy))
                    }
                    ParticleKind.DUST -> {
                        drawCircle(dustTint.copy(alpha = life * (if (atm.isNight) 0.32f else 0.52f)), rad, Offset(sx, sy))
                    }
                    ParticleKind.DEBRIS -> {
                        val dCol = if (((p.x + p.z) * 10f).toInt() and 1 == 0) Color(0xFFE11D2E) else Color(0xFFF8FAFC)
                        drawRect(dCol.copy(alpha = life), Offset(sx - rad * 0.6f, sy - rad * 0.6f), Size(rad * 1.2f, rad * 1.2f))
                    }
                    ParticleKind.BACKFIRE -> {
                        val flicker = 0.82f + 0.36f * abs(sin(timeSec * 64f + p.x * 3.1f + p.z))
                        val outerCol = if (p.isCoolFlame) Color(0xFF0EA5E9) else Color(0xFFFF4500)
                        val midCol = if (p.isCoolFlame) Color(0xFF38BDF8) else Color(0xFFFFA500)
                        if (proj.project(p.x - p.vx * 0.042f, p.y - p.vy * 0.042f, p.z - p.vz * 0.042f)) {
                            val tx = proj.outX; val ty = proj.outY
                            drawLine(outerCol.copy(alpha = life * 0.68f), Offset(tx, ty), Offset(sx, sy), strokeWidth = (rad * 2.1f * flicker).coerceIn(2.5f, 22f))
                            drawLine(midCol.copy(alpha = life * 0.88f), Offset((tx + sx) * 0.5f, (ty + sy) * 0.5f), Offset(sx, sy), strokeWidth = (rad * 1.25f * flicker).coerceIn(1.8f, 14f))
                            drawCircle(Color(0xFFFFFFFF).copy(alpha = life * 0.94f), rad * 0.52f * flicker, Offset(sx, sy))
                            stats[0] += 2
                        } else {
                            drawCircle(outerCol.copy(alpha = life * 0.72f), rad * 1.35f * flicker, Offset(sx, sy))
                            drawCircle(midCol.copy(alpha = life * 0.90f), rad * 0.85f * flicker, Offset(sx, sy))
                            drawCircle(Color(0xFFFFFFFF).copy(alpha = life * 0.95f), rad * 0.42f * flicker, Offset(sx, sy))
                            stats[0] += 2
                        }
                    }
                }
                stats[0] += 1
            }

            // 10. Bonnet / Cockpit Halo overlay
            if (cameraMode == CameraMode.COCKPIT) CarRenderer.drawCockpitBonnet(this, player)

            // 11. Atmospheric height fog band, storm haze & mood exposure overlay
            drawRect(cachedFogBrush!!, Offset(0f, (hz - 44f).coerceAtLeast(0f)), Size(w, 120f))
            if (rain > 0.05f) {
                drawRect(Color(0xFF203044).copy(alpha = rain * 0.18f), size = Size(w, h))
            }
            if (atm.exposureOverlayArgb != 0L) {
                drawRect(Color(atm.exposureOverlayArgb), size = Size(w, h))
            }

            // 11b. Diagonal falling rain streaks batched into a single drawPath call (112 -> 1 draw op)
            if (rain > 0.05f) {
                val maxDrops = when (quality) {
                    GraphicsQuality.LOW -> 32
                    GraphicsQuality.MEDIUM -> 54
                    GraphicsQuality.HIGH -> 84
                    GraphicsQuality.ULTRA -> 112
                }
                val drops = (maxDrops * rain).toInt().coerceAtLeast(6)
                val dropCol = Color(0xFFDCEEFF).copy(alpha = (0.28f + rain * 0.36f).coerceAtMost(0.65f))
                val dx = -12f - rain * 10f
                val dy = 26f + rain * 22f
                val speed = 640f + rain * 460f
                rainPath.reset()
                for (di in 0 until drops) {
                    val rx = (((di * 173f) + (timeSec * 190f) * (1f + (di % 3) * 0.15f)) % (w + 140f)) - 70f
                    val ry = (((di * 97f) + (timeSec * speed) * (0.85f + (di % 4) * 0.12f)) % (h + 80f)) - 40f
                    rainPath.moveTo(rx, ry)
                    rainPath.lineTo(rx + dx, ry + dy)
                }
                drawPath(rainPath, dropCol, style = rainStroke)
                stats[0] += 1
            }

            // 11c. Ground detail speed streaking along road shoulders at high speed (Medium+)
            val highSpeedFrac = ((player.speed - 48f) / 48f).coerceIn(0f, 1f)
            if (quality != GraphicsQuality.LOW && highSpeedFrac > 0.08f) {
                val streakCount = if (quality == GraphicsQuality.MEDIUM) 4 else 8
                val sAlpha = highSpeedFrac * (if (player.boosting) 0.30f else 0.18f)
                val sCol = Color(if (player.boosting) 0xFF00E5FF else 0xFFF8FAFC).copy(alpha = sAlpha)
                for (si in 0 until streakCount) {
                    val side = if (si % 2 == 0) -1f else 1f
                    val prog = ((timeSec * (4.2f + highSpeedFrac * 2.5f) + si * 0.27f) % 1f)
                    val y0 = hz + (h - hz) * (prog * prog)
                    val y1 = y0 + (18f + 56f * prog) * highSpeedFrac
                    val spread = 0.08f + prog * 0.46f
                    val x0 = w * 0.5f + side * w * spread
                    val x1 = x0 + side * (22f + 78f * prog)
                    drawLine(sCol, Offset(x0, y0), Offset(x1, y1), strokeWidth = 1.6f + prog * 2.2f)
                }
                stats[0] += streakCount
            }

            // 12. Tiered Post-FX pass: disabled on LOW, minimal on MEDIUM, full combined pass on HIGH/ULTRA
            if (quality.postFxEnabled) {
                // High-tier bloom sun glare sprite & volumetric light shafts (god rays)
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

                // Subtle horizontal heat haze shimmer bands over distant straights (dry day/golden only)
                if (quality.drawHeatHaze && !atm.isNight && rain < 0.12f) {
                    val hazeCol = Color(0xFFFFFFFF).copy(alpha = 0.045f)
                    for (hi in 0..2) {
                        val hy = hz + 10f + hi * 14f + sin(timeSec * 5.2f + hi * 2.1f) * 3.0f
                        val hw = w * (0.34f + hi * 0.08f)
                        val hx = w * 0.5f - hw * 0.5f + cos(timeSec * 3.4f + hi) * 14f
                        drawRect(hazeCol, Offset(hx, hy), Size(hw, 3.0f))
                    }
                }

                // High-speed radial motion lines, radial blur rim & chromatic aberration boost edge tint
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
                    val streakCol = (if (player.boosting) Color(0xFF00E5FF) else Color(0xFFFFFFFF)).copy(alpha = 0.26f * strength)
                    for (ri in 0..13) {
                        val a = (ri / 14f) * 6.28318f + (timeSec * 2.6f) % 0.45f
                        val r0 = minOf(w, h) * (0.42f - 0.08f * strength)
                        val r1 = maxOf(w, h) * 0.68f
                        drawLine(
                            streakCol,
                            Offset(cx + cos(a) * r0, cy + sin(a) * r0),
                            Offset(cx + cos(a) * r1, cy + sin(a) * r1),
                            strokeWidth = if (player.boosting) 2.2f else 1.4f
                        )
                    }
                }

                // Unified warm/cool broadcast color grading pass
                if (rig.gradeWarmth != 0f) {
                    val gradeTint = if (rig.gradeWarmth > 0f) Color(0xFFFFB86C) else Color(0xFF60A5FA)
                    drawRect(gradeTint.copy(alpha = kotlin.math.abs(rig.gradeWarmth) * 0.22f), size = Size(w, h))
                }

                // Broadcast vignette
                val vKey = w.toInt() * 17 + h.toInt()
                if (cachedVignetteKey != vKey || cachedVignetteBrush == null) {
                    cachedVignetteKey = vKey
                    cachedVignetteBrush = Brush.radialGradient(
                        listOf(Color.Transparent, Color(0x3D000000)),
                        Offset(w * 0.5f, h * 0.5f), maxOf(w, h) * 0.72f
                    )
                }
                drawRect(cachedVignetteBrush!!, size = Size(w, h))

                // Ultra-light procedural film grain flecks
                if (quality.filmGrain) {
                    val baseSeed = (timeSec * 60f).toInt()
                    for (gi in 0..22) {
                        val gx = (((gi * 313 + baseSeed * 79) and 0x7FFF) / 32767f) * w
                        val gy = (((gi * 617 + baseSeed * 43) and 0x7FFF) / 32767f) * h
                        drawCircle(Color.White.copy(alpha = 0.045f), 1.3f, Offset(gx, gy))
                    }
                }
                stats[0] += 6
            } else if (quality == GraphicsQuality.MEDIUM) {
                // Minimal Medium post pass: light vignette + subtle boost tint
                val vKey = w.toInt() * 17 + h.toInt()
                if (cachedVignetteKey != vKey || cachedVignetteBrush == null) {
                    cachedVignetteKey = vKey
                    cachedVignetteBrush = Brush.radialGradient(
                        listOf(Color.Transparent, Color(0x24000000)),
                        Offset(w * 0.5f, h * 0.5f), maxOf(w, h) * 0.76f
                    )
                }
                drawRect(cachedVignetteBrush!!, size = Size(w, h))
                if (player.boosting) drawRect(Color(0x1600E5FF), size = Size(w, h))
                stats[0] += 1
            }

            // 13. Impact flash overlay synced with collision intensity & haptics
            if (impactFlash > 0.01f) {
                drawRect(Color(0xFFFFE5B4).copy(alpha = (impactFlash * 0.36f).coerceIn(0f, 0.32f)), size = Size(w, h))
                stats[0] += 1
            }
        }

        perfMonitor.drawOps = stats[0]
        perfMonitor.triangles = stats[1]
        val totalRenderNs = System.nanoTime() - renderStartNs
        perfMonitor.recordStage(PerfMonitor.PerfStage.AMBIENT_ACTORS, ambientPreNs + propsNs)
        perfMonitor.recordStage(PerfMonitor.PerfStage.RENDER_SUBMIT, (totalRenderNs - ambientPreNs - propsNs).coerceAtLeast(0L))
    }

    private fun drawHills(scope: DrawScope, w: Float, hz: Float, h: Float, col: Color, amp: Float, freq: Float, p: Float) {
        hills.reset(); hills.moveTo(0f, hz + 14f)
        for (i in 0..32) {
            val f = i / 32f
            val a = f * freq + h * 1.4f + p
            hills.lineTo(f * w, hz - abs(sin(a) * 0.55f + cos(a * 1.9f) * 0.35f) * hz * amp - 2f)
        }
        hills.lineTo(w, hz + 14f); hills.close()
        scope.drawPath(hills, col)
    }

    private fun drawCitySkyline(scope: DrawScope, w: Float, hz: Float, camHeading: Float, atm: AtmosphereProfile, timeSec: Float) {
        val baseCol = if (atm.isNight) Color(0xFF0E1420) else Color(atm.hillFarArgb).copy(alpha = 0.65f)
        val winCol = if (atm.floodlightsOn) Color(0xCCFFE5A3) else Color.Transparent
        val shift = (camHeading / 3.14159f) * w * 0.45f
        for (i in 0..17) {
            val bx = (((i * 92f - shift) % (w + 120f)) + (w + 120f)) % (w + 120f) - 60f
            val bw = 20f + (i % 4) * 11f
            val bh = 16f + ((i * 29) % 44)
            scope.drawRect(baseCol, Offset(bx, hz - bh + 6f), Size(bw, bh))
            if (atm.floodlightsOn && bh > 28f) {
                scope.drawRect(winCol, Offset(bx + 4f, hz - bh + 12f), Size(bw - 8f, 3f))
                scope.drawRect(winCol, Offset(bx + 4f, hz - bh + 20f), Size(bw - 8f, 3f))
                if (bh > 44f && (i % 3 == 0)) {
                    val blink = if (((timeSec * 2f + i).toInt() % 2) == 0) 0.9f else 0.25f
                    scope.drawCircle(Color(0xFFFF2A2A).copy(alpha = blink), 2.2f, Offset(bx + bw * 0.5f, hz - bh + 4f))
                }
            }
        }
    }

    private fun drawQuad(scope: DrawScope, s0: TrackSample, s1: TrackSample, ll: Float, lr: Float, col: Color) {
        val l0x = s0.x + s0.nx * ll; val l0z = s0.z + s0.nz * ll
        val r0x = s0.x + s0.nx * lr; val r0z = s0.z + s0.nz * lr
        val l1x = s1.x + s1.nx * ll; val l1z = s1.z + s1.nz * ll
        val r1x = s1.x + s1.nx * lr; val r1z = s1.z + s1.nz * lr
        var zl0 = proj.toCamZ(l0x, l0z); var zr0 = proj.toCamZ(r0x, r0z)
        var zl1 = proj.toCamZ(l1x, l1z); var zr1 = proj.toCamZ(r1x, r1z)
        val n = proj.nearPlane
        if (zl0 < n && zl1 < n && zr0 < n && zr1 < n) return
        var xl0 = proj.toCamX(l0x, l0z); var yl0 = proj.toCamY(s0.y)
        var xr0 = proj.toCamX(r0x, r0z); var yr0 = proj.toCamY(s0.y)
        var xl1 = proj.toCamX(l1x, l1z); var yl1 = proj.toCamY(s1.y)
        var xr1 = proj.toCamX(r1x, r1z); var yr1 = proj.toCamY(s1.y)
        if (zl0 < n && zl1 >= n) { val t = (n - zl0) / (zl1 - zl0); xl0 += (xl1 - xl0) * t; yl0 += (yl1 - yl0) * t; zl0 = n }
        if (zr0 < n && zr1 >= n) { val t = (n - zr0) / (zr1 - zr0); xr0 += (xr1 - xr0) * t; yr0 += (yr1 - yr0) * t; zr0 = n }
        if (zl1 < n && zl0 >= n) { val t = (n - zl1) / (zl0 - zl1); xl1 += (xl0 - xl1) * t; yl1 += (yl0 - yl1) * t; zl1 = n }
        if (zr1 < n && zr0 >= n) { val t = (n - zr1) / (zr0 - zr1); xr1 += (xr0 - xr1) * t; yr1 += (yr0 - yr1) * t; zr1 = n }
        proj.projectCam(xl0, yl0, zl0); val p0x = proj.outX; val p0y = proj.outY
        proj.projectCam(xr0, yr0, zr0); val p1x = proj.outX; val p1y = proj.outY
        proj.projectCam(xr1, yr1, zr1); val p2x = proj.outX; val p2y = proj.outY
        proj.projectCam(xl1, yl1, zl1); val p3x = proj.outX; val p3y = proj.outY
        quad.reset(); quad.moveTo(p0x, p0y); quad.lineTo(p1x, p1y); quad.lineTo(p2x, p2y); quad.lineTo(p3x, p3y); quad.close()
        scope.drawPath(quad, col)
    }

    private fun drawRaisedKerbLip(scope: DrawScope, s0: TrackSample, s1: TrackSample, lat: Float, col: Color) {
        val x0 = s0.x + s0.nx * lat; val z0 = s0.z + s0.nz * lat
        val x1 = s1.x + s1.nx * lat; val z1 = s1.z + s1.nz * lat
        val cz0 = proj.toCamZ(x0, z0); val cz1 = proj.toCamZ(x1, z1)
        if (cz0 < proj.nearPlane || cz1 < proj.nearPlane) return
        proj.projectCam(proj.toCamX(x0, z0), proj.toCamY(s0.y), cz0); val b0x = proj.outX; val b0y = proj.outY
        proj.projectCam(proj.toCamX(x0, z0), proj.toCamY(s0.y + 0.22f), cz0); val t0x = proj.outX; val t0y = proj.outY
        proj.projectCam(proj.toCamX(x1, z1), proj.toCamY(s1.y + 0.22f), cz1); val t1x = proj.outX; val t1y = proj.outY
        proj.projectCam(proj.toCamX(x1, z1), proj.toCamY(s1.y), cz1); val b1x = proj.outX; val b1y = proj.outY
        quad.reset(); quad.moveTo(b0x, b0y); quad.lineTo(t0x, t0y); quad.lineTo(t1x, t1y); quad.lineTo(b1x, b1y); quad.close()
        scope.drawPath(quad, col)
    }

    private fun drawWall(scope: DrawScope, s0: TrackSample, s1: TrackSample, lat: Float, col: Color, height: Float = 1.05f) {
        val x0 = s0.x + s0.nx * lat; val z0 = s0.z + s0.nz * lat
        val x1 = s1.x + s1.nx * lat; val z1 = s1.z + s1.nz * lat
        val cz0 = proj.toCamZ(x0, z0); val cz1 = proj.toCamZ(x1, z1)
        if (cz0 < proj.nearPlane || cz1 < proj.nearPlane) return
        proj.projectCam(proj.toCamX(x0, z0), proj.toCamY(s0.y), cz0); val b0x = proj.outX; val b0y = proj.outY
        proj.projectCam(proj.toCamX(x0, z0), proj.toCamY(s0.y + height), cz0); val t0x = proj.outX; val t0y = proj.outY
        proj.projectCam(proj.toCamX(x1, z1), proj.toCamY(s1.y + height), cz1); val t1x = proj.outX; val t1y = proj.outY
        proj.projectCam(proj.toCamX(x1, z1), proj.toCamY(s1.y), cz1); val b1x = proj.outX; val b1y = proj.outY
        quad.reset(); quad.moveTo(b0x, b0y); quad.lineTo(t0x, t0y); quad.lineTo(t1x, t1y); quad.lineTo(b1x, b1y); quad.close()
        scope.drawPath(quad, col)
    }
}
