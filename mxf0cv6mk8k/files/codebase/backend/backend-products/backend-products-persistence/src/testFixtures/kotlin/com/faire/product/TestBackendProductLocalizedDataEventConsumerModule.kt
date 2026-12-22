package com.faire.product

import com.faire.catalogs.events.replication.EnsureProductReplicationFromCatalogsService
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.misk.inject.KAbstractModule
import io.mockk.mockk

/**
 * Installs [BackendProductLocalizedDataEventConsumer] for component tests that seed product
 * translations via [com.faire.catalogs.products.createProductTranslation].
 *
 * [EnsureProductReplicationFromCatalogsService] is mocked rather than bound to its real
 * implementation ([com.faire.catalogs.replication.RealEnsureProductReplicationFromCatalogsService]):
 * that class is `internal` to the `backend-products` module, and `backend-products` already
 * depends on `backend-products-persistence`, so a testFixtures dependency in the other direction
 * would be circular.
 */
object TestBackendProductLocalizedDataEventConsumerModule : KAbstractModule() {
    override fun configure() {
        install(BatchEventConsumerModule.create<BackendProductLocalizedDataEventConsumer>())
        bind<EnsureProductReplicationFromCatalogsService>().toInstance(mockk(relaxed = true))
    }
}
