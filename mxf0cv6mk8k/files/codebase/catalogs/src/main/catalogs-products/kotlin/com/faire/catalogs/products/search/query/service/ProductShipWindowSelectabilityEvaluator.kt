package com.faire.catalogs.products.search.query.service

import com.faire.catalogs.products.service.BrandProductsSearchService.ProductSelectabilityFilter
import com.faire.core.protos.getExpectedShippingWindow
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.SearchEligibleProductsRequest.PreorderFilter

/**
 * Post-processing to be run after [CatalogsIndexedProductsSearchHelper.fetchProductsWithBackfill].
 *
 * ES stores option fields as flat arrays, so a query for
 * `(expectedShipDate=X AND expectedShipWindowDays=14)` can match a product where X comes
 * from Option A and 14 comes from Option B — no single option satisfies both. [isSelectable]
 * re-checks at the option level to catch these flat-AND false positives.
 */
internal object ProductShipWindowSelectabilityEvaluator {
    /**
     * Returns true if the product has at least one option satisfying all 3 [ProductSelectabilityFilter] conditions:
     *
     * 1) option has valid preorder state (preorder vs non-preorder vs all states)
     * 2) option within correct shipping window (if any)
     * 3) option state is FOR_SALE (if asked)
     */
    fun isSelectable(product: Product, filter: ProductSelectabilityFilter): Boolean {
        return product.options.any { option -> isOptionSelectable(option, filter) }
    }

    /**
     * Removes shipping-window false positives from a selectable-only result set.
     *
     * No-op when [filter] has no shippingWindow, since FOR_SALE and PREORDER are product-level
     * fields with no false positives.
     */
    fun filterFalsePositives(products: List<Product>, filter: ProductSelectabilityFilter): List<Product> {
        if (filter.shippingWindow == null) return products
        return products.filter { isSelectable(it, filter) }
    }

    /**
     * Re-partitions a mixed selectable+unselectable list to place selectables first, correcting
     * any shipping-window flat-AND false positives in the ES 2-query partition.
     *
     * No-op when [filter] has no shippingWindow: the ES 2-query partition already uses
     * product-level flags (isPreorderable, state=FOR_SALE), matching
     * [com.faire.catalogs.products.persistence.queries.BrandProductsQueries.OptionSelectabilityOrder].
     */
    fun reorderBySelectability(products: List<Product>, filter: ProductSelectabilityFilter): List<Product> {
        if (filter.shippingWindow == null) return products
        val (selectable, unselectable) = products.partition { isSelectable(it, filter) }
        return selectable + unselectable
    }

    private fun isOptionSelectable(option: ProductOption, filter: ProductSelectabilityFilter): Boolean {
        val preorderable = option.orderabilityType == ProductOption.OrderabilityType.PREORDER
        val validType = when (filter.preorderFilter) {
            PreorderFilter.ONLY -> preorderable
            PreorderFilter.EXCEPT -> !preorderable
            PreorderFilter.ALL -> true
        }
        val validShippingWindow = filter.shippingWindow == null ||
            filter.shippingWindow == option.getExpectedShippingWindow()
        val validProductOptionState = !filter.excludeNotForSaleProducts ||
            option.state == Product.State.FOR_SALE
        return validType && validShippingWindow && validProductOptionState
    }
}
