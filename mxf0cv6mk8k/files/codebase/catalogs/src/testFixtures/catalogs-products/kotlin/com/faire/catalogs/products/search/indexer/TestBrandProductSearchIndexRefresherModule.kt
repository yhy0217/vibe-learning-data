package com.faire.catalogs.products.search.indexer

import com.faire.catalogs.products.search.indexer.service.BrandProductSyncSearchIndexRefresher
import com.faire.core.misk.inject.KAbstractModule

/**
 * Test module that binds [TestBrandProductSearchIndexRefresher] for both the full and sync-scoped refresher
 * interfaces, giving apps that stub search indexing a no-op refresh.
 */
object TestBrandProductSearchIndexRefresherModule : KAbstractModule() {
    override fun configure() {
        bind<BrandProductSearchIndexRefresher>().to<TestBrandProductSearchIndexRefresher>()
        bind<BrandProductSyncSearchIndexRefresher>().to<TestBrandProductSearchIndexRefresher>()
    }
}
