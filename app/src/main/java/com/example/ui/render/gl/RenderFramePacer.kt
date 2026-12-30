package com.example.ui.render.gl

/**
 * Converts display-vsync callbacks into a stable 30/60 Hz render schedule without sleeping
 * the UI or GL thread. The accumulator drops excess backlog so a hitch cannot cause a burst.
 */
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
        accumulatedNs = (accumulatedNs + elapsedNs).coerceAtMost(frameBudgetNs * 2L)
        if (accumulatedNs < frameBudgetNs - 1_500_000L) return false

        accumulatedNs = (accumulatedNs - frameBudgetNs).coerceIn(0L, frameBudgetNs)
        return true
    }

    fun reset() {
        lastVsyncNs = 0L
        accumulatedNs = 0L
    }
}
