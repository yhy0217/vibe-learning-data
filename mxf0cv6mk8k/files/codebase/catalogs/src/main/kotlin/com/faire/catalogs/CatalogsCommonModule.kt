package com.faire.catalogs

import com.faire.catalogs.actions.definitions.client.CatalogsServiceMigratingBulkProductEditorApisClient
import com.faire.catalogs.admin_restock.AdminRestockNotificationModule
import com.faire.catalogs.brand.CatalogsBrandModule
import com.faire.catalogs.brand.endpoint.ProductPurchasabilityActionsModule
import com.faire.catalogs.brand.safety.CatalogsBrandSafetyModule
import com.faire.catalogs.bulk_products.BulkProductsMigratingModule
import com.faire.catalogs.bulk_products.CatalogsBulkProductsModule
import com.faire.catalogs.bulk_products.client.CatalogsBulkProductImportRunReadClient
import com.faire.catalogs.category.CatalogsCategoryTaxonomyModule
import com.faire.catalogs.category_tree.CatalogsCategoryTreeModule
import com.faire.catalogs.ecl.CatalogsEntityChangeLogModule
import com.faire.catalogs.events.CatalogsEventsModule
import com.faire.catalogs.false_oos.FalseOosModule
import com.faire.catalogs.inventory.CatalogsInventoryModule
import com.faire.catalogs.inventory.CatalogsInventoryServiceModule
import com.faire.catalogs.inventory.PurchasabilityEventSubscriptionsListenerModule
import com.faire.catalogs.inventory.service.CatalogsInventoryQueriesModule
import com.faire.catalogs.persistence.pricing_parity.CatalogsPricingParityPersistenceModule
import com.faire.catalogs.pricing_parity.CatalogsPricingParityModule
import com.faire.catalogs.product_attribute_coverage.ProductAttributeCoverageModule
import com.faire.catalogs.product_change_history.ProductChangeHistoryModule
import com.faire.catalogs.product_listing_quality.CatalogsListingQualityModule
import com.faire.catalogs.product_listing_quality.CatalogsProductListingQualityModule
import com.faire.catalogs.product_listing_quality.CatalogsSharedListingQualityModule
import com.faire.catalogs.product_option_3d_models.ProductOption3dModelsModule
import com.faire.catalogs.product_option_3d_models.persistence.entities.CatalogsProductOption3dModelsPersistenceModule
import com.faire.catalogs.products.CatalogsProductsModule
import com.faire.common.BrandTokenProvider
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.backfill.WireCacheBackfillModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.CurrentUserEntityProviderModule
import com.faire.external.BatchOperationModule
import com.faire.images.CoreImagesModule
import com.faire.orders.return_orders.RealReturnableHolidayProducts
import com.faire.orders.return_orders.ReturnableHolidayProducts
import com.faire.translations.SynchronousTranslationClientModule
import com.google.inject.TypeLiteral
import misk.scope.ActionScopedProviderModule
import org.jetbrains.annotations.VisibleForTesting
import java.util.Optional

@VisibleForTesting
class CatalogsCommonModule : KAbstractModule() {
    override fun configure() {
        install(CatalogsDatabaseModule)
        install(CatalogsEventsModule)
        install(AdminRestockNotificationModule)

        install(CatalogsInventoryServiceModule)
        install(CatalogsInventoryModule)
        install(CatalogsInventoryQueriesModule)
        install(PurchasabilityEventSubscriptionsListenerModule)

        install(CatalogsProductsModule)
        install(CatalogsCategoryTreeModule)
        install(CatalogsProductOption3dModelsPersistenceModule)
        install(ProductOption3dModelsModule)

        install(BatchOperationModule())
        install(ProductPurchasabilityActionsModule)
        install(CatalogsCategoryTaxonomyModule)
        install(CatalogsEntityChangeLogModule)
        install(CoreImagesModule())
        install(CurrentUserEntityProviderModule)
        install(WireCacheBackfillModule)
        install(CatalogsBrandModule)
        install(SynchronousTranslationClientModule)

        bind<CatalogsServiceMigratingBulkProductEditorApisClient>()
            .to<LocalCatalogsServiceMigratingBulkProductEditorApisClient>()
        bind<CatalogsBulkProductImportRunReadClient>().to<LocalCatalogsBulkProductImportRunReadClient>()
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

        install(CatalogsBrandSafetyModule)
        install(FalseOosModule)
        install(ProductAttributeCoverageModule)
        install(ProductChangeHistoryModule)
        install(CatalogsListingQualityModule)
        install(CatalogsProductListingQualityModule)
        install(CatalogsPricingParityModule)
        install(CatalogsPricingParityPersistenceModule)
        install(CatalogsSharedListingQualityModule)
        install(BulkProductsMigratingModule)
        install(CatalogsBulkProductsModule)
    }
}
