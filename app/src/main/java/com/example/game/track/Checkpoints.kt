package com.example.game.track

import com.example.game.GameConfig

/**
 * 12 ordered invisible checkpoint gates preventing reverse start/finish crossings
 * and checkpoint-skip exploits.
 */
class CheckpointSystem(private val gateCount: Int = GameConfig.CHECKPOINT_COUNT) {

    fun update(
        prevT: Float,
        newT: Float,
        passedMask: Int,
        lastGate: Int,
        onUpdate: (newMask: Int, newLast: Int) -> Unit
    ): Boolean {
        val prevGate = (prevT * gateCount).toInt().coerceIn(0, gateCount - 1)
        val newGate = (newT * gateCount).toInt().coerceIn(0, gateCount - 1)
        var mask = passedMask
        var last = lastGate

        // Explicitly block reversing back across the start/finish line
        if (prevGate == 0 && newGate == gateCount - 1) {
            return false
        }

        // Only award lap completion if crossing from final gate to gate 0 with >= gateCount - 2 sequential gates hit
        if (prevGate == gateCount - 1 && newGate == 0) {
            val enoughPassed = Integer.bitCount(mask) >= gateCount - 2
            val cameFromLateGate = last >= gateCount - 3
            if (enoughPassed && cameFromLateGate) {
                onUpdate(1, 0)
                return true
            }
            return false
        }

        // Ignore sudden large jumps (prevents teleport/skipping checkpoints)
        val expectedNext = (last + 1) % gateCount
        val validForwardStep = newGate == expectedNext || (newGate > last && newGate - last <= 2) || (last == gateCount - 1 && newGate <= 1)
        if (validForwardStep) {
            if (last == gateCount - 1 && newGate <= 1) {
                for (g in 0..newGate) mask = mask or (1 shl g)
            } else {
                for (g in (last + 1)..newGate) mask = mask or (1 shl g)
            }
            last = newGate
            onUpdate(mask, last)
        }
        return false
    }
}
