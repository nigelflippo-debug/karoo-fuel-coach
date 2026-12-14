package dev.karooext.fuelcoach

import kotlin.math.roundToInt

/** Text helpers for the Log Food screen. Plain Kotlin, so they are unit-testable. */
object LogFoodFormat {
    /** Ride time as h:mm, e.g. "0:05", "2:41"; null before the ride clock started. */
    fun rideTime(ms: Long?): String? {
        if (ms == null || ms < 0) return null
        val totalMin = ms / 60_000
        return "${totalMin / 60}:${(totalMin % 60).toString().padStart(2, '0')}"
    }

    fun grams(g: Double): Int = g.roundToInt()

    /** Entries newest first, as the screen lists them. */
    fun newestFirst(intakes: List<Intake>): List<Intake> = intakes.asReversed()

    /** The custom amount after a −/+ step, kept within the presets' range. */
    fun stepCustom(current: Int, delta: Int): Int = FoodPresets.clampGrams(current + delta)
}
