package com.faire.core.event

import com.google.inject.assistedinject.Assisted
import org.jetbrains.annotations.VisibleForTesting
import java.nio.ByteBuffer
import java.time.Duration
import java.time.Instant

/**
 * Sent [StreamRecord] instances to the various event consumers that have been registered to receive it.
 */
interface StreamEventDispatcher {
    /**
     * Dispatch [records] to all the event consumers (batched and singleton) that are registered to get events from this
     * stream.
     */
    fun dispatchRecords(
        records: List<StreamRecord>,
        source: EventStreamSource,
    )

    /**
     * Create a new event dispatcher for a particular stream and set of events.
     */
    interface Factory {
        fun create(
            @Assisted("streamId") streamId: String,
            @Assisted("logId") logId: String,
            consumerProviders: EventStreamConsumerProviders,
            retryHandler: EventRetryStrategy,
        ): StreamEventDispatcher
    }

    /**
     * A record read from a remote event stream (a Kafka topic) and intended for distribution to registered consumers.
     */
    data class StreamRecord(
        val approximateArrivalTimestamp: Instant,
        val data: ByteBuffer,
        val headers: Map<String, ByteArray> = mapOf(),
    )

    /**
     * The event stream platform that the event was read from.
     */
    enum class EventStreamSource {
        KAFKA,
    }

    companion object {
        @VisibleForTesting
        val EVENT_CONSUMER_DEADLINE = Duration.ofSeconds(60)!!
    }
}
