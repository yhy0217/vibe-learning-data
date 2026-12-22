package com.faire.product

import com.faire.core.event.SingleEventConsumerModule
import com.faire.core.misk.inject.KAbstractModule

object ProductLifecycleStateChangeConsumerModule : KAbstractModule() {
    override fun configure() {
        install(SingleEventConsumerModule.create<ProductLifecycleStateChangeEventConsumer>())
    }
}
