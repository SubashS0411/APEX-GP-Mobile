package com.example.game.effects

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

class Haptics(context: Context) {
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    fun impact(intensity: Float = 0.7f) {
        pulse(42L, (intensity.coerceIn(0.2f, 1f) * 200).toInt().coerceIn(40, 255))
    }

    fun shift() = pulse(12L, 70)

    private fun pulse(ms: Long, amp: Int) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) v.vibrate(VibrationEffect.createOneShot(ms, amp))
            else @Suppress("DEPRECATION") v.vibrate(ms)
        } catch (_: Throwable) {}
    }
}
