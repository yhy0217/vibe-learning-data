package com.faire.carts

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.client.NoopBrandCatalogLocaleKeyProvider
import com.faire.catalogs.test.ReplicationBasedProductBuilder
import com.faire.catalogs.test.ReplicationBasedProductBuilderModule
import com.faire.catalogs.test.ReplicationBasedProductBuilderNoopCategoryTreeNodesModule
import com.faire.catalogs.test.ReplicationBasedProductBuilderNoopEventHandlersModule
import com.faire.catalogs.test.ReplicationBasedTestProductImageCreator
import com.faire.catalogs.test.TestProductImageCreator
import com.faire.core.misk.inject.KAbstractModule

object TestCartsProductBuilderModule : KAbstractModule() {
    override fun configure() {
        install(ReplicationBasedProductBuilderModule)
        install(ReplicationBasedProductBuilderNoopEventHandlersModule)
        install(ReplicationBasedProductBuilderNoopCategoryTreeNodesModule)

        bind<TestProductImageCreator>().to<ReplicationBasedTestProductImageCreator>()
        bind<ReplicationBasedProductBuilder.ConstructedProductLoader>().to<CartsConstructedProductLoader>()

        bind<BrandCatalogLocaleKeyProvider>().toInstance(NoopBrandCatalogLocaleKeyProvider)
    }
}
