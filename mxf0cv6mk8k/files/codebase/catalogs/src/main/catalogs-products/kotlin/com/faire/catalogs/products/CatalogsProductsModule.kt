package com.faire.catalogs.products

import com.faire.brand.ActiveApparelBrandTokensCache
import com.faire.brand.CoreBrandCatalogModule
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.dormant_status_sync.ProductDormantStatusModule
import com.faire.catalogs.gmv_sync.ProductOptionGmvSyncModule
import com.faire.catalogs.images.CatalogsImagesModule
import com.faire.catalogs.products.certifications.ProductCertificationEventListenersModule
import com.faire.catalogs.products.fulfillment.ResetFbfOffboardedBrandOptionsJobModule
import com.faire.catalogs.products.inventory_signals.InventoryAlertTransitionModule
import com.faire.catalogs.products.inventory_signals.InventoryInsightsSignalInputChangeListenerModule
import com.faire.catalogs.products.inventory_signals.RecomputeInventorySignalsJobModule
import com.faire.catalogs.products.publish_readiness.DraftPublishReadinessModule
import com.faire.catalogs.products.purchasability.CatalogsProductPurchasabilityModule
import com.faire.catalogs.products.sale_state.backorders.CatalogsProductBackordersModule
import com.faire.catalogs.products.sale_state.delisting.CatalogsDelistingModule
import com.faire.catalogs.products.service.CatalogsActiveApparelBrandTokensCache
import com.faire.catalogs.products.service.CatalogsApparelPreorderableProductUtils
import com.faire.catalogs.products.service.ProductTaxProfileManager
import com.faire.catalogs.products.translation.ProductUserTranslationFetcherModule
import com.faire.catalogs.taxes.service.CatalogsTariffCodeFetcher
import com.faire.catalogs.units_sold_sync.ProductOptionUnitsSoldSyncModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.entity_version.child_entity.OutOfBandParentEntityBumpModule
import com.faire.money.MoneyModule
import com.faire.product.CoreProductsModule
import com.faire.product.ProductTaxProfileReader
import com.faire.product.health_metrics.ProductsInfraHealthMetadataModule
import com.faire.recommendations.ApparelPreorderableProductUtils
import com.faire.taxes.CoreTariffCodeValidatorModule
import com.faire.taxes.TariffCodeFetcher
import com.faire.taxonomy.CoreTaxonomyModule

/**
 * Aggregation module for all products-related functionality in catalogs.
 *
 * This module installs all modules related to product management, including:
 * - Core modules from shared libraries (products, taxonomy, category, brand catalog)
 * - Catalogs entities and events infrastructure
 * - Core product operations (CRUD, lifecycle, validation)
 * - Product search (optional, controlled by installProductSearch)
 * - Product state management (backorders, delisting, purchasability)
 * - Product taxonomy and categorization
 * - Product translations and localization
 * - Product change history
 * - Product certifications
 */
object CatalogsProductsModule : KAbstractModule() {
    override fun configure() {
        // Core modules from shared libraries
        install(CoreProductsModule)
        install(CoreTaxonomyModule)
        install(CoreBrandCatalogModule)
        install(CoreTariffCodeValidatorModule)
        install(ProductsInfraHealthMetadataModule)
        install(MoneyModule)
        install(OutOfBandParentEntityBumpModule)

        install(ProductsWireFilterModule)

        // ProductIsApparelFilter (installed via ProductsWireFilterModule above) needs an
        // ApparelPreorderableProductUtils to populate isApparel on Product protos. Catalogs has no
        // CategoryGroup table (unlike the monolith's default impl) and no brand-level apparel concept,
        // so both bindings point at catalogs-local implementations — see their KDoc for details.
        bind<ActiveApparelBrandTokensCache>().to<CatalogsActiveApparelBrandTokensCache>()
        bind<ApparelPreorderableProductUtils>().to<CatalogsApparelPreorderableProductUtils>()

        // Catalogs persistence module
        install(CatalogsProductsPersistenceModule)

        // Product tax bindings (from former CatalogsEntitiesModule and CatalogsCommonModule)
        bind<ProductTaxProfileManager>().to<RealProductTaxProfileManager>()
        bind<ProductTaxProfileReader>().to<RealProductTaxProfileManager>()
        bind<TariffCodeFetcher>().to<CatalogsTariffCodeFetcher>()

        // Catalogs product infrastructure
        install(CatalogsImagesModule)
        install(ProductDormantStatusModule)
        install(DraftPublishReadinessModule)
        install(ProductOptionGmvSyncModule)
        install(InventoryInsightsSignalInputChangeListenerModule)
        install(ProductOptionUnitsSoldSyncModule)
        install(RecomputeInventorySignalsJobModule)
        install(InventoryAlertTransitionModule)
        install(ResetFbfOffboardedBrandOptionsJobModule)

        // Products implementation module (actions, jobs, bindings, SQS queues)
        install(CatalogsProductsImplementationModule)

        // Product certifications
        install(ProductCertificationEventListenersModule())

        // Product state management
        install(CatalogsProductBackordersModule)
        install(CatalogsDelistingModule)
        install(CatalogsProductPurchasabilityModule)

        // Product translations
        install(ProductUserTranslationFetcherModule)
    }
}
