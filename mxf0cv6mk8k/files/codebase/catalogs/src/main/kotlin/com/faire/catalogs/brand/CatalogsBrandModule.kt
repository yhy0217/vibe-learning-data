package com.faire.catalogs.brand

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.brand.BrandsBatchJobProcessor
import com.faire.catalogs.brand.api.BrandsCache
import com.faire.catalogs.brand.api.ProductApiAuthorizationHelper
import com.faire.catalogs.brand.events.CatalogsBrandCacheReplicationEventConsumer
import com.faire.catalogs.brand.persistence.cache.CatalogsBrandCatalogLocaleKeyProviderDataLoader
import com.faire.catalogs.brand.persistence.cache.RealBrandsCache
import com.faire.catalogs.brand.service.CatalogsBrandTokenFetcher
import com.faire.catalogs.products.service.RealProductApiAuthorizationHelper
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.misk.inject.KAbstractModule

object CatalogsBrandModule : KAbstractModule() {
    override fun configure() {
        bind<BrandsCache>().to<RealBrandsCache>()
        bind<ProductApiAuthorizationHelper>().to<RealProductApiAuthorizationHelper>()
        bind<BrandsBatchJobProcessor.BrandTokenFetcher>().to<CatalogsBrandTokenFetcher>()
        bind<BrandCatalogLocaleKeyProvider.DataLoader>().to<CatalogsBrandCatalogLocaleKeyProviderDataLoader>()

        install(BatchEventConsumerModule.create<CatalogsBrandCacheReplicationEventConsumer>())
    }
}
