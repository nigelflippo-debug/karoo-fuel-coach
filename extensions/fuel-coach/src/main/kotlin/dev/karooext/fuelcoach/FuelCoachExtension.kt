package dev.karooext.fuelcoach

import dev.karooext.core.FlowDataType
import dev.karooext.core.consumerFlow
import io.hammerhead.karooext.KarooSystemService
import io.hammerhead.karooext.extension.KarooExtension
import io.hammerhead.karooext.internal.Emitter
import io.hammerhead.karooext.models.DeveloperField
import io.hammerhead.karooext.models.FieldValue
import io.hammerhead.karooext.models.FitEffect
import io.hammerhead.karooext.models.RideState
import io.hammerhead.karooext.models.WriteToRecordMesg
import io.hammerhead.karooext.models.WriteToSessionMesg
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import timber.log.Timber
import kotlin.math.roundToInt

/**
 * Dynamic fueling: estimates carb burn from power (HR fallback), alerts with a gram amount
 * when you fall behind the target intake, and estimates the carb tank from weight and FTP. Time in zones is left to Karoo's built-in fields.
 *
 * IDs here must match res/xml/extension_info.xml.
 */
class FuelCoachExtension : KarooExtension(EXTENSION_ID, BuildConfig.VERSION_NAME) {

    private val config = FuelConfig()
    private val karooSystem by lazy { KarooSystemService(this) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // Application context: the tracker is shared with the Log Food screen through a
    // static reference, which mustn't keep the service itself alive.
    private val tracker by lazy { FuelCoachTracker(applicationContext, karooSystem, config) }

    override val types by lazy {
        listOf(
            numeric(TYPE_TARGET_RATE) { it.targetRateGph },
            numeric(TYPE_CARBS_EATEN) { it.state.eatenG },
            optionalNumeric(TYPE_NEXT_EAT) { it.minutesToNextEat },
            optionalNumeric(TYPE_TANK) { snap -> snap.tankFraction?.let { it * 100 } },
            FuelStatusDataType(extension) { tracker.snapshot },
        ) + FuelLedger.SHORT_BURN_WINDOWS_S.map { w ->
            // 0 while paused: "searching" would look like a sensor problem.
            optionalNumeric(shortBurnTypeId(w)) { if (it.recording) it.shortBurnGph[w] else 0.0 }
        }
    }

    private fun numeric(typeId: String, value: (FuelSnapshot) -> Double) = optionalNumeric(typeId, value)

    /** A numeric field that shows "searching" while [value] is null. */
    private fun optionalNumeric(typeId: String, value: (FuelSnapshot) -> Double?) =
        FlowDataType(extension, typeId) {
            tracker.snapshot.map { snap -> snap?.let(value)?.roundToInt()?.toDouble() }
        }

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG && Timber.treeCount == 0) Timber.plant(Timber.DebugTree())
        karooSystem.connect { connected -> Timber.i("Karoo system connected=$connected") }
        RiderSettingsStore.init(applicationContext)
        tracker.start(scope)
        FuelCoachTracker.running = tracker
    }

    override fun onBonusAction(actionId: String) {
        when (actionId) {
            ACTION_SMALL -> tracker.logIntake(config.smallServingG, getString(R.string.log_button_label))
            ACTION_LARGE -> tracker.logIntake(config.largeServingG, getString(R.string.log_button_label))
            ACTION_UNDO -> tracker.undoLastIntake()
            else -> Timber.w("Unknown bonus action $actionId")
        }
    }

    /**
     * Writes fueling data into the ride's FIT file as developer fields: per-second
     * deficit and burn rate, plus session totals, written while paused. A ride is
     * paused before it is saved, so the last totals get written.
     */
    override fun startFit(emitter: Emitter<FitEffect>) {
        val job = scope.launch {
            val snapshots: Flow<FuelSnapshot> = tracker.snapshot.filterNotNull()
            combine(snapshots, karooSystem.consumerFlow<RideState>()) { snap, ride -> snap to ride }
                .collect { (snap, ride) ->
                    when (ride) {
                        is RideState.Recording -> emitter.onNext(
                            WriteToRecordMesg(
                                listOf(
                                    FieldValue(FIT_DEFICIT, snap.state.deficitG),
                                    FieldValue(FIT_BURN_RATE, snap.state.burnRateGph),
                                ),
                            ),
                        )
                        is RideState.Paused -> emitter.onNext(
                            WriteToSessionMesg(
                                listOf(
                                    FieldValue(FIT_BURNED, snap.state.burnedG),
                                    FieldValue(FIT_EATEN, snap.state.eatenG),
                                ),
                            ),
                        )
                        is RideState.Idle -> {}
                    }
                }
        }
        emitter.setCancellable { job.cancel() }
    }

    override fun onDestroy() {
        if (FuelCoachTracker.running === tracker) FuelCoachTracker.running = null
        scope.cancel()
        karooSystem.disconnect()
        super.onDestroy()
    }

    companion object {
        const val EXTENSION_ID = "fuel-coach"
        const val TYPE_TARGET_RATE = "carb-target-rate"
        const val TYPE_CARBS_EATEN = "carbs-eaten"
        const val TYPE_NEXT_EAT = "next-eat"
        const val TYPE_TANK = "carb-tank"
        /** "carb-burn-3s" etc. */
        fun shortBurnTypeId(windowS: Int) = "carb-burn-${windowS}s"
        const val ACTION_SMALL = "carbs-small"
        const val ACTION_LARGE = "carbs-large"
        const val ACTION_UNDO = "carbs-undo"

        private const val FLOAT32: Short = 136
        private val FIT_DEFICIT = DeveloperField(0, FLOAT32, "carb_deficit", "g")
        private val FIT_BURN_RATE = DeveloperField(1, FLOAT32, "carb_burn_rate", "g/h")
        private val FIT_BURNED = DeveloperField(2, FLOAT32, "carbs_burned", "g")
        private val FIT_EATEN = DeveloperField(3, FLOAT32, "carbs_eaten", "g")
    }
}
