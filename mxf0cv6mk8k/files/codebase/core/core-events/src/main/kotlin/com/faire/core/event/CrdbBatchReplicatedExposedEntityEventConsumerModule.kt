package com.faire.core.event

import com.faire.common.TokenType
import com.faire.core.env.AwsRegion
import com.faire.core.env.ServiceName
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.priority.Priority
import com.google.inject.TypeLiteral

/**
 * Installs a [CrdbBatchReplicatedExposedEntityEventConsumer] for the given entity/event types.
 *
 * Prefer this over [BatchEventConsumerModule.create] with [BatchReplicatedExposedEntityEventConsumer]
 * in dual-DB services that need replication writes to go to CRDB via [@CrdbReadWrite][com.faire.persistence.CrdbReadWrite].
 */
object CrdbBatchReplicatedExposedEntityEventConsumerModule {
    inline fun <
        reified T,
        reified E,
        reified TT : TokenType,
        > create(
        batchSize: Int = BatchEventConsumerModule.DEFAULT_BATCH_SIZE,
        multiRegionStrategy: MultiRegionStrategy? = null,
        eventConsumptionStrategy: EventConsumptionStrategy = EventConsumptionStrategy.PER_SERVICE,
        priority: Priority? = null,
        productArea: ProductArea? = null,
        serviceName: ServiceName? = null,
        awsRegion: AwsRegion? = null,
        consumerId: EventConsumerId? = null,
    ): BatchEventConsumerModule<CrdbBatchReplicatedExposedEntityEventConsumer<T, E, TT>>
        where E : VersionedEntityEvent,
              E : ExposedEntityEvent<TT>,
              T : DbReplicatedEntity<E>,
              T : DbExposedEntity<TT> {
        return create(
            consumerTypeLiteral = object : TypeLiteral<CrdbBatchReplicatedExposedEntityEventConsumer<T, E, TT>>() {},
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

    fun <T, E, TT : TokenType> create(
        consumerTypeLiteral: TypeLiteral<CrdbBatchReplicatedExposedEntityEventConsumer<T, E, TT>>,
        batchSize: Int = BatchEventConsumerModule.DEFAULT_BATCH_SIZE,
        multiRegionStrategy: MultiRegionStrategy? = null,
        eventConsumptionStrategy: EventConsumptionStrategy = EventConsumptionStrategy.PER_SERVICE,
        priority: Priority? = null,
        productArea: ProductArea? = null,
        serviceName: ServiceName? = null,
        awsRegion: AwsRegion? = null,
        consumerId: EventConsumerId? = null,
    ): BatchEventConsumerModule<CrdbBatchReplicatedExposedEntityEventConsumer<T, E, TT>>
        where E : VersionedEntityEvent,
              E : ExposedEntityEvent<TT>,
              T : DbReplicatedEntity<E>,
              T : DbExposedEntity<TT> {
        return BatchEventConsumerModule.create(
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
