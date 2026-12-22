package com.faire.product

import com.faire.core.event.EventPublisherModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.products.tax.ProductTaxProfileEvent

object ProductTaxProfileEventPublisherModule : KAbstractModule() {
    override fun configure() {
        install(EventPublisherModule.create<ProductTaxProfileEvent>())
    }
}
