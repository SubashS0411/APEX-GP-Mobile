package com.example.ui.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface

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

    private val billboardBitmaps = HashMap<Int, Bitmap>(6)
    private var ledBannerBitmap: Bitmap? = null

    val memoryBytes: Long
        get() {
            var total = 0L
            for (bmp in billboardBitmaps.values) {
                if (!bmp.isRecycled) total += bmp.byteCount.toLong()
            }
            ledBannerBitmap?.let { if (!it.isRecycled) total += it.byteCount.toLong() }
            return total
        }

    fun sponsorName(index: Int): String {
        val safeIdx = ((index % fictionalSponsors.size) + fictionalSponsors.size) % fictionalSponsors.size
        return fictionalSponsors[safeIdx]
    }

    fun getBillboardBitmap(index: Int, accentArgb: Long): Bitmap? {
        val key = (((index % fictionalSponsors.size) + fictionalSponsors.size) % fictionalSponsors.size)
        billboardBitmaps[key]?.let { if (!it.isRecycled) return it }
        return try {
            val w = 512; val h = 128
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
                textSize = 54f
                textAlign = Paint.Align.CENTER
            }
            c.drawText(sponsorName(key), w * 0.5f, h * 0.68f, txt)
            billboardBitmaps[key] = bmp
            bmp
        } catch (_: Throwable) {
            null
        }
    }

    fun getLedBannerBitmap(): Bitmap? {
        ledBannerBitmap?.let { if (!it.isRecycled) return it }
        return try {
            val w = 512; val h = 96
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawColor(0xFF0A101B.toInt())
            val stripe = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF00E5FF.toInt() }
            c.drawRect(0f, 0f, w.toFloat(), 10f, stripe)
            c.drawRect(0f, h - 10f, w.toFloat(), h.toFloat(), stripe)
            val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFFFFFFF.toInt()
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = 40f
                textAlign = Paint.Align.CENTER
            }
            c.drawText("APEX GP · LIVE", w * 0.5f, h * 0.63f, txt)
            ledBannerBitmap = bmp
            bmp
        } catch (_: Throwable) {
            null
        }
    }

    fun dispose() {
        for (bmp in billboardBitmaps.values) {
            if (!bmp.isRecycled) bmp.recycle()
        }
        billboardBitmaps.clear()
        ledBannerBitmap?.let { if (!it.isRecycled) it.recycle() }
        ledBannerBitmap = null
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
