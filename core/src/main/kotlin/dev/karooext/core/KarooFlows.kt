package dev.karooext.core

import io.hammerhead.karooext.KarooSystemService
import io.hammerhead.karooext.models.KarooEvent
import io.hammerhead.karooext.models.OnStreamState
import io.hammerhead.karooext.models.StreamState
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

// Flow adapters over KarooSystemService's consumer API, adapted from the
// karoo-ext sample app (Apache-2.0, github.com/hammerheadnav/karoo-ext).

/**
 * Stream a Karoo data type (e.g. [io.hammerhead.karooext.models.DataType.Type.POWER]).
 * The consumer is removed when the collector is cancelled.
 */
fun KarooSystemService.streamDataFlow(dataTypeId: String): Flow<StreamState> = callbackFlow {
    val id = addConsumer(OnStreamState.StartStreaming(dataTypeId)) { event: OnStreamState ->
        trySendBlocking(event.state)
    }
    awaitClose { removeConsumer(id) }
}

/**
 * Consume a Karoo event that takes default params, e.g. RideState or UserProfile.
 * Emits the current value first, then every change.
 */
inline fun <reified T : KarooEvent> KarooSystemService.consumerFlow(): Flow<T> = callbackFlow {
    val id = addConsumer<T> { trySend(it) }
    awaitClose { removeConsumer(id) }
}

/** The single numeric value of a streaming data point, or null if not streaming. */
val StreamState.valueOrNull: Double?
    get() = (this as? StreamState.Streaming)?.dataPoint?.singleValue
