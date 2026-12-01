package com.spongycode.jamwave.playback

import android.os.SystemClock

data class ClockSample(
    val rttMs: Long,
    val offsetMs: Long,
)

/**
 * Estimates clock offset between device monotonic clock and server monotonic clock
 * using SNTP math while discarding high-RTT jitter outliers.
 */
class ClockSyncTracker(
    private val monotonicNowMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val maxSamples: Int = 32,
    private val lowestSamplesToAverage: Int = 3,
    private val offsetHysteresisMs: Long = 10L,
) {
    private val samples = ArrayDeque<ClockSample>()

    @Volatile
    var clockOffsetMs: Long = 0L
        private set

    @Volatile
    var bestRttMs: Long = 0L
        private set

    @Volatile
    var isSynced: Boolean = false
        private set

    @Synchronized
    fun recordPong(t1: Long, t2: Long, t3: Long, t4: Long = monotonicNowMs()): ClockSample {
        val rtt = ((t4 - t1) - (t3 - t2)).coerceAtLeast(0L)
        val offset = ((t2 - t1) + (t3 - t4)) / 2L
        val sample = ClockSample(rttMs = rtt, offsetMs = offset)

        if (samples.size >= maxSamples) {
            // Retain the lowest-RTT baseline samples across 15s keepalive pings by dropping
            // the highest-RTT outlier first instead of blindly evicting early clean samples.
            val worstIndex = samples.indices.maxByOrNull { samples.elementAt(it).rttMs } ?: 0
            samples.removeAt(worstIndex)
        }
        samples.addLast(sample)

        // Filtering to lowest-RTT samples eliminates asymmetric network congestion spikes.
        val lowest = samples.sortedBy { it.rttMs }.take(lowestSamplesToAverage)
        val candidateOffset = lowest.map { it.offsetMs }.sum() / lowest.size
        if (!isSynced ||
            samples.size <= lowestSamplesToAverage ||
            kotlin.math.abs(candidateOffset - clockOffsetMs) >= offsetHysteresisMs
        ) {
            clockOffsetMs = candidateOffset
        }
        bestRttMs = lowest.first().rttMs
        isSynced = true
        return sample
    }

    @Synchronized
    fun reset() {
        samples.clear()
        clockOffsetMs = 0L
        bestRttMs = 0L
        isSynced = false
    }

    fun estimatedServerTimeMs(): Long = monotonicNowMs() + clockOffsetMs
}
