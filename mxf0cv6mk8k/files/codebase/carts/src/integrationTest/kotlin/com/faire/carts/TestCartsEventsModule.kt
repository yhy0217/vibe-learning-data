package com.faire.carts

import com.faire.catalogs.products.inventory.InventoryServiceEventNoopModule
import com.faire.core.event.NoopEventConsumer.Companion.NoopConsumerModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.images.ImageEvent

object TestCartsEventsModule : KAbstractModule() {
    override fun configure() {
        install(NoopConsumerModule<ImageEvent>())
        install(InventoryServiceEventNoopModule)
    }
}
