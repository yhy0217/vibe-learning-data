package com.faire.catalogs.inventory.api

import com.faire.catalogs.products.BRAND_INVENTORY_LIFECYCLE_STATES
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.ReadSession
import com.faire.proto.data.GetOptionInventoriesRequest.FilterBy
import com.faire.proto.data.GetOptionInventoriesRequest.SortBy
import com.faire.proto.data.GetOptionInventoriesRequest.State
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_IN_STOCK
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_OUT_OF_STOCK
import com.faire.proto.data.GetOptionInventoriesRequest.State.ORDERABILITY_PREORDER
import com.faire.proto.data.GetOptionInventoriesRequest.State.OUT_OF_STOCK
import com.faire.proto.data.GetOptionInventoriesResponse
import com.faire.proto.data.InventoryLocation
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductOptionInventoryQuantities
import com.faire.proto.data.RequestFilters.BooleanFilter
import com.faire.proto.data.SortOrder

/**
 * Fetches product option inventory information.
 */
interface ProductOptionInventoryQueryableFetcher {
    fun getProductOptions(
        brandToken: Token<BRAND>,
        pageNumber: Long,
        pageSize: Long,
        sortOrder: SortOrder,
        sortBy: SortBy,
        filterBy: FilterBy,
        state: State?,
        query: String?,
        optionLifecycleStates: Set<Product.LifecycleState>?,
        effectiveLifecycleState: Product.LifecycleState?,
        dormantProductsFilter: BooleanFilter,
    ): GetProductOptionsResult

    fun getForProductOptionTokens(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, ProductOptionInventoryQuantities>

    fun getForProductOptionSkus(
        brandToken: Token<BRAND>,
        skus: Set<String>,
    ): Map<String, ProductOptionInventoryQuantities>

    /**
     * Query information for a set of options.
     */
    data class GetProductOptionsResult(
        val inventoryOptions: List<GetOptionInventoriesResponse.InventoryProductOption>,
        val totalResults: Long,
        val totalResultsByAvailability: Map<String, Long>,
        val totalResultsByAvailabilitySum: Long,
        val inventoryLocations: List<InventoryLocation>,
    )

    companion object {
        /**
         * Sort by values for fetching inventory that need to join on inventory units
         */
        val INVENTORY_UNIT_SORT_BY_VALUES = setOf(
            SortBy.ON_HAND_UNITS,
            SortBy.FAIRE_ON_HAND_UNITS,
            SortBy.COMMITTED_UNITS,
            SortBy.AVAILABLE_UNITS,
        )

        /**
         * State filters whose option-row lifecycle restriction is driven by the caller-provided
         * `optionLifecycleStates` rather than already implying a specific lifecycle (PUBLISHED-only,
         * UNPUBLISHED-only, or `BRAND_INVENTORY_LIFECYCLE_STATES` regardless of input).
         *
         * Only these availability-style filters should also widen the parent product lifecycle filter to
         * include lifecycles outside `BRAND_INVENTORY_LIFECYCLE_STATES`. OUT_OF_STOCK, the one remaining mode
         * that already implies a lifecycle, must keep the historical parent filter, otherwise published options
         * under e.g. DRAFT parent products leak into those results (since the effective lifecycle state is
         * DRAFT).
         */
        fun stateUsesOptionLifecycleStatesOverride(state: State?): Boolean {
            return state != OUT_OF_STOCK
        }

        /**
         * State filters that scope to published options, so unpublished options are reachable only from the
         * Unpublished tab and `All = In stock + Out of stock + Preorder + Unpublished` stays an additive sum.
         *
         * Deliberately enumerated rather than `state != null` so the deprecated [State.ACTIVE],
         * [State.BACKORDERED], and [State.INACTIVE] values keep their current behavior, and so `null`
         * (the All tab) stays unconstrained.
         */
        private val PUBLISHED_ONLY_STATES = setOf(
            AVAILABILITY_IN_STOCK,
            AVAILABILITY_OUT_OF_STOCK,
            ORDERABILITY_PREORDER,
            OUT_OF_STOCK,
        )

        /**
         * The effective lifecycle state to filter rows by: an explicitly requested value always wins (the
         * Unpublished tab passes `UNPUBLISHED` with no `state`), otherwise [PUBLISHED_ONLY_STATES] pin to
         * [PUBLISHED].
         *
         * The pin yields when the honored [optionLifecycleStates] reaches outside
         * `BRAND_INVENTORY_LIFECYCLE_STATES`. On availability-style filters [applyInventoryStateFilter]
         * *replaces* its branch targets with the effective state rather than intersecting them, so pinning
         * [PUBLISHED] on top of e.g. `optionLifecycleStates = [DRAFT]` would AND two disjoint restrictions and
         * match nothing. A request confined to PUBLISHED/UNPUBLISHED still gets the pin, so the tab semantics
         * hold for callers that spell those states out.
         */
        fun resolveEffectiveLifecycleState(
            state: State?,
            requestedEffectiveLifecycleState: Product.LifecycleState?,
            optionLifecycleStates: Set<Product.LifecycleState>?,
        ): Product.LifecycleState? {
            if (requestedEffectiveLifecycleState != null) {
                return requestedEffectiveLifecycleState
            }
            val reachesOutsideBrandInventoryLifecycles = optionLifecycleStates != null &&
                !Product.LifecycleState.BRAND_INVENTORY_LIFECYCLE_STATES.containsAll(optionLifecycleStates)
            if (reachesOutsideBrandInventoryLifecycles) {
                return null
            }
            return PUBLISHED.takeIf { state in PUBLISHED_ONLY_STATES }
        }
    }
}
