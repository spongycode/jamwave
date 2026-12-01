package com.spongycode.jamwave.playback

sealed interface DriftAction {
    data object KeepNormal : DriftAction
    data class NudgeSpeed(val speed: Float) : DriftAction
    data class HardSeek(val targetPositionMs: Long) : DriftAction
}

/**
 * Pure timeline projection and 3-tier drift correction rules.
 */
object SyncMath {

    const val DEADBAND_ENTER_MS = 120L
    const val DEADBAND_EXIT_MS = 45L
    const val HARD_SEEK_THRESHOLD_MS = 1_500L
    const val CATCH_UP_SPEED = 1.015f
    const val SLOW_DOWN_SPEED = 0.985f

    fun computeTargetPositionMs(
        status: String,
        anchorPositionMs: Long,
        anchorServerTimeMs: Long,
        playbackSpeed: Float,
        durationMs: Long,
        estimatedServerTimeMs: Long,
    ): Long {
        val raw = if (status != "PLAYING") {
            anchorPositionMs
        } else {
            val elapsedMs = (estimatedServerTimeMs - anchorServerTimeMs).coerceAtLeast(0L)
            anchorPositionMs + (elapsedMs * playbackSpeed).toLong()
        }
        return if (durationMs > 0L) raw.coerceIn(0L, durationMs) else raw.coerceAtLeast(0L)
    }

    fun evaluateDrift(
        actualPositionMs: Long,
        targetPositionMs: Long,
        currentlyNudging: Boolean,
        localOutputOffsetMs: Long = 0L,
    ): Pair<Long, DriftAction> {
        val adjustedTarget = (targetPositionMs - localOutputOffsetMs).coerceAtLeast(0L)
        val driftMs = actualPositionMs - adjustedTarget
        val absDrift = kotlin.math.abs(driftMs)

        val action = when {
            absDrift > HARD_SEEK_THRESHOLD_MS -> DriftAction.HardSeek(adjustedTarget)
            absDrift > DEADBAND_ENTER_MS || (currentlyNudging && absDrift > DEADBAND_EXIT_MS) -> {
                val speed = if (driftMs < 0L) CATCH_UP_SPEED else SLOW_DOWN_SPEED
                DriftAction.NudgeSpeed(speed)
            }
            else -> DriftAction.KeepNormal
        }
        return driftMs to action
    }
}
