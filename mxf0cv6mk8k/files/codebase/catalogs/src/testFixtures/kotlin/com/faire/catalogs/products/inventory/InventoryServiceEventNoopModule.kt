package com.faire.catalogs.products.inventory

import com.faire.core.event.NoopEventConsumer.Companion.NoopConsumerModule
import com.faire.core.misk.inject.KAbstractModule

object InventoryServiceEventNoopModule : KAbstractModule() {
    override fun configure() {
        install(NoopConsumerModule<InventoryLocationEvent>())
        install(NoopConsumerModule<LocationOnHandInventoryChangeEvent>())
        install(NoopConsumerModule<LocationCommittedInventoryChangeEvent>())
        install(NoopConsumerModule<LocationAvailableInventoryChangeEvent>())
    }
}
