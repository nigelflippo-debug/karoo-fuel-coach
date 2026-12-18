package dev.karooext.fuelcoach

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import timber.log.Timber

/** The parts of the Karoo user profile the fueling model needs. */
data class Rider(
    val ftpW: Double,
    val restingHr: Int,
    val maxHr: Int,
    val weightKg: Double,
)

/**
 * One thing counted as eaten: logged from the Log Food screen or a bonus action, or
 * an alert's dose counted automatically ([fromAlert]). [atMs] is ride time when it
 * was logged, or null before the ride clock started.
 */
data class Intake(
    val id: Long,
    val grams: Double,
    val label: String,
    val atMs: Long?,
    val fromAlert: Boolean = false,
)

/** Everything tracked for the current ride. Immutable, so it is safe to publish and persist. */
data class FuelState(
    /** Last ride time seen (ms of recording time), or null before the first sample. */
    val elapsedMs: Long? = null,
    val burnedG: Double = 0.0,
    val eatenG: Double = 0.0,
    /** Grams behind target; negative means ahead. */
    val deficitG: Double = 0.0,
    /** Carb burn rate averaged over [FuelConfig.burnWindowS]. */
    val burnRateGph: Double = 0.0,
    val lastAlertMs: Long? = null,
    /** Everything counted as eaten this ride, oldest first (the last [FuelLedger.MAX_INTAKES]). */
    val intakes: List<Intake> = emptyList(),
    val nextIntakeId: Long = 1,
    /**
     * How far below full the carb tank is: grows with burn, shrinks with intake. It can
     * go down to -[FuelConfig.maxSurplusG]: carbs eaten beyond a full tank are used
     * before glycogen, so a small surplus is banked (the tank still shows at most
     * full). That also makes removing an entry exactly undo it. Kept relative to full
     * so a profile change mid-ride can't jump it.
     */
    val depletionG: Double = 0.0,
)

data class FuelAlert(
    val doseG: Int,
    val burnRateGph: Double,
    val targetRateGph: Double,
    /** True when [doseG] has already been counted as eaten ([FuelConfig.logDoseOnAlert]). */
    val logged: Boolean = false,
    /** How long the alert waited for a hard effort to end; 0 if it wasn't held. */
    val heldMs: Long = 0,
)

/**
 * The fueling model, advanced one sample at a time by [tick].
 *
 * Each second of ride time:
 *  - carb burn comes from power, or from HR-equivalent watts when power is
 *    unavailable, and is added to the total and to the smoothed burn rate;
 *  - target intake rate = min(gut limit, replaceShare * smoothed burn rate);
 *  - the deficit grows at the target rate and shrinks as servings are logged.
 *
 * The smoothed rate starts at zero, so targets ramp up over the first ~10 min.
 * That works as a built-in grace period at the start of a ride.
 *
 * Thread-safe: ticks come from the data collector, and servings from bonus actions.
 */
class FuelLedger(config: FuelConfig = FuelConfig()) {
    /** Changes with the rider's settings, mid-ride too. */
    @Volatile
    var config: FuelConfig = config
        private set

    /** The current rider (from the Karoo profile), or null before it is known. */
    @Volatile
    var rider: Rider? = null
        private set
    private val shortBurn = RollingWindows(SHORT_BURN_WINDOWS_S)

    /** Ride time a due alert was first held for a hard effort; not saved, a restart just re-holds. */
    private var alertHeldSinceMs: Long? = null

    var state = FuelState()
        @Synchronized get
        private set

    @Synchronized
    fun setConfig(newConfig: FuelConfig) {
        config = newConfig
    }

    @Synchronized
    fun setRider(newRider: Rider) {
        rider = newRider
    }

    /** Resume a ride saved before a process restart. */
    @Synchronized
    fun restore(saved: FuelState) {
        state = saved
        shortBurn.clear()
        alertHeldSinceMs = null
    }

    @Synchronized
    fun targetRateGph(): Double = min(config.gutLimitGph, config.replaceShare * state.burnRateGph)

    /**
     * Advance to [elapsedMs] of ride time, with the latest power and HR (null if
     * unavailable). Returns an alert when the rider should eat now.
     */
    @Synchronized
    fun tick(elapsedMs: Long, powerW: Double?, hrBpm: Double?): FuelAlert? {
        val r = rider ?: return null
        val last = state.elapsedMs
        if (last == null) {
            state = state.copy(elapsedMs = elapsedMs)
            return null
        }
        if (elapsedMs < last) {
            // Ride time went backwards: a new ride has started.
            state = FuelState(elapsedMs = elapsedMs)
            shortBurn.clear()
            alertHeldSinceMs = null
            return null
        }
        if (elapsedMs == last) return null

        val dt = min(elapsedMs - last, MAX_STEP_MS) / 1000.0
        val hr = hrBpm?.takeIf { it > 0 }
        val effectiveW = powerW
            ?: hr?.let { CarbModel.powerEquivalentOfHr(it, r.restingHr, r.maxHr, r.ftpW, config.hrrAtFtp) }

        var s = state.copy(elapsedMs = elapsedMs)
        if (effectiveW != null) {
            val burnGph = CarbModel.carbGramsPerHour(effectiveW, r.ftpW, config.grossEfficiency)
            val alpha = 1 - exp(-dt / config.burnWindowS)
            val burnedStepG = burnGph * dt / 3600.0
            shortBurn.add(elapsedMs, burnGph, dt)
            s = s.copy(
                burnedG = s.burnedG + burnedStepG,
                burnRateGph = s.burnRateGph + alpha * (burnGph - s.burnRateGph),
                depletionG = s.depletionG + burnedStepG,
            )
        }
        // With no power or HR, the smoothed rate carries the last known effort.
        val targetGph = min(config.gutLimitGph, config.replaceShare * s.burnRateGph)
        // Nothing is owed before fueling starts: early in a ride glycogen is full.
        val owedS = min(dt, max(0L, elapsedMs - max(last, config.fuelFromMs)) / 1000.0)
        s = s.copy(deficitG = min(config.maxDeficitG, s.deficitG + targetGph * owedS / 3600.0))

        var alert: FuelAlert? = null
        val lastAlert = s.lastAlertMs
        val due = config.alertsEnabled && s.deficitG >= config.alertAtG &&
            (lastAlert == null || elapsedMs - lastAlert >= config.realertMs)
        if (!due) alertHeldSinceMs = null
        if (due && !holdForHardEffort(elapsedMs, r)) {
            val heldMs = alertHeldSinceMs?.let { elapsedMs - it } ?: 0L
            alertHeldSinceMs = null
            val dose = doseFor(s.deficitG)
            s = s.copy(lastAlertMs = elapsedMs)
            if (config.logDoseOnAlert) s = s.withIntake(dose.toDouble(), ALERT_LABEL, elapsedMs, fromAlert = true)
            alert = FuelAlert(dose, s.burnRateGph, targetGph, logged = config.logDoseOnAlert, heldMs = heldMs)
        }
        state = s
        return alert
    }

    /**
     * Counts [grams] as eaten now (or at ride time [atMs], when re-adding a removed
     * entry). Returns the new entry.
     */
    @Synchronized
    fun logIntake(grams: Double, label: String = "", fromAlert: Boolean = false, atMs: Long? = state.elapsedMs): Intake {
        state = state.withIntake(grams, label, atMs, fromAlert)
        return state.intakes.last()
    }

    private fun FuelState.withIntake(grams: Double, label: String, atMs: Long?, fromAlert: Boolean) = copy(
        eatenG = eatenG + grams,
        deficitG = (deficitG - grams).coerceAtLeast(-config.maxSurplusG),
        intakes = (intakes + Intake(nextIntakeId, grams, label, atMs, fromAlert)).takeLast(MAX_INTAKES),
        nextIntakeId = nextIntakeId + 1,
        depletionG = (depletionG - grams).coerceAtLeast(-config.maxSurplusG),
    )

    /** Removes the entry with [id], undoing its effect. Returns it, or null if there's none. */
    @Synchronized
    fun removeIntake(id: Long): Intake? {
        val entry = state.intakes.firstOrNull { it.id == id } ?: return null
        state = state.copy(
            eatenG = (state.eatenG - entry.grams).coerceAtLeast(0.0),
            deficitG = min(config.maxDeficitG, state.deficitG + entry.grams),
            intakes = state.intakes.filter { it.id != id },
            depletionG = state.depletionG + entry.grams,
        )
        return entry
    }

    /** Clears the live (short-window) burn readings, e.g. while the ride is paused. */
    @Synchronized
    fun clearLiveReadings() = shortBurn.clear()

    /**
     * Carb burn rate (g/h) averaged over each of [SHORT_BURN_WINDOWS_S] seconds of
     * ride time, for live readings. Null for a window with no power or HR in it.
     */
    @Synchronized
    fun shortBurnGph(): Map<Int, Double?> = shortBurn.averages(state.elapsedMs ?: 0L)

    /** Full tank for the current rider, or null before the profile (weight, FTP) is known. */
    @Synchronized
    fun tankCapacityG(): Double? = rider?.let { CarbModel.glycogenStoresG(it.weightKg, it.ftpW) }

    /** Estimated carbs left in the tank, or null when the capacity is unknown. */
    @Synchronized
    fun tankG(): Double? = tankCapacityG()?.let { (it - state.depletionG).coerceIn(0.0, it) }

    /**
     * Minutes until the next eat alert at the current target rate: 0 when you're
     * already behind enough to be alerted, null when there's no target yet (no effort
     * recorded).
     */
    @Synchronized
    fun minutesToNextEat(): Double? {
        val s = state
        if (s.deficitG >= config.alertAtG) return 0.0
        val target = targetRateGph()
        if (target < MIN_TARGET_FOR_COUNTDOWN_GPH) return null
        val untilFuelingMin = max(0L, config.fuelFromMs - (s.elapsedMs ?: 0L)) / 60_000.0
        return untilFuelingMin + (config.alertAtG - s.deficitG) / target * 60.0
    }

    /** Removes the most recent entry. Returns its grams, or null if there's nothing to undo. */
    @Synchronized
    fun undoLastIntake(): Double? = state.intakes.lastOrNull()?.let { removeIntake(it.id)?.grams }

    /**
     * True while a due alert should wait: the last [HOLD_WINDOW_S] s averaged above
     * [FuelConfig.holdAboveFtpShare] of FTP, for at most [FuelConfig.maxAlertHoldMs].
     * Compared as carb burn, which rises with watts, so HR-only rides work too.
     */
    private fun holdForHardEffort(elapsedMs: Long, r: Rider): Boolean {
        val recentGph = shortBurn.averages(elapsedMs)[HOLD_WINDOW_S] ?: return false
        val hardGph = CarbModel.carbGramsPerHour(r.ftpW * config.holdAboveFtpShare, r.ftpW, config.grossEfficiency)
        if (recentGph <= hardGph) return false
        val since = alertHeldSinceMs ?: elapsedMs.also {
            alertHeldSinceMs = it
            Timber.i("Holding eat alert: last ${HOLD_WINDOW_S}s at ${recentGph.roundToInt()} g/h, above ${hardGph.roundToInt()} g/h at FTP")
        }
        return elapsedMs - since < config.maxAlertHoldMs
    }

    private fun doseFor(deficitG: Double): Int =
        ((min(deficitG, config.maxDoseG) / 5.0).roundToInt() * 5).coerceAtLeast(5)

    companion object {
        /** Caps one step so a stall or a gap in ride time can't add a large jump. */
        const val MAX_STEP_MS = 5_000L
        /** Entries kept per ride; older ones can no longer be removed individually. */
        const val MAX_INTAKES = 200
        const val ALERT_LABEL = "Alert"
        /** Windows for the live carb-burn fields. Must match the field ids in extension_info.xml. */
        val SHORT_BURN_WINDOWS_S = listOf(3, 10, 30)
        /** Window (one of [SHORT_BURN_WINDOWS_S]) that decides whether an effort is hard. */
        const val HOLD_WINDOW_S = 10
        /** Below this target rate (barely moving) a countdown would be meaninglessly long. */
        const val MIN_TARGET_FOR_COUNTDOWN_GPH = 5.0
    }
}
