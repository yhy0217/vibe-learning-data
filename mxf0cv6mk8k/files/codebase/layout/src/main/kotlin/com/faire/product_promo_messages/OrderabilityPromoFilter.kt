package com.faire.product_promo_messages

import com.faire.core.protos.discountAsapOnly
import com.faire.layout.persistence.ProductsQueries.ProductOrderabilityCounts
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED

/**
 * Narrows a brand promo collection to the promos that can apply to a product, given how many of its options are
 * immediately orderable versus preorderable.
 *
 * Extracted from the promo-message assembly so the three branches can be unit tested. It reproduces the monolith's
 * `Product.isFullyPreorderable()` / `Product.isProductOrderabilityMixed()` extensions, which read
 * `productOrderabilityCounts` off the `Product` proto. `LayoutProduct` does not carry that field, so Layout reads
 * the replicated counts instead and passes them in.
 */
internal object OrderabilityPromoFilter {
    fun filterForOrderability(
        promos: List<BrandPromo>,
        orderabilityCounts: ProductOrderabilityCounts?,
    ): List<BrandPromo> {
        return when {
            isFullyPreorderable(orderabilityCounts) -> promos.filterNot { it.discountAsapOnly() }
            isOrderabilityMixed(orderabilityCounts) ->
                promos.filter { it.shipAvailability != ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED }
            else -> promos
        }
    }

    private fun isFullyPreorderable(counts: ProductOrderabilityCounts?): Boolean {
        return counts?.immediatelyOrderableOptionsCount == 0L
    }

    /**
     * Note the safe calls rather than a null check. The monolith compares through `?.`, so a product with no
     * counts at all yields `null != 0L` on both sides and is treated as mixed. Requiring a non-null row here
     * would silently keep the `ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED` promos the monolith drops.
     */
    private fun isOrderabilityMixed(counts: ProductOrderabilityCounts?): Boolean {
        return counts?.preorderableOptionsCount != 0L && counts?.immediatelyOrderableOptionsCount != 0L
    }
}
