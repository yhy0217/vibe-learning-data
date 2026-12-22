package com.faire.catalogs.inventory

import com.faire.catalogs.brand.inventory.service.RealProductInventoryManager
import com.faire.catalogs.inventory.api.BrandManagedInventoryLocationReader
import com.faire.catalogs.inventory.api.CombinedInventoryQuantityReader
import com.faire.catalogs.inventory.api.InventoryLocationReader
import com.faire.catalogs.inventory.api.InventoryQuantitiesByLocationReader
import com.faire.catalogs.inventory.api.InventoryQuantityReader
import com.faire.catalogs.inventory.api.OnHandProductInventoryService
import com.faire.catalogs.inventory.api.ProductInventoryManager
import com.faire.catalogs.inventory.client.service.LocalInventoryServiceClient
import com.faire.catalogs.inventory.endpoint.CatalogsInventoryFetcherModule
import com.faire.catalogs.inventory.endpoint.InventoryActionsModule
import com.faire.catalogs.inventory.endpoint.RealProductOptionAvailableInventoryFetcher
import com.faire.catalogs.inventory.events.CatalogsBrandShippingOriginEventConsumer
import com.faire.catalogs.inventory.events.RecomputeProductOptionStateAvailableInventoryChangeEventConsumer
import com.faire.catalogs.inventory.service.CatalogsOnHandProductInventoryService
import com.faire.catalogs.inventory.service.CatalogsProductOptionAvailableInventoryFetcherDataLoader
import com.faire.catalogs.inventory.service.InventoryServiceRouter
import com.faire.catalogs.inventory.service.LocationInventoryDataManipulator
import com.faire.catalogs.inventory.service.RealBrandManagedInventoryLocationReader
import com.faire.catalogs.inventory.service.RealCombinedInventoryQuantityReader
import com.faire.catalogs.inventory.service.RealInventoryLocationReader
import com.faire.catalogs.inventory.signals.service.InventorySignalComputationService
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.catalogs.products.inventory.InventoryServiceClientDetailsModule
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.products.inventory.CoreProductInventoryIdempotenceModule
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher

object CatalogsInventoryModule : KAbstractModule() {
    override fun configure() {
        bind<InventoryServiceClient>().to<LocalInventoryServiceClient>()
        bind<InventoryServiceRouter>().to<LocationInventoryDataManipulator>()
        bind<InventoryQuantityReader>().to<LocationInventoryDataManipulator>()
        bind<InventoryQuantitiesByLocationReader>().to<LocationInventoryDataManipulator>()
        bind<CombinedInventoryQuantityReader>().to<RealCombinedInventoryQuantityReader>()
        bind<BrandManagedInventoryLocationReader>().to<RealBrandManagedInventoryLocationReader>()
        bind<InventoryLocationReader>().to<RealInventoryLocationReader>()
        install(InventoryServiceClientDetailsModule)
        install(CoreProductInventoryIdempotenceModule)

        bind<OnHandProductInventoryService>().to<CatalogsOnHandProductInventoryService>()
        bind<ProductOptionAvailableInventoryFetcher.DataLoader>()
            .to<CatalogsProductOptionAvailableInventoryFetcherDataLoader>()

        bind<ProductInventoryManager>().to<RealProductInventoryManager>()
        bind<ProductOptionAvailableInventoryFetcher>().to<RealProductOptionAvailableInventoryFetcher>()

        bind<InventorySignalComputationService>()

        install(InventoryActionsModule)
        install(CatalogsInventoryFetcherModule)

        install(BatchEventConsumerModule.create<RecomputeProductOptionStateAvailableInventoryChangeEventConsumer>())
        install(BatchEventConsumerModule.create<CatalogsBrandShippingOriginEventConsumer>())
        install(SyncInventoryLocationsToDefaultShippingOriginJobModule)
        install(BulkOnHandInventoryUpdateJobModule)
    }
}
