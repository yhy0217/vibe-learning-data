package com.faire.core.event

import com.faire.api.isIllegalArgumentException
import com.faire.core.env.ServiceName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.google.inject.Guice
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.EVENTS)
internal class PublishableEntityEventSubmitterTest {
    private val clock = TestClock()
    private val directEventPublisher = FakeDirectEventPublisher()
    private val eventPublisher = Guice.createInjector().getInstance(RecordingEventPublisher::class.java)
    private val submitter = PublishableEntityEventSubmitter(
        clock = clock,
        directEventPublisher = directEventPublisher,
        eventPublisher = eventPublisher,
    )

    @Test
    fun `forwards excludedConsumerNames to DirectEventPublisher when targeting a service`() {
        val events = listOf(SampleEvent("1"))
        val excluded = setOf("ShipBobPushConsumer", "LiveSyncConsumer")

        submitter.publishEventsToService(
            serviceName = "shipping",
            events = events,
            excludedConsumerNames = excluded,
        )

        assertThat(directEventPublisher.publishedBatches).containsExactly(
            PublishedBatch(
                targetServiceName = ServiceName("shipping"),
                events = events,
                publishedAt = clock.currentDateTime(),
                excludedConsumerNames = excluded,
            ),
        )
        assertThat(eventPublisher.takePublishedEvents()).isEmpty()
    }

    @Test
    fun `defaults excludedConsumerNames to empty set for existing callers`() {
        val events = listOf(SampleEvent("1"))

        submitter.publishEventsToService(
            serviceName = "shipping",
            events = events,
        )

        assertThat(directEventPublisher.publishedBatches).containsExactly(
            PublishedBatch(
                targetServiceName = ServiceName("shipping"),
                events = events,
                publishedAt = clock.currentDateTime(),
                excludedConsumerNames = setOf(),
            ),
        )
    }

    @Test
    fun `publishes to EventPublisher when serviceName is null and excludedConsumerNames is empty`() {
        val events = listOf(SampleEvent("1"))

        submitter.publishEventsToService(
            serviceName = null,
            events = events,
        )

        assertThat(eventPublisher.takePublishedEvents()).containsExactlyElementsOf(events)
        assertThat(directEventPublisher.publishedBatches).isEmpty()
    }

    @Test
    fun `rejects non-empty excludedConsumerNames when serviceName is null or blank`() {
        val events = listOf(SampleEvent("1"))

        assertThatThrownBy {
            submitter.publishEventsToService(
                serviceName = null,
                events = events,
                excludedConsumerNames = setOf("ShipBobPushConsumer"),
            )
        }.isIllegalArgumentException("excludedConsumerNames is only supported when targeting a specific service")

        assertThatThrownBy {
            submitter.publishEventsToService(
                serviceName = "  ",
                events = events,
                excludedConsumerNames = setOf("ShipBobPushConsumer"),
            )
        }.isIllegalArgumentException("excludedConsumerNames is only supported when targeting a specific service")
    }

    @Test
    fun `does not publish when events list is empty`() {
        submitter.publishEventsToService(
            serviceName = "shipping",
            events = listOf<SampleEvent>(),
            excludedConsumerNames = setOf("ShipBobPushConsumer"),
        )

        assertThat(directEventPublisher.publishedBatches).isEmpty()
        assertThat(eventPublisher.takePublishedEvents()).isEmpty()
    }

    private data class SampleEvent(
        val id: String,
    ) : Event {
        override fun shardingKey(): String = id
    }

    private data class PublishedBatch(
        val targetServiceName: ServiceName,
        val events: List<Event>,
        val publishedAt: DateTime,
        val excludedConsumerNames: Set<String>,
    )

    private class FakeDirectEventPublisher : DirectEventPublisher {
        val publishedBatches = mutableListOf<PublishedBatch>()

        override fun <E : Event> publish(targetServiceName: ServiceName, event: E) {
            throw NotImplementedError()
        }

        override fun <E : Event> publishBatch(
            targetServiceName: ServiceName,
            events: List<E>,
            publishedAt: DateTime,
            excludedConsumerNames: Set<String>,
        ) {
            publishedBatches += PublishedBatch(
                targetServiceName = targetServiceName,
                events = events,
                publishedAt = publishedAt,
                excludedConsumerNames = excludedConsumerNames,
            )
        }
    }
}
