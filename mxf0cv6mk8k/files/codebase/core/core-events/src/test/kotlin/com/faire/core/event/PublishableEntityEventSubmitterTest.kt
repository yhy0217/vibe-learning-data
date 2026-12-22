package com.faire.core.event

import com.faire.core.env.ServiceName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.EVENTS)
internal class PublishableEntityEventSubmitterTest {
    private val clock = TestClock()
    private val directEventPublisher = FakeDirectEventPublisher()
    private val eventPublisher = mockk<EventPublisher>(relaxed = true)
    private val submitter = PublishableEntityEventSubmitter(
        clock = clock,
        directEventPublisher = directEventPublisher,
        eventPublisher = eventPublisher,
    )

    @Test
    fun `forwards excludedConsumerNames to DirectEventPublisher for single target service`() {
        val event = TestSubmitterEvent("ev_1")

        submitter.publishEventsToService(
            serviceName = "crm",
            events = listOf(event),
            excludedConsumerNames = setOf("AddressBatchReplicatedEntityEventConsumer"),
        )

        val batch = directEventPublisher.takeEvents().single()
        assertThat(batch.targetServiceName).isEqualTo(ServiceName("crm"))
        assertThat(batch.events).containsExactly(event)
        assertThat(batch.excludedConsumerNames).containsExactly("AddressBatchReplicatedEntityEventConsumer")
        verify(exactly = 0) { eventPublisher.publishBatch(any<List<Event>>(), any()) }
    }

    @Test
    fun `rejects non-empty excludedConsumerNames when publishing to all services`() {
        for (broadcastServiceName in listOf(null, "", "   ")) {
            assertThatThrownBy {
                submitter.publishEventsToService(
                    serviceName = broadcastServiceName,
                    events = listOf(TestSubmitterEvent("ev_1")),
                    excludedConsumerNames = setOf("AddressBatchReplicatedEntityEventConsumer"),
                )
            }.isInstanceOf(IllegalArgumentException::class.java)
                .hasMessage("excludedConsumerNames cannot be used when publishing to all services")
        }

        assertThat(directEventPublisher.takeEvents()).isEmpty()
        verify(exactly = 0) { eventPublisher.publishBatch(any<List<Event>>(), any()) }
    }

    @EventStreamName("test-submitter")
    private data class TestSubmitterEvent(val id: String) : Event {
        override fun shardingKey(): String = id
    }
}
