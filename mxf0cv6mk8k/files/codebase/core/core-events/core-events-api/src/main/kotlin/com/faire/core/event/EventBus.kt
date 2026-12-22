package com.faire.core.event

/**
 * An event bus takes formed events and sends them to a bus that will eventually send them to consumers.
 * Notably, it handles serialization.
 */
interface EventBus {
    fun <E : Event> publish(
        streamName: StreamName,
        eventWrapper: EventWrapper<E>,
    )

    fun <E : Event> publishBatch(
        streamName: StreamName,
        eventWrappers: List<EventWrapper<E>>,
    )
}

fun <E : Event> EventBus.maybePublishAsync(
    streamName: StreamName,
    eventWrapper: EventWrapper<E>,
    doAsync: Boolean,
) {
    if (doAsync && this is AsyncEventBus) {
        publishBatchAsync(streamName, listOf(eventWrapper))
    } else {
        publish(streamName, eventWrapper)
    }
}

fun <E : Event> EventBus.maybePublishBatchAsync(
    streamName: StreamName,
    eventWrappers: List<EventWrapper<E>>,
    doAsync: Boolean,
) {
    if (doAsync && this is AsyncEventBus) {
        publishBatchAsync(streamName, eventWrappers)
    } else {
        publishBatch(streamName, eventWrappers)
    }
}
