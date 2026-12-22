package com.faire.catalogs.products.search

import com.faire.catalogs.products.search.indexer.BrandProductSearchIndexRefresher
import com.faire.catalogs.products.search.indexer.IndexedProductIndexerModule
import com.faire.catalogs.products.search.indexer.service.BrandProductSyncSearchIndexRefresher
import com.faire.catalogs.products.search.indexer.service.CatalogsBrandProductSearchIndexRefresher
import com.faire.core.misk.inject.KAbstractModule

/**
 * Installs the real brand product search indexer: its calculators, augmenters, and the synchronous and async
 * refreshers. It leaves product search reads alone and doesn't choose where documents are written, so install an
 * Elasticsearch module alongside it.
 */
object TestCatalogsRealIndexerModule : KAbstractModule() {
    override fun configure() {
        install(IndexedProductIndexerModule)
        bind<BrandProductSearchIndexRefresher>().to<CatalogsBrandProductSearchIndexRefresher>()
        bind<BrandProductSyncSearchIndexRefresher>().to<CatalogsBrandProductSearchIndexRefresher>()
    }
}
