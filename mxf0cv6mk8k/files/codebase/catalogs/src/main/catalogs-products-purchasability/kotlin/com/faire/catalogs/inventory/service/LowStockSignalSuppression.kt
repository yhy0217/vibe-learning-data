package com.faire.catalogs.inventory.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.proto.data.Product

/**
 * Chip-parity suppression for the LOW_STOCK signal on the brand inventory page (CG-3874). Mirrors
 * `ProductSignalsBuilder.isLowStockChipEligible` and the ES LOW_STOCK branch in
 * `CatalogsElasticsearchBrandProductQueryBuilder`: LOW_STOCK surfaces only for a PUBLISHED, FOR_SALE,
 * non-continue-selling (allowSalesWhenOutOfStock), non-preorderable product, so unpublished,
 * sales-paused, continue-selling, or preorderable products never surface it. Keep in lockstep with
 * `ProductOptionQueries.applyLowStockFilter`, which applies the same predicate in SQL for the tab
 * filter and tab count.
 */
internal fun DbCatalogProduct.isLowStockSignalSuppressed(): Boolean =
    isLowStockSignalSuppressed(
        lifecycleState = states.lifecycleState,
        saleState = states.state,
        allowSalesWhenOutOfStock = brandAvailability.allowSalesWhenOutOfStock,
        isPreorderable = orderability.isPreorderable,
    )

internal fun isLowStockSignalSuppressed(
    lifecycleState: Product.LifecycleState,
    saleState: Product.State,
    allowSalesWhenOutOfStock: Boolean,
    isPreorderable: Boolean,
): Boolean = lifecycleState != Product.LifecycleState.PUBLISHED ||
    saleState != Product.State.FOR_SALE ||
    allowSalesWhenOutOfStock ||
    isPreorderable
