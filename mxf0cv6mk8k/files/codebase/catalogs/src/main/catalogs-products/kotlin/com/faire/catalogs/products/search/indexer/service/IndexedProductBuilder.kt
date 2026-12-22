package com.faire.catalogs.products.search.indexer.service

import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.catalogs.products.search.schemas.service.IndexedProductOption
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.sumOrNullIfAllUntracked
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Builds an [IndexedProduct] from a `Product` wire proto and [SearchIndexSupplementalData]
 * sidecar, eliminating the need to re-read the product entity from the database.
 *
 * Core, option, and inventory-quantity fields are mapped straight from the proto and sidecar. The
 * accumulated fields (tags, badges, inventory signals, dormant status, relative position, listing quality, web-bridge, collections) are
 * left at defaults — including [IndexedProductOption.fulfillmentStrategy] at
 * [ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND] — because they live outside the proto and can
 * only be resolved by the augmenters that read them back from the database. For a freshly created
 * product those defaults are already correct (it has accumulated nothing yet); for an existing
 * product they are placeholders the augmenters overwrite before the document is comparable to the
 * calculator document.
 *
 * `productCreatedAt` / `productUpdatedAt` are rounded to the whole second the products table persists
 * them at, so the build-from-proto document matches the value the calculator reads back (see
 * [roundedToPersistedSecond]).
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductBuilder @Inject constructor() {

    fun build(
        product: Product,
        supplementalData: SearchIndexSupplementalData,
    ): IndexedProduct {
        val optionQuantities = supplementalData.optionData.values

        return IndexedProduct(
            token = product.token!!,
            lifecycleState = product.lifecycleState!!,
            state = product.state!!,
            brandToken = product.brandToken!!,
            webBridgeImportJobToken = null,
            productCreatedAt = product.createdAt!!.roundedToPersistedSecond(),
            productUpdatedAt = product.updatedAt!!.roundedToPersistedSecond(),
            expectedShipDate = product.expectedShipDate,
            name = supplementalData.untranslatedProductName,
            taxonomyTypeToken = product.taxonomyType?.token,
            brandProductTags = listOf(),
            totalOnHandQuantity = optionQuantities.map { it.onHandQuantity }.sumOrNullIfAllUntracked(),
            totalAvailableQuantity = optionQuantities.map { it.availableQuantity }.sumOrNullIfAllUntracked(),
            inventoryStatus = null,
            isSellingFast = false,
            isDormant = false,
            isReadyToPublish = null,
            makerRelativePosition = null,
            listingQualityIssues = listOf(),
            listingQualityRecommendations = listOf(),
            backorderable = product.backorderedUntilDate != null,
            preorderable = product.preorderable == true,
            hasPreorderOption = product.options.any { it.orderabilityType == ProductOption.OrderabilityType.PREORDER },
            allowSalesWhenOutOfStock = product.allowSalesWhenOutOfStock == true,
            isBrandBestseller = false,
            perStyleMinOrderQuantityV2 = product.perStyleMinOrderQuantity,
            hasActiveCustomizations = product.customizations.any { it.active == true },
            // Calculator (IndexedProductCollectionsCalculator) always emits a non-null list; a new product
            // belongs to no product-based collections yet, so emit empty (not null) to match it.
            productBasedCollectionTokens = listOf(),
            options = buildOptions(product, supplementalData),
        )
    }

    private fun buildOptions(
        product: Product,
        supplementalData: SearchIndexSupplementalData,
    ): List<IndexedProductOption> {
        return product.options.map { option ->
            val optionToken = option.token!!.toToken<PRODUCT_OPTION>()
            val optionData = supplementalData.optionData.getValue(optionToken)
            IndexedProductOption(
                token = option.token!!,
                name = optionData.untranslatedName,
                sku = option.brandCode,
                expectedShipDate = option.expectedShipDate,
                expectedShipWindowDays = option.expectedShipWindowDays?.toInt(),
                fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND.name,
            )
        }
    }
}

/**
 * Rounds an epoch-millisecond timestamp to the whole second the products table persists it at.
 *
 * `products.created_at` / `updated_at` are `timestamp(0)`, and CockroachDB rounds half-up when it
 * stores them. The calculator index document re-reads that rounded value, so the build-from-proto
 * document must round the proto's millisecond timestamps the same way to stay byte-identical to it
 * (and to index the second-precision value that is the source of truth).
 */
private fun Long.roundedToPersistedSecond(): Long = (this + 500) / 1000 * 1000
