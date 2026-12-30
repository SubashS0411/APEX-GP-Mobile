package com.example.game.input

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Surface
import kotlin.math.abs

class TiltSteering(context: Context) : SensorEventListener {
    private val sensorManager = context.getSystemService(SensorManager::class.java)
    private val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val displayManager = context.getSystemService(DisplayManager::class.java)

    @Volatile var steerValue: Float = 0f
        private set
    private var smoothed = 0f
    private var listening = false
    val isSupported: Boolean get() = accelerometer != null

    fun start() {
        if (listening || accelerometer == null) return
        listening = true; smoothed = 0f; steerValue = 0f
        sensorManager?.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        if (!listening) return
        listening = false
        sensorManager?.unregisterListener(this)
        steerValue = 0f; smoothed = 0f
    }

    override fun onSensorChanged(event: SensorEvent) {
        val rotation = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
        val tilt = when (rotation) {
            Surface.ROTATION_90 -> event.values[1]
            Surface.ROTATION_180 -> event.values[0]
            Surface.ROTATION_270 -> -event.values[1]
            else -> -event.values[0]
        }
        val norm = (tilt / 4.2f).coerceIn(-1f, 1f)
        val dz = if (abs(norm) < 0.08f) 0f else {
            val s = if (norm >= 0f) 1f else -1f
            s * ((abs(norm) - 0.08f) / 0.92f)
        }
        smoothed += (dz - smoothed) * 0.25f
        steerValue = smoothed.coerceIn(-1f, 1f)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
