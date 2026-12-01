package com.spongycode.jamwave.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class SyncMathTest {

    @Test
    fun `deadband, speed nudge hysteresis, and hard seek work across zones`() {
        // Within 120ms deadband -> KeepNormal
        val (_, d1) = SyncMath.evaluateDrift(10_080L, 10_000L, currentlyNudging = false)
        assertEquals(DriftAction.KeepNormal, d1)

        // Behind by 160ms -> NudgeSpeed 1.015x
        val (_, d2) = SyncMath.evaluateDrift(9_840L, 10_000L, currentlyNudging = false)
        assertEquals(DriftAction.NudgeSpeed(SyncMath.CATCH_UP_SPEED), d2)

        // Behind by 700ms (e.g. Bluetooth A2DP pipeline latency < 1500ms) -> NudgeSpeed, not HardSeek
        val (_, dBt) = SyncMath.evaluateDrift(9_300L, 10_000L, currentlyNudging = false)
        assertEquals(DriftAction.NudgeSpeed(SyncMath.CATCH_UP_SPEED), dBt)

        // Hysteresis: already nudging and still 60ms off (> 45ms exit) -> keeps nudging
        val (_, d3) = SyncMath.evaluateDrift(9_940L, 10_000L, currentlyNudging = true)
        assertEquals(DriftAction.NudgeSpeed(SyncMath.CATCH_UP_SPEED), d3)

        // Settled within 45ms -> exits nudging back to KeepNormal
        val (_, d4) = SyncMath.evaluateDrift(9_970L, 10_000L, currentlyNudging = true)
        assertEquals(DriftAction.KeepNormal, d4)

        // Large drift > 1500ms -> HardSeek
        val (_, d5) = SyncMath.evaluateDrift(10_000L, 12_000L, currentlyNudging = false)
        assertEquals(DriftAction.HardSeek(12_000L), d5)
    }

    @Test
    fun `target position projects forward only when playing`() {
        val pausedPos = SyncMath.computeTargetPositionMs(
            status = "PAUSED",
            anchorPositionMs = 30_000L,
            anchorServerTimeMs = 1_000L,
            playbackSpeed = 1.0f,
            durationMs = 120_000L,
            estimatedServerTimeMs = 10_000L,
        )
        assertEquals(30_000L, pausedPos)

        val playingPos = SyncMath.computeTargetPositionMs(
            status = "PLAYING",
            anchorPositionMs = 30_000L,
            anchorServerTimeMs = 1_000L,
            playbackSpeed = 1.0f,
            durationMs = 120_000L,
            estimatedServerTimeMs = 6_000L,
        )
        assertEquals(35_000L, playingPos)
    }
}
