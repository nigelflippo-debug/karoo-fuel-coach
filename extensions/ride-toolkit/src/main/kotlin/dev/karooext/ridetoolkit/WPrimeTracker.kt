package dev.karooext.ridetoolkit

import dev.karooext.core.consumerFlow
import dev.karooext.core.streamDataFlow
import dev.karooext.core.valueOrNull
import io.hammerhead.karooext.KarooSystemService
import io.hammerhead.karooext.models.DataType
import io.hammerhead.karooext.models.UserProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Tracks W' balance for the whole ride, using the rider's FTP from their Karoo
 * profile as critical power.
 *
 * Time steps come from Karoo's ride time (ELAPSED_TIME, ms), which only advances
 * while recording, so pauses don't count as recovery. Ride time going backwards
 * means a new ride, and the balance resets to full.
 */
class WPrimeTracker(
    private val karooSystem: KarooSystemService,
    private val wPrimeJ: Double,
) {
    private val _percent = MutableStateFlow<Double?>(null)

    /** W' balance as a percentage of W', or null without FTP or power data. */
    val percent: StateFlow<Double?> = _percent.asStateFlow()

    fun start(scope: CoroutineScope): Job = scope.launch {
        karooSystem.consumerFlow<UserProfile>()
            .map { it.ftp }
            .distinctUntilChanged()
            .collectLatest { ftp ->
                if (ftp <= 0) {
                    _percent.value = null
                    return@collectLatest
                }
                val model = WPrimeBalance(criticalPowerW = ftp.toDouble(), wPrimeJ = wPrimeJ)
                var lastElapsedMs: Double? = null

                combine(
                    karooSystem.streamDataFlow(DataType.Type.POWER),
                    karooSystem.streamDataFlow(DataType.Type.ELAPSED_TIME),
                ) { power, elapsed -> power.valueOrNull to elapsed.valueOrNull }
                    .collect { (watts, elapsedMs) ->
                        if (elapsedMs != null) {
                            val last = lastElapsedMs
                            when {
                                last != null && elapsedMs < last -> model.reset()
                                last != null && watts != null -> model.update(watts, (elapsedMs - last) / 1000.0)
                            }
                            lastElapsedMs = elapsedMs
                        }
                        _percent.value = if (watts == null) null else model.percent
                    }
            }
    }
}
