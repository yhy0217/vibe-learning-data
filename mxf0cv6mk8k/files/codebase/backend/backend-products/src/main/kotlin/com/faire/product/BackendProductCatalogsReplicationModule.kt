package com.faire.product

import com.faire.catalogs.replication.CatalogsReplicationServicesModule
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.misk.inject.KAbstractModule

object BackendProductCatalogsReplicationModule : KAbstractModule() {
    override fun configure() {
        install(CatalogsReplicationServicesModule)

        bind<BackendProductOptionReplicationEventConsumer>().to<BackendProductOptionEventConsumer>()
        install(BatchEventConsumerModule.create<BackendProductOptionEventConsumer>(batchSize = 50))

        install(BackendProductReplicationModule)
    }
}
