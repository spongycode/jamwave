package com.spongycode.jamwave.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockSyncTrackerTest {

    @Test
    fun `discards high RTT jitter spike in favor of low RTT samples`() {
        var fakeClock = 1000L
        val tracker = ClockSyncTracker(monotonicNowMs = { fakeClock })

        // True server offset is +5000ms.
        // Sample 1: clean 20ms RTT
        tracker.recordPong(t1 = 1000L, t2 = 6010L, t3 = 6010L, t4 = 1020L)
        // Sample 2: clean 24ms RTT
        tracker.recordPong(t1 = 1100L, t2 = 6112L, t3 = 6112L, t4 = 1124L)
        // Sample 3: clean 22ms RTT
        tracker.recordPong(t1 = 1200L, t2 = 6211L, t3 = 6211L, t4 = 1222L)
        // Sample 4: asymmetric congestion spike (20ms up, 300ms down -> skews midpoint by 140ms)
        tracker.recordPong(t1 = 1300L, t2 = 6320L, t3 = 6320L, t4 = 1620L)

        assertTrue(tracker.isSynced)
        assertEquals(20L, tracker.bestRttMs)
        assertEquals(5000L, tracker.clockOffsetMs)
        assertEquals(6000L, tracker.estimatedServerTimeMs())

        // Subsequent noisy high-RTT keepalives must not evict or skew the clean baseline.
        repeat(40) { idx ->
            tracker.recordPong(
                t1 = 2000L + idx * 100L,
                t2 = 7150L + idx * 100L,
                t3 = 7150L + idx * 100L,
                t4 = 2400L + idx * 100L,
            )
        }
        assertEquals(20L, tracker.bestRttMs)
        assertEquals(5000L, tracker.clockOffsetMs)
    }
}
