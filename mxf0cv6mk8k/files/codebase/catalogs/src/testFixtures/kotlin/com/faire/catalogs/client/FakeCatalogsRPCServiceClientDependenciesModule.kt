package com.faire.catalogs.client

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.taxonomy.CatalogsDefaultTaxonomyTypeTestUtilModule
import com.faire.catalogs.test.LoopingConstructedProductLoader
import com.faire.catalogs.test.ReplicationBasedProductBuilder
import com.faire.catalogs.test.ReplicationBasedProductBuilderNoopCategoryTreeNodesModule
import com.faire.catalogs.test.ReplicationBasedProductBuilderNoopEventHandlersModule
import com.faire.catalogs.test.ReplicationBasedTestProductImageCreator
import com.faire.catalogs.test.TestProductImageCreator
import com.faire.core.misk.inject.KAbstractModule
import com.faire.taxonomy.TestTaxonomyFetcherModule

/**
 * Provides stub bindings for the dependencies of [FakeCatalogsRPCServiceClient].
 *
 * Install this alongside [FakeCatalogsServiceClientModule] when the fake client's RPC
 * implementations are exercised in tests.
 */
object FakeCatalogsRPCServiceClientDependenciesModule : KAbstractModule() {
    override fun configure() {
        install(ReplicationBasedProductBuilderNoopCategoryTreeNodesModule)
        install(ReplicationBasedProductBuilderNoopEventHandlersModule)
        bind<ReplicationBasedProductBuilder.ConstructedProductLoader>().to<LoopingConstructedProductLoader>()
        bind<TestProductImageCreator>().to<ReplicationBasedTestProductImageCreator>()

        bind<BrandCatalogLocaleKeyProvider>().toInstance(NoopBrandCatalogLocaleKeyProvider)

        install(CatalogsDefaultTaxonomyTypeTestUtilModule)
        install(TestTaxonomyFetcherModule)
    }
}
