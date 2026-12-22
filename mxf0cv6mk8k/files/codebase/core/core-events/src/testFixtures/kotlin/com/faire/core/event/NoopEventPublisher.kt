package com.faire.core.event

import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Suppress("PUBLIC_INJECT")
@Singleton
class NoopEventPublisher @Inject constructor() : EventPublisher {
    override fun <E : Event> publish(event: E) = Unit
    override fun <E : Event> publishAsync(event: E) = Unit

    override fun <E : Event> publishBatch(events: List<E>, publishedAt: DateTime) = Unit
    override fun <E : Event> publishBatchAsync(events: List<E>, publishedAt: DateTime) = Unit
}
