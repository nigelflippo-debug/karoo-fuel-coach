package dev.karooext.fuelcoach

import android.content.Context

/** A Log Food button: a label and the grams of carbohydrate it counts. */
data class FoodPreset(val key: String, val label: String, val grams: Int)

/**
 * The Log Food screen's preset buttons. Labels are fixed; grams can be changed
 * (long-press a button) and are kept in SharedPreferences.
 */
class FoodPresets(context: Context) {
    private val prefs = context.getSharedPreferences("food_presets", Context.MODE_PRIVATE)

    fun all(): List<FoodPreset> = DEFAULTS.map { d -> d.copy(grams = prefs.getInt(d.key, d.grams)) }

    fun setGrams(key: String, grams: Int) {
        prefs.edit().putInt(key, clampGrams(grams)).apply()
    }

    fun reset(key: String) {
        prefs.edit().remove(key).apply()
    }

    companion object {
        const val STEP_G = 5
        const val MIN_G = 5
        const val MAX_G = 200

        /** Typical carbs per serving; check your own products' labels. */
        val DEFAULTS = listOf(
            FoodPreset("gel", "Gel", 25),
            FoodPreset("bar", "Bar", 40),
            FoodPreset("drink", "Drink mix", 40),
            FoodPreset("banana", "Banana", 25),
            FoodPreset("pastry", "Pastry", 50),
            FoodPreset("cola", "Cola can", 35),
        )

        fun clampGrams(grams: Int): Int = grams.coerceIn(MIN_G, MAX_G)
    }
}
