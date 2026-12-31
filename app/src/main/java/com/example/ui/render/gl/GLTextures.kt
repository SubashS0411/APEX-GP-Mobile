package com.example.ui.render.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.opengl.GLES30
import android.opengl.GLUtils
import com.example.ui.render.CarTextureAtlas
import java.util.Random

/**
 * Generates crisp procedural mipmapped OpenGL ES 3.0 textures entirely in memory
 * (zero external image files, zero network calls):
 * - Grainy F1 asphalt with micro-aggregate & subtle wear bands
 * - Alternating beveled red/white rumble kerb with rubber scuffs
 * - Mowed stadium grass stripes with subtle organic noise
 * - Gravel trap pebbles
 * - Tyre sidewall texture with "APEX ZERO" lettering & compound ring accent
 * - Tyre tread rubber with radial heat/wear sheen
 */
class GLTextures {
    var asphaltId = 0; private set
    var kerbId = 0; private set
    var grassId = 0; private set
    var gravelId = 0; private set
    var concreteId = 0; private set
    var tyreSidewallId = 0; private set
    var tyreTreadId = 0; private set
    var checkerId = 0; private set
    var buildingId = 0; private set

    private val allIds = IntArray(9)
    private val liveryIds = HashMap<String, Int>(4)

    val textureCount: Int
        get() {
            var count = 0
            for (id in allIds) if (id != 0) count++
            count += liveryIds.size
            return count
        }

    fun createAll() {
        asphaltId = uploadBitmap(genAsphalt(512), repeatS = true, repeatT = true)
        kerbId = uploadBitmap(genKerb(256), repeatS = false, repeatT = true)
        grassId = uploadBitmap(genGrass(512), repeatS = true, repeatT = true)
        gravelId = uploadBitmap(genGravel(256), repeatS = true, repeatT = true)
        concreteId = uploadBitmap(genConcrete(256), repeatS = true, repeatT = true)
        tyreSidewallId = uploadBitmap(genTyreSidewall(512), repeatS = false, repeatT = false)
        tyreTreadId = uploadBitmap(genTyreTread(256), repeatS = true, repeatT = true)
        checkerId = uploadBitmap(genChecker(256), repeatS = false, repeatT = false)
        buildingId = uploadBitmap(genBuilding(512), repeatS = true, repeatT = true)
        allIds[0] = asphaltId; allIds[1] = kerbId; allIds[2] = grassId; allIds[3] = gravelId
        allIds[4] = concreteId; allIds[5] = tyreSidewallId; allIds[6] = tyreTreadId; allIds[7] = checkerId
        allIds[8] = buildingId
    }

    /** Upload one cached procedural livery atlas per fictional team on first use. */
    fun liveryId(teamId: String, primaryArgb: Long, accentArgb: Long, number: Int): Int {
        val key = "$teamId:$primaryArgb:$accentArgb:$number"
        liveryIds[key]?.let { return it }
        val bitmap = CarTextureAtlas.getLiveryAtlas(teamId, primaryArgb, accentArgb, number) ?: return 0
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val id = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        liveryIds[key] = id
        return id
    }

    fun release() {
        GLES30.glDeleteTextures(allIds.size, allIds, 0)
        if (liveryIds.isNotEmpty()) GLES30.glDeleteTextures(liveryIds.size, liveryIds.values.toIntArray(), 0)
        liveryIds.clear()
        for (i in allIds.indices) allIds[i] = 0
    }

    private fun uploadBitmap(bmp: Bitmap, repeatS: Boolean, repeatT: Boolean): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val id = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(
            GLES30.GL_TEXTURE_2D,
            GLES30.GL_TEXTURE_WRAP_S,
            if (repeatS) GLES30.GL_REPEAT else GLES30.GL_CLAMP_TO_EDGE
        )
        GLES30.glTexParameteri(
            GLES30.GL_TEXTURE_2D,
            GLES30.GL_TEXTURE_WRAP_T,
            if (repeatT) GLES30.GL_REPEAT else GLES30.GL_CLAMP_TO_EDGE
        )
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        bmp.recycle()
        return id
    }

    private fun genAsphalt(size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val rng = Random(101L)
        val px = IntArray(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val u = x.toFloat() / size
                // Subtle longitudinal aggregate streaks + crisp racing-line darkness + painted white edge lines
                val grain = (rng.nextInt(34) - 17)
                val macro = ((Math.sin(y * 0.049) * 5.0) + (Math.cos(x * 0.062) * 3.0)).toInt()
                val edgeDist = Math.min(u, 1f - u)
                val isEdgeLine = edgeDist in 0.015f..0.036f
                val isCenterDash = Math.abs(u - 0.5f) < 0.008f && (y % 128) < 44
                val grooveDark = if (Math.abs(u - 0.5f) < 0.24f) -14 else 0
                val base = (66 + grooveDark + grain + macro).coerceIn(28, 120)
                px[y * size + x] = when {
                    isEdgeLine -> 0xFFEAECEF.toInt()
                    isCenterDash -> 0xFF9EA6B2.toInt()
                    else -> (0xFF shl 24) or (base shl 16) or ((base + 2) shl 8) or (base + 6)
                }
            }
        }
        bmp.setPixels(px, 0, size, 0, 0, size, size)
        return bmp
    }

    private fun genKerb(size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawColor(0xFFEAECEF.toInt())
        p.color = 0xFFD91E29.toInt()
        c.drawRect(0f, 0f, size.toFloat(), size * 0.5f, p)
        // Subtle bevel shading + tyre rubber scuffs
        p.shader = LinearGradient(0f, 0f, size.toFloat(), 0f, 0x38000000, 0x00000000, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, size * 0.28f, size.toFloat(), p)
        p.shader = null
        p.color = 0x22000000
        for (i in 0..8) {
            c.drawRect(size * 0.2f, (i * 29 % size).toFloat(), size * 0.85f, (i * 29 % size + 7).toFloat(), p)
        }
        return bmp
    }

    private fun genGrass(size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val rng = Random(202L)
        val px = IntArray(size * size)
        for (y in 0 until size) {
            val stripe = if ((y / 128) % 2 == 0) 6 else -6
            for (x in 0 until size) {
                val gNoise = rng.nextInt(20) - 10
                val wave = (Math.sin(x * 0.031 + y * 0.017) * 4.0).toInt()
                val r = (44 + stripe / 2 + gNoise / 2 + wave / 2).coerceIn(22, 92)
                val g = (88 + stripe + gNoise + wave).coerceIn(44, 134)
                val b = (38 + gNoise / 2).coerceIn(18, 76)
                px[y * size + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        bmp.setPixels(px, 0, size, 0, 0, size, size)
        return bmp
    }

    private fun genGravel(size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val rng = Random(303L)
        val px = IntArray(size * size)
        for (i in px.indices) {
            val n = rng.nextInt(52) - 26
            val r = (158 + n).coerceIn(85, 220)
            val g = (142 + n).coerceIn(74, 200)
            val b = (114 + n).coerceIn(58, 175)
            px[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        bmp.setPixels(px, 0, size, 0, 0, size, size)
        return bmp
    }

    private fun genConcrete(size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFFBDC4CE.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF8C96A6.toInt()
        p.strokeWidth = 3f
        c.drawLine(0f, size * 0.5f, size.toFloat(), size * 0.5f, p)
        c.drawLine(size * 0.5f, 0f, size * 0.5f, size.toFloat(), p)
        // Racing wall stripe accents along top edge
        p.color = 0xFF141B26.toInt()
        c.drawRect(0f, 0f, size.toFloat(), size * 0.20f, p)
        p.color = 0xFF00D2E6.toInt()
        c.drawRect(0f, size * 0.16f, size.toFloat(), size * 0.21f, p)
        return bmp
    }

    private fun genTyreSidewall(size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val half = size * 0.5f
        c.drawColor(0xFF14171E.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Subtle rubber sidewall radial curvature sheen
        p.shader = RadialGradient(
            half, half, half,
            intArrayOf(0xFF0A0D12.toInt(), 0xFF181C24.toInt(), 0xFF232833.toInt(), 0xFF11141A.toInt()),
            floatArrayOf(0f, 0.52f, 0.80f, 1.0f),
            Shader.TileMode.CLAMP
        )
        c.drawCircle(half, half, half, p)
        p.shader = null
        // Sidewall lettering
        p.color = 0xDDE5E7EB.toInt()
        p.textAlign = Paint.Align.CENTER
        p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        p.textSize = size * 0.088f
        c.drawText("APEX", half, half - size * 0.305f, p)
        c.drawText("ZERO", half, half + size * 0.375f, p)
        // Compound segmented stripe arcs tinted neutral white (multiplied by compound color in shader!)
        p.style = Paint.Style.STROKE
        p.strokeWidth = size * 0.042f
        p.color = 0xFFFFFFFF.toInt()
        val rect = android.graphics.RectF(size * 0.12f, size * 0.12f, size * 0.88f, size * 0.88f)
        c.drawArc(rect, 18f, 84f, false, p)
        c.drawArc(rect, 138f, 84f, false, p)
        c.drawArc(rect, 258f, 84f, false, p)
        return bmp
    }

    private fun genTyreTread(size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val rng = Random(404L)
        val px = IntArray(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val u = x.toFloat() / size
                val centerBand = if (u in 0.12f..0.88f) 6 else 0
                val micro = rng.nextInt(18) - 9
                val v = (36 + centerBand + micro).coerceIn(18, 64)
                px[y * size + x] = (0xFF shl 24) or (v shl 16) or ((v + 1) shl 8) or (v + 3)
            }
        }
        bmp.setPixels(px, 0, size, 0, 0, size, size)
        return bmp
    }

    private fun genBuilding(size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFF283140.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Architectural concrete bands & glazed hospitality windows
        p.color = 0xFF3E4A5E.toInt()
        for (row in 0..3) {
            val y = row * (size / 4f)
            c.drawRect(0f, y, size.toFloat(), y + size * 0.055f, p)
        }
        p.color = 0xFF101928.toInt()
        for (row in 0..2) {
            val y = row * (size / 4f) + size * 0.08f
            for (col in 0..5) {
                val x = col * (size / 6f) + 8f
                c.drawRect(x, y, x + size / 6f - 16f, y + size * 0.14f, p)
                p.color = 0xFF22354E.toInt()
                c.drawRect(x, y, x + size / 6f - 16f, y + size * 0.045f, p)
                p.color = 0xFF101928.toInt()
            }
        }
        // Dark pit garage door bays along bottom row
        p.color = 0xFF0E131B.toInt()
        for (col in 0..3) {
            val x = col * (size / 4f) + 14f
            c.drawRect(x, size * 0.78f, x + size / 4f - 28f, size.toFloat(), p)
        }
        // Crisp cyan/red modern motorsport fascia stripe
        p.color = 0xFF00D2E6.toInt()
        c.drawRect(0f, size * 0.74f, size.toFloat(), size * 0.765f, p)
        p.color = 0xFFE11D2E.toInt()
        c.drawRect(0f, size * 0.765f, size.toFloat(), size * 0.78f, p)
        return bmp
    }

    private fun genChecker(size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val cells = 8
        val cs = size.toFloat() / cells
        val p = Paint()
        for (r in 0 until 2) {
            for (col in 0 until cells) {
                p.color = if ((r + col) % 2 == 0) 0xFFF4F6F9.toInt() else 0xFF0E1116.toInt()
                c.drawRect(col * cs, r * (size * 0.5f), (col + 1) * cs, (r + 1) * (size * 0.5f), p)
            }
        }
        return bmp
    }
}
