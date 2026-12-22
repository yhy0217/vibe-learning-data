package com.faire.catalogs

import com.faire.brand.InternalBrandTaxRatesServiceApi
import com.faire.capabilities.TestCapabilitiesModule
import com.faire.catalogs.brand.CatalogsBrandModule
import com.faire.catalogs.brand.safety.CatalogsBrandSafetyModule
import com.faire.catalogs.bulk_products.FakeInternalBrandTaxRatesServiceApi
import com.faire.catalogs.inventory.CatalogsInventoryModule
import com.faire.catalogs.inventory.CatalogsInventoryServiceModule
import com.faire.catalogs.inventory.service.CatalogsInventoryQueriesModule
import com.faire.catalogs.money.TestCatalogsConversionRateRetrieverModule
import com.faire.catalogs.post_transaction_work.TestPostTransactionWorkQueueModule
import com.faire.catalogs.product_change_history.ProductChangeHistoryModule
import com.faire.catalogs.products.CatalogsProductsModule
import com.faire.catalogs.products.TestCatalogsDbSearchModule
import com.faire.catalogs.products.TestProductsWireCacheModule
import com.faire.catalogs.products.service.BackInStockNotificationWorkQueue
import com.faire.catalogs.test.CatalogsProductBuilderModule
import com.faire.common.BrandTokenProvider
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.test.ResettableFake
import com.faire.core.machine_learning.TestBackendMachineLearningModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.employees.ReplicatedEmployeesModule
import com.faire.events.TestEventRecorderModule
import com.faire.external.BatchOperationModule
import com.faire.images.CoreImagesModule
import com.faire.images.FakeInternalImageClientModule
import com.faire.orders.return_orders.RealReturnableHolidayProducts
import com.faire.orders.return_orders.ReturnableHolidayProducts
import com.faire.tax.FakeInternalProductTaxProfilesClientModule
import com.faire.taxonomy.TestTaxonomyFetcherModule
import com.faire.users.FakeInternalMilestoneClientModule
import com.faire.vendor.dnslookup.DNSLookupFakeModule
import com.faire.vendor.portkey.FakePortkeyModule
import com.google.inject.TypeLiteral
import misk.scope.ActionScopedProviderModule
import java.util.Optional

object CatalogsBuildersComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(CatalogsTranslationComponentTestModule)

        install(CatalogsProductBuilderModule)
        install(CatalogsProductsModule)
        install(CatalogsProductsPersistenceEventsModule)
        install(CatalogsInventoryServiceModule)
        install(CatalogsInventoryModule)
        install(CatalogsInventoryQueriesModule)
        install(CatalogsBrandModule)
        install(CatalogsBrandSafetyModule)
        install(ProductChangeHistoryModule)
        install(BatchOperationModule())
        install(CoreImagesModule())
        bind<ReturnableHolidayProducts>().to<RealReturnableHolidayProducts>()
        install(
            object : ActionScopedProviderModule() {
                override fun configureProviders() {
                    bindProvider(
                        type = object : TypeLiteral<Optional<Token<BRAND>>>() {},
                        providerType = BrandTokenProvider::class,
                    )
                }
            },
        )

        install(TestCatalogsDbSearchModule)
        install(TestPostTransactionWorkQueueModule.dispatchingOnCommit(BackInStockNotificationWorkQueue))
        install(TestProductsWireCacheModule)
        install(TestEventRecorderModule)
        install(TestTaxonomyFetcherModule)
        install(TestBackendMachineLearningModule(false))
        install(TestCatalogsConversionRateRetrieverModule)
        install(FakeInternalImageClientModule)
        install(FakeInternalMilestoneClientModule)
        install(FakeInternalProductTaxProfilesClientModule)
        install(FakePortkeyModule)
        install(DNSLookupFakeModule)
        install(ReplicatedEmployeesModule)
        install(TestCapabilitiesModule)

        bind<InternalBrandTaxRatesServiceApi>().to<FakeInternalBrandTaxRatesServiceApi>()
        bindSet<ResettableFake> {
            to<FakeInternalBrandTaxRatesServiceApi>()
        }
    }
}
