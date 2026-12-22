package com.faire.product

import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.misk.inject.KAbstractModule

object BackendProductReplicationModule : KAbstractModule() {
    override fun configure() {
        bind<BackendProductReplicationEventConsumer>().to<BackendProductEventConsumer>()
        install(BatchEventConsumerModule.create<BackendProductEventConsumer>(batchSize = 20))
    }
}
