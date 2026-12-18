package dev.karooext.fuelcoach

/**
 * Fueling model tunables. The rider-facing ones (gut limit, alert size, counting
 * alerts as eaten) come from [RiderSettings] via [with]; the rest are the model.
 */
data class FuelConfig(
    /** Most carbs per hour your gut absorbs reliably; targets never exceed it. */
    val gutLimitGph: Double = RiderSettings.DEFAULT_GUT_LIMIT_GPH.toDouble(),
    /** Share of the estimated carb burn to aim to replace. */
    val replaceShare: Double = 0.7,
    /** Alert when you are this many grams behind target. */
    val alertAtG: Double = 30.0,
    /** Largest single amount an alert will ask for. */
    val maxDoseG: Double = 45.0,
    /**
     * Hold a due alert while the last [FuelLedger.HOLD_WINDOW_S] seconds averaged
     * above this share of FTP: nobody eats mid-sprint or on the steep bit of a climb.
     */
    val holdAboveFtpShare: Double = 1.0,
    /** Longest an alert is held for a hard effort before it shows anyway. */
    val maxAlertHoldMs: Long = 3 * 60_000L,
    /**
     * Ride time before fueling is counted. Glycogen is full early in a ride and rides
     * under about an hour need no food, so nothing is owed before this and the first
     * alert comes some time after it (sooner the harder you ride).
     */
    val fuelFromMs: Long = 45 * 60_000L,
    /** Repeat an unanswered alert this often while still behind. */
    val realertMs: Long = 10 * 60_000L,
    /**
     * The deficit stops growing past this. Ignored alerts shouldn't snowball into
     * "eat 150 g", which the gut can't absorb anyway.
     */
    val maxDeficitG: Double = 60.0,
    /** Eating ahead of target can bank at most this much, so alerts aren't silenced for hours. */
    val maxSurplusG: Double = 60.0,
    /** Averaging window for the burn rate, which sets the target intake rate. */
    val burnWindowS: Double = 600.0,
    /**
     * Gross mechanical efficiency: the share of metabolic energy that reaches the
     * pedals. Typically 0.20-0.25 for trained cyclists.
     */
    val grossEfficiency: Double = 0.22,
    /** Heart-rate reserve fraction at FTP, used to turn HR into equivalent watts. */
    val hrrAtFtp: Double = 0.87,
    /**
     * Count each alert's dose as eaten as soon as the alert shows. Karoo doesn't tell
     * extensions whether an alert was dismissed or timed out, so showing it is the
     * closest signal. Turn off when logging with controller buttons instead.
     */
    val logDoseOnAlert: Boolean = true,
    /**
     * Show eat alerts at all. Off: no pop-ups and nothing counted automatically; the
     * fields still count down and show when you're due.
     */
    val alertsEnabled: Boolean = true,
    /** Gram amounts for the bonus-action logging buttons. */
    val smallServingG: Double = 20.0,
    val largeServingG: Double = 40.0,
)
