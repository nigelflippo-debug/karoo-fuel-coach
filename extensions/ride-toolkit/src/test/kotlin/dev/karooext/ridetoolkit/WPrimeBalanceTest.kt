package dev.karooext.ridetoolkit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WPrimeBalanceTest {
    private val cp = 250.0
    private val wPrime = 20_000.0

    @Test
    fun startsFull() {
        assertEquals(100.0, WPrimeBalance(cp, wPrime).percent, 1e-9)
    }

    @Test
    fun depletesByWorkAboveCp() {
        val m = WPrimeBalance(cp, wPrime)
        repeat(60) { m.update(powerW = 350.0, dtSeconds = 1.0) } // 100 W over CP for 60 s = 6 kJ
        assertEquals(14_000.0, m.balanceJ, 1e-6)
        assertEquals(70.0, m.percent, 1e-6)
    }

    @Test
    fun recoversBelowCpButNeverAboveFull() {
        val m = WPrimeBalance(cp, wPrime)
        repeat(60) { m.update(350.0, 1.0) }
        val depleted = m.balanceJ
        repeat(60) { m.update(150.0, 1.0) }
        assertTrue(m.balanceJ > depleted)
        repeat(10_000) { m.update(0.0, 1.0) }
        assertTrue(m.balanceJ <= wPrime)
        assertEquals(100.0, m.percent, 0.01)
    }

    @Test
    fun recoveryIsFasterFurtherBelowCp() {
        val easy = WPrimeBalance(cp, wPrime).apply { repeat(60) { update(350.0, 1.0) } }
        val hard = WPrimeBalance(cp, wPrime).apply { repeat(60) { update(350.0, 1.0) } }
        repeat(30) { easy.update(100.0, 1.0) }
        repeat(30) { hard.update(230.0, 1.0) }
        assertTrue(easy.balanceJ > hard.balanceJ)
    }

    @Test
    fun atCpBalanceHolds() {
        val m = WPrimeBalance(cp, wPrime)
        repeat(60) { m.update(350.0, 1.0) }
        val before = m.balanceJ
        repeat(60) { m.update(cp, 1.0) }
        assertEquals(before, m.balanceJ, 1e-9)
    }

    @Test
    fun canGoNegativeWhenSettingsTooLow() {
        val m = WPrimeBalance(cp, wPrime)
        repeat(300) { m.update(400.0, 1.0) } // 45 kJ above CP
        assertTrue(m.percent < 0)
    }

    @Test
    fun capsLongStepsAndIgnoresNonPositiveSteps() {
        val m = WPrimeBalance(cp, wPrime)
        m.update(350.0, 60.0) // dropout: capped to MAX_STEP_SECONDS
        assertEquals(wPrime - 100.0 * WPrimeBalance.MAX_STEP_SECONDS, m.balanceJ, 1e-9)
        m.update(350.0, 0.0)
        m.update(350.0, -1.0)
        assertEquals(wPrime - 100.0 * WPrimeBalance.MAX_STEP_SECONDS, m.balanceJ, 1e-9)
    }

    @Test
    fun resetRefills() {
        val m = WPrimeBalance(cp, wPrime)
        repeat(60) { m.update(400.0, 1.0) }
        m.reset()
        assertEquals(100.0, m.percent, 1e-9)
    }
}
