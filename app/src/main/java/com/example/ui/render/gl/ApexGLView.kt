package com.example.ui.render.gl

import android.app.ActivityManager
import android.content.Context
import android.opengl.GLSurfaceView
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.isActive
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.roundToInt

/** Checks cleanly whether the device/emulator supports OpenGL ES 3.0. */
fun supportsGlEs3(context: Context): Boolean {
    return try {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
        am.deviceConfigurationInfo.reqGlEsVersion >= 0x30000
    } catch (_: Throwable) {
        false
    }
}

/**
 * Lifecycle-safe Jetpack Compose wrapper for OpenGL ES 3.0 GLSurfaceView with 24-bit depth buffer
 * and safe non-MSAA fallback if EGL config rejects multisampling on older/virtual GPUs.
 */
@Composable
fun ApexGLView(
    renderer: ApexGLRenderer,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val framePacer = remember(renderer) { RenderFramePacer() }
    val glView = remember(renderer) {
        GLSurfaceView(context).apply {
            setEGLContextClientVersion(3)
            setEGLConfigChooser(8, 8, 8, 8, 24, 0)
            preserveEGLContextOnPause = true
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
        }
    }

    // Render at the same 60/30 Hz budget as gameplay, independent of 90/120 Hz display refresh.
    // Use a fixed-size backing surface for the existing dynamic scale governor.
    LaunchedEffect(glView, renderer, framePacer, lifecycleOwner) {
        var appliedWidth = 0
        var appliedHeight = 0
        while (isActive) {
            withFrameNanos { frameNs ->
                val engine = renderer.engine
                val fpsCap = engine?.perfMonitor?.effectiveFpsCap ?: 60
                if (!framePacer.shouldRender(frameNs, fpsCap)) return@withFrameNanos
                if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    return@withFrameNanos
                }

                if (engine != null && (!engine.paused || renderer.photoMode)) {
                    val viewWidth = glView.width
                    val viewHeight = glView.height
                    if (viewWidth > 0 && viewHeight > 0) {
                        val scale = engine.perfMonitor.dynamicScale.coerceIn(0.60f, 1f)
                        val width = (viewWidth * scale).roundToInt().coerceAtLeast(1)
                        val height = (viewHeight * scale).roundToInt().coerceAtLeast(1)
                        if (width != appliedWidth || height != appliedHeight) {
                            appliedWidth = width
                            appliedHeight = height
                            glView.holder.setFixedSize(width, height)
                            renderer.setSurfaceScale(scale)
                        }
                    }
                    glView.requestRender()
                }
            }
        }
    }

    DisposableEffect(lifecycleOwner, glView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    renderer.resetFrameClock()
                    glView.onResume()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    glView.onPause()
                    renderer.resetFrameClock()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            framePacer.reset()
            glView.queueEvent { renderer.release() }
        }
    }

    AndroidView(
        factory = { glView },
        modifier = modifier
    )
}

/** Converts display-vsync callbacks to a stable 30/60 Hz render schedule without sleeping. */
class RenderFramePacer {
    private var lastVsyncNs = 0L
    private var accumulatedNs = 0L

    fun shouldRender(vsyncNs: Long, fpsCap: Int): Boolean {
        val cap = if (fpsCap <= 30) 30 else 60
        val frameBudgetNs = 1_000_000_000L / cap
        if (lastVsyncNs == 0L) {
            lastVsyncNs = vsyncNs
            return true
        }

        val elapsedNs = (vsyncNs - lastVsyncNs).coerceIn(0L, 250_000_000L)
        lastVsyncNs = vsyncNs
        accumulatedNs = (accumulatedNs + elapsedNs).coerceAtMost(frameBudgetNs)
        if (accumulatedNs < frameBudgetNs - 1_500_000L) return false

        accumulatedNs = (accumulatedNs - frameBudgetNs).coerceIn(0L, frameBudgetNs)
        return true
    }

    fun reset() {
        lastVsyncNs = 0L
        accumulatedNs = 0L
    }
}
