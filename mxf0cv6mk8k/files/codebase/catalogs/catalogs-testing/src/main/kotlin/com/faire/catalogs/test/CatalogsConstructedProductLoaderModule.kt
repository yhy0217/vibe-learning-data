package com.faire.catalogs.test

import com.faire.catalogs.test.product.CatalogsConstructedProductLoader
import com.faire.core.misk.inject.KAbstractModule

object CatalogsConstructedProductLoaderModule : KAbstractModule() {
    override fun configure() {
        install(ReplicationBasedProductBuilderNoopEventHandlersModule)
        install(ReplicationBasedProductBuilderNoopCategoryTreeNodesModule)
        bind<ReplicationBasedProductBuilder.ConstructedProductLoader>().to<CatalogsConstructedProductLoader>()
    }
}
