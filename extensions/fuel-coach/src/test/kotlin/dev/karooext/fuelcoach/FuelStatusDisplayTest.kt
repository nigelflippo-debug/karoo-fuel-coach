package dev.karooext.fuelcoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FuelStatusDisplayTest {
    @Test
    fun formatsCountdown() {
        assertEquals("--" to "", FuelStatusDisplay.formatCountdown(null))
        assertEquals("NOW" to "", FuelStatusDisplay.formatCountdown(0.0))
        assertEquals("1" to " min", FuelStatusDisplay.formatCountdown(0.2))
        assertEquals("12" to " min", FuelStatusDisplay.formatCountdown(12.4))
        assertEquals("59" to " min", FuelStatusDisplay.formatCountdown(59.4))
        assertEquals("1h00" to "", FuelStatusDisplay.formatCountdown(59.6))
        assertEquals("1h05" to "", FuelStatusDisplay.formatCountdown(65.0))
        assertEquals(">10h" to "", FuelStatusDisplay.formatCountdown(700.0))
    }

    @Test
    fun tankLevels() {
        assertEquals(TankLevel.OK, FuelStatusDisplay.tankLevel(0.5))
        assertEquals(TankLevel.LOW, FuelStatusDisplay.tankLevel(0.49))
        assertEquals(TankLevel.LOW, FuelStatusDisplay.tankLevel(0.25))
        assertEquals(TankLevel.LOW, FuelStatusDisplay.tankLevel(0.249)) // shows as 25%
        assertEquals(TankLevel.CRITICAL, FuelStatusDisplay.tankLevel(0.24))
        assertEquals(TankLevel.UNKNOWN, FuelStatusDisplay.tankLevel(null))
    }

    @Test
    fun buildsFromSnapshot() {
        val snap = FuelSnapshot(
            state = FuelState(elapsedMs = 1, burnRateGph = 119.6),
            targetRateGph = 84.7,
            minutesToNextEat = 0.0,
            tankG = 137.4,
            tankCapacityG = 550.0,
        )
        val d = FuelStatusDisplay.from(snap)
        assertTrue(d.eatNow)
        assertEquals("NOW", d.countdown)
        assertEquals(25, d.tankPercent)
        assertEquals(137, d.tankG)
        assertEquals(TankLevel.LOW, d.tankLevel)
        assertEquals(85, d.targetGph)
        assertEquals(120, d.burnGph)
    }

    @Test
    fun emptyBeforeFirstSample() {
        val d = FuelStatusDisplay.from(null)
        assertEquals("--", d.countdown)
        assertFalse(d.eatNow)
        assertNull(d.tankPercent)
        assertEquals(TankLevel.UNKNOWN, d.tankLevel)
        assertNull(d.targetGph)
        assertNull(d.burnGph)
    }
}
