package com.faire.core.event

import com.faire.core.env.AwsRegion
import com.faire.core.env.ServiceName
import com.faire.core.logging.proto.ProductArea
import com.faire.priority.Priority
import com.google.inject.TypeLiteral

/**
 * Installs a [consumerTypeLiteral] event consumer binding and sets up required mappings. This module can only be used
 * with [BatchEventConsumer] implementations.
 *
 * @see SingleEventConsumerModule
 * @see BatchEventConsumer
 */
class BatchEventConsumerModule<C : BatchEventConsumer<*>> private constructor(
    consumerTypeLiteral: TypeLiteral<C>,
    batchSize: Int,
    multiRegionStrategy: MultiRegionStrategy?,
    eventConsumptionStrategy: EventConsumptionStrategy,
    priority: Priority?,
    productArea: ProductArea?,
    serviceName: ServiceName?,
    awsRegion: AwsRegion?,
    backfillChunkSplitPolicy: BackfillChunkSplitPolicy?,
    consumerId: EventConsumerId?,
) : BaseEventConsumerModule<C>(
    consumerTypeLiteral = consumerTypeLiteral,
    batchSize = batchSize,
    multiRegionStrategy = multiRegionStrategy,
    eventConsumptionStrategy = eventConsumptionStrategy,
    priority = priority,
    productArea = productArea,
    serviceName = serviceName,
    awsRegion = awsRegion,
    backfillChunkSplitPolicy = backfillChunkSplitPolicy,
    consumerIdOverride = consumerId,
) {
    override fun configureOther() {
        val eventConsumerProvider = getEventConsumerProvider<BatchEventConsumer<*>>()

        val handlersBinder = mapBinderForStreamName<BatchEventConsumer<*>>(binder())
        handlersBinder.addBinding(streamName).toInstance(eventConsumerProvider)

        bindProviderForEventConfigs(eventConsumerProvider)
    }

    companion object {
        const val DEFAULT_BATCH_SIZE = 500

        inline fun <reified C : BatchEventConsumer<*>> create(
            batchSize: Int = DEFAULT_BATCH_SIZE,
            multiRegionStrategy: MultiRegionStrategy? = null,
            eventConsumptionStrategy: EventConsumptionStrategy = EventConsumptionStrategy.PER_SERVICE,
            priority: Priority? = null,
            productArea: ProductArea? = null,
            serviceName: ServiceName? = null,
            awsRegion: AwsRegion? = null,
            backfillChunkSplitPolicy: BackfillChunkSplitPolicy? = null,
            consumerId: EventConsumerId? = null,
        ): BatchEventConsumerModule<C> = create(
            consumerTypeLiteral = object : TypeLiteral<C>() {},
            batchSize = batchSize,
            multiRegionStrategy = multiRegionStrategy,
            eventConsumptionStrategy = eventConsumptionStrategy,
            priority = priority,
            productArea = productArea,
            serviceName = serviceName,
            awsRegion = awsRegion,
            backfillChunkSplitPolicy = backfillChunkSplitPolicy,
            consumerId = consumerId,
        )

        fun <C : BatchEventConsumer<*>> create(
            consumerTypeLiteral: TypeLiteral<C>,
            batchSize: Int = DEFAULT_BATCH_SIZE,
            multiRegionStrategy: MultiRegionStrategy? = null,
            eventConsumptionStrategy: EventConsumptionStrategy = EventConsumptionStrategy.PER_SERVICE,
            priority: Priority? = null,
            productArea: ProductArea? = null,
            serviceName: ServiceName? = null,
            awsRegion: AwsRegion? = null,
            backfillChunkSplitPolicy: BackfillChunkSplitPolicy? = null,
            consumerId: EventConsumerId? = null,
        ): BatchEventConsumerModule<C> {
            return BatchEventConsumerModule(
                consumerTypeLiteral = consumerTypeLiteral,
                batchSize = batchSize,
                multiRegionStrategy = multiRegionStrategy,
                eventConsumptionStrategy = eventConsumptionStrategy,
                priority = priority,
                productArea = productArea,
                serviceName = serviceName,
                awsRegion = awsRegion,
                backfillChunkSplitPolicy = backfillChunkSplitPolicy,
                consumerId = consumerId,
            )
        }
    }
}
