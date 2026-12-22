package com.faire.catalogs.inventory.service

import com.faire.proto.data.GetOptionInventoriesRequest.FilterBy
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_OUT_OF_STOCK
import com.faire.proto.data.GetOptionInventoriesRequest.State.LOW_ACTIVITY_PRODUCTS
import com.faire.proto.data.RequestFilters.BooleanFilter

internal object InventoryTabCountsResolver {
    /**
     * [countsByTab] is the per-tab badge map; [availabilitySum] is the All-tab total, which MUST stay the sum
     * of the disjoint availability buckets rather than of [countsByTab], whose extra keys overlap them.
     */
    data class InventoryTabCounts(
        val countsByTab: Map<String, Long>,
        val availabilitySum: Long,
    )

    fun resolveInventoryTabCounts(
        availabilityCounts: Map<String, Long>,
        lowStockCount: Long,
        dormantProductsCount: Long?,
        dormantProductsFilter: BooleanFilter,
    ): InventoryTabCounts {
        val dormantCount = dormantProductsCount ?: 0L
        val outOfStockKey = AVAILABILITY_OUT_OF_STOCK.toString()
        val visibleAvailabilityCounts = when (dormantProductsFilter) {
            BooleanFilter.ALL, BooleanFilter.BOOLEAN_FILTER_UNKNOWN -> availabilityCounts
            BooleanFilter.ONLY_FALSE ->
                availabilityCounts + (outOfStockKey to availabilityCounts.getValue(outOfStockKey) - dormantCount)
            BooleanFilter.ONLY_TRUE -> availabilityCounts + (outOfStockKey to dormantCount)
        }
        return InventoryTabCounts(
            countsByTab = buildMap {
                putAll(visibleAvailabilityCounts)
                put(FilterBy.LOW_STOCK.toString(), lowStockCount)
                if (dormantProductsCount != null) {
                    put(LOW_ACTIVITY_PRODUCTS.toString(), dormantProductsCount)
                }
            },
            availabilitySum = visibleAvailabilityCounts.values.sum(),
        )
    }
}
