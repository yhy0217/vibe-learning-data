package com.faire.shipping.persistence

import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.MultiRegionStrategy
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.shipments.event_consumers.ShippingProductBatchReplicatedEntityEventConsumer
import com.faire.shipments.event_consumers.ShippingProductOptionBatchReplicatedEntityEventConsumer
import com.faire.shipments.event_consumers.ShippingProductOptionFulfillmentPreferencesBatchReplicatedEntityEventConsumer

private const val PRODUCT_REPLICATION_CONSUMER_BATCH_SIZE = 100

/**
 * Binds the CRDB-only FBF product replica event consumers.
 */
internal object ShippingProductReplicationModule : KAbstractModule() {
    override fun configure() {
        install(
            BatchEventConsumerModule.create<ShippingProductBatchReplicatedEntityEventConsumer>(
                batchSize = PRODUCT_REPLICATION_CONSUMER_BATCH_SIZE,
                multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
                productArea = ProductArea.FULFILLED_BY_FAIRE,
            ),
        )
        install(
            BatchEventConsumerModule.create<ShippingProductOptionBatchReplicatedEntityEventConsumer>(
                batchSize = PRODUCT_REPLICATION_CONSUMER_BATCH_SIZE,
                multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
                productArea = ProductArea.FULFILLED_BY_FAIRE,
            ),
        )
        install(
            BatchEventConsumerModule.create<
                ShippingProductOptionFulfillmentPreferencesBatchReplicatedEntityEventConsumer,
                >(
                batchSize = PRODUCT_REPLICATION_CONSUMER_BATCH_SIZE,
                multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
                productArea = ProductArea.FULFILLED_BY_FAIRE,
            ),
        )
    }
}
