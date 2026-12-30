package com.example.ui.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.example.game.GraphicsQuality
import java.io.File
import java.io.FileOutputStream

/**
 * Procedural cached trackside CanvasTexture generator (Phase 4):
 * - Fictional sponsor billboard textures (512x128) — zero real F1/FIA brands
 * - LED trackside banner texture (512x96)
 * - Pure procedural, zero external assets, JVM-test safe, recycled cleanly in dispose().
 */
object TrackTextureCache {

    val fictionalSponsors: List<String> = listOf(
        "KINETIX",
        "AEROX",
        "VELOCE OIL",
        "PULSE 5G",
        "STRATA",
        "VOLTIX"
    )

    @Volatile private var cacheDir: File? = null
    private val lock = Any()
    private var qualityScale: Float = 1.0f
    private var activeScaleTag: String = "h"
    private const val MAX_BILLBOARD_CACHE = 24
    private val billboardBitmaps = object : LinkedHashMap<String, Bitmap>(MAX_BILLBOARD_CACHE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean = size > MAX_BILLBOARD_CACHE
    }
    private val billboardImageBitmaps = object : LinkedHashMap<String, ImageBitmap>(MAX_BILLBOARD_CACHE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean = size > MAX_BILLBOARD_CACHE
    }
    private var ledBannerBitmap: Bitmap? = null
    private var ledBannerImageBitmap: ImageBitmap? = null

    val textureCount: Int
        get() = synchronized(lock) { billboardBitmaps.size + (if (ledBannerBitmap != null) 1 else 0) }

    fun setCacheDir(dir: File?) {
        cacheDir = dir?.apply { if (!exists()) mkdirs() }
    }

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

    fun prewarmAll(quality: GraphicsQuality) {
        applyQuality(quality)
        val defaultAccents = longArrayOf(0xFFE11D2EL, 0xFF00D2E6L, 0xFFF59E0BL, 0xFF22C55EL, 0xFF6366F1L, 0xFFEC4899L)
        for (i in fictionalSponsors.indices) {
            getBillboardBitmap(i, defaultAccents[i % defaultAccents.size])
        }
        getLedBannerBitmap()
    }

    fun trimMemory() {
        dispose()
    }

    val memoryBytes: Long
        get() = synchronized(lock) {
            var total = 0L
            for (bmp in billboardBitmaps.values) {
                if (!bmp.isRecycled) total += bmp.byteCount.toLong()
            }
            ledBannerBitmap?.let { if (!it.isRecycled) total += it.byteCount.toLong() }
            total
        }

    fun sponsorName(index: Int): String {
        val safeIdx = ((index % fictionalSponsors.size) + fictionalSponsors.size) % fictionalSponsors.size
        return fictionalSponsors[safeIdx]
    }

    fun getBillboardBitmap(index: Int, accentArgb: Long): Bitmap? = synchronized(lock) {
        val idx = (((index % fictionalSponsors.size) + fictionalSponsors.size) % fictionalSponsors.size)
        val key = "$idx:${accentArgb.toString(16)}:$activeScaleTag"
        billboardBitmaps[key]?.let { if (!it.isRecycled) return@synchronized it }
        try {
            val w = (512 * qualityScale).toInt().coerceAtLeast(128)
            val h = (128 * qualityScale).toInt().coerceAtLeast(32)
            val file = cacheDir?.let { File(it, "billboard_${idx}_${accentArgb.toString(16)}_$activeScaleTag.png") }
            val cached = if (file != null && file.exists()) {
                BitmapFactory.decodeFile(file.absolutePath).also {
                    if (it == null) runCatching { file.delete() }
                }
            } else null
            if (cached != null) {
                billboardBitmaps[key] = cached
                return@synchronized cached
            }
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val col = accentArgb.toInt()
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), darken(col, 0.45f), col, Shader.TileMode.CLAMP)
            }
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bg)

            // Crisp diagonal racing chevron
            val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF }
            c.drawRect(w * 0.04f, 0f, w * 0.08f, h.toFloat(), bar)
            c.drawRect(w * 0.90f, 0f, w * 0.96f, h.toFloat(), bar)

            val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = contrastColor(col)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC)
                textSize = 54f * qualityScale
                textAlign = Paint.Align.CENTER
            }
            c.drawText(sponsorName(idx), w * 0.5f, h * 0.68f, txt)
            if (file != null) saveBitmapQuietly(bmp, file)
            billboardBitmaps[key] = bmp
            billboardImageBitmaps[key] = bmp.asImageBitmap()
            bmp
        } catch (_: Throwable) {
            null
        }
    }

    fun getBillboardImageBitmap(index: Int, accentArgb: Long): ImageBitmap? = synchronized(lock) {
        val idx = (((index % fictionalSponsors.size) + fictionalSponsors.size) % fictionalSponsors.size)
        val key = "$idx:${accentArgb.toString(16)}:$activeScaleTag"
        billboardImageBitmaps[key]?.let { return@synchronized it }
        val bmp = getBillboardBitmap(index, accentArgb) ?: return@synchronized null
        billboardImageBitmaps.getOrPut(key) { bmp.asImageBitmap() }
    }

    fun getLedBannerBitmap(): Bitmap? = synchronized(lock) {
        ledBannerBitmap?.let { if (!it.isRecycled) return@synchronized it }
        try {
            val w = (512 * qualityScale).toInt().coerceAtLeast(128)
            val h = (96 * qualityScale).toInt().coerceAtLeast(24)
            val file = cacheDir?.let { File(it, "led_banner_$activeScaleTag.png") }
            val cached = if (file != null && file.exists()) {
                BitmapFactory.decodeFile(file.absolutePath).also {
                    if (it == null) runCatching { file.delete() }
                }
            } else null
            if (cached != null) {
                ledBannerBitmap = cached
                return@synchronized cached
            }
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawColor(0xFF0A101B.toInt())
            val stripe = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF00E5FF.toInt() }
            val sH = (10f * qualityScale).coerceAtLeast(3f)
            c.drawRect(0f, 0f, w.toFloat(), sH, stripe)
            c.drawRect(0f, h - sH, w.toFloat(), h.toFloat(), stripe)
            val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFFFFFFF.toInt()
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = 40f * qualityScale
                textAlign = Paint.Align.CENTER
            }
            c.drawText("APEX GP · LIVE", w * 0.5f, h * 0.63f, txt)
            if (file != null) saveBitmapQuietly(bmp, file)
            ledBannerBitmap = bmp
            ledBannerImageBitmap = bmp.asImageBitmap()
            bmp
        } catch (_: Throwable) {
            null
        }
    }

    fun getLedBannerImageBitmap(): ImageBitmap? = synchronized(lock) {
        ledBannerImageBitmap?.let { return@synchronized it }
        val bmp = getLedBannerBitmap() ?: return@synchronized null
        bmp.asImageBitmap().also { ledBannerImageBitmap = it }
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
            // Opportunistic disk cache
        }
    }

    fun dispose() = synchronized(lock) {
        disposeLocked()
    }

    private fun disposeLocked() {
        billboardBitmaps.clear()
        billboardImageBitmaps.clear()
        ledBannerBitmap = null
        ledBannerImageBitmap = null
    }

    private fun darken(argb: Int, factor: Float): Int {
        val a = (argb ushr 24) and 0xFF
        val r = (((argb ushr 16) and 0xFF) * factor).toInt().coerceIn(0, 255)
        val g = (((argb ushr 8) and 0xFF) * factor).toInt().coerceIn(0, 255)
        val b = ((argb and 0xFF) * factor).toInt().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun contrastColor(argb: Int): Int {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        val lum = r * 0.299f + g * 0.587f + b * 0.114f
        return if (lum > 165f) 0xFF0F172A.toInt() else 0xFFFFFFFF.toInt()
    }
}
