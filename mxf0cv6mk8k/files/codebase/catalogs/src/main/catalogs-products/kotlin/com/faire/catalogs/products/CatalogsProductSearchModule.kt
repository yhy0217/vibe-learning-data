package com.faire.catalogs.products

import com.faire.catalogs.post_transaction_work.PostTransactionWorkQueueModule
import com.faire.catalogs.products.search.indexer.BrandProductSearchIndexRefresher
import com.faire.catalogs.products.search.indexer.IndexedProductIndexerModule
import com.faire.catalogs.products.search.indexer.service.BrandProductSearchIndexWorkQueue
import com.faire.catalogs.products.search.indexer.service.BrandProductSyncSearchIndexRefresher
import com.faire.catalogs.products.search.indexer.service.CatalogsBrandProductSearchIndexRefresher
import com.faire.catalogs.products.search.listeners.BrandProductSearchEventListenersModule
import com.faire.catalogs.products.search.query.CatalogsBrandProductSearchShadowReadModule
import com.faire.catalogs.products.search.query.service.CatalogsBrandProductsKeysetSearcher
import com.faire.catalogs.products.search.query.service.CatalogsBrandProductsSearchServiceShadowDataLoader
import com.faire.catalogs.products.service.BrandProductsSearchService
import com.faire.catalogs.products.service.CatalogsBrandProductsSearchServiceDataLoader
import com.faire.core.misk.inject.KAbstractModule

object CatalogsProductSearchModule : KAbstractModule() {
    override fun configure() {
        bind<BrandProductsSearchService.DataLoader>().to<CatalogsBrandProductsSearchServiceDataLoader>()
        bind<BrandProductsSearchService.SearchDataLoader>().to<CatalogsBrandProductsSearchServiceShadowDataLoader>()
        bind<BrandProductsSearchService.KeysetSearchDataLoader>().to<CatalogsBrandProductsKeysetSearcher>()
        install(CatalogsBrandProductSearchShadowReadModule)
        bind<BrandProductSearchIndexRefresher>().to<CatalogsBrandProductSearchIndexRefresher>()
        bind<BrandProductSyncSearchIndexRefresher>().to<CatalogsBrandProductSearchIndexRefresher>()
        install(BrandProductSearchEventListenersModule)
        install(IndexedProductIndexerModule)
        install(PostTransactionWorkQueueModule(BrandProductSearchIndexWorkQueue))
    }
}
