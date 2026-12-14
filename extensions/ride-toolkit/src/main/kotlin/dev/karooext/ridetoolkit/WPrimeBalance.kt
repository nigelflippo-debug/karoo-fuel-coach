package dev.karooext.ridetoolkit

import kotlin.math.min

/**
 * W' balance: how much of your anaerobic work capacity (W', in joules) is left.
 *
 * Uses the differential model (Skiba, Fulford, Clarke & Skiba 2015), which can be
 * updated one sample at a time:
 *  - above CP, W' depletes by the work done above CP: (P - CP) * dt
 *  - at or below CP, it recovers in proportion to how far below CP you are and
 *    how much has been spent: (CP - P) * (W' - bal) / W' * dt
 *
 * The balance can drop below zero if CP or W' are set too low; that is shown
 * rather than hidden, because it is a useful sign the settings need raising.
 */
class WPrimeBalance(
    private val criticalPowerW: Double,
    private val wPrimeJ: Double,
) {
    init {
        require(criticalPowerW > 0) { "critical power must be positive" }
        require(wPrimeJ > 0) { "W' must be positive" }
    }

    var balanceJ: Double = wPrimeJ
        private set

    val percent: Double
        get() = balanceJ / wPrimeJ * 100.0

    fun update(powerW: Double, dtSeconds: Double) {
        if (dtSeconds <= 0) return
        val dt = min(dtSeconds, MAX_STEP_SECONDS)
        balanceJ = if (powerW > criticalPowerW) {
            balanceJ - (powerW - criticalPowerW) * dt
        } else {
            min(wPrimeJ, balanceJ + (criticalPowerW - powerW) * (wPrimeJ - balanceJ) / wPrimeJ * dt)
        }
    }

    fun reset() {
        balanceJ = wPrimeJ
    }

    companion object {
        /** Caps a single step so a sensor dropout or stall can't produce a big jump. */
        const val MAX_STEP_SECONDS = 5.0
    }
}
