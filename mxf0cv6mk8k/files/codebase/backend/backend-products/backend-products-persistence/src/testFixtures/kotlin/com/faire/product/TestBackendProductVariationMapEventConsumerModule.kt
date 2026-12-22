package com.faire.product

import com.faire.catalogs.events.replication.EnsureProductReplicationFromCatalogsService
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.misk.inject.KAbstractModule
import io.mockk.mockk

object TestBackendProductVariationMapEventConsumerModule : KAbstractModule() {
    override fun configure() {
        install(BatchEventConsumerModule.create<BackendProductVariationMapEventConsumer>())
        bind<EnsureProductReplicationFromCatalogsService>().toInstance(mockk(relaxed = true))
    }
}
