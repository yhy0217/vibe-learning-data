package com.faire.shipping.fulfillment

import com.faire.address.AddressClientModule
import com.faire.address.TestAddressClientModule
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.client.CatalogsServiceClientModule
import com.faire.catalogs.client.FakeCatalogsServiceClientModule
import com.faire.catalogs.client.NoopBrandCatalogLocaleKeyProvider
import com.faire.catalogs.products.inventory.CatalogsServiceRPCInventoryClientModule
import com.faire.catalogs.products.inventory.FakeCatalogsInventoryServiceClientModule
import com.faire.catalogs.taxonomy.CatalogsDefaultTaxonomyTypeTestUtilModule
import com.faire.catalogs.test.LoopingConstructedProductLoader
import com.faire.catalogs.test.ReplicationBasedProductBuilder
import com.faire.catalogs.test.ReplicationBasedProductBuilderModule
import com.faire.catalogs.test.ReplicationBasedProductBuilderNoopCategoryTreeNodesModule
import com.faire.catalogs.test.ReplicationBasedProductBuilderNoopEventHandlersModule
import com.faire.catalogs.test.ReplicationBasedTestProductImageCreator
import com.faire.catalogs.test.TestProductImageCreator
import com.faire.core.misk.inject.KAbstractModule
import com.faire.products.inventory.CoreProductInventoryIdempotenceModule
import com.faire.taxonomy.TestTaxonomyFetcherModule
import com.google.inject.Module
import com.google.inject.util.Modules

internal object FakeFulfillmentModule : Module by Modules.override(FulfillmentModule, FakeFulfillmentVendorPushModule)
    .with(object : KAbstractModule() {
        override fun configure() {
            install(Modules.override(AddressClientModule).with(TestAddressClientModule))
            install(Modules.override(CatalogsServiceClientModule).with(FakeCatalogsServiceClientModule))
            install(Modules.override(CatalogsServiceRPCInventoryClientModule).with(FakeCatalogsInventoryServiceClientModule))
            install(CoreProductInventoryIdempotenceModule)

            // Required for `FakeCatalogsServiceClientModule` but not provided by it.
            install(ReplicationBasedProductBuilderModule)
            install(ReplicationBasedProductBuilderNoopEventHandlersModule)
            install(ReplicationBasedProductBuilderNoopCategoryTreeNodesModule)
            install(CatalogsDefaultTaxonomyTypeTestUtilModule)
            install(TestTaxonomyFetcherModule)

            bind<TestProductImageCreator>().to<ReplicationBasedTestProductImageCreator>()
            bind<ReplicationBasedProductBuilder.ConstructedProductLoader>().to<LoopingConstructedProductLoader>()

            bind<BrandCatalogLocaleKeyProvider>().toInstance(NoopBrandCatalogLocaleKeyProvider)
        }
    })
