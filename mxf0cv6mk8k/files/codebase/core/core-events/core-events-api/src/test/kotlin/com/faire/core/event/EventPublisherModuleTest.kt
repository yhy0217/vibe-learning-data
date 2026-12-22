package com.faire.core.event

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.inject.AbstractModule
import com.google.inject.CreationException
import com.google.inject.Guice
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.EVENTS)
internal class EventPublisherModuleTest {

    private val stubPublisherModule = object : AbstractModule() {
        override fun configure() {
            bind(EventPublisher::class.java).toInstance(StubEventPublisher())
        }
    }

    @Test
    fun `fails when publisher event stream name starts with proto`() {
        assertThatThrownBy {
            Guice.createInjector(
                EventEmptyMapBindingsModule,
                EventPublisherModule.create<ProtoPrefixedPublisherEvent>(),
                stubPublisherModule,
            )
        }.isInstanceOf(CreationException::class.java)
            .hasMessageContaining("must not start with 'proto_'")
    }

    @Test
    fun `passes for publisher with clean stream name`() {
        assertThatCode {
            Guice.createInjector(
                EventEmptyMapBindingsModule,
                EventPublisherModule.create<ValidPublisherEvent>(),
                stubPublisherModule,
            )
        }.doesNotThrowAnyException()
    }

    @EventStreamName("proto_bad-events")
    private data class ProtoPrefixedPublisherEvent(val message: String) : Event {
        override fun shardingKey(): String = message
    }

    @EventStreamName("good-events")
    private data class ValidPublisherEvent(val message: String) : Event {
        override fun shardingKey(): String = message
    }

    private class StubEventPublisher : EventPublisher {
        override fun <E : Event> publish(event: E) = Unit

        override fun <E : Event> publishAsync(event: E) = Unit

        override fun <E : Event> publishBatch(events: List<E>, publishedAt: DateTime) = Unit

        override fun <E : Event> publishBatchAsync(events: List<E>, publishedAt: DateTime) = Unit
    }
}
