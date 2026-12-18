package dev.karooext.fuelcoach

import android.content.Context
import dev.karooext.core.consumerFlow
import dev.karooext.core.streamDataFlow
import dev.karooext.core.valueOrNull
import io.hammerhead.karooext.KarooSystemService
import io.hammerhead.karooext.models.DataType
import io.hammerhead.karooext.models.InRideAlert
import io.hammerhead.karooext.models.PlayBeepPattern
import io.hammerhead.karooext.models.RideState
import io.hammerhead.karooext.models.UserProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import timber.log.Timber

/** What the data fields display. */
data class FuelSnapshot(
    val state: FuelState,
    val targetRateGph: Double,
    /** Minutes to the next eat alert; 0 = eat now, null = no target yet. */
    val minutesToNextEat: Double?,
    val tankG: Double?,
    val tankCapacityG: Double?,
    /** Carb burn g/h by window in seconds (see [FuelLedger.SHORT_BURN_WINDOWS_S]). */
    val shortBurnGph: Map<Int, Double?> = emptyMap(),
    /** True while the ride is recording; paused or stopped means nothing is burning. */
    val recording: Boolean = false,
    /** From the Karoo profile; null until it is known. */
    val rider: Rider? = null,
) {
    val tankFraction: Double? get() = if (tankG != null && tankCapacityG != null && tankCapacityG > 0) tankG / tankCapacityG else null
}

/**
 * Feeds Karoo's power, heart-rate and ride-time streams into a [FuelLedger] for
 * the life of the extension service. Shows alerts and publishes snapshots for the
 * data fields.
 */
class FuelCoachTracker(
    private val context: Context,
    private val karooSystem: KarooSystemService,
    private val config: FuelConfig,
) {
    private val ledger = FuelLedger(config)
    private val store = FuelStateStore(context)
    private val _snapshot = MutableStateFlow<FuelSnapshot?>(null)
    private var lastSavedElapsedMs = 0L
    @Volatile private var recording = false

    /** Null until the first ride-time sample arrives. What the data fields show. */
    val snapshot: StateFlow<FuelSnapshot?> = _snapshot.asStateFlow()

    private val _current = MutableStateFlow(snapshotOf(ledger.state))

    /** Always the latest state, even before a ride starts. What the Log Food screen shows. */
    val current: StateFlow<FuelSnapshot> = _current.asStateFlow()

    private data class Inputs(val rider: Rider, val powerW: Double?, val hrBpm: Double?, val elapsedMs: Long?)

    fun start(scope: CoroutineScope): Job = scope.launch {
        store.load()?.let {
            Timber.i("Restoring fuel state at ${it.elapsedMs} ms")
            ledger.restore(it)
        }
        // Apply the rider's settings now and whenever they change (mid-ride too).
        launch {
            RiderSettingsStore.settings.collect { s ->
                ledger.setConfig(config.with(s))
                publish()
            }
        }
        publish()
        // Live (short-window) burn readings shouldn't show the last effort while stopped.
        launch {
            karooSystem.consumerFlow<RideState>().collect { ride ->
                recording = ride is RideState.Recording
                if (!recording) {
                    ledger.clearLiveReadings()
                    publish()
                }
            }
        }
        combine(
            karooSystem.consumerFlow<UserProfile>().map { it.toRider() }.distinctUntilChanged(),
            karooSystem.streamDataFlow(DataType.Type.POWER),
            karooSystem.streamDataFlow(DataType.Type.HEART_RATE),
            karooSystem.streamDataFlow(DataType.Type.ELAPSED_TIME),
        ) { rider, power, hr, elapsed ->
            Inputs(rider, power.valueOrNull, hr.valueOrNull, elapsed.valueOrNull?.toLong())
        }.collect { inputs ->
            ledger.setRider(inputs.rider)
            val elapsedMs = inputs.elapsedMs ?: return@collect
            val alert = ledger.tick(elapsedMs, inputs.powerW, inputs.hrBpm)
            publish()
            alert?.let(::showAlert)
            if (elapsedMs - lastSavedElapsedMs >= SAVE_EVERY_MS || elapsedMs < lastSavedElapsedMs) save()
        }
    }

    /** Counts [grams] as eaten now, with a short beep. Returns the new entry. */
    fun logIntake(grams: Double, label: String = ""): Intake {
        val entry = ledger.logIntake(grams, label)
        changed()
        karooSystem.dispatch(PlayBeepPattern(listOf(PlayBeepPattern.Tone(2500, 80))))
        return entry
    }

    /** Puts back an entry removed by mistake, at its original ride time. */
    fun restoreIntake(entry: Intake): Intake {
        val restored = ledger.logIntake(entry.grams, entry.label, entry.fromAlert, entry.atMs)
        changed()
        return restored
    }

    /** Removes one entry (an alert's dose you didn't eat, a mis-tap). Returns it, or null. */
    fun removeIntake(id: Long): Intake? {
        val removed = ledger.removeIntake(id)
        if (removed != null) {
            changed()
            karooSystem.dispatch(UNDO_BEEP)
        }
        return removed
    }

    fun undoLastIntake() {
        val undone = ledger.undoLastIntake()
        changed()
        if (undone != null) karooSystem.dispatch(UNDO_BEEP)
    }

    private fun changed() {
        publish()
        save()
    }

    private fun publish() {
        val snap = snapshotOf(ledger.state)
        _current.value = snap
        if (snap.state.elapsedMs != null) _snapshot.value = snap
    }

    private fun snapshotOf(state: FuelState) = FuelSnapshot(
        state = state,
        targetRateGph = ledger.targetRateGph(),
        minutesToNextEat = ledger.minutesToNextEat(),
        tankG = ledger.tankG(),
        tankCapacityG = ledger.tankCapacityG(),
        shortBurnGph = ledger.shortBurnGph(),
        recording = recording,
        rider = ledger.rider,
    )

    private fun save() {
        val state = ledger.state
        store.save(state)
        lastSavedElapsedMs = state.elapsedMs ?: 0L
    }

    private fun showAlert(alert: FuelAlert) {
        Timber.i("Fuel alert: $alert")
        karooSystem.dispatch(
            InRideAlert(
                // Unique per alert: Karoo may not show an alert again under an id it has shown.
                id = "fuel-coach-${System.currentTimeMillis()}",
                icon = R.drawable.ic_fuel,
                title = context.getString(R.string.alert_title, alert.doseG),
                // Just the amount; say so only when it was counted for you.
                detail = if (alert.logged) context.getString(R.string.alert_detail_logged) else null,
                autoDismissMs = 20_000,
                backgroundColor = R.color.alert_background,
                textColor = R.color.alert_text,
            ),
        )
        karooSystem.dispatch(
            PlayBeepPattern(
                listOf(
                    PlayBeepPattern.Tone(3000, 150),
                    PlayBeepPattern.Tone(null, 100),
                    PlayBeepPattern.Tone(3000, 150),
                    PlayBeepPattern.Tone(null, 100),
                    PlayBeepPattern.Tone(3000, 150),
                ),
            ),
        )
    }

    companion object {
        private const val SAVE_EVERY_MS = 30_000L
        private val UNDO_BEEP = PlayBeepPattern(
            listOf(PlayBeepPattern.Tone(1500, 80), PlayBeepPattern.Tone(null, 60), PlayBeepPattern.Tone(1500, 80)),
        )

        /**
         * The tracker of the running extension service, for the Log Food screen, which
         * runs in the same process. Null while the service isn't running.
         */
        @Volatile
        var running: FuelCoachTracker? = null
    }
}

fun UserProfile.toRider() = Rider(
    ftpW = ftp.toDouble(),
    restingHr = restingHr,
    maxHr = maxHr,
    weightKg = weight.toDouble(),
)
