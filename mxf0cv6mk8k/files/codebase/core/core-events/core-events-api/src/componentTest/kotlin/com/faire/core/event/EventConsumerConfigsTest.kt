package com.faire.core.event

import com.faire.api.isInstanceOf
import com.faire.core.inject.getInstance
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.test.asserts.containsExactly
import com.google.inject.Guice
import com.google.inject.Provider
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

// This is a sentinal value, if removing it in the future, choose a different value that is not `ProductArea.EVENTS`
private val NOT_EVENTS_PRODUCT_AREA = ProductArea.PRODUCT_PAGE

@TagProductArea(ProductArea.EVENTS)
internal class EventConsumerConfigsTest {

    private val consumer1Type = typeLiteral<GenericEventConsumer<EventA>>()
    private val consumer2Type = typeLiteral<EventAConsumer>()
    private val consumer3Type = typeLiteral<GenericBatchEventConsumer<EventA>>()

    private val allConsumerTypes = setOf(consumer1Type, consumer2Type, consumer3Type).downCast()

    @Test
    fun `can fetch the right config for generic classes`() {
        val injector = Guice.createInjector(
            SingleEventConsumerModule.create<GenericEventConsumer<EventA>>(
                batchSize = 1,
            ),
            SingleEventConsumerModule.create<GenericEventConsumer<EventB>>(),
            EventEmptyMapBindingsModule,
        )
        val configs = injector.getInstance<EventConsumerConfigs>()

        with(configs.get(typeLiteral<GenericEventConsumer<EventA>>())) {
            assertThat(streamName.streamName).isEqualTo("event-a")
            assertThat(eventClass).isEqualTo(EventA::class.java)
            assertThat(batchSize).isEqualTo(1)
            assertThat(kafkaCluster).isEqualTo(KafkaCluster.DEFAULT)
        }

        with(configs.get(typeLiteral<GenericEventConsumer<EventB>>())) {
            assertThat(streamName.streamName).isEqualTo("event-b")
            assertThat(eventClass).isEqualTo(EventB::class.java)
            assertThat(batchSize).isEqualTo(BatchEventConsumerModule.DEFAULT_BATCH_SIZE)
            assertThat(kafkaCluster).isEqualTo(KafkaCluster.DEFAULT)
        }
    }

    @Test
    fun `kafkaCluster comes from KafkaClusterTarget on the event class`() {
        val injector = Guice.createInjector(
            SingleEventConsumerModule.create<AnalyticsEventConsumer>(),
            EventEmptyMapBindingsModule,
        )
        val configs = injector.getInstance<EventConsumerConfigs>()

        with(configs.get(typeLiteral<AnalyticsEventConsumer>())) {
            assertThat(streamName.streamName).isEqualTo("proto_analytics-event")
            assertThat(kafkaCluster).isEqualTo(KafkaCluster.ANALYTICS)
            assertThat(encoding).isEqualTo(EventEncoding.PROTO)
        }
    }

    @Test
    fun `can fetch the right config when there are multiple consumers with the same config`() {
        val injector = Guice.createInjector(
            SingleEventConsumerModule.create<GenericEventConsumer<EventA>>(),
            SingleEventConsumerModule.create<EventAConsumer>(
                priority = Priority.LOW, // Set to same as tagged value
            ),
            BatchEventConsumerModule.create<GenericBatchEventConsumer<EventA>>(),
            EventEmptyMapBindingsModule,
        )
        val configs = injector.getInstance<EventConsumerConfigs>()

        val allConfigs = configs.getAll(allConsumerTypes)
        assertThat(allConfigs).hasSize(3)
        assertThat(
            allConfigs.map {
                it.consumerId
            },
        ).containsExactlyInAnyOrder(EventConsumerId.of("generic"), EventConsumerId.of("event-a"), EventConsumerId.of("generic-batch"))
    }

    @Test
    fun `getEventClass will throw if there are multiple event classes`() {
        val injector = Guice.createInjector(
            SingleEventConsumerModule.create<GenericEventConsumer<EventA>>(),
            SingleEventConsumerModule.create<EventAConsumer>(),
            SingleEventConsumerModule.create<GenericEventConsumer<EventB>>(),
            EventEmptyMapBindingsModule,
        )
        val configs = injector.getInstance<EventConsumerConfigs>()

        assertThatCode {
            configs.getEventClass(setOf(consumer1Type, consumer2Type).downCast())
        }.doesNotThrowAnyException()

        assertThatThrownBy {
            configs.getEventClass(setOf(consumer1Type, consumer3Type).downCast())
        }.isInstanceOf<IllegalStateException>()
    }

    @Test
    fun `isExternalEventStream will throw if there are multiple isExternalEventStreams`() {
        val injector = Guice.createInjector(
            SingleEventConsumerModule.create<GenericEventConsumer<EventA>>(),
            SingleEventConsumerModule.create<EventAConsumer>(),
            SingleEventConsumerModule.create<GenericEventConsumer<ExternalEvent>>(),
            EventEmptyMapBindingsModule,
        )
        val configs = injector.getInstance<EventConsumerConfigs>()
        assertThatCode {
            configs.isExternalEventStream(setOf(consumer1Type, consumer2Type).downCast())
        }.doesNotThrowAnyException()

        assertThatThrownBy {
            configs.isExternalEventStream(setOf(consumer1Type, consumer3Type).downCast())
        }.isInstanceOf<IllegalStateException>()
    }

    @Test
    fun `getEncoding returns PROTO for ProtoEvent consumers`() {
        val injector = Guice.createInjector(
            SingleEventConsumerModule.create<ProtoEventConsumer>(),
            EventEmptyMapBindingsModule,
        )
        val configs = injector.getInstance<EventConsumerConfigs>()
        val protoConsumerType = typeLiteral<ProtoEventConsumer>()
        val provider = eventConsumerProviderOf<ProtoEventConsumer>()
        val encoding = configs.getEncoding(setOf(provider))

        assertThat(encoding).isEqualTo(EventEncoding.PROTO)
        assertThat(configs.get(protoConsumerType).streamName.streamName).isEqualTo("proto_event-a")
    }

    @Test
    fun `getBatchSize will return the minimum non-null value if there are multiple batch sizes`() {
        val injector = Guice.createInjector(
            SingleEventConsumerModule.create<GenericEventConsumer<EventA>>(
                batchSize = 1,
            ),
            SingleEventConsumerModule.create<EventAConsumer>(
                batchSize = 2,
            ),
            BatchEventConsumerModule.create<GenericBatchEventConsumer<EventA>>(),
            EventEmptyMapBindingsModule,
        )
        val configs = injector.getInstance<EventConsumerConfigs>()
        val batchSize = configs.getBatchSize(allConsumerTypes)

        assertThat(batchSize).isEqualTo(1)
    }

    @Test
    fun `getPriority will return the maximum Priority value if there are multiple defined`() {
        val injector = Guice.createInjector(
            SingleEventConsumerModule.create<GenericEventConsumer<EventA>>(
                priority = Priority.EXTRA_LOW,
            ),
            SingleEventConsumerModule.create<EventAConsumer>(
                priority = Priority.CRITICAL,
            ),
            BatchEventConsumerModule.create<GenericBatchEventConsumer<EventA>>(),
            EventEmptyMapBindingsModule,
        )
        val configs = injector.getInstance<EventConsumerConfigs>()
        val priority = configs.getPriority(allConsumerTypes)

        assertThat(priority).isEqualTo(Priority.CRITICAL)
    }

    @Test
    fun `getPriority returns DEFAULT if none are specified`() {
        val injector = Guice.createInjector(
            SingleEventConsumerModule.create<EventAConsumer>(),
            EventEmptyMapBindingsModule,
        )
        val configs = injector.getInstance<EventConsumerConfigs>()
        val priority = configs.getPriority(setOf(consumer2Type).downCast())

        assertThat(priority).isEqualTo(Priority.DEFAULT)
    }

    @Test
    fun `getCommonProductArea returns most common product area - ignoring EVENTS`() {
        assertThat(NOT_EVENTS_PRODUCT_AREA).isNotEqualTo(ProductArea.EVENTS)

        val injector = Guice.createInjector(
            SingleEventConsumerModule.create<GenericEventConsumer<EventA>>(
                productArea = NOT_EVENTS_PRODUCT_AREA,
            ),
            BatchEventConsumerModule.create<GenericBatchEventConsumer<EventA>>(
                productArea = ProductArea.EVENTS,
            ),
            EventEmptyMapBindingsModule,
        )
        val configs = injector.getInstance<EventConsumerConfigs>()
        val commonProductArea = configs.getMostCommonProductArea(setOf(consumer1Type, consumer3Type).downCast())

        assertThat(commonProductArea).isEqualTo(NOT_EVENTS_PRODUCT_AREA)
    }

    @Test
    fun `getAllProductAreas returns accurate product areas`() {
        assertThat(NOT_EVENTS_PRODUCT_AREA).isNotEqualTo(ProductArea.EVENTS)

        val injector = Guice.createInjector(
            SingleEventConsumerModule.create<GenericEventConsumer<EventA>>(
                productArea = NOT_EVENTS_PRODUCT_AREA,
            ),
            SingleEventConsumerModule.create<EventAConsumer>(
                // TRANSLATIONS is a sentinal value, if removing it in the future, choose a different value that is not
                // `ProductArea.EVENTS`
                productArea = ProductArea.TRANSLATIONS,
            ),
            BatchEventConsumerModule.create<GenericBatchEventConsumer<EventA>>(
                productArea = ProductArea.EVENTS,
            ),
            EventEmptyMapBindingsModule,
        )
        val configs = injector.getInstance<EventConsumerConfigs>()
        val productAreas = configs.getAllProductAreas(allConsumerTypes)

        assertThat(productAreas).containsExactly(
            (consumer1Type as TypeLiteral<EventConsumer<*>>) to NOT_EVENTS_PRODUCT_AREA,
            (consumer2Type as TypeLiteral<EventConsumer<*>>) to ProductArea.TRANSLATIONS,
            (consumer3Type as TypeLiteral<EventConsumer<*>>) to ProductArea.EVENTS,
        )
    }

    @Test
    fun `resolves backfillChunkSplitPolicy with PER_POD, explicit override, inherited annotation, and SPLIT default`() {
        val injector = Guice.createInjector(
            BatchEventConsumerModule.create<GenericBatchEventConsumer<EventA>>(),
            BatchEventConsumerModule.create<PerPodBatchEventConsumer>(
                eventConsumptionStrategy = EventConsumptionStrategy.PER_POD,
                backfillChunkSplitPolicy = BackfillChunkSplitPolicy.SPLIT,
            ),
            BatchEventConsumerModule.create<InheritedDoNotSplitBatchConsumer>(),
            BatchEventConsumerModule.create<OverriddenDoNotSplitBatchConsumer>(
                backfillChunkSplitPolicy = BackfillChunkSplitPolicy.SPLIT,
            ),
            EventEmptyMapBindingsModule,
        )
        val configs = injector.getInstance<EventConsumerConfigs>()

        assertThat(configs.get(typeLiteral<GenericBatchEventConsumer<EventA>>()).backfillChunkSplitPolicy)
            .isEqualTo(BackfillChunkSplitPolicy.SPLIT)
        assertThat(configs.get(typeLiteral<PerPodBatchEventConsumer>()).backfillChunkSplitPolicy)
            .isEqualTo(BackfillChunkSplitPolicy.DO_NOT_SPLIT)
        assertThat(configs.get(typeLiteral<InheritedDoNotSplitBatchConsumer>()).backfillChunkSplitPolicy)
            .isEqualTo(BackfillChunkSplitPolicy.DO_NOT_SPLIT)
        assertThat(configs.get(typeLiteral<OverriddenDoNotSplitBatchConsumer>()).backfillChunkSplitPolicy)
            .isEqualTo(BackfillChunkSplitPolicy.SPLIT)
    }

    @EventStreamName("event-a")
    private class EventA : Event {
        override fun shardingKey(): String = "event-a"
    }

    @EventStreamName("event-b")
    private class EventB : Event {
        override fun shardingKey(): String = "event-b"
    }

    @EventStreamName("external-event")
    @ExternalEventStream
    private class ExternalEvent : Event {
        override fun shardingKey(): String = "external-event"
    }

    @TagProductArea(ProductArea.EVENTS)
    @EndpointPriority(Priority.LOW)
    @Singleton
    private open class GenericEventConsumer<T : Event> @Inject constructor() : SingleEventConsumer<T> {
        override fun consume(event: T) = Unit
    }

    @TagProductArea(ProductArea.EVENTS)
    @Singleton
    private class EventAConsumer @Inject constructor() : GenericEventConsumer<EventA>()

    @TagProductArea(ProductArea.EVENTS)
    @Singleton
    private class ProtoEventConsumer @Inject constructor() : SingleEventConsumer<ProtoBackedEvent> {
        override fun consume(event: ProtoBackedEvent) = Unit
    }

    @EventStreamName("event-a")
    private data class ProtoBackedEvent(
        override val proto: TestEventProtoPayload,
    ) : ProtoEvent<TestEventProtoPayload> {
        override fun shardingKey(): String = "event-a"
    }

    @EventStreamName("analytics-event")
    @KafkaClusterTarget(KafkaCluster.ANALYTICS)
    private data class AnalyticsEvent(
        override val proto: TestEventProtoPayload,
    ) : ProtoEvent<TestEventProtoPayload> {
        override fun shardingKey(): String = "analytics-event"
    }

    @TagProductArea(ProductArea.EVENTS)
    @Singleton
    private class AnalyticsEventConsumer @Inject constructor() : SingleEventConsumer<AnalyticsEvent> {
        override fun consume(event: AnalyticsEvent) = Unit
    }

    @TagProductArea(ProductArea.EVENTS)
    @Singleton
    private class GenericBatchEventConsumer<T : Event> @Inject constructor() : BatchEventConsumer<T> {
        @EndpointPriority(Priority.LOW)
        override fun consumeBatch(events: List<T>) = Unit
    }

    @TagProductArea(ProductArea.EVENTS)
    @Singleton
    private class PerPodBatchEventConsumer @Inject constructor() : BatchEventConsumer<EventA> {
        override fun consumeBatch(events: List<EventA>) = Unit
    }

    @DefaultBackfillChunkSplitPolicy(BackfillChunkSplitPolicy.DO_NOT_SPLIT, reason = "test base opt-out")
    @TagProductArea(ProductArea.EVENTS)
    private open class DoNotSplitBatchBaseConsumer : BatchEventConsumer<EventA> {
        override fun consumeBatch(events: List<EventA>) = Unit
    }

    @TagProductArea(ProductArea.EVENTS)
    @Singleton
    private class InheritedDoNotSplitBatchConsumer @Inject constructor() : DoNotSplitBatchBaseConsumer()

    @TagProductArea(ProductArea.EVENTS)
    @Singleton
    private class OverriddenDoNotSplitBatchConsumer @Inject constructor() : DoNotSplitBatchBaseConsumer()
}

private fun Set<TypeLiteral<out EventConsumer<*>>>.downCast(): Set<TypeLiteral<EventConsumer<*>>> = this as Set<TypeLiteral<EventConsumer<*>>>

private inline fun <reified C : EventConsumer<*>> eventConsumerProviderOf(): EventConsumerProvider<EventConsumer<*>> {
    @Suppress("UNCHECKED_CAST")
    return EventConsumerProvider(
        consumerTypeLiteral = typeLiteral<C>() as TypeLiteral<EventConsumer<*>>,
        provider = Provider { error("Provider should not be invoked for config-only assertions.") },
    )
}
