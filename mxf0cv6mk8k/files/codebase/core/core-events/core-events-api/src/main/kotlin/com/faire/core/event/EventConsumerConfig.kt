package com.faire.core.event

import com.faire.core.logging.proto.ProductArea
import com.faire.priority.Priority

/**
 * Provides configuration for an event consumer.
 */
data class EventConsumerConfig(
    val streamName: StreamName,
    val eventClass: Class<out Event>,
    val consumerId: EventConsumerId?,
    val encoding: EventEncoding = EventEncoding.JSON,
    val isExternalEventStream: Boolean,
    val batchSize: Int? = null,
    private val overrideMultiRegionStrategy: MultiRegionStrategy? = null,
    val eventConsumptionStrategy: EventConsumptionStrategy = EventConsumptionStrategy.PER_SERVICE,
    val priority: Priority,
    /**
     * The product area tagged on the registered consumer.
     */
    val productArea: ProductArea,
    /**
     * Kafka cluster this stream's consumers should subscribe on. Defaults to [KafkaCluster.DEFAULT].
     * Set via [KafkaClusterTarget] on the event class.
     */
    val kafkaCluster: KafkaCluster = KafkaCluster.DEFAULT,
    val backfillChunkSplitPolicy: BackfillChunkSplitPolicy = BackfillChunkSplitPolicy.SPLIT,
) {
    val multiRegionStrategy: MultiRegionStrategy = overrideMultiRegionStrategy
        ?: MultiRegionStrategy.CONSUME_IN_ALL_REGIONS
}
