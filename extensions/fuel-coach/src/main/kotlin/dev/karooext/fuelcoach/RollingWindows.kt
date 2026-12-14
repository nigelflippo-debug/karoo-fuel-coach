package dev.karooext.fuelcoach

import kotlin.math.max

/**
 * Time-weighted rolling averages of a per-second reading over several short
 * windows of ride time (pauses don't count). Each sample covers the [dtS] seconds
 * ending at its timestamp, and only the part of it inside a window counts.
 * Not thread-safe: [FuelLedger] guards it.
 */
class RollingWindows(val windowsS: List<Int>) {
    private class Sample(val endMs: Long, val value: Double, val dtS: Double)

    private val samples = ArrayDeque<Sample>()
    private val longestMs = (windowsS.maxOrNull() ?: 0) * 1000L

    fun add(endMs: Long, value: Double, dtS: Double) {
        if (dtS <= 0) return
        samples.addLast(Sample(endMs, value, dtS))
        while (samples.isNotEmpty() && samples.first().endMs <= endMs - longestMs) samples.removeFirst()
    }

    fun clear() = samples.clear()

    /** Average per window at ride time [nowMs]; null for a window with no samples in it. */
    fun averages(nowMs: Long): Map<Int, Double?> = windowsS.associateWith { w ->
        val cutoff = nowMs - w * 1000L
        var weighted = 0.0
        var seconds = 0.0
        for (s in samples) {
            if (s.endMs <= cutoff) continue
            val startMs = s.endMs - (s.dtS * 1000).toLong()
            val overlapS = (s.endMs - max(startMs, cutoff)) / 1000.0
            weighted += s.value * overlapS
            seconds += overlapS
        }
        if (seconds > 0) weighted / seconds else null
    }
}
