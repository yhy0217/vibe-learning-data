package com.faire.core.event

/**
 * SingleEventConsumer consumes one event at a time.
 *
 * It is recommended to use [BatchEventConsumer] when possible, which not only has lower overhead per event (and hence
 * higher throughput), but also enables many optimizations in business logic (e.g. dedupe, debounce).
 *
 * Events are delivered at least once (failures are retried via jobs), so [consume] needs to be idempotent.
 */
@Deprecated("Prefer BatchEventConsumer")
@SuppressWarnings("IngressMissingProductArea") // This is a core class, never exposed directly.
interface SingleEventConsumer<E : Event> : EventConsumer<E> {
    fun consume(event: E)
}
