package com.faire.product

import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.replication.ReplicatedEntityWriteEnforcerModule
import com.faire.core.misk.inject.KAbstractModule

object TestBackendProductGeoRestrictionEventConsumerModule : KAbstractModule() {
    override fun configure() {
        install(ReplicatedEntityWriteEnforcerModule)
        install(BatchEventConsumerModule.create<BackendProductGeoRestrictionEventConsumer>())
    }
}
