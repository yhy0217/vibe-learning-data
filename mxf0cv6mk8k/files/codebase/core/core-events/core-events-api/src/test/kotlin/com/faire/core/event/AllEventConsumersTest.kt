package com.faire.core.event

import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val TEST_EVENT_STREAM = "test-event"
private val TEST_EVENT_STREAM_NAME = StreamName(TEST_EVENT_STREAM)

@TagProductArea(ProductArea.EVENTS)
internal class AllEventConsumersTest {

    private val stubEventConsumerConfigs = EventConsumerConfigs(
        mutableMapOf(
            EventConsumerConfig(
                streamName = TEST_EVENT_STREAM_NAME,
                eventClass = TestEvent::class.java,
                consumerId = EventConsumerId.of("test"),
                isExternalEventStream = false,
                eventConsumptionStrategy = EventConsumptionStrategy.PER_SERVICE,
                priority = com.faire.priority.Priority.DEFAULT,
                productArea = ProductArea.EVENTS,
            ) to setOf(),
        ),
    )

    private val allEventConsumers = AllEventConsumers(
        mapOf(
            TEST_EVENT_STREAM_NAME to EventStreamConsumerProviders.of(
                streamName = TEST_EVENT_STREAM_NAME,
                eventConsumerConfigs = stubEventConsumerConfigs,
                singleEventConsumerProviders = setOf(
                    SingleClassAnnotatedConsumer().getProvider(),
                    SingleConsumeAnnotatedConsumer().getProvider(),
                    SingleMissingAnnotatedConsumer().getProvider(),
                    SingleMissingAnnotationUseContractsConsumer().getProvider(),
                    EventConsumerProvider(
                        consumerTypeLiteral =
                        typeLiteral<SingleMissingAnnotationGenericUseContractsConsumer<DbTestReplicatedEntity, TestEvent>>(),
                        provider = { SingleMissingAnnotationGenericUseContractsConsumer() },
                    ),
                ),
                batchEventConsumerProviders = setOf(
                    BatchClassAnnotatedConsumer().getProvider(),
                    BatchConsumeAnnotatedConsumer().getProvider(),
                    BatchMissingAnnotatedConsumer().getProvider(),
                    BatchMissingAnnotationUseContractsConsumer().getProvider(),
                    EventConsumerProvider(
                        consumerTypeLiteral =
                        typeLiteral<BatchMissingAnnotationGenericUseContractsConsumer<DbTestReplicatedEntity, TestEvent>>(),
                        provider = { BatchMissingAnnotationGenericUseContractsConsumer() },
                    ),
                ),
            ),
        ),
        eventConsumerConfigs = stubEventConsumerConfigs,
    )

    @Test
    fun `eventPayloadTypesSequence includes event and wrapper types`() {
        val types = allEventConsumers.eventPayloadTypesSequence().toList()
        assertThat(types).contains(TestEvent::class.java)
        assertThat(types).contains(TestEvent::class.eventWrapperType())
    }

    @Test
    fun `verify getProductAreaForConsumer returns correct product area for batch, single on either class or consume`() {
        assertThat(
            setOf(
                SingleClassAnnotatedConsumer::class,
                SingleConsumeAnnotatedConsumer::class,
                BatchClassAnnotatedConsumer::class,
                BatchConsumeAnnotatedConsumer::class,
            ),
        ).allSatisfy { consumerKlass ->
            assertThat(allEventConsumers.getProductAreaForConsumer(consumerKlass))
                .isEqualTo(ProductArea.EVENTS)
        }
    }

    @Test
    fun `verify getProductAreaForConsumer returns correct product area for replicated consumers`() {
        assertThat(
            setOf(
                SingleMissingAnnotationUseContractsConsumer(),
                SingleMissingAnnotationGenericUseContractsConsumer<DbTestReplicatedEntity, TestEvent>(),
                BatchMissingAnnotationUseContractsConsumer(),
                BatchMissingAnnotationGenericUseContractsConsumer<DbTestReplicatedEntity, TestEvent>(),
            ),
        ).allSatisfy { consumer ->
            assertThat(allEventConsumers.getProductAreaForConsumer(consumer::class))
                .isEqualTo(ProductArea.EVENTS)
        }
    }

    @Test
    fun `verify getProductAreaForConsumer returns EVENTS if a product area can not be found`() {
        assertThat(
            setOf(
                BatchMissingAnnotatedConsumer::class,
                SingleMissingAnnotatedConsumer::class,
            ),
        ).allSatisfy { consumerKlass ->
            assertThat(allEventConsumers.getProductAreaForConsumer(consumerKlass))
                .isEqualTo(ProductArea.EVENTS)
        }
    }

    @EventStreamName(TEST_EVENT_STREAM)
    private data class TestEvent(val id: String, override val version: Long) : VersionedEntityEvent {
        override fun shardingKey(): String = TEST_EVENT_STREAM
    }

    @TagProductArea(ProductArea.EVENTS)
    private class BatchClassAnnotatedConsumer : BatchEventConsumer<TestEvent> {
        override fun consumeBatch(events: List<TestEvent>) {
            // no-op
        }
    }

    private class BatchConsumeAnnotatedConsumer : BatchEventConsumer<TestEvent> {
        @TagProductArea(ProductArea.EVENTS)
        override fun consumeBatch(events: List<TestEvent>) {
            // no-op
        }
    }

    private class BatchMissingAnnotatedConsumer : BatchEventConsumer<TestEvent> {
        override fun consumeBatch(events: List<TestEvent>) {
            // no-op
        }
    }

    private class BatchMissingAnnotationGenericUseContractsConsumer<T : DbReplicatedEntity<E>, E : VersionedEntityEvent> :
        BatchReplicatedEntityEventConsumer<T, E, String>() {
        override fun toEntityKey(event: E): String {
            throw NotImplementedError()
        }

        override fun getEntities(session: ReadSession, entityKeys: Collection<String>): Map<String, T> {
            throw NotImplementedError()
        }
    }

    private class BatchMissingAnnotationUseContractsConsumer :
        BatchReplicatedEntityEventConsumer<DbTestReplicatedEntity, TestEvent, String>() {
        override fun toEntityKey(event: TestEvent): String {
            throw NotImplementedError()
        }

        override fun getEntities(session: ReadSession, entityKeys: Collection<String>): Map<String, DbTestReplicatedEntity> {
            throw NotImplementedError()
        }
    }

    @TagProductArea(ProductArea.EVENTS)
    private class SingleClassAnnotatedConsumer : SingleEventConsumer<TestEvent> {
        override fun consume(event: TestEvent) {
            // no-op
        }
    }

    private class SingleConsumeAnnotatedConsumer : SingleEventConsumer<TestEvent> {
        @TagProductArea(ProductArea.EVENTS)
        override fun consume(event: TestEvent) {
            // no-op
        }
    }

    private class SingleMissingAnnotatedConsumer : SingleEventConsumer<TestEvent> {
        override fun consume(event: TestEvent) {
            // no-op
        }
    }

    private class SingleMissingAnnotationGenericUseContractsConsumer<T : DbReplicatedEntity<E>, E : VersionedEntityEvent> :
        ReplicatedEntityEventConsumer<T, E>() {
        override fun getEntityOrNull(session: ReadSession, event: E): T? {
            throw NotImplementedError()
        }
    }

    private class SingleMissingAnnotationUseContractsConsumer :
        ReplicatedEntityEventConsumer<DbTestReplicatedEntity, TestEvent>() {
        override fun getEntityOrNull(session: ReadSession, event: TestEvent): DbTestReplicatedEntity? {
            throw NotImplementedError()
        }
    }

    @TagProductArea(ProductArea.EVENTS)
    private class DbTestReplicatedEntity : DbReplicatedEntity<TestEvent> {
        override lateinit var id: Id<DbTestReplicatedEntity>

        override var sourceVersion: Long = 0

        override fun initialize(session: WriteSession, event: TestEvent) = Unit
        override fun sync(event: TestEvent) = Unit
    }
}
