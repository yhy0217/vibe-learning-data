package com.faire.shipping.persistence

import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.MultiRegionStrategy
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule

private const val REPLICATION_CONSUMER_BATCH_SIZE = 100

/**
 * Binds the CockroachDB entities that have a primary source of truth in the monolith MySQL database. When adding a
 * new entity to this module, create its counterpart object definition in [ShippingReplicatedTable] rather than
 * binding the entity directly.
 *
 * Installed from [com.faire.shipping.ShippingModule] to bind the CRDB-specific consumers while the shipping service
 * runs against both the monolith MySQL database and shipping CockroachDB database.
 */
internal object ShippingCrdbReplicationModule : KAbstractModule() {
    override fun configure() {
        install(ShippingCrdbReplicationEntitiesModule)

        for (consumer in ShippingReplicatedTable.all.map { it.consumer }) {
            install(
                BatchEventConsumerModule.create(
                    consumerTypeLiteral = consumer.typeLiteral(),
                    batchSize = REPLICATION_CONSUMER_BATCH_SIZE,
                    multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
                    productArea = ProductArea.SHIPPING,
                ),
            )
        }
    }
}
