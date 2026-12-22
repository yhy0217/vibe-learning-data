package com.faire.core.event

import com.faire.common.test.ResettableFake
import com.faire.core.env.ServiceName
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
class FakeDirectEventPublisher @Inject constructor() : DirectEventPublisher, ResettableFake {
    private val published = mutableListOf<PublishedBatch>()

    data class PublishedBatch(
        val targetServiceName: ServiceName,
        val events: List<Event>,
        val excludedConsumerNames: Set<String> = setOf(),
    )

    @Synchronized
    fun takeEvents(): List<PublishedBatch> {
        val snapshot = published.toList()
        published.clear()
        return snapshot
    }

    @Synchronized
    override fun <E : Event> publish(targetServiceName: ServiceName, event: E) {
        published.add(PublishedBatch(targetServiceName, listOf(event)))
    }

    @Synchronized
    override fun <E : Event> publishBatch(
        targetServiceName: ServiceName,
        events: List<E>,
        publishedAt: DateTime,
        excludedConsumerNames: Set<String>,
    ) {
        published.add(PublishedBatch(targetServiceName, events, excludedConsumerNames))
    }

    @Synchronized
    override fun reset() {
        published.clear()
    }
}
