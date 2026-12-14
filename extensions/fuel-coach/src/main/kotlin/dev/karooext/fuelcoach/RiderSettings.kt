package dev.karooext.fuelcoach

/**
 * The few choices a rider makes in Settings. Everything else in [FuelConfig] is part
 * of the model. Defaults suit most riders and are the safe end: a gut limit of
 * 60 g/h is what most guts absorb without training or glucose-fructose products.
 */
data class RiderSettings(
    /** Most carbs per hour the rider's gut absorbs; the dynamic target never exceeds it. */
    val gutLimitGph: Int = DEFAULT_GUT_LIMIT_GPH,
    /** How much each eat alert asks for (and how far behind before it fires). */
    val alertSizeG: Int = DEFAULT_ALERT_SIZE_G,
    /** Show eat alerts. Off: no pop-ups; the fields still count down to when you're due. */
    val showAlerts: Boolean = true,
    /** Count an alert's dose as eaten when it shows. Off for riders who log what they eat. */
    val countAlertsAsEaten: Boolean = true,
) {
    /** Any value that isn't one of the offered choices falls back to its default. */
    fun sanitized() = copy(
        gutLimitGph = gutLimitGph.takeIf { it in GUT_LIMIT_CHOICES } ?: DEFAULT_GUT_LIMIT_GPH,
        alertSizeG = alertSizeG.takeIf { it in ALERT_SIZE_CHOICES } ?: DEFAULT_ALERT_SIZE_G,
    )

    companion object {
        const val DEFAULT_GUT_LIMIT_GPH = 60
        const val DEFAULT_ALERT_SIZE_G = 30
        val GUT_LIMIT_CHOICES = listOf(60, 90, 120)
        val ALERT_SIZE_CHOICES = listOf(20, 30, 40)
    }
}

/** This config with the rider's choices applied. */
fun FuelConfig.with(s: RiderSettings): FuelConfig {
    val safe = s.sanitized()
    return copy(
        gutLimitGph = safe.gutLimitGph.toDouble(),
        alertAtG = safe.alertSizeG.toDouble(),
        // Room for one catch-up dose above the alert size, as with the 30 g default.
        maxDoseG = safe.alertSizeG + 15.0,
        alertsEnabled = safe.showAlerts,
        // Only a shown alert can be counted as eaten.
        logDoseOnAlert = safe.showAlerts && safe.countAlertsAsEaten,
    )
}
