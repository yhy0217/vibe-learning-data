package com.faire.product

import com.faire.core.event.SingleEventConsumerModule
import com.faire.core.misk.inject.KAbstractModule

object TestBackendProductOptionTaxProfileEventConsumerModule : KAbstractModule() {
    override fun configure() {
        install(SingleEventConsumerModule.create<BackendProductOptionTaxProfileEventConsumer>())
    }
}
