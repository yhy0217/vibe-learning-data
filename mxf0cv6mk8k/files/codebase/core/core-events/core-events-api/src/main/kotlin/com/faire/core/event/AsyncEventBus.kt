package com.faire.core.event

/**
 * Implemented by event buses that are able to publish events asynchronously.
 */
interface AsyncEventBus {
    fun <E : Event> publishBatchAsync(
        streamName: StreamName,
        eventWrappers: List<EventWrapper<E>>,
    )
}
