package com.faire.core.event

/**
 * Strategy for retrying failed event processing.
 * Implementations define different retry approaches (e.g., SQS, in-memory, black hole).
 * Each strategy instance is bound to a specific stream.
 */
interface EventRetryStrategy {
    /**
     * Retry processing for events that failed deserialization.
     * The raw event data could not be parsed into an EventWrapper.
     *
     * @param eventWrapperBase64 The serialized and base64-encoded raw event data
     */
    fun retryForDeserializationFailure(
        eventWrapperBase64: String,
        headers: Map<String, ByteArray> = mapOf(),
    )

    /**
     * Retry processing for events that failed consumption.
     * The event was successfully deserialized but a consumer threw an exception.
     *
     * @param eventWrapper The successfully deserialized EventWrapper
     * @param consumerName The name of the consumer that failed to process the event
     */
    fun <E : Event> retryForConsumptionFailure(
        eventWrapper: EventWrapper<E>,
        consumerName: String,
    )

    /**
     * Factory for creating stream-specific EventRetryStrategy instances.
     */
    interface Factory {
        fun create(
            streamName: StreamName,
            streamId: String,
        ): EventRetryStrategy
    }
}
