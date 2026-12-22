package com.faire.catalogs.inventory.products

import com.faire.catalogs.CatalogsBuildersComponentTestModule
import com.faire.catalogs.events.CatalogsEventsModule
import com.faire.catalogs.inventory.PurchasabilityEventSubscriptionsListenerModule
import com.faire.catalogs.product_listing_quality.CatalogsSharedListingQualityModule
import com.faire.core.misk.inject.KAbstractModule

internal object OptionInventoryComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(CatalogsBuildersComponentTestModule)
        install(CatalogsEventsModule)
        install(CatalogsSharedListingQualityModule)
        install(PurchasabilityEventSubscriptionsListenerModule)
    }
}
