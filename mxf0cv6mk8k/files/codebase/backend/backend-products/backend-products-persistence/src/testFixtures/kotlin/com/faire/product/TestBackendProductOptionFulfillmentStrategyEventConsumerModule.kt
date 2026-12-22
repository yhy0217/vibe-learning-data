package com.faire.product

import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.replication.ReplicatedEntityWriteEnforcerModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.product.fulfillment.BackendProductOptionFulfillmentStrategyEventConsumer

object TestBackendProductOptionFulfillmentStrategyEventConsumerModule : KAbstractModule() {
    override fun configure() {
        install(ReplicatedEntityWriteEnforcerModule)
        install(BatchEventConsumerModule.create<BackendProductOptionFulfillmentStrategyEventConsumer>())
    }
}
