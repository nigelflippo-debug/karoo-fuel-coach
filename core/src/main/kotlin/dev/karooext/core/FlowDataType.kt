package dev.karooext.core

import io.hammerhead.karooext.extension.DataTypeImpl
import io.hammerhead.karooext.internal.Emitter
import io.hammerhead.karooext.models.DataPoint
import io.hammerhead.karooext.models.DataType
import io.hammerhead.karooext.models.StreamState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * A numeric data field whose value comes from a [Flow].
 *
 * Karoo starts the stream when a page showing the field is on screen and stops it
 * when nothing is, so ride-long state belongs in a tracker owned by the extension
 * service, and this field just observes it. A null value shows as [whenMissing]
 * (searching dashes by default).
 *
 * Karoo shows extension values at integer precision unless the field's view
 * sends UpdateNumericConfig, so round before emitting if that matters.
 */
open class FlowDataType(
    extension: String,
    typeId: String,
    private val whenMissing: StreamState = StreamState.Searching,
    private val values: () -> Flow<Double?>,
) : DataTypeImpl(extension, typeId) {

    override fun startStream(emitter: Emitter<StreamState>) {
        val job = CoroutineScope(Dispatchers.IO).launch {
            values().distinctUntilChanged().collect { value ->
                emitter.onNext(
                    if (value == null) {
                        whenMissing
                    } else {
                        StreamState.Streaming(DataPoint(dataTypeId, mapOf(DataType.Field.SINGLE to value)))
                    },
                )
            }
        }
        emitter.setCancellable { job.cancel() }
    }
}
