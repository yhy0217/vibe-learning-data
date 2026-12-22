package com.faire.catalogs.products.fulfillment.service

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentStrategy
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE_MULTI_LOCATION
import com.faire.settings.FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Starts a new option of an enrolled or pre-enrolled Fulfilled by Faire brand on [FULFILLED_BY_FAIRE_MULTI_LOCATION]
 * once the brand has been moved to multi-location inventory, so the warehouse sync never applies single-location logic
 * to it.
 *
 * A brand counts as moved only when [ENABLE_FBF_MULTI_LOCATION_261026] is on for it AND it already has a FAIRE
 * location. The setting alone is not enough, because the warehouse sync needs the FAIRE location for multi-location
 * options. Until the move job creates that location, new options keep the default strategy and the move job converts
 * them with the rest of the brand's options.
 *
 * TODO(FBF-344925): Remove this once ENABLE_FBF_MULTI_LOCATION_261026 is fully rolled out, as part of deprecating
 * fulfillmentStrategy.
 */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class NewProductOptionFulfillmentStrategyInitializer @Inject constructor(
    private val settings: Settings,
    private val dbCatalogProductOptionFulfillmentStrategyFactory: DbCatalogProductOptionFulfillmentStrategy.Factory,
) {
    fun initialize(
        session: WriteSession,
        dbBrand: DbCatalogBrand,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
    ) {
        if (!dbBrand.isFbfEnrolledOrPreEnrolled || !settings.get(dbBrand.token, ENABLE_FBF_MULTI_LOCATION_261026)) return
        val faireLocation = InventoryLocationQueries.singleOrNullByBrandTokenAndManagedBy(
            session = session,
            brandToken = dbBrand.token,
            managedBy = InventoryLocationManagedBy.FAIRE,
        )
        if (faireLocation == null) return

        dbCatalogProductOptionFulfillmentStrategyFactory.create(
            session = session,
            productOptionToken = productOptionToken,
            productToken = productToken,
            fulfillmentStrategy = FULFILLED_BY_FAIRE_MULTI_LOCATION,
        )
    }
}
