package com.faire.shop_integration.faire.brand

import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.products.inventory.InventoryQuantityAdaptersModule

internal object TestProductOptionEventConsumingModule : KAbstractModule() {
    override fun configure() {
        install(BatchEventConsumerModule.create<TestAvailableInventoryChangeEventConsumer>())

        install(InventoryQuantityAdaptersModule)
    }
}
