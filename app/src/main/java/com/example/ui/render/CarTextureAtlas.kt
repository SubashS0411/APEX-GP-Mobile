package com.example.ui.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import com.example.game.GraphicsQuality
import java.io.File
import java.io.FileOutputStream

/**
 * Procedural texture generator & cache for Phase 2 car visuals:
 * - 512x512 diagonal twill carbon weave BitmapShader (wings, floor, diffuser, halo, wishbones)
 * - 1024x512 fictional team livery atlas per team (stripes, sponsors, race numbers)
 * - Zero external assets; safe fallback in pure JVM unit tests; full recycle() in dispose().
 */
object CarTextureAtlas {

    data class LiveryMeta(
        val teamId: String,
        val teamName: String,
        val shortName: String,
        val number: Int,
        val primaryArgb: Long,
        val accentArgb: Long,
        val sponsorMain: String,
        val sponsorSub: String,
        val helmetArgb: Long
    )

    val teamLiveries: List<LiveryMeta> = listOf(
        LiveryMeta(
            teamId = "velo",
            teamName = "Scuderia Velo",
            shortName = "VELO",
            number = 16,
            primaryArgb = 0xFFE11D2EL,
            accentArgb = 0xFFF8FAFC,
            sponsorMain = "KINETIX",
            sponsorSub = "VELOCE OIL",
            helmetArgb = 0xFFFFFFFFL
        ),
        LiveryMeta(
            teamId = "aero",
            teamName = "Aero Cyan",
            shortName = "AERO",
            number = 27,
            primaryArgb = 0xFF00D2E6L,
            accentArgb = 0xFF0F172A,
            sponsorMain = "AEROX",
            sponsorSub = "PULSE 5G",
            helmetArgb = 0xFF00E5FFL
        ),
        LiveryMeta(
            teamId = "solaris",
            teamName = "Solaris GP",
            shortName = "SOL",
            number = 4,
            primaryArgb = 0xFFFACC15L,
            accentArgb = 0xFF1E293B,
            sponsorMain = "STRATA",
            sponsorSub = "APEX TECH",
            helmetArgb = 0xFF1E293BL
        ),
        LiveryMeta(
            teamId = "nord",
            teamName = "Nord Silver",
            shortName = "NORD",
            number = 63,
            primaryArgb = 0xFFCBD5E1L,
            accentArgb = 0xFF0F172A,
            sponsorMain = "VOLTIX",
            sponsorSub = "NORDIC",
            helmetArgb = 0xFFE11D2EL
        )
    )

    fun metaForTeam(teamId: String): LiveryMeta =
        teamLiveries.firstOrNull { it.teamId == teamId } ?: teamLiveries.first()

    @Volatile private var cacheDir: File? = null
    @Volatile var cacheGeneration: Int = 0
        private set
    private val lock = Any()
    private var qualityScale: Float = 1.0f
    private var activeScaleTag: String = "h"
    private var carbonBitmap: Bitmap? = null
    private var carbonShader: BitmapShader? = null
    private const val MAX_LIVERY_CACHE = 8
    private val liveryBitmaps = object : LinkedHashMap<String, Bitmap>(MAX_LIVERY_CACHE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean {
            return size > MAX_LIVERY_CACHE
        }
    }

    /** Configures persistent disk cache directory (native IndexedDB equivalent). */
    fun setCacheDir(dir: File?) {
        cacheDir = dir?.apply { if (!exists()) mkdirs() }
    }

    /** Adjusts procedural texture resolution scale by GraphicsQuality tier. */
    fun applyQuality(quality: GraphicsQuality) = synchronized(lock) {
        val targetScale = when (quality) {
            GraphicsQuality.LOW -> 0.50f
            GraphicsQuality.MEDIUM -> 0.75f
            GraphicsQuality.HIGH, GraphicsQuality.ULTRA -> 1.0f
        }
        val tag = when (quality) {
            GraphicsQuality.LOW -> "l"
            GraphicsQuality.MEDIUM -> "m"
            GraphicsQuality.HIGH, GraphicsQuality.ULTRA -> "h"
        }
        if (targetScale != qualityScale) {
            qualityScale = targetScale
            activeScaleTag = tag
            disposeLocked()
        }
    }

    /** Pre-warms carbon weave and all 4 team livery atlases (call on background dispatcher). */
    fun prewarmAll(quality: GraphicsQuality, onProgress: (Float) -> Unit = {}) {
        applyQuality(quality)
        getCarbonShader()
        onProgress(0.2f)
        val total = teamLiveries.size.coerceAtLeast(1)
        teamLiveries.forEachIndexed { idx, meta ->
            getLiveryAtlas(meta.teamId, meta.primaryArgb, meta.accentArgb, meta.number)
            onProgress(0.2f + 0.8f * ((idx + 1).toFloat() / total))
        }
    }

    /** Releases cached bitmap references cleanly on OS trimMemory (recreated lazily on demand). */
    fun trimMemory() {
        dispose()
    }

    /** Estimated GPU/RAM bitmap bytes held by cached procedural car textures. */
    val memoryBytes: Long
        get() = synchronized(lock) {
            var total = 0L
            carbonBitmap?.let { if (!it.isRecycled) total += it.byteCount.toLong() }
            for (bmp in liveryBitmaps.values) {
                if (!bmp.isRecycled) total += bmp.byteCount.toLong()
            }
            total
        }

    fun getCarbonShader(): BitmapShader? = synchronized(lock) {
        val existingBmp = carbonBitmap
        carbonShader?.let {
            if (existingBmp != null && !existingBmp.isRecycled) return@synchronized it
        }
        try {
            val size = (512 * qualityScale).toInt().coerceAtLeast(128)
            val cacheFile = cacheDir?.let { File(it, "carbon_v2_${activeScaleTag}_$size.png") }
            val loaded = if (cacheFile != null && cacheFile.exists()) {
                BitmapFactory.decodeFile(cacheFile.absolutePath).also {
                    if (it == null) runCatching { cacheFile.delete() }
                }
            } else null
            val bmp = loaded ?: run {
                val created = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val cell = (16 * qualityScale).toInt().coerceAtLeast(6)
                val c = Canvas(created)
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                c.drawColor(0xFF12161D.toInt())
                for (y in 0 until size step cell) {
                    for (x in 0 until size step cell) {
                        val phase = ((x / cell) + (y / cell)) % 2
                        p.color = if (phase == 0) 0xFF202733.toInt() else 0xFF161B24.toInt()
                        c.drawRect(x.toFloat(), y.toFloat(), (x + cell).toFloat(), (y + cell).toFloat(), p)
                        p.color = if (phase == 0) 0xFF2B3444.toInt() else 0xFF1C222E.toInt()
                        c.drawLine(x.toFloat(), (y + cell).toFloat(), (x + cell).toFloat(), y.toFloat(), p)
                    }
                }
                // Pre-composite clearcoat dark tint once so CarRenderer emits a single drawPath per carbon run
                c.drawColor(0x731A202C)
                if (cacheFile != null) saveBitmapQuietly(created, cacheFile)
                created
            }
            carbonBitmap = bmp
            val shader = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            carbonShader = shader
            shader
        } catch (_: Throwable) {
            null
        }
    }

    fun getLiveryAtlas(teamId: String, primaryArgb: Long, accentArgb: Long, number: Int): Bitmap? = synchronized(lock) {
        val key = "$teamId:$primaryArgb:$accentArgb:$number:$activeScaleTag"
        liveryBitmaps[key]?.let { if (!it.isRecycled) return@synchronized it }
        try {
            val w = (1024 * qualityScale).toInt().coerceAtLeast(256)
            val h = (512 * qualityScale).toInt().coerceAtLeast(128)
            val safeFile = cacheDir?.let {
                File(it, "livery_${teamId}_${number}_${primaryArgb.toString(16)}_${accentArgb.toString(16)}_$activeScaleTag.png")
            }
            val cached = if (safeFile != null && safeFile.exists()) {
                BitmapFactory.decodeFile(safeFile.absolutePath).also {
                    if (it == null) runCatching { safeFile.delete() }
                }
            } else null
            if (cached != null) {
                liveryBitmaps[key] = cached
                return@synchronized cached
            }

            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val meta = metaForTeam(teamId)

            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            val pCol = primaryArgb.toInt()
            val aCol = accentArgb.toInt()
            bgPaint.shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                pCol,
                darkenArgb(pCol, 0.72f),
                Shader.TileMode.CLAMP
            )
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

            // Crisp diagonal racing slashes
            val stripe = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = aCol }
            val path = Path().apply {
                moveTo(w * 0.08f, h.toFloat())
                lineTo(w * 0.34f, 0f)
                lineTo(w * 0.44f, 0f)
                lineTo(w * 0.18f, h.toFloat())
                close()
            }
            c.drawPath(path, stripe)
            path.reset()
            path.moveTo(w * 0.48f, 0f)
            path.lineTo(w * 0.54f, 0f)
            path.lineTo(w * 0.28f, h.toFloat())
            path.lineTo(w * 0.22f, h.toFloat())
            path.close()
            stripe.color = withAlpha(aCol, 180)
            c.drawPath(path, stripe)

            // Fictional sponsor wordmark banner
            val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = contrastTextColor(pCol)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC)
                textSize = 96f * qualityScale
                textAlign = Paint.Align.LEFT
            }
            c.drawText(meta.sponsorMain, w * 0.42f, h * 0.58f, txt)
            txt.textSize = 40f * qualityScale
            txt.color = withAlpha(contrastTextColor(pCol), 210)
            c.drawText(meta.sponsorSub, w * 0.43f, h * 0.78f, txt)

            // Bold race number decal on right tile corner
            txt.textAlign = Paint.Align.CENTER
            txt.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            txt.textSize = 180f * qualityScale
            txt.color = aCol
            c.drawText("$number", w * 0.87f, h * 0.65f, txt)

            if (safeFile != null) saveBitmapQuietly(bmp, safeFile)
            liveryBitmaps[key] = bmp
            bmp
        } catch (_: Throwable) {
            null
        }
    }

    private fun saveBitmapQuietly(bmp: Bitmap, file: File) {
        try {
            val tmp = File(file.parentFile, "${file.name}.${System.nanoTime()}.tmp")
            FileOutputStream(tmp).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 90, out)
            }
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        } catch (_: Throwable) {
            // Disk cache is opportunistic; ignore storage full/read-only failures cleanly
        }
    }

    fun dispose() = synchronized(lock) {
        disposeLocked()
    }

    // Clear references instead of calling recycle() so Compose ImageBitmaps never crash mid-frame.
    private fun disposeLocked() {
        carbonShader = null
        carbonBitmap = null
        liveryBitmaps.clear()
        cacheGeneration++
    }

    private fun darkenArgb(argb: Int, mult: Float): Int {
        val a = (argb ushr 24) and 0xFF
        val r = (((argb ushr 16) and 0xFF) * mult).toInt().coerceIn(0, 255)
        val g = (((argb ushr 8) and 0xFF) * mult).toInt().coerceIn(0, 255)
        val b = ((argb and 0xFF) * mult).toInt().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun withAlpha(argb: Int, alpha: Int): Int =
        (alpha.coerceIn(0, 255) shl 24) or (argb and 0x00FFFFFF)

    private fun contrastTextColor(bg: Int): Int {
        val r = (bg ushr 16) and 0xFF
        val g = (bg ushr 8) and 0xFF
        val b = bg and 0xFF
        val lum = r * 0.299f + g * 0.587f + b * 0.114f
        return if (lum > 165f) 0xFF0F172A.toInt() else 0xFFFFFFFF.toInt()
    }
}
