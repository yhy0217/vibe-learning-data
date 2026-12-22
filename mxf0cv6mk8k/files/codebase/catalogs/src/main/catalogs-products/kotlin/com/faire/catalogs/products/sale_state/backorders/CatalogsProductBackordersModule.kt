package com.faire.catalogs.products.sale_state.backorders

import com.faire.catalogs.products.sale_state.backorders.events.BackorderProductOptionsEventConsumer
import com.faire.catalogs.products.sale_state.backorders.events.DiscontinueProductOptionsEventConsumer
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule

@TagProductArea(ProductArea.RETAILER_BACKORDERS)
internal object CatalogsProductBackordersModule : KAbstractModule() {
    override fun configure() {
        install(BatchEventConsumerModule.create<BackorderProductOptionsEventConsumer>())
        install(BatchEventConsumerModule.create<DiscontinueProductOptionsEventConsumer>())
    }
}
