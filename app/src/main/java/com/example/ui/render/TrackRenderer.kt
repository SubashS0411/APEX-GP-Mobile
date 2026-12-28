package com.example.ui.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.example.game.AtmosphereProfile
import com.example.game.CameraMode
import com.example.game.GameConfig
import com.example.game.GraphicsQuality
import com.example.game.PerfMonitor
import com.example.game.RacePhase
import com.example.game.TimeOfDayPreset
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
    private val proj = SceneProjector()
    private val carOrder = ArrayList<Vehicle>(4)
    private val stats = IntArray(2) // [0] = drawOps, [1] = triangles

    // Cached brushes to eliminate steady-state per-frame allocations
    private var cachedSkyKey = 0L
    private var cachedSkyBrush: Brush? = null
    private var cachedFogKey = 0L
    private var cachedFogBrush: Brush? = null
    private var cachedBoostKey = 0
    private var cachedBoostBrush: Brush? = null
    private var cachedVignetteKey = 0
    private var cachedVignetteBrush: Brush? = null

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
        perfMonitor: PerfMonitor
    ) {
        val w = scope.size.width; val h = scope.size.height
        if (w < 10f || h < 10f) return
        stats[0] = 0; stats[1] = 0

        val th = track.definition.theme
        val atm = AtmosphereManager.resolve(th, timeOfDay)
        val fov = if (cameraMode == CameraMode.CHASE) {
            0.92f - (player.speed / 120f) * 0.12f - (if (player.boosting) 0.08f else 0f)
        } else 0.84f
        val pitch = if (cameraMode == CameraMode.CHASE) 0.42f else 0.47f
        proj.configure(w, h, camX, camY, camZ, camHeading, fov, pitch, camShake, timeSec)
        val hz = proj.horizonY

        // Cache sky & fog gradient brushes keyed by (colors + horizon)
        val skyKey = (atm.skyTopArgb xor (atm.skyBottomArgb shl 1)) + hz.toInt().toLong() * 31L
        if (cachedSkyKey != skyKey || cachedSkyBrush == null) {
            cachedSkyKey = skyKey
            cachedSkyBrush = Brush.verticalGradient(listOf(Color(atm.skyTopArgb), Color(atm.skyBottomArgb)), 0f, hz + 22f)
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

        with(scope) {
            // 1. Sky gradient
            drawRect(cachedSkyBrush!!, size = Size(w, hz + 22f))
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

            // 2. Sun / Moon glow & halo
            val sunX = (w * 0.5f - (camHeading / 3.14159f) * w * 0.85f + w * 2f) % w
            val sunY = hz * atm.sunPosY
            val sr = minOf(w, h) * 0.062f
            drawCircle(
                Brush.radialGradient(listOf(Color(atm.sunColorArgb).copy(alpha = 0.68f), Color.Transparent), Offset(sunX, sunY), sr * 3.4f),
                sr * 3.4f, Offset(sunX, sunY)
            )
            drawCircle(Color(atm.sunColorArgb), sr * 0.62f, Offset(sunX, sunY))
            stats[0] += 2; stats[1] += 4

            // 3. Drifting clouds
            if (quality.cloudCount > 0) {
                val cloudCol = Color(atm.cloudArgb).copy(alpha = if (atm.isNight) 0.28f else 0.68f)
                for (ci in 0 until quality.cloudCount) {
                    val speed = 6f + (ci % 3) * 3f
                    val base = (ci * 241f + timeSec * speed - camHeading * 140f)
                    val cx = ((base % (w + 260f)) + (w + 260f)) % (w + 260f) - 130f
                    val cy = hz * (0.14f + (ci % 4) * 0.13f)
                    val cw = 72f + (ci % 3) * 34f
                    drawOval(cloudCol, Offset(cx, cy), Size(cw, cw * 0.26f))
                    drawOval(cloudCol, Offset(cx + cw * 0.22f, cy - cw * 0.10f), Size(cw * 0.56f, cw * 0.28f))
                }
                stats[0] += quality.cloudCount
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

            // 4. Distant mountain range + parallax rolling hills
            drawHills(this, w, hz, camHeading, Color(atm.hillFarArgb), 0.115f, 3.2f, 0.4f)
            if (quality.drawHorizonCity) {
                drawCitySkyline(this, w, hz, camHeading, atm)
            }
            drawHills(this, w, hz + 6f, camHeading * 1.18f, Color(atm.hillNearArgb), 0.06f, 5.2f, 1.7f)

            // 5. Ground plane
            val groundA = Color(atm.groundArgb)
            val groundB = Color(atm.groundStripeArgb)
            drawRect(groundA, Offset(0f, hz), Size(w, h - hz))
            stats[0] += 3; stats[1] += 6

            // 6. Back-to-front circuit segments
            val n = track.samples.size
            val baseIdx = track.getTrackInfo(camX, camZ, camHintIndex).index
            val ahead = quality.aheadSegments
            val behind = quality.behindSegments
            val kerbA = Color(th.kerbAArgb); val kerbB = Color(th.kerbBArgb)
            val roadA = Color(atm.asphaltAArgb); val roadB = Color(atm.asphaltBArgb)
            val gravelA = if (atm.isNight) Color(0xFF474035) else Color(0xFF9C8B6E)
            val gravelB = if (atm.isNight) Color(0xFF3A342B) else Color(0xFF8A795E)
            val rw = GameConfig.ROAD_HALF_WIDTH; val kw = rw + GameConfig.KERB_WIDTH; val bw = GameConfig.BARRIER_HALF_WIDTH

            for (offset in ahead downTo -behind) {
                val i0 = (baseIdx + offset + n) % n
                val i1 = (i0 + 1) % n
                val s0 = track.samples[i0]; val s1 = track.samples[i1]
                if (proj.toCamZ(s0.x, s0.z) < proj.nearPlane && proj.toCamZ(s1.x, s1.z) < proj.nearPlane) continue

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
                    // Track-edge white lines + dashed center line
                    drawQuad(this, s0, s1, -rw, -rw + 0.28f, Color(0xE2F4F6F9))
                    drawQuad(this, s0, s1, rw - 0.28f, rw, Color(0xE2F4F6F9))
                    if (i0 % 4 == 0) drawQuad(this, s0, s1, -0.14f, 0.14f, Color(0x4AFFFFFF))
                }

                // Pit lane running parallel to main straight with speed-limit line & pit wall stripe
                if (s0.t >= 0.89f || s0.t <= 0.10f) {
                    drawQuad(this, s0, s1, rw + 1.5f, rw + 5.0f, Color(0xFF1E242D))
                    if (alt) drawQuad(this, s0, s1, rw + 1.3f, rw + 1.58f, Color(0xFF00E5FF))
                    if (i0 % 6 == 0) drawQuad(this, s0, s1, rw + 3.0f, rw + 3.35f, Color(0x99FACC15))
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

                // Concrete barriers with sponsor accent panels
                if (offset < 72) {
                    val bc = if (alt) Color(0xFFCBD5E1) else if (i0 % 12 < 2) {
                        Color(th.sponsorColors[(i0 / 12) % th.sponsorColors.size])
                    } else Color(0xFF8C99AB)
                    drawWall(this, s0, s1, -bw, bc)
                    drawWall(this, s0, s1, bw, bc)
                }

                stats[0] += 8; stats[1] += 16

                // Stage 2 trackside scenery, grandstands, pit complex, signs & trees
                if (offset in 0..92) {
                    TrackPropsRenderer.drawPropsForSegment(
                        scope = this,
                        track = track,
                        idx = i0,
                        proj = proj,
                        atm = atm,
                        sponsors = th.sponsorColors,
                        quality = quality,
                        phase = phase,
                        lights = lights,
                        timeSec = timeSec,
                        leaderLabel = leaderText,
                        lapLabel = lapText,
                        statsOut = stats
                    )
                }
            }

            // 7. Accumulating asphalt skid marks
            for (sk in particles.skids) {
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
            for (c in carOrder) CarRenderer.drawCar(this, c, proj, alpha, atm, quality, stats)

            // 9. Pooled lit smoke, spark trails, boost flame & exhaust heat haze
            for (p in particles.items) {
                if (!p.active || !proj.project(p.x, p.y, p.z)) continue
                val life = (1f - p.life / p.maxLife).coerceIn(0f, 1f)
                val rad = (p.size * proj.outScale).coerceIn(1.5f, 44f)
                val col = when (p.kind) {
                    ParticleKind.SMOKE -> if (atm.isNight) Color(0xFF94A3B8).copy(alpha = life * 0.34f) else Color(0xFFEAEFF5).copy(alpha = life * 0.44f)
                    ParticleKind.SPARK -> Color(0xFFFFC845).copy(alpha = life)
                    ParticleKind.FLAME -> Color(0xFF00E5FF).copy(alpha = life * 0.88f)
                    ParticleKind.HEAT -> Color(0xFFFFFFFF).copy(alpha = life * 0.14f)
                }
                drawCircle(col, rad, Offset(proj.outX, proj.outY))
                stats[0] += 1
            }

            // 10. Bonnet / Cockpit Halo overlay
            if (cameraMode == CameraMode.COCKPIT) CarRenderer.drawCockpitBonnet(this, player)

            // 11. Atmospheric height fog band & mood exposure overlay
            drawRect(cachedFogBrush!!, Offset(0f, (hz - 44f).coerceAtLeast(0f)), Size(w, 120f))
            if (atm.exposureOverlayArgb != 0L) {
                drawRect(Color(atm.exposureOverlayArgb), size = Size(w, h))
            }

            // 12. Post-FX pass (High / Ultra): sun flare, speed radial blur/chromatic boost, vignette, film grain
            if (quality.postFxEnabled) {
                // Subtle sun lens-flare ghosts when facing toward the sun
                if (sunX > w * 0.08f && sunX < w * 0.92f && atm.sunFlareAlpha > 0.15f) {
                    val fCol = Color(atm.sunColorArgb)
                    val cx = w * 0.5f; val cy = h * 0.5f
                    drawCircle(fCol.copy(alpha = atm.sunFlareAlpha * 0.12f), sr * 1.1f, Offset(sunX + (cx - sunX) * 0.4f, sunY + (cy - sunY) * 0.4f))
                    drawCircle(fCol.copy(alpha = atm.sunFlareAlpha * 0.08f), sr * 0.6f, Offset(sunX + (cx - sunX) * 0.9f, sunY + (cy - sunY) * 0.9f))
                    drawCircle(Color(0xFF00E5FF).copy(alpha = atm.sunFlareAlpha * 0.08f), sr * 0.45f, Offset(sunX + (cx - sunX) * 1.28f, sunY + (cy - sunY) * 1.28f))
                }

                // High-speed radial motion lines & chromatic boost edge tint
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
                    val cx = w * 0.5f; val cy = h * 0.5f
                    for (ri in 0..11) {
                        val a = (ri / 12f) * 6.28318f + (timeSec * 2.4f) % 0.52f
                        val r0 = minOf(w, h) * 0.34f
                        val r1 = maxOf(w, h) * 0.66f
                        drawLine(
                            Color(0x4400E5FF),
                            Offset(cx + cos(a) * r0, cy + sin(a) * r0),
                            Offset(cx + cos(a) * r1, cy + sin(a) * r1),
                            strokeWidth = 2.0f
                        )
                    }
                }

                // Subtle broadcast vignette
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
                stats[0] += 5
            } else if (player.boosting) {
                drawRect(Color(0x1E00E5FF), size = Size(w, h))
            }
        }

        perfMonitor.drawOps = stats[0]
        perfMonitor.triangles = stats[1]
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

    private fun drawCitySkyline(scope: DrawScope, w: Float, hz: Float, camHeading: Float, atm: AtmosphereProfile) {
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

    private fun drawWall(scope: DrawScope, s0: TrackSample, s1: TrackSample, lat: Float, col: Color) {
        val x0 = s0.x + s0.nx * lat; val z0 = s0.z + s0.nz * lat
        val x1 = s1.x + s1.nx * lat; val z1 = s1.z + s1.nz * lat
        val cz0 = proj.toCamZ(x0, z0); val cz1 = proj.toCamZ(x1, z1)
        if (cz0 < proj.nearPlane || cz1 < proj.nearPlane) return
        proj.projectCam(proj.toCamX(x0, z0), proj.toCamY(s0.y), cz0); val b0x = proj.outX; val b0y = proj.outY
        proj.projectCam(proj.toCamX(x0, z0), proj.toCamY(s0.y + 1.05f), cz0); val t0x = proj.outX; val t0y = proj.outY
        proj.projectCam(proj.toCamX(x1, z1), proj.toCamY(s1.y + 1.05f), cz1); val t1x = proj.outX; val t1y = proj.outY
        proj.projectCam(proj.toCamX(x1, z1), proj.toCamY(s1.y), cz1); val b1x = proj.outX; val b1y = proj.outY
        quad.reset(); quad.moveTo(b0x, b0y); quad.lineTo(t0x, t0y); quad.lineTo(t1x, t1y); quad.lineTo(b1x, b1y); quad.close()
        scope.drawPath(quad, col)
    }
}
