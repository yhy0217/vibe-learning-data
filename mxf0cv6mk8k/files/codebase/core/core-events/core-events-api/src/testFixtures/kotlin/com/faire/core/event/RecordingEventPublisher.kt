package com.faire.core.event

import com.faire.common.test.ResettableFake
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
class RecordingEventPublisher @Inject internal constructor() : EventPublisher, ResettableFake {
    private val publishedEvents = mutableListOf<Event>()

    fun takePublishedEvents(): List<Event> {
        val snapshot = publishedEvents.toList()
        publishedEvents.clear()
        return snapshot
    }

    override fun reset() {
        publishedEvents.clear()
    }

    override fun <E : Event> publish(event: E) {
        publishedEvents.add(event)
    }

    override fun <E : Event> publishAsync(event: E) {
        publishedEvents.add(event)
    }

    override fun <E : Event> publishBatch(events: List<E>, publishedAt: DateTime) {
        publishedEvents.addAll(events)
    }

    override fun <E : Event> publishBatchAsync(events: List<E>, publishedAt: DateTime) {
        publishedEvents.addAll(events)
    }
}
