package com.faire.core.event

/**
 * BatchEventConsumer receives a list of events to consume in bulk, allowing a more optimized implementation.
 *
 * Note on idempotency: if an exception is thrown by [consumeBatch], all events in the batch will be retried via a job
 * unless the consumer extends [CollapsingBatchEventConsumer], in which case only the collapsed events are retried.
 */
@SuppressWarnings("IngressMissingProductArea") // This is a core class, never exposed directly.
interface BatchEventConsumer<E : Event> : EventConsumer<E> {

    fun consumeBatch(events: List<E>)
}
