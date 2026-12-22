package com.faire.product

import com.faire.catalogs.replication.EnsureInventoryLocationReplicationFromCatalogsService
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.replication.ReplicatedEntityWriteEnforcerModule
import com.faire.core.misk.inject.KAbstractModule
import io.mockk.mockk

/**
 * Installs [BackendProductEventConsumer] and [BackendProductOptionEventConsumer] for component
 * tests that seed products/options via [com.faire.core.event.ServiceEventFixture].
 */
object TestBackendProductEventConsumerModule : KAbstractModule() {
    override fun configure() {
        install(ReplicatedEntityWriteEnforcerModule)
        install(BatchEventConsumerModule.create<BackendProductEventConsumer>())
        install(BatchEventConsumerModule.create<BackendProductOptionEventConsumer>())
        bind<BackendProductReplicationEventConsumer>().to<BackendProductEventConsumer>()
        bind<BackendProductOptionReplicationEventConsumer>().to<BackendProductOptionEventConsumer>()
        bind<ForceProductReplicationForDataReplicationHelper>().toInstance(mockk(relaxed = true))
        bind<EnsureInventoryLocationReplicationFromCatalogsService>().toInstance(mockk(relaxed = true))
    }
}
