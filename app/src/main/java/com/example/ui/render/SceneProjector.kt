package com.example.ui.render

import kotlin.math.cos
import kotlin.math.sin

class SceneProjector {
    var camX = 0f; var camY = 4f; var camZ = 0f
    var camSin = 0f; var camCos = 1f
    var focal = 420f; var halfW = 540f; var halfH = 360f; var horizonY = 260f
    var shakeX = 0f; var shakeY = 0f
    var outX = 0f; var outY = 0f; var outScale = 1f; var outCamZ = 0f
    val nearPlane = 1.4f

    fun configure(w: Float, h: Float, cx: Float, cy: Float, cz: Float, heading: Float, fov: Float, pitch: Float, shake: Float, t: Float) {
        camX = cx; camY = cy; camZ = cz; camSin = sin(heading); camCos = cos(heading)
        halfW = w * 0.5f; halfH = h * 0.5f
        focal = minOf(w, h) * fov; horizonY = h * pitch
        shakeX = sin(t * 52f) * shake * 6f; shakeY = cos(t * 47f) * shake * 4.5f
    }

    fun toCamX(wx: Float, wz: Float): Float = (wx - camX) * camCos - (wz - camZ) * camSin
    fun toCamZ(wx: Float, wz: Float): Float = (wx - camX) * camSin + (wz - camZ) * camCos
    fun toCamY(wy: Float): Float = wy - camY

    fun project(wx: Float, wy: Float, wz: Float): Boolean {
        val rz = toCamZ(wx, wz)
        if (rz < nearPlane) return false
        val s = focal / rz
        outX = halfW + toCamX(wx, wz) * s + shakeX
        outY = horizonY - toCamY(wy) * s + shakeY
        outScale = s; outCamZ = rz
        return true
    }

    fun projectCam(rx: Float, ry: Float, rz: Float) {
        val z = if (rz < nearPlane) nearPlane else rz
        val s = focal / z
        outX = halfW + rx * s + shakeX
        outY = horizonY - ry * s + shakeY
        outScale = s; outCamZ = z
    }
}
