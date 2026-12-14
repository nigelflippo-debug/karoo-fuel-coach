package dev.karooext.fuelcoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LogFoodFormatTest {
    @Test
    fun rideTime() {
        assertNull(LogFoodFormat.rideTime(null))
        assertEquals("0:00", LogFoodFormat.rideTime(59_000))
        assertEquals("0:05", LogFoodFormat.rideTime(5 * 60_000L))
        assertEquals("2:41", LogFoodFormat.rideTime((2 * 60 + 41) * 60_000L))
    }

    @Test
    fun customAmountStaysInRange() {
        assertEquals(35, LogFoodFormat.stepCustom(30, 5))
        assertEquals(FoodPresets.MIN_G, LogFoodFormat.stepCustom(5, -5))
        assertEquals(FoodPresets.MAX_G, LogFoodFormat.stepCustom(200, 5))
    }

    @Test
    fun listsNewestFirst() {
        val a = Intake(1, 20.0, "a", 0)
        val b = Intake(2, 30.0, "b", 1)
        assertEquals(listOf(b, a), LogFoodFormat.newestFirst(listOf(a, b)))
    }

    @Test
    fun presetDefaultsAreSane() {
        val keys = FoodPresets.DEFAULTS.map { it.key }
        assertEquals("unique keys", keys.size, keys.toSet().size)
        assertEquals("six buttons on the screen", 6, FoodPresets.DEFAULTS.size)
        FoodPresets.DEFAULTS.forEach { assertEquals(it.grams, FoodPresets.clampGrams(it.grams)) }
    }
}
