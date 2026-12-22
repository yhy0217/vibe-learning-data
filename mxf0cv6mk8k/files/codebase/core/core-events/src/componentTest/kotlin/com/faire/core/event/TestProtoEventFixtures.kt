package com.faire.core.event

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.inject.Module
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton

@EventStreamName("test-proto-event")
internal data class TestProtoEvent(
    override val proto: TestEventProtoPayload,
) : ProtoEvent<TestEventProtoPayload> {
    override fun shardingKey(): String = proto.eventId ?: "test-proto-event"
}

@Singleton
@TagProductArea(ProductArea.TEST)
internal class TestProtoEventConsumer @Inject constructor() : TestEventConsumer<TestProtoEvent>()

internal object MultiRegionProtoTestEventConsumersModule : Module by Modules.combine(
    SingleEventConsumerModule.create<TestProtoEventConsumer>(
        multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_SAME_REGION,
    ),
    BatchEventConsumerModule.create<TestProtoEventConsumer>(
        multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_SAME_REGION,
    ),
)
