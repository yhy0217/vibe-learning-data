package com.faire.core.event

import com.faire.core.env.AwsRegion
import com.faire.core.env.ServiceName
import com.faire.core.logging.proto.ProductArea
import com.faire.priority.Priority
import com.google.inject.TypeLiteral

/**
 * Installs a [consumerTypeLiteral] event consumer binding and sets up required mappings. This module can only be used
 * with [SingleEventConsumer] implementations.
 *
 * @see BatchEventConsumerModule
 * @see SingleEventConsumer
 */
class SingleEventConsumerModule<C : SingleEventConsumer<*>> private constructor(
    consumerTypeLiteral: TypeLiteral<C>,
    batchSize: Int,
    multiRegionStrategy: MultiRegionStrategy?,
    eventConsumptionStrategy: EventConsumptionStrategy,
    priority: Priority?,
    productArea: ProductArea?,
    serviceName: ServiceName?,
    awsRegion: AwsRegion?,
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
    consumerIdOverride = consumerId,
) {
    override fun configureOther() {
        val handlersBinder = mapBinderForStreamName<SingleEventConsumer<*>>(binder())

        val eventConsumerProvider = getEventConsumerProvider<SingleEventConsumer<*>>()
        handlersBinder.addBinding(streamName).toInstance(eventConsumerProvider)

        bindProviderForEventConfigs(eventConsumerProvider)
    }

    companion object {
        inline fun <reified C : SingleEventConsumer<*>> create(
            batchSize: Int = BatchEventConsumerModule.DEFAULT_BATCH_SIZE,
            // Note: [multiRegionStrategy] is not supported in tests.
            multiRegionStrategy: MultiRegionStrategy? = null,
            eventConsumptionStrategy: EventConsumptionStrategy = EventConsumptionStrategy.PER_SERVICE,
            priority: Priority? = null,
            productArea: ProductArea? = null,
            serviceName: ServiceName? = null,
            awsRegion: AwsRegion? = null,
            consumerId: EventConsumerId? = null,
        ): SingleEventConsumerModule<C> = create(
            consumerTypeLiteral = object : TypeLiteral<C>() {},
            batchSize = batchSize,
            multiRegionStrategy = multiRegionStrategy,
            eventConsumptionStrategy = eventConsumptionStrategy,
            priority = priority,
            productArea = productArea,
            serviceName = serviceName,
            awsRegion = awsRegion,
            consumerId = consumerId,
        )

        fun <C : SingleEventConsumer<*>> create(
            consumerTypeLiteral: TypeLiteral<C>,
            batchSize: Int = BatchEventConsumerModule.DEFAULT_BATCH_SIZE,
            // Note: [multiRegionStrategy] is not supported in tests.
            multiRegionStrategy: MultiRegionStrategy? = null,
            eventConsumptionStrategy: EventConsumptionStrategy = EventConsumptionStrategy.PER_SERVICE,
            priority: Priority? = null,
            productArea: ProductArea? = null,
            serviceName: ServiceName? = null,
            awsRegion: AwsRegion? = null,
            consumerId: EventConsumerId? = null,
        ): SingleEventConsumerModule<C> {
            return SingleEventConsumerModule(
                consumerTypeLiteral = consumerTypeLiteral,
                batchSize = batchSize,
                multiRegionStrategy = multiRegionStrategy,
                eventConsumptionStrategy = eventConsumptionStrategy,
                priority = priority,
                productArea = productArea,
                serviceName = serviceName,
                awsRegion = awsRegion,
                consumerId = consumerId,
            )
        }
    }
}
