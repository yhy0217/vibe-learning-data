@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.products.service

import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.products.search.query.service.IndexedProductSignalsHit
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.product.ProductSignals
import com.faire.proto.product.ProductInventoryStatus as ProtoProductInventoryStatus

/**
 * Pure logic: merges two upstream signal sources into the `signalsByProductToken`
 * map carried on `GetBrandProductsResponse`, and derives the scalar `signals` field on
 * `GetBrandProductResponse` (single product editor) via [buildForSingleProduct]. Filters out
 * entries that carry no FE-renderable information (e.g., `IN_STOCK` with no other field set).
 *
 * Sources:
 * - [indexedSignalsByToken] — seven projected fields off ES (3 signal fields + 4 eligibility fields).
 * - [gmv30dByToken] — query-time L30D GMV sum in USD dollars from `product_option_gmv`.
 *
 * `LOW_STOCK` and `isSellingFast` signals are suppressed for products that wouldn't match the
 * corresponding filter chip — see [isLowStockChipEligible] / [isSellingFastChipEligible]. This
 * keeps the chip count and the badge count in lock-step. `OUT_OF_STOCK` and `IN_STOCK` are
 * intentionally unfiltered (the OOS chip is state-driven on a different axis; there is no
 * IN_STOCK chip). `totalAvailableQuantity` and `recentSalesL30d` are unfiltered because the
 * unified inventory column shows them on non-signal rows too.
 */
internal object ProductSignalsBuilder {
    private const val CENTS_PER_DOLLAR = 100L
    private const val USD_CURRENCY = "USD"

    fun build(
        indexedSignalsByToken: Map<Token<PRODUCT>, IndexedProductSignalsHit>,
        gmv30dByToken: Map<Token<PRODUCT>, Double>,
    ): Map<String, ProductSignals> {
        val allTokens = indexedSignalsByToken.keys + gmv30dByToken.keys
        return allTokens.mapNotNull { token ->
            val indexed = indexedSignalsByToken[token]
            val recentSalesUsd = gmv30dByToken[token]
            val signals = ProductSignals(
                inventoryStatus = indexed?.let { eligibleInventoryStatus(it) }?.toProto(),
                isSellingFast = if (indexed?.let { eligibleIsSellingFast(it) } == true) true else null,
                totalAvailableQuantity = indexed?.totalAvailableQuantity?.toInt(),
                recentSalesL30d = recentSalesUsd?.let { dollars ->
                    FaireMoney(
                        amountCents = Math.round(dollars * CENTS_PER_DOLLAR),
                        currency = USD_CURRENCY,
                    )
                },
            )
            if (signals.hasInterestingSignal()) token.id to signals else null
        }.toMap()
    }

    /**
     * Derives the scalar `signals` field on `GetBrandProductResponse` (single product editor) from
     * the product's CRDB `product_inventory_signals` row, applying the same chip-eligibility
     * predicates as [build] so the editor badge stays in lock-step with the products-table badge.
     * The CRDB row carries no `totalAvailableQuantity` / `recentSalesL30d`; those stay unset.
     * Returns null when the product has no FE-renderable signal (including when it has no row).
     */
    fun buildForSingleProduct(
        inventoryStatus: ProductInventoryStatus?,
        isSellingFast: Boolean,
        product: Product,
    ): ProductSignals? {
        val hit = IndexedProductSignalsHit(
            inventoryStatus = inventoryStatus,
            isSellingFast = isSellingFast,
            lifecycleState = product.lifecycleState,
            state = product.state,
            allowSalesWhenOutOfStock = product.allowSalesWhenOutOfStock ?: false,
            preorderable = product.preorderable ?: false,
        )
        val signals = ProductSignals(
            inventoryStatus = eligibleInventoryStatus(hit)?.toProto(),
            isSellingFast = if (eligibleIsSellingFast(hit)) true else null,
        )
        return signals.takeIf { it.hasInterestingSignal() }
    }

    private fun eligibleInventoryStatus(hit: IndexedProductSignalsHit): ProductInventoryStatus? =
        hit.inventoryStatus?.takeIf { status ->
            when (status) {
                ProductInventoryStatus.LOW_STOCK -> isLowStockChipEligible(hit)
                // OUT_OF_STOCK / IN_STOCK / UNKNOWN are not filtered here: the OOS chip is
                // state-driven (different alignment story) and IN_STOCK has no chip.
                ProductInventoryStatus.OUT_OF_STOCK,
                ProductInventoryStatus.IN_STOCK,
                ProductInventoryStatus.UNKNOWN,
                -> true
            }
        }

    private fun eligibleIsSellingFast(hit: IndexedProductSignalsHit): Boolean =
        hit.isSellingFast && isSellingFastChipEligible(hit)

    /**
     * Mirrors the LOW_STOCK chip's Elasticsearch predicate in
     * `CatalogsElasticsearchBrandProductQueryBuilder.buildStateFilter`. Stays adjacent to
     * [isSellingFastChipEligible] so any divergence with the chip query shows up in code review.
     */
    private fun isLowStockChipEligible(hit: IndexedProductSignalsHit): Boolean =
        hit.lifecycleState == Product.LifecycleState.PUBLISHED &&
            hit.state == Product.State.FOR_SALE &&
            !hit.allowSalesWhenOutOfStock &&
            !hit.preorderable

    /** Mirrors the SELLING_FAST chip's Elasticsearch predicate. See [isLowStockChipEligible]. */
    private fun isSellingFastChipEligible(hit: IndexedProductSignalsHit): Boolean =
        hit.lifecycleState == Product.LifecycleState.PUBLISHED &&
            hit.state == Product.State.FOR_SALE

    private fun ProductSignals.hasInterestingSignal(): Boolean {
        val statusIsInteresting = when (inventoryStatus) {
            ProtoProductInventoryStatus.LOW_STOCK,
            ProtoProductInventoryStatus.OUT_OF_STOCK,
            -> true
            else -> false
        }
        return statusIsInteresting ||
            isSellingFast == true ||
            totalAvailableQuantity != null ||
            recentSalesL30d != null
    }

    private fun ProductInventoryStatus.toProto(): ProtoProductInventoryStatus = when (this) {
        ProductInventoryStatus.IN_STOCK -> ProtoProductInventoryStatus.IN_STOCK
        ProductInventoryStatus.LOW_STOCK -> ProtoProductInventoryStatus.LOW_STOCK
        ProductInventoryStatus.OUT_OF_STOCK -> ProtoProductInventoryStatus.OUT_OF_STOCK
        ProductInventoryStatus.UNKNOWN -> ProtoProductInventoryStatus.PRODUCT_INVENTORY_STATUS_UNKNOWN
    }
}
