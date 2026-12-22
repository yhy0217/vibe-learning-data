package com.faire.product

import com.faire.catalogs.actions.definitions.client.CatalogsServiceMigratingBulkProductEditorApisClientModule
import com.faire.catalogs.client.CatalogsLeadTimeServiceClientModule
import com.faire.catalogs.client.FakeCatalogsLeadTimeServiceClientModule
import com.faire.catalogs.client.FakeCatalogsServiceMigratingApisClientModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.product.tariff_code.TestTariffCodePredictorModule
import com.faire.product.wire.response_filters.InterceptingProductPageMiniShopWireFilterDisabler
import com.faire.product.wire.response_filters.ProductPageMiniShopWireFilterDisabler
import com.faire.taxonomy.TestTaxonomyFetcherModule
import com.google.inject.Module
import com.google.inject.util.Modules

object TestBackendProductsModule : Module by Modules.override(BackendProductsModule)
    .with(object : KAbstractModule() {
        override fun configure() {
            install(TestTaxonomyFetcherModule)
            install(ProductBuilderTestModule)

            install(TestTariffCodePredictorModule)

            bind<ProductPageMiniShopWireFilterDisabler>().to<InterceptingProductPageMiniShopWireFilterDisabler>()

            install(BackendFakeCatalogsServiceClientModule)
            install(
                Modules.override(CatalogsLeadTimeServiceClientModule)
                    .with(FakeCatalogsLeadTimeServiceClientModule),
            )
            install(BackendFakeCatalogsInventoryServiceClientModule)
            install(
                Modules.override(CatalogsServiceMigratingBulkProductEditorApisClientModule)
                    .with(FakeCatalogsServiceMigratingApisClientModule),
            )
        }
    })
