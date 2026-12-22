package com.faire.catalogs.products.search

import com.faire.catalogs.products.search.indexer.IndexedProductIndexerModule
import com.faire.catalogs.products.search.indexer.TestBrandProductSearchIndexRefresherModule
import com.faire.catalogs.products.search.listeners.BrandProductSearchEventListenersModule
import com.faire.catalogs.products.search.query.service.CatalogsBrandProductsKeysetSearcher
import com.faire.catalogs.products.search.query.service.CatalogsBrandProductsSearchServiceShadowDataLoader
import com.faire.catalogs.products.service.BrandProductsSearchService
import com.faire.catalogs.products.service.CatalogsBrandProductsSearchServiceDataLoader
import com.faire.core.misk.inject.KAbstractModule

object TestCatalogsElasticsearchSearchModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsElasticsearchModule)
        bind<BrandProductsSearchService.DataLoader>().to<CatalogsBrandProductsSearchServiceDataLoader>()
        bind<BrandProductsSearchService.SearchDataLoader>().to<CatalogsBrandProductsSearchServiceShadowDataLoader>()
        bind<BrandProductsSearchService.KeysetSearchDataLoader>().to<CatalogsBrandProductsKeysetSearcher>()
        install(CatalogsBrandProductsSearchServiceShadowTestModule)
        install(IndexedProductIndexerModule)
        install(TestBrandProductSearchIndexRefresherModule)
        install(BrandProductSearchEventListenersModule)
    }
}
