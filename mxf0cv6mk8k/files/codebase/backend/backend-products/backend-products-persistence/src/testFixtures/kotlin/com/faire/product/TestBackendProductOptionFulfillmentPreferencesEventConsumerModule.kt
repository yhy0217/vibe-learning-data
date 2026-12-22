package com.faire.product

import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.replication.ReplicatedEntityWriteEnforcerModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.product.fulfillment.BackendProductOptionFulfillmentPreferencesEventConsumer

object TestBackendProductOptionFulfillmentPreferencesEventConsumerModule : KAbstractModule() {
    override fun configure() {
        install(ReplicatedEntityWriteEnforcerModule)
        install(BatchEventConsumerModule.create<BackendProductOptionFulfillmentPreferencesEventConsumer>())
    }
}
