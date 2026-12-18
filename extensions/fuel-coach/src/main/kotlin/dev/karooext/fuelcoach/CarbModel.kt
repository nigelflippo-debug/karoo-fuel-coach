package dev.karooext.fuelcoach

/**
 * Estimates carbohydrate burn from power, or from heart rate when there is no power.
 *
 * Energy: metabolic kcal/h = watts * 3600 / gross efficiency / 4184 J/kcal.
 *
 * Carb share of that energy rises with intensity. The curve below is keyed to
 * fraction of FTP and loosely follows lab substrate-oxidation data (Romijn 1993,
 * van Loon 2001): fat dominates at easy intensities, and carbs supply nearly all
 * energy above threshold. Individual variation is large (diet, training, metabolic
 * profile). Treat the output as a fueling guide, not a measurement.
 */
object CarbModel {
    const val KCAL_PER_G_CARB = 4.0

    /** (fraction of FTP, share of energy from carbohydrate), sorted by intensity. */
    val CARB_SHARE_CURVE = listOf(
        0.00 to 0.25,
        0.40 to 0.30,
        0.55 to 0.45,
        0.75 to 0.65,
        0.90 to 0.80,
        1.00 to 0.90,
        1.10 to 1.00,
    )

    fun carbShare(fractionOfFtp: Double): Double {
        val pts = CARB_SHARE_CURVE
        if (fractionOfFtp <= pts.first().first) return pts.first().second
        if (fractionOfFtp >= pts.last().first) return pts.last().second
        val i = pts.indexOfFirst { it.first > fractionOfFtp }
        val (x0, y0) = pts[i - 1]
        val (x1, y1) = pts[i]
        return y0 + (y1 - y0) * (fractionOfFtp - x0) / (x1 - x0)
    }

    fun carbGramsPerHour(powerW: Double, ftpW: Double, grossEfficiency: Double): Double {
        if (powerW <= 0 || ftpW <= 0 || grossEfficiency <= 0) return 0.0
        val kcalPerHour = powerW * 3600.0 / grossEfficiency / 4184.0
        return kcalPerHour * carbShare(powerW / ftpW) / KCAL_PER_G_CARB
    }

    /**
     * Watts that would produce this heart rate, treating heart-rate reserve as
     * proportional to intensity and placing FTP at [hrrAtFtp] of reserve. HR lags
     * effort by 30-90 s, so short intervals are smoothed out. Returns null if the
     * HR profile is unusable.
     */
    fun powerEquivalentOfHr(hrBpm: Double, restingHr: Int, maxHr: Int, ftpW: Double, hrrAtFtp: Double): Double? {
        if (hrBpm <= 0 || maxHr <= restingHr || ftpW <= 0 || hrrAtFtp <= 0) return null
        val hrr = ((hrBpm - restingHr) / (maxHr - restingHr)).coerceIn(0.0, 1.2)
        return hrr / hrrAtFtp * ftpW
    }

    /**
     * Estimated carbohydrate a rider can actually use on the bike at the start of a ride:
     * glycogen in the working leg muscles plus the liver. Glycogen in the arms, back and
     * core can't be moved to the legs, so this is about two-thirds of whole-body stores,
     * and 0 means bonking rather than truly empty. Stores scale with body mass, and
     * trained riders store more per kg, so FTP per kg sets the grams per kg: 4 g/kg at
     * 2 W/kg, rising linearly to 6 g/kg at 5 W/kg. A 75 kg rider at 250 W (3.3 W/kg)
     * gets about 367 g. Assumes you start the ride fed and rested. Returns null if
     * weight or FTP is missing.
     */
    fun glycogenStoresG(weightKg: Double, ftpW: Double): Double? {
        if (weightKg <= 0 || ftpW <= 0) return null
        val wPerKg = ftpW / weightKg
        val t = ((wPerKg - STORES_LOW_W_PER_KG) / (STORES_HIGH_W_PER_KG - STORES_LOW_W_PER_KG)).coerceIn(0.0, 1.0)
        return weightKg * (STORES_LOW_G_PER_KG + t * (STORES_HIGH_G_PER_KG - STORES_LOW_G_PER_KG))
    }

    private const val STORES_LOW_W_PER_KG = 2.0
    private const val STORES_HIGH_W_PER_KG = 5.0
    private const val STORES_LOW_G_PER_KG = 4.0
    private const val STORES_HIGH_G_PER_KG = 6.0
}
