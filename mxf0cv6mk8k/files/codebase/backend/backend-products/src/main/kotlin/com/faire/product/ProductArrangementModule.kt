package com.faire.product

import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.misk.inject.KAbstractModule

object ProductArrangementModule : KAbstractModule() {
    override fun configure() {
        install(ProductArrangementManagerModule)
        install(BatchEventConsumerModule.create<ProductCreationSetNewProductPositionEventConsumer>())
    }
}
