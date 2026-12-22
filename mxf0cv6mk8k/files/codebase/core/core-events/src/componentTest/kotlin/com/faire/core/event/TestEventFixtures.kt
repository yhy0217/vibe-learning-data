package com.faire.core.event

import com.faire.core.event.TestEventConsumer.Companion.TEST_EVENT_STREAM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.google.inject.Module
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton

@EventStreamName(TEST_EVENT_STREAM)
internal data class TestEvent(val shardingKey: String, val id: String) : Event {
    constructor(id: String) : this(TEST_EVENT_STREAM, id)
    constructor(shardingKey: Int, id: String) : this(shardingKey.toString(), id)

    override fun shardingKey(): String = shardingKey
}

@EventStreamName("test-external-event")
@ExternalEventStream
internal data class TestExternalEvent(
    val id: String,
    val publisher: String? = null,
    val publisherRegion: String? = null,
) : PublisherAwareExternalEvent {
    override fun shardingKey(): String = "test-external-event"
    override fun publisher(): String? = publisher
    override fun publisherRegion(): String? = publisherRegion
}

@DefaultMultiRegionStrategy(MultiRegionStrategy.CONSUME_IN_SAME_REGION)
internal abstract class TestEventConsumer<E : Event> : SingleEventConsumer<E>, BatchEventConsumer<E> {
    val consumedSingleEvents: MutableList<E> = mutableListOf()
    val consumedBatchEvents: MutableList<List<E>> = mutableListOf()
    var failNext = false
    var codeToRun: (() -> Unit)? = null

    val consumes: Int
        get() = consumedSingleEvents.size + consumedBatchEvents.sumOf { it.size }

    @EndpointPriority(Priority.CRITICAL)
    override fun consume(event: E) {
        maybeFail()
        codeToRun?.invoke()
        consumedSingleEvents.add(event)
    }

    override fun consumeBatch(events: List<E>) {
        maybeFail()
        codeToRun?.invoke()
        consumedBatchEvents.add(events)
    }

    private fun maybeFail() {
        if (failNext) {
            failNext = false
            throw RuntimeException("simulating failure")
        }
    }

    fun clear() {
        consumedSingleEvents.clear()
        consumedBatchEvents.clear()
    }

    companion object {
        const val TEST_EVENT_STREAM = "test-event"
        val TEST_EVENT_STREAM_NAME = StreamName(TEST_EVENT_STREAM)
    }
}

@Singleton
@TagProductArea(ProductArea.TEST)
internal class AllRegionsEventConsumer @Inject constructor() : TestEventConsumer<TestEvent>()

@Singleton
@TagProductArea(ProductArea.TEST)
internal class SameRegionEventConsumer @Inject constructor() : TestEventConsumer<TestEvent>()

@Singleton
@TagProductArea(ProductArea.TEST)
internal class PrimaryRegionEventConsumer @Inject constructor() : TestEventConsumer<TestEvent>()

@Singleton
@TagProductArea(ProductArea.TEST)
internal class OtherRegionsEventConsumer @Inject constructor() : TestEventConsumer<TestEvent>()

@Singleton
@TagProductArea(ProductArea.TEST)
internal class SameRegionExternalEventConsumer @Inject constructor() : TestEventConsumer<TestExternalEvent>()

@Singleton
@TagProductArea(ProductArea.TEST)
internal class EventConsumerWithDefaultMultiRegionStrategy @Inject constructor() : TestEventConsumer<TestEvent>()

@Singleton
@TagProductArea(ProductArea.TEST)
internal class CollapsingTestEventConsumer @Inject constructor() : CollapsingBatchEventConsumer<TestEvent>() {
    val consumedBatchEvents: MutableList<List<TestEvent>> = mutableListOf()
    var collapseHandler: (List<TestEvent>) -> List<TestEvent> = { events -> events.distinctBy { it.id } }
    var failCollapse = false
    var failConsume = false

    override fun collapse(events: List<TestEvent>): List<TestEvent> {
        if (failCollapse) {
            failCollapse = false
            throw RuntimeException("simulating collapse failure")
        }
        return collapseHandler(events)
    }

    override fun consumeCollapsed(events: List<TestEvent>) {
        if (failConsume) {
            failConsume = false
            throw RuntimeException("simulating consume failure")
        }
        consumedBatchEvents.add(events)
    }

    fun clear() {
        consumedBatchEvents.clear()
        collapseHandler = { events -> events.distinctBy { it.id } }
        failCollapse = false
        failConsume = false
    }
}

internal object CollapsingTestEventConsumerModule : Module by BatchEventConsumerModule.create<CollapsingTestEventConsumer>(
    multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_ALL_REGIONS,
    priority = Priority.CRITICAL,
)

internal object MultiRegionTestEventConsumersModule : Module by Modules.combine(
    SingleEventConsumerModule.create<AllRegionsEventConsumer>(
        multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_ALL_REGIONS,
    ),
    SingleEventConsumerModule.create<SameRegionEventConsumer>(
        multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_SAME_REGION,
    ),
    SingleEventConsumerModule.create<PrimaryRegionEventConsumer>(
        multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
    ),
    SingleEventConsumerModule.create<OtherRegionsEventConsumer>(
        multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_OTHER_REGIONS,
    ),
    SingleEventConsumerModule.create<SameRegionExternalEventConsumer>(
        multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_SAME_REGION,
    ),
    SingleEventConsumerModule.create<EventConsumerWithDefaultMultiRegionStrategy>(),
    BatchEventConsumerModule.create<AllRegionsEventConsumer>(
        multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_ALL_REGIONS,
    ),
    BatchEventConsumerModule.create<SameRegionEventConsumer>(
        multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_SAME_REGION,
    ),
    BatchEventConsumerModule.create<PrimaryRegionEventConsumer>(
        multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
    ),
    BatchEventConsumerModule.create<OtherRegionsEventConsumer>(
        multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_OTHER_REGIONS,
    ),
    BatchEventConsumerModule.create<SameRegionExternalEventConsumer>(
        multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_SAME_REGION,
    ),
    BatchEventConsumerModule.create<EventConsumerWithDefaultMultiRegionStrategy>(),
)
