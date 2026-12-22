package com.faire.core.event

/**
 * Executes retry operations for event consumers.
 * Encapsulates logic for consumer resolution, execution, and observability.
 */
interface EventRetryExecutor {
    /**
     * Resolves and filters consumers for a given stream and optional consumer name.
     *
     * A null [consumerName] resolves every consumer of the stream. A non-null name resolves the consumers whose class
     * name equals it or, failing that, the single consumer class whose simple name equals the simple name of the given
     * one, which keeps retries persisted before a consumer moved packages resolvable. A name that resolves to nothing
     * falls back to every consumer of the stream.
     */
    fun resolveConsumers(
        streamName: StreamName,
        consumerName: String?,
    ): List<ConsumerAdapter>

    /**
     * Executes consumers for an event with proper observability and error handling.
     * Returns true if all consumers succeeded, false otherwise.
     */
    fun <E : Event> executeConsumers(
        consumers: List<ConsumerAdapter>,
        eventWrapper: EventWrapper<E>,
        streamName: StreamName,
        consumerName: String?,
    ): Boolean

    /**
     * Adapter for the single and batch consumers so they can be treated the same.
     * Used for logging and diagnostic purposes to ensure correct owners get tagged when their consumers fail.
     */
    data class ConsumerAdapter(
        val resource: String,
        val area: com.faire.core.logging.proto.ProductArea,
        val consume: (Event) -> Unit,
    )
}
