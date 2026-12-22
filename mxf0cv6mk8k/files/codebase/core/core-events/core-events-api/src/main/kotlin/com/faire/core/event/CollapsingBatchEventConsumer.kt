package com.faire.core.event

abstract class CollapsingBatchEventConsumer<E : Event> : BatchEventConsumer<E> {
    /** Must return a subset of [events], compared by identity. */
    abstract fun collapse(events: List<E>): List<E>

    /** Only ever receives the output of [collapse]. */
    abstract fun consumeCollapsed(events: List<E>)

    final override fun consumeBatch(events: List<E>) = consumeCollapsed(collapse(events))
}
