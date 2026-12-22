package com.faire.catalogs.products

import com.faire.catalogs.post_transaction_work.TestPostTransactionWorkQueueModule
import com.faire.catalogs.products.search.indexer.TestBrandProductSearchIndexRefresherModule
import com.faire.catalogs.products.search.indexer.service.BrandProductSearchIndexWorkQueue
import com.faire.catalogs.products.search.indexer.service.IndexedProductAugmenterCollection
import com.faire.catalogs.products.search.listeners.BrandProductSearchEventListenersModule
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.catalogs.products.service.BrandProductsSearchService
import com.faire.catalogs.products.service.CatalogsBrandProductsSearchServiceDataLoader
import com.faire.core.misk.inject.KAbstractModule

object TestCatalogsDbSearchModule : KAbstractModule() {
    override fun configure() {
        bind<BrandProductsSearchService.DataLoader>().to<CatalogsBrandProductsSearchServiceDataLoader>()
        bind<BrandProductsSearchService.SearchDataLoader>().to<CatalogsBrandProductsSearchServiceDataLoader>()
        // Keyset reads only exist on Elasticsearch, which this DB-only search path does not wire up. Tests that page
        // with a keyset install TestCatalogsElasticsearchSearchModule instead.
        bind<BrandProductsSearchService.KeysetSearchDataLoader>().toInstance(
            object : BrandProductsSearchService.KeysetSearchDataLoader {
                override fun queryProductsAfter(
                    request: BrandProductsSearchService.GetProductsAfterRequest,
                ): BrandProductsSearchService.ProductsAfterResult =
                    throw UnsupportedOperationException("Keyset reads need TestCatalogsElasticsearchSearchModule")

                override fun queryProductTokensAfter(
                    request: BrandProductsSearchService.GetProductsAfterRequest,
                ): BrandProductsSearchService.ProductTokensAfterResult =
                    throw UnsupportedOperationException("Keyset reads need TestCatalogsElasticsearchSearchModule")
            },
        )
        install(TestBrandProductSearchIndexRefresherModule)
        install(BrandProductSearchEventListenersModule)
        // This DB-only search path does not install the real indexer, so bind a no-op augmenter collection to
        // satisfy ProductWriteService's create-path shadow dependency. Shadow never runs here (the stub refresher
        // writes no document), so the collection is never invoked; real-indexer apps override this with the real
        // binding from IndexedProductIndexerModule.
        bind<IndexedProductAugmenterCollection>().toInstance(
            object : IndexedProductAugmenterCollection {
                override fun augment(products: List<IndexedProduct>): List<IndexedProduct> = products
            },
        )
        // Post-transaction-work indexing defaults on in tests (dated feature toggle), so the search-index listener
        // records work for every product write through this DB-only path, which does not install the
        // post-transaction-work runtime. Bind a recording in-memory fake to absorb those writes. Tests that assert
        // the work route override this with their own fake; async-path listener tests pin the toggle off to keep
        // exercising the async job.
        install(TestPostTransactionWorkQueueModule.recording(BrandProductSearchIndexWorkQueue))
    }
}
