package dev.karooext.ridetoolkit

import dev.karooext.core.FlowDataType
import io.hammerhead.karooext.KarooSystemService
import io.hammerhead.karooext.extension.KarooExtension
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.map
import timber.log.Timber
import kotlin.math.roundToInt

/**
 * The extension service Karoo binds to. Its id ("ride-toolkit") must match the
 * id in res/xml/extension_info.xml, and each DataTypeImpl typeId must match a
 * <DataType typeId=...> there. (Fueling lives in the separate fuel-coach extension.)
 */
class RideToolkitExtension : KarooExtension(EXTENSION_ID, BuildConfig.VERSION_NAME) {

    private val karooSystem by lazy { KarooSystemService(this) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val wPrime by lazy { WPrimeTracker(karooSystem, Settings.W_PRIME_J) }

    override val types by lazy {
        listOf(
            FlowDataType(extension, TYPE_WPRIME_BALANCE) {
                wPrime.percent.map { it?.roundToInt()?.toDouble() }
            },
        )
    }

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG && Timber.treeCount == 0) Timber.plant(Timber.DebugTree())
        karooSystem.connect { connected ->
            Timber.i("Karoo system connected=$connected")
        }
        wPrime.start(scope)
    }

    override fun onDestroy() {
        scope.cancel()
        karooSystem.disconnect()
        super.onDestroy()
    }

    companion object {
        const val EXTENSION_ID = "ride-toolkit"
        const val TYPE_WPRIME_BALANCE = "wprime-balance"
    }
}
